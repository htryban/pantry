// Pantry web: bootstrap, hash router, app shell, sync triggers.
import { h, icon, clear, toast } from "./util.js";
import * as store from "./store.js";
import * as auth from "./auth.js";
import { syncNow, scheduleSync, syncStatus, onSyncStatus } from "./sync.js";
import { timerBar } from "./timers.js";
import { listView } from "./views/list.js";
import { detailView } from "./views/detail.js";
import { cookView } from "./views/cook.js";
import { editView } from "./views/edit.js";
import { categoriesView } from "./views/categories.js";
import { groceryView } from "./views/grocery.js";
import { settingsView } from "./views/settings.js";

const NAV = [["#/", "Recipes", "book"], ["#/grocery", "Grocery", "cart"], ["#/categories", "Categories", "tag"], ["#/settings", "Settings", "settings"]];

const main = h("main", { id: "main" });
const syncBtn = h("button", { class: "icon-btn", id: "sync-btn", onClick: onSyncClick }, icon("sync"));
const banner = h("div", { class: "banner", hidden: true });
const nav = h("nav", { class: "nav", "aria-label": "Main" });
const app = document.getElementById("app");
app.append(
  h("header", { class: "topbar" }, h("a", { class: "brand", href: "#/" }, h("img", { src: "icons/icon-192.png", width: 30, height: 30, alt: "" }), h("span", {}, "Pantry")), h("span", { class: "spacer" }), syncBtn),
  banner, nav, main, timerBar());

let cleanup = null, current = "";

function parseRoute() {
  const raw = location.hash.replace(/^#/, "") || "/";
  const [path, qs] = raw.split("?");
  return { parts: path.split("/").filter(Boolean).map(decodeURIComponent), query: new URLSearchParams(qs ?? "") };
}

function route() {
  if (typeof cleanup === "function") cleanup();
  cleanup = null;
  clear(main);
  const { parts, query } = parseRoute();
  const [a, b, c] = parts;
  let key = "#/";
  let view;
  if (a === "recipe" && b) { view = () => detailView(main, { id: b }); key = "#/"; }
  else if (a === "edit" && b) view = () => editView(main, { id: b });
  else if (a === "new") view = () => editView(main, { id: null });
  else if (a === "cook" && b) view = () => cookView(main, { id: b, query });
  else if (a === "grocery") { view = () => groceryView(main); key = "#/grocery"; }
  else if (a === "categories") { view = () => categoriesView(main); key = "#/categories"; }
  else if (a === "settings") { view = () => settingsView(main); key = "#/settings"; }
  else view = () => listView(main);
  void c;
  current = key;
  drawNav();
  try { cleanup = view(); } catch (e) { console.error(e); main.append(h("div", { class: "empty" }, h("p", {}, "Something went wrong showing this page."))); }
  window.scrollTo(0, 0);
}

function drawNav() {
  nav.replaceChildren(...NAV.map(([href, label, ic]) => h("a", { href, class: "nav-item" + (current === href ? " on" : ""), "aria-current": current === href ? "page" : null }, icon(ic), h("span", {}, label))));
}

function drawSync() {
  const s = syncStatus.state;
  syncBtn.classList.toggle("spin", s === "syncing");
  syncBtn.title = { idle: "Sync", syncing: "Syncing…", synced: "Synced", error: "Sync failed: " + syncStatus.message, offline: "Offline", signedout: "Sign in to sync" }[s];
  syncBtn.setAttribute("aria-label", syncBtn.title);
  syncBtn.classList.toggle("bad", s === "error" || s === "signedout");
  // banner
  let msg = null, action = null;
  if (!auth.clientIdConfigured()) { msg = "Sync isn't set up yet: add your Google client id in config.js (see README)."; action = ["Open settings", () => { location.hash = "#/settings"; }]; }
  else if (!auth.hasSession()) { msg = "Sign in with Google to load your recipes from Drive. " + auth.SIGNIN_HINT; action = ["Sign in", signInClick]; }
  else if (s === "signedout") { msg = "Sign in again to keep syncing."; action = ["Sign in", signInClick]; }
  else if (s === "error") { msg = "Sync problem: " + syncStatus.message; action = ["Retry", () => syncNow()]; }
  else if (s === "offline") { msg = "You're offline. Changes are saved here and will sync later."; }
  banner.hidden = !msg;
  banner.replaceChildren(...(msg ? [h("span", {}, msg), action ? h("button", { class: "btn tonal small", onClick: action[1] }, action[0]) : null].filter(Boolean) : []));
}
async function signInClick() { try { await auth.signIn(); await syncNow(); } catch (e) { toast(e.message || "Sign-in failed"); } }
function onSyncClick() {
  if (!auth.clientIdConfigured() || !auth.hasSession()) { signInClick(); if (!auth.clientIdConfigured()) location.hash = "#/settings"; return; }
  syncNow().then((ok) => ok && toast("Synced"));
}

let lastFocusSync = 0;
function maybeSync() { if (Date.now() - lastFocusSync > 30_000) { lastFocusSync = Date.now(); syncNow(); } }

(async function start() {
  await store.init();
  store.onLocalEdit(scheduleSync);
  onSyncStatus(drawSync); auth.onAuthChange(drawSync);
  window.addEventListener("hashchange", route);
  window.addEventListener("focus", maybeSync);
  document.addEventListener("visibilitychange", () => { if (document.visibilityState === "visible") maybeSync(); });
  window.addEventListener("online", () => { lastFocusSync = 0; maybeSync(); });
  window.addEventListener("offline", () => drawSync());
  route(); drawSync();
  lastFocusSync = Date.now();
  syncNow();
  if ("serviceWorker" in navigator && location.protocol !== "file:") navigator.serviceWorker.register("sw.js").catch(() => {});
})();
