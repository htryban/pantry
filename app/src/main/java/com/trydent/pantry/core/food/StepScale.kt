package com.trydent.pantry.core.food

internal object StepScalerImpl {
    private val WORD = Regex("^([A-Za-z]+)")
    private val FL = Regex("^fl\\.?\\s*oz\\b\\.?", RegexOption.IGNORE_CASE)
    private val LONG = Regex("^(teaspoon|tablespoon|ounce|pound|gram|kilogram|liter|litre|milliliter|millilitre|fluid)", RegexOption.IGNORE_CASE)

    fun scale(step: String, factor: Double, system: UnitSystem): String {
        if (factor == 1.0 && system == UnitSystem.ORIGINAL) return step
        val sb = StringBuilder()
        var i = 0
        val n = step.length
        while (i < n) {
            val c = step[i]
            if (Num.isDigit(c) || c in Num.UNI) {
                val prev = if (i > 0) step[i - 1] else ' '
                val prevOk = !(prev.isLetterOrDigit() || prev in "/.×°-–—,")
                if (prevOk) {
                    val rep = tryReplace(step, i, factor, system)
                    if (rep != null) { sb.append(rep.first); i = rep.second; continue }
                }
                var j = i
                while (j < n && (Num.isDigit(step[j]) || step[j] == '.' && j + 1 < n && Num.isDigit(step[j + 1]) || step[j] == '/' && j + 1 < n && Num.isDigit(step[j + 1]))) j++
                if (j == i) j = i + 1
                sb.append(step, i, j); i = j
                continue
            }
            sb.append(c); i++
        }
        return sb.toString()
    }

    private fun tryReplace(step: String, i: Int, factor: Double, system: UnitSystem): Pair<String, Int>? {
        val r = Num.parseRange(step, i) ?: return null
        if (r.second < step.length && step[r.second] in "°%") return null
        var p = r.second
        while (p < step.length && step[p] == ' ') p++
        if (p >= step.length) return null
        val rest = step.substring(p)
        val unit: FoodUnit
        var wordLen: Int
        val written: String
        val fl = FL.find(rest)
        if (fl != null) {
            unit = Units.FLOZ; wordLen = fl.value.trimEnd('.').length; written = "fluid ounce"
        } else {
            val word = WORD.find(rest)?.value ?: return null
            if (word.length == 1 && word != "g" && word != "G") return null
            unit = Units.find(word) ?: return null
            wordLen = word.length
            written = word
            if (unit.dimension == Dimension.COUNT) {
                val plural = word.lowercase().endsWith("s")
                val ofNext = rest.substring(wordLen).trimStart().startsWith("of ", ignoreCase = true)
                if (!plural && !ofNext) return null
            }
            // abbreviation period ("tbsp.") but not a sentence end
            if (wordLen <= 4 && rest.length > wordLen && rest[wordLen] == '.' &&
                rest.getOrNull(wordLen + 1)?.let { it == ' ' && rest.getOrNull(wordLen + 2)?.isLowerCase() == true } == true
            ) wordLen++
        }
        val endIdx = p + wordLen
        val scaled = ScalerImpl.scale(ParsedIngredient(raw = "", amount = r.first, unit = unit, name = "x"), factor, system)
        val a = scaled.amount ?: return null
        val su = scaled.unit ?: unit
        if (a == r.first && su == unit) return step.substring(i, endIdx) to endIdx
        val plural = a.max > 1.0 + 1e-9
        val long = LONG.containsMatchIn(written)
        val unitText = if (!long && system == UnitSystem.ORIGINAL && su == unit && su.singular == su.plural && written.length > 1) written else if (long) Units.longName(su, plural) else if (plural) su.plural else su.singular
        return (FormatImpl.amountFor(a, su) + " " + unitText) to endIdx
    }
}
