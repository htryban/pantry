import { h, icon, toast } from "../util.js";
import * as store from "../store.js";
import { addManual } from "../groceryops.js";

const AISLES = ["Produce", "Meat & Seafood", "Dairy & Eggs", "Bakery", "Pantry", "Spices", "Frozen", "Canned & Jarred", "Beverages", "Other"];

export function groceryView(root) {
  const input = h("input", { class: "field", placeholder: "Add an item (e.g. 2 cups rice)", "aria-label": "Add item", autocomplete: "off" });
  const list = h("div", {});
  const clearBtn = h("button", { class: "btn tonal", onClick: () => {
    const ids = store.liveGrocery().filter((g) => g.checked).map((g) => g.id);
    store.deleteGroceryItems(ids); toast(`Cleared ${ids.length} item${ids.length === 1 ? "" : "s"}`);
  } }, "Clear checked");
  root.append(h("section", { class: "page narrow" }, h("div", { class: "form-head" }, h("h1", {}, "Grocery list"), clearBtn),
    h("form", { class: "row add-row", onSubmit: (e) => { e.preventDefault(); const t = input.value.trim(); if (t) { addManual(t); input.value = ""; } } },
      input, h("button", { class: "btn filled", type: "submit" }, icon("add", 18), "Add")), list));

  function render() {
    const items = store.liveGrocery();
    clearBtn.hidden = !items.some((g) => g.checked);
    if (!items.length) { list.replaceChildren(h("div", { class: "empty" }, icon("cart", 56), h("p", {}, "Your list is empty. Add items above, or use “Add to grocery list” on a recipe."))); return; }
    const names = new Map(store.liveRecipes().map((r) => [r.id, r.name]));
    const byAisle = new Map();
    for (const g of items) { const a = AISLES.includes(g.aisle) ? g.aisle : (g.aisle || "Other"); if (!byAisle.has(a)) byAisle.set(a, []); byAisle.get(a).push(g); }
    const order = [...AISLES.filter((a) => byAisle.has(a)), ...[...byAisle.keys()].filter((a) => !AISLES.includes(a))];
    list.replaceChildren(...order.map((a) => h("div", { class: "aisle" }, h("h2", {}, a),
      h("ul", { class: "grocery" }, byAisle.get(a).sort((x, y) => (x.checked - y.checked) || (x.order - y.order)).map((g) =>
        h("li", {}, h("label", { class: "ing" + (g.checked ? " done" : "") },
          h("input", { type: "checkbox", checked: g.checked, onChange: (e) => store.saveGroceryItems([{ ...g, checked: e.target.checked }]) }),
          h("span", {}, g.text, (g.recipeIds ?? []).length ? h("small", { class: "from" }, " · " + g.recipeIds.map((id) => names.get(id)).filter(Boolean).join(", ")) : null)),
        h("button", { class: "icon-btn small", "aria-label": "Remove " + g.text, onClick: () => store.deleteGroceryItems([g.id]) }, icon("close", 18))))))));
  }
  render();
  return store.subscribe(render);
}
