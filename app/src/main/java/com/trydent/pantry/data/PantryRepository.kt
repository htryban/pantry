package com.trydent.pantry.data

import com.trydent.pantry.model.Category
import com.trydent.pantry.model.GroceryItem
import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.Recipe
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Local source of truth (owned by the data/sync agent). The UI only talks to this.
 * Lists exclude tombstones. Every write stamps updatedAt = now and schedules a debounced sync.
 */
interface PantryRepository {
    val recipes: StateFlow<List<Recipe>>
    val categories: StateFlow<List<Category>>
    val grocery: StateFlow<List<GroceryItem>>
    val pantry: StateFlow<List<PantryItem>>
    val syncState: StateFlow<SyncState>

    fun recipe(id: String): Recipe?
    suspend fun saveRecipe(recipe: Recipe)
    suspend fun deleteRecipe(id: String)

    /** Stores JPEG bytes as the recipe's photo (downscaled to <= 1600px long edge) and saves the recipe. */
    suspend fun setPhoto(recipeId: String, jpeg: ByteArray)
    suspend fun clearPhoto(recipeId: String)
    /** Local file for a photo name, or null if not downloaded yet. */
    fun photoFile(photo: String?): File?

    suspend fun saveCategory(category: Category)
    suspend fun deleteCategory(id: String)

    suspend fun saveGroceryItems(items: List<GroceryItem>)
    suspend fun deleteGroceryItems(ids: List<String>)

    /** Upserts pantry items (stamps updatedAt, fills a blank [PantryItem.key] via core.food.PantryMatch.key). */
    suspend fun savePantryItems(items: List<PantryItem>)
    /** Tombstones the items so the deletion syncs. */
    suspend fun deletePantryItems(ids: List<String>)

    /** Kick a sync now (pull + push). No-op when signed out. */
    fun requestSync()
}

sealed interface SyncState {
    data object SignedOut : SyncState
    data object Idle : SyncState
    data object Syncing : SyncState
    data class Error(val message: String) : SyncState
    data class Synced(val at: Long) : SyncState
}
