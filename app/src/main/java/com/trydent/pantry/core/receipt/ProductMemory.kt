package com.trydent.pantry.core.receipt

import com.trydent.pantry.model.PantryLocation
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** A product name the user typed or fixed for a barcode. */
@Serializable
data class RememberedProduct(
    /** 13-digit code. */
    val ean: String,
    val name: String,
    val size: String = "",
    val location: PantryLocation = PantryLocation.PANTRY,
)

@Serializable
private data class MemoryFile(val items: List<RememberedProduct> = emptyList())

/**
 * Names the user typed for barcodes the database doesn't know (or got wrong), kept on this device only so the
 * next scan of the same package needs no typing. Newest last; the oldest are dropped beyond [max]. A missing or
 * corrupt file reads as empty. Safe to call from several threads.
 */
class ProductMemory(private val file: File, private val max: Int = 2000) {
    private val json = Json { ignoreUnknownKeys = true }
    private var entries: LinkedHashMap<String, RememberedProduct>? = null

    @Synchronized
    private fun load(): LinkedHashMap<String, RememberedProduct> = entries ?: LinkedHashMap<String, RememberedProduct>().also { m ->
        runCatching { json.decodeFromString(MemoryFile.serializer(), file.readText()) }
            .getOrNull()?.items?.forEach { if (it.ean.isNotBlank() && it.name.isNotBlank()) m[it.ean] = it }
        entries = m
    }

    @Synchronized
    fun get(ean: String): RememberedProduct? = load()[ean]

    @Synchronized
    fun size(): Int = load().size

    /** Stores [items] (a later one for the same code replaces an earlier one) and writes the file. */
    @Synchronized
    fun remember(items: List<RememberedProduct>) {
        val m = load()
        for (p in items) {
            if (p.ean.isBlank() || p.name.isBlank()) continue
            m.remove(p.ean)              // re-inserted at the end = newest
            m[p.ean] = p.copy(name = p.name.trim())
        }
        while (m.size > max) m.remove(m.keys.first())
        write(m)
    }

    private fun write(m: Map<String, RememberedProduct>) {
        runCatching {
            file.absoluteFile.parentFile?.mkdirs()
            val tmp = File(file.absolutePath + ".tmp")
            tmp.writeText(json.encodeToString(MemoryFile.serializer(), MemoryFile(m.values.toList())))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }
}
