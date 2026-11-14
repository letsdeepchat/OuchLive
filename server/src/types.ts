export const MODES = ["chat", "audio", "video"] as const;
export type Mode = (typeof MODES)[number];

/** Alpha = men, Beta = women, Lambda = LGBTQ+. */
export const IDENTITIES = ["alpha", "beta", "lambda"] as const;
export type Identity = (typeof IDENTITIES)[number];

export function isMode(v: unknown): v is Mode {
  return typeof v === "string" && (MODES as readonly string[]).includes(v);
}

export function isIdentity(v: unknown): v is Identity {
  return typeof v === "string" && (IDENTITIES as readonly string[]).includes(v);
}

export interface User {
  id: string;
  nickname: string;
  birthDate: string;
  identity: Identity;
  country: string;
  createdAt: number;
}

export type EndReason =
  | "you_left"
  | "peer_left"
  | "peer_disconnected"
  | "you_disconnected"
  | "insufficient_balance"
  | "peer_insufficient_balance"
  | "connect_failed"
  | "connection_lost"
  | "reported"
  | "peer_reported"
  | "server_shutdown";

export type CallMode = "audio" | "video";

export function isCallMode(v: unknown): v is CallMode {
  return v === "audio" || v === "video";
}

/** Why an in-chat call stopped while the chat itself carries on. */
export type CallEndReason =
  | "ended"
  | "peer_ended"
  | "declined"
  | "peer_declined"
  | "no_answer"
  | "connect_failed"
  | "connection_lost"
  | "insufficient_balance"
  | "peer_insufficient_balance";

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  constructor(status: number, code: string, message: string) {
    super(message);
    this.status = status;
    this.code = code;
  }
}
