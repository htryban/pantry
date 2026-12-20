// Everything the UI needs to display a recipe at a given scale (port of ui/common/StepRender.kt RecipeView).
import { IngredientParser, Scaler, Format, StepAnnotator, StepScaler, DurationFinder, isHeaderLine, headerText } from "./food.js";

export class RecipeView {
  constructor(recipe, factor, system) {
    this.recipe = recipe; this.factor = factor; this.system = system;
    this.parsed = recipe.ingredients.map((l) => IngredientParser.parse(l));
    this.scaled = this.parsed.map((p) => (p.isHeader ? p : Scaler.scale(p, factor, system)));
    this.ingredientTexts = this.scaled.map((p) => (p.isHeader ? p.name : Format.ingredient(p, system)));
    this.mentions = StepAnnotator.annotate(recipe.directions, this.parsed);
    this.steps = recipe.directions.map((s, i) => this.#buildStep(i, s));
  }

  #manual(step) {
    const links = this.recipe.stepLinks?.[step];
    return links ? links.filter((i) => i >= 0 && i < this.parsed.length && !this.parsed[i].isHeader) : null;
  }
  /** Ingredient indices whose amount is shown inline (manual links replace automatic matches). */
  annotated(step) {
    return this.#manual(step) ?? [...new Set((this.mentions[step] ?? []).filter((m) => m.full).map((m) => m.ingredientIndex))];
  }
  /** Ingredients mentioned in a step only in part ("add half the broth"). */
  partial(step) {
    if (this.#manual(step)) return [];
    const full = new Set(this.annotated(step));
    return [...new Set((this.mentions[step] ?? []).map((m) => m.ingredientIndex))].filter((i) => !full.has(i));
  }

  #buildStep(index, text) {
    if (isHeaderLine(text)) return { text: headerText(text), segments: [{ type: "text", text: headerText(text) }], isHeader: true, timers: [] };
    const ms = (this.mentions[index] ?? []).filter((m) => m.start >= 0 && m.start <= m.end && m.end <= text.length).sort((a, b) => a.start - b.start);
    const wanted = new Set(this.annotated(index));
    let sb = "";
    const notes = []; // [start,end)
    let cursor = 0;
    const used = new Set();
    for (const m of ms) {
      if (m.start < cursor) continue;
      sb += StepScaler.scale(text.substring(cursor, m.start), this.factor, this.system);
      sb += text.substring(m.start, m.end);
      cursor = m.end;
      if (wanted.has(m.ingredientIndex) && !used.has(m.ingredientIndex)) {
        used.add(m.ingredientIndex);
        const meas = Format.measure(this.scaled[m.ingredientIndex], this.system);
        if (meas.trim()) { sb += " "; const s = sb.length; sb += "(" + meas + ")"; notes.push([s, sb.length]); }
      }
    }
    sb += StepScaler.scale(text.substring(cursor), this.factor, this.system);
    // manual links without a matched mention: append at the end
    for (const ing of wanted) {
      if (used.has(ing)) continue;
      const meas = Format.measure(this.scaled[ing], this.system);
      if (!meas.trim()) continue;
      const nm = this.parsed[ing].name.trim() || this.parsed[ing].raw;
      sb += " "; const s = sb.length; sb += "(" + meas + " " + nm + ")"; notes.push([s, sb.length]);
    }
    const timers = DurationFinder.find(sb).filter((sp) =>
      sp.start >= 0 && sp.start < sp.end && sp.end <= sb.length && !notes.some(([a, b]) => (sp.start >= a && sp.start < b) || (sp.end - 1 >= a && sp.end - 1 < b)));
    // segments for rendering
    const marks = [...notes.map(([a, b]) => ({ a, b, type: "amount" })), ...timers.map((t) => ({ a: t.start, b: t.end, type: "timer", t }))].sort((x, y) => x.a - y.a);
    const segments = [];
    let pos = 0;
    for (const mk of marks) {
      if (mk.a < pos) continue;
      if (mk.a > pos) segments.push({ type: "text", text: sb.substring(pos, mk.a) });
      if (mk.type === "amount") segments.push({ type: "amount", text: sb.substring(mk.a, mk.b) });
      else segments.push({ type: "timer", text: sb.substring(mk.a, mk.b), secs: Math.max(mk.t.maxSeconds, mk.t.minSeconds), label: mk.t.label });
      pos = mk.b;
    }
    if (pos < sb.length) segments.push({ type: "text", text: sb.substring(pos) });
    return { text: sb, segments, isHeader: false, timers };
  }
}

export function formatDuration(totalSeconds) {
  const s = Math.max(0, Math.floor(totalSeconds));
  const hh = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), sec = s % 60;
  const p = (n) => String(n).padStart(2, "0");
  return hh > 0 ? `${hh}:${p(m)}:${p(sec)}` : `${p(m)}:${p(sec)}`;
}
