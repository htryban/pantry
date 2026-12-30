package com.trydent.pantry.ui.grocery

import com.trydent.pantry.core.food.GroceryImpl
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
        // Lines the merge can't read (it takes "TOMATO SAUCE" for a section heading) are left alone, not dropped.
        val existing = repo.grocery.value.filter { !it.checked }.filter { g -> FoodSafe.parse(g.text).let { !it.isHeader && it.name.isNotBlank() } }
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
            // Nothing new for this one: keep it exactly as it was written.
            if (matches.size == 1 && keep != null && incoming.none { GroceryImpl.key(it.name) == GroceryImpl.key(m.name) }) return@mapIndexed keep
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
        repo.saveGroceryItems(out.filter { it !in existing })
        if (del.isNotEmpty()) repo.deleteGroceryItems(del)
        return incoming.size
    }

    private val BULLET = Regex("^(?:[•·▢☐□◦▪*]+\\s*|[-–—]\\s+)+")
    /** An item as shown: lists dictated or pasted into Keep arrive with a bullet in front of every line. */
    fun shown(text: String): String = BULLET.replace(text.trim(), "").ifBlank { text }

    /** What [addManual] did: added a line, added the amount to one that was there, or found it listed already. */
    enum class Added { NEW, MERGED, THERE }

    suspend fun addManual(repo: PantryRepository, typed: String): Added {
        val text = shown(typed)
        val p = FoodSafe.parse(text)
        val k = com.trydent.pantry.core.food.PantryMatch.key(p.name.ifBlank { text })
        val same = repo.grocery.value.filter { !it.checked }
            .filter { com.trydent.pantry.core.food.PantryMatch.key(FoodSafe.parse(it.text).name.ifBlank { it.text }) == k }
        if (k.isNotEmpty() && same.isNotEmpty()) {
            if (p.amount == null) return Added.THERE
            val old = same.first()
            val sum = FoodSafe.merge(listOf(FoodSafe.parse(shown(old.text)).let { it.copy(name = p.name) }, p))?.singleOrNull()
            // Only when both say how much, in measures that add up; "2 cans" and "1 cup" stay two lines.
            if (sum != null && FoodSafe.parse(old.text).amount != null) {
                repo.saveGroceryItems(listOf(old.copy(text = FoodSafe.text(sum), quantity = sum.amount?.min, unit = sum.unit?.id)))
                return Added.MERGED
            }
        }
        val order = (repo.grocery.value.maxOfOrNull { it.order } ?: -1) + 1
        repo.saveGroceryItems(listOf(GroceryItem(
            UUID.randomUUID().toString(), text.trim(), p.name.ifBlank { text.trim() }.lowercase(), p.amount?.min, p.unit?.id,
            FoodSafe.aisle(p.name.ifBlank { text }), false, emptyList(), order,
        )))
        return Added.NEW
    }

    /** Rewords [item], keeping its place and where it came from. */
    suspend fun edit(repo: PantryRepository, item: GroceryItem, typed: String) {
        val text = shown(typed)
        if (text.isBlank() || text == item.text) return
        val p = FoodSafe.parse(text)
        val name = p.name.ifBlank { text }
        repo.saveGroceryItems(listOf(item.copy(text = text, name = name.lowercase(), quantity = p.amount?.min, unit = p.unit?.id, aisle = FoodSafe.aisle(name))))
    }
}
