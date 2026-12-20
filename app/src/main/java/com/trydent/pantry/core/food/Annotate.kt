package com.trydent.pantry.core.food

internal object AnnotatorImpl {
    private class Tok(val text: String, val start: Int, val end: Int) { val low = text.lowercase() }

    private val TOKEN = Regex("\\p{L}+")

    /** Words that describe an ingredient but are not what a step calls it. */
    val STOP = setOf(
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
    )
    private val MOD_LEAD = setOf("white", "red", "green", "yellow", "brown", "black", "kosher", "sea", "table", "ground", "all", "baking", "golden", "orange", "purple")
    private val BAD_HEAD = setOf("powder", "flakes", "seasoning", "mix", "sauce", "spice", "spices", "extract", "zest", "juice", "leaves", "seeds", "paste")
    private val MODIFIER_TAIL = setOf(
        "powder", "flakes", "juice", "zest", "oil", "seasoning", "extract", "paste", "sauce", "salt", "pepper", "vinegar",
        "syrup", "sugar", "seeds", "seed", "starch", "flour", "spice", "spices", "mix", "wine", "stock", "broth",
        "butter", "milk", "cream", "cheese", "beans", "bean", "leaves", "leaf",
    )
    private val HALF = "halfxandxhalf"

    private class Variant(val toks: List<String>, val strong: Boolean, val ing: Int) {
        val key = toks.joinToString(" ") { stem(it) }
    }

    fun stem(w: String): String = when {
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 4 && w.endsWith("oes") -> w.dropLast(2)
        w.length > 4 && w.endsWith("ches") || w.length > 4 && w.endsWith("shes") || w.length > 4 && w.endsWith("sses") || w.length > 4 && w.endsWith("xes") -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") -> w.dropLast(1)
        else -> w
    }

    private fun forms(w: String): Set<String> {
        val s = HashSet<String>()
        s += w
        if (w.length > 3) {
            if (w.endsWith("s")) s += w.dropLast(1)
            if (w.endsWith("es")) s += w.dropLast(2)
            if (w.endsWith("ies")) s += w.dropLast(3) + "y"
            if (w.endsWith("ves")) { s += w.dropLast(3) + "f"; s += w.dropLast(3) + "fe" }
            if (w.endsWith("oes")) s += w.dropLast(2)
        }
        return s
    }

    private fun same(a: String, b: String) = a == b || forms(a).any { it in forms(b) }

    private fun tokens(s: String) = TOKEN.findAll(s).map { Tok(it.value, it.range.first, it.range.last + 1) }.toList()

    private fun variantsFor(name: String, idx: Int): List<Variant> {
        var n = name.lowercase().replace(Regex("\\([^)]*\\)"), " ").replace(Regex("half[ -]and[ -]half"), HALF)
        val orParts = n.split(Regex("\\s+or\\s+|\\s*/\\s*")).map { it.trim() }.toMutableList()
        if (orParts.size == 2) {
            // "chicken or vegetable broth" -> "chicken broth", "vegetable broth"
            val a0 = TOKEN.findAll(orParts[0]).map { it.value }.toList()
            val a1 = TOKEN.findAll(orParts[1]).map { it.value }.toList()
            if (a0.size == 1 && a1.size >= 2 && !orParts[1].contains(HALF)) orParts[0] = a0[0] + " " + a1.last()
        }
        val alts = orParts.flatMap { it.split(Regex("\\s+and\\s+|,|;")) }
        val out = mutableListOf<Variant>()
        for (alt in alts) {
            val toks = TOKEN.findAll(alt).map { it.value }.toList()
            if (toks == listOf(HALF) || toks.contains(HALF)) { out += Variant(listOf("half", "and", "half"), true, idx); continue }
            var kept = toks.filter { it !in STOP }
            if (kept.isEmpty()) kept = toks.filter { it !in setOf("of", "the", "a", "an", "to", "or", "and") }
            if (kept.isEmpty()) continue
            out += Variant(kept, true, idx)
            if (kept.size > 1) {
                for (k in 1 until kept.size) {
                    val suf = kept.subList(k, kept.size)
                    if (suf.size == 1 && suf[0] in BAD_HEAD) continue
                    out += Variant(suf, false, idx)
                }
                if (kept[1] !in MODIFIER_TAIL && kept[0] !in MOD_LEAD && kept[0] !in BAD_HEAD) out += Variant(listOf(kept[0]), false, idx)
            }
        }
        return out
    }

    private val QTY_WORDS = "(?:\\d+(?:\\.\\d+)?(?:\\s+\\d+/\\d+)?|\\d+/\\d+|\\d*\\s?[½¼¾⅓⅔⅛⅜⅝⅞]|one|two|three|four|five|six|seven|eight|nine|ten|half|quarter|third|a half|a quarter|a third|" +
        "a couple|a few|couple|few|some|a little|a bit|a splash|a drizzle|a dash|a pinch|a handful|a dollop|a sprinkle|a knob|another|an additional|additional|extra|more)"
    private val QTY_UNITS = "(?:cups?|c|tbsps?|tablespoons?|tsps?|teaspoons?|ml|l|g|kg|oz|ounces?|lbs?|pounds?|cloves?|cans?|sticks?|pinch(?:es)?|dash(?:es)?|splash(?:es)?|handfuls?|slices?|sprigs?|pieces?|bunch(?:es)?|quarts?|pints?|gallons?|liters?|litres?)"
    private val QTY = Regex(
        "(?:^|[\\s(\\-–])(?:(?:about|approximately|roughly|just|only)\\s+)?$QTY_WORDS(?:[\\s-]+$QTY_UNITS)?(?:\\s+of)?\\s+(?:of\\s+)?$",
        RegexOption.IGNORE_CASE,
    )
    private val DET = Regex(
        "(?i)(?:^|\\s)((?:all of the|all the|all of|all|the remaining|the rest of the|rest of the|remaining|the reserved|reserved|your|the)\\s+)$",
    )

    private class Cand(val ing: Int, val a: Int, val b: Int, val len: Int, val strong: Boolean)

    fun annotate(steps: List<String>, ingredients: List<ParsedIngredient>): List<List<StepMention>> {
        val variants = ingredients.flatMapIndexed { i, p -> if (p.isHeader || p.name.isBlank()) emptyList() else variantsFor(p.name, i) }
        // partial variants are valid only when no other ingredient owns the same words
        val owners = HashMap<String, MutableSet<Int>>()
        for (v in variants) owners.getOrPut(v.key) { mutableSetOf() } += v.ing
        val strongKeys = HashMap<String, MutableSet<Int>>()
        for (v in variants) if (v.strong) strongKeys.getOrPut(v.key) { mutableSetOf() } += v.ing
        val valid = variants.filter { v ->
            if (v.strong) true
            else owners[v.key]!!.size == 1 && (strongKeys[v.key]?.all { it == v.ing } ?: true)
        }.distinctBy { Triple(it.key, it.ing, it.strong) }

        val headerStep = steps.map { Headers.name(it) != null && it.trim().length <= 60 }
        val perStep = steps.mapIndexed { si, s ->
            if (headerStep[si]) emptyList() else findCands(s, valid)
        }
        val stepCount = HashMap<Int, Int>()
        for (cs in perStep) for (i in cs.map { it.first.ing }.toSet()) stepCount[i] = (stepCount[i] ?: 0) + 1

        return steps.mapIndexed { si, s ->
            perStep[si].map { (c, startIdx) ->
                var start = startIdx
                var all = false
                DET.find(s.substring(0, start))?.let { m ->
                    start = m.groups[1]!!.range.first
                    val d = m.groups[1]!!.value.lowercase()
                    all = d.startsWith("all") || d.contains("remaining") || d.contains("rest of")
                }
                val prefix = s.substring(0, start)
                val explicit = QTY.containsMatchIn(prefix) && !all
                val full = if (explicit) false else all || stepCount[c.ing] == 1
                StepMention(c.ing, start, c.endChar, full)
            }.sortedBy { it.start }
        }
    }

    private class Found(val ing: Int, val endChar: Int)

    private fun findCands(s: String, vars: List<Variant>): List<Pair<Found, Int>> {
        val toks = tokens(s)
        val cands = mutableListOf<Cand>()
        for (v in vars) {
            val n = v.toks.size
            for (i in 0..toks.size - n) {
                var ok = true
                for (j in 0 until n) {
                    if (!same(toks[i + j].low, v.toks[j])) { ok = false; break }
                    if (j > 0) {
                        val gap = s.substring(toks[i + j - 1].end, toks[i + j].start)
                        if (gap.isNotBlank() && gap.trim() != "-") { ok = false; break }
                    }
                }
                if (ok) cands += Cand(v.ing, i, i + n - 1, n, v.strong)
            }
        }
        cands.sortWith(compareByDescending<Cand> { it.len }.thenByDescending { it.strong }.thenBy { it.ing }.thenBy { it.a })
        val used = BooleanArray(toks.size)
        val res = mutableListOf<Pair<Found, Int>>()
        for (c in cands) {
            if ((c.a..c.b).any { used[it] }) continue
            for (k in c.a..c.b) used[k] = true
            res += Found(c.ing, toks[c.b].end) to toks[c.a].start
        }
        return res.sortedBy { it.second }
    }
}
