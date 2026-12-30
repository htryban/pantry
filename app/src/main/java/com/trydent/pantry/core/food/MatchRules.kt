package com.trydent.pantry.core.food

/**
 * The looser rules used only to compare a recipe line with a pantry item. None of this is applied to
 * [PantryMatch.key], which also decides whether two pantry or grocery entries are the same product.
 * All input words are lowercase and singular, as [PantryMatch] produces them.
 */
internal object MatchRules {
    private fun phrase(from: String) = Regex("(?<![a-z])${Regex.escape(from)}(?![a-z])")

    private val SYNONYMS: List<Triple<String, Regex, String>> = listOf(
        "crushed red pepper flake" to "red pepper flake", "red chili flake" to "red pepper flake",
        "chili pepper flake" to "red pepper flake", "chili flake" to "red pepper flake", "crushed red pepper" to "red pepper flake",
        "broth" to "stock", "mayo" to "mayonnaise", "bbq" to "barbecue", "catsup" to "ketchup",
        "hamburger meat" to "ground beef", "beef ground beef" to "ground beef", "pork ground beef" to "ground pork",
        "chicken ground beef" to "ground chicken", "turkey ground beef" to "ground turkey", "lamb ground beef" to "ground lamb",
        "parmigiano reggiano" to "parmesan", "parmigiano" to "parmesan", "pecorino romano" to "pecorino",
        "bow tie" to "farfalle", "bowtie" to "farfalle", "angel hair" to "capellini",
        "sweetcorn" to "corn", "gherkin" to "pickle",
        "pasta cooking water" to "water", "pasta water" to "water", "cooking water" to "water", "hot water" to "water",
        "boiling water" to "water", "iced water" to "water", "ice water" to "water",
        "bone in" to "", "and tender stem" to "", "and stem" to "",
    ).sortedByDescending { it.first.length }.map { (from, to) -> Triple(from, phrase(from), to) }

    /** Words that never change what an ingredient is. */
    private val DROP = setOf(
        "cubed", "torn", "crumbled", "julienned", "warm", "warmed", "chilled", "uncooked", "halved", "quartered",
        "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "inch", "cm", "about", "other", "shaved", "serve", "mashed", "very",
    )

    /** Shapes, containers and measures: dropped when something else is left to name the food. */
    private val CUTS = setOf(
        "wedge", "slice", "piece", "floret", "sprig", "strip", "shaving", "chunk", "cube", "head", "bunch", "handful",
        "pinch", "dash", "knob", "can", "jar", "bag", "box", "bottle", "package", "packet", "cup", "tbsp", "tsp",
        "pound", "lb", "ounce", "oz", "block", "matchstick", "squeeze", "splash", "drizzle", "sprinkle",
    )

    /** "leaf" adds nothing to these. Not bay, curry, lime, grape or banana leaves, which are different foods. */
    private val LEAFY = setOf(
        "cilantro", "basil", "spinach", "parsley", "mint", "sage", "thyme", "rosemary", "oregano", "dill", "tarragon",
        "marjoram", "kale", "lettuce", "arugula", "chard", "cabbage", "watercress", "sorrel", "chervil",
    )

    private val CHEESES = setOf(
        "parmesan", "mozzarella", "cheddar", "feta", "ricotta", "gouda", "gruyere", "provolone", "pecorino", "romano",
        "asiago", "havarti", "brie", "camembert", "mascarpone", "halloumi", "paneer", "cotija", "manchego", "muenster",
        "emmental", "fontina", "gorgonzola", "stilton", "roquefort", "velveeta", "colby", "burrata", "jack", "taleggio",
    )
    private val CHEESE_GRADES = setOf("sharp", "mild", "aged", "mature", "white", "part", "skim", "monterey")

    private val ONIONS = setOf("red", "yellow", "white", "sweet", "brown", "vidalia", "spanish")
    private val BELLS = setOf("red", "green", "yellow", "orange")
    private val POTATOES = setOf("yukon", "gold", "golden", "russet", "red", "yellow", "white", "new", "idaho", "baking", "fingerling")
    private val PEAS = setOf("sweet", "petite", "green", "garden")

    private val SHAPES = setOf(
        "spaghetti", "penne", "rigatoni", "fusilli", "farfalle", "linguine", "fettuccine", "macaroni", "orecchiette",
        "campanelle", "cavatappi", "rotini", "tagliatelle", "pappardelle", "bucatini", "capellini", "pastashell", "orzo",
        "lasagna", "lasagne", "gemelli", "ziti", "paccheri", "ditalini", "conchiglie", "cavatelli", "fregola", "casarecce",
    )
    private val PASTA_FILLER = setOf("short", "long", "cut", "dry", "dried", "any", "shape", "shaped", "tube", "wheat")

    private val CITRUS = setOf("lemon", "lime", "orange")
    private val CITRUS_PARTS = setOf("juice", "zest", "peel", "rind")

    private val CHICKEN_CUTS = setOf("breast", "thigh", "drumstick", "leg", "wing", "tender", "tenderloin")

    /** The form of [words] that both sides are compared in. */
    fun canonical(words: List<String>, descriptors: Set<String>, synonyms: (String) -> String): List<String> {
        var s = synonyms(words.joinToString(" ") { Typo.correct(it) })
        for ((from, re, to) in SYNONYMS) if (from in s) s = re.replace(s, to)
        var w = s.split(' ').filter { it.isNotEmpty() }
        w = w.filterIndexed { i, x ->
            x !in descriptors && x !in DROP && !(x == "cold" && w.getOrNull(i + 1).let { it != "brew" && it != "cut" })
        }.ifEmpty { w }
        w = dropForms(w)
        w = compounds(w)
        w = varieties(w)
        return cheese(citrus(pasta(w)))
    }

    private fun dropForms(words: List<String>): List<String> {
        var w = words
        if ("garlic" in w) w = w.filter { it != "crushed" && it != "clove" }.ifEmpty { w }
        if (w.any { it == "celery" || it == "lemongrass" || it == "rhubarb" }) {
            w = w.filter { it != "stalk" && it != "rib" && it != "stick" }.ifEmpty { w }
        }
        // "avocado halves", but not "half and half"
        if ("half" in w && "and" !in w) w = w.filter { it != "half" }.ifEmpty { w }
        if ("corn" in w) w = w.filter { it != "ear" }
        w = w.filterIndexed { i, x -> !(x == "leaf" && i > 0 && w[i - 1] in LEAFY) }
        // a "stock cube" is not stock
        val kept = w.filterIndexed { i, x -> x !in CUTS || (x == "pound" && w.getOrNull(i + 1) == "cake") || (x == "cube" && i > 0 && (w[i - 1] == "stock" || w[i - 1] == "bouillon")) }
        return kept.ifEmpty { w }
    }

    /** Two words that name a different food from their last word become one word. */
    private fun compounds(words: List<String>): List<String> {
        var s = words.joinToString(" ")
        for ((from, to) in COMPOUNDS) if (from in s) s = s.replace(from, to)
        return s.split(' ')
    }

    private val COMPOUNDS = listOf(
        "green onion" to "greenonion", "sweet potato" to "sweetpotato", "pasta shell" to "pastashell", "shell pasta" to "pastashell",
    )

    private fun varieties(words: List<String>): List<String> {
        val drop = when (words.lastOrNull()) {
            "onion" -> ONIONS
            "potato" -> POTATOES
            "pea" -> PEAS
            "yogurt" -> setOf("greek", "natural")
            "avocado" -> setOf("hass")
            // brown, wild, short grain and arborio cook differently
            "rice" -> if ("short" in words) setOf("white") else setOf("white", "long", "medium", "grain", "jasmine", "basmati", "instant", "minute", "steamed")
            "tomato" -> setOf("roma", "plum", "heirloom", "beefsteak", "vine")
            "cucumber" -> setOf("english", "persian", "hothouse", "kirby")
            "egg" -> setOf("hard", "soft", "boiled", "poached", "scrambled", "beaten")
            "pepper" -> if ("bell" in words) BELLS else return words
            else -> return words
        }
        return words.filter { it !in drop }
    }

    private fun pasta(words: List<String>): List<String> =
        if (words.lastOrNull() == "pasta" && words.any { it in SHAPES }) words.dropLast(1) else words

    /** "juice of 1 lemon" and "lemon juice" become the same words. */
    private fun citrus(words: List<String>): List<String> {
        val fruit = words.filter { it in CITRUS }.distinct().singleOrNull() ?: return words
        val parts = words.filter { it in CITRUS_PARTS }.distinct()
        if (parts.isEmpty() || words.any { it != fruit && it !in CITRUS_PARTS && it != "from" && it != "and" }) return words
        return listOf(fruit) + parts
    }

    private fun cheese(words: List<String>): List<String> {
        var w = words
        if (w.lastOrNull() in CHEESES) w = w + "cheese"
        if (w.size < 3 && w.firstOrNull() !in CHEESE_GRADES) return w
        if (w.lastOrNull() != "cheese" || w.getOrNull(w.size - 2) !in CHEESES) return w
        return w.filter { it !in CHEESE_GRADES }
    }

    /** What else on hand would do for a recipe asking for [words]: eggs for yolks, a lemon for its juice. */
    fun madeFrom(words: List<String>): List<String>? {
        if (words.size >= 2 && words.first() == "egg" && words.drop(1).all { it == "yolk" || it == "white" || it == "and" }) {
            return listOf("egg")
        }
        val fruit = words.firstOrNull() ?: return null
        if (fruit !in CITRUS || words.size < 2 || words.drop(1).any { it !in CITRUS_PARTS }) return null
        // an orange gives zest; a recipe's orange juice is usually more than you would squeeze
        if (fruit == "orange" && "juice" in words) return null
        return listOf(fruit)
    }

    /** True for "pasta", "short cut pasta" and the like, which any shape satisfies. */
    fun isAnyPasta(words: List<String>) = words.filter { it !in PASTA_FILLER } == listOf("pasta")

    fun isShape(words: List<String>) = words.lastOrNull() in SHAPES

    fun isPlainChicken(words: List<String>) = words.filter { it != "meat" && it != "bone" } == listOf("chicken")

    /** Chicken breasts, thighs and so on: cuts that serve for a recipe's "chicken". */
    fun isChickenCut(words: List<String>, identity: Set<String>) =
        "chicken" in words && words.last() in CHICKEN_CUTS && words.none { it in identity }
}
