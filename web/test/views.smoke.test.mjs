// Smoke test: mounts every view against a tiny fake DOM to catch runtime errors and check key output text.
import { test } from "node:test";
import assert from "node:assert/strict";

class Txt { constructor(t) { this.nodeType = 3; this.textContent = String(t); } }
class El {
  constructor(tag) { this.nodeType = 1; this.tagName = tag; this.children = []; this.attrs = {}; this.listeners = {}; this.style = {}; this.dataset = {}; this.className = ""; this.hidden = false;
    const self = this; this.classList = { add: (c) => { self.className += " " + c; }, remove() {}, toggle() {}, contains: (c) => self.className.split(" ").includes(c) }; }
  append(...k) { this.children.push(...k); } replaceChildren(...k) { this.children = k; }
  setAttribute(k, v) { this.attrs[k] = v; } getAttribute(k) { return this.attrs[k]; } toggleAttribute() {}
  addEventListener(t, f) { (this.listeners[t] ??= []).push(f); } removeEventListener() {}
  remove() {} replaceWith() {} closest() { return null; } querySelector() { return null; } focus() {} scrollTo() {} showModal() {} close() {}
  get firstChild() { return this.children[0]; } set textContent(v) { this.children = [new Txt(v)]; }
  get textContent() { return this.children.map((c) => c.textContent).join(""); }
  click() { (this.listeners.click ?? []).forEach((f) => f({ target: this, preventDefault() {} })); }
  find(pred, out = []) { if (pred(this)) out.push(this); this.children.forEach((c) => c.find?.(pred, out)); return out; }
}
globalThis.document = { createElement: (t) => new El(t), createElementNS: (_, t) => new El(t), createTextNode: (t) => new Txt(t), getElementById: () => new El("div"),
  addEventListener() {}, removeEventListener() {}, body: new El("body"), visibilityState: "visible", head: new El("head") };
globalThis.window = { scrollTo() {}, scrollY: 0, addEventListener() {}, removeEventListener() {} };
globalThis.requestAnimationFrame = (f) => f();
Object.defineProperty(globalThis, "navigator", { value: { onLine: true }, configurable: true });
globalThis.location = { hash: "", protocol: "https:", href: "https://x/" };
const ls = new Map();
globalThis.localStorage = { getItem: (k) => ls.get(k) ?? null, setItem: (k, v) => ls.set(k, String(v)), removeItem: (k) => ls.delete(k) };

const store = await import("../js/store.js");
await store.init();
const { listView, addRecipeDialog } = await import("../js/views/list.js");
const { detailView } = await import("../js/views/detail.js");
const { cookView } = await import("../js/views/cook.js");
const { editView } = await import("../js/views/edit.js");
const { categoriesView } = await import("../js/views/categories.js");
const { groceryView } = await import("../js/views/grocery.js");
const { settingsView } = await import("../js/views/settings.js");
const { addIngredients, addManual } = await import("../js/groceryops.js");
const { timerBar, startTimer } = await import("../js/timers.js");
void addRecipeDialog;
await new Promise((r) => setTimeout(r, 0));

const recipe = store.saveRecipe(store.newRecipe({
  name: "Pancakes", servings: "4 servings", servingsCount: 4,
  ingredients: ["For the batter:", "1 1/3 cups all-purpose flour", "2 large eggs", "1 cup milk", "2 tbsp butter, melted"],
  directions: ["Whisk the flour in a bowl.", "Add the eggs and the milk. Mix well.", "Cook on medium for 2-3 minutes per side.", "Add half the milk to the pan."],
  categoryIds: ["meal-breakfast"],
}));
const text = (el) => el.textContent;

test("list shows the recipe and a pending import", () => {
  store.saveRecipe(store.newRecipe({ name: "example.com", sourceUrl: "https://example.com/x", pendingImport: true }));
  const root = new El("div"); listView(root);
  assert.match(text(root), /Pancakes/); assert.match(text(root), /Waiting for your phone to import/);
});
test("detail renders scaled ingredients, inline amounts, timers", () => {
  const root = new El("div"); detailView(root, { id: recipe.id });
  const t = text(root);
  assert.match(t, /1 ⅓ cups all-purpose flour/);
  assert.match(t, /\(1 ⅓ cups\)/);          // inline amount for the flour step
  assert.match(t, /2-3 minutes/);              // timer link text
  assert.match(t, /Start cooking/);
});
test("cook mode builds one page per step with You'll use / Part of", () => {
  const root = new El("div"); const cleanup = cookView(root, { id: recipe.id, query: new URLSearchParams("f=2&s=ORIGINAL") });
  const t = text(root);
  assert.match(t, /Get ready/); assert.match(t, /All done!/); assert.match(t, /You'll use/); assert.match(t, /2 ⅔ cups all-purpose flour/);
  assert.match(t, /Part of:/); assert.match(t, /Ingredients prep/);
  cleanup();
});
test("editor, categories, grocery, settings mount", () => {
  const e = new El("div"); editView(e, { id: recipe.id }); assert.match(text(e), /Edit recipe/);
  const n = new El("div"); editView(n, { id: null }); assert.match(text(n), /New recipe/);
  const c = new El("div"); categoriesView(c); assert.ok(c.find((e) => (e.value ?? e.attrs.value) === "Breakfast").length === 1);
  const s = new El("div"); settingsView(s); assert.match(text(s), /Google Drive sync/);
});
test("grocery: add from recipe merges, groups by aisle", () => {
  const { RecipeView } = await_import_view;
  const v = new RecipeView(store.getRecipe(recipe.id), 1, "ORIGINAL");
  addIngredients(recipe.id, v.scaled);
  addIngredients(recipe.id, v.scaled); // second add merges instead of duplicating... quantities double
  addManual("2 cups rice");
  const g = new El("div"); groceryView(g);
  const t = text(g);
  assert.match(t, /Dairy & Eggs/); assert.match(t, /Pantry/); assert.match(t, /rice/);
  const live = store.liveGrocery();
  assert.equal(live.filter((x) => /flour/.test(x.text)).length, 1);
  assert.match(live.find((x) => /flour/.test(x.text)).text, /2 ⅔ cups/);
});
test("timer bar", async () => {
  const bar = timerBar(); startTimer("x", 90); assert.match(text(bar), /01:30|01:29/);
  const { activeTimers, dismissTimer } = await import("../js/timers.js");
  activeTimers().slice().forEach((t) => dismissTimer(t.id));
  await new Promise((r) => setTimeout(r, 700)); // let the tick loop stop
});
const await_import_view = await import("../js/view.js");
