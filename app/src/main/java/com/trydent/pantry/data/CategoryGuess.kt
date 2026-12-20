package com.trydent.pantry.data

import com.trydent.pantry.model.CategoryKind

private val MEAL_WORDS = setOf(
    "breakfast", "brunch", "lunch", "dinner", "supper", "dessert", "desserts", "snack", "snacks", "side", "sides",
    "side dish", "side dishes", "appetizer", "appetizers", "starter", "starters", "drink", "drinks", "beverage",
    "beverages", "cocktail", "cocktails", "soup", "soups", "salad", "salads", "main", "mains", "main course",
    "entree", "entrees", "baking", "bread", "breads", "sauce", "sauces", "condiment",
)

private val CUISINE_WORDS = setOf(
    "italian", "mexican", "french", "chinese", "japanese", "thai", "indian", "greek", "spanish", "korean",
    "vietnamese", "american", "mediterranean", "middle eastern", "german", "british", "english", "irish",
    "cajun", "creole", "southern", "caribbean", "moroccan", "turkish", "lebanese", "asian", "brazilian",
    "peruvian", "russian", "swedish", "african", "european", "tex-mex", "texmex", "hawaiian", "polish",
    "hungarian", "ethiopian", "filipino", "indonesian", "malaysian", "cuban", "argentinian", "scandinavian",
    "jewish", "israeli", "persian", "pakistani", "latin american", "southwestern", "french-canadian", "canadian",
)

/** Guesses a [CategoryKind] for a category name coming from an import. */
fun guessKind(name: String): CategoryKind {
    val n = name.trim().lowercase()
    return when {
        n in MEAL_WORDS -> CategoryKind.MEAL
        n in CUISINE_WORDS -> CategoryKind.CUISINE
        else -> CategoryKind.OTHER
    }
}
