package com.trydent.pantry.core.importer

import com.trydent.pantry.model.Recipe

/** Owned by the importer agent. */

/** A recipe pulled from somewhere, before it is saved. */
data class ImportedRecipe(
    val recipe: Recipe,                       // id fresh UUID; createdAt/updatedAt = now; photo = null
    val photoJpeg: ByteArray? = null,         // downloaded/embedded picture, if any
    val categoryNames: List<String> = emptyList(),
)

class ImportException(message: String, cause: Throwable? = null) : Exception(message, cause)

object RecipeScraper {
    /** Call once from Application.onCreate: enables the WebView fallback for sites that block plain HTTP. */
    fun init(context: android.content.Context) = WebFetcher.init(context)

    /** Fetch [url] and extract the recipe (blocking; call on Dispatchers.IO). Downloads the main image. */
    fun fetch(url: String): ImportedRecipe = ScraperFetcher.fetch(url)

    /** Extract from already-fetched HTML (used by tests and by fetch). */
    fun parseHtml(html: String, url: String): Recipe = parse(html, url).recipe

    /** Like [parseHtml] but also returns category names (recipeCategory/recipeCuisine). No photo. */
    fun parse(html: String, url: String): ImportedRecipe {
        val p = ScrapeParser.parseDocument(html, url)
        return ImportedRecipe(p.recipe, null, p.categoryNames)
    }

    /** Candidate image URLs for [html], best first (recipe image, then og:image). */
    fun imageCandidates(html: String, url: String): List<String> =
        ScrapeParser.parseDocument(html, url).imageUrls
}

object PaprikaImporter {
    /** Read a Paprika export (.paprikarecipes zip of gzipped JSON, or a single .paprikarecipe). */
    fun read(bytes: ByteArray): List<ImportedRecipe> = PaprikaReader.read(bytes)
}

object UrlFinder {
    private val URL = Regex("""https?://[^\s<>"'\u201c\u201d]+""", RegexOption.IGNORE_CASE)

    /** First http(s) URL in shared text ("Check this out https://..."), or null. */
    fun find(text: String): String? {
        var u = URL.find(text)?.value ?: return null
        while (u.isNotEmpty()) {
            val last = u.last()
            val strip = when (last) {
                '.', ',', ';', ':', '!', '?', '\'', ']', '}', '>', '\u2019', '\u201d' -> true
                ')' -> !u.contains('(')
                else -> false
            }
            if (strip) u = u.dropLast(1) else break
        }
        return if (u.length > "https://".length - 1 && u.substringAfter("://").isNotEmpty()) u else null
    }
}
