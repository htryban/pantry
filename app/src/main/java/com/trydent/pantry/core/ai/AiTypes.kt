package com.trydent.pantry.core.ai

import kotlinx.serialization.json.JsonObject

/** Supported backends. CUSTOM = any OpenAI-compatible chat-completions server (Hermes, Ollama, LM Studio, llama.cpp...). */
enum class AiProvider(val label: String) {
    CLAUDE("Claude (Anthropic)"),
    OPENAI("OpenAI"),
    GEMINI("Google Gemini"),
    CUSTOM("Custom (OpenAI-compatible)"),
}

/** How the CUSTOM provider asks for JSON. */
enum class ResponseFormatMode {
    /** Send response_format json_schema; on HTTP 400 retry once with [NONE]. */
    SCHEMA,
    /** Send response_format json_object only. */
    JSON_OBJECT,
    /** Send no response_format (the prompt alone asks for JSON). */
    NONE,
}

/**
 * Everything one request needs. [schema] is a JSON Schema (object) describing the expected reply; every
 * property is required and `additionalProperties:false`, which all providers' structured output modes accept.
 */
class AiRequest(
    val system: String,
    val user: String,
    /** JPEG images, sent before the text. */
    val images: List<ByteArray> = emptyList(),
    val schemaName: String,
    val schema: JsonObject,
    val maxTokens: Int = 4096,
)

sealed interface AiResult {
    /** [json] is the model's reply, already extracted to a JSON object/array text. */
    data class Success(val json: String) : AiResult

    sealed interface Failure : AiResult {
        val message: String
    }
    data object NotConfigured : Failure { override val message = "AI is not configured." }
    /** HTTP 401/403: bad or missing key / no access to the model. */
    data class Auth(override val message: String) : Failure
    data class RateLimited(override val message: String) : Failure
    /** HTTP 404 / NOT_FOUND / model_not_found: the chosen model is retired or not offered to this key. */
    data class ModelUnavailable(override val message: String) : Failure
    /** The provider answered, but is overloaded or broken right now (5xx). */
    data class Busy(override val message: String) : Failure
    /** No connection, timeout, DNS, TLS, or a 5xx from the server. */
    data class Network(override val message: String) : Failure
    /** Unparseable / empty / truncated reply, or an unexpected 4xx. */
    data class BadResponse(override val message: String) : Failure
    /** The model declined (safety refusal or content filter). */
    data class Refused(override val message: String) : Failure
}

/** Thrown by [PantryChef] when the underlying request fails; carries the typed failure. */
class AiException(val failure: AiResult.Failure) : Exception(failure.message)

/** One model offered by a provider's list endpoint. */
data class AiModel(val id: String, val label: String = id, val recommended: Boolean = false)

interface AiClient {
    suspend fun complete(req: AiRequest): AiResult

    /** Model ids the key can use. Throws [AiException] on failure. */
    suspend fun listModels(): List<AiModel>
}
