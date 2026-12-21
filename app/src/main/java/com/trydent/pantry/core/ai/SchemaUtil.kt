package com.trydent.pantry.core.ai

import kotlinx.serialization.json.*

/** Small helpers to build and convert JSON Schemas. */
object SchemaUtil {
    fun obj(vararg props: Pair<String, JsonElement>): JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", JsonObject(props.toMap()))
        put("required", JsonArray(props.map { JsonPrimitive(it.first) }))
        put("additionalProperties", false)
    }
    fun str(description: String? = null): JsonObject = buildJsonObject { put("type", "string"); description?.let { put("description", it) } }
    fun num(description: String? = null): JsonObject = buildJsonObject { put("type", "number"); description?.let { put("description", it) } }
    fun int(description: String? = null): JsonObject = buildJsonObject { put("type", "integer"); description?.let { put("description", it) } }
    fun bool(description: String? = null): JsonObject = buildJsonObject { put("type", "boolean"); description?.let { put("description", it) } }
    fun arr(items: JsonElement, description: String? = null): JsonObject = buildJsonObject { put("type", "array"); put("items", items); description?.let { put("description", it) } }
    fun enumOf(values: List<String>, description: String? = null): JsonObject = buildJsonObject {
        put("type", "string"); put("enum", JsonArray(values.map { JsonPrimitive(it) })); description?.let { put("description", it) }
    }

    /**
     * Converts a JSON Schema to Gemini's OpenAPI subset: upper-case type names, drops
     * additionalProperties / $schema / strict-only keywords, turns ["x","null"] into nullable.
     */
    fun toGemini(schema: JsonElement): JsonElement = when (schema) {
        is JsonObject -> buildJsonObject {
            for ((k, v) in schema) {
                when (k) {
                    "additionalProperties", "\$schema", "\$id", "title", "default", "examples", "strict" -> {}
                    "type" -> when (v) {
                        is JsonArray -> {
                            val types = v.map { it.jsonPrimitive.content }
                            val real = types.firstOrNull { it != "null" } ?: "string"
                            put("type", real.uppercase())
                            if ("null" in types) put("nullable", true)
                        }
                        else -> put("type", v.jsonPrimitive.content.uppercase())
                    }
                    "properties" -> put(k, JsonObject((v as JsonObject).mapValues { toGemini(it.value) }))
                    "items" -> put(k, toGemini(v))
                    "anyOf", "oneOf" -> put("anyOf", JsonArray((v as JsonArray).map { toGemini(it) }))
                    else -> put(k, v)
                }
            }
        }
        is JsonArray -> JsonArray(schema.map { toGemini(it) })
        else -> schema
    }

    /** JsonElement -> plain Java objects (Map/List/String/Number/Boolean/null) for SDKs that want them. */
    fun toJava(e: JsonElement): Any? = when (e) {
        is JsonNull -> null
        is JsonObject -> e.mapValues { toJava(it.value) }
        is JsonArray -> e.map { toJava(it) }
        is JsonPrimitive -> if (e.isString) e.content else e.booleanOrNull ?: e.longOrNull ?: e.doubleOrNull ?: e.content
    }
}
