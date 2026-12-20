// Runs sync.js against an in-memory fake of the Drive appDataFolder REST API (memory-only store, no IndexedDB).
import { test } from "node:test";
import assert from "node:assert/strict";

const files = new Map(); let nextId = 1, ver = 1;
const ls = new Map();
globalThis.localStorage = { getItem: (k) => ls.get(k) ?? null, setItem: (k, v) => ls.set(k, String(v)), removeItem: (k) => ls.delete(k) };
ls.set("pantry.email", "me@example.com");

async function bodyText(body) { return body instanceof Blob ? await body.text() : String(body ?? ""); }
globalThis.fetch = async (url, init = {}) => {
  const u = new URL(url); const method = init.method ?? "GET";
  const json = (o, status = 200) => new Response(JSON.stringify(o), { status });
  const meta = (f) => ({ id: f.id, name: f.name, version: String(f.version), modifiedTime: new Date(f.mtime).toISOString() });
  if (u.pathname === "/drive/v3/files" && method === "GET") {
    assert.equal(u.searchParams.get("spaces"), "appDataFolder");
    return json({ files: [...files.values()].map(meta) });
  }
  if (u.pathname === "/upload/drive/v3/files" && method === "POST") {
    const text = await bodyText(init.body);
    const m = /\{"name":.*?\}/.exec(text); const name = JSON.parse(m[0]).name;
    const content = text.split("\r\n\r\n").slice(2).join("\r\n\r\n").replace(/\r\n--pantry[^\r]*--$/, "");
    const f = { id: "f" + nextId++, name, content, version: ver++, mtime: Date.now() };
    files.set(f.id, f); return json(meta(f));
  }
  const id = u.pathname.split("/").pop();
  if (u.pathname.startsWith("/upload") && method === "PATCH") {
    const f = files.get(id); if (!f) return json({}, 404);
    f.content = await bodyText(init.body); f.version = ver++; f.mtime = Date.now(); return json(meta(f));
  }
  if (method === "GET" && u.searchParams.get("alt") === "media") { const f = files.get(id); return f ? new Response(f.content) : json({}, 404); }
  if (method === "DELETE") { files.delete(id); return new Response(null, { status: 204 }); }
  return json({ error: "unhandled " + method + " " + url }, 500);
};

const auth = await import("../js/auth.js");
auth._setTokenForTests("tok");
const store = await import("../js/store.js");
const sync = await import("../js/sync.js");
await store.init(); // no indexedDB in node: memory-only

test("push local recipe, categories seed; second client pulls and edits; first sees the edit", async () => {
  const rec = store.newRecipe({ name: "Pancakes", ingredients: ["1 cup flour"], extraFuture: { a: 1 } });
  store.saveRecipe(rec);
  await sync.run();
  const names = [...files.values()].map((f) => f.name).sort();
  assert.ok(names.includes(`recipe-${rec.id}.json`)); assert.ok(names.includes("categories.json"));
  assert.equal(JSON.parse([...files.values()].find((f) => f.name === `recipe-${rec.id}.json`).content).extraFuture.a, 1);

  // remote edit (as Android would): newer updatedAt, extra field
  const f = [...files.values()].find((x) => x.name === `recipe-${rec.id}.json`);
  const j = JSON.parse(f.content); j.name = "Pancakes v2"; j.updatedAt += 1000; j.androidOnly = "keep me";
  f.content = JSON.stringify(j); f.version = ver++;
  await sync.run();
  assert.equal(store.getRecipe(rec.id).name, "Pancakes v2");
  assert.equal(store.getRecipe(rec.id).androidOnly, "keep me");

  // local edit spreads the original, so unknown fields survive the round trip
  store.saveRecipe({ ...store.getRecipe(rec.id), rating: 4 });
  await sync.run();
  const back = JSON.parse([...files.values()].find((x) => x.name === `recipe-${rec.id}.json`).content);
  assert.equal(back.rating, 4); assert.equal(back.androidOnly, "keep me");
});

test("delete becomes tombstone on Drive; grocery list round trips", async () => {
  const rec = store.newRecipe({ name: "Gone" }); store.saveRecipe(rec); await sync.run();
  store.deleteRecipe(rec.id); await sync.run();
  const f = [...files.values()].find((x) => x.name === `recipe-${rec.id}.json`);
  assert.equal(JSON.parse(f.content).deleted, true);
  assert.equal(store.getRecipe(rec.id), null);
  store.saveGroceryItems([{ id: "g1", text: "2 eggs", name: "eggs", quantity: 2, unit: null, aisle: "Dairy & Eggs", checked: false, recipeIds: [], order: 0 }]);
  await sync.run();
  assert.equal(JSON.parse([...files.values()].find((x) => x.name === "grocery.json").content).items[0].text, "2 eggs");
});

test("photo upload and download by name", async () => {
  const rec = store.newRecipe({ name: "Pic" }); store.saveRecipe(rec);
  await store.setPhoto(rec.id, new Blob([new Uint8Array([1, 2, 3])], { type: "image/jpeg" }));
  const name = store.getRecipe(rec.id).photo;
  assert.match(name, new RegExp(`^photo-${rec.id}-[0-9a-f]{8}\\.jpg$`));
  await sync.run();
  assert.ok([...files.values()].some((f) => f.name === name));
});
