package com.trydent.pantry.core.importer

import com.trydent.pantry.model.Recipe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Base64
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

internal object PaprikaReader {
    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    fun read(bytes: ByteArray): List<ImportedRecipe> {
        val blobs = mutableListOf<ByteArray>()
        try {
            if (bytes.size > 3 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
                    while (true) {
                        val e = zin.nextEntry ?: break
                        if (e.isDirectory) continue
                        blobs += zin.readBytes()
                    }
                }
            } else blobs += bytes
        } catch (e: Exception) {
            throw ImportException("That file isn't a readable Paprika export.", e)
        }
        val out = mutableListOf<ImportedRecipe>()
        var failures = 0
        for (b in blobs) {
            try {
                out += parseOne(gunzipIfNeeded(b))
            } catch (_: Exception) {
                failures++
            }
        }
        if (out.isEmpty()) {
            throw ImportException(if (failures > 0) "No recipes could be read from that file." else "That file contains no recipes.")
        }
        return out
    }

    private fun gunzipIfNeeded(b: ByteArray): ByteArray {
        if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) {
            GZIPInputStream(ByteArrayInputStream(b)).use { g ->
                val o = ByteArrayOutputStream()
                g.copyTo(o)
                return o.toByteArray()
            }
        }
        return b
    }

    private fun JsonObject.s(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim().orEmpty()

    private fun parseOne(raw: ByteArray): ImportedRecipe {
        val o = json.parseToJsonElement(String(raw, Charsets.UTF_8)) as JsonObject
        val uid = o.s("uid").ifBlank { o.s("hash") }
        val id = if (uid.isNotBlank()) UUID.nameUUIDFromBytes("paprika:$uid".toByteArray()).toString() else UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val created = try {
            LocalDateTime.parse(o.s("created").replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (_: Exception) { now }
        val servings = o.s("servings")
        val photo = o.s("photo_data").takeIf { it.isNotBlank() }?.let {
            try { ImageCodec.ensureJpeg(Base64.getMimeDecoder().decode(it)) } catch (_: Exception) { null }
        }
        val cats = (o["categories"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content?.trim() }
            .filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        val recipe = Recipe(
            id = id,
            name = o.s("name"),
            description = o.s("description"),
            ingredients = lines(o.s("ingredients")),
            directions = lines(o.s("directions")),
            notes = o.s("notes"),
            nutrition = o.s("nutritional_info"),
            servings = servings,
            servingsCount = ScrapeParser.firstNumber(servings),
            prepTime = o.s("prep_time"),
            cookTime = o.s("cook_time"),
            totalTime = o.s("total_time"),
            sourceName = o.s("source"),
            sourceUrl = o.s("source_url"),
            imageUrl = o.s("image_url"),
            rating = ((o["rating"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0).coerceIn(0, 5),
            difficulty = o.s("difficulty"),
            createdAt = created,
            updatedAt = now,
        )
        if (recipe.name.isBlank() && recipe.ingredients.isEmpty()) throw ImportException("empty")
        return ImportedRecipe(recipe, photo, cats)
    }

    private fun lines(s: String) = s.split('\n').map { it.replace("\r", "").trim() }.filter { it.isNotEmpty() }

}
