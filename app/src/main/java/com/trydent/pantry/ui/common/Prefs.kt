package com.trydent.pantry.ui.common

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.trydent.pantry.core.food.UnitSystem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.uiStore: DataStore<Preferences> by preferencesDataStore("pantry_ui")

/** UI-level local preferences + per-recipe ingredient check state (ingredient indices). */
class Prefs(private val context: Context) {
    private val unitKey = stringPreferencesKey("unit_system")

    val unitSystem: Flow<UnitSystem> = context.uiStore.data.map {
        runCatching { UnitSystem.valueOf(it[unitKey] ?: "ORIGINAL") }.getOrDefault(UnitSystem.ORIGINAL)
    }

    private val dynKey = booleanPreferencesKey("wallpaper_colors")
    private val themeKey = stringPreferencesKey("theme_mode")
    val wallpaperColors: Flow<Boolean> = context.uiStore.data.map { it[dynKey] ?: false }
    /** "system", "light" or "dark". */
    val themeMode: Flow<String> = context.uiStore.data.map { it[themeKey] ?: "system" }
    suspend fun setWallpaperColors(on: Boolean) { context.uiStore.edit { it[dynKey] = on } }
    suspend fun setThemeMode(m: String) { context.uiStore.edit { it[themeKey] = m } }

    private val dockSideKey = booleanPreferencesKey("dock_side")
    /** Unfolded: the tab dock is a card down the right side (true, the default) or a pill across the top. */
    val dockSide: Flow<Boolean> = context.uiStore.data.map { it[dockSideKey] ?: true }
    suspend fun setDockSide(side: Boolean) { context.uiStore.edit { it[dockSideKey] = side } }

    private val staplesKey = booleanPreferencesKey("pantry_staples_dismissed")
    /** The Pantry tab's "add common staples" card was dismissed or used. */
    val staplesCardDismissed: Flow<Boolean> = context.uiStore.data.map { it[staplesKey] ?: false }
    suspend fun setStaplesCardDismissed(v: Boolean) { context.uiStore.edit { it[staplesKey] = v } }

    private val askServingsKey = intPreferencesKey("ask_servings")
    /** Last servings used in the Ask screen. */
    val askServings: Flow<Int> = context.uiStore.data.map { it[askServingsKey] ?: 4 }
    suspend fun setAskServings(n: Int) { context.uiStore.edit { it[askServingsKey] = n } }

    private val receiptAiKey = booleanPreferencesKey("receipt_ai_cleanup")
    /** Receipt scan: clean up the OCR text with the AI assistant when it is set up. */
    val receiptAi: Flow<Boolean> = context.uiStore.data.map { it[receiptAiKey] ?: true }
    suspend fun setReceiptAi(v: Boolean) { context.uiStore.edit { it[receiptAiKey] = v } }
    private val receiptBarcodesKey = booleanPreferencesKey("receipt_barcode_lookup")
    /** Receipt scan: look the barcodes of food lines up in Open Food Facts. */
    val receiptBarcodes: Flow<Boolean> = context.uiStore.data.map { it[receiptBarcodesKey] ?: true }
    suspend fun setReceiptBarcodes(v: Boolean) { context.uiStore.edit { it[receiptBarcodesKey] = v } }

    suspend fun setUnitSystem(s: UnitSystem) { context.uiStore.edit { it[unitKey] = s.name } }
}

val fileRepo: com.trydent.pantry.data.FileRepository get() = com.trydent.pantry.PantryApp.repo as com.trydent.pantry.data.FileRepository
