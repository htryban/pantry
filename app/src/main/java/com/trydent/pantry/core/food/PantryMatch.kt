package com.trydent.pantry.core.food

import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.PantryStatus
import com.trydent.pantry.model.Recipe
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

enum class MatchStatus { HAVE, LOW, MISSING, STAPLE, HEADER }

data class MatchResult(val status: MatchStatus, val item: PantryItem? = null) {
    /** True when the ingredient needs no shopping (have, staple; low counts as have). */
    val covered get() = status == MatchStatus.HAVE || status == MatchStatus.STAPLE || status == MatchStatus.LOW
}

/** [have] counts HAVE + STAPLE, [low] is separate (still usable), [total] excludes header lines. */
data class RecipeMatch(
    val have: Int,
    val low: Int,
    val missing: Int,
    val total: Int,
    val missingIndices: List<Int>,
    val lowIndices: List<Int>,
)

/**
 * Matches recipe ingredient lines against the pantry. Pure Kotlin.
 *
 * [key] is the product's identity (used to merge pantry and grocery entries) and stays strict. Matching is
 * looser: see [MatchRules] for wording and [Typo] for spelling.
 */
object PantryMatch {
    private val DESCRIPTORS = setOf(
        "fresh", "freshly", "chopped", "minced", "diced", "sliced", "grated", "shredded", "large", "medium", "small", "extra",
        "organic", "canned", "boneless", "skinless", "finely", "coarsely", "roughly", "thinly", "ripe", "raw", "unsalted", "salted",
        "plain", "all", "purpose", "virgin", "lean", "good", "quality", "packed", "optional", "a", "an", "of", "the", "taste", "to",
        "whole", "big", "jumbo", "baby", "cooked", "uncooked", "frozen", "thawed", "softened", "melted", "peeled", "pitted", "seedless", "low",
        "sodium", "reduced", "fat", "free", "nonfat", "homemade", "store", "bought", "your", "favorite", "favourite", "about",
    )
    /** Words that may be extra on the recipe line without changing what the thing is. */
    private val HARMLESS = setOf("ground", "dried", "dry", "light", "dark", "golden", "flaked", "short")
    /** Words that change identity: a pantry "peanut butter" must not satisfy a recipe's "butter". */
    private val IDENTITY = setOf(
        "peanut", "almond", "cashew", "coconut", "cocoa", "apple", "cream", "sour", "sweet", "bell", "ice", "baking", "soy",
        "fish", "hot", "lemon", "lime", "orange", "cookie", "chocolate", "curry", "chili", "chile",
        "pumpkin", "corn", "rice", "nut", "sesame", "hazelnut", "pistachio", "walnut", "pecan", "maple", "cider",
        "honey", "fried", "pickled",
    )
    private val STAPLES = setOf("salt", "pepper", "water", "ice")

    private val SYNONYMS: List<Pair<Regex, String>> = listOf(
        "freshly ground black pepper" to "pepper", "ground black pepper" to "pepper", "cracked black pepper" to "pepper",
        "ground white pepper" to "white pepper", "black pepper" to "pepper", "ground pepper" to "pepper",
        "peppercorn" to "pepper", "cracked pepper" to "pepper",
        "kosher salt" to "salt", "sea salt" to "salt", "table salt" to "salt", "flaky salt" to "salt", "coarse salt" to "salt",
        "fine salt" to "salt", "himalayan salt" to "salt", "flaky sea salt" to "salt", "iodized salt" to "salt",
        "scallion" to "green onion", "spring onion" to "green onion", "green onion" to "green onion",
        "coriander leaf" to "cilantro",         "garbanzo bean" to "chickpea", "garbanzo" to "chickpea", "chick pea" to "chickpea",
        "confectioner sugar" to "powdered sugar", "confectioners sugar" to "powdered sugar", "icing sugar" to "powdered sugar",
        "caster sugar" to "sugar", "granulated sugar" to "sugar", "white sugar" to "sugar",
        "bicarbonate of soda" to "baking soda", "bicarb" to "baking soda", "capsicum" to "bell pepper",
        "aubergine" to "eggplant", "courgette" to "zucchini", "rocket" to "arugula", "coriander seed" to "coriander seed",
        "double cream" to "heavy cream", "whipping cream" to "heavy cream", "heavy whipping cream" to "heavy cream",
        "plain flour" to "flour", "all purpose flour" to "flour", "ap flour" to "flour",
        "extra virgin olive oil" to "olive oil", "evoo" to "olive oil",
        "minced beef" to "ground beef", "mince" to "ground beef",
        "prawn" to "shrimp", "cornstarch" to "corn starch", "cornflour" to "corn starch",
    ).map { (from, to) -> Regex("(?<![a-z])${Regex.escape(from)}(?![a-z])") to to }
        // Longest phrase first so "ground black pepper" wins over "black pepper".
        .sortedByDescending { it.first.pattern.length }

    private val IRREGULAR = mapOf(
        "leaves" to "leaf", "loaves" to "loaf", "halves" to "half", "knives" to "knife", "cherries" to "cherry",
        "berries" to "berry", "anchovies" to "anchovy", "tomatoes" to "tomato", "potatoes" to "potato", "mangoes" to "mango",
        "radishes" to "radish", "peaches" to "peach", "dishes" to "dish", "hummus" to "hummus", "molasses" to "molasses",
        "asparagus" to "asparagus", "couscous" to "couscous", "swiss" to "swiss", "lentils" to "lentil", "oats" to "oat",
        "greens" to "green", "olives" to "olive", "chives" to "chive", "cloves" to "clove", "dates" to "date",
    )

    private fun singular(w: String): String {
        IRREGULAR[w]?.let { return it }
        return when {
            w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 4 && (w.endsWith("ches") || w.endsWith("shes") || w.endsWith("xes") || w.endsWith("oes")) -> w.dropLast(2)
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is") -> w.dropLast(1)
            else -> w
        }
    }

    private val PARENTHESES = Regex("\\([^)]*\\)")
    private val SECOND_AMOUNT = Regex("\\s+/\\s*\\d.*$")
    private val OR = Regex("\\s+(?:and\\s*/\\s*or|or|/)\\s+")
    private val WORD = Regex("[\\p{L}']+")
    private val SPACES = Regex("\\s+")
    private val MARKS = Regex("\\p{Mn}+")
    private const val COLOUR = "(?:red|yellow|green|orange|white|brown)"
    /** "red, yellow or green": the parser would otherwise stop at the first comma. */
    private val COLOUR_LIST = Regex("(?i)\\b($COLOUR)\\s*,\\s*(?=(?:or\\s+)?$COLOUR\\b)")

    private val COLOURS = setOf("red", "green", "yellow", "orange", "white", "brown", "black", "purple", "golden", "gold")
    private val STATES = setOf("fresh", "frozen", "dried", "canned", "cooked", "uncooked")
    private val BROTHS = setOf("chicken", "beef", "vegetable", "veggie", "turkey", "fish", "bone", "pork")
    private val CITRUS = setOf("lemon", "lime", "orange")
    /** Words that, alone before "or", borrow the noun after it: "white or brown rice". */
    private val KINDS: Map<String, Set<String>> = mapOf(
        "rice" to setOf("long", "short", "grain", "basmati", "jasmine", "wild", "arborio"),
        "broth" to BROTHS, "stock" to BROTHS,
        "oil" to setOf("olive", "vegetable", "canola", "coconut", "avocado", "sesame", "peanut", "sunflower", "corn", "grapeseed", "neutral"),
        "juice" to CITRUS, "zest" to CITRUS,
        "onion" to setOf("sweet"), "potato" to setOf("sweet", "russet", "yukon"),
        "milk" to setOf("whole", "skim", "almond", "oat", "soy"),
        "sugar" to setOf("light", "dark"),
        "vinegar" to setOf("apple", "cider", "wine", "rice", "balsamic", "sherry"),
        "tortilla" to setOf("corn", "flour"),
        "cheese" to setOf("cheddar", "parmesan", "mozzarella", "feta", "swiss", "goat", "gruyere", "pecorino", "romano", "jack", "asiago"),
    )

    private fun deaccent(s: String) = MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "")

    private fun synonyms(words: String): String {
        var s = words
        for ((re, to) in SYNONYMS) s = re.replace(s, to)
        return s.trim().replace(SPACES, " ")
    }

    /** The singular words of each alternative named by [name] ("butter or margarine" has two). */
    private fun alternatives(name: String): List<List<String>> {
        var base = name.replace('\u00A0', ' ').trim()
        if (base.isEmpty()) return emptyList()
        base = COLOUR_LIST.replace(base, "$1 or ")
        val parsed = IngredientParser.parse(base)
        if (!parsed.isHeader && parsed.name.isNotBlank()) base = parsed.name
        base = deaccent(base.lowercase().replace('\u2019', '\'')).replace(PARENTHESES, " ").replace("&", " and ")
        // "garlic / 4 tsp": a second amount for the same thing
        base = base.replace(SECOND_AMOUNT, "")
        // "salt, to taste": first clause only
        val alts = base.substringBefore(",").split(OR).map { part ->
            WORD.findAll(part).map { it.value.replace("'", "") }.filter { it.isNotEmpty() }.map { singular(it) }.toList()
        }.filter { it.isNotEmpty() }
        if (alts.size < 2) return alts
        // "chicken thighs or breasts": both are chicken
        val bare = alts.last().singleOrNull()
        val last = if ((bare == "breast" || bare == "thigh") && "chicken" in alts.first()) listOf("chicken", bare) else alts.last()
        return alts.dropLast(1).map { borrowNoun(it, last) } + listOf(last)
    }

    private fun borrowNoun(first: List<String>, last: List<String>): List<String> {
        val noun = last.last()
        if (last.size < 2) return first
        val kinds = KINDS[noun].orEmpty()
        val modifiers = first.filter { it !in STATES }
        if (!first.all { it in COLOURS || it in STATES || it in kinds }) return first
        val before = last[last.size - 2]
        val colour = modifiers.all { it in COLOURS }
        val compound = (before == "bell" && noun == "pepper") || (before == "wine" && noun == "vinegar" && colour)
        return first + if (compound) listOf(before, noun) else listOf(noun)
    }

    private fun keyOf(words: List<String>): String {
        val kept = words.filter { it !in DESCRIPTORS }.ifEmpty { words }
        return synonyms(kept.joinToString(" "))
    }

    /** Normalised ingredient/pantry name ("2 cans Crushed Tomatoes" -> "crushed tomato"). */
    fun key(name: String): String = alternatives(name).firstOrNull()?.let { keyOf(it) }.orEmpty()

    private fun canonical(words: List<String>) = MatchRules.canonical(words, DESCRIPTORS, ::synonyms)

    internal class Entry(val item: PantryItem, val key: String, val words: List<String>)

    /** Precomputed keys, to match many lines against one pantry cheaply. */
    class Index internal constructor(internal val entries: List<Entry>)

    /** A recipe line ready to match: each alternative it accepts. Empty for headers and blank lines. */
    private class Line(val key: String, val alternatives: List<List<String>>)

    private const val CACHE_LIMIT = 5000
    private val lines = ConcurrentHashMap<String, Line>()

    private fun parseLine(line: String): Line {
        lines[line]?.let { return it }
        val alts = if (isHeaderLine(line)) emptyList() else alternatives(line)
        val parsed = Line(alts.firstOrNull()?.let { keyOf(it) }.orEmpty(), alts.map { canonical(it) }.filter { it.isNotEmpty() })
        if (lines.size >= CACHE_LIMIT) lines.clear()
        lines[line] = parsed
        return parsed
    }

    private fun nameMatches(pWords: List<String>, lineWords: List<String>): Boolean {
        if (pWords.isEmpty() || lineWords.isEmpty()) return false
        val ph = pWords.last(); val lh = lineWords.last()
        if (ph != lh && !Typo.alike(ph, lh)) return false
        // a word neither side can spell: "gochujang" and "gochujnag"
        val lWords = lineWords.map { w -> if (w in pWords) w else pWords.singleOrNull { Typo.alike(it, w) } ?: w }
        if (pWords == lWords) return true
        if (ph != lWords.last()) return false
        val ps = pWords.toSet(); val ls = lWords.toSet()
        return when {
            ps.containsAll(ls) -> (ps - ls).none { it in IDENTITY }   // pantry more specific than the line
            ls.containsAll(ps) -> (ls - ps).all { it in HARMLESS }    // line more specific than the pantry
            else -> false
        }
    }

    private fun satisfies(pantry: List<String>, line: List<String>): Boolean =
        nameMatches(pantry, line) ||
            MatchRules.madeFrom(line)?.let { nameMatches(pantry, it) } == true ||
            (MatchRules.isAnyPasta(line) && MatchRules.isShape(pantry)) ||
            (MatchRules.isShape(line) && pantry == listOf("pasta")) ||
            (MatchRules.isPlainChicken(line) && MatchRules.isChickenCut(pantry, IDENTITY))

    private fun rank(i: PantryItem) = when {
        i.staple -> 0
        i.status == PantryStatus.IN_STOCK -> 1
        i.status == PantryStatus.LOW -> 2
        else -> 3
    }

    private fun isHeaderLine(line: String): Boolean =
        line.isBlank() || IngredientParser.parse(line).isHeader

    fun match(line: String, pantry: List<PantryItem>): MatchResult = matchIn(line, entries(pantry))

    /** [match] for each line, building the pantry index once. */
    fun matchAll(lines: List<String>, pantry: List<PantryItem>): List<MatchResult> =
        entries(pantry).let { e -> lines.map { matchIn(it, e) } }

    private fun entries(pantry: List<PantryItem>): List<Entry> = pantry.filter { !it.deleted }.mapNotNull { item ->
        val words = alternatives(item.name).firstOrNull() ?: return@mapNotNull null
        Entry(item, keyOf(words), canonical(words))
    }

    private fun matchIn(line: String, entries: List<Entry>): MatchResult {
        val parsed = parseLine(line)
        if (parsed.alternatives.isEmpty()) return MatchResult(MatchStatus.HEADER)
        val hits = parsed.alternatives.map { alt -> entries.filter { satisfies(it.words, alt) } }
        // what is on hand, then the alternative named first, then the closest wording
        val best = hits.flatMapIndexed { i, found -> found.map { i to it } }
            .minWithOrNull(
                compareBy<Pair<Int, Entry>>(
                    { rank(it.second.item) }, { it.first }, { if (it.second.key == parsed.key) 0 else 1 },
                    { if (it.second.words == parsed.alternatives[it.first]) 0 else 1 },
                ),
            )?.second?.item
        // an alternative that needs no pantry entry ("broth or water") beats one that has run out
        val staple = parsed.alternatives.indices.any { hits[it].isEmpty() && parsed.alternatives[it].joinToString(" ") in STAPLES }
        if (best != null && !(staple && rank(best) == 3)) {
            return when {
                best.staple -> MatchResult(MatchStatus.STAPLE, best)
                best.status == PantryStatus.IN_STOCK -> MatchResult(MatchStatus.HAVE, best)
                best.status == PantryStatus.LOW -> MatchResult(MatchStatus.LOW, best)
                else -> MatchResult(MatchStatus.MISSING, best)
            }
        }
        if (staple || isSaltAndPepper(line)) return MatchResult(MatchStatus.STAPLE)
        return MatchResult(MatchStatus.MISSING)
    }

    private val SALT_AND_PEPPER = Regex("(?i)\\bsalt\\b.*\\band\\b.*\\bpepper\\b|\\bsalt\\s*&\\s*pepper\\b")

    private fun isSaltAndPepper(line: String) = SALT_AND_PEPPER.containsMatchIn(line)

    fun summary(recipe: Recipe, pantry: List<PantryItem>): RecipeMatch = summarize(recipe, entries(pantry))

    /** For lists of recipes: build the index once with [index]. */
    fun index(pantry: List<PantryItem>): Index = Index(entries(pantry))

    fun summary(recipe: Recipe, index: Index): RecipeMatch = summarize(recipe, index.entries)

    private fun summarize(recipe: Recipe, entries: List<Entry>): RecipeMatch {
        var have = 0; var total = 0
        val missing = ArrayList<Int>(); val low = ArrayList<Int>()
        recipe.ingredients.forEachIndexed { i, line ->
            when (matchIn(line, entries).status) {
                MatchStatus.HEADER -> return@forEachIndexed
                MatchStatus.HAVE, MatchStatus.STAPLE -> have++
                MatchStatus.LOW -> low.add(i)
                MatchStatus.MISSING -> missing.add(i)
            }
            total++
        }
        return RecipeMatch(have, low.size, missing.size, total, missing, low)
    }
}
