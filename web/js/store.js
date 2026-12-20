// Local cache (IndexedDB) + in-memory state. Mirrors data/LocalStore.kt: recipes, categories, grocery, photos (blobs),
// per-file Drive entries and dirty flags. Everything is written through to IndexedDB; the UI reads the in-memory maps.
import { mergeItems, sameSet, seedCategories, winner, LOCAL, REMOTE, SAME, isExpired } from "./merge.js";

const DB_NAME = "pantry", DB_VERSION = 1;
let db = null;

export const state = {
  recipes: new Map(),      // id -> recipe (includes tombstones)
  categories: new Map(),
  grocery: new Map(),
  meta: { files: {}, dirtyRecipes: [], dirtyCategories: false, dirtyGrocery: false, lastSync: 0, account: null },
  checks: {},              // recipeId -> [ingredient indices] (local only)
  prefs: {},               // local-only UI prefs
  photoUrls: new Map(),    // photo file name -> object URL
  photoBlobs: new Map(),   // photo file name -> Blob
};
let catRev = 0, groceryRev = 0;
const listeners = new Set();
export const subscribe = (fn) => { listeners.add(fn); return () => listeners.delete(fn); };
let notifyQueued = false;
function notify() {
  if (notifyQueued) return;
  notifyQueued = true;
  queueMicrotask(() => { notifyQueued = false; listeners.forEach((f) => { try { f(); } catch (e) { console.error(e); } }); });
}
let editHook = () => {};
/** Called after every local edit (sync scheduling). */
export const onLocalEdit = (fn) => { editHook = fn; };

// ------------------------------------------------------------------ IndexedDB plumbing
function idb() {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const d = req.result;
      d.createObjectStore("recipes", { keyPath: "id" });
      d.createObjectStore("photos");
      d.createObjectStore("kv");
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}
const tx = (store, mode, fn) => new Promise((resolve, reject) => {
  if (!db) { resolve(undefined); return; } // memory-only mode
  const t = db.transaction(store, mode);
  const r = fn(t.objectStore(store));
  t.oncomplete = () => resolve(r?.result);
  t.onerror = () => reject(t.error);
  t.onabort = () => reject(t.error);
});
const getAll = (store) => tx(store, "readonly", (s) => s.getAll());
const kvGet = (k) => tx("kv", "readonly", (s) => s.get(k));
const kvPut = (k, v) => tx("kv", "readwrite", (s) => s.put(v, k));
const persist = (p) => p.catch((e) => console.error("IndexedDB write failed", e));

const persistRecipe = (r) => persist(tx("recipes", "readwrite", (s) => s.put(r)));
const persistCategories = () => persist(kvPut("categories", [...state.categories.values()]));
const persistGrocery = () => persist(kvPut("grocery", [...state.grocery.values()]));
const persistMeta = () => persist(kvPut("meta", state.meta));
const persistChecks = () => persist(kvPut("checks", state.checks));
const persistPrefs = () => persist(kvPut("prefs", state.prefs));

export async function init() {
  try { db = await idb(); } catch (e) { console.error("IndexedDB unavailable, running memory-only", e); db = null; }
  for (const r of (await getAll("recipes")) ?? []) state.recipes.set(r.id, r);
  const cats = await kvGet("categories");
  if (cats) for (const c of cats) state.categories.set(c.id, c);
  else { for (const c of seedCategories()) state.categories.set(c.id, c); persistCategories(); }
  for (const g of (await kvGet("grocery")) ?? []) state.grocery.set(g.id, g);
  state.meta = { ...state.meta, ...((await kvGet("meta")) ?? {}) };
  state.checks = (await kvGet("checks")) ?? {};
  state.prefs = (await kvGet("prefs")) ?? {};
  // Photo blobs are loaded lazily by photoUrl(); preload the object URLs for what we have.
  const keys = (await tx("photos", "readonly", (s) => s.getAllKeys())) ?? [];
  for (const k of keys) {
    const b = await tx("photos", "readonly", (s) => s.get(k));
    if (b) { state.photoUrls.set(k, URL.createObjectURL(b)); state.photoBlobs.set(k, b); }
  }
  notify();
}

const stamp = (prev) => Math.max(Date.now(), (prev ?? 0) + 1);
const uuid = () => (crypto.randomUUID ? crypto.randomUUID() : "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => { const r = (Math.random() * 16) | 0; return (c === "x" ? r : (r & 3) | 8).toString(16); }));
export { uuid };

// ------------------------------------------------------------------ reads
export const liveRecipes = () => [...state.recipes.values()].filter((r) => !r.deleted);
export const getRecipe = (id) => { const r = state.recipes.get(id); return r && !r.deleted ? r : null; };
export const liveCategories = () => [...state.categories.values()].filter((c) => !c.deleted).sort((a, b) => (a.order - b.order) || a.name.localeCompare(b.name));
export const liveGrocery = () => [...state.grocery.values()].filter((g) => !g.deleted).sort((a, b) => a.order - b.order);
export const photoUrl = (name) => (name ? state.photoUrls.get(name) ?? null : null);

/** A Recipe with every field of Model.kt defaulted (so Kotlin and the web agree on the shape). */
export function newRecipe(over = {}) {
  return {
    id: uuid(), name: "", description: "", ingredients: [], directions: [], notes: "", nutrition: "", servings: "", servingsCount: null,
    prepTime: "", cookTime: "", totalTime: "", sourceName: "", sourceUrl: "", imageUrl: "", photo: null, categoryIds: [], rating: 0,
    favorite: false, difficulty: "", stepLinks: {}, pendingImport: false, createdAt: 0, updatedAt: 0, deleted: false, ...over,
  };
}

// ------------------------------------------------------------------ local edits
function markRecipeDirty(id) {
  if (!state.meta.dirtyRecipes.includes(id)) state.meta.dirtyRecipes = [...state.meta.dirtyRecipes, id];
  persistMeta();
}
function putRecipe(r, dirty) {
  state.recipes.set(r.id, r);
  persistRecipe(r);
  if (dirty) markRecipeDirty(r.id);
  notify();
}

export function saveRecipe(recipe) {
  const old = state.recipes.get(recipe.id);
  const now = stamp(old?.updatedAt);
  const r = { ...recipe, updatedAt: now, createdAt: recipe.createdAt || old?.createdAt || now, deleted: false };
  putRecipe(r, true);
  cleanupPhotos();
  editHook();
  return r;
}

export function deleteRecipe(id) {
  const old = state.recipes.get(id);
  if (!old || old.deleted) return;
  putRecipe({ ...old, deleted: true, photo: null, updatedAt: stamp(old.updatedAt) }, true);
  cleanupPhotos();
  editHook();
}

async function sha256Hex8(blob) {
  const buf = await crypto.subtle.digest("SHA-256", await blob.arrayBuffer());
  return [...new Uint8Array(buf)].slice(0, 4).map((b) => b.toString(16).padStart(2, "0")).join("");
}

/** jpeg: Blob already downscaled (see image.js). Name matches Android: photo-<id>-<first 8 hex of SHA-256>.jpg */
export async function setPhoto(recipeId, jpeg) {
  const old = getRecipe(recipeId);
  if (!old) return;
  const name = `photo-${recipeId}-${await sha256Hex8(jpeg)}.jpg`;
  await storePhoto(name, jpeg);
  saveRecipe({ ...old, photo: name });
}
export function clearPhoto(recipeId) {
  const old = getRecipe(recipeId);
  if (old && old.photo != null) saveRecipe({ ...old, photo: null });
}
export async function storePhoto(name, blob) {
  if (!state.photoUrls.has(name)) state.photoUrls.set(name, URL.createObjectURL(blob));
  state.photoBlobs.set(name, blob);
  if (db) await persist(tx("photos", "readwrite", (s) => s.put(blob, name)));
  notify();
}
export const getPhotoBlob = (name) => Promise.resolve(state.photoBlobs.get(name) ?? null);
export const hasPhoto = (name) => state.photoUrls.has(name);

/** Drop local photo blobs no live recipe references. */
export function cleanupPhotos() {
  const keep = new Set([...state.recipes.values()].map((r) => r.photo).filter(Boolean));
  for (const [name, url] of [...state.photoUrls]) {
    if (!keep.has(name)) {
      state.photoUrls.delete(name); state.photoBlobs.delete(name);
      // revoke later so a view still showing it does not flash
      setTimeout(() => URL.revokeObjectURL(url), 5000);
      if (db) persist(tx("photos", "readwrite", (s) => s.delete(name)));
    }
  }
}

export function saveCategory(cat) {
  const old = state.categories.get(cat.id);
  state.categories.set(cat.id, { ...cat, updatedAt: stamp(old?.updatedAt), deleted: false });
  touchCategories();
}
export function deleteCategory(id) {
  const old = state.categories.get(id);
  if (!old) return;
  state.categories.set(id, { ...old, deleted: true, updatedAt: stamp(old.updatedAt) });
  touchCategories();
}
function touchCategories() { state.meta.dirtyCategories = true; catRev++; persistCategories(); persistMeta(); notify(); editHook(); }

export function saveGroceryItems(items) {
  if (!items.length) return;
  for (const it of items) state.grocery.set(it.id, { ...it, updatedAt: stamp(state.grocery.get(it.id)?.updatedAt), deleted: false });
  touchGrocery();
}
export function deleteGroceryItems(ids) {
  let any = false;
  for (const id of ids) { const g = state.grocery.get(id); if (g && !g.deleted) { state.grocery.set(id, { ...g, deleted: true, updatedAt: stamp(g.updatedAt) }); any = true; } }
  if (any) touchGrocery();
}
function touchGrocery() { state.meta.dirtyGrocery = true; groceryRev++; persistGrocery(); persistMeta(); notify(); editHook(); }

// local-only state
export const getChecks = (id) => new Set(state.checks[id] ?? []);
export function setChecked(id, idx, on) {
  const s = getChecks(id);
  if (on) s.add(idx); else s.delete(idx);
  if (s.size) state.checks[id] = [...s]; else delete state.checks[id];
  persistChecks(); notify();
}
export function clearChecks(id) { delete state.checks[id]; persistChecks(); notify(); }
export const getPref = (k, d) => (k in state.prefs ? state.prefs[k] : d);
export function setPref(k, v) { state.prefs[k] = v; persistPrefs(); }

// ------------------------------------------------------------------ sync-facing (LocalStore.kt internal funs)
export function resetDriveLinks(account) {
  state.meta = {
    ...state.meta, files: {}, account,
    dirtyRecipes: [...state.recipes.values()].filter((r) => !r.deleted).map((r) => r.id),
    dirtyCategories: true, dirtyGrocery: state.grocery.size > 0,
  };
  persistMeta();
}
export function recordEntry(name, entry) { state.meta.files = { ...state.meta.files, [name]: entry }; persistMeta(); }
export function forgetEntries(names) { const f = { ...state.meta.files }; names.forEach((n) => delete f[n]); state.meta.files = f; persistMeta(); }

export function mergeRemoteRecipe(remote) {
  const local = state.recipes.get(remote.id);
  switch (winner(local, remote)) {
    case REMOTE: putRecipe(remote, false); state.meta.dirtyRecipes = state.meta.dirtyRecipes.filter((x) => x !== remote.id); persistMeta(); cleanupPhotos(); break;
    case LOCAL: markRecipeDirty(remote.id); break;
    case SAME: if (state.meta.dirtyRecipes.includes(remote.id)) { state.meta.dirtyRecipes = state.meta.dirtyRecipes.filter((x) => x !== remote.id); persistMeta(); } break;
  }
}
export function mergeRemoteCategories(remote) {
  const merged = mergeItems([...state.categories.values()], remote, Date.now());
  state.categories = new Map(merged.map((c) => [c.id, c]));
  state.meta.dirtyCategories = !sameSet(merged, remote);
  persistCategories(); persistMeta(); notify();
}
export function mergeRemoteGrocery(remote) {
  const merged = mergeItems([...state.grocery.values()], remote, Date.now());
  state.grocery = new Map(merged.map((g) => [g.id, g]));
  state.meta.dirtyGrocery = !sameSet(merged, remote);
  persistGrocery(); persistMeta(); notify();
}
/** After listing Drive: what we hold that Drive lacks must be pushed; entries for vanished files are dropped. */
export function reconcileWithListing(names) {
  const missing = [...state.recipes.values()].filter((r) => !r.deleted && !names.has(`recipe-${r.id}.json`)).map((r) => r.id);
  const files = {};
  for (const [k, v] of Object.entries(state.meta.files)) if (names.has(k)) files[k] = v;
  state.meta = {
    ...state.meta, files,
    dirtyRecipes: [...new Set([...state.meta.dirtyRecipes, ...missing])],
    dirtyCategories: state.meta.dirtyCategories || !names.has("categories.json"),
    dirtyGrocery: state.meta.dirtyGrocery || (!names.has("grocery.json") && state.grocery.size > 0),
  };
  persistMeta();
}
export function dirtySnapshot() {
  return {
    recipes: state.meta.dirtyRecipes.map((id) => state.recipes.get(id)).filter(Boolean),
    categories: state.meta.dirtyCategories ? [...state.categories.values()] : null, categoriesRev: catRev,
    grocery: state.meta.dirtyGrocery ? [...state.grocery.values()] : null, groceryRev,
  };
}
export function markRecipePushed(r, entry) {
  state.meta.files = { ...state.meta.files, [`recipe-${r.id}.json`]: entry };
  if (state.recipes.get(r.id)?.updatedAt === r.updatedAt) state.meta.dirtyRecipes = state.meta.dirtyRecipes.filter((x) => x !== r.id);
  persistMeta();
}
export function markCategoriesPushed(rev, entry) {
  state.meta.files = { ...state.meta.files, "categories.json": entry };
  if (rev === catRev) state.meta.dirtyCategories = false;
  persistMeta();
}
export function markGroceryPushed(rev, entry) {
  state.meta.files = { ...state.meta.files, "grocery.json": entry };
  if (rev === groceryRev) state.meta.dirtyGrocery = false;
  persistMeta();
}
export function setLastSync(t) { state.meta.lastSync = t; persistMeta(); }
/** Drops tombstoned recipes older than 90 days (already on Drive); returns their ids. */
export function purgeExpiredRecipes() {
  const now = Date.now();
  const out = [];
  for (const r of [...state.recipes.values()]) {
    if (isExpired(r.deleted, r.updatedAt, now) && !state.meta.dirtyRecipes.includes(r.id)) {
      state.recipes.delete(r.id); out.push(r.id);
      if (db) persist(tx("recipes", "readwrite", (s) => s.delete(r.id)));
    }
  }
  if (out.length) notify();
  return out;
}
export const notifyChanged = notify;
void LOCAL;
