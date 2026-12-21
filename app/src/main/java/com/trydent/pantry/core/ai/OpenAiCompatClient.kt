package com.trydent.pantry.core.ai

import kotlinx.serialization.json.*

/**
 * OpenAI chat-completions client; also used for CUSTOM OpenAI-compatible servers.
 * @param strictSchema OpenAI proper: json_schema with strict=true. Custom servers: false.
 */
class OpenAiCompatClient(
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val custom: Boolean,
    private val format: ResponseFormatMode = ResponseFormatMode.SCHEMA,
    private val http: okhttp3.OkHttpClient = aiHttpClient(if (custom) 120 else 90),
) : AiClient {

    private val base = baseUrl.trim().trimEnd('/')
    private fun headers() = buildMap<String, String> { if (apiKey.isNotBlank()) put("Authorization", "Bearer $apiKey") }

    override suspend fun complete(req: AiRequest): AiResult {
        var mode = if (custom) format else ResponseFormatMode.SCHEMA
        var retried = false
        while (true) {
            val answer = try {
                http.post("$base/chat/completions", headers(), buildBody(req, model, custom, mode))
            } catch (e: java.io.IOException) { return ioFailure(e) }
            if (answer.code == 400 && custom && mode != ResponseFormatMode.NONE && !retried) {
                retried = true; mode = ResponseFormatMode.NONE; continue
            }
            if (answer.code !in 200..299) return httpFailure(answer)
            return parseResponse(answer.body)
        }
    }

    override suspend fun listModels(): List<AiModel> {
        val a = try { http.get("$base/models", headers()) } catch (e: java.io.IOException) { throw AiException(ioFailure(e)) }
        if (a.code !in 200..299) throw AiException(httpFailure(a))
        return parseModels(a.body)
    }

    companion object {
        fun buildBody(req: AiRequest, model: String, custom: Boolean, mode: ResponseFormatMode): JsonObject = buildJsonObject {
            put("model", model)
            put(if (custom) "max_tokens" else "max_completion_tokens", req.maxTokens)
            putJsonArray("messages") {
                // Custom servers get the schema in the prompt too, since structured output isn't guaranteed.
                val system = if (custom) req.system + "\n\n" + schemaPrompt(req) else req.system
                addJsonObject { put("role", "system"); put("content", system) }
                addJsonObject {
                    put("role", "user")
                    if (req.images.isEmpty()) put("content", req.user)
                    else putJsonArray("content") {
                        req.images.forEach { img ->
                            addJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") { put("url", "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(img)) }
                            }
                        }
                        addJsonObject { put("type", "text"); put("text", req.user) }
                    }
                }
            }
            when (mode) {
                ResponseFormatMode.SCHEMA -> putJsonObject("response_format") {
                    put("type", "json_schema")
                    putJsonObject("json_schema") {
                        put("name", req.schemaName); put("schema", req.schema); put("strict", !custom)
                    }
                }
                ResponseFormatMode.JSON_OBJECT -> putJsonObject("response_format") { put("type", "json_object") }
                ResponseFormatMode.NONE -> {}
            }
        }

        fun schemaPrompt(req: AiRequest): String =
            "Reply with a single JSON object only (no prose, no markdown fences) that validates against this JSON Schema:\n" + req.schema

        fun parseResponse(body: String): AiResult {
            val root = runCatching { aiJson.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: return AiResult.BadResponse("The server's reply wasn't JSON.")
            val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: return AiResult.BadResponse(errorMessage(body) ?: "No choices in the reply.")
            val msg = choice["message"]?.jsonObject
            msg?.get("refusal")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { return AiResult.Refused(it) }
            val finish = choice["finish_reason"]?.jsonPrimitive?.contentOrNull
            if (finish == "content_filter") return AiResult.Refused("The reply was blocked by the provider's content filter.")
            val content = msg?.get("content").let { c ->
                when (c) {
                    is JsonPrimitive -> c.contentOrNull
                    is JsonArray -> c.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }
                    else -> null
                }
            }
            val r = badJson(content)
            if (r is AiResult.Failure && finish == "length") return AiResult.BadResponse("The reply was cut off (token limit).")
            return r
        }

        fun parseModels(body: String): List<AiModel> {
            val root = aiJson.parseToJsonElement(body)
            val arr = (root as? JsonObject)?.get("data")?.jsonArray ?: (root as? JsonArray) ?: return emptyList()
            return arr.mapNotNull { (it as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull }.sorted().map { AiModel(it) }
        }
    }
}
