package com.trydent.pantry.core.food

/*
 * Public API of the pure-Kotlin food engine (owned by the core agent). No Android imports in this
 * package: it is unit-tested on the JVM and ported line-for-line to web/js/food.js, with shared test
 * vectors in fixtures/food-vectors.json. The UI and importer call only what is declared here; the core
 * agent replaces the TODO() bodies and may add internal helpers/files freely.
 */

enum class UnitSystem { ORIGINAL, US, METRIC }

enum class Dimension { VOLUME, MASS, COUNT, LENGTH, TEMPERATURE, OTHER }

/** A known unit, e.g. id "cup", dimension VOLUME, toBase = 236.588 (base: ml for volume, g for mass). */
data class FoodUnit(
    val id: String,
    val dimension: Dimension,
    val toBase: Double,
    val singular: String,
    val plural: String,
    val system: UnitSystem,          // US, METRIC, or ORIGINAL for system-neutral (pinch, clove, can)
)

/** A quantity or range ("2-3"). */
data class Amount(val min: Double, val max: Double = min) {
    val isRange get() = max != min
    operator fun times(f: Double) = Amount(min * f, max * f)
}

data class ParsedIngredient(
    val raw: String,
    val isHeader: Boolean = false,
    val amount: Amount? = null,
    val unit: FoodUnit? = null,
    /** Core ingredient name without amount/unit/prep, lowercase-insensitive for matching ("all-purpose flour"). */
    val name: String = "",
    /** Leftover descriptors: "sifted", "finely chopped", "(optional)". */
    val note: String = "",
)

object IngredientParser {
    fun parse(line: String): ParsedIngredient = IngredientParserImpl.parse(line)
}

object Scaler {
    /**
     * Scale by [factor] and express in [system], tidying units (e.g. 3 tsp -> 1 tbsp, 0.0625 cup -> 1 tbsp,
     * 1000 g -> 1 kg; never "0.33 cups" when "⅓ cup" fits; rounds to kitchen-friendly fractions).
     */
    fun scale(ingredient: ParsedIngredient, factor: Double, system: UnitSystem): ParsedIngredient =
        ScalerImpl.scale(ingredient, factor, system)
}

object Format {
    /** 0.333 -> "⅓", 1.5 -> "1 ½", 2.0 -> "2", 0.1 -> "0.1"; ranges "2–3". */
    fun amount(amount: Amount): String = FormatImpl.amount(amount)
    /** "⅓ cup all-purpose flour, sifted" (amount + unit with right plural + name + note). */
    fun ingredient(p: ParsedIngredient, system: UnitSystem = UnitSystem.ORIGINAL): String = FormatImpl.ingredient(p, system)
    /** Just the measure part, for step annotations: "⅓ cup", "2 eggs" -> "2", "a pinch". Empty if no amount. */
    fun measure(p: ParsedIngredient, system: UnitSystem = UnitSystem.ORIGINAL): String = FormatImpl.measure(p, system)
}

object Servings {
    /** "Serves 4-6" -> 4.0 (lower bound), "12 cookies" -> 12.0, "" -> null. */
    fun parse(text: String): Double? = ServingsImpl.parse(text)
}

/** Where an ingredient is referred to inside a direction step. */
data class StepMention(
    val ingredientIndex: Int,
    /** Character range in the step text of the matched words ("the flour"). */
    val start: Int,
    val end: Int,
    /** True when the step clearly uses all of it (only step that mentions it, or says "all"/"remaining"
     *  and no other quantity is given next to it). Only full mentions get an amount annotation by default. */
    val full: Boolean,
)

object StepAnnotator {
    /** For each step, the ingredient mentions found. Header lines yield empty lists. */
    fun annotate(steps: List<String>, ingredients: List<ParsedIngredient>): List<List<StepMention>> =
        AnnotatorImpl.annotate(steps, ingredients)
}

object StepScaler {
    /** Scales explicit quantities written inside a step ("add 2 cups water" -> "add 4 cups water" at 2x),
     *  leaving times, temperatures, pan sizes and step numbers alone. */
    fun scale(step: String, factor: Double, system: UnitSystem): String = StepScalerImpl.scale(step, factor, system)
}

data class TimerSpan(val start: Int, val end: Int, val minSeconds: Int, val maxSeconds: Int, val label: String)

object DurationFinder {
    /** "Bake 25-30 minutes", "simmer for 1 hour 15 min", "rest 10 mins" -> spans. Ignores "minute rice" etc. */
    fun find(step: String): List<TimerSpan> = DurationImpl.find(step)
}

object Grocery {
    /** Merge ingredients (already scaled) into grocery lines: same name + compatible dimension add up. */
    fun merge(items: List<ParsedIngredient>): List<ParsedIngredient> = GroceryImpl.merge(items)
    /** Store aisle guess by keyword: Produce, Meat & Seafood, Dairy & Eggs, Bakery, Pantry, Spices,
     *  Frozen, Canned & Jarred, Beverages, Other. */
    fun aisle(name: String): String = GroceryImpl.aisle(name)
}
