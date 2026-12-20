// Pure merge rules from SPEC "Sync format"; port of sync/Merge.kt. No browser globals so node tests can import it.
// Per object the newer updatedAt wins; list files merge item by item by id with the same rule.
// Ties: a tombstone beats a live object, otherwise the larger canonical JSON string wins, so every web client
// converges. (Kotlin breaks the last tie with data-class toString(); the two can differ only when two clients
// write different content with the identical updatedAt millisecond, which the +1 stamping makes very rare.)

export const TOMBSTONE_TTL_MS = 90 * 24 * 60 * 60 * 1000;

export const isExpired = (deleted, updatedAt, now) => !!deleted && updatedAt < now - TOMBSTONE_TTL_MS;

/** JSON with sorted keys, for equality and tie-breaks. */
export function canon(v) {
  if (Array.isArray(v)) return "[" + v.map(canon).join(",") + "]";
  if (v && typeof v === "object") return "{" + Object.keys(v).sort().map((k) => JSON.stringify(k) + ":" + canon(v[k])).join(",") + "}";
  return JSON.stringify(v === undefined ? null : v);
}

export const LOCAL = "LOCAL", REMOTE = "REMOTE", SAME = "SAME";

/** Who wins a merge of one object (local may be null/undefined). */
export function winner(local, remote) {
  if (local == null) return REMOTE;
  const cl = canon(local), cr = canon(remote);
  if (cl === cr) return SAME;
  const ul = local.updatedAt ?? 0, ur = remote.updatedAt ?? 0;
  if (ur > ul) return REMOTE;
  if (ur < ul) return LOCAL;
  if (!!remote.deleted !== !!local.deleted) return remote.deleted ? REMOTE : LOCAL;
  return cr > cl ? REMOTE : LOCAL;
}

export const mergeRecipe = winner;

/**
 * Item-by-item merge of two lists by id. Tombstones older than 90 days at `now` are dropped
 * (pass now = null to keep everything, e.g. when restoring a backup). Unknown fields ride along unchanged.
 */
export function mergeItems(local, remote, now = null) {
  const out = new Map();
  for (const l of local) out.set(l.id, l);
  for (const r of remote) {
    if (winner(out.get(r.id), r) === REMOTE) out.set(r.id, r);
  }
  return [...out.values()].filter((x) => !(now != null && isExpired(x.deleted, x.updatedAt ?? 0, now)));
}

/** Same content regardless of order. */
export function sameSet(a, b) {
  if (a.length !== b.length) return false;
  const sa = new Set(a.map(canon));
  return b.every((x) => sa.has(canon(x)));
}

/** Default categories; fixed ids and updatedAt 0 so independent seeds agree (see LocalStore.seedCategories). */
export function seedCategories() {
  return ["Breakfast", "Lunch", "Dinner", "Dessert", "Snack", "Side"].map((n, i) => ({
    id: "meal-" + n.toLowerCase(), name: n, kind: "MEAL", order: i, updatedAt: 0, deleted: false,
  }));
}
