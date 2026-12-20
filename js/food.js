// Pantry food engine: a line-for-line port of the Kotlin engine so results match the Android app.
// Ported from app/src/main/java/com/trydent/pantry/core/food/:
//   FoodApi.kt (types, public objects), Parser.kt (Headers, IngredientParserImpl), Units.kt (Units, Num),
//   Minced.kt (MincedEquivalent), Scale.kt (Tidy, ScalerImpl, Plural), FormatImpl.kt (FormatImpl, ServingsImpl), StepScale.kt (StepScalerImpl),
//   Annotate.kt (AnnotatorImpl), Durations.kt (DurationImpl), GroceryImpl.kt (GroceryImpl).
// Same function names and order as the Kotlin so the two can be diffed. Verified by test/food.test.mjs
// against fixtures/food-vectors.json (shared with the Kotlin VectorsTest).

// ------------------------------------------------------------------ helpers (Kotlin stdlib stand-ins)
const isDigitC = (c) => c !== undefined && c >= "0" && c <= "9";
const isLetter = (c) => c !== undefined && /\p{L}/u.test(c);
const isLetterOrDigit = (c) => c !== undefined && /[\p{L}\p{Nd}]/u.test(c);
const isLowerCase = (c) => c !== undefined && /\p{Ll}/u.test(c);
const trimStartC = (s, chars) => { let i = 0; while (i < s.length && chars.includes(s[i])) i++; return s.slice(i); };
const trimEndC = (s, chars) => { let i = s.length; while (i > 0 && chars.includes(s[i - 1])) i--; return s.slice(0, i); };
const trimC = (s, chars) => trimEndC(trimStartC(s, chars), chars);
const re = (src, flags = "") => new RegExp(src, flags);
const full = (r, s) => new RegExp("^(?:" + r.source + ")$", r.flags).test(s);
/** Kotlin Regex.find(s, from): first match at or after `from`, or null. */
function findFrom(regex, s, from = 0) {
  const g = new RegExp(regex.source, regex.flags.replace("g", "") + "g");
  g.lastIndex = from;
  return g.exec(s);
}
const endOf = (m) => m.index + m[0].length; // Kotlin range.last + 1
const sortBy = (arr, key) => arr.map((v, i) => [v, i]).sort((a, b) => (key(a[0]) - key(b[0])) || (a[1] - b[1])).map((x) => x[0]);

// ------------------------------------------------------------------ FoodApi.kt
export const UnitSystem = Object.freeze({ ORIGINAL: "ORIGINAL", US: "US", METRIC: "METRIC" });
export const Dimension = Object.freeze({ VOLUME: "VOLUME", MASS: "MASS", COUNT: "COUNT", LENGTH: "LENGTH", TEMPERATURE: "TEMPERATURE", OTHER: "OTHER" });

export class Amount {
  constructor(min, max = min) { this.min = min; this.max = max; }
  get isRange() { return this.max !== this.min; }
  times(f) { return new Amount(this.min * f, this.max * f); }
  equals(o) { return o != null && this.min === o.min && this.max === o.max; }
}

export function parsedIngredient(o) {
  return { raw: "", isHeader: false, amount: null, unit: null, name: "", note: "", ...o };
}
const sameParsed = (a, b) =>
  a.raw === b.raw && a.isHeader === b.isHeader && a.name === b.name && a.note === b.note && a.unit === b.unit &&
  ((a.amount == null && b.amount == null) || (a.amount != null && a.amount.equals(b.amount)));

// ------------------------------------------------------------------ Units.kt
export const Units = (() => {
  const v = (id, base, s, p, sys) => ({ id, dimension: Dimension.VOLUME, toBase: base, singular: s, plural: p, system: sys });
  const m = (id, base, s, p, sys) => ({ id, dimension: Dimension.MASS, toBase: base, singular: s, plural: p, system: sys });
  const c = (id, s, p) => ({ id, dimension: Dimension.COUNT, toBase: 1.0, singular: s, plural: p, system: UnitSystem.ORIGINAL });
  const U = {};
  U.TSP = v("tsp", 4.92892159375, "tsp", "tsp", UnitSystem.US);
  U.TBSP = v("tbsp", 14.78676478125, "tbsp", "tbsp", UnitSystem.US);
  U.FLOZ = v("floz", 29.5735295625, "fl oz", "fl oz", UnitSystem.US);
  U.CUP = v("cup", 236.5882365, "cup", "cups", UnitSystem.US);
  U.PINT = v("pint", 473.176473, "pint", "pints", UnitSystem.US);
  U.QUART = v("quart", 946.352946, "quart", "quarts", UnitSystem.US);
  U.GALLON = v("gallon", 3785.411784, "gallon", "gallons", UnitSystem.US);
  U.ML = v("ml", 1.0, "ml", "ml", UnitSystem.METRIC);
  U.L = v("l", 1000.0, "l", "l", UnitSystem.METRIC);
  U.OZ = m("oz", 28.349523125, "oz", "oz", UnitSystem.US);
  U.LB = m("lb", 453.59237, "lb", "lb", UnitSystem.US);
  U.G = m("g", 1.0, "g", "g", UnitSystem.METRIC);
  U.KG = m("kg", 1000.0, "kg", "kg", UnitSystem.METRIC);
  U.PINCH = c("pinch", "pinch", "pinches");
  U.DASH = c("dash", "dash", "dashes");
  U.CLOVE = c("clove", "clove", "cloves");
  U.CAN = c("can", "can", "cans");
  U.JAR = c("jar", "jar", "jars");
  U.PACKAGE = c("package", "package", "packages");
  U.STICK = c("stick", "stick", "sticks");
  U.SLICE = c("slice", "slice", "slices");
  U.BUNCH = c("bunch", "bunch", "bunches");
  U.SPRIG = c("sprig", "sprig", "sprigs");
  U.HEAD = c("head", "head", "heads");
  U.STALK = c("stalk", "stalk", "stalks");
  U.HANDFUL = c("handful", "handful", "handfuls");
  U.BOTTLE = c("bottle", "bottle", "bottles");
  U.BAG = c("bag", "bag", "bags");
  U.BOX = c("box", "box", "boxes");
  U.STRIP = c("strip", "strip", "strips");
  U.PIECE = c("piece", "piece", "pieces");

  U.all = [U.TSP, U.TBSP, U.FLOZ, U.CUP, U.PINT, U.QUART, U.GALLON, U.ML, U.L, U.OZ, U.LB, U.G, U.KG,
    U.PINCH, U.DASH, U.CLOVE, U.CAN, U.JAR, U.PACKAGE, U.STICK, U.SLICE, U.BUNCH, U.SPRIG, U.HEAD, U.STALK, U.HANDFUL, U.BOTTLE, U.BAG, U.BOX, U.STRIP, U.PIECE];
  const byIdMap = new Map(U.all.map((u) => [u.id, u]));
  const aliases = new Map();
  const a = (u, ...names) => names.forEach((n) => aliases.set(n, u));
  a(U.TSP, "tsp", "tsps", "teaspoon", "teaspoons", "tspn");
  a(U.TBSP, "tbsp", "tbsps", "tbs", "tb", "tbl", "tbls", "tablespoon", "tablespoons", "tblsp", "tblspn");
  a(U.FLOZ, "floz", "fluid ounce", "fluid ounces", "fl oz", "fl. oz", "fl-oz");
  a(U.CUP, "cup", "cups", "c");
  a(U.PINT, "pint", "pints", "pt", "pts");
  a(U.QUART, "quart", "quarts", "qt", "qts");
  a(U.GALLON, "gallon", "gallons", "gal");
  a(U.ML, "ml", "milliliter", "milliliters", "millilitre", "millilitres");
  a(U.L, "l", "liter", "liters", "litre", "litres");
  a(U.OZ, "oz", "ounce", "ounces");
  a(U.LB, "lb", "lbs", "pound", "pounds");
  a(U.G, "g", "gram", "grams", "gm", "gms");
  a(U.KG, "kg", "kgs", "kilogram", "kilograms", "kilo", "kilos");
  a(U.PINCH, "pinch", "pinches"); a(U.DASH, "dash", "dashes");
  a(U.CLOVE, "clove", "cloves"); a(U.CAN, "can", "cans", "tin", "tins");
  a(U.JAR, "jar", "jars"); a(U.PACKAGE, "package", "packages", "pkg", "pkgs", "packet", "packets");
  a(U.STICK, "stick", "sticks"); a(U.SLICE, "slice", "slices");
  a(U.BUNCH, "bunch", "bunches"); a(U.SPRIG, "sprig", "sprigs");
  a(U.HEAD, "head", "heads"); a(U.STALK, "stalk", "stalks");
  a(U.HANDFUL, "handful", "handfuls"); a(U.BOTTLE, "bottle", "bottles");
  a(U.BAG, "bag", "bags"); a(U.BOX, "box", "boxes");
  a(U.STRIP, "strip", "strips"); a(U.PIECE, "piece", "pieces");

  U.byId = (id) => byIdMap.get(id) ?? null;
  /** Look up a unit by written form ("Tbsp.", "T", "cups"). Case matters only for the single letters t/T, c/C, l/L. */
  U.find = (word) => {
    const w = trimEndC(word.trim(), ".");
    if (w.length === 0) return null;
    switch (w) {
      case "T": return U.TBSP;
      case "t": return U.TSP;
      case "C": case "c": return U.CUP;
      case "L": case "l": return U.L;
      case "mL": return U.ML;
      default: return aliases.get(w.toLowerCase()) ?? null;
    }
  };
  /** Long names used when rewriting step text that was written long ("tablespoons"). */
  U.longName = (u, plural) => {
    switch (u.id) {
      case "tsp": return plural ? "teaspoons" : "teaspoon";
      case "tbsp": return plural ? "tablespoons" : "tablespoon";
      case "floz": return plural ? "fluid ounces" : "fluid ounce";
      case "oz": return plural ? "ounces" : "ounce";
      case "lb": return plural ? "pounds" : "pound";
      case "g": return plural ? "grams" : "gram";
      case "kg": return plural ? "kilograms" : "kilogram";
      case "ml": return plural ? "milliliters" : "milliliter";
      case "l": return plural ? "liters" : "liter";
      default: return plural ? u.plural : u.singular;
    }
  };
  return U;
})();

/** Number parsing shared by the parser, step scaler, duration finder and servings parser. */
export const Num = (() => {
  const UNI = new Map([
    ["½", 0.5], ["⅓", 1.0 / 3], ["⅔", 2.0 / 3], ["¼", 0.25], ["¾", 0.75],
    ["⅕", 0.2], ["⅖", 0.4], ["⅗", 0.6], ["⅘", 0.8], ["⅙", 1.0 / 6], ["⅚", 5.0 / 6],
    ["⅛", 0.125], ["⅜", 0.375], ["⅝", 0.625], ["⅞", 0.875],
  ]);
  const isDigit = isDigitC;

  /** One quantity at pos: "2", "2.5", "1/3", "1 1/2", "1½", "1 ½", "½". Returns [value, endIndex]. */
  function parseAt(s, pos) {
    const n = s.length;
    if (pos >= n) return null;
    const c = s[pos];
    if (UNI.has(c)) return [UNI.get(c), pos + 1];
    if (!isDigit(c)) return null;
    let j = pos;
    while (j < n && isDigit(s[j])) j++;
    if (j + 1 < n && s[j] === "." && isDigit(s[j + 1])) {
      let k = j + 1;
      while (k < n && isDigit(s[k])) k++;
      return [parseFloat(s.substring(pos, k)), k];
    }
    const intVal = parseFloat(s.substring(pos, j));
    // "11/2" is almost always a typo for "1 1/2" (also 13/4, 11/4)
    if (j - pos === 2 && j + 1 < n && s[j] === "/" && isDigit(s[j + 1]) && (j + 2 >= n || !isDigit(s[j + 2])) &&
      s[pos] !== "0" && s[pos + 1] < s[j + 1] && s[pos + 1] !== "0") {
      return [(s.charCodeAt(pos) - 48) + (s.charCodeAt(pos + 1) - 48) / (s.charCodeAt(j + 1) - 48), j + 2];
    }
    if (j + 1 < n && s[j] === "/" && isDigit(s[j + 1])) {
      let k = j + 1;
      while (k < n && isDigit(s[k])) k++;
      const den = parseFloat(s.substring(j + 1, k));
      if (den !== 0.0) return [intVal / den, k];
    }
    if (j - pos <= 3) {
      let k = j;
      const spaced = k < n && s[k] === " ";
      if (spaced) k++;
      if (k < n) {
        if (UNI.has(s[k])) return [intVal + UNI.get(s[k]), k + 1];
        if (spaced && isDigit(s[k])) {
          let e = k;
          while (e < n && isDigit(s[e])) e++;
          if (e + 1 < n && s[e] === "/" && isDigit(s[e + 1])) {
            let f = e + 1;
            while (f < n && isDigit(s[f])) f++;
            const den = parseFloat(s.substring(e + 1, f));
            if (den !== 0.0) return [intVal + parseFloat(s.substring(k, e)) / den, f];
          }
        }
      }
    }
    return [intVal, j];
  }

  /** A quantity or a range ("2-3", "2 to 3", "2–3", "¼-1/2"). Returns [Amount, endIndex]. */
  function parseRange(s, pos) {
    const a = parseAt(s, pos);
    if (a == null) return null;
    const i = a[1];
    let j = i;
    while (j < s.length && s[j] === " ") j++;
    let sepEnd = -1;
    if (j < s.length && (s[j] === "-" || s[j] === "–" || s[j] === "—")) sepEnd = j + 1;
    else if (j > i && s.substr(j, 3).toLowerCase() === "to ") sepEnd = j + 2;
    if (sepEnd > 0) {
      let k = sepEnd;
      while (k < s.length && s[k] === " ") k++;
      const b = parseAt(s, k);
      if (b != null) {
        const hi = b[0];
        const glued = j === i && k === sepEnd;
        if (glued && hi < 1.0 && a[0] === Math.floor(a[0]) && s.substring(k, b[1]).includes("/"))
          return [new Amount(a[0] + hi), b[1]];
        if (hi >= a[0]) return [new Amount(a[0], hi), b[1]];
      }
    }
    return [new Amount(a[0]), i];
  }
  return { UNI, UNI_CHARS: "½⅓⅔¼¾⅕⅖⅗⅘⅙⅚⅛⅜⅝⅞", isDigit, parseAt, parseRange };
})();

// ------------------------------------------------------------------ Parser.kt
const Headers = (() => {
  const HEADER_WORDS = /FOR|SAUCE|TOPPINGS?|DOUGH|FILLING|MARINADE|GARNISH|CRUST|DRESSING|SERVING|ASSEMBLY|OPTIONAL|BATTER|GLAZE|FROSTING|SEASONING|INGREDIENTS|DIRECTIONS|INSTRUCTIONS|CAKE|COOKIES?|TOPPING|SALAD|BASE|RUB|BRINE|SYRUP|SPICE|MIX/;
  const FIRST_OK = new Set(["FOR", "INGREDIENTS", "DIRECTIONS", "TOPPING", "TOPPINGS", "OPTIONAL"]);
  /** Returns the header text if raw is a section header line, else null. */
  function name(raw) {
    const s1 = trimC(raw.trim(), "*_").trim();
    if (s1.length === 0) return null;
    if (s1.startsWith("#")) { const t = trimEndC(trimEndC(trimStartC(s1, "#"), "#").trim(), ":").trim(); return t.length ? t : null; }
    if (s1.length > 60) return null;
    const hasDigit = [...s1].some((c) => c >= "0" && c <= "9");
    if (s1.endsWith(":") && !hasDigit && !s1.includes(",") && s1.length <= 60) {
      return trimC(s1.slice(0, -1).trim(), "*_").trim();
    }
    if (hasDigit) return null;
    const letters = [...s1].filter((c) => isLetter(c)).join("");
    if (letters.length >= 3 && letters === letters.toUpperCase() && s1.length <= 40) {
      const words = trimC(s1, ": -").split(/\s+/);
      if (words.length >= 3 || (words.length >= 2 && words.some((w) => full(HEADER_WORDS, w))) ||
        (full(HEADER_WORDS, words[0]) && words.length >= 1 && FIRST_OK.has(words[0]))) return trimC(s1, ": -");
    }
    if (/^for (the|a|an) [a-z' -]+$/i.test(s1) && s1.length <= 40) return s1;
    return null;
  }
  return { name };
})();

const IngredientParserImpl = (() => {
  const WS = /\s+/g;
  const BULLET = /^(?:[•·▢☐□◦▪*]+\s*|[-–—]+\s+)+/;
  const NUMWORDS = new Map([["one", 1], ["two", 2], ["three", 3], ["four", 4], ["five", 5], ["six", 6], ["seven", 7], ["eight", 8], ["nine", 9], ["ten", 10], ["dozen", 12]]);
  const SIZE_WORDS = new Set(["large", "medium", "small", "whole", "big", "heaping", "scant", "level", "generous"]);
  const PREP = new Set([
    "diced", "sliced", "chopped", "minced", "crushed", "grated", "shredded", "peeled", "halved", "quartered", "cubed", "mashed",
    "beaten", "softened", "melted", "drained", "rinsed", "toasted", "seeded", "cored", "trimmed", "zested", "juiced", "warmed",
    "cooked", "torn", "cracked", "thawed", "undrained", "deveined", "julienned", "pitted", "stemmed", "sifted", "whisked", "cleaned", "washed",
  ]);
  const CONNECT = new Set(["and", "finely", "thinly", "roughly", "coarsely", "freshly", "fresh", "very", "then", "well", "lightly"]);
  const PAREN_AT_START = /^\(([^)]*)\)\s*/;
  const SIZE_BEFORE_UNIT = /^(\d+(?:\.\d+)?(?:\s*\d+\/\d+)?)\s*-?\s*(ounces?|oz|grams?|g|ml|lbs?|pounds?|fl\.? ?oz)\.?\s*-?\s+(?=(?:cans?|jars?|packages?|pkgs?|bags?|boxes|box|bottles?|sticks?|packets?)\b)/i;
  const ALT_SLASH = /^\/\s*(\d+(?:\.\d+)?(?:\s*\d+\/\d+)?|[½¼¾⅓⅔⅛])\s*([A-Za-z]+)\.?\s*/;
  const TRAIL = /\s+(?:to taste|optional|for serving|for garnish|for garnishing|for topping|for dusting|for dredging|for frying|for the .*|as needed|as desired|divided|plus .*|more to taste|or more.*|or to taste|at room temperature|room temperature|cut into.*|cut in .*|such as.*|if desired|if needed|see note.*|\(.*)\s*$/i;

  function parse(line) {
    let s = line.replace(/\u00A0/g, " ").replace(/\t/g, " ").replace(WS, " ").trim();
    s = s.replace(BULLET, "").trim();
    const hn = Headers.name(s);
    if (hn != null) return parsedIngredient({ raw: line, isHeader: true, name: hn });
    if (s.length === 0) return parsedIngredient({ raw: line });

    let amount = null;
    let unit = null;
    const notes = [];
    let rest = s;

    const r = Num.parseRange(s, 0);
    if (r != null) {
      amount = r[0];
      rest = s.substring(r[1]);
    } else {
      const m = /^([A-Za-z]+)\b\s*/.exec(s);
      if (m != null) {
        const w = m[1].toLowerCase();
        const after = s.substring(endOf(m));
        const nm = /^[A-Za-z]+/.exec(after);
        const nextWord = nm ? nm[0].toLowerCase() : null;
        const nu = nextWord != null ? Units.find(nextWord) : null;
        if ((w === "an" && nextWord != null && nextWord !== "additional") ||
          (w === "a" && nextWord != null && (nu != null || SIZE_WORDS.has(nextWord)) && (nu == null || nu.id !== "c"))) {
          amount = new Amount(1.0); rest = after;
        } else if ((w === "pinch" || w === "dash" || w === "handful" || w === "splash") && nextWord === "of") {
          amount = new Amount(1.0); rest = s; // unit is read from the first word below
        } else if (NUMWORDS.has(w) && w !== "dozen" && (nextWord != null || isDigitC(after.trimStart()[0]))) {
          amount = new Amount(NUMWORDS.get(w)); rest = after;
        }
      }
    }
    if (amount != null) {
      if (rest.startsWith("-") && rest.length > 1 && isLetter(rest[1])) rest = rest.substring(1);
      rest = rest.trimStart();
      let pm = PAREN_AT_START.exec(rest);
      if (pm) { notes.push(`(${pm[1].trim()})`); rest = rest.substring(endOf(pm)); }
      const sm = SIZE_BEFORE_UNIT.exec(rest);
      if (sm) {
        notes.push(`(${sm[1].trim()} ${trimEndC(sm[2].trim(), ".")})`);
        rest = rest.substring(endOf(sm));
      }
      // unit
      const fl = /^(?:fl\.?\s*-?oz\.?|fluid\s+ounces?)(?=\s|$|[,(])/i.exec(rest);
      if (fl != null) { unit = Units.FLOZ; rest = rest.substring(endOf(fl)); }
      else {
        const w = /^([A-Za-z]+)(\.?)(?=\s|$|[,(/;])/.exec(rest);
        if (w != null) {
          const u = Units.find(w[1]);
          if (u != null) { unit = u; rest = rest.substring(endOf(w)); }
        }
      }
      rest = rest.trimStart();
      if (unit != null) {
        const am = ALT_SLASH.exec(rest);
        if (am) {
          const u2 = Units.find(am[2]);
          if (u2 != null) { notes.push(`(${am[1].trim()} ${am[2]})`); rest = rest.substring(endOf(am)); }
        }
        pm = PAREN_AT_START.exec(rest);
        if (pm) { notes.push(`(${pm[1].trim()})`); rest = rest.substring(endOf(pm)); }
        rest = rest.replace(/^of\s+/i, "");
      }
    }

    // name vs note
    let text = trimStartC(rest.trim(), ", ");
    let tail = "";
    const commaIdx = firstSplit(text);
    if (commaIdx >= 0) {
      tail = trimStartC(text.substring(commaIdx), ", –-—").trim();
      text = text.substring(0, commaIdx);
    }
    const tm = TRAIL.exec(text);
    if (tm != null && tm.index > 0) {
      const t = text.substring(tm.index).trim();
      text = text.substring(0, tm.index);
      tail = tail.length === 0 ? t : `${t}, ${tail}`;
    }
    let name = trimC(text.split("*").join("").trim(), ",;.… ");
    {
      const ws = name.split(" ");
      let k = ws.length;
      while (k > 1 && (PREP.has(ws[k - 1].toLowerCase()) || CONNECT.has(ws[k - 1].toLowerCase()))) k--;
      if (k < ws.length && ws.slice(k).some((x) => PREP.has(x.toLowerCase()))) {
        const moved = ws.slice(k).join(" ");
        name = ws.slice(0, k).join(" ");
        tail = tail.length === 0 ? moved : `${moved}, ${tail}`;
      }
    }
    if (name.startsWith("(") && name.endsWith(")")) { notes.push(name); name = ""; }
    if (name.length === 0) {
      // e.g. "2 cups" or "1 (8 oz)": fall back to leftover
      if (tail.length > 0 && notes.length === 0) { name = tail; tail = ""; } else name = "";
    }
    const note = [...notes, trimC(tail.split("*").join("").trim(), "… .")].filter((x) => x.trim().length > 0).join(", ");
    return parsedIngredient({ raw: line, amount, unit, name, note });
  }

  /** Index of the first ", " / " – " / " - " separator outside parentheses, or -1. */
  function firstSplit(t) {
    let depth = 0;
    for (let i = 0; i < t.length; i++) {
      const c = t[i];
      if (c === "(") depth++;
      else if (c === ")") depth = Math.max(0, depth - 1);
      else if (depth === 0) {
        if (c === ",") return i;
        if ((c === "–" || c === "—" || c === "-") && i > 0 && t[i - 1] === " " && i + 1 < t.length && t[i + 1] === " ") return i;
      }
    }
    return -1;
  }
  return { parse };
})();

// ------------------------------------------------------------------ Scale.kt
const EPS = 1e-6;
const rl = (x) => Math.round(x); // Kotlin roundToLong (half up for positives)

/** Kitchen-friendly rounding and unit tidying. */
const Tidy = (() => {
  const EIGHTHS = [0.0, 0.125, 0.25, 1.0 / 3, 0.5, 2.0 / 3, 0.75, 1.0];
  const QUARTERS = [0.0, 0.25, 1.0 / 3, 0.5, 2.0 / 3, 0.75, 1.0];

  /** Round to the nearest kitchen fraction for small values, whole/half numbers for big ones. */
  function quantize(x) {
    if (x <= 0.0) return 0.0;
    if (x >= 20) return rl(x);
    if (x >= 10) return rl(x * 2) / 2.0;
    const fr = x < 3 ? EIGHTHS : QUARTERS;
    const whole = Math.floor(x + EPS);
    const frac = x - whole;
    let best = fr[0];
    for (const f of fr) if (Math.abs(f - frac) < Math.abs(best - frac)) best = f;
    const r = whole + best;
    return r === 0.0 ? 0.125 : r;
  }
  /** Counts (eggs, onions): halves, whole above 10. Never below ½. */
  const half = (x) => (x <= 0 ? 0.0 : x >= 10 ? rl(x) : Math.max(0.5, rl(x * 2) / 2.0));
  /** Counted units (cloves, cans): quarters. */
  const quarter = (x) => (x <= 0 ? 0.0 : x >= 10 ? rl(x) : Math.max(0.25, rl(x * 4) / 4.0));

  const nearest = (x, step) => rl(x / step) * step;

  /** Metric rounding: whole numbers below 100, 5s above, snapping to 25s/10s on big values. */
  function metric(x) {
    if (x < 1) return Math.max(0.1, rl(x * 10) / 10.0);
    if (x < 10) return rl(x * 2) / 2.0;
    if (x < 100) return x >= 20 && Math.abs(nearest(x, 5.0) - x) / x <= 0.03 ? nearest(x, 5.0) : rl(x);
    if (x < 200) return nearest(x, 5.0);
    const a = nearest(x, 25.0);
    const b = nearest(x, 10.0);
    if (Math.abs(a - x) / x <= 0.02) return a;
    if (Math.abs(b - x) / x <= 0.025) return b;
    return nearest(x, 5.0);
  }

  const big = (x) => (x >= 10 ? rl(x) : rl(x * 10) / 10.0);

  const qr = (minBase, maxBase, u) => new Amount(quantize(minBase / u.toBase), quantize(maxBase / u.toBase));
  // kg / l with one decimal (whole above 10)
  const lit = (minBase, maxBase, u) => [new Amount(big(minBase / u.toBase), big(maxBase / u.toBase)), u];

  /**
   * Express a range given in base units (ml or g) using a tidy unit.
   * orig hints which family to stay in (fl oz, pint/quart/gallon). Returns [Amount, unit].
   */
  function express(minBase, maxBase, dim, metricSys, orig) {
    const ref0 = maxBase;
    if (dim === Dimension.VOLUME) {
      if (metricSys) {
        if (ref0 >= 1000 - 0.5 && metric(ref0) >= 1000 - EPS) return lit(minBase, maxBase, Units.L);
        const a = new Amount(metric(minBase), metric(maxBase));
        return a.max >= 1000 ? lit(minBase, maxBase, Units.L) : [a, Units.ML];
      }
      const ref = Math.min(minBase > 0 ? minBase : maxBase, maxBase);
      const cups = ref / Units.CUP.toBase;
      let unit;
      const oid = orig ? orig.id : null;
      if (oid === "floz" && cups < 0.999 && ref >= Units.FLOZ.toBase * 0.99) unit = Units.FLOZ;
      else if (cups >= 16 - EPS) unit = Units.GALLON;
      else if ((oid === "pint" || oid === "quart" || oid === "gallon") && cups >= 2 - EPS)
        unit = cups >= 16 - EPS ? Units.GALLON : cups >= 4 - EPS ? Units.QUART : Units.PINT;
      else if ((oid === "tbsp" || oid === "tsp") && cups < 0.26 && ref / Units.TBSP.toBase >= 0.98) unit = Units.TBSP;
      else if (cups >= 0.25 - EPS) unit = Units.CUP;
      else if (ref / Units.TBSP.toBase >= 0.98) unit = Units.TBSP;
      else unit = Units.TSP;
      let q = qr(minBase, maxBase, unit);
      let keepTbsp = false;
      if (unit === Units.CUP && cups < 1 - EPS) {
        // a fraction of a cup only when it is accurate (⅓ cup yes, 6 tbsp no)
        const bad = [minBase, maxBase].some((b) => b > 0 && Math.abs((b === minBase ? q.min : q.max) * Units.CUP.toBase - b) / b > 0.05);
        if (bad) { unit = Units.TBSP; q = qr(minBase, maxBase, unit); keepTbsp = true; }
      }
      if (unit === Units.TSP && q.min >= 3 - EPS) { unit = Units.TBSP; q = qr(minBase, maxBase, unit); }
      if (unit === Units.TBSP && !keepTbsp && q.min > 4 + EPS) { unit = Units.CUP; q = qr(minBase, maxBase, unit); }
      if (unit === Units.FLOZ && q.min >= 8 - EPS) { unit = Units.CUP; q = qr(minBase, maxBase, unit); }
      return [q, unit];
    }
    // mass
    if (metricSys) {
      if (ref0 >= 1000 - 0.5 && metric(ref0) >= 1000 - EPS) return lit(minBase, maxBase, Units.KG);
      return [new Amount(metric(minBase), metric(maxBase)), Units.G];
    }
    const oz = (minBase > 0 ? minBase : maxBase) / Units.OZ.toBase;
    let unit = oz >= 16 - EPS ? Units.LB : Units.OZ;
    let q = qr(minBase, maxBase, unit);
    if (unit === Units.OZ && q.min >= 16 - EPS) { unit = Units.LB; q = qr(minBase, maxBase, unit); }
    return [q, unit];
  }
  return { quantize, half, quarter, metric, express };
})();

const collapse = (a) => (a.max - a.min < 1e-9 ? new Amount(a.min) : a);

const ScalerImpl = (() => {
  const ALT_PAREN = /\(\s*\d[^)]*\)/g;

  function scale(ing, factor, system) {
    const amount = ing.amount;
    if (amount == null) return ing;
    if (ing.isHeader) return ing;
    const scaled = amount.times(factor);
    const unit = ing.unit;
    if (factor === 1.0 && (unit == null || (unit.dimension !== Dimension.VOLUME && unit.dimension !== Dimension.MASS))) return ing;
    if (unit == null || (unit.dimension !== Dimension.VOLUME && unit.dimension !== Dimension.MASS)) {
      const q = unit == null ? new Amount(Tidy.half(scaled.min), Tidy.half(scaled.max)) : new Amount(Tidy.quarter(scaled.min), Tidy.quarter(scaled.max));
      const qa = collapse(q);
      return unit == null ? { ...ing, amount: qa, name: Plural.adjust(ing.name, qa.max > 1.0 + 1e-9) } : { ...ing, amount: qa };
    }
    let metric;
    if (system === UnitSystem.METRIC) metric = true;
    else if (system === UnitSystem.US) metric = false;
    else metric = unit.system === UnitSystem.METRIC;
    const [a, u] = Tidy.express(scaled.min * unit.toBase, scaled.max * unit.toBase, unit.dimension, metric, unit);
    // as written, same unit, nothing to tidy: leave exactly as the recipe has it
    if (factor === 1.0 && u === unit) return ing;
    // an alternative measure like "(125 g)" is only right at the written quantity
    const note = factor === 1.0 ? ing.note : trimC(ing.note.replace(ALT_PAREN, "").replace(/\s{2,}/g, " ").trim(), ",").trim();
    return { ...ing, amount: collapse(a), unit: u, note };
  }
  return { scale };
})();

/** Simple English pluralisation of the head noun of a counted ingredient name. */
const Plural = (() => {
  const MASS = new Set([
    "garlic", "salt", "rice", "flour", "butter", "oil", "cheese", "spinach", "sugar", "milk", "cream", "water", "pepper flakes",
    "pasta", "bread", "meat", "beef", "pork", "chicken", "fish", "broth", "stock", "honey", "ginger", "parsley", "cilantro", "basil",
    "celery", "lettuce", "broccoli", "cauliflower", "corn", "yogurt", "paprika", "cumin", "vanilla", "seasoning", "sauce", "juice", "zest",
    "sausage", "bacon", "ham", "steak", "shrimp", "fruit", "dough", "cabbage", "kale", "asparagus", "rosemary", "thyme", "sage", "dill", "mint",
  ]);
  const IRREGULAR = new Map([["leaf", "leaves"], ["loaf", "loaves"], ["half", "halves"], ["knife", "knives"], ["tomato", "tomatoes"],
    ["potato", "potatoes"], ["mango", "mangoes"], ["avocado", "avocados"], ["tortilla", "tortillas"]]);
  const match = (orig, repl) => (orig[0] !== orig[0].toLowerCase() ? repl.charAt(0).toUpperCase() + repl.slice(1) : repl);

  function plural(w) {
    const l = w.toLowerCase();
    if (IRREGULAR.has(l)) return match(w, IRREGULAR.get(l));
    if (l.endsWith("s") || l.endsWith("x") || l.endsWith("ch") || l.endsWith("sh") || l.endsWith("z")) return w + "es";
    if (l.endsWith("y") && l.length > 1 && !"aeiou".includes(l[l.length - 2])) return w.slice(0, -1) + "ies";
    return w + "s";
  }

  function singular(w) {
    const l = w.toLowerCase();
    for (const [k, v] of IRREGULAR) if (v === l) return match(w, k);
    if (l.length <= 3 || l.endsWith("ss") || l.endsWith("us")) return w;
    if (l.endsWith("ies")) return w.slice(0, -3) + "y";
    if (l.endsWith("ches") || l.endsWith("shes") || l.endsWith("xes") || l.endsWith("sses") || l.endsWith("oes")) return w.slice(0, -2);
    if (l.endsWith("s")) return w.slice(0, -1);
    return w;
  }

  function adjust(name, isPlural) {
    if (name.trim().length === 0 || name.includes(" or ") || name.includes("/") || name.includes(",")) return name;
    const ws = name.split(" ");
    const last = ws[ws.length - 1];
    if (![...last].every((c) => isLetter(c) || c === "-")) return name;
    if (MASS.has(last.toLowerCase()) || MASS.has(ws.slice(-2).join(" ").toLowerCase())) return name;
    let nw;
    if (isPlural) {
      const l = last.toLowerCase();
      nw = l.endsWith("s") && !l.endsWith("ss") && !l.endsWith("us") ? last : plural(last);
    } else nw = singular(last);
    return [...ws.slice(0, -1), nw].join(" ");
  }
  return { adjust };
})();

// ------------------------------------------------------------------ Minced.kt
/** 1 medium garlic clove is about 1 tsp minced. Small cloves count half, large cloves one and a half. */
const MINCED_TSP_PER_CLOVE = 1.0;

/** Volume equivalents for counted ingredients used chopped/minced (only garlic for now). */
const MincedEquivalent = (() => {
  const SKIP = new Set(["whole", "smashed", "halved", "sliced", "roasted", "head", "heads", "bulb", "bulbs", "powder", "salt", "paste", "granulated", "flakes"]);
  const words = (s) => s.toLowerCase().match(/[a-z]+/g) ?? [];
  const tokens = (p) => words(p.name + " " + p.note);
  const RULES = [{
    matches: (p) => {
      const t = tokens(p);
      const nameT = words(p.name);
      const cloves = (p.unit ? p.unit.id : null) === "clove" || nameT.some((x) => x === "clove" || x === "cloves");
      return cloves && nameT.includes("garlic") && !t.some((x) => SKIP.has(x)) && !/crushed whole|peeled whole/i.test(p.note);
    },
    tspPerCount: (p) => { const t = tokens(p); return MINCED_TSP_PER_CLOVE * (t.includes("small") ? 0.5 : t.includes("large") ? 1.5 : 1.0); },
  }];

  /** The minced amount ("1 ⅔ tbsp minced") for p in system, or null when not applicable. */
  function of(p, system) {
    const a = p.amount;
    if (a == null) return null;
    if (p.isHeader) return null;
    const rule = RULES.find((r) => r.matches(p));
    if (!rule) return null;
    const per = rule.tspPerCount(p) * Units.TSP.toBase;
    const [q, u] = Tidy.express(a.min * per, a.max * per, Dimension.VOLUME, system === UnitSystem.METRIC, Units.TSP);
    const q2 = q.max - q.min < 1e-9 ? new Amount(q.min) : q;
    return FormatImpl.amountFor(q2, u) + " " + FormatImpl.unitName(u, q2) + " minced";
  }
  return { of };
})();

// ------------------------------------------------------------------ FormatImpl.kt
const FormatImpl = (() => {
  const FR = [[0.125, "⅛"], [0.25, "¼"], [1.0 / 3, "⅓"], [0.375, "⅜"], [0.5, "½"], [0.625, "⅝"], [2.0 / 3, "⅔"], [0.75, "¾"], [0.875, "⅞"]];

  function trimDecimal(x) {
    const r = rl(x * 100) / 100.0;
    return r === Math.floor(r) ? String(r) : String(r).replace(/0+$/, "");
  }
  const dec = trimDecimal;

  function number(x) {
    if (x < 0) return "-" + number(-x);
    let whole = Math.floor(x + 1e-9);
    const frac = x - whole;
    if (frac < 0.012) return whole === 0 && x > 0 ? trimDecimal(x) : String(whole);
    if (frac > 0.988) { whole += 1; return String(whole); }
    for (const [v, s] of FR) if (Math.abs(frac - v) < 0.012) return whole === 0 ? s : `${whole} ${s}`;
    return trimDecimal(x);
  }

  function amountFor(a, u) {
    if (u != null && u.system === UnitSystem.METRIC)
      return a.isRange && Math.abs(a.max - a.min) > 1e-9 ? dec(a.min) + "–" + dec(a.max) : dec(a.min);
    return amount(a);
  }
  function amount(a) {
    return a.isRange && Math.abs(a.max - a.min) > 1e-9 ? number(a.min) + "–" + number(a.max) : number(a.min);
  }
  const unitName = (u, a) => (a.max > 1.0 + 1e-9 ? u.plural : u.singular);

  const SIZES = new Set(["large", "medium", "small", "big"]);
  function countMeasure(p, a) {
    const n = amount(a);
    const words = p.name.split(" ").filter((w) => w.trim().length > 0);
    if (words.length === 0 || p.name.includes(" or ") || p.name.includes("/")) return n;
    const sz = words.find((w) => SIZES.has(w.toLowerCase()));
    if (sz !== undefined) return `${n} ${sz.toLowerCase()}`;
    return words.length <= 2 ? `${n} ${words.join(" ")}` : n;
  }

  function measure(p, system = UnitSystem.ORIGINAL) {
    return MincedEquivalent.of(p, system) ?? rawMeasure(p);
  }

  function rawMeasure(p) {
    const a = p.amount;
    if (a == null) return "";
    const u = p.unit;
    if (u == null) return countMeasure(p, a);
    if ((u.id === "pinch" || u.id === "dash") && !a.isRange && Math.abs(a.min - 1.0) < 1e-9) return `a ${u.singular}`;
    return amountFor(a, u) + " " + unitName(u, a);
  }

  function ingredient(p, system = UnitSystem.ORIGINAL) {
    if (p.isHeader) return p.name;
    const a = p.amount;
    const m = a != null && p.unit != null && (p.unit.id === "pinch" || p.unit.id === "dash")
      ? amountFor(a, p.unit) + " " + unitName(p.unit, a) : a != null && p.unit == null ? amount(a) : rawMeasure(p);
    let sb = m;
    if (p.name.trim().length > 0) { if (sb.length > 0) sb += " "; sb += p.name; }
    if (p.note.trim().length > 0) {
      if (sb.length > 0) sb += p.note.startsWith("(") ? " " : ", ";
      sb += p.note;
    }
    const eq = MincedEquivalent.of(p, system);
    if (eq != null) {
      const saysMinced = /minced/i.test(p.note) || /minced/i.test(p.name);
      if (sb.length > 0) sb += " ";
      sb += "(" + (saysMinced ? eq.replace(/ minced$/, "") : eq) + ")";
    }
    return sb;
  }
  return { number, amountFor, amount, unitName, measure, rawMeasure, ingredient };
})();

const ServingsImpl = (() => {
  const WORDS = new Map([["one", 1], ["two", 2], ["three", 3], ["four", 4], ["five", 5], ["six", 6], ["seven", 7],
    ["eight", 8], ["nine", 9], ["ten", 10], ["eleven", 11], ["twelve", 12], ["a", 1]]);
  const KEY = /\b(serves|servings?|yields?|makes)\b/i;

  function findNum(t, from) {
    for (let i = from; i < t.length; i++) {
      const c = t[i];
      if ((Num.isDigit(c) || Num.UNI.has(c)) && (i === 0 || !isLetterOrDigit(t[i - 1]))) {
        const r = Num.parseRange(t, i);
        if (r != null) {
          let v = r[0].min;
          if (/^\s*dozen/i.test(t.substring(r[1]))) v *= 12;
          return v > 0 ? v : null;
        }
      }
    }
    const w = findFrom(/\b(one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)\b(\s+dozen)?/i, t, from);
    if (w == null) return null;
    return WORDS.get(w[1].toLowerCase()) * (w[2] ? 12 : 1);
  }

  function parse(text) {
    const t = text.trim();
    if (t.length === 0) return null;
    const k = KEY.exec(t);
    if (k != null) { const v = findNum(t, endOf(k)); if (v != null) return v; }
    return findNum(t, 0);
  }
  return { parse };
})();

// ------------------------------------------------------------------ StepScale.kt
const StepScalerImpl = (() => {
  const WORD = /^([A-Za-z]+)/;
  const FL = /^fl\.?\s*oz\b\.?/i;
  const LONG = /^(teaspoon|tablespoon|ounce|pound|gram|kilogram|liter|litre|milliliter|millilitre|fluid)/i;

  function scale(step, factor, system) {
    if (factor === 1.0 && system === UnitSystem.ORIGINAL) return step;
    let sb = "";
    let i = 0;
    const n = step.length;
    while (i < n) {
      const c = step[i];
      if (Num.isDigit(c) || Num.UNI.has(c)) {
        const prev = i > 0 ? step[i - 1] : " ";
        const prevOk = !(isLetterOrDigit(prev) || "/.×°-–—,".includes(prev));
        if (prevOk) {
          const rep = tryReplace(step, i, factor, system);
          if (rep != null) { sb += rep[0]; i = rep[1]; continue; }
        }
        let j = i;
        while (j < n && (Num.isDigit(step[j]) || (step[j] === "." && j + 1 < n && Num.isDigit(step[j + 1])) || (step[j] === "/" && j + 1 < n && Num.isDigit(step[j + 1])))) j++;
        if (j === i) j = i + 1;
        sb += step.substring(i, j); i = j;
        continue;
      }
      sb += c; i++;
    }
    return sb;
  }

  function tryReplace(step, i, factor, system) {
    const r = Num.parseRange(step, i);
    if (r == null) return null;
    if (r[1] < step.length && "°%".includes(step[r[1]])) return null;
    let p = r[1];
    while (p < step.length && step[p] === " ") p++;
    if (p >= step.length) return null;
    const rest = step.substring(p);
    let unit, wordLen, written;
    const fl = FL.exec(rest);
    if (fl != null) {
      unit = Units.FLOZ; wordLen = trimEndC(fl[0], ".").length; written = "fluid ounce";
    } else {
      const wm = WORD.exec(rest);
      if (wm == null) return null;
      const word = wm[0];
      if (word.length === 1 && word !== "g" && word !== "G") return null;
      unit = Units.find(word);
      if (unit == null) return null;
      wordLen = word.length;
      written = word;
      if (unit.dimension === Dimension.COUNT) {
        const plural = word.toLowerCase().endsWith("s");
        const ofNext = rest.substring(wordLen).trimStart().toLowerCase().startsWith("of ");
        if (!plural && !ofNext) return null;
      }
      // abbreviation period ("tbsp.") but not a sentence end
      if (wordLen <= 4 && rest.length > wordLen && rest[wordLen] === "." &&
        rest[wordLen + 1] === " " && isLowerCase(rest[wordLen + 2])) wordLen++;
    }
    const endIdx = p + wordLen;
    const scaled = ScalerImpl.scale(parsedIngredient({ raw: "", amount: r[0], unit, name: "x" }), factor, system);
    const a = scaled.amount;
    if (a == null) return null;
    const su = scaled.unit ?? unit;
    if (a.equals(r[0]) && su === unit) return [step.substring(i, endIdx), endIdx];
    const plural = a.max > 1.0 + 1e-9;
    const long = LONG.test(written);
    const unitText = !long && system === UnitSystem.ORIGINAL && su === unit && su.singular === su.plural && written.length > 1 ? written
      : long ? Units.longName(su, plural) : plural ? su.plural : su.singular;
    return [FormatImpl.amountFor(a, su) + " " + unitText, endIdx];
  }
  return { scale };
})();

// ------------------------------------------------------------------ Annotate.kt
const AnnotatorImpl = (() => {
  const TOKEN = /\p{L}+/gu;

  /** Words that describe an ingredient but are not what a step calls it. */
  const STOP = new Set([
    "fresh", "freshly", "large", "medium", "small", "big", "whole", "finely", "roughly", "coarsely", "thinly",
    "chopped", "diced", "minced", "sliced", "grated", "shredded", "crushed", "peeled", "cubed", "boneless", "skinless",
    "unsalted", "salted", "optional", "extra", "virgin", "good", "quality", "ripe", "cooked", "uncooked", "raw", "packed",
    "lightly", "plain", "low", "sodium", "reduced", "fat", "free", "cold", "warm", "hot", "melted", "softened",
    "frozen", "canned", "of", "the", "a", "an", "to", "taste", "pure", "organic", "homemade", "store", "bought",
    "thick", "thin", "lean", "dried", "dry", "sweet", "firm", "heaping", "other", "some", "about", "plus", "more",
    "or", "for", "with", "and", "such", "as", "desired", "needed", "serving", "garnish", "divided", "fine", "flaky",
    "flakey", "bite", "sized", "size", "from", "in", "into", "on", "each", "light", "nonfat", "lowfat", "juiced", "zested",
    "diced", "halved", "quartered", "mashed", "beaten", "drained", "rinsed", "toasted", "seeded", "cored", "trimmed",
    "warmed", "torn", "cracked", "thawed", "undrained", "deveined", "sifted", "one", "two", "three", "four", "five", "six",
    "tender", "baby", "freshly", "petite",
  ]);
  const MOD_LEAD = new Set(["white", "red", "green", "yellow", "brown", "black", "kosher", "sea", "table", "ground", "all", "baking", "golden", "orange", "purple"]);
  const BAD_HEAD = new Set(["powder", "flakes", "seasoning", "mix", "sauce", "spice", "spices", "extract", "zest", "juice", "leaves", "seeds", "paste"]);
  const MODIFIER_TAIL = new Set([
    "powder", "flakes", "juice", "zest", "oil", "seasoning", "extract", "paste", "sauce", "salt", "pepper", "vinegar",
    "syrup", "sugar", "seeds", "seed", "starch", "flour", "spice", "spices", "mix", "wine", "stock", "broth",
    "butter", "milk", "cream", "cheese", "beans", "bean", "leaves", "leaf",
  ]);
  const HALF = "halfxandxhalf";

  function stem(w) {
    if (w.length > 4 && w.endsWith("ies")) return w.slice(0, -3) + "y";
    if (w.length > 4 && w.endsWith("oes")) return w.slice(0, -2);
    if ((w.length > 4 && w.endsWith("ches")) || (w.length > 4 && w.endsWith("shes")) || (w.length > 4 && w.endsWith("sses")) || (w.length > 4 && w.endsWith("xes"))) return w.slice(0, -2);
    if (w.length > 3 && w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us")) return w.slice(0, -1);
    return w;
  }

  function forms(w) {
    const s = new Set();
    s.add(w);
    if (w.length > 3) {
      if (w.endsWith("s")) s.add(w.slice(0, -1));
      if (w.endsWith("es")) s.add(w.slice(0, -2));
      if (w.endsWith("ies")) s.add(w.slice(0, -3) + "y");
      if (w.endsWith("ves")) { s.add(w.slice(0, -3) + "f"); s.add(w.slice(0, -3) + "fe"); }
      if (w.endsWith("oes")) s.add(w.slice(0, -2));
    }
    return s;
  }
  function same(a, b) {
    if (a === b) return true;
    const fb = forms(b);
    for (const x of forms(a)) if (fb.has(x)) return true;
    return false;
  }

  const allMatches = (s) => [...s.matchAll(TOKEN)].map((m) => m[0]);
  const tokens = (s) => [...s.matchAll(TOKEN)].map((m) => ({ text: m[0], start: m.index, end: m.index + m[0].length, low: m[0].toLowerCase() }));

  const mkVariant = (toks, strong, ing) => ({ toks, strong, ing, key: toks.map(stem).join(" ") });

  function variantsFor(name, idx) {
    const n = name.toLowerCase().replace(/\([^)]*\)/g, " ").replace(/half[ -]and[ -]half/g, HALF);
    const orParts = n.split(/\s+or\s+|\s*\/\s*/).map((x) => x.trim());
    if (orParts.length === 2) {
      // "chicken or vegetable broth" -> "chicken broth", "vegetable broth"
      const a0 = allMatches(orParts[0]);
      const a1 = allMatches(orParts[1]);
      if (a0.length === 1 && a1.length >= 2 && !orParts[1].includes(HALF)) orParts[0] = a0[0] + " " + a1[a1.length - 1];
    }
    const alts = orParts.flatMap((x) => x.split(/\s+and\s+|,|;/));
    const out = [];
    for (const alt of alts) {
      const toks = allMatches(alt);
      if (toks.length === 1 && toks[0] === HALF || toks.includes(HALF)) { out.push(mkVariant(["half", "and", "half"], true, idx)); continue; }
      let kept = toks.filter((t) => !STOP.has(t));
      if (kept.length === 0) kept = toks.filter((t) => !["of", "the", "a", "an", "to", "or", "and"].includes(t));
      if (kept.length === 0) continue;
      out.push(mkVariant(kept, true, idx));
      if (kept.length > 1) {
        for (let k = 1; k < kept.length; k++) {
          const suf = kept.slice(k);
          if (suf.length === 1 && BAD_HEAD.has(suf[0])) continue;
          out.push(mkVariant(suf, false, idx));
        }
        if (!MODIFIER_TAIL.has(kept[1]) && !MOD_LEAD.has(kept[0]) && !BAD_HEAD.has(kept[0])) out.push(mkVariant([kept[0]], false, idx));
      }
    }
    return out;
  }

  const QTY_WORDS = "(?:\\d+(?:\\.\\d+)?(?:\\s+\\d+/\\d+)?|\\d+/\\d+|\\d*\\s?[½¼¾⅓⅔⅛⅜⅝⅞]|one|two|three|four|five|six|seven|eight|nine|ten|half|quarter|third|a half|a quarter|a third|" +
    "a couple|a few|couple|few|some|a little|a bit|a splash|a drizzle|a dash|a pinch|a handful|a dollop|a sprinkle|a knob|another|an additional|additional|extra|more)";
  const QTY_UNITS = "(?:cups?|c|tbsps?|tablespoons?|tsps?|teaspoons?|ml|l|g|kg|oz|ounces?|lbs?|pounds?|cloves?|cans?|sticks?|pinch(?:es)?|dash(?:es)?|splash(?:es)?|handfuls?|slices?|sprigs?|pieces?|bunch(?:es)?|quarts?|pints?|gallons?|liters?|litres?)";
  const QTY = new RegExp(
    `(?:^|[\\s(\\-–])(?:(?:about|approximately|roughly|just|only)\\s+)?${QTY_WORDS}(?:[\\s-]+${QTY_UNITS})?(?:\\s+of)?\\s+(?:of\\s+)?$`, "i");
  const DET = /(?:^|\s)((?:all of the|all the|all of|all|the remaining|the rest of the|rest of the|remaining|the reserved|reserved|your|the)\s+)$/i;

  function findCands(s, vars) {
    const toks = tokens(s);
    const cands = [];
    for (const v of vars) {
      const n = v.toks.length;
      for (let i = 0; i <= toks.length - n; i++) {
        let ok = true;
        for (let j = 0; j < n; j++) {
          if (!same(toks[i + j].low, v.toks[j])) { ok = false; break; }
          if (j > 0) {
            const gap = s.substring(toks[i + j - 1].end, toks[i + j].start);
            if (gap.trim().length !== 0 && gap.trim() !== "-") { ok = false; break; }
          }
        }
        if (ok) cands.push({ ing: v.ing, a: i, b: i + n - 1, len: n, strong: v.strong });
      }
    }
    cands.sort((x, y) => (y.len - x.len) || ((y.strong ? 1 : 0) - (x.strong ? 1 : 0)) || (x.ing - y.ing) || (x.a - y.a));
    const used = new Array(toks.length).fill(false);
    const res = [];
    for (const c of cands) {
      let clash = false;
      for (let k = c.a; k <= c.b; k++) if (used[k]) { clash = true; break; }
      if (clash) continue;
      for (let k = c.a; k <= c.b; k++) used[k] = true;
      res.push([{ ing: c.ing, endChar: toks[c.b].end }, toks[c.a].start]);
    }
    return sortBy(res, (p) => p[1]);
  }

  /** For each step, the ingredient mentions found: [{ingredientIndex,start,end,full}]. */
  function annotate(steps, ingredients) {
    const variants = ingredients.flatMap((p, i) => (p.isHeader || p.name.trim().length === 0 ? [] : variantsFor(p.name, i)));
    // partial variants are valid only when no other ingredient owns the same words
    const owners = new Map();
    for (const v of variants) { if (!owners.has(v.key)) owners.set(v.key, new Set()); owners.get(v.key).add(v.ing); }
    const strongKeys = new Map();
    for (const v of variants) if (v.strong) { if (!strongKeys.has(v.key)) strongKeys.set(v.key, new Set()); strongKeys.get(v.key).add(v.ing); }
    const seen = new Set();
    const valid = variants.filter((v) => {
      if (v.strong) return true;
      return owners.get(v.key).size === 1 && (strongKeys.has(v.key) ? [...strongKeys.get(v.key)].every((x) => x === v.ing) : true);
    }).filter((v) => { const k = `${v.key}|${v.ing}|${v.strong}`; if (seen.has(k)) return false; seen.add(k); return true; });

    const headerStep = steps.map((s) => Headers.name(s) != null && s.trim().length <= 60);
    const perStep = steps.map((s, si) => (headerStep[si] ? [] : findCands(s, valid)));
    const stepCount = new Map();
    for (const cs of perStep) for (const i of new Set(cs.map((c) => c[0].ing))) stepCount.set(i, (stepCount.get(i) ?? 0) + 1);

    return steps.map((s, si) =>
      sortBy(perStep[si].map(([c, startIdx]) => {
        let start = startIdx;
        let all = false;
        const m = DET.exec(s.substring(0, start));
        if (m != null) {
          const g = m[1];
          start = m.index + m[0].length - g.length;
          const d = g.toLowerCase();
          all = d.startsWith("all") || d.includes("remaining") || d.includes("rest of");
        }
        const prefix = s.substring(0, start);
        const explicit = QTY.test(prefix) && !all;
        const full = explicit ? false : all || stepCount.get(c.ing) === 1;
        return { ingredientIndex: c.ing, start, end: c.endChar, full };
      }), (x) => x.start));
  }
  return { STOP, stem, annotate };
})();

// ------------------------------------------------------------------ Durations.kt
const DurationImpl = (() => {
  const UNIT = /^(hours?|hrs?|minutes?|mins?|seconds?|secs?)\b/i;
  const secs = (u) => { const c = u.toLowerCase()[0]; return c === "h" ? 3600 : c === "m" ? 60 : 1; };

  function piece(t, pos) {
    const r = Num.parseRange(t, pos);
    if (r == null) return null;
    let p = r[1];
    if (p < t.length && t[p] === "-") p++; else while (p < t.length && t[p] === " ") p++;
    const m = UNIT.exec(t.substring(p));
    if (m == null) return null;
    const e = p + m[0].length;
    const us = secs(m[0]);
    if (/^\s+rice\b/i.test(t.substring(e))) return null;
    return { min: r[0].min * us, max: r[0].max * us, end: e, unitSecs: us };
  }

  function find(step) {
    const out = [];
    const n = step.length;
    let i = 0;
    while (i < n) {
      const c = step[i];
      const numStart = Num.isDigit(c) || Num.UNI.has(c);
      if (numStart && (i === 0 || !(isLetterOrDigit(step[i - 1]) || "./°".includes(step[i - 1])))) {
        const pc = piece(step, i);
        if (pc != null) {
          let min = pc.min, max = pc.max, end = pc.end, last = pc.unitSecs;
          // "1 hour 15 minutes", "1 hour and 15 minutes"
          for (;;) {
            const m = /^(?:\s*,?\s*(?:and\s+)?)/.exec(step.substring(end));
            const q = end + m[0].length;
            if (q < n && (Num.isDigit(step[q]) || Num.UNI.has(step[q]))) {
              const nx = piece(step, q);
              if (nx != null && nx.unitSecs < last && min === max) {
                min += nx.min; max += nx.max; end = nx.end; last = nx.unitSecs; continue;
              }
            }
            break;
          }
          // "30 minutes to 1 hour"
          const rg = /^\s*(?:to|-|–|—|or)\s*/.exec(step.substring(end));
          if (rg != null && min === max) {
            const q = end + rg[0].length;
            if (q < n && (Num.isDigit(step[q]) || Num.UNI.has(step[q]))) {
              const nx = piece(step, q);
              if (nx != null && nx.min >= min) { max = nx.max; end = nx.end; }
            }
          }
          out.push({ start: i, end, minSeconds: Math.round(min), maxSeconds: Math.round(max), label: label(min, max) });
          i = end;
          continue;
        }
      }
      i++;
    }
    const extra = [...step.matchAll(/\b(half an hour|an hour)\b/gi)].filter((m) => out.every((o) => !(m.index < o.end && m.index + m[0].length > o.start)));
    for (const m of extra) {
      const v = m[0].toLowerCase().startsWith("half") ? 1800 : 3600;
      out.push({ start: m.index, end: m.index + m[0].length, minSeconds: v, maxSeconds: v, label: label(v, v) });
    }
    return sortBy(out, (x) => x.start);
  }

  function one(sec) {
    const h = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60), s = sec % 60;
    const parts = [];
    if (h > 0) parts.push(`${h} hr`);
    if (m > 0) parts.push(`${m} min`);
    if (s > 0 || parts.length === 0) parts.push(`${s} sec`);
    return parts.join(" ");
  }

  function label(min, max) {
    const a = Math.round(min), b = Math.round(max);
    if (a === b) return one(a);
    const unitOf = (x) => (x >= 3600 && x % 3600 === 0 ? 3600 : x >= 60 && x % 60 === 0 && x < 3600 ? 60 : x < 60 ? 1 : 0);
    const ua = unitOf(a), ub = unitOf(b);
    if (ua !== 0 && ua === ub) {
      const name = ua === 3600 ? "hr" : ua === 60 ? "min" : "sec";
      return `${Math.floor(a / ua)}–${Math.floor(b / ua)} ${name}`;
    }
    if (a % 60 === 0 && b % 60 === 0 && a < 7200 * 60 && ua !== 3600 && ub !== 3600) return `${Math.floor(a / 60)}–${Math.floor(b / 60)} min`;
    return one(a) + "–" + one(b);
  }
  return { find, label };
})();

// ------------------------------------------------------------------ GroceryImpl.kt
const GroceryImpl = (() => {
  const DROP = new Set([...AnnotatorImpl.STOP].filter((x) => !["ground", "dry", "dried", "sweet", "plain", "whole"].includes(x)));
  const LTOK = /\p{L}+/gu;

  function key(name) {
    const n = name.toLowerCase().replace(/\([^)]*\)/g, " ");
    const toks = [...n.matchAll(LTOK)].map((m) => m[0]).filter((t) => !DROP.has(t) && !["of", "the", "and", "or"].includes(t));
    if (toks.length === 0) return n.trim();
    const head = toks.slice(0, -1).join(" ");
    return (head.length === 0 ? "" : head + " ") + AnnotatorImpl.stem(toks[toks.length - 1]);
  }

  function merge(items) {
    const groups = [];
    const noAmount = [];
    const usable = items.filter((it) => !it.isHeader && it.name.trim().length > 0);
    for (const it of usable) {
      if (it.amount == null) { noAmount.push(it); continue; }
      const k = key(it.name);
      let dim;
      if (it.unit == null) dim = "none";
      else if (it.unit.dimension === Dimension.VOLUME) dim = "volume";
      else if (it.unit.dimension === Dimension.MASS) dim = "mass";
      else dim = "unit:" + it.unit.id;
      let g = groups.find((x) => x.key === k && x.dimKey === dim);
      if (!g) { g = { key: k, dimKey: dim, items: [] }; groups.push(g); }
      g.items.push(it);
    }
    const out = [];
    // keep first-appearance order across amounts and amountless lines (Kotlin indexOf uses equals)
    const pos = (p) => usable.findIndex((x) => sameParsed(x, p));
    for (const g of groups) out.push([pos(g.items[0]), mergeGroup(g)]);
    const have = new Set(groups.map((g) => g.key));
    const seen = new Set();
    for (const nn of noAmount) {
      const k = key(nn.name);
      if (have.has(k) || seen.has(k)) continue;
      seen.add(k);
      out.push([pos(nn), nn]);
    }
    return sortBy(out, (x) => x[0]).map((x) => x[1]);
  }

  function mergeGroup(g) {
    const first = g.items[0];
    if (g.items.length === 1) return first;
    const dim = first.unit ? first.unit.dimension : null;
    const total = g.items.reduce((acc, p) => new Amount(acc.min + p.amount.min, acc.max + p.amount.max), new Amount(0.0, 0.0));
    let result;
    if (dim === Dimension.VOLUME || dim === Dimension.MASS) {
      const base = g.items.reduce((acc, p) => { const b = p.amount.times(p.unit.toBase); return new Amount(acc.min + b.min, acc.max + b.max); }, new Amount(0.0, 0.0));
      const allMetric = g.items.every((p) => p.unit.system === UnitSystem.METRIC);
      const nm = g.items.find((p) => p.unit.system !== UnitSystem.METRIC);
      const [a, u] = Tidy.express(base.min, base.max, dim, allMetric, nm ? nm.unit : null);
      result = { ...first, amount: a.max - a.min < 1e-9 ? new Amount(a.min) : a, unit: u };
    } else {
      result = { ...first, amount: total.max - total.min < 1e-9 ? new Amount(total.min) : total };
    }
    const raw = FormatImpl.ingredient(result);
    const notes = [...new Set(g.items.map((x) => x.note))];
    return { ...result, raw, note: notes.length === 1 ? notes[0] : "" };
  }

  const BEVERAGE = new Set(["wine", "beer", "vodka", "rum", "whiskey", "bourbon", "brandy", "sherry", "soda", "juice", "coffee", "tea", "liqueur", "champagne", "kombucha", "lager", "ale"]);
  const CANNED = [
    "canned", "can of", "tomato paste", "tomato sauce", "diced tomato", "crushed tomato", "tomato puree", "coconut milk", "coconut cream",
    "broth", "stock", "bouillon", "salsa", "olive", "pickle", "caper", "jam", "jelly", "artichoke heart", "sun-dried", "sun dried",
    "chickpea", "black bean", "kidney bean", "cannellini", "refried", "pumpkin puree", "evaporated milk", "condensed milk", "enchilada sauce",
    "marinara", "pasta sauce", "roasted red pepper", "chipotle in adobo", "anchov", "sriracha", "hot sauce", "worcestershire", "fish sauce", "oyster sauce", "hoisin",
  ];
  const PRODUCE_PEPPERS = ["bell pepper", "jalapeno", "jalapeño", "serrano", "poblano", "habanero", "chili pepper", "chile pepper", "green chile", "fresno", "shishito"];
  const HERBS = new Set(["basil", "parsley", "cilantro", "thyme", "rosemary", "sage", "dill", "mint", "chives", "tarragon", "oregano", "marjoram"]);
  const SPICES = new Set([
    "salt", "pepper", "cumin", "paprika", "turmeric", "cinnamon", "nutmeg", "cayenne", "coriander", "cardamom", "clove", "allspice",
    "seasoning", "spice", "masala", "curry", "saffron", "vanilla", "fennel", "mustard", "paprika", "bay", "zaatar", "sumac", "garam",
    "flakes", "msg", "ginger", "extract", "powder", "rub",
  ]);
  const DAIRY = new Set(["milk", "cream", "butter", "cheese", "egg", "yogurt", "yoghurt", "buttermilk", "parmesan", "mozzarella", "cheddar", "ricotta", "feta", "mascarpone", "gruyere", "gruyère", "halloumi", "gouda", "brie", "provolone", "pecorino", "kefir", "margarine", "creme", "crème", "ghee"]);
  const MEAT = new Set(["chicken", "beef", "pork", "turkey", "lamb", "bacon", "sausage", "ham", "steak", "salmon", "shrimp", "fish", "cod", "tilapia", "prawn", "prawns", "scallop", "crab", "lobster", "pepperoni", "salami", "prosciutto", "chorizo", "brisket", "ribs", "veal", "duck", "tuna", "sausage", "andouille", "pancetta", "mussel", "clam", "oyster", "meatball", "hot dog", "thigh", "drumstick", "wing", "tenderloin", "sirloin", "ribeye", "carnitas"]);
  const BAKERY = new Set(["bread", "bun", "tortilla", "pita", "bagel", "roll", "baguette", "naan", "brioche", "croissant", "ciabatta", "sourdough", "flatbread", "wrap", "english muffin", "tortillas"]);
  const PANTRY = new Set([
    "flour", "sugar", "oil", "vinegar", "rice", "oats", "oat", "honey", "syrup", "cornstarch", "starch", "breadcrumb", "panko", "cocoa", "chocolate",
    "nut", "almond", "walnut", "pecan", "cashew", "peanut", "pistachio", "raisin", "bean", "lentil", "quinoa", "couscous", "mayonnaise", "mayo", "ketchup",
    "molasses", "yeast", "gelatin", "cereal", "cracker", "chip", "sprinkles", "tahini", "soy", "miso", "mirin", "sesame", "coconut", "cornmeal", "semolina", "polenta", "barley", "farro", "stock",
    "marshmallow", "graham", "toffee", "candy", "date", "cranberry", "dried", "gochujang", "bouillon", "water",
  ]);
  const PRODUCE = new Set([
    "onion", "garlic", "tomato", "potato", "carrot", "celery", "lettuce", "spinach", "kale", "cabbage", "broccoli", "cauliflower", "zucchini", "squash",
    "cucumber", "mushroom", "lemon", "lime", "orange", "apple", "banana", "avocado", "ginger", "shallot", "scallion", "leek", "pepper", "corn", "pea",
    "berry", "strawberry", "blueberry", "raspberry", "pineapple", "mango", "peach", "pear", "grape", "melon", "radish", "beet", "turnip", "eggplant",
    "asparagus", "arugula", "jalapeno", "jalapeño", "chile", "chili", "fruit", "vegetable", "green", "herb", "lemongrass", "sweet potato", "yam", "okra", "fennel", "artichoke", "cherry", "plum", "apricot", "coconut", "cilantro",
  ]);
  const PASTA = new Set(["noodle", "pasta", "spaghetti", "penne", "macaroni", "linguine", "fettuccine", "rigatoni", "orzo", "lasagna"]);

  const words = (name) => [...name.toLowerCase().matchAll(/[\p{L}'-]+/gu)].map((m) => m[0]);

  function aisle(name) {
    const n = name.toLowerCase();
    const w = words(n);
    const st = w.map((x) => AnnotatorImpl.stem(x));
    const has = (set) => w.some((x) => set.has(x)) || st.some((x) => set.has(x));
    const phrase = (l) => l.some((x) => n.includes(x));
    if (w.includes("frozen")) return "Frozen";
    if (n.includes("ice cream") || w.includes("sorbet")) return "Frozen";
    if (phrase(["coconut milk", "coconut cream", "evaporated milk", "condensed milk"])) return "Canned & Jarred";
    if (phrase(["peanut butter", "almond butter", "cashew butter", "baking powder", "baking soda", "cocoa powder", "cream of tartar", "powdered sugar", "confectioners", "coconut oil"])) return "Pantry";
    if (has(PASTA)) return phrase(["sauce"]) ? "Canned & Jarred" : "Pantry";
    if (has(BEVERAGE) && !phrase(["lemon juice", "lime juice", "juice of"])) return "Beverages";
    if (phrase(CANNED)) return phrase(["olive oil"]) ? "Pantry" : "Canned & Jarred";
    if (phrase(PRODUCE_PEPPERS)) return "Produce";
    if (n.includes("bay leaf") || n.includes("bay leaves")) return "Spices";
    if (w.some((x) => HERBS.has(x) || HERBS.has(AnnotatorImpl.stem(x)))) {
      if (w.includes("dried") || w.includes("dry") || w.includes("ground") || w.includes("powder") || n.includes("seasoning")) return "Spices";
      else if (w.includes("oregano") && !w.includes("fresh")) return "Spices";
      else return "Produce";
    }
    if (n.includes("garlic powder") || n.includes("onion powder") || n.includes("chili powder") || n.includes("red pepper flakes") || n.includes("pepper flakes") || n.includes("italian seasoning")) return "Spices";
    if ((has(SPICES) && !has(new Set(["ginger"]))) || (n.includes("ginger") && (n.includes("ground") || n.includes("powder")))) {
      if (!(w.includes("mustard") && w.some((x) => x === "dijon" || x === "yellow" || x === "whole" || x === "grain"))) return "Spices";
    }
    if (has(DAIRY) && !has(new Set(["eggplant"]))) return "Dairy & Eggs";
    if (has(MEAT)) return "Meat & Seafood";
    if (has(BAKERY) || phrase(["english muffin"])) return "Bakery";
    if (has(PANTRY) || n.includes("soy sauce") || n.includes("dijon") || n.includes("mustard")) {
      if (!(n.includes("coconut") && n.includes("fresh"))) return "Pantry";
    }
    if (has(PRODUCE) || n.includes("zest") || n.includes("juice")) return "Produce";
    return "Other";
  }
  return { merge, aisle, key };
})();

// ------------------------------------------------------------------ public API (FoodApi.kt)
export const IngredientParser = { parse: (line) => IngredientParserImpl.parse(line) };
export const Scaler = { scale: (ing, factor, system) => ScalerImpl.scale(ing, factor, system) };
export const Format = {
  amount: (a) => FormatImpl.amount(a),
  ingredient: (p, system = UnitSystem.ORIGINAL) => FormatImpl.ingredient(p, system),
  measure: (p, system = UnitSystem.ORIGINAL) => FormatImpl.measure(p, system),
  rawMeasure: (p) => FormatImpl.rawMeasure(p),
};
export const Servings = { parse: (text) => ServingsImpl.parse(text) };
export const StepAnnotator = { annotate: (steps, ings) => AnnotatorImpl.annotate(steps, ings) };
export const StepScaler = { scale: (step, factor, system) => StepScalerImpl.scale(step, factor, system) };
export const DurationFinder = { find: (step) => DurationImpl.find(step) };
export const Grocery = { merge: (items) => GroceryImpl.merge(items), aisle: (name) => GroceryImpl.aisle(name) };

// ------------------------------------------------------------------ UI-side helpers (FoodSafe.kt / StepRender.kt)
/** A header line: ends in ':' or is wrapped in '#'. */
export function isHeaderLine(line) {
  const t = line.trim();
  return t.length > 0 && (t.endsWith(":") || (t.startsWith("#") && t.length > 1));
}
export const headerText = (line) => trimEndC(trimC(line.trim(), "#").trim(), ":").trim();
