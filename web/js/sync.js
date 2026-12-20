// pull -> merge -> push against Drive appDataFolder. Port of sync/SyncEngine.kt. Local edits are never discarded on
// failure: dirty flags stay set until the push that carries them succeeds.
import * as store from "./store.js";
import { DriveClient } from "./drive.js";
import { tokenSource, clientIdConfigured, hasSession, savedEmail } from "./auth.js";

const JSON_MIME = "application/json";
const PHOTO_GRACE_MS = 10 * 60 * 1000; // a photo no recipe names yet may be one another device just uploaded
const drive = new DriveClient(tokenSource);

export const syncStatus = { state: "idle", message: "", at: 0 }; // idle | syncing | synced | error | offline | signedout
const listeners = new Set();
export const onSyncStatus = (fn) => { listeners.add(fn); return () => listeners.delete(fn); };
function setStatus(state, message = "") { Object.assign(syncStatus, { state, message, at: Date.now() }); listeners.forEach((f) => f()); }

let running = null, again = false, debounce = null;

/** Kicks off a sync (coalesces concurrent calls). Resolves true on success. */
export function syncNow() {
  if (!clientIdConfigured() || !hasSession()) { setStatus("signedout"); return Promise.resolve(false); }
  if (!navigator.onLine) { setStatus("offline"); return Promise.resolve(false); }
  if (running) { again = true; return running; }
  running = (async () => {
    setStatus("syncing");
    try {
      await run();
      setStatus("synced");
      return true;
    } catch (e) {
      console.warn("sync failed", e);
      if (e.code === "signin_required") setStatus("signedout", e.message);
      else setStatus("error", e.message || String(e));
      return false;
    } finally {
      running = null;
      if (again) { again = false; setTimeout(syncNow, 0); }
    }
  })();
  return running;
}

/** Debounced (5 s) sync after local edits. */
export function scheduleSync() {
  clearTimeout(debounce);
  debounce = setTimeout(syncNow, 5000);
}

/** The raw pull-merge-push (exported for tests; use syncNow in the app). */
export async function run() {
  const account = savedEmail();
  if (store.state.meta.account !== account) store.resetDriveLinks(account);

  // ---- pull
  const listing = await drive.list();
  const byName = new Map(listing.map((f) => [f.name, f]));
  const meta = store.state.meta;
  for (const f of listing) {
    const known = meta.files[f.name];
    if (known && known.version === f.version && f.version) continue;
    if (f.name.startsWith("recipe-") && f.name.endsWith(".json")) {
      const r = await decode(() => drive.downloadText(f.id));
      if (!r || `recipe-${r.id}.json` !== f.name) continue;
      store.mergeRemoteRecipe(r);
    } else if (f.name === "categories.json") {
      const l = await decode(() => drive.downloadText(f.id));
      if (!l) continue;
      store.mergeRemoteCategories(l.items ?? []);
    } else if (f.name === "grocery.json") {
      const l = await decode(() => drive.downloadText(f.id));
      if (!l) continue;
      store.mergeRemoteGrocery(l.items ?? []);
    } else continue;
    store.recordEntry(f.name, entry(f));
  }
  store.reconcileWithListing(new Set(byName.keys()));

  // ---- photos: download missing, upload ones Drive lacks (before the recipe json that names them)
  const known = new Map(byName);
  for (const r of store.state.recipes.values()) {
    const photo = r.photo;
    if (r.deleted || !photo || !/^photo-[A-Za-z0-9._-]+\.jpg$/.test(photo)) continue;
    const remoteFile = known.get(photo);
    const have = store.hasPhoto(photo);
    if (!have && remoteFile) {
      await store.storePhoto(photo, new Blob([await drive.download(remoteFile.id)], { type: "image/jpeg" }));
    } else if (have && !remoteFile) {
      const blob = await store.getPhotoBlob(photo);
      if (blob) { const created = await drive.create(photo, "image/jpeg", blob); known.set(photo, created); store.recordEntry(photo, entry(created)); }
    }
  }

  // ---- push dirty objects
  const dirty = store.dirtySnapshot();
  for (const r of dirty.recipes) {
    const name = `recipe-${r.id}.json`;
    store.markRecipePushed(r, await upsert(store.state.meta.files[name], name, JSON.stringify(r)));
  }
  if (dirty.categories) {
    store.markCategoriesPushed(dirty.categoriesRev, await upsert(store.state.meta.files["categories.json"], "categories.json", JSON.stringify({ items: dirty.categories })));
  }
  if (dirty.grocery) {
    store.markGroceryPushed(dirty.groceryRev, await upsert(store.state.meta.files["grocery.json"], "grocery.json", JSON.stringify({ items: dirty.grocery })));
  }

  // ---- housekeeping: superseded photos on Drive, expired tombstones
  const referenced = new Set([...store.state.recipes.values()].map((r) => r.photo).filter(Boolean));
  const now = Date.now();
  for (const [name, f] of known) {
    if (name.startsWith("photo-") && !referenced.has(name)) {
      const age = Date.parse(f.modifiedTime);
      if (Number.isNaN(age) || now - age > PHOTO_GRACE_MS) { await drive.delete(f.id); store.forgetEntries([name]); }
    }
  }
  for (const id of store.purgeExpiredRecipes()) {
    const name = `recipe-${id}.json`;
    const fid = byName.get(name)?.id ?? store.state.meta.files[name]?.id;
    if (fid) await drive.delete(fid);
    store.forgetEntries([name]);
  }
  store.cleanupPhotos();
  store.setLastSync(Date.now());
}

const entry = (f) => ({ id: f.id, version: f.version ?? "", modifiedTime: f.modifiedTime ?? "" });

/** Download + parse JSON; unreadable remote files are skipped (null), network errors propagate. */
async function decode(get) {
  const text = await get();
  try { return JSON.parse(text); } catch (e) { console.warn("skipping unreadable remote file", e); return null; }
}

async function upsert(ent, name, text) {
  if (ent) {
    try { return entry(await drive.update(ent.id, JSON_MIME, text)); } catch (e) { if (e.code !== 404) throw e; }
  }
  return entry(await drive.create(name, JSON_MIME, text));
}
