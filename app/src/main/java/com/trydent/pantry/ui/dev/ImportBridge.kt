package com.trydent.pantry.ui.dev

import com.trydent.pantry.core.importer.ImportedRecipe
import com.trydent.pantry.data.PantryRepository
import com.trydent.pantry.model.Category
import com.trydent.pantry.model.CategoryKind
import java.util.UUID

/**
 * TEMPORARY: saves imported recipes through the plain repository interface. The lead can swap this for the
 * data agent's batch `importRecipes(List<Triple<Recipe, ByteArray?, List<String>>>)`.
 */
object ImportBridge {
    private val mealWords = setOf("breakfast", "brunch", "lunch", "dinner", "dessert", "snack", "side", "sides",
        "appetizer", "appetizers", "drinks", "drink", "main", "mains", "soup", "salad", "sauce", "baking")

    suspend fun save(repo: PantryRepository, items: List<ImportedRecipe>, onProgress: (Int) -> Unit = {}): Int {
        val byName = HashMap<String, Category>()
        repo.categories.value.forEach { byName[it.name.trim().lowercase()] = it }
        var n = 0
        for (item in items) {
            val ids = ArrayList<String>(item.recipe.categoryIds)
            for (nm in item.categoryNames.map { it.trim() }.filter { it.isNotEmpty() }) {
                val key = nm.lowercase()
                val cat = byName.getOrPut(key) {
                    Category(
                        id = UUID.randomUUID().toString(), name = nm,
                        kind = if (key in mealWords) CategoryKind.MEAL else CategoryKind.OTHER,
                        order = byName.size,
                    ).also { repo.saveCategory(it) }
                }
                if (cat.id !in ids) ids += cat.id
            }
            repo.saveRecipe(item.recipe.copy(categoryIds = ids))
            item.photoJpeg?.let { runCatching { repo.setPhoto(item.recipe.id, it) } }
            n++
            onProgress(n)
        }
        return n
    }
}
