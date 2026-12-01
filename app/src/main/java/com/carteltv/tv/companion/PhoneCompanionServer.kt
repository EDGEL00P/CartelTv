package com.carteltv.tv.companion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.util.Log
import com.carteltv.tv.AppScope
import com.carteltv.tv.R
import com.carteltv.tv.data.network.Connectivity
import com.carteltv.tv.data.network.isHttpUrl
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.Credentials
import com.carteltv.tv.data.provider.Provider
import com.carteltv.tv.data.provider.ProviderType
import com.carteltv.tv.data.setup.SetupCodec
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.ui.components.PhoneTyping
import com.carteltv.tv.voice.VoicePipeline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLServerSocketFactory

/**
 * Zero-dependency LAN Phone Companion web server.
 *
 * Strictly opt-in: runs ONLY while opened in Settings → Configuration Transfer, binds ports
 * 9090–9099, authenticates every request with a constant-time one-time token (`?t=...`),
 * keeps secrets strictly write-only (never echoed back), and lets the operator paste API keys
 * (TMDB, Real-Debrid, TorBox, Simkl), add Stremio addons, or export/restore config codes from a phone.
 *
 * Speaks TLS only. The listener carries API keys and provider passwords, so a plain socket handed them to
 * anything sharing the Wi-Fi; see [tlsFactory] for why the bundled certificate is enough for that.
 */
object PhoneCompanionServer {
    private const val TAG = "PhoneCompanion"
    private const val PORT_START = 9090
    private const val PORT_END = 9099
    private const val MAX_CONCURRENT = 6
    private const val MAX_BODY_BYTES = 256 * 1024
    private const val MAX_HEADERS = 64
    private const val READ_DEADLINE_MS = 10_000L
    private const val REQUEST_DEADLINE_MS = 45_000L

    /** Guards the bundled PKCS#12, not a credential: the APK is public and the key is not an authentication secret. */
    private val P12_PASSWORD = "carteltv".toCharArray()

    /** At most 30 requests a second per phone, as the phone remote's held-key repeat expects. */
    internal const val RATE_LIMIT = 30
    internal const val RATE_WINDOW_MS = 1_000L
    internal const val MAX_TOKEN_FAILS = 10
    internal const val LOCKOUT_MS = 5 * 60_000L

    /** A session the TV started lives this long; after it, the phone must be re-invited. */
    internal const val SESSION_TTL_MS = 4 * 60 * 60 * 1000L

    /** How recently the phone must have talked for the TV to treat it as present (no QR pill). */
    private const val PHONE_LIVE_MS = 2 * 60_000L

    /** SSE heartbeat: state is re-sent this often even when nothing changed. */
    private const val EVENT_HEARTBEAT_MS = 15_000L

    @Volatile var running: Boolean = false
        private set

    @Volatile var activePort: Int = 0
        private set

    @Volatile var sessionToken: String = ""
        private set

    @Volatile private var expiresAtMs = 0L
    private var serverSocket: ServerSocket? = null
    private val inFlight = AtomicInteger(0)
    private val rng = SecureRandom()
    private val guard = ClientGuard(RATE_LIMIT, RATE_WINDOW_MS, MAX_TOKEN_FAILS, LOCKOUT_MS)

    /** The last time an authorized phone request arrived; a live phone needs no QR pill on the TV. */
    @Volatile var lastPhoneSeenMs: Long = 0L
        private set

    /** True while a phone has talked to the server within the last two minutes. */
    fun phoneSeenRecently(nowMs: Long = System.currentTimeMillis()): Boolean = running && nowMs - lastPhoneSeenMs < PHONE_LIVE_MS

    // start/stop share one lock: two concurrent starts would each bind a socket and
    // each launch an accept loop, clobbering the token the first one handed out.
    private val lifecycleLock = Any()

    internal fun isSessionExpired(nowMs: Long = System.currentTimeMillis()): Boolean = running && nowMs >= expiresAtMs

    fun generateToken(): String {
        val alphabet = "abcdefghjkmnpqrstuvwxyz23456789"
        return (1..20).map { alphabet[rng.nextInt(alphabet.length)] }.joinToString("")
    }

    /** Constant-time query token comparison. */
    fun isAuthorized(
        provided: String,
        expected: String,
    ): Boolean {
        if (provided.isBlank() || expected.isBlank()) return false
        return MessageDigest.isEqual(
            provided.toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8),
        )
    }

    /**
     * A request is served only if its Host header names this TV (its LAN address or loopback). A page on another
     * origin that rebinds its DNS name to the TV's address still sends its own name, so it is turned away.
     */
    internal fun isAllowedHost(
        hostHeader: String,
        localIp: String,
    ): Boolean {
        val raw = hostHeader.trim()
        if (raw.isEmpty()) return false
        val host = if (raw.startsWith("[")) raw.substringBefore(']').removePrefix("[") else raw.substringBefore(':')
        return host.equals("localhost", true) || host == "127.0.0.1" || (localIp.isNotBlank() && host == localIp)
    }

    fun activeUrl(): String? {
        if (!running || activePort == 0 || sessionToken.isBlank()) return null
        val ip = Connectivity.lanAddress.value.ifBlank { return null }
        return "https://$ip:$activePort/?t=$sessionToken"
    }

    /**
     * TLS material for the listener. The certificate is self-signed and its key ships in the APK, which is not an
     * authentication secret and does not need to be: every suite Android negotiates is ECDHE, so session keys are
     * ephemeral and a passive observer on the same Wi-Fi cannot read a request even holding this key. That is
     * exactly the exposure a plain listener had (API keys and provider passwords in a request body). It buys
     * nothing against an active man in the middle, so the phone shows the usual local-certificate warning once.
     */
    @Volatile private var factory: SSLServerSocketFactory? = null

    private fun tlsFactory(ctx: Context): SSLServerSocketFactory? {
        factory?.let { return it }
        val made =
            runCatching {
                val store = KeyStore.getInstance("PKCS12")
                ctx.resources.openRawResource(R.raw.companion_tls).use { store.load(it, P12_PASSWORD) }
                val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
                kmf.init(store, P12_PASSWORD)
                SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }.serverSocketFactory
            }.onFailure { Log.w(TAG, "companion TLS unavailable: ${it.javaClass.simpleName}") }
                .getOrNull()
        factory = made
        return made
    }

    fun start(ctx: Context): Int? =
        synchronized(lifecycleLock) {
            if (running) return activePort
            // Listen on the LAN address only, so a VPN or hotspot interface on the same box is not exposed.
            val ip = Connectivity.lanAddress.value.ifBlank { return null }
            // No cleartext fallback: without TLS the listener would carry credentials in the open again.
            val tls = tlsFactory(ctx) ?: return null
            val token = generateToken()
            for (port in PORT_START..PORT_END) {
                val s =
                    runCatching {
                        (tls.createServerSocket() as SSLServerSocket).apply {
                            needClientAuth = false
                            reuseAddress = true
                            bind(InetSocketAddress(InetAddress.getByName(ip), port), 8)
                        }
                    }.getOrNull() ?: continue
                serverSocket = s
                activePort = port
                sessionToken = token
                expiresAtMs = System.currentTimeMillis() + SESSION_TTL_MS
                running = true
                val appCtx = ctx.applicationContext
                AppScope.io.launch { acceptLoop(appCtx, s, token) }
                return port
            }
            return null
        }

    fun stop() {
        synchronized(lifecycleLock) {
            running = false
            activePort = 0
            sessionToken = ""
            runCatching { serverSocket?.close() }
            serverSocket = null
        }
    }

    private fun acceptLoop(
        ctx: Context,
        socket: ServerSocket,
        token: String,
    ) {
        while (running) {
            val client = runCatching { socket.accept() }.getOrNull() ?: break
            if (inFlight.incrementAndGet() > MAX_CONCURRENT) {
                inFlight.decrementAndGet()
                runCatching { client.close() }
                continue
            }
            AppScope.io.launch {
                // soTimeout only bounds a single read; this caps the whole exchange so trickled bytes cannot hold a slot.
                val watchdog =
                    AppScope.io.launch {
                        delay(REQUEST_DEADLINE_MS)
                        runCatching { client.close() }
                    }
                try {
                    client.soTimeout = 15_000
                    handle(ctx, client, token)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "request failed: ${e.javaClass.simpleName}: ${e.message}")
                } finally {
                    watchdog.cancel()
                    runCatching { client.close() }
                    inFlight.decrementAndGet()
                }
            }
        }
    }

    private fun readLine(
        inp: InputStream,
        deadline: Long,
    ): String? {
        val out = ByteArrayOutputStream()
        while (out.size() < 8192) {
            if (System.currentTimeMillis() > deadline) return null
            val b = inp.read()
            if (b < 0) return if (out.size() == 0) null else out.toString("UTF-8")
            if (b == '\n'.code) return out.toString("UTF-8").trimEnd('\r')
            out.write(b)
        }
        return null
    }

    private fun queryParam(
        query: String,
        key: String,
    ): String =
        query
            .split('&')
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter('=')
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            .orEmpty()

    private fun handle(
        ctx: Context,
        client: Socket,
        token: String,
    ) {
        val clientId = client.inetAddress?.hostAddress ?: "unknown"
        if (!guard.allow(clientId)) {
            respond(client, 429, "text/plain", "Too many requests")
            return
        }
        val inp = client.getInputStream().buffered()
        val deadline = System.currentTimeMillis() + READ_DEADLINE_MS
        val requestLine = readLine(inp, deadline) ?: return
        val parts = requestLine.split(' ')
        if (parts.size < 2) return
        val method = parts[0].uppercase()
        val target = parts[1]
        var contentLength = 0
        var headerToken = ""
        var hostHeader = ""
        var headerCount = 0
        while (true) {
            val line = readLine(inp, deadline) ?: return
            if (line.isEmpty()) break
            if (++headerCount > MAX_HEADERS) return
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val name = line.substring(0, colon).trim()
            if (name.equals("content-length", true)) {
                contentLength = line.substring(colon + 1).trim().toIntOrNull() ?: 0
            } else if (name.equals("x-cartel-token", true)) {
                headerToken = line.substring(colon + 1).trim()
            } else if (name.equals("host", true)) {
                hostHeader = line.substring(colon + 1).trim()
            }
        }
        if (!isAllowedHost(hostHeader, Connectivity.lanAddress.value)) {
            respond(client, 403, "text/plain", "Forbidden")
            return
        }
        if (isSessionExpired()) {
            stop()
            respond(client, 403, "text/plain", "Session expired")
            return
        }
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "")
        val provided = headerToken.ifBlank { queryParam(query, "t") }
        if (!isAuthorized(provided, token)) {
            guard.fail(clientId)
            respond(client, 403, "text/plain", "Forbidden")
            return
        }
        lastPhoneSeenMs = System.currentTimeMillis()

        if (method == "GET") {
            when (path) {
                "/" -> {
                    respond(client, 200, "text/html; charset=utf-8", companionHtml, securePageHeaders)
                }

                "/api/state" -> {
                    respond(client, 200, "application/json", stateJson().toString())
                }

                "/api/events" -> {
                    serveEvents(client)
                    return
                }

                "/api/export" -> {
                    val code = SetupCodec.encode(SetupCodec.capture())
                    respond(client, 200, "application/json", JSONObject().put("code", code).toString())
                }

                // The home-screen web-app icon iOS asks for when the page is added.
                "/apple-touch-icon.png" -> {
                    respond(client, 200, "image/png", appIconPng(ctx))
                }

                else -> {
                    respond(client, 404, "text/plain", "Not found")
                }
            }
            return
        }

        if (method != "POST" || contentLength !in 0..MAX_BODY_BYTES) {
            respond(client, 400, "application/json", """{"ok":false,"error":"Invalid request"}""")
            return
        }
        val buf = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            if (System.currentTimeMillis() > deadline) return
            val n = inp.read(buf, read, contentLength - read)
            if (n < 0) break
            read += n
        }
        val json = runCatching { JSONObject(String(buf, 0, read, Charsets.UTF_8)) }.getOrDefault(JSONObject())
        val result = runCatching { handlePost(ctx, path, json) }
        val payload =
            result.fold(
                onSuccess = { msg -> JSONObject().put("ok", true).put("message", msg).toString() },
                onFailure = { err ->
                    // Validation text is written for the phone; anything else is an internal detail.
                    val msg = if (err is IllegalArgumentException) err.message ?: "Invalid request" else "Request failed"
                    JSONObject().put("ok", false).put("error", msg).toString()
                },
            )
        respond(client, 200, "application/json", payload)
    }

    private fun stateJson(): JSONObject =
        JSONObject()
            .put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            .put("tmdbSet", AppPreferences.debrid.tmdbKey.isNotBlank())
            .put("debridSet", AppPreferences.debrid.debridToken.isNotBlank())
            .put("torboxSet", AppPreferences.debrid.torboxToken.isNotBlank())
            .put("simklSet", AppPreferences.simkl.simklClientId.isNotBlank())
            .put("traktSet", AppPreferences.trakt.traktClientId.isNotBlank())
            .put("xtreamSet", AppPreferences.provider.credentials != null)
            .put("watchCountry", AppPreferences.launcher.watchCountry)
            // Live typing mirror: what the focused TV field holds right now, so both screens show the same words.
            .putOpt(
                "typing",
                PhoneTyping.label?.let { label ->
                    JSONObject().put("label", label).put("text", PhoneTyping.text)
                },
            )
            // A sign-in waiting on the phone: open the link, approve, and the TV flips on its own.
            .putOpt(
                "signin",
                SigninRelay.pending()?.let { p ->
                    JSONObject()
                        .put("provider", p.provider)
                        .put("code", p.userCode)
                        .put("url", p.verifyUrl)
                        .put("expiresAt", p.expiresAtMs)
                },
            ).putOpt(
                "signinDone",
                SigninRelay.last()?.let { r ->
                    JSONObject().put("provider", r.provider).put("linked", r.linked).put("at", r.atMs)
                },
            )

    private fun handlePost(
        ctx: Context,
        path: String,
        j: JSONObject,
    ): String =
        when (path) {
            "/api/signin/dismiss" -> {
                SigninRelay.clear()
                "Dismissed"
            }

            "/api/keys" -> {
                var count = 0
                j.optString("tmdb").trim().takeIf { it.isNotBlank() }?.let {
                    AppPreferences.debrid.tmdbKey = it
                    count++
                }
                j.optString("debrid").trim().takeIf { it.isNotBlank() }?.let {
                    AppPreferences.debrid.debridToken = it
                    count++
                }
                j.optString("torbox").trim().takeIf { it.isNotBlank() }?.let {
                    AppPreferences.debrid.torboxToken = it
                    count++
                }
                j.optString("simklClientId").trim().takeIf { it.isNotBlank() }?.let {
                    AppPreferences.simkl.simklClientId = it
                    count++
                }
                j.optString("traktClientId").trim().takeIf { it.isNotBlank() }?.let {
                    AppPreferences.trakt.traktClientId = it
                    count++
                }
                j.optString("traktClientSecret").trim().takeIf { it.isNotBlank() }?.let {
                    AppPreferences.trakt.traktClientSecret = it
                    count++
                }
                require(count > 0) { "No keys provided" }
                "Saved $count vaulted key(s)"
            }

            "/api/xtream" -> {
                val host = j.optString("host").trim()
                val user = j.optString("user").trim()
                val pass = j.optString("pass").trim()
                require(host.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) { "Host, user, and password are required" }
                AppPreferences.provider.saveCredentials(Credentials(host, user, pass))
                "Xtream credentials saved"
            }

            "/api/provider" -> {
                val typeRaw = j.optString("type").trim().ifBlank { "xtream" }
                val type = ProviderType.of(typeRaw)
                val host = j.optString("host").trim()
                require(host.isNotBlank()) { "Host/URL is required" }
                val user = j.optString("user").trim()
                val pass = j.optString("pass").trim()
                when (type) {
                    ProviderType.XTREAM -> {
                        require(user.isNotBlank() && pass.isNotBlank()) { "User and password are required" }
                    }

                    ProviderType.STALKER -> {
                        require(user.isNotBlank()) { "MAC address is required" }
                    }

                    ProviderType.M3U -> { /* host only */ }
                }
                // Build a provider directly preserving the kind (not via saveCredentials which forces XTREAM for new).
                val cleanHost =
                    if (type == ProviderType.XTREAM) {
                        ProviderSession.normalizeHost(host)
                    } else {
                        host.trim()
                    }
                val provider =
                    Provider(
                        id = Provider.newId(),
                        name = Provider.hostLabel(cleanHost),
                        host = cleanHost,
                        user = if (type == ProviderType.M3U) "" else (if (type == ProviderType.STALKER) user.uppercase() else user),
                        pass = if (type == ProviderType.XTREAM) pass else "",
                        type = type.name,
                    )
                AppPreferences.provider.upsertProvider(provider)
                AppPreferences.provider.activeProviderId = provider.id
                ProviderSession.reload()
                "${type.label} provider saved"
            }

            "/api/trakt" -> {
                var count = 0
                j.optString("clientId").trim().takeIf { it.isNotBlank() }?.let {
                    AppPreferences.trakt.traktClientId = it
                    count++
                }
                j.optString("clientSecret").trim().takeIf { it.isNotBlank() }?.let {
                    AppPreferences.trakt.traktClientSecret = it
                    count++
                }
                require(count > 0) { "No Trakt credentials provided" }
                "Saved $count Trakt credential(s)"
            }

            "/api/addon/add" -> {
                val url = j.optString("url").trim()
                require(url.isHttpUrl()) { "Addon URL must start with http" }
                if (AppPreferences.addons.add(url)) "Addon added" else "Addon already installed"
            }

            "/api/import" -> {
                val code = j.optString("code").trim()
                require(code.isNotBlank()) { "Configuration code is empty" }
                SetupCodec.apply(SetupCodec.decode(code))
                "Configuration imported"
            }

            "/api/type" -> {
                val n = PhoneKeys.type(j.optString("text"), j.optInt("del", 0))
                "Typed $n"
            }

            "/api/key" -> {
                PhoneKeys.key(j.optString("key"), PhoneKeys.Action.of(j.optString("action")))
                "OK"
            }

            "/api/voice" -> {
                val text = j.optString("text").trim().take(300)
                require(text.isNotBlank()) { "Say or type a command" }
                // This runs on a dedicated IO worker; the timeout stops a hung recognizer from holding one of the few slots.
                runBlocking {
                    withTimeout(20_000) { VoicePipeline.submit(ctx, text) }
                }
            }

            "/api/prefs" -> {
                if (j.has("watchCountry")) AppPreferences.launcher.watchCountry = j.optString("watchCountry")
                "Preferences updated"
            }

            else -> {
                error("Unknown endpoint")
            }
        }

    private fun reason(status: Int) =
        when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            429 -> "Too Many Requests"
            else -> "Error"
        }

    /**
     * The page may run its own inline script and styles and talk to this server, and nothing
     * else; no other site may frame it.
     */
    private val securePageHeaders =
        "Content-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; " +
            "connect-src 'self'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'\r\n" +
            "X-Frame-Options: DENY\r\n"

    private fun respond(
        client: Socket,
        status: Int,
        contentType: String,
        body: String,
        extraHeaders: String = "",
    ) = respond(client, status, contentType, body.toByteArray(Charsets.UTF_8), extraHeaders)

    private fun respond(
        client: Socket,
        status: Int,
        contentType: String,
        bytes: ByteArray,
        extraHeaders: String = "",
    ) {
        val header =
            "HTTP/1.1 $status ${reason(status)}\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Cache-Control: no-store\r\n" +
                "Referrer-Policy: no-referrer\r\n" +
                "X-Content-Type-Options: nosniff\r\n" +
                extraHeaders +
                "Connection: close\r\n\r\n"
        client.getOutputStream().apply {
            write(header.toByteArray(Charsets.US_ASCII))
            write(bytes)
            flush()
        }
    }

    /** The launcher icon as a 180×180 PNG, cached for the session: iOS's home-screen icon. */
    private fun appIconPng(ctx: Context): ByteArray {
        cachedIcon?.let { return it }
        val d = ctx.getDrawable(R.mipmap.ic_launcher) ?: return ByteArray(0)
        val size = 180
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        d.setBounds(0, 0, size, size)
        d.draw(c)
        val bytes =
            ByteArrayOutputStream().use { bos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 90, bos)
                bos.toByteArray()
            }
        bmp.recycle()
        cachedIcon = bytes
        return bytes
    }

    @Volatile private var cachedIcon: ByteArray? = null

    /**
     * Server-sent events: the live state the moment it changes, then a heartbeat every [EVENT_HEARTBEAT_MS]
     * so a silent LAN or a dead socket is noticed. Ends when the client hangs up, the session expires, or
     * [REQUEST_DEADLINE_MS] passes; the page reconnects on its own (EventSource does that natively).
     */
    private fun serveEvents(client: Socket) {
        val out = client.getOutputStream().buffered()
        val head =
            "HTTP/1.1 200 ${reason(200)}\r\n" +
                "Content-Type: text/event-stream; charset=utf-8\r\n" +
                "Cache-Control: no-store\r\n" +
                "X-Content-Type-Options: nosniff\r\n" +
                "Connection: close\r\n\r\n"
        var seen = -1L
        var wrote = System.currentTimeMillis()
        try {
            out.write(head.toByteArray(Charsets.US_ASCII))
            out.flush()
            while (running && !isSessionExpired() && System.currentTimeMillis() - wrote < REQUEST_DEADLINE_MS) {
                val now = CompanionBus.waitAfter(seen, EVENT_HEARTBEAT_MS)
                val payload = stateJson().toString()
                out.write("data: $payload\n\n".toByteArray(Charsets.UTF_8))
                out.flush()
                seen = now
                wrote = System.currentTimeMillis()
            }
        } catch (_: IOException) {
            // The phone closed the page or dropped off Wi-Fi; the socket is done.
        } finally {
            runCatching { client.close() }
        }
    }
}
