import { h, icon, dialog, toast, isUrl, host, debounce } from "../util.js";
import * as store from "../store.js";
import { recipeImage, stars } from "./common.js";

let q = "", selCat = null, onlyFav = false, sort = store.getPref("sort", "recent");

const KIND_LABEL = { MEAL: "Meal", CUISINE: "Cuisine", OTHER: "Other" };

export function addRecipeDialog() {
  const input = h("input", { type: "url", placeholder: "https://example.com/best-cookies", inputMode: "url", autocomplete: "off", class: "field" });
  const note = h("p", { class: "hint" }, "A browser can't read other websites, so the recipe is queued and your phone imports it the next time it syncs.");
  const body = h("div", {}, input, note);
  const d = dialog("Add recipe", body, [
    { label: "Type it in", onClick: () => { location.hash = "#/new"; } },
    { label: "Queue import", primary: true, onClick: () => {
      const url = input.value.trim();
      if (!isUrl(url)) { toast("Enter a full web address starting with http"); return false; }
      const r = store.saveRecipe(store.newRecipe({ name: host(url), sourceUrl: url, pendingImport: true }));
      toast("Queued. Your phone will import it on its next sync.");
      location.hash = "#/recipe/" + r.id;
    } },
  ]);
  setTimeout(() => input.focus(), 50);
  return d;
}

export function listView(root) {
  const search = h("input", { type: "search", class: "search", placeholder: "Search recipes", value: q, "aria-label": "Search recipes" });
  const chips = h("div", { class: "chips" });
  const results = h("div", { class: "grid" });
  const sortSel = h("select", { class: "select", "aria-label": "Sort", onChange: (e) => { sort = e.target.value; store.setPref("sort", sort); renderResults(); } },
    [["recent", "Recent"], ["name", "Name"], ["rating", "Rating"]].map(([v, l]) => h("option", { value: v, selected: v === sort }, l)));
  const head = h("div", { class: "toolbar" }, h("div", { class: "search-wrap" }, icon("search", 20), search), sortSel,
    h("button", { class: "btn filled", onClick: addRecipeDialog }, icon("add", 20), h("span", {}, "Add")));
  root.append(h("section", { class: "page" }, head, chips, results));

  search.addEventListener("input", debounce(() => { q = search.value; renderResults(); }, 120));

  function renderChips() {
    const cats = store.liveCategories();
    const kids = [h("button", { class: "chip" + (onlyFav ? " on" : ""), onClick: () => { onlyFav = !onlyFav; render(); } }, icon(onlyFav ? "heart" : "heartO", 16), "Favorites")];
    for (const kind of ["MEAL", "CUISINE", "OTHER"]) {
      const list = cats.filter((c) => (c.kind ?? "OTHER") === kind);
      if (!list.length) continue;
      kids.push(h("span", { class: "chip-label" }, KIND_LABEL[kind]));
      for (const c of list) kids.push(h("button", { class: "chip" + (selCat === c.id ? " on" : ""), onClick: () => { selCat = selCat === c.id ? null : c.id; render(); } }, c.name));
    }
    chips.replaceChildren(...kids);
  }

  function renderResults() {
    const needle = q.trim().toLowerCase();
    let rs = store.liveRecipes();
    if (onlyFav) rs = rs.filter((r) => r.favorite);
    if (selCat) rs = rs.filter((r) => (r.categoryIds ?? []).includes(selCat));
    if (needle) rs = rs.filter((r) => [r.name, r.description, r.sourceName, r.sourceUrl, ...(r.ingredients ?? [])].join("\n").toLowerCase().includes(needle));
    rs.sort(sort === "name" ? (a, b) => a.name.localeCompare(b.name)
      : sort === "rating" ? (a, b) => (b.rating - a.rating) || (b.updatedAt - a.updatedAt)
        : (a, b) => b.updatedAt - a.updatedAt);
    if (!rs.length) {
      results.replaceChildren(h("div", { class: "empty" }, icon("pot", 56),
        h("p", {}, store.liveRecipes().length ? "No recipes match." : "No recipes yet. Add one by web address, or sign in under Settings to bring your recipes over from your phone.")));
      return;
    }
    const catName = new Map(store.liveCategories().map((c) => [c.id, c.name]));
    results.replaceChildren(...rs.map((r) => h("a", { class: "card", href: "#/recipe/" + r.id },
      recipeImage(r, "card-img"),
      h("div", { class: "card-body" },
        h("h3", {}, r.name || "Untitled"),
        r.pendingImport ? h("p", { class: "pending" }, "Waiting for your phone to import…")
          : h("p", { class: "sub" }, [r.rating ? stars(r.rating) : null, r.totalTime || r.cookTime || r.servings || null].filter(Boolean)),
        h("p", { class: "tags" }, (r.categoryIds ?? []).map((id) => catName.get(id)).filter(Boolean).join(" · ")),
      ),
      r.favorite ? h("span", { class: "fav-badge", title: "Favorite" }, icon("heart", 18)) : null)));
  }
  function render() { renderChips(); renderResults(); }
  render();
  return store.subscribe(render);
}
