import assert from "node:assert/strict";
import { test } from "node:test";
import { Matchmaker, type Searcher } from "../src/matchmaker.ts";
import type { Identity } from "../src/types.ts";

const T = 15_000;

function s(id: string, over: Partial<Omit<Searcher, "wants">> & { wants?: Identity[] } = {}): Searcher {
  const { wants, ...rest } = over;
  return {
    userId: id,
    mode: "chat",
    identity: "alpha",
    wants: new Set(wants ?? ["alpha", "beta", "lambda"]),
    country: "IN",
    joinedAt: 0,
    lastPartner: null,
    ...rest,
  };
}

test("pairs exactly two compatible searchers and removes both", () => {
  const mm = new Matchmaker(T, () => false);
  assert.equal(mm.add(s("a"), 0), null);
  const pair = mm.add(s("b"), 1);
  assert.ok(pair);
  assert.deepEqual(pair.map((p) => p.userId).sort(), ["a", "b"]);
  assert.equal(mm.size, 0);
  // A third person waits; they are never added to the first pair.
  assert.equal(mm.add(s("c"), 2), null);
  assert.equal(mm.size, 1);
});

test("filters must match in both directions", () => {
  const mm = new Matchmaker(T, () => false);
  // a is a man who wants women; b is a woman who wants women only -> no match.
  mm.add(s("a", { identity: "alpha", wants: ["beta"] }), 0);
  assert.equal(mm.add(s("b", { identity: "beta", wants: ["beta"] }), 0), null);
  // c is a woman who wants men -> matches a.
  const pair = mm.add(s("c", { identity: "beta", wants: ["alpha"] }), 0);
  assert.deepEqual(pair?.map((p) => p.userId).sort(), ["a", "c"]);
});

test("lambda filter only matches people who identify as lambda", () => {
  const mm = new Matchmaker(T, () => false);
  mm.add(s("a", { identity: "lambda", wants: ["lambda"] }), 0);
  assert.equal(mm.add(s("b", { identity: "alpha", wants: ["lambda"] }), 0), null);
  assert.ok(mm.add(s("c", { identity: "lambda", wants: ["lambda", "beta"] }), 0));
});

test("modes never mix", () => {
  const mm = new Matchmaker(T, () => false);
  mm.add(s("a", { mode: "video" }), 0);
  assert.equal(mm.add(s("b", { mode: "audio" }), 0), null);
  assert.ok(mm.add(s("c", { mode: "video" }), 0));
});

test("same country only until both searchers pass the regional timeout, then worldwide", () => {
  const mm = new Matchmaker(T, () => false);
  mm.add(s("in", { country: "IN", joinedAt: 0 }), 0);
  assert.equal(mm.add(s("us", { country: "US", joinedAt: 0 }), 0), null);
  assert.deepEqual(mm.sweep(T - 1), []);
  assert.equal(mm.phase("in", T - 1), "regional");
  assert.equal(mm.phase("in", T), "global");
  const pairs = mm.sweep(T);
  assert.equal(pairs.length, 1);
  assert.deepEqual(pairs[0]!.map((p) => p.userId).sort(), ["in", "us"]);
});

test("a same-country partner is preferred over an older foreign one", () => {
  const mm = new Matchmaker(T, () => false);
  mm.add(s("us", { country: "US", joinedAt: 0 }), 0);
  mm.add(s("in1", { country: "IN", joinedAt: 5_000 }), 5_000);
  // Wait: in1 and us are both past... no: in1 joined at 5s, so at 20s both are global.
  const pair = mm.add(s("in2", { country: "IN", joinedAt: 0 }), 21_000);
  // in2 joined "at 0" but is added now; us and in1 both compatible; in1 is same country.
  assert.deepEqual(pair?.map((p) => p.userId).sort(), ["in1", "in2"]);
});

test("blocked pairs are always skipped; the previous partner is skipped at first", () => {
  const mm = new Matchmaker(T, (a, b) => [a, b].sort().join() === "a,b");
  mm.add(s("a"), 0);
  assert.equal(mm.add(s("b"), 0), null);
  mm.remove("b");
  assert.equal(mm.add(s("c", { lastPartner: "a" }), 0), null);
  assert.ok(mm.add(s("d"), 0));
});

test("re-adding a user replaces their entry instead of duplicating it", () => {
  const mm = new Matchmaker(T, () => false);
  mm.add(s("a", { mode: "chat" }), 0);
  mm.add(s("a", { mode: "video" }), 1);
  assert.equal(mm.size, 1);
  assert.equal(mm.add(s("b", { mode: "chat" }), 2), null);
});

test("the previous partner is matched again once both have waited, so two people alone still meet", () => {
  const R = 5_000;
  const mm = new Matchmaker(T, () => false, R);
  mm.add(s("a", { lastPartner: "b", joinedAt: 0 }), 0);
  // Straight after "Next": not re-paired.
  assert.equal(mm.add(s("b", { lastPartner: "a", joinedAt: 0 }), 0), null);
  assert.deepEqual(mm.sweep(R - 1), []);
  // Both have waited long enough and nobody else is around: pair them.
  const pairs = mm.sweep(R);
  assert.equal(pairs.length, 1);
  assert.deepEqual(pairs[0]!.map((p) => p.userId).sort(), ["a", "b"]);
});

test("someone new is preferred over the previous partner", () => {
  const R = 5_000;
  const mm = new Matchmaker(T, () => false, R);
  // old and new only want alpha, and neither is alpha, so they don't pair with each other.
  mm.add(s("old", { identity: "beta", wants: ["alpha"], lastPartner: "me", joinedAt: 0 }), 0);
  mm.add(s("new", { identity: "lambda", wants: ["alpha"], joinedAt: 1 }), 1);
  // Both waiting long enough that "old" would be allowed; "new" still wins.
  const pair = mm.add(s("me", { lastPartner: "old", joinedAt: 0 }), 10_000);
  assert.deepEqual(pair?.map((p) => p.userId).sort(), ["me", "new"]);
});

test("a searcher is never matched with themself", () => {
  const mm = new Matchmaker(T, () => false);
  assert.equal(mm.add(s("a"), 0), null);
  assert.equal(mm.add(s("a"), 1), null);
  assert.equal(mm.size, 1);
  assert.deepEqual(mm.sweep(100_000), []);
});
