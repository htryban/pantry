package com.trydent.pantry.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("pantry_settings")

/** Data-layer settings (DataStore). */
object PantrySettings {
    private val AUTO_BACKUP = booleanPreferencesKey("autoBackup")

    /** Daily automatic backup to Documents/Pantry Backups; default true. */
    fun autoBackup(context: Context): Flow<Boolean> = context.applicationContext.dataStore.data.map { it[AUTO_BACKUP] ?: true }
    suspend fun autoBackupNow(context: Context): Boolean = autoBackup(context).first()
    suspend fun setAutoBackup(context: Context, enabled: Boolean) {
        context.applicationContext.dataStore.edit { it[AUTO_BACKUP] = enabled }
    }
}
