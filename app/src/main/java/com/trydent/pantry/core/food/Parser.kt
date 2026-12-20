package com.trydent.pantry.core.food

internal object Headers {
    private val HEADER_WORDS = Regex(
        "FOR|SAUCE|TOPPINGS?|DOUGH|FILLING|MARINADE|GARNISH|CRUST|DRESSING|SERVING|ASSEMBLY|OPTIONAL|BATTER|GLAZE|" +
            "FROSTING|SEASONING|INGREDIENTS|DIRECTIONS|INSTRUCTIONS|CAKE|COOKIES?|TOPPING|SALAD|BASE|RUB|BRINE|SYRUP|SPICE|MIX",
    )

    /** Returns the header text if [raw] is a section header line, else null. */
    fun name(raw: String): String? {
        var s = raw.trim().trim('*', '_').trim()
        if (s.isEmpty()) return null
        if (s.startsWith("#")) return s.trimStart('#').trimEnd('#').trim().trimEnd(':').trim().ifEmpty { null }
        if (s.length > 60) return null
        val hasDigit = s.any { it in '0'..'9' }
        if (s.endsWith(":") && !hasDigit && !s.contains(',') && s.length <= 60) {
            return s.dropLast(1).trim().trim('*', '_').trim()
        }
        if (hasDigit) return null
        val letters = s.filter { it.isLetter() }
        if (letters.length >= 3 && letters == letters.uppercase() && s.length <= 40) {
            val words = s.trim(':', '-', ' ').split(Regex("\\s+"))
            if (words.size >= 3 || (words.size >= 2 && words.any { HEADER_WORDS.matches(it) }) ||
                HEADER_WORDS.matches(words[0]) && words.size >= 1 && words[0] in setOf("FOR", "INGREDIENTS", "DIRECTIONS", "TOPPING", "TOPPINGS", "OPTIONAL")
            ) return s.trim(':', '-', ' ')
        }
        if (Regex("(?i)^for (the|a|an) [a-z' -]+$").matches(s) && s.length <= 40) return s
        return null
    }
}

object IngredientParserImpl {
    private val WS = Regex("\\s+")
    private val BULLET = Regex("^(?:[•·▢☐□◦▪*]+\\s*|[-–—]+\\s+)+")
    private val NUMWORDS = mapOf(
        "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0,
        "seven" to 7.0, "eight" to 8.0, "nine" to 9.0, "ten" to 10.0, "dozen" to 12.0,
    )
    private val SIZE_WORDS = setOf("large", "medium", "small", "whole", "big", "heaping", "scant", "level", "generous")
    private val PREP = setOf(
        "diced", "sliced", "chopped", "minced", "crushed", "grated", "shredded", "peeled", "halved", "quartered", "cubed", "mashed",
        "beaten", "softened", "melted", "drained", "rinsed", "toasted", "seeded", "cored", "trimmed", "zested", "juiced", "warmed",
        "cooked", "torn", "cracked", "thawed", "undrained", "deveined", "julienned", "pitted", "stemmed", "sifted", "whisked", "cleaned", "washed",
    )
    private val CONNECT = setOf("and", "finely", "thinly", "roughly", "coarsely", "freshly", "fresh", "very", "then", "well", "lightly")
    private val PAREN_AT_START = Regex("^\\(([^)]*)\\)\\s*")
    private val SIZE_BEFORE_UNIT = Regex(
        "^(\\d+(?:\\.\\d+)?(?:\\s*\\d+/\\d+)?)\\s*-?\\s*(ounces?|oz|grams?|g|ml|lbs?|pounds?|fl\\.? ?oz)\\.?\\s*-?\\s+" +
            "(?=(?:cans?|jars?|packages?|pkgs?|bags?|boxes|box|bottles?|sticks?|packets?)\\b)",
        RegexOption.IGNORE_CASE,
    )
    private val ALT_SLASH = Regex("^/\\s*(\\d+(?:\\.\\d+)?(?:\\s*\\d+/\\d+)?|[½¼¾⅓⅔⅛])\\s*([A-Za-z]+)\\.?\\s*")
    private val TRAIL = Regex(
        "\\s+(?:to taste|optional|for serving|for garnish|for garnishing|for topping|for dusting|for dredging|for frying|for the .*|" +
            "as needed|as desired|divided|plus .*|more to taste|or more.*|or to taste|at room temperature|room temperature|" +
            "cut into.*|cut in .*|such as.*|if desired|if needed|see note.*|\\(.*)\\s*$",
        RegexOption.IGNORE_CASE,
    )

    fun parse(line: String): ParsedIngredient {
        var s = line.replace('\u00A0', ' ').replace('\t', ' ').replace(WS, " ").trim()
        s = BULLET.replace(s, "").trim()
        Headers.name(s)?.let { return ParsedIngredient(raw = line, isHeader = true, name = it) }
        if (s.isEmpty()) return ParsedIngredient(raw = line)

        var amount: Amount? = null
        var unit: FoodUnit? = null
        val notes = mutableListOf<String>()
        var rest = s

        val r = Num.parseRange(s, 0)
        if (r != null) {
            amount = r.first
            rest = s.substring(r.second)
        } else {
            val m = Regex("^([A-Za-z]+)\\b\\s*").find(s)
            if (m != null) {
                val w = m.groupValues[1].lowercase()
                val after = s.substring(m.range.last + 1)
                val nextWord = Regex("^[A-Za-z]+").find(after)?.value?.lowercase()
                if ((w == "an" && nextWord != null && nextWord != "additional") || (w == "a" && nextWord != null && (Units.find(nextWord) != null || nextWord in SIZE_WORDS)) &&
                    Units.find(nextWord)?.let { it.id != "c" } != false
                ) { amount = Amount(1.0); rest = after }
                else if ((w == "pinch" || w == "dash" || w == "handful" || w == "splash") && nextWord == "of") {
                    amount = Amount(1.0); rest = s   // unit is read from the first word below
                }
                else if (w in NUMWORDS && w != "dozen" && (nextWord != null || after.trimStart().firstOrNull()?.let { it.isDigit() } == true)) { amount = Amount(NUMWORDS.getValue(w)); rest = after }
            }
        }
        if (amount != null) {
            if (rest.startsWith("-") && rest.length > 1 && rest[1].isLetter()) rest = rest.substring(1)
            rest = rest.trimStart()
            PAREN_AT_START.find(rest)?.let { notes += "(${it.groupValues[1].trim()})"; rest = rest.substring(it.range.last + 1) }
            SIZE_BEFORE_UNIT.find(rest)?.let {
                notes += "(${it.groupValues[1].trim()} ${it.groupValues[2].trim().trimEnd('.')})"
                rest = rest.substring(it.range.last + 1)
            }
            // unit
            val fl = Regex("^(?:fl\\.?\\s*-?oz\\.?|fluid\\s+ounces?)(?=\\s|$|[,(])", RegexOption.IGNORE_CASE).find(rest)
            if (fl != null) { unit = Units.FLOZ; rest = rest.substring(fl.range.last + 1) }
            else {
                val w = Regex("^([A-Za-z]+)(\\.?)(?=\\s|$|[,(/;])").find(rest)
                if (w != null) {
                    val u = Units.find(w.groupValues[1])
                    // "a"/"c" style single letters are only units when a quantity precedes (always true here)
                    if (u != null) { unit = u; rest = rest.substring(w.range.last + 1) }
                }
            }
            rest = rest.trimStart()
            if (unit != null) {
                ALT_SLASH.find(rest)?.let {
                    val u2 = Units.find(it.groupValues[2])
                    if (u2 != null) { notes += "(${it.groupValues[1].trim()} ${it.groupValues[2]})"; rest = rest.substring(it.range.last + 1) }
                }
                PAREN_AT_START.find(rest)?.let { notes += "(${it.groupValues[1].trim()})"; rest = rest.substring(it.range.last + 1) }
                rest = Regex("^of\\s+", RegexOption.IGNORE_CASE).replace(rest, "")
            }
        }

        // name vs note
        var text = rest.trim().trimStart(',', ' ')
        var tail = ""
        val commaIdx = firstSplit(text)
        if (commaIdx >= 0) {
            tail = text.substring(commaIdx).trimStart(',', ' ', '–', '-', '—').trim()
            text = text.substring(0, commaIdx)
        }
        val tm = TRAIL.find(text)
        if (tm != null && tm.range.first > 0) {
            val t = text.substring(tm.range.first).trim()
            text = text.substring(0, tm.range.first)
            tail = if (tail.isEmpty()) t else "$t, $tail"
        }
        var name = text.replace("*", "").trim().trim(',', ';', '.', '…', ' ')
        run {
            val ws = name.split(" ")
            var k = ws.size
            while (k > 1 && (ws[k - 1].lowercase() in PREP || ws[k - 1].lowercase() in CONNECT)) k--
            if (k < ws.size && ws.subList(k, ws.size).any { it.lowercase() in PREP }) {
                val moved = ws.subList(k, ws.size).joinToString(" ")
                name = ws.subList(0, k).joinToString(" ")
                tail = if (tail.isEmpty()) moved else "$moved, $tail"
            }
        }
        if (name.startsWith("(") && name.endsWith(")")) { notes += name; name = "" }
        if (name.isEmpty()) {
            // e.g. "2 cups" or "1 (8 oz)": fall back to leftover
            name = if (tail.isNotEmpty() && notes.isEmpty()) tail.also { tail = "" } else ""
        }
        val note = (notes + listOf(tail.replace("*", "").trim().trim('…', ' ', '.'))).filter { it.isNotBlank() }.joinToString(", ")
        return ParsedIngredient(raw = line, amount = amount, unit = unit, name = name, note = note)
    }

    /** Index of the first ", " / " – " / " - " separator outside parentheses, or -1. */
    private fun firstSplit(t: String): Int {
        var depth = 0
        for (i in t.indices) {
            val c = t[i]
            if (c == '(') depth++
            else if (c == ')') depth = maxOf(0, depth - 1)
            else if (depth == 0) {
                if (c == ',' ) return i
                if ((c == '–' || c == '—' || c == '-') && i > 0 && t[i - 1] == ' ' && i + 1 < t.length && t[i + 1] == ' ') return i
            }
        }
        return -1
    }
}
