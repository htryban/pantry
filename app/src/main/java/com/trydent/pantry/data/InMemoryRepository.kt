package com.trydent.pantry.data

import com.trydent.pantry.model.Category
import com.trydent.pantry.model.GroceryItem
import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.Recipe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/** Scaffold placeholder so the UI runs before the real store lands; the data agent replaces [createRepository]. */
class InMemoryRepository : PantryRepository {
    private val all = MutableStateFlow<List<Recipe>>(emptyList())
    override val recipes = MutableStateFlow<List<Recipe>>(emptyList())
    override val categories = MutableStateFlow<List<Category>>(emptyList())
    override val grocery = MutableStateFlow<List<GroceryItem>>(emptyList())
    override val pantry = MutableStateFlow<List<PantryItem>>(emptyList())
    override val syncState: StateFlow<SyncState> = MutableStateFlow(SyncState.SignedOut)
    private val photos = HashMap<String, File>()

    override fun recipe(id: String) = recipes.value.firstOrNull { it.id == id }
    override suspend fun saveRecipe(recipe: Recipe) {
        val r = recipe.copy(updatedAt = System.currentTimeMillis())
        recipes.update { list -> list.filterNot { it.id == r.id } + r }
    }
    override suspend fun deleteRecipe(id: String) = recipes.update { l -> l.filterNot { it.id == id } }
    override suspend fun setPhoto(recipeId: String, jpeg: ByteArray) {
        val f = File.createTempFile("photo-$recipeId", ".jpg").apply { writeBytes(jpeg) }
        photos[f.name] = f
        recipe(recipeId)?.let { saveRecipe(it.copy(photo = f.name)) }
    }
    override suspend fun clearPhoto(recipeId: String) { recipe(recipeId)?.let { saveRecipe(it.copy(photo = null)) } }
    override fun photoFile(photo: String?) = photo?.let { photos[it] }
    override suspend fun saveCategory(category: Category) =
        categories.update { l -> l.filterNot { it.id == category.id } + category }
    override suspend fun deleteCategory(id: String) = categories.update { l -> l.filterNot { it.id == id } }
    override suspend fun saveGroceryItems(items: List<GroceryItem>) {
        val ids = items.map { it.id }.toSet()
        grocery.update { l -> l.filterNot { it.id in ids } + items }
    }
    override suspend fun deleteGroceryItems(ids: List<String>) = grocery.update { l -> l.filterNot { it.id in ids } }
    override suspend fun savePantryItems(items: List<PantryItem>) {
        val now = System.currentTimeMillis()
        val fixed = items.map { it.copy(key = it.key.ifBlank { com.trydent.pantry.core.food.PantryMatch.key(it.name) }, updatedAt = now, deleted = false) }
        val ids = fixed.map { it.id }.toSet()
        pantry.update { l -> l.filterNot { it.id in ids } + fixed }
    }
    override suspend fun deletePantryItems(ids: List<String>) = pantry.update { l -> l.filterNot { it.id in ids } }
    override fun requestSync() {}
}
