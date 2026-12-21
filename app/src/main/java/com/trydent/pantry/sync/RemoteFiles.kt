package com.trydent.pantry.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One file in the Drive appDataFolder. */
@Serializable
data class RemoteFile(
    val id: String,
    val name: String = "",
    val version: String = "",
    val modifiedTime: String = "",
    val md5Checksum: String? = null,
)

/** The flat file store the sync engine talks to (Drive in production, a fake in tests). */
interface RemoteFiles {
    suspend fun list(): List<RemoteFile>
    suspend fun download(id: String): ByteArray
    suspend fun create(name: String, mime: String, bytes: ByteArray): RemoteFile
    suspend fun update(id: String, mime: String, bytes: ByteArray): RemoteFile
    suspend fun delete(id: String)
}

/** Drive answered with an error status. */
class DriveHttpException(val code: Int, message: String) : IOException(message)

/** Where the Drive client gets access tokens. */
interface TokenSource {
    suspend fun token(): String
    /** The token was turned down (401): the next [token] call must fetch a new one. */
    suspend fun invalidate(token: String)
}

/**
 * Drive v3 REST client for the hidden `appDataFolder` space, over OkHttp. Retries once with a fresh
 * token after 401 and backs off (3 tries) on 429/5xx.
 */
class DriveClient(
    private val tokens: TokenSource,
    private val http: OkHttpClient = defaultHttp,
) : RemoteFiles {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable private data class FileList(val files: List<RemoteFile> = emptyList(), val nextPageToken: String? = null)
    @Serializable private data class About(val user: User? = null) { @Serializable data class User(val emailAddress: String? = null) }

    override suspend fun list(): List<RemoteFile> {
        val out = ArrayList<RemoteFile>()
        var page: String? = null
        do {
            val url = "$API/files?spaces=appDataFolder&pageSize=1000" +
                "&fields=" + enc("nextPageToken,files(id,name,modifiedTime,version,md5Checksum)") +
                (page?.let { "&pageToken=" + enc(it) } ?: "")
            val r = json.decodeFromString(FileList.serializer(), String(send { get(url) }))
            out += r.files
            page = r.nextPageToken
        } while (page != null)
        return out
    }

    override suspend fun download(id: String): ByteArray = send { get("$API/files/$id?alt=media") }

    override suspend fun create(name: String, mime: String, bytes: ByteArray): RemoteFile {
        val meta = """{"name":${kotlinx.serialization.json.JsonPrimitive(name)},"parents":["appDataFolder"]}"""
        val body = MultipartBody.Builder().setType("multipart/related".toMediaType())
            // OkHttp rejects a Content-Type part header; each part's type comes from its body's media type.
            .addPart(meta.toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .addPart(bytes.toRequestBody(mime.toMediaType()))
            .build()
        val url = "$UPLOAD/files?uploadType=multipart&fields=" + enc(FIELDS)
        return json.decodeFromString(RemoteFile.serializer(), String(send { post(url, body) }))
    }

    override suspend fun update(id: String, mime: String, bytes: ByteArray): RemoteFile {
        val url = "$UPLOAD/files/$id?uploadType=media&fields=" + enc(FIELDS)
        return json.decodeFromString(RemoteFile.serializer(), String(send { patch(url, bytes.toRequestBody(mime.toMediaType())) }))
    }

    override suspend fun delete(id: String) {
        try { send { delete("$API/files/$id") } } catch (e: DriveHttpException) { if (e.code != 404) throw e }
    }

    /** The signed-in account's email (needs a scope Drive's about.get accepts), or null. */
    suspend fun accountEmail(): String? = runCatching {
        json.decodeFromString(About.serializer(), String(send { get("$API/about?fields=user(emailAddress)") })).user?.emailAddress
    }.getOrNull()

    // ------------------------------------------------------------ plumbing

    private suspend fun send(build: Request.Builder.() -> Request.Builder): ByteArray = withContext(Dispatchers.IO) {
        var refreshed = false
        var attempt = 0
        while (true) {
            val token = tokens.token()
            val req = Request.Builder().header("Authorization", "Bearer $token").build(build)
            val result = try {
                http.newCall(req).execute().use { resp ->
                    when {
                        resp.isSuccessful -> return@withContext resp.body!!.bytes()
                        else -> resp.code to (resp.body!!.string().take(300))
                    }
                }
            } catch (e: IOException) {
                if (++attempt >= 3) throw e
                delay(1000L * attempt)
                continue
            }
            val (code, text) = result
            when {
                code == 401 && !refreshed -> { refreshed = true; tokens.invalidate(token) }
                (code == 429 || code >= 500) && ++attempt < 3 -> delay(1000L shl attempt)
                else -> throw DriveHttpException(code, "Drive error $code: $text")
            }
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }

    private fun Request.Builder.build(b: Request.Builder.() -> Request.Builder): Request = b(this).build()
    private fun Request.Builder.get(url: String) = url(url).get()
    private fun Request.Builder.post(url: String, body: RequestBody) = url(url).post(body)
    private fun Request.Builder.patch(url: String, body: RequestBody) = url(url).patch(body)
    private fun Request.Builder.delete(url: String) = url(url).delete()
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    companion object {
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        private const val FIELDS = "id,name,modifiedTime,version,md5Checksum"
        private val defaultHttp: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS)
                .build()
        }
    }
}
