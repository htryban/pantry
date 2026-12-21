package com.trydent.pantry.core.ai

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * The active AI setup. [provider] == null means AI is off. Per-provider values are kept in the store
 * so switching provider in settings doesn't lose the other keys; this class is the resolved view
 * of the selected one.
 */
data class AiConfig(
    val provider: AiProvider? = null,
    val model: String = "",
    /** CUSTOM: required (e.g. "http://myserver:11434/v1"). OPENAI: optional override of https://api.openai.com/v1. */
    val baseUrl: String = "",
    val apiKey: String = "",
    val customFormat: ResponseFormatMode = ResponseFormatMode.SCHEMA,
) {
    /** True when a request can be attempted: key present (optional for CUSTOM, which needs a base URL instead). */
    val isConfigured: Boolean
        get() = when (provider) {
            null -> false
            AiProvider.CUSTOM -> baseUrl.isNotBlank() && model.isNotBlank()
            else -> apiKey.isNotBlank()
        }

    /** What [model] falls back to when the user hasn't picked one. */
    val effectiveModel: String get() = model.ifBlank { provider?.let { Ai.fallbackModel(it) }.orEmpty() }
}

private val Context.aiStore by preferencesDataStore("pantry_ai")

/** Persists [AiConfig]. Non-secret settings in DataStore; keys encrypted with [KeystoreCipher]; never synced or backed up. */
class AiConfigStore(context: Context, private val cipher: KeystoreCipher = KeystoreCipher()) {
    private val store = context.applicationContext.aiStore.data

    private val PROVIDER = stringPreferencesKey("provider")
    private fun model(p: AiProvider) = stringPreferencesKey("model_${p.name}")
    private fun base(p: AiProvider) = stringPreferencesKey("base_${p.name}")
    private fun key(p: AiProvider) = stringPreferencesKey("key_${p.name}")
    private val FORMAT = stringPreferencesKey("custom_format")

    private val ds = context.applicationContext.aiStore

    /** Active configuration; re-emitted on any change. Decrypts the key on the collector's thread (cheap). */
    val config: Flow<AiConfig> = store.map { resolve(it) }

    suspend fun current(): AiConfig = config.first()

    val isConfigured: Flow<Boolean> = config.map { it.isConfigured }

    /** Config for a specific provider (for the settings screen), regardless of which is active. */
    suspend fun configFor(p: AiProvider): AiConfig = resolve(ds.data.first(), p)

    suspend fun setProvider(p: AiProvider?) = ds.edit { if (p == null) it.remove(PROVIDER) else it[PROVIDER] = p.name }
    suspend fun setModel(p: AiProvider, model: String) = ds.edit { it[model(p)] = model.trim() }
    suspend fun setBaseUrl(p: AiProvider, url: String) = ds.edit { it[base(p)] = url.trim() }
    suspend fun setApiKey(p: AiProvider, apiKey: String) = ds.edit {
        if (apiKey.isBlank()) it.remove(key(p)) else it[key(p)] = cipher.encrypt(apiKey.trim())
    }
    suspend fun setCustomFormat(mode: ResponseFormatMode) = ds.edit { it[FORMAT] = mode.name }

    /** Removes every stored key and setting. */
    suspend fun clearAll() = ds.edit { it.clear() }

    private fun resolve(prefs: Preferences, forced: AiProvider? = null): AiConfig {
        val p = forced ?: prefs[PROVIDER]?.let { n -> AiProvider.entries.firstOrNull { it.name == n } }
        ?: return AiConfig()
        return AiConfig(
            provider = p,
            model = prefs[model(p)].orEmpty(),
            baseUrl = prefs[base(p)].orEmpty(),
            apiKey = prefs[key(p)]?.let { cipher.decrypt(it) }.orEmpty(),
            customFormat = prefs[FORMAT]?.let { n -> ResponseFormatMode.entries.firstOrNull { it.name == n } } ?: ResponseFormatMode.SCHEMA,
        )
    }
}
