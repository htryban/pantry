package com.trydent.pantry.core.importer

import com.trydent.pantry.model.Recipe

/** Owned by the importer agent. Replaces the TODO() bodies; may add files in this package. */

/** A recipe pulled from somewhere, before it is saved. */
data class ImportedRecipe(
    val recipe: Recipe,                       // id fresh UUID; createdAt/updatedAt = now; photo = null
    val photoJpeg: ByteArray? = null,         // downloaded/embedded picture, if any
    val categoryNames: List<String> = emptyList(),
)

class ImportException(message: String, cause: Throwable? = null) : Exception(message, cause)

object RecipeScraper {
    /** Fetch [url] and extract the recipe (blocking; call on Dispatchers.IO). Downloads the main image. */
    fun fetch(url: String): ImportedRecipe = TODO()
    /** Extract from already-fetched HTML (used by tests and by fetch). */
    fun parseHtml(html: String, url: String): Recipe = TODO()
}

object PaprikaImporter {
    /** Read a Paprika export (.paprikarecipes zip of gzipped JSON, or a single .paprikarecipe). */
    fun read(bytes: ByteArray): List<ImportedRecipe> = TODO()
}

object UrlFinder {
    /** First http(s) URL in shared text ("Check this out https://..."), or null. */
    fun find(text: String): String? = TODO()
}
