package com.trydent.pantry.model

import kotlinx.serialization.Serializable

/**
 * The synced data model. These JSON shapes are the contract between the Android app, the web app
 * (web/) and Google Drive: see SPEC.md "Sync format". Add fields only with defaults; never rename.
 * All times are epoch milliseconds. Deletions are tombstones (deleted = true) so they sync.
 */
@Serializable
data class Recipe(
    val id: String,                                  // UUID
    val name: String = "",
    val description: String = "",
    /** Raw ingredient lines as written ("1/3 cup flour, sifted"). A line ending in ':' or wrapped in
     *  '#' is a section header ("For the sauce:"). Parsing/scaling happen at display time (core.food). */
    val ingredients: List<String> = emptyList(),
    /** One entry per step. Header rules as for ingredients. */
    val directions: List<String> = emptyList(),
    val notes: String = "",
    val nutrition: String = "",
    /** Yield as written on the source ("4 servings", "12 cookies"). */
    val servings: String = "",
    /** Base servings count parsed from [servings] (editable); scaling is relative to this. */
    val servingsCount: Double? = null,
    val prepTime: String = "",
    val cookTime: String = "",
    val totalTime: String = "",
    val sourceName: String = "",
    val sourceUrl: String = "",
    /** Image URL found on the source page. */
    val imageUrl: String = "",
    /** Photo file name inside the photos store / Drive ("photo-<id>-<hash8>.jpg"), null = none. */
    val photo: String? = null,
    val categoryIds: List<String> = emptyList(),
    val rating: Int = 0,                              // 0..5
    val favorite: Boolean = false,
    val difficulty: String = "",
    /** Manual step annotations: step index -> ingredient indices to show amounts for. When a step
     *  index is present it replaces the automatic matches for that step. */
    val stepLinks: Map<Int, List<Int>> = emptyMap(),
    /** Queued by the web app (which can't fetch other sites): only [sourceUrl] is set; the Android
     *  app imports it on its next sync and clears the flag. */
    val pendingImport: Boolean = false,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val deleted: Boolean = false,
)

@Serializable
enum class CategoryKind { CUISINE, MEAL, OTHER }

@Serializable
data class Category(
    val id: String,
    val name: String,
    val kind: CategoryKind = CategoryKind.OTHER,
    val order: Int = 0,
    val updatedAt: Long = 0,
    val deleted: Boolean = false,
)

@Serializable
data class GroceryItem(
    val id: String,
    /** Display text, already scaled/merged ("2 ⅓ cups flour"). */
    val text: String,
    /** Normalised ingredient name used for merging ("flour"). */
    val name: String = "",
    val quantity: Double? = null,
    val unit: String? = null,                         // core.food unit id, e.g. "cup", "g"
    val aisle: String = "Other",
    val checked: Boolean = false,
    val recipeIds: List<String> = emptyList(),
    val order: Int = 0,
    val updatedAt: Long = 0,
    val deleted: Boolean = false,
)

@Serializable
data class CategoryList(val items: List<Category> = emptyList())

@Serializable
data class GroceryList(val items: List<GroceryItem> = emptyList())

/** Where a pantry item lives; drives grouping in the Pantry tab. */
@Serializable
enum class PantryLocation { PANTRY, FRIDGE, FREEZER, SPICES, OTHER }

/** IN_STOCK = have it; LOW = running low (still counts as "have", suggested for the grocery list);
 *  OUT = used up but remembered, so it can be re-added or put on the grocery list in one tap. */
@Serializable
enum class PantryStatus { IN_STOCK, LOW, OUT }

@Serializable
data class PantryItem(
    val id: String,
    /** Display name as the user wrote it ("Crushed tomatoes"). */
    val name: String,
    /** Normalised ingredient name used for matching against recipes ("crushed tomato"); see core.food.PantryMatch. */
    val key: String = "",
    val location: PantryLocation = PantryLocation.PANTRY,
    val status: PantryStatus = PantryStatus.IN_STOCK,
    /** Optional amount on hand; null = just "have it". */
    val quantity: Double? = null,
    val unit: String? = null,                         // core.food unit id, or free text like "can"
    /** Free text ("28 oz can", "opened 12/3"). */
    val note: String = "",
    /** Always assumed on hand (salt, pepper, water, oil...): never reported missing. */
    val staple: Boolean = false,
    /** Where it came from: "manual", "receipt", "grocery", "barcode" (scanned) or "photo" (found in a photo). */
    val source: String = "manual",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val deleted: Boolean = false,
)

@Serializable
data class PantryList(val items: List<PantryItem> = emptyList())
