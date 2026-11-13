import { randomInt, randomUUID } from "node:crypto";
import type { Config } from "./config.ts";
import { Matchmaker, type Searcher } from "./matchmaker.ts";
import type { Store } from "./store.ts";
import { type EndReason, type Identity, type Mode, type User, isIdentity, isMode } from "./types.ts";

/** One connected app instance. The transport (WebSocket in production) is hidden behind this. */
export interface Client {
  readonly user: User;
  send(message: object): void;
  close(code: number, reason: string): void;
}

const CODE_PATTERN = /^[A-Z0-9]{4,12}$/;
const CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const MAX_CHAT_CHARS = 1000;
const MAX_SIGNAL_BYTES = 64 * 1024;
const CHAT_BURST = 8;
const CHAT_REFILL_PER_SEC = 2;
const MINUTE_MS = 60_000;

type RoomState = "pending" | "live" | "paused" | "ended";

interface Period {
  seq: number;
  startedAt: number;
  ms: number;
  charges: Map<string, number>;
}

/** Exactly two people. Created by the hub, never joined by anyone else. */
class Room {
  readonly id = randomUUID();
  readonly members: readonly [string, string];
  readonly mode: Mode;
  readonly kind: "random" | "code";
  readonly ratePaise: number;
  state: RoomState = "pending";
  readonly mediaUp = new Set<string>();
  period: Period | null = null;
  periodTimer: NodeJS.Timeout | null = null;
  graceTimer: NodeJS.Timeout | null = null;
  billedMs = 0;
  seq = 0;
  lowBalanceWarned = new Set<string>();

  constructor(a: string, b: string, mode: Mode, kind: "random" | "code", ratePaise: number) {
    this.members = [a, b];
    this.mode = mode;
    this.kind = kind;
    this.ratePaise = ratePaise;
  }

  peerOf(userId: string): string {
    return this.members[0] === userId ? this.members[1] : this.members[0];
  }

  clearTimers(): void {
    if (this.periodTimer) clearTimeout(this.periodTimer);
    if (this.graceTimer) clearTimeout(this.graceTimer);
    this.periodTimer = null;
    this.graceTimer = null;
  }
}

interface CodeWait {
  code: string;
  userId: string;
  mode: Mode;
  expires: NodeJS.Timeout;
}

interface Bucket {
  tokens: number;
  at: number;
}

export interface HubOptions {
  /** Length of one prepaid billing period. One minute in production; shorter in tests. */
  billingPeriodMs?: number;
  sweepIntervalMs?: number;
  iceServers?: (userId: string) => object[];
}

/**
 * Owns every live connection, the matchmaking queue, room-code waits and rooms.
 * Everything runs on the Node event loop, so state changes never interleave.
 */
export class Hub {
  private readonly clients = new Map<string, Client>();
  private readonly roomOf = new Map<string, Room>();
  private readonly codeWaits = new Map<string, CodeWait>();
  private readonly codeOf = new Map<string, string>();
  private readonly lastPartner = new Map<string, string>();
  private readonly chatBuckets = new Map<string, Bucket>();
  private readonly matchmaker: Matchmaker;
  private readonly sweeper: NodeJS.Timeout;
  private readonly billingPeriodMs: number;
  private readonly iceServers: (userId: string) => object[];
  private readonly store: Store;
  private readonly config: Config;

  constructor(store: Store, config: Config, opts: HubOptions = {}) {
    this.store = store;
    this.config = config;
    this.billingPeriodMs = opts.billingPeriodMs ?? MINUTE_MS;
    this.iceServers = opts.iceServers ?? (() => []);
    this.matchmaker = new Matchmaker(config.regionalTimeoutMs, (a, b) => store.isBlockedEitherWay(a, b));
    this.sweeper = setInterval(() => this.sweep(), opts.sweepIntervalMs ?? 1000);
    this.sweeper.unref();
  }

  // ---- connection lifecycle -------------------------------------------

  connect(client: Client): void {
    const existing = this.clients.get(client.user.id);
    if (existing) {
      // One live connection per account. The newer one wins.
      this.disconnect(existing, "you_disconnected");
      existing.close(4001, "replaced by a newer connection");
    }
    this.clients.set(client.user.id, client);
    client.send({
      type: "hello",
      userId: client.user.id,
      balancePaise: this.store.balance(client.user.id),
      ratesPaise: this.config.ratesPaise,
    });
  }

  /** Called when the transport closes. Safe to call more than once. */
  disconnect(client: Client, ownReason: EndReason = "you_disconnected"): void {
    const id = client.user.id;
    if (this.clients.get(id) !== client) return;
    this.clients.delete(id);
    this.leaveQueues(id);
    this.chatBuckets.delete(id);
    const room = this.roomOf.get(id);
    if (room) this.endRoom(room, { [id]: ownReason, [room.peerOf(id)]: "peer_disconnected" });
  }

  shutdown(): void {
    clearInterval(this.sweeper);
    for (const room of new Set(this.roomOf.values())) {
      this.endRoom(room, { [room.members[0]]: "server_shutdown", [room.members[1]]: "server_shutdown" });
    }
    for (const w of this.codeWaits.values()) clearTimeout(w.expires);
  }

  /** Entry point for every message from a client. */
  handle(client: Client, msg: unknown): void {
    if (this.clients.get(client.user.id) !== client) return;
    if (typeof msg !== "object" || msg === null) return this.error(client, "bad_message", "Message must be a JSON object.");
    const m = msg as Record<string, unknown>;
    switch (m.type) {
      case "search":
        return this.onSearch(client, m);
      case "cancel_search":
        return this.onCancelSearch(client);
      case "create_code":
        return this.onCreateCode(client, m);
      case "join_code":
        return this.onJoinCode(client, m);
      case "chat":
        return this.onChat(client, m);
      case "typing":
        return this.relay(client, { type: "typing" });
      case "signal":
        return this.onSignal(client, m);
      case "media":
        return this.onMedia(client, m);
      case "leave":
        return this.onLeave(client);
      case "report":
        return this.onReport(client, m);
      default:
        return this.error(client, "unknown_type", `Unknown message type "${String(m.type)}".`);
    }
  }

  // ---- searching -------------------------------------------------------

  private canStart(client: Client, mode: Mode): boolean {
    if (this.roomOf.has(client.user.id)) {
      this.error(client, "already_in_session", "Leave your current session first.");
      return false;
    }
    const rate = this.config.ratesPaise[mode];
    if (rate > 0 && this.store.balance(client.user.id) < rate) {
      this.error(client, "insufficient_balance", "Add money to your wallet to start. You need at least one minute's balance.");
      return false;
    }
    return true;
  }

  private onSearch(client: Client, m: Record<string, unknown>): void {
    const mode = m.mode;
    if (!isMode(mode)) return this.error(client, "bad_mode", "Mode must be chat, audio or video.");
    const wantsRaw = Array.isArray(m.wants) ? m.wants : [];
    const wants = new Set<Identity>(wantsRaw.filter(isIdentity));
    if (wants.size === 0 || wants.size !== wantsRaw.length) {
      return this.error(client, "bad_filter", "Choose at least one of Alpha, Beta or Lambda.");
    }
    if (!this.canStart(client, mode)) return;
    this.leaveQueues(client.user.id);

    const now = Date.now();
    const searcher: Searcher = {
      userId: client.user.id,
      mode,
      identity: client.user.identity,
      wants,
      country: client.user.country,
      joinedAt: now,
      lastPartner: this.lastPartner.get(client.user.id) ?? null,
    };
    const pair = this.matchmaker.add(searcher, now);
    if (pair) {
      this.startRoom(pair[0].userId, pair[1].userId, mode, "random");
    } else {
      client.send({ type: "searching", mode, phase: "regional", country: client.user.country, regionalTimeoutMs: this.config.regionalTimeoutMs });
    }
  }

  private onCancelSearch(client: Client): void {
    const wasQueued = this.leaveQueues(client.user.id);
    client.send({ type: "search_cancelled", reason: wasQueued ? "cancelled" : "not_searching" });
  }

  /** Removes the user from the random queue and any room-code wait. Returns whether they were in either. */
  private leaveQueues(userId: string): boolean {
    let was = this.matchmaker.remove(userId);
    const code = this.codeOf.get(userId);
    if (code) {
      const w = this.codeWaits.get(code);
      if (w) clearTimeout(w.expires);
      this.codeWaits.delete(code);
      this.codeOf.delete(userId);
      was = true;
    }
    return was;
  }

  private readonly announced = new Map<string, "regional" | "global">();

  private sweep(): void {
    const now = Date.now();
    // Tell searchers when they move from in-country to worldwide matching.
    for (const id of this.clients.keys()) {
      const phase = this.matchmaker.phase(id, now);
      if (phase === "global" && this.announced.get(id) !== "global") {
        this.announced.set(id, "global");
        this.clients.get(id)?.send({ type: "searching", phase: "global" });
      } else if (phase === null) {
        this.announced.delete(id);
      }
    }
    for (const [a, b] of this.matchmaker.sweep(now)) this.startRoom(a.userId, b.userId, a.mode, "random");
  }

  // ---- room codes ------------------------------------------------------

  private onCreateCode(client: Client, m: Record<string, unknown>): void {
    let code = "";
    do {
      code = Array.from({ length: 6 }, () => CODE_ALPHABET[randomInt(CODE_ALPHABET.length)]).join("");
    } while (this.codeWaits.has(code));
    this.onJoinCode(client, { ...m, code });
  }

  private onJoinCode(client: Client, m: Record<string, unknown>): void {
    const mode = m.mode;
    if (!isMode(mode)) return this.error(client, "bad_mode", "Mode must be chat, audio or video.");
    const code = typeof m.code === "string" ? m.code.trim().toUpperCase() : "";
    if (!CODE_PATTERN.test(code)) return this.error(client, "bad_code", "Room codes are 4 to 12 letters or digits.");
    if (!this.canStart(client, mode)) return;

    const me = client.user.id;
    const waiting = this.codeWaits.get(code);
    if (waiting && waiting.userId !== me) {
      if (waiting.mode !== mode) {
        return this.error(client, "code_mode_mismatch", `That room is for ${waiting.mode}. Switch to ${waiting.mode} to join.`);
      }
      if (this.store.isBlockedEitherWay(me, waiting.userId)) {
        return this.error(client, "code_unavailable", "That room code isn't available.");
      }
      this.leaveQueues(me);
      this.leaveQueues(waiting.userId);
      this.startRoom(waiting.userId, me, mode, "code");
      return;
    }
    this.leaveQueues(me);
    const expires = setTimeout(() => {
      if (this.codeWaits.get(code)?.userId !== me) return;
      this.leaveQueues(me);
      this.clients.get(me)?.send({ type: "search_cancelled", reason: "code_expired" });
    }, this.config.roomCodeTtlMs);
    expires.unref();
    this.codeWaits.set(code, { code, userId: me, mode, expires });
    this.codeOf.set(me, code);
    client.send({ type: "code_waiting", code, mode, expiresInMs: this.config.roomCodeTtlMs });
  }

  // ---- rooms -----------------------------------------------------------

  private startRoom(a: string, b: string, mode: Mode, kind: "random" | "code"): void {
    const ca = this.clients.get(a);
    const cb = this.clients.get(b);
    if (!ca || !cb || this.roomOf.has(a) || this.roomOf.has(b)) {
      // Should not happen (queues are cleared on disconnect), but never create a room with a missing member.
      return;
    }
    const room = new Room(a, b, mode, kind, this.config.ratesPaise[mode]);
    this.roomOf.set(a, room);
    this.roomOf.set(b, room);
    this.announced.delete(a);
    this.announced.delete(b);
    this.lastPartner.set(a, b);
    this.lastPartner.set(b, a);
    this.store.recordSessionStart({ id: room.id, mode, kind, a, b });

    for (const [self, peer, initiator] of [
      [ca, cb, true],
      [cb, ca, false],
    ] as const) {
      self.send({
        type: "matched",
        sessionId: room.id,
        mode,
        kind,
        // The initiator creates the WebRTC offer; the other side answers. Avoids offer glare.
        initiator,
        ratePaisePerMinute: room.ratePaise,
        peer: { nickname: peer.user.nickname, identity: peer.user.identity, country: peer.user.country },
        iceServers: mode === "chat" ? [] : this.iceServers(self.user.id),
      });
    }

    if (mode === "chat") {
      // Text chat is mutually connected as soon as both are in the room.
      this.goLive(room);
    } else {
      room.graceTimer = setTimeout(() => {
        if (room.state === "pending") this.endBoth(room, "connect_failed");
      }, this.config.mediaConnectTimeoutMs);
      room.graceTimer.unref();
    }
  }

  private onMedia(client: Client, m: Record<string, unknown>): void {
    const room = this.roomOf.get(client.user.id);
    if (!room || room.mode === "chat" || room.state === "ended") return;
    const connected = m.connected === true;
    if (connected) room.mediaUp.add(client.user.id);
    else room.mediaUp.delete(client.user.id);

    const bothUp = room.mediaUp.size === 2;
    if (bothUp && (room.state === "pending" || room.state === "paused")) {
      if (room.graceTimer) clearTimeout(room.graceTimer);
      room.graceTimer = null;
      this.goLive(room);
    } else if (!bothUp && room.state === "live") {
      // Media dropped on one side: stop billing now and give it a short time to recover.
      this.stopBilling(room, Date.now());
      room.state = "paused";
      for (const id of room.members) this.clients.get(id)?.send({ type: "billing", state: "paused" });
      room.graceTimer = setTimeout(() => {
        if (room.state === "paused") this.endBoth(room, "connection_lost");
      }, this.config.mediaReconnectGraceMs);
      room.graceTimer.unref();
    }
  }

  private goLive(room: Room): void {
    if (room.state === "ended") return;
    room.state = "live";
    this.store.recordSessionLive(room.id);
    this.startPeriod(room);
  }

  /**
   * Prepays the next billing period for both people in one transaction. The period is
   * shortened so that nobody is charged more than they hold; when someone has nothing
   * left the session ends cleanly at zero.
   */
  private startPeriod(room: Room): void {
    if (room.state !== "live") return;
    const now = Date.now();
    const rate = room.ratePaise;
    let ms = this.billingPeriodMs;
    const short: string[] = [];
    if (rate > 0) {
      for (const id of room.members) {
        const affordable = Math.floor((this.store.balance(id) * MINUTE_MS) / rate);
        if (affordable <= 0) short.push(id);
        ms = Math.min(ms, affordable);
      }
    }
    if (short.length > 0) return this.endForBalance(room, short);

    const seq = ++room.seq;
    const charges = new Map<string, number>();
    for (const id of room.members) charges.set(id, Math.ceil((rate * ms) / MINUTE_MS));
    const ok = this.store.chargeAll(
      room.members.map((id) => ({
        userId: id,
        amountPaise: charges.get(id)!,
        ref: `${room.id}:${id}:${seq}`,
        note: `${label(room.mode)} with ${this.clients.get(room.peerOf(id))?.user.nickname ?? "partner"}`,
      })),
      now,
    );
    if (!ok) {
      // Balance changed between the check and the charge (e.g. another device). Re-check who is short.
      const nowShort = room.members.filter((id) => this.store.balance(id) < charges.get(id)!);
      return this.endForBalance(room, nowShort.length ? nowShort : [...room.members]);
    }
    room.period = { seq, startedAt: now, ms, charges };
    for (const id of room.members) {
      const balance = this.store.balance(id);
      const secondsLeft = rate > 0 ? Math.floor((ms + Math.floor((balance * MINUTE_MS) / rate)) / 1000) : null;
      this.clients.get(id)?.send({ type: "billing", state: "live", balancePaise: balance, chargedPaise: charges.get(id), secondsLeft });
      if (secondsLeft !== null && secondsLeft <= 60 && !room.lowBalanceWarned.has(id)) {
        room.lowBalanceWarned.add(id);
        this.clients.get(id)?.send({ type: "low_balance", secondsLeft });
      }
    }
    room.periodTimer = setTimeout(() => {
      room.periodTimer = null;
      if (room.state !== "live" || room.period?.seq !== seq) return;
      room.billedMs += ms;
      room.period = null;
      this.startPeriod(room);
    }, ms);
    room.periodTimer.unref();
  }

  /** Ends the current prepaid period early and refunds the unused part to both people. */
  private stopBilling(room: Room, now: number): void {
    if (room.periodTimer) clearTimeout(room.periodTimer);
    room.periodTimer = null;
    const p = room.period;
    room.period = null;
    if (!p) return;
    const used = Math.min(p.ms, Math.max(0, now - p.startedAt));
    room.billedMs += used;
    const unused = p.ms - used;
    if (unused <= 0) return;
    for (const id of room.members) {
      const charged = p.charges.get(id) ?? 0;
      const refund = Math.min(charged, Math.floor((room.ratePaise * unused) / MINUTE_MS));
      this.store.refund(id, refund, `${room.id}:${id}:${p.seq}`, `Unused time refunded`, now);
    }
  }

  private endForBalance(room: Room, short: string[]): void {
    const reasons: Record<string, EndReason> = {};
    for (const id of room.members) reasons[id] = short.includes(id) ? "insufficient_balance" : "peer_insufficient_balance";
    this.endRoom(room, reasons);
  }

  private endBoth(room: Room, reason: EndReason): void {
    this.endRoom(room, { [room.members[0]]: reason, [room.members[1]]: reason });
  }

  private endRoom(room: Room, reasons: Record<string, EndReason>): void {
    if (room.state === "ended") return;
    const now = Date.now();
    this.stopBilling(room, now);
    room.clearTimers();
    room.state = "ended";
    for (const id of room.members) {
      if (this.roomOf.get(id) === room) this.roomOf.delete(id);
    }
    const anyReason = reasons[room.members[0]] ?? "peer_left";
    this.store.recordSessionEnd(room.id, anyReason, room.billedMs, now);
    for (const id of room.members) {
      this.clients.get(id)?.send({
        type: "session_ended",
        sessionId: room.id,
        reason: reasons[id] ?? anyReason,
        durationMs: room.billedMs,
        balancePaise: this.store.balance(id),
      });
    }
  }

  private onLeave(client: Client): void {
    const room = this.roomOf.get(client.user.id);
    if (!room) {
      this.leaveQueues(client.user.id);
      return;
    }
    this.endRoom(room, { [client.user.id]: "you_left", [room.peerOf(client.user.id)]: "peer_left" });
  }

  private onReport(client: Client, m: Record<string, unknown>): void {
    const me = client.user.id;
    const room = this.roomOf.get(me);
    if (!room) return this.error(client, "not_in_session", "There is no one to report.");
    const peer = room.peerOf(me);
    const reason = typeof m.reason === "string" ? m.reason.slice(0, 200) : "unspecified";
    this.store.report({ reporter: me, reported: peer, sessionId: room.id, reason });
    this.store.block(me, peer);
    this.endRoom(room, { [me]: "reported", [peer]: "peer_left" });
  }

  // ---- relaying --------------------------------------------------------

  private onChat(client: Client, m: Record<string, unknown>): void {
    const room = this.roomOf.get(client.user.id);
    if (!room || room.state === "ended") return this.error(client, "not_in_session", "You're not connected to anyone.");
    const text = typeof m.text === "string" ? m.text.trim() : "";
    if (!text) return;
    if (text.length > MAX_CHAT_CHARS) return this.error(client, "too_long", `Messages can be up to ${MAX_CHAT_CHARS} characters.`);
    if (!this.takeChatToken(client.user.id)) return this.error(client, "rate_limited", "You're sending messages too fast.");
    const out = { id: randomUUID(), text, sentAt: Date.now() };
    const clientId = typeof m.clientId === "string" ? m.clientId.slice(0, 64) : null;
    client.send({ type: "chat", from: "me", clientId, ...out });
    this.clients.get(room.peerOf(client.user.id))?.send({ type: "chat", from: "peer", ...out });
  }

  private onSignal(client: Client, m: Record<string, unknown>): void {
    const room = this.roomOf.get(client.user.id);
    if (!room || room.mode === "chat" || room.state === "ended") return;
    const data = m.data;
    if (typeof data !== "object" || data === null) return;
    const kind = (data as Record<string, unknown>).kind;
    if (kind !== "offer" && kind !== "answer" && kind !== "ice" && kind !== "restart") return;
    if (JSON.stringify(data).length > MAX_SIGNAL_BYTES) return this.error(client, "too_large", "Signal too large.");
    this.clients.get(room.peerOf(client.user.id))?.send({ type: "signal", data });
  }

  private relay(client: Client, message: object): void {
    const room = this.roomOf.get(client.user.id);
    if (!room || room.state === "ended") return;
    this.clients.get(room.peerOf(client.user.id))?.send(message);
  }

  private takeChatToken(userId: string): boolean {
    const now = Date.now();
    const b = this.chatBuckets.get(userId) ?? { tokens: CHAT_BURST, at: now };
    b.tokens = Math.min(CHAT_BURST, b.tokens + ((now - b.at) / 1000) * CHAT_REFILL_PER_SEC);
    b.at = now;
    this.chatBuckets.set(userId, b);
    if (b.tokens < 1) return false;
    b.tokens -= 1;
    return true;
  }

  private error(client: Client, code: string, message: string): void {
    client.send({ type: "error", code, message });
  }

  // ---- introspection (health checks, tests) ---------------------------

  stats(): { online: number; searching: number; rooms: number } {
    return { online: this.clients.size, searching: this.matchmaker.size, rooms: new Set(this.roomOf.values()).size };
  }
}

function label(mode: Mode): string {
  return mode === "chat" ? "Chat" : mode === "audio" ? "Audio call" : "Video call";
}
