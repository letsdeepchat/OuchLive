import { createHmac, randomUUID } from "node:crypto";
import { createServer, type IncomingMessage, type Server, type ServerResponse } from "node:http";
import { WebSocketServer, type WebSocket } from "ws";
import { ageOn, parseBirthDate } from "./age.ts";
import type { Config } from "./config.ts";
import { type Client, Hub, type HubOptions } from "./live.ts";
import { allowedType, isMediaKind, looksLike, type MediaStore } from "./media.ts";
import { GatewayError, type PaymentProvider } from "./payments.ts";
import type { Store } from "./store.ts";
import { ApiError, type User, isIdentity } from "./types.ts";

const MAX_BODY = 16 * 1024;
const NICK = /^[\p{L}\p{N} _.-]{2,20}$/u;
const COUNTRY = /^[A-Z]{2}$/;

export interface App {
  server: Server;
  hub: Hub;
  close(): Promise<void>;
}

function publicUser(u: User, balancePaise: number) {
  return {
    id: u.id,
    nickname: u.nickname,
    birthDate: u.birthDate,
    identity: u.identity,
    country: u.country,
    createdAt: u.createdAt,
    balancePaise,
  };
}

async function readRaw(req: IncomingMessage, limit: number): Promise<Buffer> {
  const declared = Number(req.headers["content-length"] ?? 0);
  if (declared > limit) throw new ApiError(413, "too_large", "That file is too large.");
  const chunks: Buffer[] = [];
  let size = 0;
  for await (const chunk of req) {
    size += (chunk as Buffer).length;
    if (size > limit) throw new ApiError(413, "too_large", "That file is too large.");
    chunks.push(chunk as Buffer);
  }
  return Buffer.concat(chunks);
}

async function readBody(req: IncomingMessage): Promise<string> {
  return (await readRaw(req, MAX_BODY)).toString("utf8");
}

/** Turns a gateway refusal into a message the person (and whoever runs the server) can act on. */
function paymentError(e: GatewayError): ApiError {
  if (e.status === 401) {
    return new ApiError(502, "gateway_auth", "Payments are misconfigured on the server: Razorpay rejected its API keys. Please try again later.");
  }
  if (e.status >= 500) return new ApiError(502, "gateway_unavailable", "The payment gateway is having trouble. Please try again in a minute.");
  return new ApiError(502, "gateway_error", `The payment gateway refused this: ${e.description}`);
}

function parseJson(raw: string): Record<string, unknown> {
  if (!raw) return {};
  try {
    const v = JSON.parse(raw);
    if (typeof v === "object" && v !== null && !Array.isArray(v)) return v as Record<string, unknown>;
  } catch {
    // fall through
  }
  throw new ApiError(400, "bad_json", "Body must be a JSON object.");
}

function send(res: ServerResponse, status: number, body: unknown): void {
  const json = JSON.stringify(body);
  res.writeHead(status, { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" });
  res.end(json);
}

function bearer(req: IncomingMessage): string | null {
  const h = req.headers.authorization;
  if (!h || !h.startsWith("Bearer ")) return null;
  return h.slice(7).trim() || null;
}

export function turnCredentials(secret: string, userId: string, ttlSeconds: number, now = Date.now()) {
  // coturn "REST API" shared-secret scheme (use-auth-secret / static-auth-secret).
  const username = `${Math.floor(now / 1000) + ttlSeconds}:${userId}`;
  const credential = createHmac("sha1", secret).update(username).digest("base64");
  return { username, credential };
}

export function createApp(
  store: Store,
  config: Config,
  provider: PaymentProvider | null,
  hubOptions: HubOptions = {},
  media: MediaStore | null = null,
): App {
  const iceServers = (userId: string): object[] => {
    const servers: object[] = [{ urls: config.stunUrls }];
    if (config.turnUrls.length && config.turnSecret) {
      servers.push({ urls: config.turnUrls, ...turnCredentials(config.turnSecret, userId, config.turnTtlSeconds) });
    } else if (config.turnUrls.length && config.turnUsername && config.turnCredential) {
      servers.push({ urls: config.turnUrls, username: config.turnUsername, credential: config.turnCredential });
    }
    return servers;
  };
  const hub = new Hub(store, config, { iceServers, media, ...hubOptions });
  const registrations = new Map<string, number[]>();

  function clientIp(req: IncomingMessage): string {
    if (config.trustProxy) {
      const fwd = req.headers["x-forwarded-for"];
      const first = (Array.isArray(fwd) ? fwd[0] : fwd)?.split(",")[0]?.trim();
      if (first) return first;
    }
    return req.socket.remoteAddress ?? "unknown";
  }

  function authed(req: IncomingMessage): User {
    const token = bearer(req);
    const user = token ? store.userForToken(token) : null;
    if (!user) throw new ApiError(401, "unauthorized", "Sign in again.");
    return user;
  }

  async function route(req: IncomingMessage, res: ServerResponse): Promise<void> {
    const url = new URL(req.url ?? "/", "http://localhost");
    const path = url.pathname;
    const method = req.method ?? "GET";

    if (method === "GET" && path === "/healthz") return send(res, 200, { ok: true, ...hub.stats() });

    if (method === "GET" && path === "/v1/config") {
      return send(res, 200, {
        ratesPaisePerMinute: config.ratesPaise,
        signupCreditPaise: config.signupCreditPaise,
        regionalTimeoutMs: config.regionalTimeoutMs,
        payments: provider
          ? { provider: provider.name, enabled: true, minPaise: config.topupMinPaise, maxPaise: config.topupMaxPaise, packsPaise: config.topupPacksPaise }
          : { provider: null, enabled: false },
      });
    }

    if (method === "POST" && path === "/v1/auth/register") {
      const ip = clientIp(req);
      const hourAgo = Date.now() - 3_600_000;
      const recent = (registrations.get(ip) ?? []).filter((t) => t > hourAgo);
      if (recent.length >= config.registerPerIpPerHour) {
        throw new ApiError(429, "rate_limited", "Too many sign-ups from this network. Try again later.");
      }
      const b = parseJson(await readBody(req));
      const nickname = typeof b.nickname === "string" ? b.nickname.trim() : "";
      const birthDate = typeof b.birthDate === "string" ? b.birthDate.trim() : "";
      const country = typeof b.country === "string" ? b.country.trim().toUpperCase() : "";
      if (!NICK.test(nickname)) throw new ApiError(400, "bad_nickname", "Nickname must be 2 to 20 letters, digits or spaces.");
      const dob = parseBirthDate(birthDate);
      if (!dob) throw new ApiError(400, "bad_birth_date", "Enter your birth date as DD/MM/YYYY.");
      if (ageOn(dob, new Date()) < config.minAge) throw new ApiError(403, "underage", `You must be ${config.minAge} or older.`);
      if (!isIdentity(b.identity)) throw new ApiError(400, "bad_identity", "Choose Alpha, Beta or Lambda.");
      if (!COUNTRY.test(country)) throw new ApiError(400, "bad_country", "Country must be a two-letter code.");
      const { user, token } = store.createUser({ nickname, birthDate, identity: b.identity, country }, config.signupCreditPaise);
      recent.push(Date.now());
      registrations.set(ip, recent);
      return send(res, 201, { token, user: publicUser(user, store.balance(user.id)) });
    }

    if (method === "GET" && path === "/v1/me") {
      const u = authed(req);
      return send(res, 200, { user: publicUser(u, store.balance(u.id)) });
    }

    if (method === "PATCH" && path === "/v1/me") {
      const u = authed(req);
      const b = parseJson(await readBody(req));
      const patch: { nickname?: string; identity?: User["identity"]; country?: string } = {};
      if (b.nickname !== undefined) {
        const n = typeof b.nickname === "string" ? b.nickname.trim() : "";
        if (!NICK.test(n)) throw new ApiError(400, "bad_nickname", "Nickname must be 2 to 20 letters, digits or spaces.");
        patch.nickname = n;
      }
      if (b.identity !== undefined) {
        if (!isIdentity(b.identity)) throw new ApiError(400, "bad_identity", "Choose Alpha, Beta or Lambda.");
        patch.identity = b.identity;
      }
      if (b.country !== undefined) {
        const c = typeof b.country === "string" ? b.country.trim().toUpperCase() : "";
        if (!COUNTRY.test(c)) throw new ApiError(400, "bad_country", "Country must be a two-letter code.");
        patch.country = c;
      }
      // Birth date is fixed at sign-up: it gates 18+ access.
      const updated = store.updateUser(u.id, patch);
      return send(res, 200, { user: publicUser(updated, store.balance(u.id)) });
    }

    if (method === "DELETE" && path === "/v1/me") {
      const u = authed(req);
      store.deleteUser(u.id);
      return send(res, 200, { deleted: true });
    }

    if (method === "GET" && path === "/v1/wallet") {
      const u = authed(req);
      const limit = Math.min(100, Math.max(1, Number(url.searchParams.get("limit") ?? 50) || 50));
      return send(res, 200, { balancePaise: store.balance(u.id), entries: store.ledger(u.id, limit), orders: store.listOrders(u.id, limit) });
    }

    if (method === "GET" && path === "/v1/rtc/ice-servers") {
      const u = authed(req);
      return send(res, 200, { iceServers: iceServers(u.id) });
    }

    if (method === "POST" && path === "/v1/payments/orders") {
      const u = authed(req);
      if (!provider) throw new ApiError(503, "payments_disabled", "Payments aren't set up yet.");
      const b = parseJson(await readBody(req));
      const amount = Number(b.amountPaise);
      if (!Number.isInteger(amount) || amount < config.topupMinPaise || amount > config.topupMaxPaise || amount % 100 !== 0) {
        throw new ApiError(400, "bad_amount", `Choose a whole-rupee amount between ₹${config.topupMinPaise / 100} and ₹${config.topupMaxPaise / 100}.`);
      }
      let orderId: string;
      try {
        ({ orderId } = await provider.createOrder({ amountPaise: amount, receipt: randomUUID().slice(0, 32), userId: u.id }));
      } catch (e) {
        if (e instanceof GatewayError) {
          console.error("payment order failed", e.status, e.gatewayCode, e.description);
          throw paymentError(e);
        }
        throw e;
      }
      store.createOrder({ orderId, userId: u.id, provider: provider.name, amountPaise: amount });
      return send(res, 201, { orderId, amountPaise: amount, currency: "INR", provider: provider.name, publicKey: provider.publicKey });
    }

    if (method === "POST" && path === "/v1/payments/confirm") {
      const u = authed(req);
      if (!provider) throw new ApiError(503, "payments_disabled", "Payments aren't set up yet.");
      const b = parseJson(await readBody(req));
      const orderId = typeof b.orderId === "string" ? b.orderId : "";
      const paymentId = typeof b.paymentId === "string" ? b.paymentId : "";
      const signature = typeof b.signature === "string" ? b.signature : "";
      const order = store.getOrder(orderId);
      if (!order || order.userId !== u.id) throw new ApiError(404, "no_order", "Payment order not found.");
      if (order.status === "paid") return send(res, 200, { status: "credited", balancePaise: store.balance(u.id) });
      if (!paymentId || !signature) throw new ApiError(400, "bad_payment", "Missing payment details.");
      let result: "captured" | "pending" | "failed";
      try {
        result = await provider.verifyPayment({ orderId, paymentId, signature, amountPaise: order.amountPaise });
      } catch (e) {
        if (e instanceof GatewayError) {
          // Can't ask the gateway right now. Not a failure: the webhook or a later check settles it.
          console.error("payment lookup failed", e.status, e.gatewayCode, e.description);
          return send(res, 202, { status: "pending", balancePaise: store.balance(u.id) });
        }
        throw e;
      }
      if (result === "failed") store.markOrderFailed(orderId);
      if (result === "captured") {
        store.creditVerifiedPayment(orderId, paymentId);
        return send(res, 200, { status: "credited", balancePaise: store.balance(u.id) });
      }
      if (result === "failed") throw new ApiError(402, "payment_not_verified", "We couldn't verify this payment. If money left your account, it will be refunded by your bank.");
      return send(res, 202, { status: "pending", balancePaise: store.balance(u.id) });
    }

    const orderMatch = /^\/v1\/payments\/orders\/([A-Za-z0-9_-]{1,64})$/.exec(path);
    if (method === "GET" && orderMatch) {
      const u = authed(req);
      const order = store.getOrder(orderMatch[1]!);
      if (!order || order.userId !== u.id) throw new ApiError(404, "no_order", "Payment order not found.");
      return send(res, 200, { orderId: order.orderId, status: order.status, amountPaise: order.amountPaise, balancePaise: store.balance(u.id) });
    }

    if (method === "POST" && path === "/v1/payments/webhook") {
      if (!provider) throw new ApiError(503, "payments_disabled", "Payments aren't set up yet.");
      const raw = await readBody(req);
      const sig = req.headers["x-razorpay-signature"];
      const event = provider.parseWebhook(raw, Array.isArray(sig) ? sig[0] : sig);
      if (!event) throw new ApiError(400, "bad_signature", "Invalid signature.");
      if (event.kind === "captured") {
        const order = store.getOrder(event.orderId);
        // Only credit orders we created, for exactly the amount we asked for.
        if (order && order.amountPaise === event.amountPaise && event.currency === "INR") {
          store.creditVerifiedPayment(event.orderId, event.paymentId);
        }
      } else if (event.kind === "failed") {
        store.markOrderFailed(event.orderId);
      }
      return send(res, 200, { ok: true });
    }

    if (method === "POST" && path === "/v1/media") {
      const u = authed(req);
      if (!media) throw new ApiError(503, "media_disabled", "Photos and voice notes aren't available on this server.");
      const session = hub.sessionOf(u.id);
      if (!session) throw new ApiError(409, "not_in_session", "You can only share photos and voice notes while connected to someone.");
      const kind = url.searchParams.get("kind");
      if (!isMediaKind(kind)) throw new ApiError(400, "bad_kind", "kind must be image or voice.");
      const contentType = String(req.headers["content-type"] ?? "").split(";")[0]!.trim().toLowerCase();
      if (!allowedType(kind, contentType)) throw new ApiError(415, "bad_type", kind === "image" ? "Send a JPEG, PNG or WebP photo." : "Unsupported voice note format.");
      const limit = kind === "image" ? config.maxImageBytes : config.maxVoiceBytes;
      const data = await readRaw(req, limit);
      if (!looksLike(kind, data)) throw new ApiError(415, "bad_type", "That file doesn't look like a " + (kind === "image" ? "photo." : "voice note."));
      const rec = media.save({ roomId: session.id, owner: u.id, members: session.members, kind, contentType, data });
      return send(res, 201, { mediaId: rec.id, kind, contentType, sizeBytes: rec.sizeBytes });
    }

    const mediaMatch = /^\/v1\/media\/([0-9a-f-]{36})$/.exec(path);
    if (method === "GET" && mediaMatch) {
      const u = authed(req);
      const rec = media?.get(mediaMatch[1]!);
      // Only the two people in the session that shared it; anyone else gets a plain 404.
      if (!rec || !rec.members.includes(u.id)) throw new ApiError(404, "not_found", "Not found.");
      const data = media!.read(rec.id);
      if (!data) throw new ApiError(404, "not_found", "Not found.");
      res.writeHead(200, { "content-type": rec.contentType, "content-length": data.length, "cache-control": "private, max-age=600" });
      res.end(data);
      return;
    }

    throw new ApiError(404, "not_found", "Not found.");
  }

  const server = createServer((req, res) => {
    route(req, res).catch((e: unknown) => {
      if (e instanceof ApiError) return send(res, e.status, { error: { code: e.code, message: e.message } });
      console.error("request failed", req.method, req.url, e);
      send(res, 500, { error: { code: "internal", message: "Something went wrong. Please try again." } });
    });
  });

  const wss = new WebSocketServer({ noServer: true, maxPayload: 128 * 1024 });
  server.on("upgrade", (req, socket, head) => {
    const url = new URL(req.url ?? "/", "http://localhost");
    const token = bearer(req);
    const user = url.pathname === "/v1/live" && token ? store.userForToken(token) : null;
    if (!user) {
      socket.write("HTTP/1.1 401 Unauthorized\r\nConnection: close\r\n\r\n");
      socket.destroy();
      return;
    }
    wss.handleUpgrade(req, socket, head, (ws) => attach(ws, user));
  });

  function attach(ws: WebSocket, user: User): void {
    let alive = true;
    const client: Client = {
      user,
      send(message) {
        if (ws.readyState === ws.OPEN) ws.send(JSON.stringify(message));
      },
      close(code, reason) {
        ws.close(code, reason);
      },
    };
    hub.connect(client);
    ws.on("pong", () => (alive = true));
    const heartbeat = setInterval(() => {
      if (!alive) {
        // No pong since the last ping: the network is gone. End the session for the partner now.
        hub.disconnect(client);
        ws.terminate();
        return;
      }
      alive = false;
      ws.ping();
    }, config.heartbeatMs);
    ws.on("message", (data, isBinary) => {
      if (isBinary) return;
      let msg: unknown;
      try {
        msg = JSON.parse(data.toString());
      } catch {
        return client.send({ type: "error", code: "bad_json", message: "Messages must be JSON." });
      }
      hub.handle(client, msg);
    });
    ws.on("close", () => {
      clearInterval(heartbeat);
      hub.disconnect(client);
    });
    ws.on("error", () => ws.terminate());
  }

  return {
    server,
    hub,
    close: () =>
      new Promise<void>((resolve) => {
        hub.shutdown();
        for (const ws of wss.clients) ws.terminate();
        wss.close();
        server.close(() => resolve());
        server.closeAllConnections();
      }),
  };
}
