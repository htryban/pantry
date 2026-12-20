package com.trydent.pantry.core.food

internal object GroceryImpl {
    private val DROP = AnnotatorImpl.STOP - setOf("ground", "dry", "dried", "sweet", "plain", "whole")

    fun key(name: String): String {
        val n = name.lowercase().replace(Regex("\\([^)]*\\)"), " ")
        val toks = Regex("\\p{L}+").findAll(n).map { it.value }.filter { it !in DROP && it !in setOf("of", "the", "and", "or") }.toList()
        if (toks.isEmpty()) return n.trim()
        return toks.dropLast(1).joinToString(" ").let { if (it.isEmpty()) "" else "$it " } + AnnotatorImpl.stem(toks.last())
    }

    private class Group(val key: String, val dimKey: String) {
        val items = mutableListOf<ParsedIngredient>()
    }

    fun merge(items: List<ParsedIngredient>): List<ParsedIngredient> {
        val groups = mutableListOf<Group>()
        val noAmount = mutableListOf<ParsedIngredient>()
        val usable = items.filter { !it.isHeader && it.name.isNotBlank() }
        for (it in usable) {
            if (it.amount == null) { noAmount += it; continue }
            val k = key(it.name)
            val dim = when (it.unit?.dimension) {
                null -> "none"
                Dimension.VOLUME -> "volume"
                Dimension.MASS -> "mass"
                else -> "unit:" + it.unit.id
            }
            val g = groups.firstOrNull { g -> g.key == k && g.dimKey == dim } ?: Group(k, dim).also { groups += it }
            g.items += it
        }
        val out = mutableListOf<Pair<Int, ParsedIngredient>>()
        // keep first-appearance order across amounts and amountless lines
        fun pos(p: ParsedIngredient) = usable.indexOf(p)
        for (g in groups) out += pos(g.items.first()) to mergeGroup(g)
        val have = groups.map { it.key }.toSet()
        val seen = mutableSetOf<String>()
        for (n in noAmount) {
            val k = key(n.name)
            if (k in have || !seen.add(k)) continue
            out += pos(n) to n
        }
        return out.sortedBy { it.first }.map { it.second }
    }

    private fun mergeGroup(g: Group): ParsedIngredient {
        val first = g.items.first()
        if (g.items.size == 1) return first
        val dim = first.unit?.dimension
        val total = g.items.fold(Amount(0.0, 0.0)) { acc, p -> Amount(acc.min + p.amount!!.min, acc.max + p.amount.max) }
        val result = when (dim) {
            Dimension.VOLUME, Dimension.MASS -> {
                val base = g.items.fold(Amount(0.0, 0.0)) { acc, p -> val b = p.amount!! * p.unit!!.toBase; Amount(acc.min + b.min, acc.max + b.max) }
                val allMetric = g.items.all { it.unit!!.system == UnitSystem.METRIC }
                val (a, u) = Tidy.express(base.min, base.max, dim, allMetric, g.items.firstOrNull { it.unit!!.system != UnitSystem.METRIC }?.unit)
                first.copy(amount = if (a.max - a.min < 1e-9) Amount(a.min) else a, unit = u)
            }
            else -> first.copy(amount = if (total.max - total.min < 1e-9) Amount(total.min) else total)
        }
        val raw = FormatImpl.ingredient(result)
        val notes = g.items.map { it.note }.distinct()
        return result.copy(raw = raw, note = if (notes.size == 1) notes[0] else "")
    }

    private val FROZEN = setOf("frozen", "ice")
    private val BEVERAGE = setOf("wine", "beer", "vodka", "rum", "whiskey", "bourbon", "brandy", "sherry", "soda", "juice", "coffee", "tea", "liqueur", "champagne", "kombucha", "lager", "ale")
    private val PANTRY_PHRASES = listOf("peanut butter", "almond butter", "cashew butter", "baking powder", "baking soda", "cocoa powder", "cream of tartar", "coconut oil", "noodle", "pasta", "egg noodle", "powdered sugar", "confectioners")
    private val CANNED = listOf(
        "canned", "can of", "tomato paste", "tomato sauce", "diced tomato", "crushed tomato", "tomato puree", "coconut milk", "coconut cream",
        "broth", "stock", "bouillon", "salsa", "olive", "pickle", "caper", "jam", "jelly", "artichoke heart", "sun-dried", "sun dried",
        "chickpea", "black bean", "kidney bean", "cannellini", "refried", "pumpkin puree", "evaporated milk", "condensed milk", "enchilada sauce",
        "marinara", "pasta sauce", "roasted red pepper", "chipotle in adobo", "anchov", "sriracha", "hot sauce", "worcestershire", "fish sauce", "oyster sauce", "hoisin",
    )
    private val PRODUCE_PEPPERS = listOf("bell pepper", "jalapeno", "jalapeño", "serrano", "poblano", "habanero", "chili pepper", "chile pepper", "green chile", "fresno", "shishito")
    private val HERBS = setOf("basil", "parsley", "cilantro", "thyme", "rosemary", "sage", "dill", "mint", "chives", "tarragon", "oregano", "marjoram")
    private val SPICES = setOf(
        "salt", "pepper", "cumin", "paprika", "turmeric", "cinnamon", "nutmeg", "cayenne", "coriander", "cardamom", "clove", "allspice",
        "seasoning", "spice", "masala", "curry", "saffron", "vanilla", "fennel", "mustard", "paprika", "bay", "zaatar", "sumac", "garam",
        "flakes", "msg", "ginger", "extract", "powder", "rub",
    )
    private val DAIRY = setOf("milk", "cream", "butter", "cheese", "egg", "yogurt", "yoghurt", "buttermilk", "parmesan", "mozzarella", "cheddar", "ricotta", "feta", "mascarpone", "gruyere", "gruyère", "halloumi", "gouda", "brie", "provolone", "pecorino", "kefir", "margarine", "creme", "crème", "ghee")
    private val MEAT = setOf("chicken", "beef", "pork", "turkey", "lamb", "bacon", "sausage", "ham", "steak", "salmon", "shrimp", "fish", "cod", "tilapia", "prawn", "prawns", "scallop", "crab", "lobster", "pepperoni", "salami", "prosciutto", "chorizo", "brisket", "ribs", "veal", "duck", "tuna", "sausage", "andouille", "pancetta", "mussel", "clam", "oyster", "meatball", "hot dog", "thigh", "drumstick", "wing", "tenderloin", "sirloin", "ribeye", "carnitas")
    private val BAKERY = setOf("bread", "bun", "tortilla", "pita", "bagel", "roll", "baguette", "naan", "brioche", "croissant", "ciabatta", "sourdough", "flatbread", "wrap", "english muffin", "tortillas")
    private val PANTRY = setOf(
        "flour", "sugar", "oil", "vinegar", "rice", "oats", "oat", "honey", "syrup", "cornstarch", "starch", "breadcrumb", "panko", "cocoa", "chocolate",
        "nut", "almond", "walnut", "pecan", "cashew", "peanut", "pistachio", "raisin", "bean", "lentil", "quinoa", "couscous", "mayonnaise", "mayo", "ketchup",
        "molasses", "yeast", "gelatin", "cereal", "cracker", "chip", "sprinkles", "tahini", "soy", "miso", "mirin", "sesame", "coconut", "cornmeal", "semolina", "polenta", "barley", "farro", "stock",
        "marshmallow", "graham", "toffee", "candy", "date", "cranberry", "dried", "gochujang", "bouillon", "water",
    )

    private fun words(name: String): List<String> =
        Regex("[\\p{L}'-]+").findAll(name.lowercase()).map { it.value }.toList()

    fun aisle(name: String): String {
        val n = name.lowercase()
        val w = words(n)
        val st = w.map { AnnotatorImpl.stem(it) }
        fun has(set: Set<String>) = w.any { it in set } || st.any { it in set }
        fun phrase(l: List<String>) = l.any { n.contains(it) }
        if ("frozen" in w) return "Frozen"
        if (n.contains("ice cream") || "sorbet" in w) return "Frozen"
        if (phrase(listOf("coconut milk", "coconut cream", "evaporated milk", "condensed milk"))) return "Canned & Jarred"
        if (phrase(listOf("peanut butter", "almond butter", "cashew butter", "baking powder", "baking soda", "cocoa powder", "cream of tartar", "powdered sugar", "confectioners", "coconut oil"))) return "Pantry"
        if (has(setOf("noodle", "pasta", "spaghetti", "penne", "macaroni", "linguine", "fettuccine", "rigatoni", "orzo", "lasagna"))) return if (phrase(listOf("sauce"))) "Canned & Jarred" else "Pantry"
        if (has(BEVERAGE) && !phrase(listOf("lemon juice", "lime juice", "juice of"))) return "Beverages"
        if (phrase(CANNED)) return if (phrase(listOf("olive oil"))) "Pantry" else "Canned & Jarred"
        if (phrase(PRODUCE_PEPPERS)) return "Produce"
        if (n.contains("bay leaf") || n.contains("bay leaves")) return "Spices"
        if (w.any { it in HERBS || AnnotatorImpl.stem(it) in HERBS }) {
            return if ("dried" in w || "dry" in w || "ground" in w || "powder" in w || n.contains("seasoning")) "Spices"
            else if ("oregano" in w && "fresh" !in w) "Spices" else "Produce"
        }
        if (n.contains("garlic powder") || n.contains("onion powder") || n.contains("chili powder") || n.contains("red pepper flakes") || n.contains("pepper flakes") || n.contains("italian seasoning")) return "Spices"
        if (has(SPICES) && !has(setOf("ginger")) || (n.contains("ginger") && (n.contains("ground") || n.contains("powder")))) {
            if (!(w.contains("mustard") && w.any { it == "dijon" || it == "yellow" || it == "whole" || it == "grain" })) return "Spices"
        }
        if (has(DAIRY) && !has(setOf("eggplant"))) return "Dairy & Eggs"
        if (has(MEAT)) return "Meat & Seafood"
        if (has(BAKERY) || phrase(listOf("english muffin"))) return "Bakery"
        if (has(PANTRY) || n.contains("soy sauce") || n.contains("dijon") || n.contains("mustard")) {
            if (!(n.contains("coconut") && n.contains("fresh")))
                return "Pantry"
        }
        val produce = setOf(
            "onion", "garlic", "tomato", "potato", "carrot", "celery", "lettuce", "spinach", "kale", "cabbage", "broccoli", "cauliflower", "zucchini", "squash",
            "cucumber", "mushroom", "lemon", "lime", "orange", "apple", "banana", "avocado", "ginger", "shallot", "scallion", "leek", "pepper", "corn", "pea",
            "berry", "strawberry", "blueberry", "raspberry", "pineapple", "mango", "peach", "pear", "grape", "melon", "radish", "beet", "turnip", "eggplant",
            "asparagus", "arugula", "jalapeno", "jalapeño", "chile", "chili", "fruit", "vegetable", "green", "herb", "lemongrass", "sweet potato", "yam", "okra", "fennel", "artichoke", "cherry", "plum", "apricot", "coconut", "cilantro",
        )
        if (has(produce) || n.contains("zest") || n.contains("juice")) return "Produce"
        return "Other"
    }
}
