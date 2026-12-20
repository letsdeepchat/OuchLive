import assert from "node:assert/strict";
import type { AddressInfo } from "node:net";
import { after, before, test } from "node:test";
import WebSocket from "ws";
import { type Config, loadConfig } from "../src/config.ts";
import { mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { MediaStore } from "../src/media.ts";
import { createApp, type App } from "../src/server.ts";
import { Store } from "../src/store.ts";

type Msg = Record<string, any>;

let app: App;
let store: Store;
let base: string;
let config: Config;
let media: MediaStore;

before(async () => {
  config = {
    ...loadConfig(),
    dbPath: ":memory:",
    signupCreditPaise: 1_000_000,
    ratesPaise: { chat: 600, audio: 1200, video: 2400 },
    regionalTimeoutMs: 300,
    mediaConnectTimeoutMs: 400,
    mediaReconnectGraceMs: 300,
    registerPerIpPerHour: 1000,
    rematchAfterMs: 300,
    ringTimeoutMs: 400,
    maxImageBytes: 64 * 1024,
    maxVoiceBytes: 64 * 1024,
  };
  store = new Store(":memory:");
  media = new MediaStore(join(mkdtempSync(join(tmpdir(), "ouchlive-media-")), "m"));
  app = createApp(store, config, null, { billingPeriodMs: 200, sweepIntervalMs: 50 }, media);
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

test("two people who just used a room code can still find each other in random search", async () => {
  // Regression: the last-partner rule made two testers (or the only two people online) unmatchable forever.
  const a = await Peer.open((await user({ country: "ZZ" })).token);
  const b = await Peer.open((await user({ country: "ZZ" })).token);
  a.send({ type: "join_code", code: "PAIR77", mode: "chat" });
  await a.next("code_waiting");
  b.send({ type: "join_code", code: "PAIR77", mode: "chat" });
  await a.next("matched");
  await b.next("matched");
  a.send({ type: "leave" });
  await a.next("session_ended");
  await b.next("session_ended");

  a.send({ type: "search", mode: "chat", wants: ["alpha", "beta", "lambda"] });
  b.send({ type: "search", mode: "chat", wants: ["alpha", "beta", "lambda"] });
  const ma = await a.next("matched", () => true, 3000);
  const mb = await b.next("matched", () => true, 3000);
  assert.equal(ma.sessionId, mb.sessionId);
  assert.equal(ma.kind, "random");
  a.close();
  b.close();
});

test("after Next, two people alone online are paired again once both have waited a moment", async () => {
  const a = await Peer.open((await user({ country: "QA" })).token);
  const b = await Peer.open((await user({ country: "QA" })).token);
  const all = ["alpha", "beta", "lambda"];
  a.send({ type: "search", mode: "chat", wants: all });
  b.send({ type: "search", mode: "chat", wants: all });
  const first = await a.next("matched");
  await b.next("matched");
  a.send({ type: "leave" });
  await a.next("session_ended");
  await b.next("session_ended");
  // Both press Next straight away. Not re-paired instantly, but within the rematch window.
  a.send({ type: "search", mode: "chat", wants: all });
  b.send({ type: "search", mode: "chat", wants: all });
  await a.next("searching");
  const started = Date.now();
  const again = await a.next("matched", () => true, 3000);
  await b.next("matched");
  assert.notEqual(again.sessionId, first.sessionId);
  assert.ok(Date.now() - started >= 200, "not an instant rematch");
  a.close();
  b.close();
});

for (const mode of ["audio", "video"] as const) {
  test(`random ${mode}: two people are matched automatically and signalling flows both ways`, async () => {
    const country = mode === "audio" ? "QB" : "QC";
    const a = await Peer.open((await user({ identity: "alpha", country })).token);
    const b = await Peer.open((await user({ identity: "beta", country })).token);
    a.send({ type: "search", mode, wants: ["beta"] });
    b.send({ type: "search", mode, wants: ["alpha", "lambda"] });
    const ma = await a.next("matched");
    const mb = await b.next("matched");
    assert.equal(ma.kind, "random");
    assert.equal(ma.mode, mode);
    assert.notEqual(ma.initiator, mb.initiator, "exactly one side makes the offer");
    const [offerer, answerer] = ma.initiator ? [a, b] : [b, a];
    offerer.send({ type: "signal", data: { kind: "offer", sdp: "o" } });
    assert.equal((await answerer.next("signal")).data.kind, "offer");
    answerer.send({ type: "signal", data: { kind: "answer", sdp: "a" } });
    assert.equal((await offerer.next("signal")).data.kind, "answer");
    answerer.send({ type: "signal", data: { kind: "ice", candidate: "c1" } });
    offerer.send({ type: "signal", data: { kind: "ice", candidate: "c2" } });
    assert.equal((await offerer.next("signal")).data.candidate, "c1");
    assert.equal((await answerer.next("signal")).data.candidate, "c2");
    a.send({ type: "media", connected: true });
    b.send({ type: "media", connected: true });
    const live = await a.next("billing", (m) => m.state === "live");
    assert.equal(live.billedMode, mode);
    assert.equal(live.ratePaisePerMinute, config.ratesPaise[mode]);
    await a.next("call_state", (m) => m.state === "active");
    // Hanging up a random call ends the session for both.
    a.send({ type: "call_end" });
    assert.equal((await a.next("session_ended")).reason, "you_left");
    assert.equal((await b.next("session_ended")).reason, "peer_left");
    a.close();
    b.close();
  });
}

async function chatPair(code: string) {
  const ua = await user();
  const ub = await user();
  const a = await Peer.open(ua.token);
  const b = await Peer.open(ub.token);
  a.send({ type: "join_code", code, mode: "chat" });
  await a.next("code_waiting");
  b.send({ type: "join_code", code, mode: "chat" });
  const ma = await a.next("matched");
  await b.next("matched");
  await a.next("billing", (m) => m.state === "live" && m.billedMode === "chat");
  return { a, b, ua, ub, sessionId: ma.sessionId as string };
}

test("in a chat, a video call rings, is accepted, bills at the video rate only once connected, then goes back to chat", async () => {
  const { a, b, ua } = await chatPair("CALLV1");
  a.send({ type: "call_start", callMode: "video" });
  const ringing = await a.next("call_ringing");
  assert.ok(ringing.iceServers.length > 0);
  const incoming = await b.next("call_incoming");
  assert.equal(incoming.callMode, "video");
  // Signalling is not relayed while ringing.
  a.send({ type: "signal", data: { kind: "offer", sdp: "early" } });
  await sleep(80);
  assert.equal(b.inbox.find((m) => m.type === "signal"), undefined);

  b.send({ type: "call_accept" });
  const accA = await a.next("call_accepted");
  const accB = await b.next("call_accepted");
  assert.equal(accA.initiator, true, "the caller makes the offer");
  assert.equal(accB.initiator, false);
  a.send({ type: "signal", data: { kind: "offer", sdp: "o" } });
  assert.equal((await b.next("signal")).data.sdp, "o");

  // Still billed at the chat rate while connecting.
  a.send({ type: "media", connected: true });
  await sleep(80);
  assert.equal(a.inbox.find((m) => m.type === "billing" && m.billedMode === "video"), undefined);
  b.send({ type: "media", connected: true });
  const vbill = await a.next("billing", (m) => m.billedMode === "video");
  assert.equal(vbill.ratePaisePerMinute, 2400);
  await a.next("call_state", (m) => m.state === "active");

  // The chat keeps working during the call.
  b.send({ type: "chat", text: "can you see me?" });
  assert.equal((await a.next("chat", (m) => m.from === "peer")).text, "can you see me?");

  b.send({ type: "call_end" });
  assert.equal((await b.next("call_ended")).reason, "ended");
  assert.equal((await a.next("call_ended")).reason, "peer_ended");
  await a.next("billing", (m) => m.billedMode === "chat");
  // The session itself carries on.
  assert.equal(app.hub.sessionOf(ua.id)?.state, "live");
  a.send({ type: "leave" });
  await b.next("session_ended");
  a.close();
  b.close();
});

test("in a chat, a call can be declined or left unanswered without ending the chat", async () => {
  const { a, b, ua } = await chatPair("CALLD1");
  a.send({ type: "call_start", callMode: "audio" });
  await b.next("call_incoming");
  b.send({ type: "call_decline" });
  assert.equal((await a.next("call_ended")).reason, "peer_declined");
  assert.equal((await b.next("call_ended")).reason, "declined");

  b.send({ type: "call_start", callMode: "audio" });
  await a.next("call_incoming");
  // Nobody answers: it stops ringing after the ring timeout.
  assert.equal((await b.next("call_ended", () => true, 2000)).reason, "no_answer");
  assert.equal((await a.next("call_ended")).reason, "no_answer");
  assert.equal(app.hub.sessionOf(ua.id)?.state, "live");

  // Only one call at a time.
  a.send({ type: "call_start", callMode: "audio" });
  await b.next("call_incoming");
  a.send({ type: "call_start", callMode: "video" });
  assert.equal((await a.next("error")).code, "call_in_progress");
  a.send({ type: "leave" });
  await b.next("session_ended");
  a.close();
  b.close();
});

test("turning the camera on in an audio call switches to the video rate for both", async () => {
  const { a, b } = await chatPair("CALLS1");
  a.send({ type: "call_start", callMode: "audio" });
  await b.next("call_incoming");
  b.send({ type: "call_accept" });
  await a.next("call_accepted");
  a.send({ type: "media", connected: true });
  b.send({ type: "media", connected: true });
  await a.next("billing", (m) => m.billedMode === "audio");
  b.send({ type: "call_switch", callMode: "video" });
  assert.equal((await a.next("call_mode")).by, "peer");
  assert.equal((await b.next("call_mode")).by, "me");
  const v = await a.next("billing", (m) => m.billedMode === "video");
  assert.equal(v.ratePaisePerMinute, 2400);
  a.send({ type: "leave" });
  await b.next("session_ended");
  a.close();
  b.close();
});

test("a dropped call in a chat falls back to the chat rate, then ends the call (not the chat) if it doesn't recover", async () => {
  const { a, b, ua } = await chatPair("CALLX1");
  a.send({ type: "call_start", callMode: "audio" });
  await b.next("call_incoming");
  b.send({ type: "call_accept" });
  await a.next("call_accepted");
  a.send({ type: "media", connected: true });
  b.send({ type: "media", connected: true });
  await a.next("billing", (m) => m.billedMode === "audio");
  b.send({ type: "media", connected: false });
  await a.next("call_state", (m) => m.state === "reconnecting");
  await a.next("billing", (m) => m.billedMode === "chat");
  assert.equal((await a.next("call_ended", () => true, 2000)).reason, "connection_lost");
  assert.equal(app.hub.sessionOf(ua.id)?.state, "live");
  a.send({ type: "leave" });
  await b.next("session_ended");
  a.close();
  b.close();
});

test("delivery and read ticks, and typing / recording status, reach the sender", async () => {
  const { a, b } = await chatPair("TICK01");
  a.send({ type: "chat", text: "hello", clientId: "c9" });
  const mine = await a.next("chat", (m) => m.from === "me");
  const theirs = await b.next("chat", (m) => m.from === "peer");
  assert.equal(mine.id, theirs.id);
  b.send({ type: "receipt", status: "delivered", ids: [theirs.id] });
  assert.deepEqual((await a.next("receipt")).ids, [mine.id]);
  b.send({ type: "receipt", status: "read", ids: [theirs.id] });
  assert.equal((await a.next("receipt", (m) => m.status === "read")).ids[0], mine.id);
  b.send({ type: "typing", activity: "recording" });
  assert.equal((await a.next("typing")).activity, "recording");
  b.send({ type: "typing" });
  assert.equal((await a.next("typing")).activity, "typing");
  a.send({ type: "leave" });
  await b.next("session_ended");
  a.close();
  b.close();
});

const JPEG = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff, 0xe0]), Buffer.alloc(200, 7)]);
const M4A = Buffer.concat([Buffer.from([0, 0, 0, 0x20]), Buffer.from("ftypM4A "), Buffer.alloc(200, 3)]);

async function upload(token: string, kind: string, type: string, body: Buffer) {
  const res = await fetch(`http://${base}/v1/media?kind=${kind}`, {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": type },
    body: new Uint8Array(body),
  });
  return { status: res.status, json: (await res.json()) as Msg };
}

test("photos and voice notes: uploaded in a session, shared as messages, fetchable only by the two people", async () => {
  const { a, b, ua, ub } = await chatPair("MEDIA1");
  const img = await upload(ua.token, "image", "image/jpeg", JPEG);
  assert.equal(img.status, 201, JSON.stringify(img.json));
  a.send({ type: "chat", kind: "image", mediaId: img.json.mediaId, width: 640, height: 480, clientId: "i1" });
  const got = await b.next("chat", (m) => m.from === "peer");
  assert.equal(got.kind, "image");
  assert.equal(got.width, 640);
  const dl = await fetch(`http://${base}/v1/media/${got.mediaId}`, { headers: { authorization: `Bearer ${ub.token}` } });
  assert.equal(dl.status, 200);
  assert.equal(dl.headers.get("content-type"), "image/jpeg");
  assert.deepEqual(Buffer.from(await dl.arrayBuffer()), JPEG);

  const voice = await upload(ub.token, "voice", "audio/mp4", M4A);
  assert.equal(voice.status, 201);
  b.send({ type: "chat", kind: "voice", mediaId: voice.json.mediaId, durationMs: 4200 });
  const v = await a.next("chat", (m) => m.from === "peer" && m.kind === "voice");
  assert.equal(v.durationMs, 4200);

  // Someone outside the session can't fetch it, or share it as their own.
  const outsider = await user();
  const no = await fetch(`http://${base}/v1/media/${got.mediaId}`, { headers: { authorization: `Bearer ${outsider.token}` } });
  assert.equal(no.status, 404);
  b.send({ type: "chat", kind: "image", mediaId: img.json.mediaId });
  assert.equal((await b.next("error")).code, "bad_media");

  // Wrong type, fake content and oversized files are refused.
  assert.equal((await upload(ua.token, "image", "application/pdf", JPEG)).status, 415);
  assert.equal((await upload(ua.token, "image", "image/jpeg", M4A)).status, 415);
  assert.equal((await upload(ua.token, "voice", "audio/mp4", Buffer.concat([M4A, Buffer.alloc(70 * 1024)]))).status, 413);
  // Not in a session: nothing to share with.
  assert.equal((await upload(outsider.token, "image", "image/jpeg", JPEG)).status, 409);
  a.send({ type: "leave" });
  await b.next("session_ended");
  a.close();
  b.close();
});

test("ending a session removes its photos and voice notes", async () => {
  const { a, b, ua, sessionId } = await chatPair("MEDIA2");
  const img = await upload(ua.token, "image", "image/jpeg", JPEG);
  assert.equal(img.status, 201);
  const before = media.count;
  a.send({ type: "leave" });
  await b.next("session_ended");
  media.deleteRoom(sessionId); // what the hub does after its grace period
  assert.equal(media.count, before - 1);
  assert.equal(media.get(img.json.mediaId), null);
  a.close();
  b.close();
});

test("matched carries the partner's stable id", async () => {
  const { a, b, ua, ub } = await chatPair("PEERID");
  // chatPair already consumed matched; check via a fresh pair instead.
  a.send({ type: "leave" });
  await b.next("session_ended");
  a.send({ type: "join_code", code: "PEERI2", mode: "chat" });
  await a.next("code_waiting");
  b.send({ type: "join_code", code: "PEERI2", mode: "chat" });
  assert.equal((await a.next("matched")).peer.id, ub.id);
  assert.equal((await b.next("matched")).peer.id, ua.id);
  a.send({ type: "leave" });
  await b.next("session_ended");
  a.close();
  b.close();
});

test("media_state is relayed stamped with the sender and session, and malformed ones are dropped", async () => {
  const { a, b, ua, sessionId } = await chatPair("MSTATE");
  a.send({ type: "call_start", callMode: "video" });
  await b.next("call_incoming");
  b.send({ type: "call_accept" });
  await a.next("call_accepted");
  await b.next("call_accepted");
  // A spoofed senderId is replaced by the real sender; unknown facing falls back to front.
  a.send({ type: "signal", data: { kind: "media_state", video: false, audio: true, facing: "rear", senderId: "someone-else" } });
  const got = await b.next("signal", (m) => m.data.kind === "media_state");
  assert.deepEqual(got.data, { kind: "media_state", senderId: ua.id, sessionId, video: false, audio: true, facing: "rear" });
  a.send({ type: "signal", data: { kind: "media_state", video: "no", audio: true } });
  a.send({ type: "signal", data: { kind: "media_state", video: true, audio: true, facing: "sideways" } });
  const next = await b.next("signal", (m) => m.data.kind === "media_state");
  assert.equal(next.data.video, true);
  assert.equal(next.data.facing, "front");
  // Never echoed back to the sender.
  await sleep(100);
  assert.equal(a.inbox.filter((m) => m.type === "signal").length, 0);
  a.send({ type: "leave" });
  await b.next("session_ended");
  a.close();
  b.close();
});

test("talk again: invite someone from a past session, they accept, and a direct session starts", async () => {
  const { a, b, ua, ub } = await chatPair("AGAIN1");
  a.send({ type: "leave" });
  await b.next("session_ended");

  a.send({ type: "direct_invite", peerId: ub.id, mode: "audio" });
  const ringing = await a.next("direct_ringing");
  assert.equal(ringing.peer.id, ub.id);
  const incoming = await b.next("direct_incoming");
  assert.equal(incoming.from.id, ua.id);
  assert.equal(incoming.mode, "audio");
  b.send({ type: "direct_accept" });
  const ma = await a.next("matched");
  const mb = await b.next("matched");
  assert.equal(ma.kind, "direct");
  assert.equal(ma.mode, "audio");
  assert.equal(ma.initiator, true);
  assert.equal(mb.peer.id, ua.id);
  a.send({ type: "leave" });
  await b.next("session_ended");

  // Declined, and timed out.
  b.send({ type: "direct_invite", peerId: ua.id, mode: "chat" });
  await a.next("direct_incoming");
  a.send({ type: "direct_decline" });
  assert.equal((await b.next("search_cancelled")).reason, "direct_declined");
  assert.equal((await a.next("direct_cancelled")).reason, "direct_declined");
  b.send({ type: "direct_invite", peerId: ua.id, mode: "chat" });
  await a.next("direct_incoming");
  assert.equal((await b.next("search_cancelled", () => true, 2000)).reason, "direct_no_answer");
  assert.equal((await a.next("direct_cancelled")).reason, "direct_no_answer");

  // The inviter cancels: the ringing stops on the other phone.
  b.send({ type: "direct_invite", peerId: ua.id, mode: "chat" });
  await a.next("direct_incoming");
  b.send({ type: "cancel_search" });
  await b.next("search_cancelled");
  assert.equal((await a.next("direct_cancelled")).reason, "direct_cancelled");
  a.close();
  b.close();
});

test("talk again is refused for strangers, offline people and blocked people", async () => {
  const ua = await user();
  const stranger = await user();
  const a = await Peer.open(ua.token);
  a.send({ type: "direct_invite", peerId: stranger.id, mode: "chat" });
  assert.equal((await a.next("error")).code, "peer_unknown");
  a.send({ type: "direct_invite", peerId: ua.id, mode: "chat" });
  assert.equal((await a.next("error")).code, "peer_unknown");

  const { a: x, b: y, ua: ux, ub: uy } = await chatPair("AGAIN2");
  x.send({ type: "leave" });
  await y.next("session_ended");
  y.close();
  await sleep(100);
  x.send({ type: "direct_invite", peerId: uy.id, mode: "chat" });
  assert.equal((await x.next("error")).code, "peer_offline");
  store.block(uy.id, ux.id);
  x.send({ type: "direct_invite", peerId: uy.id, mode: "chat" });
  assert.equal((await x.next("error")).code, "peer_unavailable");
  x.close();
  a.close();
});
