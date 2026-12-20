import { test } from "node:test";
import assert from "node:assert/strict";
import { winner, mergeItems, sameSet, seedCategories, isExpired, TOMBSTONE_TTL_MS, LOCAL, REMOTE, SAME } from "../js/merge.js";

const r = (o) => ({ id: "a", name: "x", updatedAt: 1, deleted: false, ...o });

test("winner: newer updatedAt wins", () => {
  assert.equal(winner(null, r()), REMOTE);
  assert.equal(winner(r(), r()), SAME);
  assert.equal(winner(r({ updatedAt: 1 }), r({ updatedAt: 2, name: "y" })), REMOTE);
  assert.equal(winner(r({ updatedAt: 3 }), r({ updatedAt: 2, name: "y" })), LOCAL);
});
test("winner: ties - tombstone beats live, else deterministic", () => {
  assert.equal(winner(r({ name: "z" }), r({ deleted: true })), REMOTE);
  assert.equal(winner(r({ deleted: true }), r({ name: "z" })), LOCAL);
  const a = r({ name: "a" }), b = r({ name: "b" });
  assert.equal(winner(a, b), REMOTE); assert.equal(winner(b, a), LOCAL);
});
test("key order does not matter for SAME", () => {
  assert.equal(winner({ id: "a", updatedAt: 1, x: [1, { q: 1, r: 2 }] }, { x: [1, { r: 2, q: 1 }], updatedAt: 1, id: "a" }), SAME);
});
test("mergeItems merges by id, keeps unknown fields, purges old tombstones", () => {
  const now = 10 * TOMBSTONE_TTL_MS;
  const local = [{ id: "1", updatedAt: 5, name: "L", extra: { k: 1 } }, { id: "2", updatedAt: 9, name: "keep" }];
  const remote = [{ id: "1", updatedAt: 4, name: "R" }, { id: "2", updatedAt: 10, name: "new", future: true },
    { id: "3", updatedAt: 1, deleted: true }, { id: "4", updatedAt: now - 1000, deleted: true }];
  const m = mergeItems(local, remote, now);
  assert.deepEqual(m.map((x) => x.id), ["1", "2", "4"]);
  assert.equal(m[0].name, "L"); assert.deepEqual(m[0].extra, { k: 1 });
  assert.equal(m[1].future, true);
  assert.equal(mergeItems(local, remote, null).length, 4);
});
test("isExpired", () => {
  assert.ok(isExpired(true, 0, TOMBSTONE_TTL_MS + 1));
  assert.ok(!isExpired(false, 0, TOMBSTONE_TTL_MS + 1));
  assert.ok(!isExpired(true, 100, 100 + TOMBSTONE_TTL_MS));
});
test("sameSet ignores order", () => {
  assert.ok(sameSet([{ id: 1 }, { id: 2 }], [{ id: 2 }, { id: 1 }]));
  assert.ok(!sameSet([{ id: 1 }], [{ id: 1 }, { id: 2 }]));
});
test("seed categories match Android ids", () => {
  const s = seedCategories();
  assert.deepEqual(s.map((c) => c.id), ["meal-breakfast", "meal-lunch", "meal-dinner", "meal-dessert", "meal-snack", "meal-side"]);
  assert.ok(s.every((c) => c.updatedAt === 0 && c.kind === "MEAL"));
});
