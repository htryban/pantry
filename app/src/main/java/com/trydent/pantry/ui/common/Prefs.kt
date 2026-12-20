package com.trydent.pantry.ui.common

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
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

    suspend fun setUnitSystem(s: UnitSystem) { context.uiStore.edit { it[unitKey] = s.name } }
}

val fileRepo: com.trydent.pantry.data.FileRepository get() = com.trydent.pantry.PantryApp.repo as com.trydent.pantry.data.FileRepository
