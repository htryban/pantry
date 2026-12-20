package com.trydent.pantry.core.food

import kotlin.math.floor
import kotlin.math.abs
import kotlin.math.roundToLong

internal object FormatImpl {
    private val FR = listOf(
        0.125 to "⅛", 0.25 to "¼", 1.0 / 3 to "⅓", 0.375 to "⅜", 0.5 to "½",
        0.625 to "⅝", 2.0 / 3 to "⅔", 0.75 to "¾", 0.875 to "⅞",
    )

    fun number(x: Double): String {
        if (x < 0) return "-" + number(-x)
        var whole = floor(x + 1e-9)
        val frac = x - whole
        if (frac < 0.012) return if (whole == 0.0 && x > 0) trimDecimal(x) else whole.toLong().toString()
        if (frac > 0.988) { whole += 1; return whole.toLong().toString() }
        for ((v, s) in FR) if (abs(frac - v) < 0.012) return if (whole == 0.0) s else "${whole.toLong()} $s"
        return trimDecimal(x)
    }

    private fun trimDecimal(x: Double): String {
        val r = (x * 100).roundToLong() / 100.0
        return if (r == floor(r)) r.toLong().toString() else r.toString().trimEnd('0')
    }

    private fun dec(x: Double): String {
        val r = (x * 100).roundToLong() / 100.0
        return if (r == floor(r)) r.toLong().toString() else r.toString().trimEnd('0')
    }

    fun amountFor(a: Amount, u: FoodUnit?): String =
        if (u != null && u.system == UnitSystem.METRIC)
            (if (a.isRange && abs(a.max - a.min) > 1e-9) dec(a.min) + "–" + dec(a.max) else dec(a.min))
        else amount(a)

    fun amount(a: Amount): String =
        if (a.isRange && abs(a.max - a.min) > 1e-9) number(a.min) + "–" + number(a.max) else number(a.min)

    fun unitName(u: FoodUnit, a: Amount) = if (a.max > 1.0 + 1e-9) u.plural else u.singular

    fun measure(p: ParsedIngredient, system: UnitSystem = UnitSystem.ORIGINAL): String =
        MincedEquivalent.of(p, system) ?: rawMeasure(p)

    fun rawMeasure(p: ParsedIngredient): String {
        val a = p.amount ?: return ""
        val u = p.unit ?: return countMeasure(p, a)
        if ((u.id == "pinch" || u.id == "dash") && !a.isRange && abs(a.min - 1.0) < 1e-9) return "a ${u.singular}"
        return amountFor(a, u) + " " + unitName(u, a)
    }

    private val SIZES = setOf("large", "medium", "small", "big")

    private fun countMeasure(p: ParsedIngredient, a: Amount): String {
        val n = amount(a)
        val words = p.name.split(" ").filter { it.isNotBlank() }
        if (words.isEmpty() || p.name.contains(" or ") || p.name.contains("/")) return n
        words.firstOrNull { it.lowercase() in SIZES }?.let { return "$n ${it.lowercase()}" }
        return if (words.size <= 2) "$n ${words.joinToString(" ")}" else n
    }

    fun ingredient(p: ParsedIngredient, system: UnitSystem = UnitSystem.ORIGINAL): String {
        if (p.isHeader) return p.name
        val a = p.amount
        val m = if (a != null && p.unit != null && (p.unit.id == "pinch" || p.unit.id == "dash")) amountFor(a, p.unit) + " " + unitName(p.unit, a) else if (a != null && p.unit == null) amount(a) else rawMeasure(p)
        val sb = StringBuilder(m)
        if (p.name.isNotBlank()) { if (sb.isNotEmpty()) sb.append(' '); sb.append(p.name) }
        if (p.note.isNotBlank()) {
            if (sb.isNotEmpty()) sb.append(if (p.note.startsWith("(")) " " else ", ")
            sb.append(p.note)
        }
        MincedEquivalent.of(p, system)?.let { eq ->
            val saysMinced = p.note.contains("minced", true) || p.name.contains("minced", true)
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append('(').append(if (saysMinced) eq.removeSuffix(" minced") else eq).append(')')
        }
        return sb.toString()
    }
}

internal object ServingsImpl {
    private val WORDS = mapOf(
        "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0, "seven" to 7.0,
        "eight" to 8.0, "nine" to 9.0, "ten" to 10.0, "eleven" to 11.0, "twelve" to 12.0, "a" to 1.0,
    )
    private val KEY = Regex("(?i)\\b(serves|servings?|yields?|makes)\\b")

    private fun findFrom(t: String, from: Int): Double? {
        var i = from
        while (i < t.length) {
            val c = t[i]
            if ((Num.isDigit(c) || c in Num.UNI) && (i == 0 || !t[i - 1].isLetterOrDigit())) {
                val r = Num.parseRange(t, i)
                if (r != null) {
                    var v = r.first.min
                    if (Regex("(?i)^\\s*dozen").containsMatchIn(t.substring(r.second))) v *= 12
                    return if (v > 0) v else null
                }
            }
            i++
        }
        val w = Regex("(?i)\\b(one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)\\b(\\s+dozen)?").find(t, from) ?: return null
        val v = WORDS.getValue(w.groupValues[1].lowercase()) * (if (w.groupValues[2].isNotEmpty()) 12 else 1)
        return v
    }

    fun parse(text: String): Double? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val k = KEY.find(t)
        if (k != null) findFrom(t, k.range.last + 1)?.let { return it }
        return findFrom(t, 0)
    }
}
