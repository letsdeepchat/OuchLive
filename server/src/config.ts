import type { Mode } from "./types.ts";

function int(name: string, fallback: number): number {
  const raw = process.env[name];
  if (raw === undefined || raw === "") return fallback;
  const value = Number(raw);
  if (!Number.isInteger(value) || value < 0) throw new Error(`${name} must be a non-negative integer, got "${raw}"`);
  return value;
}

function list(name: string): string[] {
  return (process.env[name] ?? "")
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean);
}

export interface Config {
  port: number;
  dbPath: string;
  /** Wallet credit granted once per new account, in paise. */
  signupCreditPaise: number;
  /** Per-minute rate charged to each participant, in paise. */
  ratesPaise: Record<Mode, number>;
  /** How long a searcher is matched only within their own country before going worldwide. */
  regionalTimeoutMs: number;
  /** Audio/video sessions that don't reach a mutual media connection in this time are closed, unbilled. */
  mediaConnectTimeoutMs: number;
  /** A live audio/video session whose media drops is closed if it doesn't recover in this time. */
  mediaReconnectGraceMs: number;
  roomCodeTtlMs: number;
  /** After "Next", the same two people are not re-paired until both have searched this long. */
  rematchAfterMs: number;
  /** An in-chat call that isn't answered in this time stops ringing. */
  ringTimeoutMs: number;
  /** Where shared photos and voice notes are kept while their session lasts. */
  mediaDir: string;
  maxImageBytes: number;
  maxVoiceBytes: number;
  heartbeatMs: number;
  minAge: number;
  topupMinPaise: number;
  topupMaxPaise: number;
  topupPacksPaise: number[];
  razorpay: { keyId: string; keySecret: string; webhookSecret: string } | null;
  stunUrls: string[];
  turnUrls: string[];
  turnSecret: string;
  /** Fixed credentials for hosted TURN services (Metered, Twilio, Cloudflare...), used when there is no TURN_SECRET. */
  turnUsername: string;
  turnCredential: string;
  turnTtlSeconds: number;
  trustProxy: boolean;
  registerPerIpPerHour: number;
}

export function loadConfig(): Config {
  const keyId = process.env.RAZORPAY_KEY_ID ?? "";
  const keySecret = process.env.RAZORPAY_KEY_SECRET ?? "";
  const webhookSecret = process.env.RAZORPAY_WEBHOOK_SECRET ?? "";
  const stun = list("STUN_URLS");
  return {
    port: int("PORT", 8080),
    dbPath: process.env.DB_PATH ?? "data/ouchlive.db",
    signupCreditPaise: int("SIGNUP_CREDIT_PAISE", 10_000 * 100),
    ratesPaise: {
      chat: int("RATE_CHAT_PAISE_PER_MIN", 100),
      audio: int("RATE_AUDIO_PAISE_PER_MIN", 200),
      video: int("RATE_VIDEO_PAISE_PER_MIN", 400),
    },
    regionalTimeoutMs: int("REGIONAL_TIMEOUT_MS", 15_000),
    mediaConnectTimeoutMs: int("MEDIA_CONNECT_TIMEOUT_MS", 25_000),
    mediaReconnectGraceMs: int("MEDIA_RECONNECT_GRACE_MS", 15_000),
    roomCodeTtlMs: int("ROOM_CODE_TTL_MS", 10 * 60_000),
    rematchAfterMs: int("REMATCH_AFTER_MS", 5_000),
    ringTimeoutMs: int("RING_TIMEOUT_MS", 30_000),
    mediaDir: process.env.MEDIA_DIR ?? "data/media",
    maxImageBytes: int("MAX_IMAGE_BYTES", 3 * 1024 * 1024),
    maxVoiceBytes: int("MAX_VOICE_BYTES", 2 * 1024 * 1024),
    heartbeatMs: int("HEARTBEAT_MS", 15_000),
    minAge: 18,
    // Razorpay's own minimum is ₹1.
    topupMinPaise: int("TOPUP_MIN_PAISE", 1 * 100),
    topupMaxPaise: int("TOPUP_MAX_PAISE", 50_000 * 100),
    topupPacksPaise: [100, 200, 500, 1000, 2000].map((r) => r * 100),
    razorpay: keyId && keySecret && webhookSecret ? { keyId, keySecret, webhookSecret } : null,
    stunUrls: stun.length ? stun : ["stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302", "stun:stun.cloudflare.com:3478"],
    turnUrls: list("TURN_URLS"),
    turnSecret: process.env.TURN_SECRET ?? "",
    turnUsername: process.env.TURN_USERNAME ?? "",
    turnCredential: process.env.TURN_CREDENTIAL ?? "",
    turnTtlSeconds: int("TURN_TTL_SECONDS", 6 * 3600),
    trustProxy: process.env.TRUST_PROXY === "1",
    registerPerIpPerHour: int("REGISTER_PER_IP_PER_HOUR", 5),
  };
}
