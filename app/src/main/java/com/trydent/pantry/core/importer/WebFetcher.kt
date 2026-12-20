package com.trydent.pantry.core.importer

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Result of rendering a page in a real WebView. */
internal class WebPage(val html: String, val finalUrl: String, val cookies: String?, val userAgent: String)

/** Off-screen WebView fallback for sites that block plain HTTP clients. Kept separate so parsing stays JVM-testable. */
internal object WebFetcher {
    @Volatile private var appContext: Context? = null
    private const val TOTAL_MS = 15_000L
    private const val SETTLE_MS = 1_500L
    private const val RECHECK_MS = 1_000L

    fun init(context: Context) { appContext = context.applicationContext }
    fun available() = appContext != null

    /** Blocking; call off the main thread. Returns null if unavailable or nothing usable loaded. */
    @SuppressLint("SetJavaScriptEnabled")
    fun load(url: String, isUsable: (String) -> Boolean): WebPage? {
        val ctx = appContext ?: return null
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        val main = Handler(Looper.getMainLooper())
        val future = CompletableFuture<WebPage?>()
        var web: WebView? = null
        main.post {
            try {
                val wv = WebView(ctx)
                web = wv
                wv.settings.javaScriptEnabled = true
                wv.settings.domStorageEnabled = true
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
                val deadline = System.currentTimeMillis() + TOTAL_MS
                fun poll() {
                    if (future.isDone) return
                    wv.evaluateJavascript("(function(){return document.documentElement.outerHTML})()") { raw ->
                        if (future.isDone) return@evaluateJavascript
                        val html = try { (Json.parseToJsonElement(raw) as? JsonPrimitive)?.content.orEmpty() } catch (_: Exception) { "" }
                        val cur = wv.url ?: url
                        val usable = html.isNotBlank() && isUsable(html)
                        if (usable || System.currentTimeMillis() >= deadline) {
                            future.complete(
                                if (html.isBlank()) null
                                else WebPage(html, cur, CookieManager.getInstance().getCookie(cur), wv.settings.userAgentString),
                            )
                        } else main.postDelayed(::poll, RECHECK_MS)
                    }
                }
                wv.webViewClient = object : WebViewClient() {
                    private var scheduled = false
                    override fun onPageFinished(view: WebView, u: String?) {
                        if (scheduled) return
                        scheduled = true
                        main.postDelayed(::poll, SETTLE_MS)
                    }
                }
                wv.loadUrl(url)
            } catch (e: Throwable) {
                future.complete(null)
            }
        }
        return try {
            future.get(TOTAL_MS + 10_000, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            null
        } finally {
            main.post { try { web?.stopLoading(); web?.destroy() } catch (_: Throwable) {} }
        }
    }
}
