package com.trydent.pantry.core.ai

/** Entry points the UI uses: build a client from a config, list models, test, pick default model ids. */
object Ai {
    const val OPENAI_BASE = "https://api.openai.com/v1"
    const val FALLBACK_OPENAI = "gpt-5-mini"
    const val FALLBACK_GEMINI = "gemini-3.5-flash-lite"

    fun fallbackModel(p: AiProvider): String = when (p) {
        AiProvider.CLAUDE -> ClaudeClient.DEFAULT_MODEL
        AiProvider.OPENAI -> FALLBACK_OPENAI
        AiProvider.GEMINI -> FALLBACK_GEMINI
        AiProvider.CUSTOM -> ""
    }

    /** Who to ask while [model] is overloaded. Only between the small models, which cost about the same. */
    fun geminiStandby(model: String): String? = when (model.removePrefix("models/")) {
        "gemini-3.5-flash-lite" -> "gemini-3.1-flash-lite"
        "gemini-3.1-flash-lite" -> "gemini-3.5-flash-lite"
        else -> null
    }

    /** A client for [config], or null when not configured. */
    fun clientFor(config: AiConfig): AiClient? {
        if (!config.isConfigured) return null
        val model = config.effectiveModel
        return when (config.provider!!) {
            AiProvider.CLAUDE -> ClaudeClient(config.apiKey, model)
            AiProvider.OPENAI -> RetryingClient(OpenAiCompatClient(config.baseUrl.ifBlank { OPENAI_BASE }, config.apiKey, model, custom = false))
            AiProvider.GEMINI -> RetryingClient(GeminiClient(config.apiKey, model), standby = geminiStandby(model)?.let { GeminiClient(config.apiKey, it) })
            AiProvider.CUSTOM -> RetryingClient(OpenAiCompatClient(config.baseUrl, config.apiKey, model, custom = true, format = config.customFormat))
        }
    }

    /**
     * Models offered for [config] (the provider/key/base URL must be filled in; the model may be blank).
     * Failure carries a typed [AiResult.Failure].
     */
    suspend fun listModels(config: AiConfig): Result<List<AiModel>> {
        val probe = config.copy(model = config.model.ifBlank { "probe" })
        val client = clientFor(probe) ?: return Result.failure(AiException(AiResult.NotConfigured))
        return try { Result.success(ModelRanking.rank(config.provider!!, client.listModels())) } catch (e: AiException) { Result.failure(e) }
    }

    /** A tiny request to check the key/model/URL work end to end. */
    suspend fun test(config: AiConfig): AiResult {
        val client = clientFor(config) ?: return AiResult.NotConfigured
        val schema = SchemaUtil.obj("ok" to SchemaUtil.str())
        return client.complete(
            AiRequest(
                system = "You are a connectivity test. Reply with JSON only.",
                user = "Return {\"ok\":\"yes\"}.",
                schemaName = "ping", schema = schema, maxTokens = 64,
            ),
        )
    }

    /**
     * Default model id for [provider] chosen from a live [ids] list: prefers cheap/fast tiers
     * ("mini"/"flash"/"lite"; "haiku" for Claude), newest-looking first, else the constant fallback.
     */
    fun pickDefaultModel(provider: AiProvider, ids: List<String>): String {
        val bad = listOf("audio", "realtime", "transcribe", "tts", "image", "search", "embedding", "moderation", "codex", "instruct", "vision", "live", "robotics", "computer", "dall", "whisper", "preview", "exp", "thinking", "learnlm", "gemma", "aqa", "veo", "imagen")
        val prefer = when (provider) {
            AiProvider.CLAUDE -> listOf("haiku")
            AiProvider.OPENAI -> listOf("mini", "nano")
            AiProvider.GEMINI -> listOf("flash", "lite")
            AiProvider.CUSTOM -> return ids.firstOrNull().orEmpty()
        }
        val chat = ids.filter { id ->
            val l = id.lowercase()
            bad.none { it in l } && when (provider) {
                AiProvider.OPENAI -> l.startsWith("gpt")
                AiProvider.GEMINI -> l.startsWith("gemini")
                else -> true
            }
        }
        // Undated aliases (no 8-digit or yyyy-mm-dd suffix) first, then higher version numbers.
        fun dated(l: String) = Regex("\\d{4}-\\d{2}-\\d{2}|\\d{8}|-\\d{4}$").containsMatchIn(l)
        fun version(l: String) = Regex("\\d+(\\.\\d+)?").find(l)?.value?.toDoubleOrNull() ?: 0.0
        for (word in prefer) {
            val hits = chat.filter { word in it.lowercase() }
            if (hits.isNotEmpty()) {
                return hits.sortedWith(compareBy<String>({ dated(it.lowercase()) }, { -version(it.lowercase()) }, { it.length })).first()
            }
        }
        return fallbackModel(provider)
    }
}
