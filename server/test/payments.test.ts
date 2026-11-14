import assert from "node:assert/strict";
import type { AddressInfo } from "node:net";
import { after, before, test } from "node:test";
import { loadConfig } from "../src/config.ts";
import { hmacHex, RazorpayProvider } from "../src/payments.ts";
import { createApp, type App } from "../src/server.ts";
import { Store } from "../src/store.ts";

const KEY = "rzp_test_key";
const SECRET = "test_secret";
const WEBHOOK = "test_webhook_secret";

/** Stands in for api.razorpay.com. */
const payments = new Map<string, { status: string; order_id: string; amount: number; currency: string }>();
let orderSeq = 0;
const fakeFetch: typeof fetch = async (input, init) => {
  const url = String(input);
  const auth = new Headers(init?.headers).get("authorization");
  assert.equal(auth, "Basic " + Buffer.from(`${KEY}:${SECRET}`).toString("base64"));
  if (url.endsWith("/orders") && init?.method === "POST") {
    return Response.json({ id: `order_${++orderSeq}` });
  }
  const m = /\/payments\/(.+)$/.exec(url);
  if (m) {
    const p = payments.get(decodeURIComponent(m[1]!));
    return p ? Response.json(p) : new Response("{}", { status: 404 });
  }
  return new Response("{}", { status: 404 });
};

let app: App;
let store: Store;
let base: string;
let token: string;
let userId: string;

before(async () => {
  store = new Store(":memory:");
  const provider = new RazorpayProvider({ keyId: KEY, keySecret: SECRET, webhookSecret: WEBHOOK, fetchImpl: fakeFetch });
  app = createApp(store, { ...loadConfig(), signupCreditPaise: 1_000_000 }, provider);
  await new Promise<void>((r) => app.server.listen(0, "127.0.0.1", r));
  base = `http://127.0.0.1:${(app.server.address() as AddressInfo).port}`;
  const res = await fetch(`${base}/v1/auth/register`, {
    method: "POST",
    body: JSON.stringify({ nickname: "payer", birthDate: "10/10/1995", identity: "beta", country: "IN" }),
  });
  const j = (await res.json()) as any;
  token = j.token;
  userId = j.user.id;
});

after(async () => {
  await app.close();
  store.close();
});

async function call(method: string, path: string, body?: object, headers: Record<string, string> = {}) {
  const res = await fetch(base + path, {
    method,
    headers: { authorization: `Bearer ${token}`, ...headers },
    body: body ? JSON.stringify(body) : undefined,
  });
  return { status: res.status, json: (await res.json()) as any };
}

test("orders are created on the server with a server-checked amount", async () => {
  assert.equal((await call("POST", "/v1/payments/orders", { amountPaise: 5 })).status, 400);
  assert.equal((await call("POST", "/v1/payments/orders", { amountPaise: 10050 })).status, 400);
  const r = await call("POST", "/v1/payments/orders", { amountPaise: 50_000 });
  assert.equal(r.status, 201);
  assert.equal(r.json.publicKey, KEY);
  assert.equal(JSON.stringify(r.json).includes(SECRET), false, "secret never leaves the server");
});

test("a forged success callback credits nothing", async () => {
  const { json } = await call("POST", "/v1/payments/orders", { amountPaise: 50_000 });
  const before = store.balance(userId);
  const r = await call("POST", "/v1/payments/confirm", { orderId: json.orderId, paymentId: "pay_fake", signature: "deadbeef" });
  assert.equal(r.status, 402);
  assert.equal(store.balance(userId), before);
});

test("a correctly signed but uncaptured payment stays pending until the webhook confirms it", async () => {
  const { json } = await call("POST", "/v1/payments/orders", { amountPaise: 20_000 });
  const orderId = json.orderId as string;
  payments.set("pay_A", { status: "authorized", order_id: orderId, amount: 20_000, currency: "INR" });
  const before = store.balance(userId);
  const sig = hmacHex(SECRET, `${orderId}|pay_A`);
  const r = await call("POST", "/v1/payments/confirm", { orderId, paymentId: "pay_A", signature: sig });
  assert.equal(r.status, 202);
  assert.equal(r.json.status, "pending");
  assert.equal(store.balance(userId), before);

  const body = JSON.stringify({
    event: "payment.captured",
    payload: { payment: { entity: { id: "pay_A", order_id: orderId, amount: 20_000, currency: "INR", status: "captured" } } },
  });
  const bad = await fetch(`${base}/v1/payments/webhook`, { method: "POST", body, headers: { "x-razorpay-signature": "nope" } });
  assert.equal(bad.status, 400);
  assert.equal(store.balance(userId), before);
  const ok = await fetch(`${base}/v1/payments/webhook`, { method: "POST", body, headers: { "x-razorpay-signature": hmacHex(WEBHOOK, body) } });
  assert.equal(ok.status, 200);
  assert.equal(store.balance(userId), before + 20_000);
  // Delivered twice: still credited once.
  await fetch(`${base}/v1/payments/webhook`, { method: "POST", body, headers: { "x-razorpay-signature": hmacHex(WEBHOOK, body) } });
  assert.equal(store.balance(userId), before + 20_000);
  assert.equal((await call("GET", `/v1/payments/orders/${orderId}`)).json.status, "paid");
});

test("a captured payment for the wrong amount is rejected; the right one credits exactly once", async () => {
  const { json } = await call("POST", "/v1/payments/orders", { amountPaise: 30_000 });
  const orderId = json.orderId as string;
  payments.set("pay_low", { status: "captured", order_id: orderId, amount: 100, currency: "INR" });
  const before = store.balance(userId);
  const low = await call("POST", "/v1/payments/confirm", { orderId, paymentId: "pay_low", signature: hmacHex(SECRET, `${orderId}|pay_low`) });
  assert.equal(low.status, 402);

  payments.set("pay_B", { status: "captured", order_id: orderId, amount: 30_000, currency: "INR" });
  const sig = hmacHex(SECRET, `${orderId}|pay_B`);
  const r1 = await call("POST", "/v1/payments/confirm", { orderId, paymentId: "pay_B", signature: sig });
  const r2 = await call("POST", "/v1/payments/confirm", { orderId, paymentId: "pay_B", signature: sig });
  assert.equal(r1.json.status, "credited");
  assert.equal(r2.json.status, "credited");
  assert.equal(store.balance(userId), before + 30_000);
});

test("another user's order can't be confirmed", async () => {
  const { json } = await call("POST", "/v1/payments/orders", { amountPaise: 10_000 });
  const other = await fetch(`${base}/v1/auth/register`, {
    method: "POST",
    body: JSON.stringify({ nickname: "other", birthDate: "10/10/1995", identity: "alpha", country: "IN" }),
  });
  const otherToken = ((await other.json()) as any).token;
  const res = await fetch(`${base}/v1/payments/confirm`, {
    method: "POST",
    headers: { authorization: `Bearer ${otherToken}` },
    body: JSON.stringify({ orderId: json.orderId, paymentId: "x", signature: "y" }),
  });
  assert.equal(res.status, 404);
});

test("small custom amounts work: ₹5 and ₹10 create orders for exactly that many paise", async () => {
  for (const rupees of [1, 5, 10, 137]) {
    const r = await call("POST", "/v1/payments/orders", { amountPaise: rupees * 100 });
    assert.equal(r.status, 201, JSON.stringify(r.json));
    assert.equal(r.json.amountPaise, rupees * 100);
    assert.equal(r.json.currency, "INR");
  }
  // Below ₹1, fractions of a rupee and above the maximum are refused with a clear message.
  for (const bad of [0, 50, 550, 5_000_100]) {
    const r = await call("POST", "/v1/payments/orders", { amountPaise: bad });
    assert.equal(r.status, 400);
    assert.match(r.json.error.message, /between ₹1 and ₹/);
  }
});

test("a ₹5 top-up is credited end to end and shows in the wallet history", async () => {
  const before = store.balance(userId);
  const { json } = await call("POST", "/v1/payments/orders", { amountPaise: 500 });
  payments.set("pay_five", { status: "captured", order_id: json.orderId, amount: 500, currency: "INR" });
  const sig = hmacHex(SECRET, `${json.orderId}|pay_five`);
  const r = await call("POST", "/v1/payments/confirm", { orderId: json.orderId, paymentId: "pay_five", signature: sig });
  assert.equal(r.status, 200);
  assert.equal(r.json.status, "credited");
  assert.equal(r.json.balancePaise, before + 500);
  const w = await call("GET", "/v1/wallet");
  assert.equal(w.json.balancePaise, before + 500);
  assert.equal(w.json.entries[0].kind, "topup");
  assert.equal(w.json.entries[0].amountPaise, 500);
  const order = w.json.orders.find((o: any) => o.orderId === json.orderId);
  assert.equal(order.status, "paid");
  assert.equal(order.amountPaise, 500);
});

test("a payment the gateway rejects is marked failed in the history", async () => {
  const { json } = await call("POST", "/v1/payments/orders", { amountPaise: 1000 });
  const r = await call("POST", "/v1/payments/confirm", { orderId: json.orderId, paymentId: "pay_x", signature: "bad" });
  assert.equal(r.status, 402);
  const w = await call("GET", "/v1/wallet");
  assert.equal(w.json.orders.find((o: any) => o.orderId === json.orderId).status, "failed");
});

test("gateway errors are explained instead of a generic 'Something went wrong'", async () => {
  const cases: [number, object, string, RegExp][] = [
    [401, { error: { code: "BAD_REQUEST_ERROR", description: "Authentication failed" } }, "gateway_auth", /rejected its API keys/],
    [400, { error: { code: "BAD_REQUEST_ERROR", description: "Order amount less than minimum amount allowed" } }, "gateway_error", /minimum amount allowed/],
    [503, {}, "gateway_unavailable", /having trouble/],
  ];
  for (const [status, body, code, message] of cases) {
    const failing = new RazorpayProvider({
      keyId: KEY,
      keySecret: SECRET,
      webhookSecret: WEBHOOK,
      fetchImpl: async () => Response.json(body, { status }),
    });
    const s2 = new Store(":memory:");
    const a2 = createApp(s2, { ...loadConfig(), signupCreditPaise: 0 }, failing);
    await new Promise<void>((r) => a2.server.listen(0, "127.0.0.1", r));
    const b2 = `http://127.0.0.1:${(a2.server.address() as AddressInfo).port}`;
    const reg = (await (
      await fetch(`${b2}/v1/auth/register`, {
        method: "POST",
        body: JSON.stringify({ nickname: "p2", birthDate: "10/10/1995", identity: "beta", country: "IN" }),
      })
    ).json()) as any;
    const res = await fetch(`${b2}/v1/payments/orders`, {
      method: "POST",
      headers: { authorization: `Bearer ${reg.token}` },
      body: JSON.stringify({ amountPaise: 500 }),
    });
    const j = (await res.json()) as any;
    assert.equal(res.status, 502);
    assert.equal(j.error.code, code);
    assert.match(j.error.message, message);
    assert.doesNotMatch(j.error.message, /Something went wrong/);
    await a2.close();
    s2.close();
  }
});
