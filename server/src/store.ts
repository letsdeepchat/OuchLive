import { DatabaseSync } from "node:sqlite";
import { mkdirSync } from "node:fs";
import { dirname } from "node:path";
import { createHash, randomBytes, randomUUID } from "node:crypto";
import type { Identity, Mode, User } from "./types.ts";

const SCHEMA = `
PRAGMA journal_mode = WAL;
PRAGMA foreign_keys = ON;
PRAGMA busy_timeout = 5000;

CREATE TABLE IF NOT EXISTS users (
  id          TEXT PRIMARY KEY,
  nickname    TEXT NOT NULL,
  birth_date  TEXT NOT NULL,
  identity    TEXT NOT NULL CHECK (identity IN ('alpha','beta','lambda')),
  country     TEXT NOT NULL,
  created_at  INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS tokens (
  token_hash  TEXT PRIMARY KEY,
  user_id     TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at  INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS wallets (
  user_id        TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  balance_paise  INTEGER NOT NULL CHECK (balance_paise >= 0)
);

-- Every balance change is a ledger row. (kind, ref) is unique, which makes
-- signup credit, top-ups and call charges idempotent.
CREATE TABLE IF NOT EXISTS ledger (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id       TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  amount_paise  INTEGER NOT NULL,
  kind          TEXT NOT NULL,
  ref           TEXT NOT NULL,
  note          TEXT NOT NULL DEFAULT '',
  created_at    INTEGER NOT NULL,
  UNIQUE (kind, ref)
);
CREATE INDEX IF NOT EXISTS ledger_user ON ledger(user_id, id DESC);

CREATE TABLE IF NOT EXISTS payment_orders (
  order_id      TEXT PRIMARY KEY,
  user_id       TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  provider      TEXT NOT NULL,
  amount_paise  INTEGER NOT NULL,
  status        TEXT NOT NULL CHECK (status IN ('created','paid','failed')),
  payment_id    TEXT,
  created_at    INTEGER NOT NULL,
  updated_at    INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS sessions (
  id            TEXT PRIMARY KEY,
  mode          TEXT NOT NULL,
  kind          TEXT NOT NULL,
  user_a        TEXT NOT NULL,
  user_b        TEXT NOT NULL,
  created_at    INTEGER NOT NULL,
  live_at       INTEGER,
  ended_at      INTEGER,
  end_reason    TEXT,
  billed_ms     INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS sessions_pair ON sessions(user_a, user_b);

CREATE TABLE IF NOT EXISTS blocks (
  blocker     TEXT NOT NULL,
  blocked     TEXT NOT NULL,
  created_at  INTEGER NOT NULL,
  PRIMARY KEY (blocker, blocked)
);

CREATE TABLE IF NOT EXISTS reports (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  reporter    TEXT NOT NULL,
  reported    TEXT NOT NULL,
  session_id  TEXT NOT NULL,
  reason      TEXT NOT NULL,
  created_at  INTEGER NOT NULL
);
`;

export interface LedgerEntry {
  id: number;
  amountPaise: number;
  kind: string;
  note: string;
  createdAt: number;
}

export interface PaymentOrder {
  orderId: string;
  userId: string;
  provider: string;
  amountPaise: number;
  status: "created" | "paid" | "failed";
  paymentId: string | null;
}

export function hashToken(token: string): string {
  return createHash("sha256").update(token).digest("hex");
}

type Row = Record<string, unknown>;

function toUser(r: Row): User {
  return {
    id: String(r.id),
    nickname: String(r.nickname),
    birthDate: String(r.birth_date),
    identity: r.identity as Identity,
    country: String(r.country),
    createdAt: Number(r.created_at),
  };
}

export class Store {
  readonly db: DatabaseSync;

  constructor(path: string) {
    if (path !== ":memory:") mkdirSync(dirname(path), { recursive: true });
    this.db = new DatabaseSync(path);
    this.db.exec(SCHEMA);
  }

  close(): void {
    this.db.close();
  }

  /** Runs fn inside one SQLite transaction. node:sqlite is synchronous, so nothing interleaves. */
  tx<T>(fn: () => T): T {
    this.db.exec("BEGIN IMMEDIATE");
    try {
      const out = fn();
      this.db.exec("COMMIT");
      return out;
    } catch (e) {
      this.db.exec("ROLLBACK");
      throw e;
    }
  }

  // ---- accounts --------------------------------------------------------

  /** Creates the user, their wallet and the one-off signup credit atomically. Returns a fresh bearer token. */
  createUser(
    input: { nickname: string; birthDate: string; identity: Identity; country: string },
    signupCreditPaise: number,
    now = Date.now(),
  ): { user: User; token: string } {
    const id = randomUUID();
    const token = randomBytes(32).toString("base64url");
    this.tx(() => {
      this.db
        .prepare("INSERT INTO users (id, nickname, birth_date, identity, country, created_at) VALUES (?,?,?,?,?,?)")
        .run(id, input.nickname, input.birthDate, input.identity, input.country, now);
      this.db.prepare("INSERT INTO wallets (user_id, balance_paise) VALUES (?, 0)").run(id);
      this.db.prepare("INSERT INTO tokens (token_hash, user_id, created_at) VALUES (?,?,?)").run(hashToken(token), id, now);
      if (signupCreditPaise > 0) this.applyLedger(id, signupCreditPaise, "signup_credit", id, "Welcome credit", now);
    });
    return { user: this.getUser(id)!, token };
  }

  userForToken(token: string): User | null {
    const r = this.db
      .prepare("SELECT u.* FROM tokens t JOIN users u ON u.id = t.user_id WHERE t.token_hash = ?")
      .get(hashToken(token)) as Row | undefined;
    return r ? toUser(r) : null;
  }

  getUser(id: string): User | null {
    const r = this.db.prepare("SELECT * FROM users WHERE id = ?").get(id) as Row | undefined;
    return r ? toUser(r) : null;
  }

  updateUser(id: string, patch: { nickname?: string; identity?: Identity; country?: string }): User {
    const u = this.getUser(id);
    if (!u) throw new Error("no such user");
    this.db
      .prepare("UPDATE users SET nickname = ?, identity = ?, country = ? WHERE id = ?")
      .run(patch.nickname ?? u.nickname, patch.identity ?? u.identity, patch.country ?? u.country, id);
    return this.getUser(id)!;
  }

  deleteUser(id: string): void {
    this.tx(() => {
      this.db.prepare("DELETE FROM users WHERE id = ?").run(id);
      this.db.prepare("DELETE FROM blocks WHERE blocker = ? OR blocked = ?").run(id, id);
    });
  }

  // ---- wallet ----------------------------------------------------------

  balance(userId: string): number {
    const r = this.db.prepare("SELECT balance_paise FROM wallets WHERE user_id = ?").get(userId) as Row | undefined;
    return r ? Number(r.balance_paise) : 0;
  }

  /**
   * Applies a signed balance change and records it. Must run inside tx().
   * Returns false (and changes nothing) if (kind, ref) was already applied.
   * Throws if a debit would take the balance below zero.
   */
  private applyLedger(userId: string, amountPaise: number, kind: string, ref: string, note: string, now: number): boolean {
    const inserted = this.db
      .prepare("INSERT OR IGNORE INTO ledger (user_id, amount_paise, kind, ref, note, created_at) VALUES (?,?,?,?,?,?)")
      .run(userId, amountPaise, kind, ref, note, now);
    if (Number(inserted.changes) === 0) return false;
    const updated = this.db
      .prepare("UPDATE wallets SET balance_paise = balance_paise + ? WHERE user_id = ? AND balance_paise + ? >= 0")
      .run(amountPaise, userId, amountPaise);
    if (Number(updated.changes) !== 1) throw new Error("insufficient balance");
    return true;
  }

  /**
   * Charges several users in one transaction: either every charge is applied or none is.
   * Returns false if any of them can't pay.
   */
  chargeAll(charges: { userId: string; amountPaise: number; ref: string; note: string }[], now = Date.now()): boolean {
    try {
      this.tx(() => {
        for (const c of charges) {
          if (c.amountPaise <= 0) continue;
          this.applyLedger(c.userId, -c.amountPaise, "call_charge", c.ref, c.note, now);
        }
      });
      return true;
    } catch (e) {
      if (e instanceof Error && e.message === "insufficient balance") return false;
      throw e;
    }
  }

  refund(userId: string, amountPaise: number, ref: string, note: string, now = Date.now()): void {
    if (amountPaise <= 0) return;
    this.tx(() => {
      this.applyLedger(userId, amountPaise, "call_refund", ref, note, now);
    });
  }

  ledger(userId: string, limit: number): LedgerEntry[] {
    const rows = this.db
      .prepare("SELECT id, amount_paise, kind, note, created_at FROM ledger WHERE user_id = ? ORDER BY id DESC LIMIT ?")
      .all(userId, limit) as Row[];
    return rows.map((r) => ({
      id: Number(r.id),
      amountPaise: Number(r.amount_paise),
      kind: String(r.kind),
      note: String(r.note),
      createdAt: Number(r.created_at),
    }));
  }

  // ---- payments --------------------------------------------------------

  createOrder(o: { orderId: string; userId: string; provider: string; amountPaise: number }, now = Date.now()): void {
    this.db
      .prepare(
        "INSERT INTO payment_orders (order_id, user_id, provider, amount_paise, status, created_at, updated_at) VALUES (?,?,?,?, 'created', ?, ?)",
      )
      .run(o.orderId, o.userId, o.provider, o.amountPaise, now, now);
  }

  getOrder(orderId: string): PaymentOrder | null {
    const r = this.db.prepare("SELECT * FROM payment_orders WHERE order_id = ?").get(orderId) as Row | undefined;
    if (!r) return null;
    return {
      orderId: String(r.order_id),
      userId: String(r.user_id),
      provider: String(r.provider),
      amountPaise: Number(r.amount_paise),
      status: r.status as PaymentOrder["status"],
      paymentId: r.payment_id == null ? null : String(r.payment_id),
    };
  }

  /**
   * Marks a verified, captured payment as paid and credits the wallet exactly once,
   * however many times the client confirmation and the webhook both arrive.
   */
  creditVerifiedPayment(orderId: string, paymentId: string, now = Date.now()): { credited: boolean } {
    return this.tx(() => {
      const order = this.getOrder(orderId);
      if (!order) throw new Error("unknown order");
      if (order.status === "paid") return { credited: false };
      this.db
        .prepare("UPDATE payment_orders SET status = 'paid', payment_id = ?, updated_at = ? WHERE order_id = ?")
        .run(paymentId, now, orderId);
      const applied = this.applyLedger(order.userId, order.amountPaise, "topup", paymentId, "Wallet top-up (UPI)", now);
      return { credited: applied };
    });
  }

  /** The user's recent top-up attempts, newest first, for the wallet history. */
  listOrders(userId: string, limit: number): { orderId: string; amountPaise: number; status: PaymentOrder["status"]; createdAt: number; updatedAt: number }[] {
    const rows = this.db
      .prepare("SELECT order_id, amount_paise, status, created_at, updated_at FROM payment_orders WHERE user_id = ? ORDER BY created_at DESC, rowid DESC LIMIT ?")
      .all(userId, limit) as Row[];
    return rows.map((r) => ({
      orderId: String(r.order_id),
      amountPaise: Number(r.amount_paise),
      status: r.status as PaymentOrder["status"],
      createdAt: Number(r.created_at),
      updatedAt: Number(r.updated_at),
    }));
  }

  markOrderFailed(orderId: string, now = Date.now()): void {
    this.db
      .prepare("UPDATE payment_orders SET status = 'failed', updated_at = ? WHERE order_id = ? AND status = 'created'")
      .run(now, orderId);
  }

  // ---- sessions, blocks, reports ---------------------------------------

  recordSessionStart(s: { id: string; mode: Mode; kind: string; a: string; b: string }, now = Date.now()): void {
    this.db
      .prepare("INSERT INTO sessions (id, mode, kind, user_a, user_b, created_at) VALUES (?,?,?,?,?,?)")
      .run(s.id, s.mode, s.kind, s.a, s.b, now);
  }

  recordSessionLive(id: string, now = Date.now()): void {
    this.db.prepare("UPDATE sessions SET live_at = COALESCE(live_at, ?) WHERE id = ?").run(now, id);
  }

  recordSessionEnd(id: string, reason: string, billedMs: number, now = Date.now()): void {
    this.db
      .prepare("UPDATE sessions SET ended_at = ?, end_reason = ?, billed_ms = ? WHERE id = ? AND ended_at IS NULL")
      .run(now, reason, billedMs, id);
  }

  block(blocker: string, blocked: string, now = Date.now()): void {
    this.db.prepare("INSERT OR IGNORE INTO blocks (blocker, blocked, created_at) VALUES (?,?,?)").run(blocker, blocked, now);
  }

  /** Whether these two people have ever been put in a session together. */
  haveMet(a: string, b: string): boolean {
    const r = this.db
      .prepare("SELECT 1 FROM sessions WHERE (user_a = ? AND user_b = ?) OR (user_a = ? AND user_b = ?) LIMIT 1")
      .get(a, b, b, a);
    return r !== undefined;
  }

  isBlockedEitherWay(a: string, b: string): boolean {
    const r = this.db
      .prepare("SELECT 1 FROM blocks WHERE (blocker = ? AND blocked = ?) OR (blocker = ? AND blocked = ?) LIMIT 1")
      .get(a, b, b, a);
    return r !== undefined;
  }

  report(r: { reporter: string; reported: string; sessionId: string; reason: string }, now = Date.now()): void {
    this.db
      .prepare("INSERT INTO reports (reporter, reported, session_id, reason, created_at) VALUES (?,?,?,?,?)")
      .run(r.reporter, r.reported, r.sessionId, r.reason, now);
  }
}
