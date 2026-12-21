package com.trydent.pantry.core.ai

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal val aiJson = Json { ignoreUnknownKeys = true; isLenient = true }

internal fun aiHttpClient(readSeconds: Long): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(readSeconds, TimeUnit.SECONDS)
    .writeTimeout(60, TimeUnit.SECONDS)
    .callTimeout(0, TimeUnit.SECONDS)
    .build()

/** A raw HTTP answer. */
internal class HttpAnswer(val code: Int, val body: String)

internal suspend fun OkHttpClient.post(url: String, headers: Map<String, String>, body: JsonObject): HttpAnswer =
    exec(Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }
        .post(body.toString().toRequestBody("application/json".toMediaType())).build())

internal suspend fun OkHttpClient.get(url: String, headers: Map<String, String>): HttpAnswer =
    exec(Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.get().build())

private suspend fun OkHttpClient.exec(req: Request): HttpAnswer = suspendCancellableCoroutine { cont ->
    val call = newCall(req)
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) {
            // Reading the body can fail too (stalled or cut off); without this the caller would wait forever.
            val answer = try { response.use { r -> HttpAnswer(r.code, r.body?.string().orEmpty()) } } catch (e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
                return
            }
            if (cont.isActive) cont.resume(answer)
        }
    })
}

/** Maps a non-2xx answer to a typed failure. */
internal fun httpFailure(a: HttpAnswer): AiResult.Failure {
    val msg = errorMessage(a.body) ?: "HTTP ${a.code}"
    return when {
        a.code == 401 || a.code == 403 -> AiResult.Auth(msg)
        a.code == 404 || a.code == 410 -> AiResult.ModelUnavailable(msg)
        a.code == 400 && ("model_not_found" in a.body || "NOT_FOUND" in a.body) -> AiResult.ModelUnavailable(msg)
        a.code == 429 -> AiResult.RateLimited(msg)
        a.code == 408 || a.code >= 500 -> AiResult.Busy(msg)
        else -> AiResult.BadResponse("HTTP ${a.code}: $msg")
    }
}

internal fun ioFailure(e: Throwable): AiResult.Failure = AiResult.Network(
    when (e) {
        is java.net.SocketTimeoutException -> "The server took too long to answer."
        is java.net.UnknownHostException -> "Can't find the server (${e.message})."
        is javax.net.ssl.SSLException -> "Secure connection failed: ${e.message}"
        else -> e.message ?: e.javaClass.simpleName
    },
)

/** Best-effort extraction of {"error":{"message":..}} / {"error":".."} / {"message":..}. */
internal fun errorMessage(body: String): String? = runCatching {
    val o = aiJson.parseToJsonElement(body).jsonObject
    val e = o["error"]
    when {
        e is JsonObject -> e["message"]?.jsonPrimitive?.contentOrNull
        e != null -> e.jsonPrimitive.contentOrNull
        else -> o["message"]?.jsonPrimitive?.contentOrNull
    }
}.getOrNull()

internal fun badJson(text: String?): AiResult =
    if (text.isNullOrBlank()) AiResult.BadResponse("The model returned an empty reply.")
    else JsonExtract.firstJson(text)?.let { AiResult.Success(it) }
        ?: AiResult.BadResponse("The reply didn't contain JSON: ${text.take(160)}")
