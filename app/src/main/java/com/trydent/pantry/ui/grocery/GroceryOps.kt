package com.trydent.pantry.ui.grocery

import com.trydent.pantry.core.food.ParsedIngredient
import com.trydent.pantry.data.PantryRepository
import com.trydent.pantry.model.GroceryItem
import com.trydent.pantry.ui.dev.FoodSafe
import java.util.UUID

object GroceryOps {
    private fun key(name: String) = name.trim().lowercase()

    /** Adds already-scaled ingredients to the grocery list, merging with unchecked items. Returns the number of lines added/merged. */
    suspend fun addIngredients(repo: PantryRepository, recipeId: String?, scaled: List<ParsedIngredient>): Int {
        val incoming = scaled.filter { !it.isHeader && it.raw.isNotBlank() }
        if (incoming.isEmpty()) return 0
        val existing = repo.grocery.value.filter { !it.checked }
        val maxOrder = repo.grocery.value.maxOfOrNull { it.order } ?: -1
        val combined = existing.map { FoodSafe.parse(it.text) } + incoming
        val merged = FoodSafe.merge(combined)
        if (merged == null) {
            // merge engine unavailable: add lines as-is
            repo.saveGroceryItems(incoming.mapIndexed { i, p ->
                GroceryItem(UUID.randomUUID().toString(), FoodSafe.text(p), p.name, p.amount?.min, p.unit?.id,
                    FoodSafe.aisle(p.name), false, listOfNotNull(recipeId), maxOrder + 1 + i)
            })
            return incoming.size
        }
        val reuse = HashSet<String>()
        val toDelete = ArrayList<String>()
        val out = merged.filter { !it.isHeader }.mapIndexed { i, m ->
            val matches = existing.filter { key(it.name).ifEmpty { key(FoodSafe.parse(it.text).name) } == key(m.name) }
            val keep = matches.firstOrNull { reuse.add(it.id) }
            toDelete += matches.filter { it !== keep && it.id !in reuse }.map { it.id }
            val ids = (matches.flatMap { it.recipeIds } + listOfNotNull(recipeId)).distinct()
            GroceryItem(
                id = keep?.id ?: UUID.randomUUID().toString(),
                text = FoodSafe.text(m), name = m.name, quantity = m.amount?.min, unit = m.unit?.id,
                aisle = FoodSafe.aisle(m.name), checked = false, recipeIds = ids,
                order = keep?.order ?: (maxOrder + 1 + i),
            )
        }
        val keepIds = out.map { it.id }.toSet()
        val del = (toDelete + existing.map { it.id }).filter { it !in keepIds }.distinct()
        repo.saveGroceryItems(out)
        if (del.isNotEmpty()) repo.deleteGroceryItems(del)
        return incoming.size
    }

    suspend fun addManual(repo: PantryRepository, text: String) {
        val p = FoodSafe.parse(text)
        val order = (repo.grocery.value.maxOfOrNull { it.order } ?: -1) + 1
        repo.saveGroceryItems(listOf(GroceryItem(
            UUID.randomUUID().toString(), text.trim(), p.name.ifBlank { text.trim() }.lowercase(), p.amount?.min, p.unit?.id,
            FoodSafe.aisle(p.name.ifBlank { text }), false, emptyList(), order,
        )))
    }
}
