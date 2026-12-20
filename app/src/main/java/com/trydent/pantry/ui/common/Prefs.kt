package com.trydent.pantry.ui.common

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.trydent.pantry.core.food.UnitSystem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.uiStore: DataStore<Preferences> by preferencesDataStore("pantry_ui")

/** UI-level local preferences + per-recipe ingredient check state (ingredient indices). */
class Prefs(private val context: Context) {
    private val unitKey = stringPreferencesKey("unit_system")
    private fun checksKey(id: String) = stringSetPreferencesKey("checks_$id")

    val unitSystem: Flow<UnitSystem> = context.uiStore.data.map {
        runCatching { UnitSystem.valueOf(it[unitKey] ?: "ORIGINAL") }.getOrDefault(UnitSystem.ORIGINAL)
    }

    suspend fun setUnitSystem(s: UnitSystem) { context.uiStore.edit { it[unitKey] = s.name } }

    fun checks(recipeId: String): Flow<Set<Int>> =
        context.uiStore.data.map { p -> p[checksKey(recipeId)].orEmpty().mapNotNull { it.toIntOrNull() }.toSet() }

    suspend fun setChecked(recipeId: String, index: Int, checked: Boolean) {
        context.uiStore.edit { p ->
            val cur = p[checksKey(recipeId)].orEmpty().toMutableSet()
            if (checked) cur += index.toString() else cur -= index.toString()
            p[checksKey(recipeId)] = cur
        }
    }

    suspend fun clearChecks(recipeId: String) { context.uiStore.edit { it.remove(checksKey(recipeId)) } }
}
