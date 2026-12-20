// Port of ui/grocery/GroceryOps.kt.
import { IngredientParser, Format, Grocery } from "./food.js";
import * as store from "./store.js";

const key = (name) => (name ?? "").trim().toLowerCase();
const text = (p) => (p.isHeader ? p.name : Format.ingredient(p));

/** Adds already-scaled ingredients to the grocery list, merging with unchecked items. Returns the number of lines added/merged. */
export function addIngredients(recipeId, scaled) {
  const incoming = scaled.filter((p) => !p.isHeader && p.raw.trim());
  if (!incoming.length) return 0;
  const all = store.liveGrocery();
  const existing = all.filter((g) => !g.checked);
  const maxOrder = all.reduce((m, g) => Math.max(m, g.order), -1);
  const combined = [...existing.map((g) => IngredientParser.parse(g.text)), ...incoming];
  const merged = Grocery.merge(combined);
  const reuse = new Set();
  const toDelete = [];
  const out = merged.filter((m) => !m.isHeader).map((m, i) => {
    const matches = existing.filter((g) => (key(g.name) || key(IngredientParser.parse(g.text).name)) === key(m.name));
    const keep = matches.find((g) => { if (reuse.has(g.id)) return false; reuse.add(g.id); return true; });
    toDelete.push(...matches.filter((g) => g !== keep && !reuse.has(g.id)).map((g) => g.id));
    const ids = [...new Set([...matches.flatMap((g) => g.recipeIds ?? []), ...(recipeId ? [recipeId] : [])])];
    return {
      ...(keep ?? {}),
      id: keep?.id ?? store.uuid(), text: text(m), name: m.name, quantity: m.amount ? m.amount.min : null, unit: m.unit ? m.unit.id : null,
      aisle: Grocery.aisle(m.name), checked: false, recipeIds: ids, order: keep?.order ?? maxOrder + 1 + i,
    };
  });
  const keepIds = new Set(out.map((o) => o.id));
  const del = [...new Set([...toDelete, ...existing.map((g) => g.id)].filter((id) => !keepIds.has(id)))];
  store.saveGroceryItems(out);
  if (del.length) store.deleteGroceryItems(del);
  return incoming.length;
}

export function addManual(t) {
  const p = IngredientParser.parse(t);
  const order = store.liveGrocery().reduce((m, g) => Math.max(m, g.order), -1) + 1;
  store.saveGroceryItems([{
    id: store.uuid(), text: t.trim(), name: (p.name.trim() || t.trim()).toLowerCase(), quantity: p.amount ? p.amount.min : null,
    unit: p.unit ? p.unit.id : null, aisle: Grocery.aisle(p.name.trim() ? p.name : t), checked: false, recipeIds: [], order,
  }]);
}
