package com.trydent.pantry.ui.pantry

import com.trydent.pantry.core.food.Format
import com.trydent.pantry.core.food.IngredientParser
import com.trydent.pantry.core.food.ParsedIngredient
import com.trydent.pantry.core.food.PantryMatch
import com.trydent.pantry.core.food.Units
import com.trydent.pantry.core.food.Amount
import com.trydent.pantry.data.PantryRepository
import com.trydent.pantry.model.GroceryItem
import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.PantryLocation
import com.trydent.pantry.model.PantryStatus
import com.trydent.pantry.model.Recipe
import com.trydent.pantry.ui.grocery.GroceryOps
import java.util.UUID

/** What a typed line like "2 cans crushed tomatoes" turns into. */
data class PantryDraft(val name: String, val quantity: Double?, val unit: String?, val location: PantryLocation)

/** Pure helpers and repository operations for the Pantry tab and its hooks in other screens. */
object PantryOps {
    private val FRIDGE = setOf(
        "milk", "cheese", "egg", "butter", "yogurt", "yoghurt", "cream", "sour", "lettuce", "spinach", "kale", "carrot", "celery",
        "mushroom", "bacon", "sausage", "ham", "chicken", "beef", "pork", "turkey", "salmon", "fish", "shrimp", "tofu", "mayo",
        "mayonnaise", "mustard", "ketchup", "juice", "hummus", "pepperoni", "cucumber", "broccoli", "zucchini", "lemon", "lime",
        "cilantro", "parsley", "basil", "dill", "mint", "scallion", "bread", "tortilla", "buttermilk", "parmesan", "mozzarella",
        "cheddar", "ricotta", "feta", "steak", "sandwich",
    )
    private val FREEZER = setOf("frozen", "ice", "popsicle", "sorbet", "gelato")
    private val STRONG_SPICE = setOf(
        "powder", "seasoning", "spice", "seed", "flake", "salt", "peppercorn", "cinnamon", "paprika", "cumin", "oregano", "thyme",
        "rosemary", "nutmeg", "turmeric", "cayenne", "cardamom", "allspice", "saffron", "masala", "vanilla", "sage", "extract",
    )
    private val WEAK_SPICE = setOf("ground", "dried", "dry")
    private val NOT_FRIDGE = setOf("powder", "paste", "sauce", "canned", "broth", "stock", "oil", "peanut", "seasoning", "extract")

    fun guessLocation(name: String): PantryLocation {
        val words = PantryMatch.key(name).split(' ').filter { it.isNotEmpty() }
        if ("frozen" in name.lowercase() || words.any { it in FREEZER }) return PantryLocation.FREEZER
        val spiceBlock = words.any { it in setOf("sauce", "paste", "oil", "butter", "milk", "cream") }
        val fridge = words.any { it in FRIDGE } && words.none { it in NOT_FRIDGE }
        if (!spiceBlock && (words.any { it in STRONG_SPICE } || words == listOf("pepper") ||
                (!fridge && words.any { it in WEAK_SPICE }))) return PantryLocation.SPICES
        if (fridge) return PantryLocation.FRIDGE
        return PantryLocation.PANTRY
    }

    /** Parses a typed line ("2 cans crushed tomatoes") into name / quantity / unit and a location guess. */
    fun parseDraft(text: String): PantryDraft {
        val t = text.trim()
        val p = IngredientParser.parse(t)
        val name = (if (p.isHeader || p.name.isBlank()) t else p.name).trim().replaceFirstChar { it.uppercase() }
        val qty = p.amount?.takeIf { !it.isRange }?.min ?: p.amount?.min
        val unit = p.unit?.id
        return PantryDraft(name, qty, unit, guessLocation(name))
    }

    /** "2 cans" / "1½ cup" / "3"; plural-aware. Empty when there is no quantity. */
    fun quantityText(quantity: Double?, unit: String?): String {
        if (quantity == null) return unit.orEmpty()
        val amount = Format.amount(Amount(quantity))
        val u = unit?.takeIf { it.isNotBlank() }?.let { Units.find(it) }
        val unitText = when {
            u != null -> if (quantity > 1.0001) u.plural else u.singular
            else -> unit.orEmpty()
        }
        return listOf(amount, unitText).filter { it.isNotBlank() }.joinToString(" ")
    }

    /** Ingredient names across the recipes, most common first, one per matching key. */
    fun ingredientNames(recipes: List<Recipe>): List<String> {
        val counts = LinkedHashMap<String, Pair<String, Int>>()
        for (r in recipes) for (line in r.ingredients) {
            val p = IngredientParser.parse(line)
            if (p.isHeader || p.name.isBlank()) continue
            val k = PantryMatch.key(p.name)
            if (k.isEmpty()) continue
            val prev = counts[k]
            counts[k] = (prev?.first ?: p.name.trim().replaceFirstChar { it.uppercase() }) to ((prev?.second ?: 0) + 1)
        }
        return counts.values.sortedByDescending { it.second }.map { it.first }
    }

    /** Typed-text suggestions from [names], skipping what the pantry already has. */
    fun suggest(query: String, names: List<String>, pantry: List<PantryItem>, limit: Int = 6): List<String> {
        val q = query.trim().lowercase()
        if (q.length < 2) return emptyList()
        val have = pantry.map { PantryMatch.key(it.name) }.toSet()
        val starts = names.filter { it.lowercase().startsWith(q) }
        val contains = names.filter { !it.lowercase().startsWith(q) && it.lowercase().contains(q) }
        return (starts + contains).filter { PantryMatch.key(it) !in have }.distinctBy { PantryMatch.key(it) }.take(limit)
    }

    fun newItem(name: String, location: PantryLocation, status: PantryStatus = PantryStatus.IN_STOCK, quantity: Double? = null,
                unit: String? = null, staple: Boolean = false, source: String = "manual") =
        PantryItem(UUID.randomUUID().toString(), name.trim(), PantryMatch.key(name), location, status, quantity, unit, "", staple, source)

    val COMMON_STAPLES: List<Pair<String, PantryLocation>> = listOf(
        "Salt" to PantryLocation.SPICES, "Black pepper" to PantryLocation.SPICES, "Olive oil" to PantryLocation.PANTRY,
        "Vegetable oil" to PantryLocation.PANTRY, "All-purpose flour" to PantryLocation.PANTRY, "Sugar" to PantryLocation.PANTRY,
        "Brown sugar" to PantryLocation.PANTRY, "Baking soda" to PantryLocation.PANTRY, "Baking powder" to PantryLocation.PANTRY,
        "Garlic" to PantryLocation.PANTRY, "Onion" to PantryLocation.PANTRY, "Butter" to PantryLocation.FRIDGE,
        "Eggs" to PantryLocation.FRIDGE, "Milk" to PantryLocation.FRIDGE, "Rice" to PantryLocation.PANTRY, "Pasta" to PantryLocation.PANTRY,
        "Soy sauce" to PantryLocation.PANTRY, "Vinegar" to PantryLocation.PANTRY, "Garlic powder" to PantryLocation.SPICES,
        "Cinnamon" to PantryLocation.SPICES,
    )

    suspend fun addCommonStaples(repo: PantryRepository): Int {
        val have = repo.pantry.value.map { PantryMatch.key(it.name) }.toSet()
        val items = COMMON_STAPLES.filter { PantryMatch.key(it.first) !in have }.map { (n, l) -> newItem(n, l) }
        repo.savePantryItems(items)
        return items.size
    }

    /** Low and out items -> grocery list, skipping ones already unchecked there. Returns how many were added. */
    suspend fun addToGrocery(repo: PantryRepository, items: List<PantryItem>): Int {
        val onList = repo.grocery.value.filter { !it.checked }
            .map { PantryMatch.key(it.name.ifBlank { it.text }) }.toSet()
        val fresh = items.filter { PantryMatch.key(it.name) !in onList }.distinctBy { PantryMatch.key(it.name) }
        if (fresh.isEmpty()) return 0
        GroceryOps.addIngredients(repo, null, fresh.map { ParsedIngredient(raw = it.name, name = it.name.lowercase()) })
        return fresh.size
    }

    /** Result of [moveCheckedToPantry], enough to [undoMove] it. */
    class Moved(val groceryBefore: List<GroceryItem>, val pantryBefore: List<PantryItem>, val createdIds: List<String>) {
        val count get() = groceryBefore.size
    }

    /** Checked grocery items -> pantry (existing match set back IN_STOCK, else created), then removed from the list. */
    suspend fun moveCheckedToPantry(repo: PantryRepository, checked: List<GroceryItem>): Moved {
        val pantry = repo.pantry.value
        val before = ArrayList<PantryItem>(); val created = ArrayList<PantryItem>(); val updated = ArrayList<PantryItem>()
        val seen = HashSet<String>()
        for (g in checked) {
            val label = g.name.ifBlank { com.trydent.pantry.ui.dev.FoodSafe.parse(g.text).name.ifBlank { g.text } }
            val k = PantryMatch.key(label)
            if (k.isEmpty() || !seen.add(k)) continue
            val existing = pantry.firstOrNull { PantryMatch.key(it.name) == k }
            if (existing != null) {
                if (existing.status != PantryStatus.IN_STOCK) { before += existing; updated += existing.copy(status = PantryStatus.IN_STOCK) }
            } else {
                val name = label.trim().replaceFirstChar { it.uppercase() }
                created += newItem(name, guessLocation(name), quantity = g.quantity, unit = g.unit, source = "grocery")
            }
        }
        repo.savePantryItems(updated + created)
        repo.deleteGroceryItems(checked.map { it.id })
        return Moved(checked, before, created.map { it.id })
    }

    suspend fun undoMove(repo: PantryRepository, moved: Moved) {
        repo.deletePantryItems(moved.createdIds)
        repo.savePantryItems(moved.pantryBefore)
        repo.saveGroceryItems(moved.groceryBefore)
    }
}
