package com.trydent.pantry.core.food

import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.PantryStatus
import com.trydent.pantry.model.Recipe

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

/** Matches recipe ingredient lines against the pantry. Pure Kotlin. */
object PantryMatch {
    private val DESCRIPTORS = setOf(
        "fresh", "freshly", "chopped", "minced", "diced", "sliced", "grated", "shredded", "large", "medium", "small", "extra",
        "organic", "canned", "boneless", "skinless", "finely", "coarsely", "roughly", "thinly", "ripe", "raw", "unsalted", "salted",
        "plain", "all", "purpose", "virgin", "lean", "good", "quality", "packed", "optional", "a", "an", "of", "the", "taste", "to",
        "whole", "big", "jumbo", "baby", "cooked", "frozen", "thawed", "softened", "melted", "peeled", "pitted", "seedless", "low",
        "sodium", "reduced", "fat", "free", "nonfat", "homemade", "store", "bought", "your", "favorite", "favourite", "about",
    )
    /** Words that may be extra on the recipe line without changing what the thing is. */
    private val HARMLESS = setOf("ground", "dried", "dry", "light", "dark", "golden", "flaked", "short")
    /** Words that change identity: a pantry "peanut butter" must not satisfy a recipe's "butter". */
    private val IDENTITY = setOf(
        "peanut", "almond", "cashew", "coconut", "cocoa", "apple", "cream", "sour", "sweet", "bell", "ice", "baking", "soy",
        "fish", "hot", "lemon", "lime", "orange", "cookie", "chocolate", "curry", "chili", "chile",
        "pumpkin", "corn", "rice", "nut", "sesame", "hazelnut", "pistachio", "walnut", "pecan", "maple", "cider",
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

    /** Normalised ingredient/pantry name used for matching ("2 cans Crushed Tomatoes" -> "crushed tomato"). */
    fun key(name: String): String {
        var base = name.replace('\u00A0', ' ').trim()
        if (base.isEmpty()) return ""
        val parsed = IngredientParser.parse(base)
        if (!parsed.isHeader && parsed.name.isNotBlank()) base = parsed.name
        base = base.lowercase().replace(Regex("\\([^)]*\\)"), " ").replace("&", " and ")
        // "garlic / 4 tsp": a second amount for the same thing
        base = base.replace(Regex("\\s*/\\s*\\d.*$"), "")
        // "butter or margarine", "salt, to taste": first alternative / first clause only
        base = base.substringBefore(" or ").substringBefore(",")
        val words = Regex("[\\p{L}']+").findAll(base).map { it.value.replace("'", "") }.filter { it.isNotEmpty() }
            .map { singular(it) }.toList()
        val kept = words.filter { it !in DESCRIPTORS }.ifEmpty { words }
        var s = kept.joinToString(" ")
        for ((re, to) in SYNONYMS) s = re.replace(s, to)
        // synonyms may reintroduce dropped words; "ground" sticks to spices only where listed
        return s.trim().replace(Regex("\\s+"), " ")
    }

    internal class Entry(val item: PantryItem, val key: String, val words: List<String>)

    /** Precomputed keys, to match many lines against one pantry cheaply. */
    class Index internal constructor(internal val entries: List<Entry>)

    private fun words(key: String) = key.split(' ').filter { it.isNotEmpty() }

    private fun nameMatches(pWords: List<String>, lWords: List<String>): Boolean {
        if (pWords.isEmpty() || lWords.isEmpty()) return false
        if (pWords == lWords) return true
        if (pWords.last() != lWords.last()) return false
        val ps = pWords.toSet(); val ls = lWords.toSet()
        return when {
            ps.containsAll(ls) -> (ps - ls).none { it in IDENTITY }   // pantry more specific than the line
            ls.containsAll(ps) -> (ls - ps).all { it in HARMLESS }    // line more specific than the pantry
            else -> false
        }
    }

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

    private fun entries(pantry: List<PantryItem>): List<Entry> =
        pantry.filter { !it.deleted }.map { Entry(it, key(it.name), words(key(it.name))) }.filter { it.key.isNotEmpty() }

    private fun matchIn(line: String, entries: List<Entry>): MatchResult {
        if (isHeaderLine(line)) return MatchResult(MatchStatus.HEADER)
        val k = key(line)
        if (k.isEmpty()) return MatchResult(MatchStatus.HEADER)
        val lw = words(k)
        val hits = entries.filter { nameMatches(it.words, lw) }
            .sortedWith(compareBy({ rank(it.item) }, { if (it.key == k) 0 else 1 }))
        val best = hits.firstOrNull()?.item
        if (best != null) {
            return when {
                best.staple -> MatchResult(MatchStatus.STAPLE, best)
                best.status == PantryStatus.IN_STOCK -> MatchResult(MatchStatus.HAVE, best)
                best.status == PantryStatus.LOW -> MatchResult(MatchStatus.LOW, best)
                else -> MatchResult(MatchStatus.MISSING, best)
            }
        }
        if (k in STAPLES || isSaltAndPepper(line)) return MatchResult(MatchStatus.STAPLE)
        return MatchResult(MatchStatus.MISSING)
    }

    private fun isSaltAndPepper(line: String) =
        Regex("(?i)\\bsalt\\b.*\\band\\b.*\\bpepper\\b|\\bsalt\\s*&\\s*pepper\\b").containsMatchIn(line)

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
