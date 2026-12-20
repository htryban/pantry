package com.trydent.pantry.core.food

import kotlin.math.floor

/** Table of known units and alias lookup. Base: ml for volume, g for mass. */
object Units {
    private fun v(id: String, base: Double, s: String, p: String, sys: UnitSystem) =
        FoodUnit(id, Dimension.VOLUME, base, s, p, sys)
    private fun m(id: String, base: Double, s: String, p: String, sys: UnitSystem) =
        FoodUnit(id, Dimension.MASS, base, s, p, sys)
    private fun c(id: String, s: String, p: String) =
        FoodUnit(id, Dimension.COUNT, 1.0, s, p, UnitSystem.ORIGINAL)

    val TSP = v("tsp", 4.92892159375, "tsp", "tsp", UnitSystem.US)
    val TBSP = v("tbsp", 14.78676478125, "tbsp", "tbsp", UnitSystem.US)
    val FLOZ = v("floz", 29.5735295625, "fl oz", "fl oz", UnitSystem.US)
    val CUP = v("cup", 236.5882365, "cup", "cups", UnitSystem.US)
    val PINT = v("pint", 473.176473, "pint", "pints", UnitSystem.US)
    val QUART = v("quart", 946.352946, "quart", "quarts", UnitSystem.US)
    val GALLON = v("gallon", 3785.411784, "gallon", "gallons", UnitSystem.US)
    val ML = v("ml", 1.0, "ml", "ml", UnitSystem.METRIC)
    val L = v("l", 1000.0, "l", "l", UnitSystem.METRIC)
    val OZ = m("oz", 28.349523125, "oz", "oz", UnitSystem.US)
    val LB = m("lb", 453.59237, "lb", "lb", UnitSystem.US)
    val G = m("g", 1.0, "g", "g", UnitSystem.METRIC)
    val KG = m("kg", 1000.0, "kg", "kg", UnitSystem.METRIC)

    val PINCH = c("pinch", "pinch", "pinches")
    val DASH = c("dash", "dash", "dashes")
    val CLOVE = c("clove", "clove", "cloves")
    val CAN = c("can", "can", "cans")
    val JAR = c("jar", "jar", "jars")
    val PACKAGE = c("package", "package", "packages")
    val STICK = c("stick", "stick", "sticks")
    val SLICE = c("slice", "slice", "slices")
    val BUNCH = c("bunch", "bunch", "bunches")
    val SPRIG = c("sprig", "sprig", "sprigs")
    val HEAD = c("head", "head", "heads")
    val STALK = c("stalk", "stalk", "stalks")
    val HANDFUL = c("handful", "handful", "handfuls")
    val BOTTLE = c("bottle", "bottle", "bottles")
    val BAG = c("bag", "bag", "bags")
    val BOX = c("box", "box", "boxes")
    val STRIP = c("strip", "strip", "strips")
    val PIECE = c("piece", "piece", "pieces")

    val all: List<FoodUnit> = listOf(
        TSP, TBSP, FLOZ, CUP, PINT, QUART, GALLON, ML, L, OZ, LB, G, KG,
        PINCH, DASH, CLOVE, CAN, JAR, PACKAGE, STICK, SLICE, BUNCH, SPRIG, HEAD, STALK, HANDFUL, BOTTLE, BAG, BOX, STRIP, PIECE,
    )

    private val byId: Map<String, FoodUnit> = all.associateBy { it.id }

    private val aliases: Map<String, FoodUnit> = buildMap {
        fun a(u: FoodUnit, vararg names: String) = names.forEach { put(it, u) }
        a(TSP, "tsp", "tsps", "teaspoon", "teaspoons", "tspn")
        a(TBSP, "tbsp", "tbsps", "tbs", "tb", "tbl", "tbls", "tablespoon", "tablespoons", "tblsp", "tblspn")
        a(FLOZ, "floz", "fluid ounce", "fluid ounces", "fl oz", "fl. oz", "fl-oz")
        a(CUP, "cup", "cups", "c")
        a(PINT, "pint", "pints", "pt", "pts")
        a(QUART, "quart", "quarts", "qt", "qts")
        a(GALLON, "gallon", "gallons", "gal")
        a(ML, "ml", "milliliter", "milliliters", "millilitre", "millilitres")
        a(L, "l", "liter", "liters", "litre", "litres")
        a(OZ, "oz", "ounce", "ounces")
        a(LB, "lb", "lbs", "pound", "pounds")
        a(G, "g", "gram", "grams", "gm", "gms")
        a(KG, "kg", "kgs", "kilogram", "kilograms", "kilo", "kilos")
        a(PINCH, "pinch", "pinches"); a(DASH, "dash", "dashes")
        a(CLOVE, "clove", "cloves"); a(CAN, "can", "cans", "tin", "tins")
        a(JAR, "jar", "jars"); a(PACKAGE, "package", "packages", "pkg", "pkgs", "packet", "packets")
        a(STICK, "stick", "sticks"); a(SLICE, "slice", "slices")
        a(BUNCH, "bunch", "bunches"); a(SPRIG, "sprig", "sprigs")
        a(HEAD, "head", "heads"); a(STALK, "stalk", "stalks")
        a(HANDFUL, "handful", "handfuls"); a(BOTTLE, "bottle", "bottles")
        a(BAG, "bag", "bags"); a(BOX, "box", "boxes")
        a(STRIP, "strip", "strips"); a(PIECE, "piece", "pieces")
    }

    fun byId(id: String): FoodUnit? = byId[id]

    /** Look up a unit by written form ("Tbsp.", "T", "cups"). Case matters only for the single letters t/T, c/C, l/L. */
    fun find(word: String): FoodUnit? {
        val w = word.trim().trimEnd('.')
        if (w.isEmpty()) return null
        return when (w) {
            "T" -> TBSP
            "t" -> TSP
            "C", "c" -> CUP
            "L", "l" -> L
            "mL" -> ML
            else -> aliases[w.lowercase()]
        }
    }

    /** Long names used when rewriting step text that was written long ("tablespoons"). */
    internal fun longName(u: FoodUnit, plural: Boolean): String = when (u.id) {
        "tsp" -> if (plural) "teaspoons" else "teaspoon"
        "tbsp" -> if (plural) "tablespoons" else "tablespoon"
        "floz" -> if (plural) "fluid ounces" else "fluid ounce"
        "oz" -> if (plural) "ounces" else "ounce"
        "lb" -> if (plural) "pounds" else "pound"
        "g" -> if (plural) "grams" else "gram"
        "kg" -> if (plural) "kilograms" else "kilogram"
        "ml" -> if (plural) "milliliters" else "milliliter"
        "l" -> if (plural) "liters" else "liter"
        else -> if (plural) u.plural else u.singular
    }
}

/** Number parsing shared by the parser, step scaler, duration finder and servings parser. */
internal object Num {
    val UNI: Map<Char, Double> = mapOf(
        '½' to 0.5, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3, '¼' to 0.25, '¾' to 0.75,
        '⅕' to 0.2, '⅖' to 0.4, '⅗' to 0.6, '⅘' to 0.8, '⅙' to 1.0 / 6, '⅚' to 5.0 / 6,
        '⅛' to 0.125, '⅜' to 0.375, '⅝' to 0.625, '⅞' to 0.875,
    )
    const val UNI_CHARS = "½⅓⅔¼¾⅕⅖⅗⅘⅙⅚⅛⅜⅝⅞"

    fun isDigit(c: Char) = c in '0'..'9'

    /** One quantity at [pos]: "2", "2.5", "1/3", "1 1/2", "1½", "1 ½", "½". Returns value and end index. */
    fun parseAt(s: String, pos: Int): Pair<Double, Int>? {
        val n = s.length
        if (pos >= n) return null
        val c = s[pos]
        UNI[c]?.let { return it to pos + 1 }
        if (!isDigit(c)) return null
        var j = pos
        while (j < n && isDigit(s[j])) j++
        if (j + 1 < n && s[j] == '.' && isDigit(s[j + 1])) {
            var k = j + 1
            while (k < n && isDigit(s[k])) k++
            return s.substring(pos, k).toDouble() to k
        }
        val intVal = s.substring(pos, j).toDouble()
        // "11/2" is almost always a typo for "1 1/2" (also 13/4, 11/4): two digits, then a larger single-digit denominator
        if (j - pos == 2 && j + 1 < n && s[j] == '/' && isDigit(s[j + 1]) && (j + 2 >= n || !isDigit(s[j + 2])) &&
            s[pos] != '0' && s[pos + 1] < s[j + 1] && s[pos + 1] != '0'
        ) {
            return (s[pos] - '0') + (s[pos + 1] - '0').toDouble() / (s[j + 1] - '0') to j + 2
        }
        if (j + 1 < n && s[j] == '/' && isDigit(s[j + 1])) {
            var k = j + 1
            while (k < n && isDigit(s[k])) k++
            val den = s.substring(j + 1, k).toDouble()
            if (den != 0.0) return intVal / den to k
        }
        if (j - pos <= 3) {
            var k = j
            val spaced = k < n && s[k] == ' '
            if (spaced) k++
            if (k < n) {
                UNI[s[k]]?.let { return intVal + it to k + 1 }
                if (spaced && isDigit(s[k])) {
                    var e = k
                    while (e < n && isDigit(s[e])) e++
                    if (e + 1 < n && s[e] == '/' && isDigit(s[e + 1])) {
                        var f = e + 1
                        while (f < n && isDigit(s[f])) f++
                        val den = s.substring(e + 1, f).toDouble()
                        if (den != 0.0) return intVal + s.substring(k, e).toDouble() / den to f
                    }
                }
            }
        }
        return intVal to j
    }

    /** A quantity or a range ("2-3", "2 to 3", "2–3", "¼-1/2"). */
    fun parseRange(s: String, pos: Int): Pair<Amount, Int>? {
        val a = parseAt(s, pos) ?: return null
        val i = a.second
        var j = i
        while (j < s.length && s[j] == ' ') j++
        var sepEnd = -1
        if (j < s.length && (s[j] == '-' || s[j] == '–' || s[j] == '—')) sepEnd = j + 1
        else if (j > i && s.regionMatches(j, "to ", 0, 3, ignoreCase = true)) sepEnd = j + 2
        if (sepEnd > 0) {
            var k = sepEnd
            while (k < s.length && s[k] == ' ') k++
            val b = parseAt(s, k)
            if (b != null) {
                val hi = b.first
                val glued = j == i && k == sepEnd
                if (glued && hi < 1.0 && a.first == floor(a.first) && s.substring(k, b.second).contains('/'))
                    return Amount(a.first + hi) to b.second
                if (hi >= a.first) return Amount(a.first, hi) to b.second
            }
        }
        return Amount(a.first) to i
    }
}
