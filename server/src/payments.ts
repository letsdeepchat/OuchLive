import { createHmac, timingSafeEqual } from "node:crypto";

/**
 * A payment gateway. The server is the only party that decides a payment succeeded:
 * the app's "success" callback is treated as a hint to go and check, never as proof.
 */
export interface PaymentProvider {
  readonly name: string;
  /** Public key the app needs to open the gateway's checkout (never a secret). */
  readonly publicKey: string;
  createOrder(input: { amountPaise: number; receipt: string; userId: string }): Promise<{ orderId: string }>;
  /**
   * Verifies a payment reported by the app for an order. Resolves "captured" only when the
   * gateway itself confirms the money was captured for this order, in INR, for this amount.
   */
  verifyPayment(input: {
    orderId: string;
    paymentId: string;
    signature: string;
    amountPaise: number;
  }): Promise<"captured" | "pending" | "failed">;
  /** Verifies and parses a webhook. Returns null if the signature doesn't match. */
  parseWebhook(rawBody: string, signatureHeader: string | undefined): WebhookEvent | null;
}

export type WebhookEvent =
  | { kind: "captured"; orderId: string; paymentId: string; amountPaise: number; currency: string }
  | { kind: "failed"; orderId: string }
  | { kind: "ignored" };

/** The gateway refused a request. `description` is the gateway's own explanation, safe to show. */
export class GatewayError extends Error {
  readonly status: number;
  readonly gatewayCode: string;
  readonly description: string;
  constructor(status: number, gatewayCode: string, description: string) {
    super(`gateway error ${status} ${gatewayCode}: ${description}`);
    this.status = status;
    this.gatewayCode = gatewayCode;
    this.description = description;
  }
}

async function gatewayError(res: Response): Promise<GatewayError> {
  let code = "";
  let description = "";
  try {
    const body = (await res.json()) as { error?: { code?: unknown; description?: unknown } };
    code = typeof body.error?.code === "string" ? body.error.code : "";
    description = typeof body.error?.description === "string" ? body.error.description : "";
  } catch {
    // not JSON
  }
  return new GatewayError(res.status, code || `HTTP_${res.status}`, description || `HTTP ${res.status}`);
}

function safeEqualHex(a: string, b: string): boolean {
  const ba = Buffer.from(a, "utf8");
  const bb = Buffer.from(b, "utf8");
  return ba.length === bb.length && timingSafeEqual(ba, bb);
}

export function hmacHex(secret: string, data: string): string {
  return createHmac("sha256", secret).update(data).digest("hex");
}

/**
 * Razorpay. The app opens Razorpay Checkout with the order id; on Android its UPI flow
 * hands off to the user's UPI app (Google Pay, PhonePe, Paytm, BHIM...) through an intent.
 * Docs: https://razorpay.com/docs/payments/server-integration/nodejs/
 */
export class RazorpayProvider implements PaymentProvider {
  readonly name = "razorpay";
  readonly publicKey: string;
  private readonly keySecret: string;
  private readonly webhookSecret: string;
  private readonly baseUrl: string;
  private readonly fetchImpl: typeof fetch;

  constructor(opts: { keyId: string; keySecret: string; webhookSecret: string; baseUrl?: string; fetchImpl?: typeof fetch }) {
    this.publicKey = opts.keyId;
    this.keySecret = opts.keySecret;
    this.webhookSecret = opts.webhookSecret;
    this.baseUrl = opts.baseUrl ?? "https://api.razorpay.com/v1";
    this.fetchImpl = opts.fetchImpl ?? fetch;
  }

  private auth(): string {
    return "Basic " + Buffer.from(`${this.publicKey}:${this.keySecret}`).toString("base64");
  }

  async createOrder(input: { amountPaise: number; receipt: string; userId: string }): Promise<{ orderId: string }> {
    const res = await this.fetchImpl(`${this.baseUrl}/orders`, {
      method: "POST",
      headers: { authorization: this.auth(), "content-type": "application/json" },
      body: JSON.stringify({
        amount: input.amountPaise,
        currency: "INR",
        receipt: input.receipt,
        notes: { user_id: input.userId },
      }),
      signal: AbortSignal.timeout(15_000),
    });
    if (!res.ok) throw await gatewayError(res);
    const body = (await res.json()) as { id?: unknown };
    if (typeof body.id !== "string") throw new Error("Razorpay order response had no id");
    return { orderId: body.id };
  }

  async verifyPayment(input: { orderId: string; paymentId: string; signature: string; amountPaise: number }) {
    // 1. The checkout signature proves the payment id belongs to our order.
    const expected = hmacHex(this.keySecret, `${input.orderId}|${input.paymentId}`);
    if (!safeEqualHex(expected, input.signature)) return "failed" as const;

    // 2. Ask Razorpay for the payment itself: it must be captured, for this order, in INR, for this amount.
    const res = await this.fetchImpl(`${this.baseUrl}/payments/${encodeURIComponent(input.paymentId)}`, {
      headers: { authorization: this.auth() },
      signal: AbortSignal.timeout(15_000),
    });
    if (!res.ok) throw await gatewayError(res);
    const p = (await res.json()) as { status?: string; order_id?: string; amount?: number; currency?: string };
    if (p.order_id !== input.orderId || p.amount !== input.amountPaise || p.currency !== "INR") return "failed" as const;
    if (p.status === "captured") return "captured" as const;
    if (p.status === "failed" || p.status === "refunded") return "failed" as const;
    // "created" or "authorized": the webhook will tell us when it's captured.
    return "pending" as const;
  }

  parseWebhook(rawBody: string, signatureHeader: string | undefined): WebhookEvent | null {
    if (!signatureHeader) return null;
    if (!safeEqualHex(hmacHex(this.webhookSecret, rawBody), signatureHeader)) return null;
    let event: {
      event?: string;
      payload?: { payment?: { entity?: { id?: string; order_id?: string; amount?: number; currency?: string; status?: string } } };
    };
    try {
      event = JSON.parse(rawBody);
    } catch {
      return null;
    }
    const p = event.payload?.payment?.entity;
    if ((event.event === "payment.captured" || event.event === "order.paid") && p?.id && p.order_id && p.status === "captured") {
      return { kind: "captured", orderId: p.order_id, paymentId: p.id, amountPaise: Number(p.amount), currency: String(p.currency) };
    }
    if (event.event === "payment.failed" && p?.order_id) return { kind: "failed", orderId: p.order_id };
    return { kind: "ignored" };
  }
}
