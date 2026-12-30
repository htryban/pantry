package com.trydent.pantry.ui.pantry

import com.trydent.pantry.core.ai.RecipeBrief
import com.trydent.pantry.core.ai.Suggestion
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

    /** What to ask for: the typed words plus the category chips that are on. */
    fun request(query: String, kinds: List<String>): String {
        val extra = kinds.filter { !query.contains(it, ignoreCase = true) }.joinToString(", ")
        return listOf(query.trim(), extra).filter { it.isNotEmpty() }.joinToString(". Kind of dish: ")
    }

    /** Categories for a saved idea: its cuisine, when there is one by that name, and the meals that were asked for. */
    fun categoriesFor(s: Suggestion, categories: List<Category>, chosen: Set<String>): List<String> {
        val cuisine = s.cuisine.split(Regex("[/,&]| and ")).map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return categories.filter { !it.deleted }.filter {
            if (it.kind == com.trydent.pantry.model.CategoryKind.MEAL) it.id in chosen else it.name.trim().lowercase() in cuisine
        }.map { it.id }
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
    /**
     * Merges reviewed [items] into the [pantry]. An existing item with the same key goes back IN_STOCK; otherwise a
     * new item is created with the given [source] ("receipt", "barcode", "photo").
     *
     * Quantities: with [add] false (receipts, photos of a fridge, freezer or shelf) the new quantity replaces the old.
     * With [add] true (scanned barcodes, photos of new groceries) it is added to what is there, when that is a plain
     * count and the item isn't OUT; an OUT item starts from the new amount, and an item with no quantity stays
     * without one. Either way a plain count never overwrites an amount that has a unit ("flour, 5 lb" stays),
     * and two rows for the same item are added together when their units match.
     */
    fun plan(
        items: List<ReceiptItem>, pantry: List<PantryItem>, newId: () -> String = { UUID.randomUUID().toString() },
        add: Boolean = false, source: String = "receipt",
    ): ReceiptMergePlan {
        val byKey = pantry.associateBy { PantryMatch.key(it.name) }
        val updated = ArrayList<PantryItem>(); val created = ArrayList<PantryItem>()
        for (it in collapse(items)) {
            val name = it.name.trim()
            val k = PantryMatch.key(name)
            val ex = byKey[k]
            if (ex != null) {
                val (q, u) = amount(ex, it, add)
                updated += ex.copy(status = PantryStatus.IN_STOCK, quantity = q, unit = u)
            } else {
                val nice = name.replaceFirstChar { c -> c.uppercase() }
                created += PantryOps.newItem(nice, it.location, quantity = it.quantity, unit = it.unit, source = source)
                    .copy(id = newId(), note = it.size)
            }
        }
        return ReceiptMergePlan(updated, created)
    }

    /** One row per key, in order: rows for the same item are added together when their units match, else the later one is dropped. */
    private fun collapse(items: List<ReceiptItem>): List<ReceiptItem> {
        val out = LinkedHashMap<String, ReceiptItem>()
        for (it in items) {
            val name = it.name.trim()
            val k = PantryMatch.key(name)
            if (name.isEmpty() || k.isEmpty()) continue
            val prev = out[k]
            if (prev == null) out[k] = it
            else if (prev.unit == it.unit && it.quantity != null) out[k] = prev.copy(quantity = (prev.quantity ?: 0.0) + it.quantity)
        }
        return out.values.toList()
    }

    /** The quantity and unit [ex] ends up with after [item] is merged into it. */
    private fun amount(ex: PantryItem, item: ReceiptItem, add: Boolean): Pair<Double?, String?> {
        val q = item.quantity ?: return ex.quantity to ex.unit
        if (item.unit == null && ex.unit != null) return ex.quantity to ex.unit
        if (add && ex.status != PantryStatus.OUT) {
            if (ex.quantity == null) return null to ex.unit
            if (ex.unit == item.unit) return (ex.quantity + q) to item.unit
        }
        return q to (item.unit ?: ex.unit)
    }

    /**
     * What to tell the user about each of [items] before adding: "You have 2, will be 3", "Already in your pantry",
     * or null when there is nothing useful to say. Computed with the same rules as [plan], so text and result agree.
     * Rows with [included] false are described as if added alone.
     */
    fun hints(
        items: List<ReceiptItem>, pantry: List<PantryItem>, add: Boolean = false, included: (Int) -> Boolean = { true },
    ): List<String?> {
        val byKey = pantry.associateBy { PantryMatch.key(it.name) }
        val merged = collapse(items.filterIndexed { i, _ -> included(i) }).associateBy { PantryMatch.key(it.name) }
        val firstOf = HashSet<String>()
        return items.mapIndexed { i, row ->
            val k = PantryMatch.key(row.name.trim())
            if (row.name.isBlank() || k.isEmpty()) return@mapIndexed null
            val inc = included(i)
            if (inc && !firstOf.add(k)) {
                return@mapIndexed if (row.unit == merged[k]?.unit) "Counted with the row above" else "Not added: same item as the row above"
            }
            val ex = byKey[k] ?: return@mapIndexed null
            describe(ex, if (inc) merged[k] ?: row else row, add)
        }
    }

    private fun describe(ex: PantryItem, item: ReceiptItem, add: Boolean): String {
        val (q, u) = amount(ex, item, add)
        val out = ex.status == PantryStatus.OUT
        val had = if (out) "You're out" else if (ex.quantity != null) "You have ${PantryOps.quantityText(ex.quantity, ex.unit)}" else null
        if (q != null && (q != ex.quantity || u != ex.unit || out)) {
            return "${had ?: "You have it"}, will be ${PantryOps.quantityText(q, u)}"
        }
        return if (out) "Out in your pantry, will be back in stock" else "Already in your pantry"
    }
}
