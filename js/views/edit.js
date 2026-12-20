import { h, icon, toast, confirmDialog } from "../util.js";
import * as store from "../store.js";
import { Servings } from "../food.js";
import { toJpeg } from "../image.js";
import { recipeImage, stars } from "./common.js";

const lines = (s) => s.split(/\r?\n/).map((x) => x.trimEnd()).filter((x) => x.trim().length > 0);

export function editView(root, { id }) {
  const existing = id ? store.getRecipe(id) : null;
  if (id && !existing) { location.hash = "#/"; return; }
  const base = existing ?? store.newRecipe();
  let rating = base.rating, categoryIds = [...(base.categoryIds ?? [])], pendingPhoto = null, clearPhoto = false;

  const f = (label, el, hint) => h("label", { class: "form-row" }, h("span", { class: "lbl" }, label), el, hint ? h("span", { class: "hint" }, hint) : null);
  const inp = (v, type = "text", extra = {}) => h("input", { class: "field", type, value: v ?? "", ...extra });
  const name = inp(base.name, "text", { required: true, autocomplete: "off" });
  const desc = h("textarea", { class: "field", rows: 2 }, base.description);
  const servings = inp(base.servings, "text", { placeholder: "4 servings" });
  const count = inp(base.servingsCount ?? "", "number", { min: "0", step: "any", inputMode: "decimal" });
  const prep = inp(base.prepTime), cook = inp(base.cookTime), totalT = inp(base.totalTime);
  const srcName = inp(base.sourceName), srcUrl = inp(base.sourceUrl, "url"), imageUrl = inp(base.imageUrl, "url");
  const difficulty = inp(base.difficulty);
  const ingredients = h("textarea", { class: "field mono", rows: 10, placeholder: "One per line. End a line with : for a section header." }, (base.ingredients ?? []).join("\n"));
  const directions = h("textarea", { class: "field", rows: 10, placeholder: "One step per line." }, (base.directions ?? []).join("\n"));
  const notes = h("textarea", { class: "field", rows: 3 }, base.notes);
  const nutrition = h("textarea", { class: "field", rows: 2 }, base.nutrition);

  const photoBox = h("div", { class: "photo-edit" });
  const fileInput = h("input", { type: "file", accept: "image/*", hidden: true, onChange: async (e) => {
    const file = e.target.files?.[0]; if (!file) return;
    try { pendingPhoto = await toJpeg(file); clearPhoto = false; drawPhoto(); } catch (err) { toast(err.message); }
    e.target.value = "";
  } });
  function drawPhoto() {
    const prev = pendingPhoto ? h("img", { class: "rimg hero-img", src: URL.createObjectURL(pendingPhoto), alt: "" })
      : clearPhoto ? h("div", { class: "rimg ph hero-img" }, icon("pot", 40)) : recipeImage({ ...base, imageUrl: imageUrl.value }, "hero-img");
    photoBox.replaceChildren(prev, h("div", { class: "row" },
      h("button", { type: "button", class: "btn tonal", onClick: () => fileInput.click() }, icon("photo", 18), "Choose or take photo"),
      (pendingPhoto || (base.photo && !clearPhoto)) ? h("button", { type: "button", class: "btn text", onClick: () => { pendingPhoto = null; clearPhoto = true; drawPhoto(); } }, "Remove photo") : null),
      h("p", { class: "hint" }, "Without a photo, the picture from the source page is used."));
  }
  drawPhoto();
  imageUrl.addEventListener("change", () => { if (!pendingPhoto && !base.photo) drawPhoto(); });

  const catBox = h("div", { class: "chips" });
  function drawCats() {
    const cats = store.liveCategories();
    catBox.replaceChildren(...cats.map((c) => h("button", { type: "button", class: "chip" + (categoryIds.includes(c.id) ? " on" : ""), onClick: () => {
      categoryIds = categoryIds.includes(c.id) ? categoryIds.filter((x) => x !== c.id) : [...categoryIds, c.id]; drawCats();
    } }, c.name)), h("a", { class: "chip", href: "#/categories" }, "Manage…"));
  }
  drawCats();
  const starBox = h("div", {});
  const drawStars = () => starBox.replaceChildren(stars(rating, (n) => { rating = n; drawStars(); }));
  drawStars();

  async function save(e) {
    e.preventDefault();
    const nm = name.value.trim();
    if (!nm) { toast("Give the recipe a name"); name.focus(); return; }
    const newDirs = lines(directions.value);
    // keep manual step links only for steps whose text did not change
    const oldDirs = base.directions ?? [];
    const stepLinks = {};
    for (const [k, v] of Object.entries(base.stepLinks ?? {})) if (newDirs[k] !== undefined && newDirs[k] === oldDirs[k]) stepLinks[k] = v;
    const cnt = count.value.trim() === "" ? null : Number(count.value);
    const rec = {
      ...base, name: nm, description: desc.value.trim(), servings: servings.value.trim(),
      servingsCount: cnt != null && Number.isFinite(cnt) && cnt > 0 ? cnt : (servings.value.trim() ? Servings.parse(servings.value) : null),
      prepTime: prep.value.trim(), cookTime: cook.value.trim(), totalTime: totalT.value.trim(),
      sourceName: srcName.value.trim(), sourceUrl: srcUrl.value.trim(), imageUrl: imageUrl.value.trim(),
      difficulty: difficulty.value.trim(), ingredients: lines(ingredients.value), directions: newDirs, stepLinks,
      notes: notes.value.trim(), nutrition: nutrition.value.trim(), categoryIds, rating,
      pendingImport: false,
    };
    const saved = store.saveRecipe(rec);
    if (pendingPhoto) await store.setPhoto(saved.id, pendingPhoto);
    else if (clearPhoto) store.clearPhoto(saved.id);
    toast("Saved");
    location.hash = "#/recipe/" + saved.id;
  }
  const cancel = async () => { location.hash = existing ? "#/recipe/" + existing.id : "#/"; };

  root.append(h("form", { class: "page form", onSubmit: save },
    h("div", { class: "form-head" }, h("h1", {}, existing ? "Edit recipe" : "New recipe"),
      h("div", { class: "row" }, h("button", { type: "button", class: "btn text", onClick: cancel }, "Cancel"), h("button", { type: "submit", class: "btn filled" }, "Save"))),
    f("Name", name), photoBox, fileInput, f("Description", desc),
    h("div", { class: "grid2" }, f("Servings (as written)", servings), f("Servings count (for scaling)", count, "Leave blank to detect it from the text.")),
    h("div", { class: "grid3" }, f("Prep time", prep), f("Cook time", cook), f("Total time", totalT)),
    h("div", { class: "grid2" }, f("Source name", srcName), f("Source URL", srcUrl)),
    h("div", { class: "grid2" }, f("Image URL", imageUrl), f("Difficulty", difficulty)),
    h("div", { class: "form-row" }, h("span", { class: "lbl" }, "Rating"), starBox),
    h("div", { class: "form-row" }, h("span", { class: "lbl" }, "Categories"), catBox),
    f("Ingredients", ingredients), f("Directions", directions), f("Notes", notes), f("Nutrition", nutrition),
    h("div", { class: "form-foot" }, h("button", { type: "button", class: "btn text", onClick: cancel }, "Cancel"), h("button", { type: "submit", class: "btn filled big" }, "Save recipe"))));
  setTimeout(() => { if (!existing) name.focus(); }, 50);
}
void confirmDialog;
