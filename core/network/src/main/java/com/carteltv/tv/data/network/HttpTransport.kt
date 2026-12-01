package com.carteltv.tv.data.network

import android.util.Log
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A streaming HTTP response. Closing the stream releases the underlying connection. */
class HttpResponseStream(
    val code: Int,
    val headers: Map<String, List<String>>,
    val body: InputStream,
) : Closeable {
    override fun close() = body.close()
}

/** Every outbound HTTP call goes through this, so [HttpsUpgradeTransport] can wrap the real client. */
interface HttpTransport {
    fun getBlocking(
        url: String,
        headers: Map<String, String>,
        connectMs: Int,
        readMs: Int,
    ): String

    suspend fun get(
        url: String,
        headers: Map<String, String>,
        connectMs: Int,
        readMs: Int,
    ): String

    suspend fun getBytes(
        url: String,
        headers: Map<String, String>,
        connectMs: Int,
        readMs: Int,
    ): ByteArray

    /** GET that also reports the final URL after redirects, for callers that must persist a canonical transport URL. */
    suspend fun getWithFinalUrl(
        url: String,
        headers: Map<String, String>,
        connectMs: Int,
        readMs: Int,
    ): Pair<String, String> = get(url, headers, connectMs, readMs).let { url to it }

    /** Streaming GET for large payloads (XMLTV, playlists). Caller must close the returned body. */
    suspend fun getStream(
        url: String,
        headers: Map<String, String>,
        connectMs: Int,
        readMs: Int,
    ): HttpResponseStream

    suspend fun request(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String?,
        contentType: String?,
        connectMs: Int,
        readMs: Int,
    ): Pair<Int, String>

    /** Like [request] but also returns response headers, needed for ETag/Last-Modified validators. */
    suspend fun requestFull(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String?,
        contentType: String?,
        connectMs: Int,
        readMs: Int,
    ): Triple<Int, Map<String, List<String>>, String>
}

/** One pooled OkHttp client behind [Net]; per-call timeouts derive from it so connections are shared. */
object OkHttpTransport : HttpTransport {
    // Open-Meteo answers 403 to Android's default "Dalvik/…" agent, so every call identifies the app.
    const val USER_AGENT = "CartelTV/1.0 (Android TV launcher)"

    // Cleartext and older TLS stay allowed: IPTV providers and LAN devices are user-supplied.

    /** Set from Application.onCreate; enables a 50 MB on-disk HTTP cache that honours server cache headers. */
    @Volatile
    var cacheDir: File? = null

    /** Per-request NetMetrics logging is a debug tool; the app turns it on only in debuggable builds. */
    @Volatile
    var logMetrics: Boolean = false

    private val base: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS, ConnectionSpec.CLEARTEXT))
            .eventListenerFactory { if (logMetrics) HttpEventListener() else EventListener.NONE }
            .apply { cacheDir?.let { cache(Cache(File(it, "http"), 50L * 1024 * 1024)) } }
            .build()
    }

    /** Shares the connection pool and dispatcher but not the HTTP cache: Coil keeps its own disk cache. */
    fun imageClient(): OkHttpClient = base.newBuilder().cache(null).build()

    /** For video: the shared pool, without the HTTP cache and per-request logging that suit API calls. */
    fun mediaClient(): OkHttpClient = media

    private val media: OkHttpClient by lazy {
        base
            .newBuilder()
            .cache(null)
            .eventListener(EventListener.NONE)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /** Same pool and timeouts as a normal call, but names resolve through [dns]. */
    fun clientWithDns(
        dns: Dns,
        connectMs: Int,
        readMs: Int,
    ): OkHttpClient = client(connectMs, readMs).newBuilder().dns(dns).build()

    private val clients = ConcurrentHashMap<Long, OkHttpClient>()

    private fun client(
        connectMs: Int,
        readMs: Int,
    ): OkHttpClient =
        clients.getOrPut((connectMs.toLong() shl 32) or readMs.toLong()) {
            base
                .newBuilder()
                .connectTimeout(connectMs.toLong(), TimeUnit.MILLISECONDS)
                .readTimeout(readMs.toLong(), TimeUnit.MILLISECONDS)
                .build()
        }

    private fun build(
        url: String,
        headers: Map<String, String>,
    ): Request.Builder =
        try {
            Request
                .Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .apply { headers.forEach { (k, v) -> header(k, v) } }
        } catch (e: IllegalArgumentException) {
            throw IOException("Invalid request: ${HttpSupport.redact(e.message)}")
        }

    /** Redacts credentials from the URL in every message that can reach the UI or logs. */
    private fun failure(
        url: String,
        started: Long,
        code: Int,
        cause: String?,
        body: String = "",
    ): HttpFailure {
        Log.w(
            "Net",
            "HTTP $code after ${(System.nanoTime() - started) / 1_000_000} ms: ${HttpSupport.redact(url).take(120)} bodyLen=${body.length}",
        )
        return HttpFailure(code, "HTTP $code${cause?.let { ": ${HttpSupport.redact(it)}" }.orEmpty()}")
    }

    private fun <T> Response.readOk(
        url: String,
        started: Long,
        read: (Response) -> T,
    ): T =
        use {
            if (!it.isSuccessful) {
                throw failure(
                    url,
                    started,
                    it.code,
                    it.message,
                    runCatching { it.body?.string().orEmpty() }.getOrDefault(""),
                )
            }
            read(it)
        }

    private fun executeOrFail(
        url: String,
        call: Call,
        started: Long,
    ): Response =
        try {
            call.execute()
        } catch (e: IOException) {
            throw failure(url, started, -1, e.message)
        }

    override fun getBlocking(
        url: String,
        headers: Map<String, String>,
        connectMs: Int,
        readMs: Int,
    ): String {
        // A transient 5xx or a dropped connection does not cost the caller its whole result;
        // a working server's 4xx still fails at once (see HttpRetryPolicy).
        val retry = HttpRetryPolicy()
        while (true) {
            val started = System.nanoTime()
            val call = client(connectMs, readMs).newCall(build(url, headers).build())
            try {
                return executeOrFail(url, call, started).readOk(url, started) { it.body?.string().orEmpty() }
            } catch (e: IOException) {
                val delayMs = retry.nextDelayMs(e) ?: throw e
                // getBlocking runs on a worker thread by contract, so the backoff may block it.
                Thread.sleep(delayMs)
            }
        }
    }

    override suspend fun get(
        url: String,
        headers: Map<String, String>,
        connectMs: Int,
        readMs: Int,
    ): String = fetch(url, headers, connectMs, readMs) { it.body?.string().orEmpty() }

    override suspend fun getBytes(
        url: String,
        headers: Map<String, String>,
        connectMs: Int,
        readMs: Int,
    ): ByteArray = fetch(url, headers, connectMs, readMs) { it.body?.bytes() ?: ByteArray(0) }

    override suspend fun getWithFinalUrl(
        url: String,
        headers: Map<String, String>,
        connectMs: Int,
        readMs: Int,
    ): Pair<String, String> {
        val retry = HttpRetryPolicy()
        while (true) {
            val started = System.nanoTime()
            val call = client(connectMs, readMs).newCall(build(url, headers).build())
            try {
                val response = await(call) { failure(url, started, HttpFailure.NETWORK_FAILURE_CODE, it.message) }
                return withContext(Dispatchers.IO) {
                    val finalUrl = response.request.url.toString()
                    finalUrl to response.readOk(url, started) { it.body?.string().orEmpty() }
                }
            } catch (e: IOException) {
                val delayMs = retry.nextDelayMs(e) ?: throw e
                delay(delayMs)
            }
        }
    }

    private suspend fun <T> fetch(
        url: String,
        headers: Map<String, String>,
        connectMs: Int,
        readMs: Int,
        read: (Response) -> T,
    ): T {
        val retry = HttpRetryPolicy()
        while (true) {
            val started = System.nanoTime()
            val call = client(connectMs, readMs).newCall(build(url, headers).build())
            try {
                val response = await(call) { failure(url, started, HttpFailure.NETWORK_FAILURE_CODE, it.message) }
                // The callback resumes on the caller's dispatcher (often main); draining the body must not happen there.
                return withContext(Dispatchers.IO) { response.readOk(url, started, read) }
            } catch (e: IOException) {
                // delay (not sleep) so a cancelled caller stops mid-backoff instead of retrying.
                val delayMs = retry.nextDelayMs(e) ?: throw e
                delay(delayMs)
            }
        }
    }

    override suspend fun request(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String?,
        contentType: String?,
        connectMs: Int,
        readMs: Int,
    ): Pair<Int, String> {
        // HttpURLConnection turned a GET with a body into a POST; keep that.
        val verb = if (body != null && method.uppercase() in setOf("GET", "HEAD")) "POST" else method.uppercase()
        val payload =
            when {
                body != null -> body.toByteArray().toRequestBody(contentType?.toMediaTypeOrNull())
                verb in setOf("POST", "PUT", "PATCH") -> ByteArray(0).toRequestBody(null)
                else -> null
            }
        return try {
            val call = client(connectMs, readMs).newCall(build(url, headers).method(verb, payload).build())
            withContext(Dispatchers.IO) { await(call) { it }.use { it.code to it.body?.string().orEmpty() } }
        } catch (e: IOException) {
            -1 to HttpSupport.redact(e.message).ifBlank { "error" }
        }
    }

    override suspend fun requestFull(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String?,
        contentType: String?,
        connectMs: Int,
        readMs: Int,
    ): Triple<Int, Map<String, List<String>>, String> {
        val verb = if (body != null && method.uppercase() in setOf("GET", "HEAD")) "POST" else method.uppercase()
        val payload =
            when {
                body != null -> body.toByteArray().toRequestBody(contentType?.toMediaTypeOrNull())
                verb in setOf("POST", "PUT", "PATCH") -> ByteArray(0).toRequestBody(null)
                else -> null
            }
        return try {
            val call = client(connectMs, readMs).newCall(build(url, headers).method(verb, payload).build())
            withContext(Dispatchers.IO) {
                await(call) { it }.use { response ->
                    val hdrs = response.headers.toMultimap()
                    Triple(response.code, hdrs, response.body?.string().orEmpty())
                }
            }
        } catch (e: IOException) {
            Triple(-1, emptyMap(), HttpSupport.redact(e.message).ifBlank { "error" })
        }
    }

    override suspend fun getStream(
        url: String,
        headers: Map<String, String>,
        connectMs: Int,
        readMs: Int,
    ): HttpResponseStream {
        val retry = HttpRetryPolicy()
        while (true) {
            val started = System.nanoTime()
            val call = client(connectMs, readMs).newCall(build(url, headers).build())
            try {
                val response = await(call) { failure(url, started, HttpFailure.NETWORK_FAILURE_CODE, it.message) }
                // The caller reads (and checks) the status from the returned stream, so only a
                // connection-level failure is retried here — a response that arrived is the caller's to judge.
                return HttpResponseStream(
                    code = response.code,
                    headers = response.headers.toMultimap(),
                    body = response.body?.byteStream() ?: ByteArrayInputStream(ByteArray(0)),
                )
            } catch (e: IOException) {
                val delayMs = retry.nextDelayMs(e) ?: throw e
                delay(delayMs)
            }
        }
    }

    /** Suspends on [call]; cancelling the coroutine cancels the request. [onError] maps the IOException to the one thrown. */
    private suspend fun await(
        call: Call,
        onError: (IOException) -> IOException,
    ): Response =
        suspendCancellableCoroutine { cont: CancellableContinuation<Response> ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(
                        call: Call,
                        e: IOException,
                    ) {
                        if (!cont.isCancelled) cont.resumeWithException(onError(e))
                    }

                    override fun onResponse(
                        call: Call,
                        response: Response,
                    ) {
                        if (cont.isCancelled) response.close() else cont.resume(response)
                    }
                },
            )
        }
}

/** OkHttp EventListener that logs per-request timing, cache, and DNS metrics for observability.
 *
 * Logs to Logcat. All timings are off the main thread (OkHttp callbacks run on IO).
 */
class HttpEventListener : EventListener() {
    private val startedAt = ConcurrentHashMap<Call, Long>()

    override fun callStart(call: Call) {
        startedAt[call] = System.nanoTime()
        Log.d(
            "NetMetrics",
            "START ${call.request().method} ${HttpSupport.redact(call.request().url.toString()).take(120)}",
        )
    }

    override fun dnsEnd(
        call: Call,
        domainName: String,
        inetAddressList: List<InetAddress>,
    ) {
        val start = startedAt[call] ?: return
        val dnsMs = (System.nanoTime() - start) / 1_000_000
        Log.d("NetMetrics", "DNS $domainName ${dnsMs}ms (${inetAddressList.size} addrs)")
    }

    override fun responseHeadersEnd(
        call: Call,
        response: Response,
    ) {
        val start = startedAt[call] ?: return
        val ttfbMs = (System.nanoTime() - start) / 1_000_000
        val cache = if (response.cacheResponse != null) "HIT" else "MISS"
        Log.d(
            "NetMetrics",
            "HEADERS ${response.code} ${ttfbMs}ms cache=$cache " +
                "len=${response.body?.contentLength() ?: -1}B url=${HttpSupport.redact(call.request().url.toString()).take(100)}",
        )
    }

    override fun responseBodyEnd(
        call: Call,
        byteCount: Long,
    ) {
        val start = startedAt[call] ?: return
        val totalMs = (System.nanoTime() - start) / 1_000_000
        Log.d("NetMetrics", "COMPLETE ${byteCount}B ${totalMs}ms")
        startedAt.remove(call)
    }
}
