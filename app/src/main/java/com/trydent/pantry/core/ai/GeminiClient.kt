package com.trydent.pantry.core.ai

import kotlinx.serialization.json.*

/** Google Gemini generateContent client (REST, key in the x-goog-api-key header). */
class GeminiClient(
    private val apiKey: String,
    private val model: String,
    private val baseUrl: String = DEFAULT_BASE,
    private val http: okhttp3.OkHttpClient = aiHttpClient(90),
) : AiClient {
    private val base = baseUrl.trimEnd('/')
    private fun headers() = mapOf("x-goog-api-key" to apiKey)

    override suspend fun complete(req: AiRequest): AiResult {
        val answer = try {
            http.post("$base/models/${model.removePrefix("models/")}:generateContent", headers(), buildBody(req))
        } catch (e: java.io.IOException) { return ioFailure(e) }
        if (answer.code == 400 && answer.body.contains("API key", ignoreCase = true)) return AiResult.Auth(errorMessage(answer.body) ?: "Invalid API key")
        if (answer.code !in 200..299) return httpFailure(answer)
        return parseResponse(answer.body)
    }

    override suspend fun listModels(): List<AiModel> {
        val a = try { http.get("$base/models?pageSize=200", headers()) } catch (e: java.io.IOException) { throw AiException(ioFailure(e)) }
        if (a.code !in 200..299) throw AiException(httpFailure(a))
        return parseModels(a.body)
    }

    companion object {
        const val DEFAULT_BASE = "https://generativelanguage.googleapis.com/v1beta"

        fun buildBody(req: AiRequest): JsonObject = buildJsonObject {
            putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", req.system) } } }
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        req.images.forEach { img ->
                            addJsonObject {
                                putJsonObject("inlineData") {
                                    put("mimeType", "image/jpeg"); put("data", java.util.Base64.getEncoder().encodeToString(img))
                                }
                            }
                        }
                        addJsonObject { put("text", req.user) }
                    }
                }
            }
            putJsonObject("generationConfig") {
                put("responseMimeType", "application/json")
                put("responseSchema", SchemaUtil.toGemini(req.schema))
                put("maxOutputTokens", req.maxTokens)
            }
        }

        fun parseResponse(body: String): AiResult {
            val root = runCatching { aiJson.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: return AiResult.BadResponse("The server's reply wasn't JSON.")
            root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.contentOrNull?.let {
                return AiResult.Refused("The request was blocked ($it).")
            }
            val cand = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: return AiResult.BadResponse(errorMessage(body) ?: "No candidates in the reply.")
            val finish = cand["finishReason"]?.jsonPrimitive?.contentOrNull
            if (finish in setOf("SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII", "RECITATION", "IMAGE_SAFETY")) {
                return AiResult.Refused("The reply was blocked ($finish).")
            }
            val text = cand["content"]?.jsonObject?.get("parts")?.jsonArray
                ?.filter { it.jsonObject["thought"]?.jsonPrimitive?.booleanOrNull != true }
                ?.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }
            val r = badJson(text)
            if (r is AiResult.Failure && finish == "MAX_TOKENS") return AiResult.BadResponse("The reply was cut off (token limit).")
            return r
        }

        fun parseModels(body: String): List<AiModel> {
            val arr = aiJson.parseToJsonElement(body).jsonObject["models"]?.jsonArray ?: return emptyList()
            return arr.mapNotNull { m ->
                val o = m.jsonObject
                val methods = o["supportedGenerationMethods"]?.jsonArray?.map { it.jsonPrimitive.content }
                if (methods != null && "generateContent" !in methods) return@mapNotNull null
                val id = o["name"]?.jsonPrimitive?.contentOrNull?.removePrefix("models/") ?: return@mapNotNull null
                AiModel(id, o["displayName"]?.jsonPrimitive?.contentOrNull ?: id)
            }.sortedBy { it.id }
        }
    }
}
