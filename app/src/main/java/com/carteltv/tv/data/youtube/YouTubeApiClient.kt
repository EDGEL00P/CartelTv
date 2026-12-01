package com.carteltv.tv.data.youtube

import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Optional
import java.util.concurrent.TimeUnit

/**
 * YouTubeApiClient — clean-room InnerTube transport and stream engine for CartelTV (see docs/architecture.md): the
 * client identities, visitor data and requests that [YouTubeCatalog] and [YouTubeAccount] are built on, and stream
 * resolution.
 *
 * Extraction ladder:
 *   1. VISIONOS 1.04 (youtubei.googleapis.com) — direct 4K60 adaptive + HLS, no PoToken, no n-sig
 *   2. VISIONOS 1.02 (www.youtube.com) — Flow's web-UA visionOS understudy
 *   3. TV_TIZEN (TVHTML5 5.20260707 + PipePipe remote decoder + PrerollWait) — bypasses 60s visitor walls & label restrictions
 *   4. ANDROID 20.10.38 / IOS 20.10.4 — fallback & live manifests (ANDROID_VR is browse/search only: its streams 403)
 *   5. Visitor re-roll on bot-wall + last-resort demoted retry
 */
object YouTubeApiClient {
    private const val TAG = "CartelTube"
    private const val API_MAIN = "https://www.youtube.com/youtubei/v1/"
    private const val API_GAPIS = "https://youtubei.googleapis.com/youtubei/v1/"
    private const val PIPEPIPE_LATEST_PLAYER = "https://api.pipepipe.dev/decoder/latest-player"
    private const val PIPEPIPE_DECODE = "https://api.pipepipe.dev/decoder/decode"
    private const val PIPEPIPE_UA = "PipePipe/4.9.0"
    private const val DEARROW_THUMB_BASE = "https://dearrow-thumb.ajay.app/api/v1/getThumbnail"

    /** AppPreferences.youtubeMods.youTubeCodec index → mime substring; 0 = automatic (no override). */
    val CODEC_TAGS = listOf<String?>(null, "avc1", "vp9", "av01")
    val CODEC_LABELS = listOf("Automatic", "H.264", "VP9", "AV1")

    private val VISITOR_PATTERN = Regex("^Cg[ts]")
    private val N_PARAM_REGEX = Regex("([?&])n=([^&]+)")
    private val CPN_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private val rng = SecureRandom()

    internal data class Identity(
        val idKey: String,
        val name: String,
        val clientId: String,
        val version: String,
        val ua: String,
        val apiBase: String = API_MAIN,
        val deviceMake: String? = null,
        val model: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val androidSdkVersion: Int? = null,
        val platform: String? = null,
        val clientScreen: String? = null,
        val apiFormatVersion: String = "1",
        val sendOriginHeaders: Boolean = false,
        val loginSupported: Boolean = false,
    )

    private val CLIENT_VISIONOS_APP =
        Identity(
            idKey = "VISIONOS",
            name = "VISIONOS",
            clientId = "101",
            version = "1.04",
            ua = YouTubeRequestPolicy.UA_VISIONOS_APP,
            apiBase = API_GAPIS,
            deviceMake = "Apple",
            model = "RealityDevice17,1",
            osName = "visionOS",
            osVersion = "26.6.0.23O770",
            platform = "MOBILE",
            clientScreen = "WATCH",
            apiFormatVersion = "2",
            loginSupported = false,
        )

    private val CLIENT_VISIONOS_WEB =
        Identity(
            idKey = "VISIONOS",
            name = "VISIONOS",
            clientId = "101",
            version = "1.02",
            ua = YouTubeRequestPolicy.UA_VISIONOS_WEB,
            apiBase = API_MAIN,
            deviceMake = "Apple",
            model = "RealityDevice17,1",
            osName = "visionOS",
            osVersion = "26.5.23O471",
            loginSupported = false,
        )

    private val CLIENT_TV_TIZEN =
        Identity(
            idKey = "TVHTML5",
            name = "TVHTML5",
            clientId = "7",
            version = "5.20260707",
            ua = YouTubeRequestPolicy.UA_TV_TIZEN,
            apiBase = API_MAIN,
            deviceMake = "Samsung",
            model = "SmartTV",
            osName = "Tizen",
            osVersion = "2.4.0",
            sendOriginHeaders = true,
            loginSupported = false,
        )

    internal val CLIENT_ANDROID_VR =
        Identity(
            idKey = "ANDROID_VR",
            name = "ANDROID_VR",
            clientId = "28",
            version = "1.65.10",
            ua = YouTubeRequestPolicy.UA_ANDROID_VR,
            apiBase = API_MAIN,
            deviceMake = "Oculus",
            model = "Quest 3",
            osName = "Android",
            osVersion = "12L",
            androidSdkVersion = 32,
            loginSupported = false,
        )

    internal val CLIENT_ANDROID =
        Identity(
            idKey = "ANDROID",
            name = "ANDROID",
            clientId = "3",
            version = "20.10.38",
            ua = YouTubeRequestPolicy.UA_ANDROID,
            apiBase = API_MAIN,
            osName = "Android",
            osVersion = "11",
            androidSdkVersion = 30,
            loginSupported = true,
        )

    private val CLIENT_IOS =
        Identity(
            idKey = "IOS",
            name = "IOS",
            clientId = "5",
            version = "20.10.4",
            ua = YouTubeRequestPolicy.UA_IOS,
            apiBase = API_MAIN,
            deviceMake = "Apple",
            model = "iPhone16,2",
            osName = "iPhone",
            osVersion = "18.3.2.22D82",
            loginSupported = false,
        )

    internal val CLIENT_WEB =
        Identity(
            idKey = "WEB",
            name = "WEB",
            clientId = "1",
            version = "2.20260805.01.00",
            ua = YouTubeRequestPolicy.UA_WEB,
            apiBase = API_MAIN,
            platform = "DESKTOP",
            sendOriginHeaders = true,
            loginSupported = false,
        )

    private val FAST_CLIENTS = listOf(CLIENT_VISIONOS_APP, CLIENT_VISIONOS_WEB)
    private val FALLBACK_CLIENTS = listOf(CLIENT_ANDROID, CLIENT_IOS)

    private val visitorMutex = Mutex()

    @Volatile private var visitorData: String? = null

    @Volatile private var visitorGeneration: Int = 0

    private val pipePipeMutex = Mutex()

    @Volatile private var ppPlayerId: String? = null

    @Volatile private var ppSts: Int? = null

    @Volatile private var ppExpiryMs: Long = 0L

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val VISITOR_WALLED_CLIENTS = setOf("VISIONOS")

    val clientGate =
        YouTubeClientGate(
            onGated = { gatedClient ->
                if (gatedClient in VISITOR_WALLED_CLIENTS) {
                    visitorData = null
                    visitorGeneration++
                }
            },
        )

    fun reportStreamDenied(url: String?): StreamDenialKind = clientGate.reportDenied(url)

    internal val json get() = HttpSupport.json
    internal val client by lazy {
        OkHttpClient
            .Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            // Force HTTP/1.1: over H2 the Shield box sheds DATA-frame EOS and
            // YouTube answers 400 "parsing terminated" (seen live 2026-11-20).
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }
    private val postMedia = "application/json".toMediaType()

    /** Why a video will not play, read from the answer every client gives it. */
    enum class YouTubeBlock {
        /** YouTube asked to confirm this is not a bot: a fresh visitor id can clear it. */
        BOT_WALL,
        SIGN_IN,
        AGE_RESTRICTED,
        GEO_BLOCKED,
        PRIVATE,
        REMOVED,
        MEMBERS_ONLY,
        /** An upcoming or just-ended premiere, or a live stream that is not on air. */
        PREMIERE,
        NOT_AVAILABLE,
    }

    /** A resolve either plays or says why it cannot. */
    sealed interface YouTubeResolution {
        data class Playable(val streams: YouTubeStreams) : YouTubeResolution

        data class Blocked(val reason: YouTubeBlock) : YouTubeResolution
    }

    /** What the ladder has learned while it walks: a permanent block ends it, a bot wall is retried once. */
    private class Refusal {
        var block: YouTubeBlock? = null
        var botWall = false
    }

    /**
     * Reads `playabilityStatus` into a reason. An age gate and a bot wall both answer LOGIN_REQUIRED, so the
     * reason is what separates them: only the bot wall is worth minting another visitor id for.
     */
    private fun blockOf(
        status: String?,
        reason: String?,
    ): YouTubeBlock {
        val r = reason.orEmpty().lowercase()
        return when {
            status == "LIVE_STREAM_OFFLINE" || "premiere" in r -> YouTubeBlock.PREMIERE
            "age-restricted" in r || "age restricted" in r || "your age" in r -> YouTubeBlock.AGE_RESTRICTED
            "country" in r -> YouTubeBlock.GEO_BLOCKED
            "private" in r -> YouTubeBlock.PRIVATE
            "removed" in r || "deleted" in r -> YouTubeBlock.REMOVED
            "members" in r -> YouTubeBlock.MEMBERS_ONLY
            status == "LOGIN_REQUIRED" && ("bot" in r || "unusual traffic" in r) -> YouTubeBlock.BOT_WALL
            status == "LOGIN_REQUIRED" -> YouTubeBlock.SIGN_IN
            else -> YouTubeBlock.NOT_AVAILABLE
        }
    }

    /** Reasons no other client can change: the video itself is gone, gated or not on air. */
    private fun endsLadder(reason: YouTubeBlock): Boolean =
        reason == YouTubeBlock.PRIVATE ||
            reason == YouTubeBlock.REMOVED ||
            reason == YouTubeBlock.AGE_RESTRICTED ||
            reason == YouTubeBlock.GEO_BLOCKED ||
            reason == YouTubeBlock.MEMBERS_ONLY ||
            reason == YouTubeBlock.PREMIERE

    private fun refuse(
        status: String?,
        reason: String?,
        refusal: Refusal,
    ) {
        val block = blockOf(status, reason)
        if (block == YouTubeBlock.BOT_WALL) {
            refusal.botWall = true
            return
        }
        if (endsLadder(block) && refusal.block == null) refusal.block = block
    }

    data class YouTubeStreams(
        val title: String,
        val videoUrl: String?,
        val audioUrl: String?,
        val muxedUrl: String?,
        val itag: String?,
        val userAgent: String = CLIENT_VISIONOS_APP.ua,
        val hlsUrl: String? = null,
        val isLive: Boolean = false,
        val clientName: String = "",
        /** Provider-classified stream details for the in-player stream-info card. */
        val classifications: Map<String, String> = emptyMap(),
        val viewCount: String? = null,
        val channelId: String? = null,
        /** Absolute upload instant from the player's microformat, when present. */
        val publishedAt: Long = 0L,
        /** Timed-text tracks offered for a recorded video. */
        val captions: List<YouTubeCaption> = emptyList(),
    )

    internal data class FormatCandidate(
        val itag: String,
        val url: String,
        val mimeType: String,
        val height: Int,
        val fps: Int,
        val bitrate: Int,
        val width: Int = 0,
        val isDefaultAudio: Boolean = false,
        val audioTrackId: String? = null,
        val audioTrackName: String? = null,
        val isOriginalAudio: Boolean = false,
        val isDrc: Boolean = false,
        val isHdr: Boolean = false,
    )

    /**
     * Pure adaptive video selector: respects quality cap (using short-side qualityClass for
     * vertical Shorts), prefers SDR over HDR when equal height exists, and prefers Shield
     * HW-decoded codecs (AVC1 > VP9 > AV1).
     */
    internal fun pickBestVideo(
        formats: List<FormatCandidate>,
        maxHeight: Int,
        preferredCodec: String? = null,
    ): FormatCandidate? {
        if (maxHeight <= 0) return null

        fun qualityClass(f: FormatCandidate): Int = if (f.width > 0 && f.height > 0) minOf(f.width, f.height) else f.height

        val eligible =
            formats.filter {
                it.mimeType.startsWith("video/", ignoreCase = true) &&
                    it.url.isNotBlank() &&
                    (qualityClass(it) <= 0 || qualityClass(it) <= maxHeight)
            }
        if (eligible.isEmpty()) return null

        fun codecRank(mime: String): Int {
            val m = mime.lowercase()
            if (preferredCodec != null && (preferredCodec in m || (preferredCodec == "vp9" && "vp09" in m))) return 4
            return when {
                "avc1" in m -> 3
                "vp9" in m || "vp09" in m -> 2
                "av01" in m -> 0
                else -> 1
            }
        }
        return eligible.maxWithOrNull(
            compareBy<FormatCandidate>(
                { qualityClass(it) },
                { if (it.isHdr) 0 else 1 },
                { codecRank(it.mimeType) },
                { it.fps },
                { it.bitrate },
            ),
        )
    }

    /**
     * Pure adaptive audio selector: selects original / default / preferred-language track
     * before ranking codec (AAC 140 > Opus 251 > 139) and bitrate, preventing multi-audio
     * videos from playing a random foreign dub.
     */
    internal fun pickBestAudio(
        formats: List<FormatCandidate>,
        preferredLang: String = "en",
    ): FormatCandidate? {
        val eligible =
            formats.filter {
                it.mimeType.startsWith("audio/", ignoreCase = true) && it.url.isNotBlank()
            }
        if (eligible.isEmpty()) return null

        val nonDubbedPool = selectPreferredAudioPool(eligible, preferredLang)

        fun audioRank(f: FormatCandidate): Int =
            when (f.itag) {
                "140" -> 3
                "251" -> 2
                "139" -> 1
                else -> if ("mp4a" in f.mimeType.lowercase()) 2 else 1
            }
        return nonDubbedPool.maxWithOrNull(
            compareBy<FormatCandidate>(
                { if (it.isDrc) 0 else 1 },
                { audioRank(it) },
                { it.bitrate },
            ),
        )
    }

    private fun selectPreferredAudioPool(
        eligible: List<FormatCandidate>,
        preferredLang: String,
    ): List<FormatCandidate> {
        // Single-track videos carry no audioTrack metadata at all.
        if (eligible.all { it.audioTrackId.isNullOrBlank() && it.audioTrackName.isNullOrBlank() }) {
            return eligible
        }
        val originals = eligible.filter { it.isOriginalAudio }
        if (originals.isNotEmpty()) return originals

        val defaults = eligible.filter { it.isDefaultAudio }
        if (defaults.isNotEmpty()) return defaults

        val lang = preferredLang.trim().lowercase()
        if (lang.isNotEmpty()) {
            val langHits =
                eligible.filter { f ->
                    val base = f.audioTrackId?.substringBefore('.')?.lowercase() ?: return@filter false
                    base == lang || base.startsWith("$lang-")
                }
            if (langHits.isNotEmpty()) return langHits
        }

        val untagged = eligible.filter { it.audioTrackId.isNullOrBlank() }
        return untagged.ifEmpty { eligible }
    }

    internal fun generateCpn(): String =
        buildString(16) {
            repeat(16) { append(CPN_ALPHABET[rng.nextInt(CPN_ALPHABET.length)]) }
        }

    internal suspend fun ensureVisitorData(forceFresh: Boolean = false): String? =
        withContext(Dispatchers.IO) {
            if (!forceFresh) {
                visitorData?.takeIf { it.isNotBlank() }?.let { return@withContext it }
            }
            visitorMutex.withLock {
                if (!forceFresh) {
                    visitorData?.takeIf { it.isNotBlank() }?.let { return@withLock it }
                }
                val minted = mintVisitorData()
                if (minted != null) {
                    visitorData = minted
                    visitorGeneration++
                }
                minted
            }
        }

    /** The visitor data held now, without waiting; when there is none, one is minted in the background for later requests. */
    internal fun currentVisitorData(): String? {
        val held = visitorData?.takeIf { it.isNotBlank() }
        if (held == null) bgScope.launch { ensureVisitorData() }
        return held
    }

    private fun mintVisitorData(): String? =
        suspendRunCatching {
            val body =
                "{\"context\":{\"client\":{\"clientName\":\"${CLIENT_WEB.name}\"," +
                    "\"clientVersion\":\"${CLIENT_WEB.version}\",\"hl\":\"en\",\"gl\":\"US\"}}}"
            val req =
                Request
                    .Builder()
                    .url("${API_MAIN}visitor_id?prettyPrint=false")
                    .post(body.toRequestBody(postMedia))
                    .header("User-Agent", CLIENT_WEB.ua)
                    .header("X-YouTube-Client-Name", CLIENT_WEB.clientId)
                    .header("X-YouTube-Client-Version", CLIENT_WEB.version)
                    .header("X-Origin", "https://www.youtube.com")
                    .header("Referer", "https://www.youtube.com/")
                    .build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@suspendRunCatching null
                val root = json.parseToJsonElement(r.body?.string() ?: return@suspendRunCatching null).jsonObject
                root
                    .obj("responseContext")
                    ?.str("visitorData")
                    ?.takeIf { VISITOR_PATTERN.containsMatchIn(it) }
            }
        }.getOrNull()

    private fun buildClientBody(
        id: Identity,
        vd: String?,
        extraMember: String,
    ): String {
        val extras =
            buildString {
                id.deviceMake?.let { append(",\"deviceMake\":\"$it\"") }
                id.model?.let { append(",\"deviceModel\":\"$it\"") }
                id.osName?.let { append(",\"osName\":\"$it\"") }
                id.osVersion?.let { append(",\"osVersion\":\"$it\"") }
                id.androidSdkVersion?.let { append(",\"androidSdkVersion\":$it") }
                id.platform?.let { append(",\"platform\":\"$it\"") }
                id.clientScreen?.let { append(",\"clientScreen\":\"$it\"") }
                vd?.takeIf { it.isNotBlank() }?.let { append(",\"visitorData\":\"$it\"") }
                append(",\"hl\":\"en\",\"gl\":\"US\"")
            }
        return "{\"context\":{\"client\":{\"clientName\":\"${id.name}\",\"clientVersion\":\"${id.version}\"$extras}}," +
            "\"contentCheckOk\":true,\"racyCheckOk\":true,\"prettyPrint\":false,$extraMember}"
    }

    internal suspend fun post(
        route: String,
        extraBody: String,
        id: Identity,
        attachAuth: Boolean = false,
        vd: String? = null,
        extraQuery: String = "",
    ): JsonObject? =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val body = buildClientBody(id, vd, extraBody)
                val tok = if (attachAuth && id.loginSupported) YouTubeSession.accessOrRefresh() else null
                val url = "${id.apiBase}$route?prettyPrint=false$extraQuery"
                val req =
                    Request
                        .Builder()
                        .url(url)
                        .post(body.toRequestBody(postMedia))
                        .header("User-Agent", id.ua)
                        .header("X-Goog-Api-Format-Version", id.apiFormatVersion)
                        .header("X-YouTube-Client-Name", id.clientId)
                        .header("X-YouTube-Client-Version", id.version)
                        .apply {
                            if (id.sendOriginHeaders) {
                                header("X-Origin", "https://www.youtube.com")
                                header("Referer", "https://www.youtube.com/")
                            }
                            vd?.takeIf { it.isNotBlank() }?.let { header("X-Goog-Visitor-Id", it) }
                            if (tok != null) header("Authorization", "Bearer $tok")
                        }.build()
                client.newCall(req).execute().use { r ->
                    val txt = r.body?.string()
                    android.util.Log.d(TAG, "POST $route/${id.name} -> ${r.code} len=${txt?.length}")
                    if (r.code == 401 && tok != null) {
                        YouTubeSession.invalidateAccessToken()
                    }
                    if (!r.isSuccessful) {
                        android.util.Log.e(TAG, "POST $route/${id.name} HTTP ${r.code} len=${txt?.length}")
                        return@suspendRunCatching null
                    }
                    val rootObj = json.parseToJsonElement(txt ?: return@suspendRunCatching null).jsonObject
                    rootObj.obj("playabilityStatus")?.str("status")?.takeIf { it != "OK" }?.let { st ->
                        val reason = rootObj.obj("playabilityStatus")?.str("reason")
                        android.util.Log.w(TAG, "PLAYER $route/${id.name} status=$st reason=$reason")
                    }
                    rootObj
                }
            }.onFailure {
                android.util.Log.e(TAG, "POST $route/${id.name} threw", it)
            }.getOrNull()
        }

    // ── stream resolution — cascade ──

    /** The streams for [videoId], or null when it will not play; [resolveOrBlocked] also says why. */
    suspend fun resolve(
        videoId: String,
        forceFresh: Boolean = false,
    ): YouTubeStreams? = (resolveOrBlocked(videoId, forceFresh) as? YouTubeResolution.Playable)?.streams

    /**
     * Resolves [videoId] to streams, or names the reason it will not play. A reason no other client can change —
     * an age gate, a geo block, a private or removed video, a premiere — ends the ladder at the first client that
     * reports it instead of being asked again of every client behind it.
     */
    suspend fun resolveOrBlocked(
        videoId: String,
        forceFresh: Boolean = false,
    ): YouTubeResolution =
        withContext(Dispatchers.IO) {
            // Nothing but a video id reaches the player request: a playlist id, a watch link or any other string
            // an add-on handed over would be sent as it stands and refused by every client in turn.
            val id =
                YouTubeVideoId.normalize(videoId)
                    ?: return@withContext YouTubeResolution.Blocked(YouTubeBlock.NOT_AVAILABLE)
            // Use cached visitorData; mint in background if missing. Don't block playback
            // on a separate visitor_id round-trip.
            val vd =
                if (forceFresh) {
                    ensureVisitorData(forceFresh = true)
                } else {
                    (
                        visitorData ?: run {
                            this@YouTubeApiClient.bgScope.launch { ensureVisitorData() }
                            null
                        }
                    )
                }
            val refusal = Refusal()

            walkLadder(id, vd, refusal)?.let { return@withContext YouTubeResolution.Playable(it) }

            // Bot wall at /player: re-roll visitorData once and retry the ladder cleanly.
            if (refusal.botWall) {
                android.util.Log.w(TAG, "Bot wall at /player for $id — rerolling visitorData")
                clientGate.clear()
                val freshVd = ensureVisitorData(forceFresh = true)
                walkLadder(id, freshVd, refusal)?.let { return@withContext YouTubeResolution.Playable(it) }
            }

            YouTubeResolution.Blocked(
                refusal.block ?: if (refusal.botWall) YouTubeBlock.BOT_WALL else YouTubeBlock.NOT_AVAILABLE,
            )
        }

    private suspend fun walkLadder(
        videoId: String,
        vd: String?,
        refusal: Refusal,
    ): YouTubeStreams? {
        // 1) Fast direct clients (VISIONOS 1.04 + 1.02) — parallelized for speed; the player
        //    streams their adaptive HLS manifest, which is the reliable delivery.
        val fastUngated = FAST_CLIENTS.filterNot { clientGate.isGated(it.idKey) }
        if (fastUngated.size > 1) {
            val results =
                kotlinx.coroutines.coroutineScope {
                    fastUngated
                        .map { id ->
                            async { tryDirectClient(videoId, id, vd, refusal) }
                        }.map { it.await() }
                }
            results.firstOrNull { it != null }?.let { return it }
            if (refusal.block != null) return null
        } else {
            for (id in fastUngated) {
                tryDirectClient(videoId, id, vd, refusal)?.let { return it }
            }
        }

        if (refusal.block != null) return null

        // 2) Durable TV_TIZEN path (solves visitor walls #921 and label/kids restrictions #1292)
        if (!clientGate.isGated(CLIENT_TV_TIZEN.idKey)) {
            tryTizenClient(videoId, vd, refusal)?.let { return it }
        }

        if (refusal.block != null) return null

        // 3) Fallback direct clients (ANDROID, IOS)
        val fallbackUngated = FALLBACK_CLIENTS.filterNot { clientGate.isGated(it.idKey) }
        for (id in fallbackUngated) {
            tryDirectClient(videoId, id, vd, refusal)?.let { return it }
        }

        if (refusal.block != null) return null

        // 4) Last resort: retry demoted direct clients rather than giving up completely
        val demoted = (FAST_CLIENTS + FALLBACK_CLIENTS).filter { clientGate.isGated(it.idKey) }
        for (id in demoted) {
            tryDirectClient(videoId, id, vd, refusal)?.let { return it }
        }

        return null
    }

    private suspend fun tryDirectClient(
        videoId: String,
        id: Identity,
        vd: String?,
        refusal: Refusal,
    ): YouTubeStreams? {
        val cpn = generateCpn()
        val extraQuery = if (id.apiBase == API_GAPIS) "&id=${URLEncoder.encode(videoId, "UTF-8")}" else ""
        val root =
            post(
                route = "player",
                extraBody = "\"videoId\":${JsonPrimitive(videoId)},\"cpn\":\"$cpn\"",
                id = id,
                attachAuth = id.loginSupported,
                vd = vd,
                extraQuery = extraQuery,
            ) ?: return null

        val ps = root.obj("playabilityStatus")
        val status = ps?.str("status")
        if (status != "OK") {
            refuse(status, ps?.str("reason"), refusal)
            return null
        }

        return buildStreams(root, videoId, id, cpn)
    }

    /**
     * Flow's TizenStreamResolver: TVHTML5 5.20260707 + PipePipe remote decoder API
     * (signatureTimestamp, signatureCipher batch solve, n-param batch solve, PrerollWait).
     */
    private suspend fun tryTizenClient(
        videoId: String,
        vd: String?,
        refusal: Refusal,
    ): YouTubeStreams? {
        val (playerId, sts) = ensurePipePipePlayer() ?: return null
        val cpn = generateCpn()
        val extra =
            "\"videoId\":${JsonPrimitive(videoId)},\"cpn\":\"$cpn\"," +
                "\"playbackContext\":{\"contentPlaybackContext\":{\"signatureTimestamp\":$sts}}"
        val answeredStart = System.currentTimeMillis()
        val root =
            post(
                route = "player",
                extraBody = extra,
                id = CLIENT_TV_TIZEN,
                attachAuth = false,
                vd = vd,
            ) ?: return null

        val ps = root.obj("playabilityStatus")
        val status = ps?.str("status")
        if (status != "OK") {
            refuse(status, ps?.str("reason"), refusal)
            return null
        }

        val sd = root.obj("streamingData") ?: return null
        val rawAdaptive = sd.arr("adaptiveFormats").orEmpty().mapNotNull { it as? JsonObject }
        if (rawAdaptive.isEmpty()) return null

        val ciphers =
            rawAdaptive.associateWith { o ->
                YouTubeSignatureCipher.parse(o.str("signatureCipher") ?: o.str("cipher"))
            }
        val sigs = ciphers.values.mapNotNull { it?.signature }.distinct()
        val solvedSigs = if (sigs.isNotEmpty()) pipePipeDecode(playerId, "sig", sigs) else emptyMap()

        val signedPairs =
            rawAdaptive.mapNotNull { o ->
                val rawUrl = o.str("url")
                val resolvedUrl =
                    when {
                        !rawUrl.isNullOrBlank() -> rawUrl
                        else -> ciphers[o]?.let { c -> solvedSigs[c.signature]?.let { c.signedUrl(it) } }
                    } ?: return@mapNotNull null
                o to resolvedUrl
            }
        if (signedPairs.isEmpty()) return null

        val rawNs = signedPairs.mapNotNull { (_, u) -> YouTubeStreamDenial.queryParam(u, "n") }.distinct()
        val solvedNs = if (rawNs.isNotEmpty()) pipePipeDecode(playerId, "n", rawNs) else emptyMap()

        val candidates =
            signedPairs.mapNotNull { (o, u) ->
                val nRaw = YouTubeStreamDenial.queryParam(u, "n")
                val finalUrl =
                    if (nRaw != null) {
                        val dec = solvedNs[nRaw] ?: return@mapNotNull null
                        u.replaceFirst(N_PARAM_REGEX, "$1n=${URLEncoder.encode(dec, "UTF-8")}")
                    } else {
                        u
                    }
                toFormatCandidate(o, YouTubeStreamDenial.appendParamIfMissing(finalUrl, "cpn", cpn))
            }

        val maxHeight = qualityCapForPref()
        val effectiveCap = if (maxHeight == 0) 360 else maxHeight
        val bestV = pickBestVideo(candidates, effectiveCap, CODEC_TAGS.getOrNull(AppPreferences.youtubeMods.youTubeCodec)) ?: return null
        val bestA = pickBestAudio(candidates) ?: return null

        val prerollMs = YouTubePrerollWait.of(root["adPlacements"] as? JsonArray)
        val elapsed = System.currentTimeMillis() - answeredStart
        val waitMs = prerollMs - elapsed
        if (waitMs > 0) {
            android.util.Log.d(TAG, "TV_TIZEN preroll wait ${waitMs}ms for $videoId")
            delay(waitMs)
        }

        val details = root.obj("videoDetails")
        val title = details?.str("title") ?: videoId
        val viewCount = details?.str("viewCount")?.takeIf { it.isNotBlank() }
        val channelId = details?.str("channelId")?.takeIf { it.isNotBlank() }
        val publishedAt =
            parsePublishDate(
                root.obj("microformat")?.obj("playerMicroformatRenderer")?.str("publishDate")
                    ?: root.obj("microformat")?.obj("playerMicroformatRenderer")?.str("uploadDate"),
            )
        android.util.Log.i(TAG, "Resolved $videoId via TV_TIZEN (${bestV.height}p, itag=${bestV.itag}+${bestA.itag})")
        return YouTubeStreams(
            title = title,
            videoUrl = bestV.url,
            audioUrl = bestA.url,
            muxedUrl = null,
            itag = "${bestV.itag} (${bestV.height}p${if (bestV.fps > 30) bestV.fps else ""})",
            userAgent = CLIENT_TV_TIZEN.ua,
            hlsUrl = sd.str("hlsManifestUrl"),
            isLive = false,
            clientName = CLIENT_TV_TIZEN.name,
            classifications =
                buildMap {
                    put("Delivery", "Adaptive (split A/V)")
                    put("Client", CLIENT_TV_TIZEN.name)
                    put("Quality", "${bestV.height}p${if (bestV.fps > 30) " ${bestV.fps}fps" else ""}")
                    if (bestV.isHdr) put("HDR", "Yes")
                },
            viewCount = viewCount,
            channelId = channelId,
            publishedAt = publishedAt,
            captions = parseCaptionTracks(root),
        )
    }

    private fun buildStreams(
        root: JsonObject,
        videoId: String,
        id: Identity,
        cpn: String,
    ): YouTubeStreams? {
        val sd = root.obj("streamingData") ?: return null
        val details = root.obj("videoDetails")
        val title = details?.str("title") ?: videoId
        val viewCount = details?.str("viewCount")?.takeIf { it.isNotBlank() }
        val channelId = details?.str("channelId")?.takeIf { it.isNotBlank() }
        val publishedAt =
            parsePublishDate(
                root.obj("microformat")?.obj("playerMicroformatRenderer")?.str("publishDate")
                    ?: root.obj("microformat")?.obj("playerMicroformatRenderer")?.str("uploadDate"),
            )
        val hlsUrl = sd.str("hlsManifestUrl")?.takeIf { it.isNotBlank() }
        val isLive = (details?.str("isLive") == "true") && (details.str("isPostLiveDvr") != "true")

        if (isLive) {
            if (hlsUrl == null) return null
            android.util.Log.i(TAG, "Resolved LIVE $videoId via ${id.name} (HLS)")
            return YouTubeStreams(
                title = title,
                videoUrl = null,
                audioUrl = null,
                muxedUrl = null,
                itag = "LIVE · HLS",
                userAgent = id.ua,
                hlsUrl = hlsUrl,
                isLive = true,
                clientName = id.name,
                classifications = mapOf("Delivery" to "HLS (live)", "Client" to id.name),
                viewCount = viewCount,
                channelId = channelId,
                publishedAt = publishedAt,
            )
        }

        val muxedObjs = sd.arr("formats").orEmpty().mapNotNull { it as? JsonObject }
        val adaptiveObjs = sd.arr("adaptiveFormats").orEmpty().mapNotNull { it as? JsonObject }

        val adaptive =
            adaptiveObjs.mapNotNull { o ->
                val rawUrl = o.str("url")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                toFormatCandidate(o, YouTubeStreamDenial.appendParamIfMissing(rawUrl, "cpn", cpn))
            }
        val muxed =
            muxedObjs.mapNotNull { o ->
                val rawUrl = o.str("url")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                toFormatCandidate(o, YouTubeStreamDenial.appendParamIfMissing(rawUrl, "cpn", cpn))
            }

        val maxHeight = qualityCapForPref()
        val bestMuxed = muxed.maxWithOrNull(compareBy<FormatCandidate>({ it.height }, { it.bitrate }))
        // When user selected "360p Single" (maxHeight == 0) and this client ships no muxed
        // format (VISIONOS), fall back gracefully to 360p adaptive rather than failing.
        val adaptiveCap = if (maxHeight == 0 && bestMuxed == null) 360 else maxHeight
        val bestV = pickBestVideo(adaptive, adaptiveCap, CODEC_TAGS.getOrNull(AppPreferences.youtubeMods.youTubeCodec))
        val bestA = if (bestV != null) pickBestAudio(adaptive) else null

        if ((bestV == null || bestA == null) && bestMuxed == null && hlsUrl == null) {
            return null
        }

        val chosenV = if (bestV != null && bestA != null) bestV else null
        val chosenA = if (chosenV != null) bestA else null

        android.util.Log.i(
            TAG,
            "Resolved $videoId via ${id.name}/${id.version}: v=${chosenV?.itag}(${chosenV?.height}p) " +
                "a=${chosenA?.itag}(${chosenA?.audioTrackName ?: "default"}) muxed=${bestMuxed?.itag} hls=${hlsUrl != null}",
        )
        return YouTubeStreams(
            title = title,
            videoUrl = chosenV?.url,
            audioUrl = chosenA?.url,
            muxedUrl = bestMuxed?.url,
            itag =
                chosenV?.let { "${it.itag} (${it.height}p${if (it.fps > 30) it.fps else ""})" }
                    ?: bestMuxed?.let { "${it.itag} (${it.height}p)" }
                    ?: if (hlsUrl != null) "HLS" else null,
            userAgent = id.ua,
            hlsUrl = hlsUrl,
            isLive = false,
            clientName = id.name,
            classifications =
                buildMap {
                    put(
                        "Delivery",
                        when {
                            chosenV != null -> "Adaptive (split A/V)"
                            bestMuxed != null -> "Muxed progressive"
                            else -> "HLS"
                        },
                    )
                    put("Client", id.name)
                    chosenV?.let {
                        put("Quality", "${it.height}p${if (it.fps > 30) " ${it.fps}fps" else ""}")
                        if (it.isHdr) put("HDR", "Yes")
                    }
                },
            viewCount = viewCount,
            channelId = channelId,
            publishedAt = publishedAt,
            captions = parseCaptionTracks(root),
        )
    }

    /** Player microformat publishDate (ISO 8601 with offset) → epoch ms; 0 when absent. */
    private fun parsePublishDate(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        return suspendRunCatching {
            java.time.OffsetDateTime
                .parse(raw)
                .toInstant()
                .toEpochMilli()
        }.getOrDefault(0L)
    }

    private fun qualityCapForPref(): Int =
        when (AppPreferences.youtubeMods.youTubeQuality.coerceIn(0, 2)) {
            1 -> 720

            2 -> 0

            // Uncapped up to 8K: pickBestVideo simply takes the best format the
            // video ships, so 4K and 8K are reached whenever YouTube offers them.
            else -> 4320
        }

    private fun toFormatCandidate(
        o: JsonObject,
        url: String,
    ): FormatCandidate {
        val audioTrack = o.obj("audioTrack")
        val trackId = audioTrack?.str("id")
        val trackName = audioTrack?.str("displayName")
        val isDefault = audioTrack?.str("audioIsDefault") == "true"
        val isOriginal =
            isDefault ||
                (trackName?.contains("original", ignoreCase = true) == true) ||
                (trackId?.endsWith(".4") == true)
        val isDrc =
            o.str("isDrc") == "true" ||
                (o.str("xtags")?.contains("drc=1") == true)
        val qualityLabel = o.str("qualityLabel").orEmpty()
        val isHdr = qualityLabel.contains("HDR", ignoreCase = true)
        return FormatCandidate(
            itag = o.str("itag") ?: "",
            url = url,
            mimeType = o.str("mimeType") ?: "",
            height = o.str("height")?.toIntOrNull() ?: 0,
            fps = o.str("fps")?.toIntOrNull() ?: 30,
            bitrate = o.str("bitrate")?.toIntOrNull() ?: 0,
            width = o.str("width")?.toIntOrNull() ?: 0,
            isDefaultAudio = isDefault,
            audioTrackId = trackId,
            audioTrackName = trackName,
            isOriginalAudio = isOriginal,
            isDrc = isDrc,
            isHdr = isHdr,
        )
    }

    // ── PipePipe remote decoder (TV_TIZEN sig & n-param solver) ──

    /** Pre-warm PipePipe decoder player ID at app startup so TV_TIZEN path is fast. */
    suspend fun preWarmPipePipe() {
        suspendRunCatching { ensurePipePipePlayer() }
    }

    private suspend fun ensurePipePipePlayer(): Pair<String, Int>? =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val cachedId = ppPlayerId
            val cachedSts = ppSts
            if (cachedId != null && cachedSts != null && now < ppExpiryMs) {
                return@withContext cachedId to cachedSts
            }
            pipePipeMutex.withLock {
                val id2 = ppPlayerId
                val sts2 = ppSts
                if (id2 != null && sts2 != null && System.currentTimeMillis() < ppExpiryMs) {
                    return@withLock id2 to sts2
                }
                suspendRunCatching {
                    val req =
                        Request
                            .Builder()
                            .url(PIPEPIPE_LATEST_PLAYER)
                            .header("User-Agent", PIPEPIPE_UA)
                            .build()
                    client.newCall(req).execute().use { r ->
                        if (!r.isSuccessful) return@suspendRunCatching null
                        val obj = json.parseToJsonElement(r.body?.string() ?: return@suspendRunCatching null).jsonObject
                        val pid = obj.str("player")?.takeIf { it.isNotBlank() } ?: return@suspendRunCatching null
                        val sts = obj.str("signatureTimestamp")?.toIntOrNull() ?: return@suspendRunCatching null
                        ppPlayerId = pid
                        ppSts = sts
                        ppExpiryMs = System.currentTimeMillis() + 24L * 60L * 60L * 1000L
                        pid to sts
                    }
                }.getOrNull()
            }
        }

    private suspend fun pipePipeDecode(
        playerId: String,
        paramName: String,
        values: List<String>,
    ): Map<String, String> =
        withContext(Dispatchers.IO) {
            if (values.isEmpty()) return@withContext emptyMap()
            suspendRunCatching {
                val joined = values.joinToString(",") { URLEncoder.encode(it, "UTF-8") }
                val req =
                    Request
                        .Builder()
                        .url("$PIPEPIPE_DECODE?player=$playerId&$paramName=$joined")
                        .header("User-Agent", PIPEPIPE_UA)
                        .build()
                client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return@suspendRunCatching emptyMap()
                    val root = json.parseToJsonElement(r.body?.string() ?: return@suspendRunCatching emptyMap()).jsonObject
                    val data =
                        root
                            .arr("responses")
                            ?.firstOrNull()
                            ?.obj()
                            ?.obj("data")
                            ?: return@suspendRunCatching emptyMap()
                    val out = LinkedHashMap<String, String>(values.size)
                    for (v in values) {
                        data.str(v)?.takeIf { it.isNotBlank() }?.let { out[v] = it }
                    }
                    out
                }
            }.getOrDefault(emptyMap())
        }

    // ── SponsorBlock — privacy-preserving 4-char SHA-256 prefix ──

    data class Segment(
        val startSec: Double,
        val endSec: Double,
        val category: String,
        val action: String = "skip",
    )

    private val SB_LABEL =
        mapOf(
            "sponsor" to "sponsor",
            "selfpromo" to "self-promo",
            "intro" to "intro",
            "outro" to "outro",
            "interaction" to "nag",
            "filler" to "filler",
            "music_offtopic" to "off-topic",
            "preview" to "preview",
        )

    fun label(category: String) = SB_LABEL[category] ?: category

    suspend fun sponsorSegments(
        videoId: String,
        categories: List<String>,
    ): List<Segment> =
        withContext(Dispatchers.IO) {
            val cats = categories.joinToString(",", "[", "]") { "\"$it\"" }
            val actions = "[\"skip\",\"mute\",\"full\"]"
            val hashPrefix = HttpSupport.sha256Hex(videoId).take(4)
            val hashUrl =
                "https://sponsor.ajay.app/api/skipSegments/$hashPrefix?categories=" +
                    URLEncoder.encode(cats, "UTF-8") +
                    "&actionTypes=" + URLEncoder.encode(actions, "UTF-8")

            val fromHash =
                suspendRunCatching {
                    client.newCall(Request.Builder().url(hashUrl).build()).execute().use { r ->
                        if (!r.isSuccessful) return@suspendRunCatching null
                        parseSponsorSegmentsHashed(videoId, r.body?.string().orEmpty())
                    }
                }.getOrNull()
            if (fromHash != null) return@withContext fromHash

            suspendRunCatching {
                val directUrl =
                    "https://sponsor.ajay.app/api/skipSegments?videoID=$videoId&categories=" +
                        URLEncoder.encode(cats, "UTF-8") +
                        "&actionTypes=" + URLEncoder.encode(actions, "UTF-8")
                client.newCall(Request.Builder().url(directUrl).build()).execute().use { r ->
                    if (!r.isSuccessful) return@suspendRunCatching emptyList()
                    parseSponsorSegmentsArray(json.parseToJsonElement(r.body?.string().orEmpty()).jsonArray)
                }
            }.getOrDefault(emptyList())
        }

    internal fun parseSponsorSegmentsHashed(
        videoId: String,
        rawJson: String,
    ): List<Segment> {
        val arr = suspendRunCatching { json.parseToJsonElement(rawJson).jsonArray }.getOrNull() ?: return emptyList()
        val entry = arr.firstOrNull { it.obj()?.str("videoID") == videoId }?.obj() ?: return emptyList()
        val segs = entry["segments"] as? JsonArray ?: return emptyList()
        return parseSponsorSegmentsArray(segs)
    }

    private fun parseSponsorSegmentsArray(arr: JsonArray): List<Segment> =
        arr
            .mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val seg = o["segment"] as? JsonArray ?: return@mapNotNull null
                if (seg.size < 2) return@mapNotNull null
                val action = o.str("actionType") ?: "skip"
                if (action != "skip" && action != "mute" && action != "full") return@mapNotNull null
                val start = (seg[0] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
                val end = (seg[1] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
                Segment(
                    startSec = start,
                    endSec = end,
                    category = o.str("category") ?: "segment",
                    action = action,
                )
            }.sortedBy { it.startSec }

    // ── DeArrow — real sponsor.ajay.app/api/branding/<sha256_4> API ──

    private val deArrowCache =
        object : LinkedHashMap<String, Optional<Pair<String, String>>>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Optional<Pair<String, String>>>?) = size > 512
        }

    /** Returns (title, thumbnailUrl) overrides, or null when the crowd has none. Transient failures are not cached. */
    suspend fun deArrow(videoId: String): Pair<String, String>? {
        synchronized(deArrowCache) { deArrowCache[videoId] }?.let { return it.orElse(null) }
        val fetched =
            withContext(Dispatchers.IO) {
                suspendRunCatching {
                    val prefix = HttpSupport.sha256Hex(videoId).take(4)
                    val url = "https://sponsor.ajay.app/api/branding/$prefix"
                    val req = Request.Builder().url(url).build()
                    client.newCall(req).execute().use { r ->
                        when {
                            r.isSuccessful -> Optional.ofNullable(parseDeArrowBranding(videoId, r.body?.string().orEmpty()))
                            r.code == 404 -> Optional.empty()
                            else -> null
                        }
                    }
                }.getOrNull()
            }
        if (fetched != null) synchronized(deArrowCache) { deArrowCache[videoId] = fetched }
        return fetched?.orElse(null)
    }

    internal fun parseDeArrowBranding(
        videoId: String,
        rawJson: String,
    ): Pair<String, String>? {
        val root = suspendRunCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val entry = root.obj(videoId) ?: return null
        val title =
            entry
                .arr("titles")
                .orEmpty()
                .firstOrNull { t ->
                    val o = t.obj() ?: return@firstOrNull false
                    val votes = o.str("votes")?.toIntOrNull() ?: 0
                    val locked = o.str("locked") == "true"
                    (votes >= 0 || locked) && !o.str("title").isNullOrBlank()
                }?.obj()
                ?.str("title")
                .orEmpty()

        val thumbEntry =
            entry
                .arr("thumbnails")
                .orEmpty()
                .firstOrNull { th ->
                    val o = th.obj() ?: return@firstOrNull false
                    val original = o.str("original") == "true"
                    val votes = o.str("votes")?.toIntOrNull() ?: 0
                    val locked = o.str("locked") == "true"
                    !original && (votes >= 0 || locked) && o.str("timestamp") != null
                }?.obj()
        val thumbUrl =
            thumbEntry
                ?.str("timestamp")
                ?.let { ts ->
                    "$DEARROW_THUMB_BASE?videoID=$videoId&time=$ts"
                }.orEmpty()

        return if (title.isNotBlank() || thumbUrl.isNotBlank()) title to thumbUrl else null
    }

    // YouTube TV sign-in uses YouTube's own OAuth endpoints (same family as youtube.com/activate),
    // not Google Cloud's device-flow consent screen. This avoids OAuth publishing/verification for
    // public users while still returning a normal refresh token we use as Bearer on InnerTube calls.
    private const val OAUTH_DEVICE = "https://www.youtube.com/o/oauth2/device/code"
    private const val OAUTH_TOKEN = "https://www.youtube.com/o/oauth2/token"
    private const val OAUTH_SCOPE_TV = "http://gdata.youtube.com https://www.googleapis.com/auth/youtube-paid-content"

    // YouTube's device endpoint rejects youtube-paid-content for a developer's own client with
    // invalid_scope; the plain YouTube scope is what such a client can be granted.
    private const val OAUTH_SCOPE_CONFIGURED = "https://www.googleapis.com/auth/youtube"
    private const val OAUTH_GRANT_DEVICE = "http://oauth.net/grant_type/device/1.0"
    private const val TV_PAGE_URL = "https://www.youtube.com/tv"

    // Optional override: supply your own OAuth client in app-private storage. The client
    // read from the YouTube TV page is tried first because YouTube allowlists it for the TV scopes; the
    // configured pair is the fallback for when that page changes shape.
    private val CONFIG_CLIENT_ID: String get() = AppPreferences.youtubeMods.youTubeClientId
    private val CONFIG_CLIENT_SECRET: String get() = AppPreferences.youtubeMods.youTubeClientSecret

    private data class OAuthClient(
        val id: String,
        val secret: String,
        /** True for the client read from YouTube's TV page, which YouTube allowlists for the TV scopes. */
        val tv: Boolean,
    )

    @Volatile private var cachedOAuthClient: OAuthClient? = null
    private val oauthClientMutex = Mutex()

    /** True when a developer-supplied OAuth client is available as a fallback. */
    private val usesConfiguredOAuthClient: Boolean
        get() = CONFIG_CLIENT_ID.isNotBlank() && CONFIG_CLIENT_SECRET.isNotBlank()

    private fun String.unescapeJsonLiteral(): String = replace("\\/", "/").replace("\\u0026", "&").replace("\\u003d", "=")

    /**
     * The TV page writes its clients as `clientId:"…apps.googleusercontent.com",u:"…"`; older builds
     * wrote JSON with quoted keys. Both key spellings and both orders are read, and a client without a
     * secret beside it is skipped, so the first usable pair is the one returned.
     */
    private fun extractTvOAuthClient(raw: String): Pair<String, String>? {
        val ids = Regex("\"?clientId\"?\\s*:\\s*\"([^\"]+\\.apps\\.googleusercontent\\.com)\"").findAll(raw)
        for (match in ids) {
            val id = match.groupValues[1].unescapeJsonLiteral()
            val secret =
                Regex("\"?clientId\"?\\s*:\\s*\"${Regex.escape(id)}\"\\s*,\\s*\"?(?:clientSecret|u)\"?\\s*:\\s*\"([^\"]+)\"")
                    .find(raw)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?: Regex("\"?(?:clientSecret|u)\"?\\s*:\\s*\"([^\"]+)\"\\s*,\\s*\"?clientId\"?\\s*:\\s*\"${Regex.escape(id)}\"")
                        .find(raw)
                        ?.groupValues
                        ?.getOrNull(1)
            if (!secret.isNullOrBlank()) return id to secret.unescapeJsonLiteral()
        }
        return null
    }

    private suspend fun resolveOAuthClient(): OAuthClient? {
        cachedOAuthClient?.let { return it }
        return oauthClientMutex.withLock {
            cachedOAuthClient?.let { return@withLock it }
            val fetched =
                suspendRunCatching {
                    val req =
                        Request
                            .Builder()
                            .url(TV_PAGE_URL)
                            .header("User-Agent", YouTubeRequestPolicy.UA_TV_TIZEN)
                            .header("Accept-Language", "en-US,en;q=0.9")
                            .build()
                    client.newCall(req).execute().use { r ->
                        if (!r.isSuccessful) return@use null
                        val body = r.body?.string().orEmpty()
                        extractTvOAuthClient(body)
                    }
                }.getOrNull()
            val client =
                fetched?.let { (id, secret) -> OAuthClient(id, secret, tv = true) }
                    ?: if (usesConfiguredOAuthClient) OAuthClient(CONFIG_CLIENT_ID, CONFIG_CLIENT_SECRET, tv = false) else null
            if (client != null) cachedOAuthClient = client
            client
        }
    }

    data class DeviceCode(
        val deviceCode: String,
        val userCode: String,
        val verifyUrl: String,
        /**
         * The URL to encode in the QR and show for "scan or enter". Prefers Google's
         * `verification_url_with_code` so a scan lands straight on the approval screen with the
         * code already attached; falls back to `verification_url` + `?user_code=` so scanning never
         * drops the viewer on a bare page that dead-ends. [verifyUrl] stays the plain site for display.
         */
        val scanUrl: String = verifyUrl,
        /** How long Google keeps the code alive (seconds); polling must run at least this long. */
        val expiresInSec: Long = 1800,
        /** Minimum seconds between token polls. */
        val intervalSec: Long = 5,
    )

    suspend fun beginLogin(): DeviceCode? =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val oauth = resolveOAuthClient() ?: return@suspendRunCatching null
                val form =
                    okhttp3.FormBody
                        .Builder()
                        .add("client_id", oauth.id)
                        .add("scope", if (oauth.tv) OAUTH_SCOPE_TV else OAUTH_SCOPE_CONFIGURED)
                        .add(
                            "device_id",
                            java.util.UUID
                                .randomUUID()
                                .toString(),
                        ).add("model_name", "CartelTV")
                        .build()
                val req =
                    Request
                        .Builder()
                        .url(OAUTH_DEVICE)
                        .post(form)
                        .build()
                client.newCall(req).execute().use { r ->
                    val body = r.body?.string().orEmpty()
                    if (!r.isSuccessful) {
                        android.util.Log.w(TAG, "Login begin HTTP ${r.code}")
                        return@suspendRunCatching null
                    }
                    val o = json.parseToJsonElement(body).jsonObject
                    val deviceCode = o.str("device_code") ?: return@suspendRunCatching null
                    val userCode = o.str("user_code") ?: ""
                    val verifyUrl = o.str("verification_url") ?: "https://www.youtube.com/activate"
                    val scanUrl =
                        o.str("verification_url_complete")
                            ?: o.str("verification_url_with_code")
                            ?: if (userCode.isNotBlank()) "$verifyUrl?user_code=$userCode" else verifyUrl
                    android.util.Log.i(TAG, "Login begin ok expires=${o.str("expires_in")}s interval=${o.str("interval")}s")
                    DeviceCode(
                        deviceCode = deviceCode,
                        userCode = userCode,
                        verifyUrl = verifyUrl,
                        scanUrl = scanUrl,
                        expiresInSec = o.str("expires_in")?.toLongOrNull() ?: 1800,
                        intervalSec = o.str("interval")?.toLongOrNull() ?: 5,
                    )
                }
            }.getOrNull()
        }

    /** What one poll of the device-code grant answered. */
    sealed interface LoginPoll {
        data class Granted(
            val refreshToken: String,
        ) : LoginPoll

        /** Not approved yet: poll again after the interval. */
        data object Pending : LoginPoll

        /** Google asked for a slower poll: the next interval must grow. */
        data object SlowDown : LoginPoll

        /** The viewer turned the request down on the other device. */
        data object Denied : LoginPoll

        /** No OAuth client could be found, so no code can ever be approved. */
        data object NoClient : LoginPoll

        /** Google rejected the code or the client; waiting longer will not help. */
        data object Rejected : LoginPoll

        /** The network or an unexpected answer: a code already approved on the phone must survive this. */
        data object Retry : LoginPoll
    }

    private val TERMINAL_LOGIN_ERRORS = setOf("invalid_client", "invalid_grant", "expired_token", "invalid_request")

    /** Google answers these with a JSON `error`; anything else (rate limits, a bad form, a 5xx) is retryable. */
    private val PERMANENT_REFRESH_ERRORS =
        setOf("invalid_grant", "invalid_client", "unauthorized_client", "invalid_scope")

    suspend fun pollLogin(deviceCode: String): LoginPoll =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val oauth = resolveOAuthClient() ?: return@suspendRunCatching LoginPoll.NoClient
                val form =
                    okhttp3.FormBody
                        .Builder()
                        .add("client_id", oauth.id)
                        .add("client_secret", oauth.secret)
                        .add("code", deviceCode)
                        .add("grant_type", OAUTH_GRANT_DEVICE)
                        .build()
                val req =
                    Request
                        .Builder()
                        .url(OAUTH_TOKEN)
                        .post(form)
                        .build()
                client.newCall(req).execute().use { r ->
                    val body = r.body?.string().orEmpty()
                    val o = suspendRunCatching { json.parseToJsonElement(body).jsonObject }.getOrDefault(JsonObject(emptyMap()))
                    val refresh = o.str("refresh_token")
                    when {
                        // A grant without a refresh token can't outlive the hour — treat as failure
                        // so the UI doesn't report success and silently lose the session.
                        o.str("access_token") != null && !refresh.isNullOrBlank() -> {
                            android.util.Log.i(TAG, "Login granted (refresh token received)")
                            LoginPoll.Granted(refresh)
                        }

                        o.str("error") == "authorization_pending" -> {
                            LoginPoll.Pending
                        }

                        o.str("error") == "slow_down" -> {
                            LoginPoll.SlowDown
                        }

                        o.str("error") == "access_denied" -> {
                            android.util.Log.w(TAG, "Login denied on the other device")
                            LoginPoll.Denied
                        }

                        else -> {
                            val err = o.str("error") ?: "http_${r.code}"
                            android.util.Log.w(TAG, "Login poll $err HTTP ${r.code}")
                            // The TV page client can be rotated while the cached pair is still in use; drop it
                            // so a Retry asks the page again instead of repeating the same rejection.
                            if (err == "invalid_client") cachedOAuthClient = null
                            if (err in TERMINAL_LOGIN_ERRORS) LoginPoll.Rejected else LoginPoll.Retry
                        }
                    }
                }
            }.getOrDefault(LoginPoll.Retry)
        }

    /** Exchanges a refresh token for a fresh access token. */
    suspend fun accessToken(refreshToken: String): String? = accessTokenWithExpiry(refreshToken)?.first

    /** Permanent OAuth rejection (revoked grant or dead client ID) — retrying can never succeed. */
    class OAuthRejectedException(
        message: String,
    ) : Exception(message)

    /** Exchanges a refresh token for (accessToken, expiresInSeconds). */
    suspend fun accessTokenWithExpiry(refreshToken: String): Pair<String, Long>? =
        withContext(Dispatchers.IO) {
            try {
                refreshAccessToken(refreshToken, retriedClient = false)
            } catch (e: OAuthRejectedException) {
                throw e
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }

    /**
     * Only Google's named permanent errors end the stored grant: [YouTubeSession] signs out the moment this
     * throws, so a 4xx from a rate limit or a malformed form must leave the refresh token in place.
     */
    private suspend fun refreshAccessToken(
        refreshToken: String,
        retriedClient: Boolean,
    ): Pair<String, Long>? {
        val oauth = resolveOAuthClient() ?: return null
        val form =
            okhttp3.FormBody
                .Builder()
                .add("client_id", oauth.id)
                .add("client_secret", oauth.secret)
                .add("refresh_token", refreshToken)
                .add("grant_type", "refresh_token")
                .build()
        val req =
            Request
                .Builder()
                .url(OAUTH_TOKEN)
                .post(form)
                .build()
        return client.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            val o = suspendRunCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            if (!r.isSuccessful) {
                val error = o?.str("error")
                if (error == "invalid_client" && oauth.tv && !retriedClient) {
                    // The client the TV page hands out is rotated from time to time; the cached pair can outlive
                    // it. Fetch a new pair once before treating the answer as the grant's death.
                    cachedOAuthClient = null
                    android.util.Log.w(TAG, "Token refresh invalid_client; retrying with a fresh TV client")
                    return refreshAccessToken(refreshToken, retriedClient = true)
                }
                android.util.Log.w(TAG, "Token refresh HTTP ${r.code} error=${error ?: "none"}")
                if (error in PERMANENT_REFRESH_ERRORS) throw OAuthRejectedException("token refresh $error")
                return null
            }
            val root = o ?: return null
            val tok = root.str("access_token") ?: return null
            val expiresIn = root.str("expires_in")?.toLongOrNull()?.coerceAtLeast(300L) ?: 3600L
            tok to expiresIn
        }
    }
}

/** Category presets cycled by Settings → YOUTUBE (indexes stable for AppPreferences). */
object YouTubeCategoryPresets {
    private val LIST =
        listOf(
            listOf("sponsor", "selfpromo") to "Standard Filter",
            listOf("sponsor", "selfpromo", "intro", "outro", "interaction", "filler", "music_offtopic")
                to "Strict Filter",
            listOf("sponsor") to "Sponsors Only",
        )

    fun size(): Int = LIST.size

    fun cats(index: Int): List<String> = LIST[index.coerceIn(0, LIST.size - 1)].first

    fun label(index: Int): String = LIST[index.coerceIn(0, LIST.size - 1)].second
}
