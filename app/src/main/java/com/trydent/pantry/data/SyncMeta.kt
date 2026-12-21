package com.trydent.pantry.data

import kotlinx.serialization.Serializable

/** What we know about one Drive file: its id and the version we last pulled or pushed. */
@Serializable
data class RemoteEntry(val id: String, val version: String = "", val modifiedTime: String = "")

/** Contents of `sync-state.json`. */
@Serializable
data class SyncMeta(
    /** Drive file name -> entry as last seen or pushed. */
    val files: Map<String, RemoteEntry> = emptyMap(),
    val dirtyRecipes: Set<String> = emptySet(),
    val dirtyCategories: Boolean = false,
    val dirtyGrocery: Boolean = false,
    val dirtyPantry: Boolean = false,
    val lastSync: Long = 0,
    /** Google account the [files] ids belong to. */
    val account: String? = null,
)

/** Local edits not yet on Drive. The revisions let the engine clear dirty flags only if nothing changed meanwhile. */
data class DirtySnapshot(
    val recipes: List<com.trydent.pantry.model.Recipe>,
    val categories: List<com.trydent.pantry.model.Category>?,
    val categoriesRev: Int,
    val grocery: List<com.trydent.pantry.model.GroceryItem>?,
    val groceryRev: Int,
    val pantry: List<com.trydent.pantry.model.PantryItem>? = null,
    val pantryRev: Int = 0,
)
