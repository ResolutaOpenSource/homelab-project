package com.rackpocket.app.core.net

import com.rackpocket.app.core.model.Endpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The server answered, but with an error status. */
class ApiException(val status: Int, val body: String) : IOException("HTTP $status")

object Net {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
}

/**
 * Thin HTTP helper bound to one [Endpoint] and a fixed set of headers.
 * Every call goes to the primary address first; if that cannot be reached at all,
 * the alternate address (when set) is tried once.
 */
class ApiClient(
    val endpoint: Endpoint,
    private val headers: Map<String, String> = emptyMap(),
    private val http: OkHttpClient = Net.http,
) {
    /** Full URL on the primary address, e.g. for image loaders. */
    fun url(path: String, query: Map<String, String?> = emptyMap()): String =
        build(endpoint.primary, path, query) ?: (endpoint.primary + "/" + path.trimStart('/'))

    /** Performs a request and returns the response body as text. Non-2xx answers throw [ApiException]. */
    suspend fun text(
        method: String,
        path: String,
        query: Map<String, String?> = emptyMap(),
        body: String? = null,
        contentType: String = "application/json",
        extraHeaders: Map<String, String> = emptyMap(),
    ): String = String(bytes(method, path, query, body, contentType, extraHeaders))

    /** Like [text], for answers that are not plain text (for example Docker's framed log stream). */
    suspend fun bytes(
        method: String,
        path: String,
        query: Map<String, String?> = emptyMap(),
        body: String? = null,
        contentType: String = "application/json",
        extraHeaders: Map<String, String> = emptyMap(),
    ): ByteArray = withContext(Dispatchers.IO) {
        var unreachable: IOException? = null
        for (base in listOfNotNull(endpoint.primary, endpoint.alternate)) {
            val url = build(base, path, query) ?: throw IOException("Invalid address: $base")
            val request = Request.Builder().url(url).apply {
                (headers + extraHeaders).forEach { (name, value) -> header(name, value) }
                val payload = body?.toRequestBody(contentType.toMediaType())
                    ?: if (method == "POST" || method == "PUT" || method == "PATCH") "".toRequestBody(null) else null
                method(method, payload)
            }.build()
            try {
                http.newCall(request).execute().use { response ->
                    val data = response.body?.bytes() ?: ByteArray(0)
                    if (!response.isSuccessful) throw ApiException(response.code, String(data).take(500))
                    return@withContext data
                }
            } catch (e: ApiException) {
                throw e
            } catch (e: IOException) {
                unreachable = e
            }
        }
        throw unreachable ?: IOException("No address configured")
    }

    suspend inline fun <reified T> get(path: String, query: Map<String, String?> = emptyMap()): T =
        Net.json.decodeFromString(text("GET", path, query))

    /** Sends [body] (already JSON text, or null) and decodes the JSON answer. */
    suspend inline fun <reified T> send(
        method: String,
        path: String,
        body: String? = null,
        query: Map<String, String?> = emptyMap(),
    ): T = Net.json.decodeFromString(text(method, path, query, body))

    /** Like [send] but ignores whatever comes back. */
    suspend fun fire(method: String, path: String, body: String? = null, query: Map<String, String?> = emptyMap()) {
        text(method, path, query, body)
    }

    private fun build(base: String, path: String, query: Map<String, String?>): String? {
        val start = (base.trimEnd('/') + "/" + path.trimStart('/')).toHttpUrlOrNull() ?: return null
        val builder = start.newBuilder()
        query.forEach { (name, value) -> if (value != null) builder.addQueryParameter(name, value) }
        return builder.build().toString()
    }
}
