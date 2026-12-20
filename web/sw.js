// App-shell cache. Same-origin GETs: network first, fall back to the cache (so edits to the app arrive immediately and it
// still opens offline). Everything else (Drive API, Google sign-in, recipe images on other sites) is never intercepted
// or cached here: recipe data lives in IndexedDB.
const CACHE = "pantry-shell-v1";
const SHELL = [
  "./", "index.html", "config.js", "manifest.webmanifest", "css/app.css",
  "js/app.js", "js/auth.js", "js/drive.js", "js/food.js", "js/groceryops.js", "js/image.js", "js/merge.js", "js/store.js", "js/sync.js", "js/timers.js", "js/util.js", "js/view.js",
  "js/views/categories.js", "js/views/common.js", "js/views/cook.js", "js/views/detail.js", "js/views/edit.js", "js/views/grocery.js", "js/views/list.js", "js/views/settings.js",
  "icons/icon.svg", "icons/icon-192.png", "icons/icon-512.png",
];

self.addEventListener("install", (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => Promise.all(SHELL.map((u) => c.add(new Request(u, { cache: "reload" })).catch(() => {})))).then(() => self.skipWaiting()));
});
self.addEventListener("activate", (e) => {
  e.waitUntil(caches.keys().then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener("fetch", (e) => {
  const req = e.request;
  if (req.method !== "GET") return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;
  e.respondWith((async () => {
    try {
      const res = await fetch(req);
      if (res.ok) { const c = await caches.open(CACHE); c.put(req, res.clone()); }
      return res;
    } catch (err) {
      const hit = await caches.match(req, { ignoreSearch: true });
      if (hit) return hit;
      if (req.mode === "navigate") { const idx = await caches.match("index.html"); if (idx) return idx; }
      throw err;
    }
  })());
});
