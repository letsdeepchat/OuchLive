import { randomInt, randomUUID } from "node:crypto";
import type { Config } from "./config.ts";
import { Matchmaker, type Searcher } from "./matchmaker.ts";
import type { MediaStore } from "./media.ts";
import type { Store } from "./store.ts";
import {
  type CallEndReason,
  type CallMode,
  type EndReason,
  type Identity,
  type Mode,
  type User,
  isCallMode,
  isIdentity,
  isMode,
} from "./types.ts";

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
const MAX_RECEIPT_IDS = 100;
const CHAT_BURST = 8;
const CHAT_REFILL_PER_SEC = 2;
const MINUTE_MS = 60_000;
/** Media of an ended session stays fetchable this long, so a download in flight can finish. */
const MEDIA_GRACE_MS = 60_000;

/**
 * pending: matched, but not yet mutually connected (audio/video media still connecting). Not billed.
 * live:    both people connected. Billed per minute at the current rate.
 * paused:  an audio/video session whose media dropped. Not billed; ends if it doesn't recover.
 */
type RoomState = "pending" | "live" | "paused" | "ended";

/** random: matchmaker. code: both typed the same room code. direct: one invited the other from Recent Calls. */
type RoomKind = "random" | "code" | "direct";

/** A "talk again" invite from Recent Calls, ringing on the other person's phone. */
interface DirectInvite {
  from: string;
  to: string;
  mode: Mode;
  timer: NodeJS.Timeout;
}

const FACINGS = new Set(["front", "rear"]);

/**
 * ringing:    an in-chat call offered to the partner. Billed at the chat rate only.
 * connecting: accepted (or a random audio/video session just matched); WebRTC is connecting. Not billed at the call rate.
 * active:     both phones report the media connection is up. Billed at the call rate.
 */
type CallState = "ringing" | "connecting" | "active";

interface Call {
  mode: CallMode;
  state: CallState;
  /** Who started the call. They create the WebRTC offer. */
  caller: string;
  timer: NodeJS.Timeout | null;
}

interface Period {
  seq: number;
  startedAt: number;
  ms: number;
  ratePaise: number;
  billedMode: Mode;
  charges: Map<string, number>;
}

/** Exactly two people. Created by the hub, never joined by anyone else. */
class Room {
  readonly id = randomUUID();
  readonly members: readonly [string, string];
  /** What the two people matched for. Chat sessions can add calls; audio/video sessions are a call from the start. */
  readonly mode: Mode;
  readonly kind: RoomKind;
  state: RoomState = "pending";
  call: Call | null = null;
  readonly mediaUp = new Set<string>();
  period: Period | null = null;
  periodTimer: NodeJS.Timeout | null = null;
  graceTimer: NodeJS.Timeout | null = null;
  billedMs = 0;
  seq = 0;
  lowBalanceWarned = new Set<string>();

  constructor(a: string, b: string, mode: Mode, kind: RoomKind) {
    this.members = [a, b];
    this.mode = mode;
    this.kind = kind;
  }

  peerOf(userId: string): string {
    return this.members[0] === userId ? this.members[1] : this.members[0];
  }

  /** Audio and video sessions are one call: when it ends, the session ends. */
  get isCallSession(): boolean {
    return this.mode !== "chat";
  }

  clearTimers(): void {
    if (this.periodTimer) clearTimeout(this.periodTimer);
    if (this.graceTimer) clearTimeout(this.graceTimer);
    if (this.call?.timer) clearTimeout(this.call.timer);
    this.periodTimer = null;
    this.graceTimer = null;
    if (this.call) this.call.timer = null;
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
  media?: MediaStore | null;
}

export interface SessionInfo {
  id: string;
  members: readonly [string, string];
  state: RoomState;
}

/**
 * Owns every live connection, the matchmaking queue, room-code waits and rooms.
 * Everything runs on the Node event loop, so state changes never interleave: two people
 * matching "at the same millisecond" are still handled one after the other.
 */
export class Hub {
  private readonly clients = new Map<string, Client>();
  private readonly roomOf = new Map<string, Room>();
  private readonly codeWaits = new Map<string, CodeWait>();
  private readonly codeOf = new Map<string, string>();
  private readonly lastPartner = new Map<string, string>();
  private readonly chatBuckets = new Map<string, Bucket>();
  private readonly announced = new Map<string, "regional" | "global">();
  private readonly matchmaker: Matchmaker;
  private readonly sweeper: NodeJS.Timeout;
  private readonly invitesFrom = new Map<string, DirectInvite>();
  private readonly invitesTo = new Map<string, DirectInvite>();
  private readonly billingPeriodMs: number;
  private readonly iceServers: (userId: string) => object[];
  private readonly media: MediaStore | null;
  private readonly store: Store;
  private readonly config: Config;

  constructor(store: Store, config: Config, opts: HubOptions = {}) {
    this.store = store;
    this.config = config;
    this.billingPeriodMs = opts.billingPeriodMs ?? MINUTE_MS;
    this.iceServers = opts.iceServers ?? (() => []);
    this.media = opts.media ?? null;
    this.matchmaker = new Matchmaker(config.regionalTimeoutMs, (a, b) => store.isBlockedEitherWay(a, b), config.rematchAfterMs);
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
    this.announced.delete(id);
    const room = this.roomOf.get(id);
    if (room) this.endRoom(room, { [id]: ownReason, [room.peerOf(id)]: "peer_disconnected" });
  }

  shutdown(): void {
    clearInterval(this.sweeper);
    for (const room of new Set(this.roomOf.values())) {
      this.endRoom(room, { [room.members[0]]: "server_shutdown", [room.members[1]]: "server_shutdown" });
    }
    for (const w of this.codeWaits.values()) clearTimeout(w.expires);
    for (const inv of this.invitesFrom.values()) clearTimeout(inv.timer);
  }

  /** The session a user is in right now, if any. Used to authorise media uploads. */
  sessionOf(userId: string): SessionInfo | null {
    const room = this.roomOf.get(userId);
    if (!room || room.state === "ended") return null;
    return { id: room.id, members: room.members, state: room.state };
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
        return this.relay(client, { type: "typing", activity: activityOf(m.activity) });
      case "receipt":
        return this.onReceipt(client, m);
      case "signal":
        return this.onSignal(client, m);
      case "media":
        return this.onMedia(client, m);
      case "call_start":
        return this.onCallStart(client, m);
      case "call_accept":
        return this.onCallAccept(client);
      case "call_decline":
        return this.onCallDecline(client);
      case "call_end":
        return this.onCallEnd(client);
      case "call_switch":
        return this.onCallSwitch(client, m);
      case "direct_invite":
        return this.onDirectInvite(client, m);
      case "direct_accept":
        return this.onDirectAccept(client);
      case "direct_decline":
        return this.onDirectDecline(client);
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
    if (wants.size === 0 || wants.size !== new Set(wantsRaw).size) {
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
    if (this.clearInvites(userId)) was = true;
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

  // ---- talk again (Recent Calls) --------------------------------------

  private onDirectInvite(client: Client, m: Record<string, unknown>): void {
    const mode = m.mode;
    if (!isMode(mode)) return this.error(client, "bad_mode", "Mode must be chat, audio or video.");
    const me = client.user.id;
    const peerId = typeof m.peerId === "string" ? m.peerId : "";
    const peer = peerId && peerId !== me ? this.store.getUser(peerId) : null;
    // Only people you've already been connected with, so ids can't be used to cold-call strangers.
    if (!peer || !this.store.haveMet(me, peerId)) {
      return this.error(client, "peer_unknown", "You can only reconnect with people you've talked to before.");
    }
    if (this.store.isBlockedEitherWay(me, peerId)) return this.error(client, "peer_unavailable", "This person isn't available.");
    if (!this.canStart(client, mode)) return;
    const pc = this.clients.get(peerId);
    if (!pc) return this.error(client, "peer_offline", `${peer.nickname} isn't online right now. Try again later.`);
    if (this.roomOf.has(peerId) || this.invitesTo.has(peerId) || this.invitesFrom.has(peerId)) {
      return this.error(client, "peer_busy", `${peer.nickname} is busy right now. Try again in a bit.`);
    }
    this.leaveQueues(me);
    const timer = setTimeout(() => this.endInvite(invite, "direct_no_answer"), this.config.ringTimeoutMs);
    timer.unref();
    const invite: DirectInvite = { from: me, to: peerId, mode, timer };
    this.invitesFrom.set(me, invite);
    this.invitesTo.set(peerId, invite);
    const card = (u: User) => ({ id: u.id, nickname: u.nickname, identity: u.identity, country: u.country });
    client.send({ type: "direct_ringing", mode, peer: card(peer), expiresInMs: this.config.ringTimeoutMs });
    pc.send({ type: "direct_incoming", mode, from: card(client.user), ratePaisePerMinute: this.config.ratesPaise[mode], expiresInMs: this.config.ringTimeoutMs });
  }

  private onDirectAccept(client: Client): void {
    const me = client.user.id;
    const invite = this.invitesTo.get(me);
    if (!invite) return this.error(client, "invite_gone", "That invite has ended.");
    if (!this.canStart(client, invite.mode)) return this.endInvite(invite, "direct_declined");
    if (!this.clients.has(invite.from)) return this.endInvite(invite, "direct_unavailable");
    // Taken off the books quietly first, so clearing the queues below doesn't announce a cancel.
    clearTimeout(invite.timer);
    this.invitesFrom.delete(invite.from);
    this.invitesTo.delete(me);
    this.leaveQueues(invite.from);
    this.leaveQueues(me);
    this.startRoom(invite.from, me, invite.mode, "direct");
  }

  private onDirectDecline(client: Client): void {
    const invite = this.invitesTo.get(client.user.id);
    if (invite) this.endInvite(invite, "direct_declined");
  }

  /** Stops an invite and tells both sides. [reason] is what the inviter sees. */
  private endInvite(invite: DirectInvite, reason: string): void {
    if (this.invitesFrom.get(invite.from) !== invite) return;
    clearTimeout(invite.timer);
    this.invitesFrom.delete(invite.from);
    this.invitesTo.delete(invite.to);
    this.clients.get(invite.from)?.send({ type: "search_cancelled", reason });
    this.clients.get(invite.to)?.send({ type: "direct_cancelled", reason });
  }

  /** Drops any invite this person sent or received. Returns whether there was one. */
  private clearInvites(userId: string): boolean {
    let was = false;
    const out = this.invitesFrom.get(userId);
    if (out) {
      clearTimeout(out.timer);
      this.invitesFrom.delete(userId);
      this.invitesTo.delete(out.to);
      this.clients.get(out.to)?.send({ type: "direct_cancelled", reason: "direct_cancelled" });
      was = true;
    }
    const inc = this.invitesTo.get(userId);
    if (inc) {
      clearTimeout(inc.timer);
      this.invitesTo.delete(userId);
      this.invitesFrom.delete(inc.from);
      this.clients.get(inc.from)?.send({ type: "search_cancelled", reason: "direct_unavailable" });
    }
    return was;
  }

  // ---- rooms -----------------------------------------------------------

  private startRoom(a: string, b: string, mode: Mode, kind: RoomKind): void {
    const ca = this.clients.get(a);
    const cb = this.clients.get(b);
    if (a === b || !ca || !cb || this.roomOf.has(a) || this.roomOf.has(b)) {
      // Should not happen (queues are cleared on disconnect), but never create a room with a missing member.
      return;
    }
    this.clearInvites(a);
    this.clearInvites(b);
    const room = new Room(a, b, mode, kind);
    this.roomOf.set(a, room);
    this.roomOf.set(b, room);
    this.announced.delete(a);
    this.announced.delete(b);
    if (kind === "random") {
      // Only random matches count for "don't show me the same person straight after Next".
      this.lastPartner.set(a, b);
      this.lastPartner.set(b, a);
    }
    this.store.recordSessionStart({ id: room.id, mode, kind, a, b });
    if (room.isCallSession) room.call = { mode: mode as CallMode, state: "connecting", caller: a, timer: null };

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
        ratePaisePerMinute: this.config.ratesPaise[mode],
        ratesPaise: this.config.ratesPaise,
        // The partner's stable id lets the app keep Recent Calls per person and invite them again later.
        peer: { id: peer.user.id, nickname: peer.user.nickname, identity: peer.user.identity, country: peer.user.country },
        iceServers: room.isCallSession ? this.iceServers(self.user.id) : [],
      });
    }

    if (!room.isCallSession) {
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
    const call = room?.call;
    if (!room || !call || call.state === "ringing" || room.state === "ended") return;
    if (m.connected === true) room.mediaUp.add(client.user.id);
    else room.mediaUp.delete(client.user.id);
    const bothUp = room.mediaUp.size === 2;

    if (room.isCallSession) {
      if (bothUp && (room.state === "pending" || room.state === "paused")) {
        if (room.graceTimer) clearTimeout(room.graceTimer);
        room.graceTimer = null;
        call.state = "active";
        this.goLive(room);
        this.sendBoth(room, { type: "call_state", state: "active", callMode: call.mode });
      } else if (!bothUp && room.state === "live") {
        // Media dropped on one side: stop billing now and give it a short time to recover.
        this.stopBilling(room, Date.now());
        room.state = "paused";
        call.state = "connecting";
        this.sendBoth(room, { type: "billing", state: "paused" });
        this.sendBoth(room, { type: "call_state", state: "reconnecting", callMode: call.mode });
        room.graceTimer = setTimeout(() => {
          if (room.state === "paused") this.endBoth(room, "connection_lost");
        }, this.config.mediaReconnectGraceMs);
        room.graceTimer.unref();
      }
      return;
    }

    // A call inside a chat session: the chat keeps going (and billing at the chat rate) around it.
    if (bothUp && call.state === "connecting") {
      if (call.timer) clearTimeout(call.timer);
      call.timer = null;
      call.state = "active";
      this.rerate(room);
      this.sendBoth(room, { type: "call_state", state: "active", callMode: call.mode });
    } else if (!bothUp && call.state === "active") {
      call.state = "connecting";
      this.rerate(room);
      this.sendBoth(room, { type: "call_state", state: "reconnecting", callMode: call.mode });
      call.timer = setTimeout(() => {
        if (room.call === call && call.state !== "active") this.endCall(room, "connection_lost");
      }, this.config.mediaReconnectGraceMs);
      call.timer.unref();
    }
  }

  // ---- calls inside a chat --------------------------------------------

  private onCallStart(client: Client, m: Record<string, unknown>): void {
    const me = client.user.id;
    const room = this.roomOf.get(me);
    if (!room || room.state === "ended") return this.error(client, "not_in_session", "You're not connected to anyone.");
    const callMode = m.callMode;
    if (!isCallMode(callMode)) return this.error(client, "bad_call_mode", "Calls are audio or video.");
    if (room.call) return this.error(client, "call_in_progress", "You're already in a call.");
    const rate = this.config.ratesPaise[callMode];
    if (rate > 0 && this.store.balance(me) < rate) {
      return this.error(client, "insufficient_balance", `You need at least one minute's balance (${rupees(rate)}) for a ${callMode} call.`);
    }
    const peer = room.peerOf(me);
    const call: Call = { mode: callMode, state: "ringing", caller: me, timer: null };
    room.call = call;
    call.timer = setTimeout(() => {
      if (room.call === call && call.state === "ringing") this.endCall(room, "no_answer");
    }, this.config.ringTimeoutMs);
    call.timer.unref();
    client.send({ type: "call_ringing", callMode, ratePaisePerMinute: rate, iceServers: this.iceServers(me) });
    this.clients.get(peer)?.send({ type: "call_incoming", callMode, ratePaisePerMinute: rate, iceServers: this.iceServers(peer) });
  }

  private onCallAccept(client: Client): void {
    const me = client.user.id;
    const room = this.roomOf.get(me);
    const call = room?.call;
    if (!room || !call || call.state !== "ringing" || call.caller === me) return;
    const rate = this.config.ratesPaise[call.mode];
    if (rate > 0 && this.store.balance(me) < rate) {
      this.error(client, "insufficient_balance", `You need at least one minute's balance (${rupees(rate)}) to answer.`);
      return this.endCall(room, { [me]: "insufficient_balance", [call.caller]: "peer_insufficient_balance" });
    }
    if (call.timer) clearTimeout(call.timer);
    call.state = "connecting";
    room.mediaUp.clear();
    call.timer = setTimeout(() => {
      if (room.call === call && call.state === "connecting") this.endCall(room, "connect_failed");
    }, this.config.mediaConnectTimeoutMs);
    call.timer.unref();
    for (const id of room.members) {
      this.clients.get(id)?.send({ type: "call_accepted", callMode: call.mode, initiator: id === call.caller });
    }
  }

  private onCallDecline(client: Client): void {
    const me = client.user.id;
    const room = this.roomOf.get(me);
    const call = room?.call;
    if (!room || !call || call.state !== "ringing") return;
    if (call.caller === me) return this.endCall(room, { [me]: "ended", [room.peerOf(me)]: "peer_ended" });
    this.endCall(room, { [me]: "declined", [call.caller]: "peer_declined" });
  }

  private onCallEnd(client: Client): void {
    const me = client.user.id;
    const room = this.roomOf.get(me);
    if (!room?.call) return;
    if (room.isCallSession) {
      // The whole session was the call.
      return this.endRoom(room, { [me]: "you_left", [room.peerOf(me)]: "peer_left" });
    }
    this.endCall(room, { [me]: "ended", [room.peerOf(me)]: "peer_ended" });
  }

  /** Turns the camera on or off for both: an audio call becomes a video call and the rate follows. */
  private onCallSwitch(client: Client, m: Record<string, unknown>): void {
    const room = this.roomOf.get(client.user.id);
    const call = room?.call;
    const callMode = m.callMode;
    if (!room || !call || call.state === "ringing" || !isCallMode(callMode) || callMode === call.mode) return;
    const rate = this.config.ratesPaise[callMode];
    if (rate > 0 && this.store.balance(client.user.id) < rate) {
      return this.error(client, "insufficient_balance", `You need at least one minute's balance (${rupees(rate)}) for video.`);
    }
    call.mode = callMode;
    if (call.state === "active") this.rerate(room);
    this.sendBoth(room, { type: "call_mode", callMode, ratePaisePerMinute: rate }, (id) => ({
      by: id === client.user.id ? "me" : "peer",
    }));
  }

  private endCall(room: Room, reason: CallEndReason | Record<string, CallEndReason>): void {
    const call = room.call;
    if (!call) return;
    if (call.timer) clearTimeout(call.timer);
    room.call = null;
    room.mediaUp.clear();
    if (room.state === "live") this.rerate(room);
    for (const id of room.members) {
      const r = typeof reason === "string" ? reason : (reason[id] ?? "ended");
      this.clients.get(id)?.send({ type: "call_ended", reason: r, callMode: call.mode });
    }
  }

  // ---- billing ---------------------------------------------------------

  /** What a minute costs right now: the call rate while a call is connected, else the session's own rate. */
  private billedMode(room: Room): Mode {
    if (room.call?.state === "active") return room.call.mode;
    return room.isCallSession ? room.mode : "chat";
  }

  private goLive(room: Room): void {
    if (room.state === "ended") return;
    room.state = "live";
    this.store.recordSessionLive(room.id);
    this.startPeriod(room);
  }

  /** The rate changed (a call connected, dropped or switched to video): settle the current period and start a new one. */
  private rerate(room: Room): void {
    if (room.state !== "live") return;
    this.stopBilling(room, Date.now());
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
    const billedMode = this.billedMode(room);
    const rate = this.config.ratesPaise[billedMode];
    let ms = this.billingPeriodMs;
    const short: string[] = [];
    if (rate > 0) {
      for (const id of room.members) {
        const affordable = Math.floor((this.store.balance(id) * MINUTE_MS) / rate);
        if (affordable <= 0) short.push(id);
        ms = Math.min(ms, affordable);
      }
    }
    if (short.length > 0) {
      // In a chat, running out during a call only ends the call if the chat itself is still affordable.
      if (!room.isCallSession && room.call?.state === "active") {
        const chatRate = this.config.ratesPaise.chat;
        const canChat = room.members.every((id) => chatRate === 0 || this.store.balance(id) >= Math.ceil(chatRate / 60));
        if (canChat) {
          const reasons: Record<string, CallEndReason> = {};
          for (const id of room.members) reasons[id] = short.includes(id) ? "insufficient_balance" : "peer_insufficient_balance";
          return this.endCall(room, reasons);
        }
      }
      return this.endForBalance(room, short);
    }

    const seq = ++room.seq;
    const charges = new Map<string, number>();
    for (const id of room.members) charges.set(id, Math.ceil((rate * ms) / MINUTE_MS));
    const ok = this.store.chargeAll(
      room.members.map((id) => ({
        userId: id,
        amountPaise: charges.get(id)!,
        ref: `${room.id}:${id}:${seq}`,
        note: `${label(billedMode)} with ${this.clients.get(room.peerOf(id))?.user.nickname ?? "partner"}`,
      })),
      now,
    );
    if (!ok) {
      // Balance changed between the check and the charge (e.g. another device). Re-check who is short.
      const nowShort = room.members.filter((id) => this.store.balance(id) < charges.get(id)!);
      return this.endForBalance(room, nowShort.length ? nowShort : [...room.members]);
    }
    room.period = { seq, startedAt: now, ms, ratePaise: rate, billedMode, charges };
    for (const id of room.members) {
      const balance = this.store.balance(id);
      const secondsLeft = rate > 0 ? Math.floor((ms + Math.floor((balance * MINUTE_MS) / rate)) / 1000) : null;
      this.clients.get(id)?.send({
        type: "billing",
        state: "live",
        balancePaise: balance,
        chargedPaise: charges.get(id),
        ratePaisePerMinute: rate,
        billedMode,
        secondsLeft,
      });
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
      const refund = Math.min(charged, Math.floor((p.ratePaise * unused) / MINUTE_MS));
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
    room.call = null;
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
    if (this.media) {
      const media = this.media;
      const t = setTimeout(() => media.deleteRoom(room.id), MEDIA_GRACE_MS);
      t.unref();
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
    const me = client.user.id;
    const room = this.roomOf.get(me);
    if (!room || room.state === "ended") return this.error(client, "not_in_session", "You're not connected to anyone.");
    const kind = m.kind === undefined ? "text" : m.kind;
    const clientId = typeof m.clientId === "string" ? m.clientId.slice(0, 64) : null;
    let body: Record<string, unknown>;
    if (kind === "text") {
      const text = typeof m.text === "string" ? m.text.trim() : "";
      if (!text) return;
      if (text.length > MAX_CHAT_CHARS) return this.error(client, "too_long", `Messages can be up to ${MAX_CHAT_CHARS} characters.`);
      body = { kind, text };
    } else if (kind === "image" || kind === "voice") {
      const mediaId = typeof m.mediaId === "string" ? m.mediaId : "";
      const rec = this.media?.get(mediaId);
      // Only media this person uploaded in this very session can be shared here.
      if (!rec || rec.roomId !== room.id || rec.owner !== me || rec.kind !== kind) {
        return this.error(client, "bad_media", "That photo or voice note isn't available. Try sending it again.");
      }
      body = { kind, mediaId, contentType: rec.contentType, sizeBytes: rec.sizeBytes };
      if (kind === "voice") body.durationMs = clampInt(m.durationMs, 0, 10 * MINUTE_MS);
      if (kind === "image") {
        body.width = clampInt(m.width, 0, 10_000);
        body.height = clampInt(m.height, 0, 10_000);
      }
    } else {
      return this.error(client, "bad_message", "Messages are text, image or voice.");
    }
    if (!this.takeChatToken(me)) return this.error(client, "rate_limited", "You're sending messages too fast.");
    const out = { id: randomUUID(), sentAt: Date.now(), ...body };
    client.send({ type: "chat", from: "me", clientId, ...out });
    this.clients.get(room.peerOf(me))?.send({ type: "chat", from: "peer", ...out });
  }

  /** Delivery and read ticks: the partner's app says it received or showed these messages. */
  private onReceipt(client: Client, m: Record<string, unknown>): void {
    const status = m.status;
    if (status !== "delivered" && status !== "read") return;
    const ids = (Array.isArray(m.ids) ? m.ids : []).filter((x): x is string => typeof x === "string" && x.length <= 64).slice(0, MAX_RECEIPT_IDS);
    if (ids.length === 0) return;
    this.relay(client, { type: "receipt", status, ids });
  }

  private onSignal(client: Client, m: Record<string, unknown>): void {
    const room = this.roomOf.get(client.user.id);
    // Signalling only flows while a call is accepted (or the audio/video session is connecting).
    if (!room || !room.call || room.call.state === "ringing" || room.state === "ended") return;
    const data = m.data;
    if (typeof data !== "object" || data === null) return;
    const d = data as Record<string, unknown>;
    const kind = d.kind;
    if (kind === "media_state") {
      // One person's own camera/mic state. Rebuilt here and stamped with the sender, so the partner's app
      // applies it to that person only and can drop anything that isn't from this session.
      if (typeof d.video !== "boolean" || typeof d.audio !== "boolean") return;
      const out = {
        kind: "media_state",
        senderId: client.user.id,
        sessionId: room.id,
        video: d.video,
        audio: d.audio,
        facing: typeof d.facing === "string" && FACINGS.has(d.facing) ? d.facing : "front",
      };
      this.clients.get(room.peerOf(client.user.id))?.send({ type: "signal", data: out });
      return;
    }
    if (kind !== "offer" && kind !== "answer" && kind !== "ice" && kind !== "restart") return;
    if (JSON.stringify(data).length > MAX_SIGNAL_BYTES) return this.error(client, "too_large", "Signal too large.");
    this.clients.get(room.peerOf(client.user.id))?.send({ type: "signal", data });
  }

  private relay(client: Client, message: object): void {
    const room = this.roomOf.get(client.user.id);
    if (!room || room.state === "ended") return;
    this.clients.get(room.peerOf(client.user.id))?.send(message);
  }

  private sendBoth(room: Room, message: object, per?: (id: string) => object): void {
    for (const id of room.members) this.clients.get(id)?.send(per ? { ...message, ...per(id) } : message);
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

function rupees(paise: number): string {
  return paise % 100 === 0 ? `₹${paise / 100}` : `₹${(paise / 100).toFixed(2)}`;
}

function activityOf(v: unknown): "typing" | "recording" | "idle" {
  return v === "recording" || v === "idle" ? v : "typing";
}

function clampInt(v: unknown, min: number, max: number): number {
  const n = typeof v === "number" && Number.isFinite(v) ? Math.round(v) : 0;
  return Math.min(max, Math.max(min, n));
}
