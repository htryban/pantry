package com.trydent.pantry.ui.pantry

import com.trydent.pantry.core.ai.RecipeBrief
import com.trydent.pantry.core.food.IngredientParser
import com.trydent.pantry.core.food.PantryMatch
import com.trydent.pantry.core.food.RecipeMatch
import com.trydent.pantry.core.receipt.ReceiptItem
import com.trydent.pantry.model.Category
import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.PantryStatus
import com.trydent.pantry.model.Recipe
import java.util.UUID

/** A saved recipe with how well the pantry covers it. */
data class LocalPick(val recipe: Recipe, val match: RecipeMatch, val missingNames: List<String>)

/** Pure helpers for the Ask screen: local ranking of saved recipes, and the briefs sent to the model. */
object AskLogic {
    private val STOP = setOf(
        "a", "an", "the", "for", "and", "or", "with", "of", "to", "in", "on", "some", "something", "quick", "easy", "i", "me", "my",
        "want", "need", "make", "can", "have", "people", "person", "dinner", "lunch", "ideas", "idea", "recipe", "recipes", "that", "is",
    )
    private val NUM = Regex("\\d+")

    /** Meaningful lower-case words of a free-text query. */
    fun tokens(query: String): List<String> =
        query.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length > 2 && it !in STOP && !NUM.matches(it) }.distinct()

    private fun haystack(r: Recipe, categories: List<Category>): String {
        val cats = categories.filter { it.id in r.categoryIds }.joinToString(" ") { it.name }
        return "${r.name} $cats".lowercase()
    }

    /** How many query words appear in the recipe's name or categories (stemmed loosely: "pastas" matches "pasta"). */
    fun textScore(r: Recipe, tokens: List<String>, categories: List<Category>): Int {
        if (tokens.isEmpty()) return 0
        val h = haystack(r, categories)
        return tokens.count { t -> h.contains(t) || (t.endsWith("s") && h.contains(t.dropLast(1))) }
    }

    private fun missingNames(r: Recipe, m: RecipeMatch): List<String> =
        m.missingIndices.mapNotNull { i ->
            val p = IngredientParser.parse(r.ingredients[i])
            p.name.ifBlank { r.ingredients[i] }.trim().takeIf { it.isNotEmpty() }
        }

    /**
     * Saved recipes the pantry covers: [ready] misses nothing, [almost] misses one or two things.
     * Filtered to [categoryIds] (any of them) and to recipes matching [query] words in name/category when [query] has any.
     */
    fun local(
        recipes: List<Recipe>, pantry: List<PantryItem>, categories: List<Category>,
        query: String = "", categoryIds: Set<String> = emptySet(),
    ): Pair<List<LocalPick>, List<LocalPick>> {
        val idx = PantryMatch.index(pantry)
        val tokens = tokens(query)
        val picks = recipes.asSequence().filter { !it.deleted }
            .filter { categoryIds.isEmpty() || it.categoryIds.any { c -> c in categoryIds } }
            .filter { tokens.isEmpty() || textScore(it, tokens, categories) > 0 }
            .map { it to PantryMatch.summary(it, idx) }
            .filter { (_, m) -> m.total > 0 && m.missing <= 2 }
            .map { (r, m) -> LocalPick(r, m, if (m.missing > 0) missingNames(r, m) else emptyList()) }
            .sortedWith(compareBy({ it.match.missing }, { -textScore(it.recipe, tokens, categories) }, { it.match.low }, { it.recipe.name.lowercase() }))
            .toList()
        return picks.filter { it.match.missing == 0 } to picks.filter { it.match.missing > 0 }
    }

    /** When nothing is within two ingredients: the [limit] saved recipes missing the fewest things. */
    fun closest(
        recipes: List<Recipe>, pantry: List<PantryItem>, categories: List<Category>,
        query: String = "", categoryIds: Set<String> = emptySet(), limit: Int = 3,
    ): List<LocalPick> {
        val idx = PantryMatch.index(pantry)
        val tokens = tokens(query)
        return recipes.asSequence().filter { !it.deleted }
            .filter { categoryIds.isEmpty() || it.categoryIds.any { c -> c in categoryIds } }
            .filter { tokens.isEmpty() || textScore(it, tokens, categories) > 0 }
            .map { it to PantryMatch.summary(it, idx) }
            .filter { (_, m) -> m.total > 0 && m.missing > 2 && m.missing < m.total }
            .sortedWith(compareBy({ it.second.missing }, { it.second.missing.toDouble() / it.second.total }, { it.first.name.lowercase() }))
            .take(limit)
            .map { (r, m) -> LocalPick(r, m, missingNames(r, m)) }
            .toList()
    }

    /** The recipes worth sending to the model: best pantry coverage and query match first, at most [limit]. */
    fun rankForAi(
        recipes: List<Recipe>, pantry: List<PantryItem>, categories: List<Category>, query: String, limit: Int = 40,
    ): List<Recipe> {
        val idx = PantryMatch.index(pantry)
        val tokens = tokens(query)
        return recipes.filter { !it.deleted && it.ingredients.isNotEmpty() }.map { r ->
            val m = PantryMatch.summary(r, idx)
            val frac = if (m.total == 0) 0.0 else m.missing.toDouble() / m.total
            r to (textScore(r, tokens, categories) * 6.0 - m.missing - frac * 2)
        }.sortedWith(compareByDescending<Pair<Recipe, Double>> { it.second }.thenBy { it.first.name.lowercase() })
            .take(limit).map { it.first }
    }

    fun brief(r: Recipe): RecipeBrief {
        val keys = r.ingredients.map { IngredientParser.parse(it) }.filter { !it.isHeader && it.name.isNotBlank() }
            .map { PantryMatch.key(it.name) }.filter { it.isNotEmpty() }.distinct()
        return RecipeBrief(r.id, r.name, keys)
    }
}

/** Result of merging reviewed receipt items into the pantry. */
class ReceiptMergePlan(val updated: List<PantryItem>, val created: List<PantryItem>) {
    val count get() = updated.size + created.size
}

object ReceiptMerge {
    /** Existing item with the same key -> IN_STOCK (+ quantity if the receipt gave one), otherwise a new item with source "receipt". */
    fun plan(items: List<ReceiptItem>, pantry: List<PantryItem>, newId: () -> String = { UUID.randomUUID().toString() }): ReceiptMergePlan {
        val byKey = pantry.associateBy { PantryMatch.key(it.name) }
        val seen = HashSet<String>()
        val updated = ArrayList<PantryItem>(); val created = ArrayList<PantryItem>()
        for (it in items) {
            val name = it.name.trim()
            val k = PantryMatch.key(name)
            if (name.isEmpty() || k.isEmpty() || !seen.add(k)) continue
            val ex = byKey[k]
            if (ex != null) {
                updated += ex.copy(
                    status = PantryStatus.IN_STOCK,
                    quantity = it.quantity ?: ex.quantity,
                    unit = if (it.quantity != null) it.unit ?: ex.unit else ex.unit,
                )
            } else {
                val nice = name.replaceFirstChar { c -> c.uppercase() }
                created += PantryOps.newItem(nice, it.location, quantity = it.quantity, unit = it.unit, source = "receipt")
                    .copy(id = newId(), note = it.size)
            }
        }
        return ReceiptMergePlan(updated, created)
    }
}
