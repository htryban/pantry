import { h, icon, toast, confirmDialog } from "../util.js";
import * as store from "../store.js";

const KINDS = [["MEAL", "Meal"], ["CUISINE", "Cuisine"], ["OTHER", "Other"]];

export function categoriesView(root) {
  const nameIn = h("input", { class: "field", placeholder: "New category", "aria-label": "New category name", autocomplete: "off" });
  const kindSel = h("select", { class: "select", "aria-label": "Kind" }, KINDS.map(([v, l]) => h("option", { value: v }, l)));
  const add = (e) => {
    e.preventDefault();
    const n = nameIn.value.trim(); if (!n) return;
    const all = store.liveCategories();
    store.saveCategory({ id: store.uuid(), name: n, kind: kindSel.value, order: all.reduce((m, c) => Math.max(m, c.order), -1) + 1 });
    nameIn.value = "";
  };
  const list = h("div", {});
  root.append(h("section", { class: "page narrow" }, h("h1", {}, "Categories"),
    h("form", { class: "row add-row", onSubmit: add }, nameIn, kindSel, h("button", { class: "btn filled", type: "submit" }, icon("add", 18), "Add")),
    list));

  function render() {
    const counts = new Map();
    for (const r of store.liveRecipes()) for (const id of r.categoryIds ?? []) counts.set(id, (counts.get(id) ?? 0) + 1);
    const cats = store.liveCategories();
    list.replaceChildren(...KINDS.map(([kind, label]) => {
      const inKind = cats.filter((c) => (c.kind ?? "OTHER") === kind);
      if (!inKind.length) return null;
      return h("div", { class: "cat-group" }, h("h2", {}, label), h("ul", { class: "cat-list" }, inKind.map((c, i) => h("li", {},
        h("input", { class: "field inline", value: c.name, "aria-label": "Category name", onChange: (e) => { const v = e.target.value.trim(); if (v && v !== c.name) store.saveCategory({ ...c, name: v }); else e.target.value = c.name; } }),
        h("span", { class: "count" }, `${counts.get(c.id) ?? 0}`),
        h("select", { class: "select small", "aria-label": "Kind", onChange: (e) => store.saveCategory({ ...c, kind: e.target.value }) }, KINDS.map(([v, l]) => h("option", { value: v, selected: v === (c.kind ?? "OTHER") }, l))),
        h("button", { class: "icon-btn small", "aria-label": "Move up", disabled: i === 0, onClick: () => move(inKind, i, -1) }, arrow(-90)),
        h("button", { class: "icon-btn small", "aria-label": "Move down", disabled: i === inKind.length - 1, onClick: () => move(inKind, i, 1) }, arrow(90)),
        h("button", { class: "icon-btn small danger", "aria-label": "Delete category", onClick: async () => {
          if (await confirmDialog("Delete category?", `"${c.name}" will be removed. Recipes keep their other categories.`, "Delete")) { store.deleteCategory(c.id); toast("Category deleted"); }
        } }, icon("delete", 18))))));
    }).filter(Boolean));
  }
  function arrow(deg) { const i = icon("forward", 18); i.style.transform = `rotate(${deg - 0}deg)`; return i; }
  function move(group, i, d) {
    const a = group[i], b = group[i + d]; if (!b) return;
    // renumber the whole group so orders are unique, then swap
    const arr = group.map((c, k) => ({ c, o: k }));
    [arr[i].o, arr[i + d].o] = [arr[i + d].o, arr[i].o];
    for (const { c, o } of arr) if (c.order !== o || c === a || c === b) store.saveCategory({ ...c, order: o });
  }
  render();
  return store.subscribe(render);
}
