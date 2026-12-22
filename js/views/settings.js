import { h, icon, toast, confirmDialog } from "../util.js";
import * as store from "../store.js";
import * as auth from "../auth.js";
import { syncNow, syncStatus, onSyncStatus } from "../sync.js";
import { segmented, SYSTEMS } from "./common.js";

export function settingsView(root) {
  const body = h("div", {});
  root.append(h("section", { class: "page narrow" }, h("h1", {}, "Settings"), body));
  function render() {
    const email = auth.savedEmail();
    const m = store.state.meta;
    const dirty = m.dirtyRecipes.length + (m.dirtyCategories ? 1 : 0) + (m.dirtyGrocery ? 1 : 0);
    const status = { idle: "Not synced yet", syncing: "Syncing…", synced: "Up to date", error: "Sync failed: " + syncStatus.message, offline: "Offline", signedout: email ? "Sign in again to continue syncing" : "Not signed in" }[syncStatus.state];
    body.replaceChildren(
      h("div", { class: "panel" }, h("h2", {}, "Google Drive sync"),
        !auth.clientIdConfigured() ? h("div", { class: "notice" }, h("b", {}, "Setup needed. "), "This copy of the web app has no Google client id yet. Put your OAuth Web client id in ", h("code", {}, "web/config.js"), " (see README.md). Until then the app works offline only.") : null,
        h("p", {}, email ? ["Signed in as ", h("b", {}, email)] : "Sign in with the same Google account you use in the Pantry app. Recipes are stored in a hidden app folder in your own Google Drive; nothing is shared with anyone."),
        h("p", { class: "hint" }, status + (m.lastSync ? ` · last sync ${new Date(m.lastSync).toLocaleString()}` : "") + (dirty ? ` · ${dirty} local change${dirty === 1 ? "" : "s"} waiting` : "")),
        h("div", { class: "row" },
          email ? h("button", { class: "btn filled", onClick: () => syncNow() }, icon("sync", 18), "Sync now") : h("button", { class: "btn filled", disabled: !auth.clientIdConfigured(), onClick: async () => { try { await auth.signIn(); await syncNow(); } catch (e) { toast(e.message); } } }, "Sign in with Google"),
          email ? h("button", { class: "btn text", onClick: async () => { try { await auth.switchAccount(); await syncNow(); } catch (e) { toast(e.message); } } }, "Switch account") : null,
          email ? h("button", { class: "btn text danger", onClick: async () => { if (await confirmDialog("Sign out?", "Recipes already on this device stay available offline. Unsynced changes will sync after you sign in again.", "Sign out")) { auth.signOut(); render(); } } }, "Sign out") : null),
        email ? null : h("p", { class: "hint" }, auth.SIGNIN_HINT)),
      h("div", { class: "panel" }, h("h2", {}, "Units"), h("p", { class: "hint" }, "Default unit system when viewing recipes."),
        segmented(SYSTEMS, store.getPref("system", "ORIGINAL"), (v) => { store.setPref("system", v); render(); }, "Units")),
      h("div", { class: "panel" }, h("h2", {}, "This device"),
        h("p", { class: "hint" }, `${store.liveRecipes().length} recipes cached for offline use.`),
        h("button", { class: "btn text danger", onClick: async () => {
          if (dirty && !(await confirmDialog("Unsynced changes", "Some changes have not reached Google Drive yet and will be lost. Continue?", "Reset anyway"))) return;
          if (await confirmDialog("Reset local cache?", "This clears the recipes stored in this browser. They come back from Google Drive on the next sync.", "Reset")) {
            indexedDB.deleteDatabase("pantry"); localStorage.removeItem("pantry.timers"); location.hash = "#/"; location.reload();
          }
        } }, "Reset local cache")),
      h("p", { class: "hint center" }, "Pantry web · recipes sync through your own Google Drive."));
  }
  render();
  const u1 = store.subscribe(render), u2 = onSyncStatus(render), u3 = auth.onAuthChange(render);
  return () => { u1(); u2(); u3(); };
}
