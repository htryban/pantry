// Runs every case in fixtures/food-vectors.json (shared with the Kotlin VectorsTest).
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, existsSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, resolve } from "node:path";
import {
  IngredientParser, Scaler, Format, Servings, StepAnnotator, StepScaler, DurationFinder, Grocery, Amount,
} from "../js/food.js";

const here = dirname(fileURLToPath(import.meta.url));
const candidates = [process.env.FOOD_VECTORS, resolve(here, "../../fixtures/food-vectors.json"), resolve(here, "../fixtures/food-vectors.json")].filter(Boolean);
const file = candidates.find((f) => existsSync(f));
assert.ok(file, "food-vectors.json not found");
const V = JSON.parse(readFileSync(file, "utf8"));
const near = (a, b) => Math.abs(a - b) < 1e-4;

function run(name, cases, fn) {
  test(name, () => {
    const fails = [];
    for (const c of cases ?? []) {
      try { fn(c, (label, exp, act) => { if (JSON.stringify(exp) !== JSON.stringify(act)) fails.push(`${label}\n    expected: ${JSON.stringify(exp)}\n    actual:   ${JSON.stringify(act)}`); }); }
      catch (e) { fails.push(`${JSON.stringify(c).slice(0, 120)} threw ${e.stack}`); }
    }
    assert.equal(fails.length, 0, `${fails.length} failure(s):\n` + fails.join("\n"));
  });
}

run("parse", V.parse, (c, check) => {
  const p = IngredientParser.parse(c.in);
  const l = `parse '${c.in}'`;
  if ("header" in c) check(`${l} header`, c.header, p.isHeader);
  if ("amount" in c) {
    if (c.amount === null) check(`${l} amount`, null, p.amount);
    else if (!(p.amount && near(p.amount.min, c.amount[0]) && near(p.amount.max, c.amount[1]))) check(`${l} amount`, c.amount, p.amount);
  }
  if ("unit" in c) check(`${l} unit`, c.unit, p.unit ? p.unit.id : null);
  if ("name" in c) check(`${l} name`, c.name, p.name);
  if ("note" in c) check(`${l} note`, c.note, p.note);
});
run("format", V.format, (c, check) => check(`format ${c.amount}`, c.out, Format.amount(new Amount(c.amount[0], c.amount[1]))));
run("scale", V.scale, (c, check) =>
  check(`scale '${c.in}' x${c.factor} ${c.system}`, c.out, Format.ingredient(Scaler.scale(IngredientParser.parse(c.in), c.factor, c.system), c.system)));
run("servings", V.servings, (c, check) => check(`servings '${c.in}'`, c.out, Servings.parse(c.in)));
run("durations", V.durations, (c, check) => {
  const got = DurationFinder.find(c.in).map((s) => [c.in.substring(s.start, s.end), s.minSeconds, s.maxSeconds, s.label]);
  check(`durations '${c.in}'`, c.spans.map((s) => [s.text, s.min, s.max, s.label]), got);
});
run("stepScale", V.stepScale, (c, check) => check(`stepScale '${c.in}' x${c.factor} ${c.system}`, c.out, StepScaler.scale(c.in, c.factor, c.system)));
run("annotate", V.annotate, (c, check) => {
  const ings = c.ingredients.map((x) => IngredientParser.parse(x));
  const got = StepAnnotator.annotate(c.steps, ings).map((ms, i) => ms.map((m) => ({ ing: m.ingredientIndex, text: c.steps[i].substring(m.start, m.end), full: m.full })));
  check(`annotate ${JSON.stringify(c.steps)}`, c.out, got);
});
run("grocery", V.grocery, (c, check) =>
  check(`grocery ${JSON.stringify(c.in)}`, c.out, Grocery.merge(c.in.map((x) => IngredientParser.parse(x))).map((p) => Format.ingredient(p))));
run("measure", V.measure, (c, check) => check(`measure '${c.in}'`, c.out, Format.measure(IngredientParser.parse(c.in))));
run("aisle", V.aisle, (c, check) => check(`aisle '${c.in}'`, c.out, Grocery.aisle(c.in)));
