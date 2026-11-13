import assert from "node:assert/strict";
import type { AddressInfo } from "node:net";
import { after, before, test } from "node:test";
import WebSocket from "ws";
import { type Config, loadConfig } from "../src/config.ts";
import { createApp, type App } from "../src/server.ts";
import { Store } from "../src/store.ts";

type Msg = Record<string, any>;

let app: App;
let store: Store;
let base: string;
let config: Config;

before(async () => {
  config = {
    ...loadConfig(),
    dbPath: ":memory:",
    signupCreditPaise: 1_000_000,
    ratesPaise: { chat: 600, audio: 600, video: 600 },
    regionalTimeoutMs: 300,
    mediaConnectTimeoutMs: 400,
    mediaReconnectGraceMs: 300,
    registerPerIpPerHour: 1000,
  };
  store = new Store(":memory:");
  app = createApp(store, config, null, { billingPeriodMs: 200, sweepIntervalMs: 50 });
  await new Promise<void>((r) => app.server.listen(0, "127.0.0.1", r));
  base = `127.0.0.1:${(app.server.address() as AddressInfo).port}`;
});

after(async () => {
  await app.close();
  store.close();
});

async function register(body: Msg): Promise<{ status: number; json: Msg }> {
  const res = await fetch(`http://${base}/v1/auth/register`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify(body),
  });
  return { status: res.status, json: (await res.json()) as Msg };
}

let n = 0;
async function user(over: Msg = {}): Promise<{ token: string; id: string }> {
  const r = await register({ nickname: `user${++n}`, birthDate: "01/01/1990", identity: "alpha", country: "IN", ...over });
  assert.equal(r.status, 201, JSON.stringify(r.json));
  return { token: r.json.token, id: r.json.user.id };
}

class Peer {
  ws: WebSocket;
  inbox: Msg[] = [];
  waiters: { pred: (m: Msg) => boolean; resolve: (m: Msg) => void }[] = [];
  constructor(token: string) {
    this.ws = new WebSocket(`ws://${base}/v1/live`, { headers: { authorization: `Bearer ${token}` } });
    this.ws.on("message", (d) => {
      const m = JSON.parse(d.toString()) as Msg;
      const i = this.waiters.findIndex((w) => w.pred(m));
      if (i >= 0) this.waiters.splice(i, 1)[0]!.resolve(m);
      else this.inbox.push(m);
    });
  }
  static async open(token: string): Promise<Peer> {
    const p = new Peer(token);
    await p.next("hello");
    return p;
  }
  send(m: Msg) {
    this.ws.send(JSON.stringify(m));
  }
  next(type: string, pred: (m: Msg) => boolean = () => true, ms = 3000): Promise<Msg> {
    const match = (m: Msg) => m.type === type && pred(m);
    const i = this.inbox.findIndex(match);
    if (i >= 0) return Promise.resolve(this.inbox.splice(i, 1)[0]!);
    return new Promise((resolve, reject) => {
      const w = { pred: match, resolve };
      this.waiters.push(w);
      setTimeout(() => {
        const k = this.waiters.indexOf(w);
        if (k >= 0) {
          this.waiters.splice(k, 1);
          reject(new Error(`timed out waiting for ${type}; inbox=${JSON.stringify(this.inbox)}`));
        }
      }, ms);
    });
  }
  close() {
    this.ws.close();
  }
}

const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));

test("signup credits ₹10,000 once and rejects under-18s", async () => {
  const u = await user();
  assert.equal(store.balance(u.id), 1_000_000);
  const ledger = store.ledger(u.id, 10);
  assert.equal(ledger.length, 1);
  assert.equal(ledger[0]!.kind, "signup_credit");

  const year = new Date().getUTCFullYear() - 17;
  const minor = await register({ nickname: "kid", birthDate: `01/01/${year}`, identity: "beta", country: "IN" });
  assert.equal(minor.status, 403);
  assert.equal(minor.json.error.code, "underage");
});

test("websocket rejects missing or bad tokens", async () => {
  const ws = new WebSocket(`ws://${base}/v1/live`, { headers: { authorization: "Bearer nope" } });
  const err = await new Promise<Error>((r) => ws.on("error", r));
  assert.match(err.message, /401/);
});

test("random chat pairs two people, relays both ways, bills only while connected and ends for the partner", async () => {
  const a = await Peer.open((await user({ identity: "alpha" })).token);
  const b = await Peer.open((await user({ identity: "beta" })).token);
  a.send({ type: "search", mode: "chat", wants: ["beta"] });
  await a.next("searching");
  b.send({ type: "search", mode: "chat", wants: ["alpha"] });
  const ma = await a.next("matched");
  const mb = await b.next("matched");
  assert.equal(ma.sessionId, mb.sessionId);
  assert.equal(ma.initiator, true);
  assert.equal(mb.initiator, false);
  assert.equal(ma.peer.identity, "beta");
  assert.equal(mb.peer.identity, "alpha");

  a.send({ type: "chat", text: "hi from a", clientId: "c1" });
  const echo = await a.next("chat");
  assert.equal(echo.from, "me");
  assert.equal(echo.clientId, "c1");
  const got = await b.next("chat");
  assert.equal(got.from, "peer");
  assert.equal(got.text, "hi from a");
  b.send({ type: "chat", text: "hi from b" });
  assert.equal((await a.next("chat", (m) => m.from === "peer")).text, "hi from b");

  await a.next("billing", (m) => m.state === "live");
  await sleep(450);
  a.send({ type: "leave" });
  const endA = await a.next("session_ended");
  const endB = await b.next("session_ended");
  assert.equal(endA.reason, "you_left");
  assert.equal(endB.reason, "peer_left");
  // ~450ms connected at ₹6/min = 4.5 paise, charged per started period then refunded for unused time.
  const spentA = 1_000_000 - endA.balancePaise;
  assert.ok(spentA >= 3 && spentA <= 7, `spent ${spentA}`);
  assert.equal(1_000_000 - endB.balancePaise, spentA);
  a.close();
  b.close();
});

test("searching and ringing are never billed", async () => {
  const ua = await user();
  const ub = await user({ country: "US" });
  const a = await Peer.open(ua.token);
  a.send({ type: "search", mode: "audio", wants: ["alpha"] });
  await sleep(250);
  a.send({ type: "cancel_search" });
  await a.next("search_cancelled");

  // Matched for audio, but media never connects: closed as connect_failed, nothing charged.
  const b = await Peer.open(ub.token);
  a.send({ type: "join_code", code: "RING01", mode: "audio" });
  await a.next("code_waiting");
  b.send({ type: "join_code", code: "ring01", mode: "audio" });
  await a.next("matched");
  await b.next("matched");
  a.send({ type: "media", connected: true }); // only one side
  const end = await a.next("session_ended", () => true, 2000);
  assert.equal(end.reason, "connect_failed");
  assert.equal(store.balance(ua.id), 1_000_000);
  assert.equal(store.balance(ub.id), 1_000_000);
  a.close();
  b.close();
});

test("audio billing starts only when both sides report media, and pauses when media drops", async () => {
  const ua = await user();
  const ub = await user();
  const a = await Peer.open(ua.token);
  const b = await Peer.open(ub.token);
  a.send({ type: "join_code", code: "CALL22", mode: "audio" });
  await a.next("code_waiting");
  b.send({ type: "join_code", code: "CALL22", mode: "audio" });
  const ma = await a.next("matched");
  await b.next("matched");
  assert.ok(Array.isArray(ma.iceServers) && ma.iceServers.length > 0);

  // Signalling is relayed only to the partner.
  a.send({ type: "signal", data: { kind: "offer", sdp: "v=0..." } });
  assert.equal((await b.next("signal")).data.kind, "offer");
  b.send({ type: "signal", data: { kind: "answer", sdp: "v=0..." } });
  assert.equal((await a.next("signal")).data.kind, "answer");

  a.send({ type: "media", connected: true });
  await sleep(150);
  assert.equal(store.balance(ua.id), 1_000_000, "not billed until both are connected");
  b.send({ type: "media", connected: true });
  await a.next("billing", (m) => m.state === "live");
  b.send({ type: "media", connected: false });
  await a.next("billing", (m) => m.state === "paused");
  const pausedBalance = store.balance(ua.id);
  await sleep(150);
  assert.equal(store.balance(ua.id), pausedBalance, "not billed while paused");
  b.send({ type: "media", connected: true });
  await a.next("billing", (m) => m.state === "live");
  b.close();
  const end = await a.next("session_ended");
  assert.equal(end.reason, "peer_disconnected");
  a.close();
});

test("session ends cleanly when a wallet reaches zero", async () => {
  const ua = await user();
  const ub = await user();
  const a = await Peer.open(ua.token);
  const b = await Peer.open(ub.token);
  a.send({ type: "join_code", code: "ZERO1", mode: "chat" });
  await a.next("code_waiting");
  b.send({ type: "join_code", code: "ZERO1", mode: "chat" });
  await a.next("matched");
  await a.next("billing", (m) => m.state === "live");
  // Drain ua down to 10 paise mid-session: at ₹6/min that is one more second of chat.
  const drain = store.balance(ua.id) - 10;
  store.chargeAll([{ userId: ua.id, amountPaise: drain, ref: "test-drain", note: "test" }]);
  const warn = await a.next("low_balance");
  assert.ok(warn.secondsLeft <= 1);
  const endA = await a.next("session_ended", () => true, 4000);
  const endB = await b.next("session_ended", () => true, 4000);
  assert.equal(endA.reason, "insufficient_balance");
  assert.equal(endB.reason, "peer_insufficient_balance");
  assert.equal(store.balance(ua.id), 0);
  // The partner paid for exactly the same connected time.
  assert.equal(1_000_000 - store.balance(ub.id), 1_000_000 - drain);

  // With an empty wallet you can't start another session.
  a.send({ type: "search", mode: "chat", wants: ["alpha"] });
  assert.equal((await a.next("error")).code, "insufficient_balance");
  a.close();
  b.close();
});

test("room codes: a third person can't join, mismatched modes are refused", async () => {
  const [p1, p2, p3] = await Promise.all([user(), user(), user()]);
  const a = await Peer.open(p1.token);
  const b = await Peer.open(p2.token);
  const c = await Peer.open(p3.token);
  a.send({ type: "create_code", mode: "video" });
  const { code } = await a.next("code_waiting");
  assert.match(code, /^[A-Z0-9]{6}$/);
  b.send({ type: "join_code", code, mode: "chat" });
  assert.equal((await b.next("error")).code, "code_mode_mismatch");
  b.send({ type: "join_code", code, mode: "video" });
  await a.next("matched");
  await b.next("matched");
  // The code is used up: c waits on it alone rather than joining a's room.
  c.send({ type: "join_code", code, mode: "video" });
  await c.next("code_waiting");
  assert.deepEqual(app.hub.stats().rooms >= 1, true);
  for (const p of [a, b, c]) p.close();
});

test("one person is never in two sessions; a new connection replaces the old one", async () => {
  const ua = await user();
  const ub = await user();
  const a1 = await Peer.open(ua.token);
  const b = await Peer.open(ub.token);
  a1.send({ type: "join_code", code: "DUPE1", mode: "chat" });
  await a1.next("code_waiting");
  b.send({ type: "join_code", code: "DUPE1", mode: "chat" });
  await b.next("matched");
  b.send({ type: "search", mode: "chat", wants: ["alpha"] });
  assert.equal((await b.next("error")).code, "already_in_session");

  const a2 = await Peer.open(ua.token);
  assert.equal((await b.next("session_ended")).reason, "peer_disconnected");
  for (const p of [a1, a2, b]) p.close();
});

test("regional first, then worldwide after the timeout", async () => {
  const a = await Peer.open((await user({ identity: "lambda", country: "IN" })).token);
  const b = await Peer.open((await user({ identity: "lambda", country: "BR" })).token);
  a.send({ type: "search", mode: "video", wants: ["lambda"] });
  b.send({ type: "search", mode: "video", wants: ["lambda"] });
  await a.next("searching", (m) => m.phase === "regional");
  await sleep(100);
  assert.equal(a.inbox.find((m) => m.type === "matched"), undefined, "no cross-country match before timeout");
  const started = Date.now();
  await a.next("searching", (m) => m.phase === "global", 2000);
  const m = await a.next("matched", () => true, 2000);
  assert.ok(Date.now() - started >= 150);
  assert.equal(m.peer.country, "BR");
  a.close();
  b.close();
});

test("reporting ends the session and blocks the pair from rematching", async () => {
  const ua = await user({ identity: "beta" });
  const ub = await user({ identity: "beta" });
  const a = await Peer.open(ua.token);
  const b = await Peer.open(ub.token);
  a.send({ type: "search", mode: "chat", wants: ["beta"] });
  b.send({ type: "search", mode: "chat", wants: ["beta"] });
  await a.next("matched");
  await b.next("matched");
  a.send({ type: "report", reason: "abuse" });
  assert.equal((await a.next("session_ended")).reason, "reported");
  await b.next("session_ended");
  assert.equal(store.isBlockedEitherWay(ua.id, ub.id), true);
  a.close();
  b.close();
});
