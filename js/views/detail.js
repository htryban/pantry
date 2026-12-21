import { h, icon, toast, confirmDialog, safeUrl, host } from "../util.js";
import * as store from "../store.js";
import { Servings, UnitSystem, isHeaderLine, headerText, Format } from "../food.js";
import { RecipeView } from "../view.js";
import { startTimer } from "../timers.js";
import { addIngredients } from "../groceryops.js";
import { recipeImage, stars, segmented, SYSTEMS } from "./common.js";

const factors = new Map(); // recipe id -> factor (session only)

export function renderSteps(view, onTimer) {
  let n = 0;
  return view.steps.map((s) => {
    if (s.isHeader) return h("li", { class: "step-header" }, h("h3", {}, s.text));
    n++;
    return h("li", { class: "step" }, h("span", { class: "step-n" }, String(n)), h("p", {}, s.segments.map((seg) =>
      seg.type === "amount" ? h("span", { class: "amt" }, seg.text)
        : seg.type === "timer" ? h("button", { class: "timer-link", title: "Start timer", onClick: () => onTimer(seg) }, icon("timer", 16), seg.text)
          : seg.text)));
  });
}

export function systemPref() { return store.getPref("system", "ORIGINAL"); }

export function detailView(root, { id }) {
  let body;
  const render = () => {
    const r = store.getRecipe(id);
    if (!r) { root.replaceChildren(h("section", { class: "page" }, h("div", { class: "empty" }, h("p", {}, "That recipe isn't here (it may have been deleted)."), h("a", { class: "btn filled", href: "#/" }, "Back to recipes")))); return; }
    const scroll = window.scrollY;
    root.replaceChildren(h("section", { class: "page detail" }, r.pendingImport ? pendingBody(r) : (body = recipeBody(r))));
    window.scrollTo(0, scroll);
  };
  render();
  return store.subscribe(render);
}

function pendingBody(r) {
  return h("div", { class: "pending-card" },
    icon("cloud", 56), h("h1", {}, r.name),
    h("p", {}, "Waiting for your phone to import…"),
    h("p", { class: "hint" }, "Open Pantry on your phone and let it sync. It will fetch this page and fill in the ingredients and directions."),
    h("p", {}, safeUrl(r.sourceUrl) ? h("a", { href: safeUrl(r.sourceUrl), target: "_blank", rel: "noopener noreferrer" }, r.sourceUrl) : r.sourceUrl),
    h("div", { class: "row" },
      h("a", { class: "btn tonal", href: "#/edit/" + r.id }, icon("edit", 18), "Type it in instead"),
      h("button", { class: "btn text danger", onClick: () => del(r) }, icon("delete", 18), "Cancel import")));
}

async function del(r) {
  if (await confirmDialog("Delete recipe?", `"${r.name}" will be removed from all your devices.`, "Delete")) {
    store.deleteRecipe(r.id); toast("Recipe deleted"); location.hash = "#/";
  }
}

function recipeBody(r) {
  const factor = factors.get(r.id) ?? 1;
  const system = systemPref();
  const view = new RecipeView(r, factor, system);
  const base = r.servingsCount ?? Servings.parse(r.servings);
  const checks = store.getChecks(r.id);
  const setFactor = (f) => { factors.set(r.id, f); store.notifyChanged(); };
  const catName = new Map(store.liveCategories().map((c) => [c.id, c.name]));

  const meta = [["Prep", tidyTime(r.prepTime)], ["Cook", tidyTime(r.cookTime)], ["Total", tidyTime(r.totalTime)], ["Difficulty", r.difficulty]].filter(([, v]) => v);

  const controls = h("div", { class: "scaling" },
    base ? h("div", { class: "stepper" },
      h("button", { class: "icon-btn tonal", "aria-label": "Fewer servings", onClick: () => setFactor(Math.max(1, Math.round(base * factor) - 1) / base) }, icon("remove")),
      h("div", { class: "stepper-val" }, h("b", {}, String(Math.round(base * factor * 10) / 10)), h("span", {}, "servings")),
      h("button", { class: "icon-btn tonal", "aria-label": "More servings", onClick: () => setFactor((Math.round(base * factor) + 1) / base) }, icon("add"))) : null,
    h("div", { class: "chips tight" }, [[0.5, "½×"], [1, "1×"], [2, "2×"], [3, "3×"]].map(([f, l]) =>
      h("button", { class: "chip" + (Math.abs(factor - f) < 0.001 ? " on" : ""), onClick: () => setFactor(f) }, l))),
    segmented(SYSTEMS, system, (v) => { store.setPref("system", v); store.notifyChanged(); }, "Units"));

  const ingList = h("ul", { class: "ingredients" }, view.scaled.map((p, i) => {
    if (p.isHeader) return h("li", { class: "ing-header" }, h("h3", {}, headerText(p.raw)));
    const on = checks.has(i);
    return h("li", {}, h("label", { class: "ing" + (on ? " done" : "") },
      h("input", { type: "checkbox", checked: on, onChange: (e) => store.setChecked(r.id, i, e.target.checked) }),
      h("span", {}, view.ingredientTexts[i])));
  }));

  const unchecked = () => view.scaled.filter((p, i) => !p.isHeader && !checks.has(i));
  const addToGrocery = () => {
    const items = unchecked();
    if (!items.length) { toast("Everything is checked off"); return; }
    const n = addIngredients(r.id, items);
    toast(`Added ${n} item${n === 1 ? "" : "s"} to your grocery list`);
  };

  return h("div", {},
    h("div", { class: "hero" }, recipeImage(r, "hero-img"),
      h("div", { class: "hero-text" }, h("h1", {}, r.name || "Untitled"),
        r.description ? h("p", { class: "desc" }, r.description) : null)),
    h("div", { class: "actions" },
      h("a", { class: "btn filled big", href: `#/cook/${r.id}?f=${factor}&s=${system}` }, icon("play", 20), "Start cooking"),
      h("button", { class: "icon-btn tonal", "aria-label": r.favorite ? "Remove favorite" : "Favorite", "aria-pressed": String(r.favorite), onClick: () => store.saveRecipe({ ...r, favorite: !r.favorite }) }, icon(r.favorite ? "heart" : "heartO")),
      h("a", { class: "icon-btn tonal", "aria-label": "Edit", href: "#/edit/" + r.id }, icon("edit")),
      h("button", { class: "icon-btn tonal danger", "aria-label": "Delete", onClick: () => del(r) }, icon("delete"))),
    h("div", { class: "meta" },
      stars(r.rating, (n) => store.saveRecipe({ ...r, rating: n })),
      r.servings ? h("span", { class: "pill" }, "Serves " + r.servings.replace(/^\s*(serves|servings?|yields?|makes)[:\s]*/i, "")) : null,
      meta.map(([k, v]) => h("span", { class: "pill" }, `${k} ${v}`)),
      safeUrl(r.sourceUrl) ? h("a", { class: "pill link", href: safeUrl(r.sourceUrl), target: "_blank", rel: "noopener noreferrer" }, icon("link", 16), r.sourceName || host(r.sourceUrl)) : (r.sourceName ? h("span", { class: "pill" }, r.sourceName) : null)),
    (r.categoryIds ?? []).length ? h("div", { class: "chips tight" }, r.categoryIds.map((id) => catName.get(id)).filter(Boolean).map((n) => h("span", { class: "chip static" }, n))) : null,
    controls,
    h("div", { class: "two-col" },
      h("section", { class: "col" },
        h("div", { class: "sec-head" }, h("h2", {}, "Ingredients"),
          h("div", { class: "row" },
            checks.size ? h("button", { class: "btn text", onClick: () => store.clearChecks(r.id) }, "Clear checks") : null,
            h("button", { class: "btn tonal", onClick: addToGrocery }, icon("cart", 18), "Add to grocery list"))),
        r.ingredients.length ? ingList : h("p", { class: "hint" }, "No ingredients yet.")),
      h("section", { class: "col" }, h("h2", {}, "Directions"),
        r.directions.length ? h("ol", { class: "steps" }, renderSteps(view, (seg) => { startTimer(`${r.name} · ${seg.label}`, seg.secs); toast(`Timer started: ${seg.label}`); })) : h("p", { class: "hint" }, "No directions yet."))),
    r.notes ? h("section", { class: "notes" }, h("h2", {}, "Notes"), h("p", { class: "pre" }, r.notes)) : null,
    r.nutrition ? h("section", { class: "notes" }, h("h2", {}, "Nutrition"), h("p", { class: "pre" }, r.nutrition)) : null);
}
void UnitSystem; void isHeaderLine; void Format;

// "20minutes minutes" -> "20 min", "1 hour 5 minutes" -> "1 hr 5 min"; anything else unchanged (matches TimeText.kt).
export function tidyTime(raw) {
  const t = (raw || "").trim();
  const re = /(\d+(?:[.,]\d+)?)\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\b/gi;
  const parts = [...t.matchAll(re)];
  if (!parts.length) return t;
  const rest = t.replace(re, "");
  if (!/^(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s|and|,|\s)*$/i.test(rest)) return t;
  return parts.map((m) => `${m[1]} ${{ h: "hr", m: "min" }[m[2][0].toLowerCase()] || "sec"}`).join(" ");
}
