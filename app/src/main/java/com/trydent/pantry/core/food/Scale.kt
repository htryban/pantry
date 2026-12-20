package com.trydent.pantry.core.food

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/** Kitchen-friendly rounding and unit tidying. */
internal object Tidy {
    private const val EPS = 1e-6

    /** Round to the nearest kitchen fraction (⅛ ¼ ⅓ ½ ⅔ ¾) for small values, whole/half numbers for big ones. */
    fun quantize(x: Double): Double {
        if (x <= 0.0) return 0.0
        if (x >= 20) return x.roundToLong().toDouble()
        if (x >= 10) return (x * 2).roundToLong() / 2.0
        val fr = if (x < 3) EIGHTHS else QUARTERS
        val whole = floor(x + EPS)
        val frac = x - whole
        var best = fr[0]
        for (f in fr) if (abs(f - frac) < abs(best - frac)) best = f
        val r = whole + best
        return if (r == 0.0) 0.125 else r
    }

    /** Counts (eggs, onions): halves, whole above 10. Never below ½. */
    fun half(x: Double): Double = if (x <= 0) 0.0 else if (x >= 10) x.roundToLong().toDouble() else maxOf(0.5, (x * 2).roundToLong() / 2.0)

    /** Counted units (cloves, cans): quarters. */
    fun quarter(x: Double): Double = if (x <= 0) 0.0 else if (x >= 10) x.roundToLong().toDouble() else maxOf(0.25, (x * 4).roundToLong() / 4.0)

    private val EIGHTHS = listOf(0.0, 0.125, 0.25, 1.0 / 3, 0.5, 2.0 / 3, 0.75, 1.0)
    private val QUARTERS = listOf(0.0, 0.25, 1.0 / 3, 0.5, 2.0 / 3, 0.75, 1.0)

    private fun nearest(x: Double, step: Double) = (x / step).roundToLong() * step

    /** Metric rounding: whole numbers below 100, 5s above, snapping to 25s/10s on big values. */
    fun metric(x: Double): Double = when {
        x < 1 -> maxOf(0.1, (x * 10).roundToLong() / 10.0)
        x < 10 -> (x * 2).roundToLong() / 2.0
        x < 100 -> if (x >= 20 && abs(nearest(x, 5.0) - x) / x <= 0.03) nearest(x, 5.0) else x.roundToLong().toDouble()
        x < 200 -> nearest(x, 5.0)
        else -> {
            val a = nearest(x, 25.0)
            val b = nearest(x, 10.0)
            when {
                abs(a - x) / x <= 0.02 -> a
                abs(b - x) / x <= 0.025 -> b
                else -> nearest(x, 5.0)
            }
        }
    }

    private fun big(x: Double) = if (x >= 10) x.roundToLong().toDouble() else (x * 10).roundToLong() / 10.0

    /**
     * Express a range given in base units (ml or g) using a tidy unit.
     * [orig] hints which family to stay in (fl oz, pint/quart/gallon).
     */
    fun express(minBase: Double, maxBase: Double, dim: Dimension, metric: Boolean, orig: FoodUnit?): Pair<Amount, FoodUnit> {
        val ref = maxBase
        if (dim == Dimension.VOLUME) {
            if (metric) {
                if (ref >= 1000 - 0.5 && metric(ref) >= 1000 - EPS) return lit(minBase, maxBase, Units.L)
                val u = Units.ML
                return Amount(metric(minBase), metric(maxBase)).let { a ->
                    if (a.max >= 1000) lit(minBase, maxBase, Units.L) else a to u
                }
            }
            val ref = minOf(minBase.takeIf { it > 0 } ?: maxBase, maxBase)
            val cups = ref / Units.CUP.toBase
            var unit = when {
                orig?.id == "floz" && cups < 0.999 && ref >= Units.FLOZ.toBase * 0.99 -> Units.FLOZ
                cups >= 16 - EPS -> Units.GALLON
                (orig?.id == "pint" || orig?.id == "quart" || orig?.id == "gallon") && cups >= 2 - EPS ->
                    if (cups >= 16 - EPS) Units.GALLON else if (cups >= 4 - EPS) Units.QUART else Units.PINT
                (orig?.id == "tbsp" || orig?.id == "tsp") && cups < 0.26 && ref / Units.TBSP.toBase >= 0.98 -> Units.TBSP
                cups >= 0.25 - EPS -> Units.CUP
                ref / Units.TBSP.toBase >= 0.98 -> Units.TBSP
                else -> Units.TSP
            }
            var q = qr(minBase, maxBase, unit)
            var keepTbsp = false
            if (unit == Units.CUP && cups < 1 - EPS) {
                // a fraction of a cup only when it is accurate (⅓ cup yes, 6 tbsp no)
                val bad = listOf(minBase, maxBase).any { b -> b > 0 && abs(q.let { if (b == minBase) it.min else it.max } * Units.CUP.toBase - b) / b > 0.05 }
                if (bad) { unit = Units.TBSP; q = qr(minBase, maxBase, unit); keepTbsp = true }
            }
            if (unit == Units.TSP && q.min >= 3 - EPS) { unit = Units.TBSP; q = qr(minBase, maxBase, unit) }
            if (unit == Units.TBSP && !keepTbsp && q.min > 4 + EPS) { unit = Units.CUP; q = qr(minBase, maxBase, unit) }
            if (unit == Units.FLOZ && q.min >= 8 - EPS) { unit = Units.CUP; q = qr(minBase, maxBase, unit) }
            return q to unit
        }
        // mass
        if (metric) {
            if (ref >= 1000 - 0.5 && metric(ref) >= 1000 - EPS) return lit(minBase, maxBase, Units.KG)
            return Amount(metric(minBase), metric(maxBase)) to Units.G
        }
        val oz = (minBase.takeIf { it > 0 } ?: maxBase) / Units.OZ.toBase
        var unit = if (oz >= 16 - EPS) Units.LB else Units.OZ
        var q = qr(minBase, maxBase, unit)
        if (unit == Units.OZ && q.min >= 16 - EPS) { unit = Units.LB; q = qr(minBase, maxBase, unit) }
        return q to unit
    }

    private fun qr(minBase: Double, maxBase: Double, u: FoodUnit) =
        Amount(quantize(minBase / u.toBase), quantize(maxBase / u.toBase))

    // kg / l with one decimal (whole above 10)
    private fun lit(minBase: Double, maxBase: Double, u: FoodUnit) =
        Amount(big(minBase / u.toBase), big(maxBase / u.toBase)) to u
}

object ScalerImpl {
    private val ALT_PAREN = Regex("""\(\s*\d[^)]*\)""")

    fun scale(ing: ParsedIngredient, factor: Double, system: UnitSystem): ParsedIngredient {
        val amount = ing.amount ?: return ing
        if (ing.isHeader) return ing
        val scaled = amount * factor
        val unit = ing.unit
        if (factor == 1.0 && (unit == null || (unit.dimension != Dimension.VOLUME && unit.dimension != Dimension.MASS))) return ing
        if (unit == null || (unit.dimension != Dimension.VOLUME && unit.dimension != Dimension.MASS)) {
            val q = if (unit == null) Amount(Tidy.half(scaled.min), Tidy.half(scaled.max)) else Amount(Tidy.quarter(scaled.min), Tidy.quarter(scaled.max))
            val qa = q.collapse()
            return if (unit == null) ing.copy(amount = qa, name = Plural.adjust(ing.name, qa.max > 1.0 + 1e-9)) else ing.copy(amount = qa)
        }
        val metric = when (system) {
            UnitSystem.METRIC -> true
            UnitSystem.US -> false
            UnitSystem.ORIGINAL -> unit.system == UnitSystem.METRIC
        }
        val (a, u) = Tidy.express(scaled.min * unit.toBase, scaled.max * unit.toBase, unit.dimension, metric, unit)
        // as written, same unit, nothing to tidy: leave exactly as the recipe has it
        if (factor == 1.0 && u == unit) return ing
        // an alternative measure like "(125 g)" is only right at the written quantity
        val note = if (factor == 1.0) ing.note else ing.note.replace(ALT_PAREN, "").replace(Regex("\\s{2,}"), " ").trim().trim(',').trim()
        return ing.copy(amount = a.collapse(), unit = u, note = note)
    }

    private fun Amount.collapse() = if (max - min < 1e-9) Amount(min) else this
}

/** Simple English pluralisation of the head noun of a counted ingredient name. */
internal object Plural {
    private val MASS = setOf(
        "garlic", "salt", "rice", "flour", "butter", "oil", "cheese", "spinach", "sugar", "milk", "cream", "water", "pepper flakes",
        "pasta", "bread", "meat", "beef", "pork", "chicken", "fish", "broth", "stock", "honey", "ginger", "parsley", "cilantro", "basil",
        "celery", "lettuce", "broccoli", "cauliflower", "corn", "yogurt", "paprika", "cumin", "vanilla", "seasoning", "sauce", "juice", "zest",
        "sausage", "bacon", "ham", "steak", "shrimp", "fruit", "dough", "cabbage", "kale", "asparagus", "rosemary", "thyme", "sage", "dill", "mint",
    )
    private val IRREGULAR = mapOf("leaf" to "leaves", "loaf" to "loaves", "half" to "halves", "knife" to "knives", "tomato" to "tomatoes",
        "potato" to "potatoes", "mango" to "mangoes", "avocado" to "avocados", "tortilla" to "tortillas")

    private fun plural(w: String): String {
        val l = w.lowercase()
        IRREGULAR[l]?.let { return match(w, it) }
        return when {
            l.endsWith("s") || l.endsWith("x") || l.endsWith("ch") || l.endsWith("sh") || l.endsWith("z") -> w + "es"
            l.endsWith("y") && l.length > 1 && l[l.length - 2] !in "aeiou" -> w.dropLast(1) + "ies"
            else -> w + "s"
        }
    }

    private fun singular(w: String): String {
        val l = w.lowercase()
        IRREGULAR.entries.firstOrNull { it.value == l }?.let { return match(w, it.key) }
        return when {
            l.length <= 3 || l.endsWith("ss") || l.endsWith("us") -> w
            l.endsWith("ies") -> w.dropLast(3) + "y"
            l.endsWith("ches") || l.endsWith("shes") || l.endsWith("xes") || l.endsWith("sses") || l.endsWith("oes") -> w.dropLast(2)
            l.endsWith("s") -> w.dropLast(1)
            else -> w
        }
    }

    private fun match(orig: String, repl: String) = if (orig.first().isUpperCase()) repl.replaceFirstChar { it.uppercase() } else repl

    fun adjust(name: String, plural: Boolean): String {
        if (name.isBlank() || name.contains(" or ") || name.contains("/") || name.contains(",")) return name
        val ws = name.split(" ")
        val last = ws.last()
        if (!last.all { it.isLetter() || it == '-' }) return name
        if (last.lowercase() in MASS || ws.takeLast(2).joinToString(" ").lowercase() in MASS) return name
        val new = if (plural) {
            val l = last.lowercase()
            if (l.endsWith("s") && !l.endsWith("ss") && !l.endsWith("us")) last else plural(last)
        } else singular(last)
        return (ws.dropLast(1) + new).joinToString(" ")
    }
}
