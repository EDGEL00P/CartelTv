package com.carteltv.tv.data.network

import kotlinx.serialization.json.Json
import java.security.MessageDigest

/**
 * Shared JSON codecs, HTTP plumbing, and digest helpers used across every data client.
 * Keeps one instance of each serializer configuration and one HttpURLConnection path.
 */
object HttpSupport {
    val json: Json = Json { ignoreUnknownKeys = true }
    val lenientJson: Json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    fun normalizeBearerToken(raw: String): String = raw.trim().removePrefix("Bearer ").trim()

    fun sha256Hex(input: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(input.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private val SECRET_PARAM =
        Regex(
            "(?i)([?&](?:username|user|password|pass|pwd|api_key|apikey|access_token|refresh_token|token|key|secret|k|t|sig|signature)=)[^&\\s\"']+",
        )

    /** Xtream stream addresses carry the login as two path segments ahead of the stream. */
    private val SECRET_PATH = Regex("(?i)(/(?:live|movie|series|timeshift)/)[^/?\\s\"']+/[^/?\\s\"']+/")

    /** HttpURLConnection puts the full request URL in its messages; strip credentials before they reach UI or logs. */
    fun redact(message: String?): String =
        SECRET_PATH.replace(SECRET_PARAM.replace(message.orEmpty(), "$1[hidden]"), "$1[hidden]/[hidden]/")

    const val CONNECT_MS = 8_000
    const val READ_MS = 15_000

    private val transport: HttpTransport = HttpsUpgradeTransport(OkHttpTransport)

    /** Synchronous GET on the calling thread (for worker threads or inside IO blocks). */
    fun getBlocking(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectMs: Int = CONNECT_MS,
        readMs: Int = READ_MS,
    ): String = transport.getBlocking(url, headers, connectMs, readMs)

    /** Coroutine GET on Dispatchers.IO. Throws on non-2xx or transport errors. */
    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectMs: Int = CONNECT_MS,
        readMs: Int = READ_MS,
    ): String = transport.get(url, headers, connectMs, readMs)

    /** GET that also returns the final URL after redirects, so callers can persist a canonical transport URL. */
    suspend fun getWithFinalUrl(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectMs: Int = CONNECT_MS,
        readMs: Int = READ_MS,
    ): Pair<String, String> = transport.getWithFinalUrl(url, headers, connectMs, readMs)

    /** Coroutine binary GET on Dispatchers.IO (map tiles, images). Throws on non-2xx or transport errors. */
    suspend fun getBytes(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectMs: Int = CONNECT_MS,
        readMs: Int = READ_MS,
    ): ByteArray = transport.getBytes(url, headers, connectMs, readMs)

    /** Coroutine HTTP request returning (statusCode, responseOrErrorBody) without throwing on 4xx/5xx. */
    suspend fun request(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        contentType: String? = null,
        connectMs: Int = 10_000,
        readMs: Int = 30_000,
    ): Pair<Int, String> = transport.request(url, method, headers, body, contentType, connectMs, readMs)

    /** Coroutine HTTP request returning (statusCode, responseHeaders, responseOrErrorBody) without throwing on 4xx/5xx. */
    suspend fun requestFull(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        contentType: String? = null,
        connectMs: Int = 10_000,
        readMs: Int = 30_000,
    ): Triple<Int, Map<String, List<String>>, String> = transport.requestFull(url, method, headers, body, contentType, connectMs, readMs)

    /** Streaming GET for large payloads. Caller must close the returned body. */
    suspend fun getStream(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectMs: Int = 10_000,
        readMs: Int = 30_000,
    ): HttpResponseStream = transport.getStream(url, headers, connectMs, readMs)
}
