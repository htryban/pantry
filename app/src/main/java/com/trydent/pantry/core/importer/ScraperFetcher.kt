package com.trydent.pantry.core.importer

import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

internal object ScraperFetcher {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    private const val MAX_IMAGE = 10L * 1024 * 1024
    private const val MAX_HTML = 15L * 1024 * 1024

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true).followSslRedirects(true)
            .connectTimeout(20, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    fun fetch(rawUrl: String): ImportedRecipe {
        var url = rawUrl.trim()
        if (!url.contains("://")) url = "https://$url"
        val http = url.toHttpUrlOrNull() ?: throw ImportException("That doesn't look like a valid web address.")
        val req = Request.Builder().url(http)
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        var blocked: ImportException? = null
        var html: String? = null
        var finalUrl = url
        try {
            val r = httpGet(http)
            html = r.first; finalUrl = r.second
        } catch (e: BlockedException) {
            blocked = ImportException(e.message!!)
        } catch (e: ImportException) {
            throw e
        } catch (e: IOException) {
            throw ImportException("Couldn't reach the site. Check your connection and the address.", e)
        }

        var parsed: Parsed? = null
        var failure: ImportException? = blocked
        if (html != null && !looksLikeChallenge(html)) {
            try { parsed = ScrapeParser.parseDocument(html, finalUrl) } catch (e: ImportException) { failure = e }
        }
        var web: WebPage? = null
        if (parsed == null && WebFetcher.available()) {
            web = WebFetcher.load(url) { !looksLikeChallenge(it) }
            if (web != null) {
                try { parsed = ScrapeParser.parseDocument(web.html, web.finalUrl); finalUrl = web.finalUrl } catch (e: ImportException) { failure = failure ?: e }
            }
        }
        if (parsed == null) throw failure ?: ImportException("Couldn't find a recipe on that page.")

        var photo: ByteArray? = null
        for (img in parsed.imageUrls.take(4)) {
            photo = downloadImage(img, finalUrl, web?.cookies, web?.userAgent)
            if (photo != null) break
        }
        return ImportedRecipe(parsed.recipe, photo, parsed.categoryNames)
    }

    private class BlockedException(msg: String) : Exception(msg)

    internal fun looksLikeChallenge(html: String): Boolean {
        if (html.contains("application/ld+json") && html.contains("\"Recipe\"")) return false
        val h = html.take(200_000).lowercase()
        return listOf("just a moment...", "cf-browser-verification", "challenge-platform", "attention required! | cloudflare",
            "enable javascript and cookies to continue", "checking your browser", "_incapsula_", "px-captcha")
            .any { h.contains(it) } && html.length < 150_000
    }

    private fun httpGet(http: okhttp3.HttpUrl): Pair<String, String> {
        val req = Request.Builder().url(http)
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) {
                val msg = when (r.code) {
                    401, 403, 429 -> "The site refused to let Pantry read the page (HTTP ${r.code}). It may block automated access."
                    404, 410 -> "That page wasn't found (HTTP ${r.code})."
                    in 500..599 -> "The site had a server error (HTTP ${r.code}). Try again later."
                    else -> "The site returned HTTP ${r.code}."
                }
                if (r.code in setOf(401, 403, 429, 503)) throw BlockedException(msg) else throw ImportException(msg)
            }
            val body = r.body ?: throw ImportException("The page was empty.")
            val ct = body.contentType()?.toString()?.lowercase().orEmpty()
            if (ct.isNotEmpty() && !ct.contains("html") && !ct.contains("xml") && !ct.startsWith("text/")) {
                throw ImportException("That link isn't a web page (${ct.substringBefore(';')}).")
            }
            val src = body.source()
            src.request(MAX_HTML)
            val bytes = src.buffer.snapshot().toByteArray().let { if (it.size > MAX_HTML) it.copyOf(MAX_HTML.toInt()) else it }
            val cs = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            return String(bytes, cs) to r.request.url.toString()
        }
    }

    /** Returns JPEG bytes, or null if the image can't be fetched/converted. */
    fun downloadImage(imageUrl: String, referer: String, cookies: String? = null, userAgent: String? = null): ByteArray? = try {
        val u = imageUrl.toHttpUrlOrNull() ?: return null
        val req = Request.Builder().url(u).header("User-Agent", userAgent ?: UA).header("Referer", referer)
            .apply { if (!cookies.isNullOrBlank()) header("Cookie", cookies) }
            .header("Accept", "image/jpeg,image/png,image/webp,image/*;q=0.8").build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val body = r.body ?: return null
            if (body.contentLength() > MAX_IMAGE) return null
            val src = body.source()
            src.request(MAX_IMAGE + 1)
            if (src.buffer.size > MAX_IMAGE) return null
            val bytes = src.buffer.snapshot().toByteArray()
            if (bytes.size < 200) null else ImageCodec.ensureJpeg(bytes)
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }
}
