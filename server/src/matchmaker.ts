import type { Identity, Mode } from "./types.ts";

export interface Searcher {
  userId: string;
  mode: Mode;
  /** Who this user is: alpha (men), beta (women) or lambda (LGBTQ+). */
  identity: Identity;
  /** Who this user wants to meet. Never empty. */
  wants: ReadonlySet<Identity>;
  /** ISO 3166-1 alpha-2, upper case. */
  country: string;
  joinedAt: number;
  /**
   * The last person this user was randomly paired with. They are not re-paired straight
   * away (so "Next" shows someone new), but they can be once both have waited a little,
   * so two people alone online still find each other.
   */
  lastPartner: string | null;
}

export type SearchPhase = "regional" | "global";

/**
 * In-memory queue for random 1-on-1 matching.
 *
 * Rules, all of which must hold for two searchers to be paired:
 * - same mode (chat, audio or video);
 * - filters match both ways: each person's identity is in the other's `wants`;
 * - same country, unless BOTH have searched longer than the regional timeout;
 * - neither has blocked the other;
 * - they were not each other's last partner, unless both have waited `rematchAfterMs`.
 *
 * Among compatible partners: someone new before a previous partner, then same country,
 * then whoever has waited longest.
 *
 * A user is in the queue at most once. Pairing removes both from the queue in the
 * same synchronous step, so a user can never be handed to two partners.
 */
export class Matchmaker {
  private readonly queue = new Map<string, Searcher>();
  private readonly regionalTimeoutMs: number;
  private readonly blocked: (a: string, b: string) => boolean;
  private readonly rematchAfterMs: number;

  constructor(regionalTimeoutMs: number, blocked: (a: string, b: string) => boolean, rematchAfterMs = 5_000) {
    this.regionalTimeoutMs = regionalTimeoutMs;
    this.blocked = blocked;
    this.rematchAfterMs = rematchAfterMs;
  }

  has(userId: string): boolean {
    return this.queue.has(userId);
  }

  get size(): number {
    return this.queue.size;
  }

  phase(userId: string, now: number): SearchPhase | null {
    const s = this.queue.get(userId);
    if (!s) return null;
    return now - s.joinedAt >= this.regionalTimeoutMs ? "global" : "regional";
  }

  remove(userId: string): boolean {
    return this.queue.delete(userId);
  }

  /** Adds a searcher (replacing any earlier entry) and tries to pair them immediately. */
  add(s: Searcher, now: number): [Searcher, Searcher] | null {
    if (s.wants.size === 0) throw new Error("wants must not be empty");
    this.queue.delete(s.userId);
    const partner = this.bestPartnerFor(s, now);
    if (partner) {
      this.queue.delete(partner.userId);
      return [partner, s];
    }
    this.queue.set(s.userId, s);
    return null;
  }

  /**
   * Re-runs matching for everyone waiting, oldest first. Call periodically so that
   * searchers who cross the regional timeout are matched worldwide.
   */
  sweep(now: number): [Searcher, Searcher][] {
    const pairs: [Searcher, Searcher][] = [];
    const waiting = [...this.queue.values()].sort((x, y) => x.joinedAt - y.joinedAt);
    for (const s of waiting) {
      if (!this.queue.has(s.userId)) continue; // already paired in this sweep
      this.queue.delete(s.userId);
      const partner = this.bestPartnerFor(s, now);
      if (partner) {
        this.queue.delete(partner.userId);
        pairs.push([s, partner]);
      } else {
        this.queue.set(s.userId, s);
      }
    }
    return pairs;
  }

  compatible(a: Searcher, b: Searcher, now: number): boolean {
    if (a.userId === b.userId) return false;
    if (a.mode !== b.mode) return false;
    if (!a.wants.has(b.identity) || !b.wants.has(a.identity)) return false;
    if (isRematch(a, b)) {
      const bothWaited = now - a.joinedAt >= this.rematchAfterMs && now - b.joinedAt >= this.rematchAfterMs;
      if (!bothWaited) return false;
    }
    if (a.country !== b.country) {
      const bothGlobal = now - a.joinedAt >= this.regionalTimeoutMs && now - b.joinedAt >= this.regionalTimeoutMs;
      if (!bothGlobal) return false;
    }
    return !this.blocked(a.userId, b.userId);
  }

  /** Someone new first, then same country, then whoever has waited longest. */
  private bestPartnerFor(s: Searcher, now: number): Searcher | null {
    let best: Searcher | null = null;
    for (const c of this.queue.values()) {
      if (!this.compatible(s, c, now)) continue;
      if (best === null) {
        best = c;
        continue;
      }
      const cNew = !isRematch(s, c);
      const bestNew = !isRematch(s, best);
      if (cNew !== bestNew) {
        if (cNew) best = c;
        continue;
      }
      const cLocal = c.country === s.country;
      const bestLocal = best.country === s.country;
      if (cLocal !== bestLocal ? cLocal : c.joinedAt < best.joinedAt) best = c;
    }
    return best;
  }
}

function isRematch(a: Searcher, b: Searcher): boolean {
  return a.lastPartner === b.userId || b.lastPartner === a.userId;
}
