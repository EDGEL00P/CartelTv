package com.carteltv.tv.data.xtream
import android.util.Base64
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.Rating
import com.carteltv.tv.data.network.HttpFailure
import com.carteltv.tv.data.network.HttpResponseStream
import com.carteltv.tv.data.network.HttpRetryPolicy
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.provider.ProviderType
import com.carteltv.tv.data.watch.MediaTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.decodeToSequence
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.serializer
import java.io.BufferedInputStream
import java.net.URL
import java.net.URLEncoder

/**
 * Full-surface Xtream Codes client (auth, live+Epg, VOD, series).
 * Endpoint families mirrored from the traffic shapes CartelTV's inspiration uses.
 */
open class XtreamClient(
    val baseUrl: String,
    val username: String,
    val password: String,
) {
    protected val json get() = HttpSupport.lenientJson

    /** Which kind of source this client talks to. */
    open val kind: ProviderType get() = ProviderType.XTREAM

    /**
     * The live output formats this line is allowed to serve ("ts", "m3u8", "hls", ...), exactly as the
     * login's user_info.allowed_output_formats declared them; null until a login said. A link the line
     * does not serve arrives broken or not at all, so [liveUrl] and the timeshift builders pick their
     * extension from this set instead of always guessing HLS.
     */
    var allowedFormats: Set<String>? = null

    /** The XMLTV guide the source supplies itself, or blank when it has none. */
    open fun defaultGuideUrl(): String {
        val u = URLEncoder.encode(username, "UTF-8")
        val p = URLEncoder.encode(password, "UTF-8")
        return "$baseUrl/xmltv.php?username=$u&password=$p"
    }

    private companion object {
        val DEAD_LINE_STATUSES = setOf("expired", "banned", "disabled")
    }

    internal suspend fun getText(path: String): String = HttpSupport.get("$baseUrl$path", connectMs = 12_000, readMs = 30_000)

    private suspend fun api(
        action: String,
        extra: String = "",
    ): JsonElement =
        withContext(Dispatchers.IO) {
            json.parseToJsonElement(getText(apiPath(action, extra)).ifBlank { "[]" })
        }

    private fun apiPath(
        action: String,
        extra: String,
    ): String {
        val u = URLEncoder.encode(username, "UTF-8")
        val p = URLEncoder.encode(password, "UTF-8")
        return "/player_api.php?username=$u&password=$p&action=$action$extra"
    }

    /**
     * A list action decoded row by row as the reply streams in, keeping only rows [keep] accepts. A full
     * provider movie list runs to tens of MB of JSON; buffering it as a String and a JsonElement tree
     * (what [api] does) cost about three times that and exhausted the SHIELD's 192 MB heap. A reply that
     * is not a top-level array (an error object, a wrapped list) is small and goes through [decodeList].
     */
    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun <T> apiList(
        action: String,
        extra: String,
        row: DeserializationStrategy<T>,
        keep: (T) -> Boolean,
    ): List<T> =
        withContext(Dispatchers.IO) {
            openOk("$baseUrl${apiPath(action, extra)}").use { stream ->
                val input = BufferedInputStream(stream.body)
                if (skipToFirstToken(input) != '['.code) {
                    val raw = LimitedInputStream(input, MAX_WRAPPED_LIST_BYTES).readBytes().decodeToString()
                    return@use decodeList(row, json.parseToJsonElement(raw.ifBlank { "[]" })).filter(keep)
                }
                json
                    .decodeToSequence(input, JsonElement.serializer(), DecodeSequenceMode.ARRAY_WRAPPED)
                    .mapNotNull { suspendRunCatching { json.decodeFromJsonElement(row, it) }.getOrNull() }
                    .filter(keep)
                    .toList()
            }
        }

    /** A streaming GET that answered 2xx; 5xx answers retry under [HttpRetryPolicy] like [getText]'s do. */
    private suspend fun openOk(url: String): HttpResponseStream {
        val retry = HttpRetryPolicy()
        while (true) {
            val stream = HttpSupport.getStream(url, connectMs = 12_000, readMs = 30_000)
            if (stream.code in 200..299) return stream
            stream.close()
            val failure = HttpFailure(stream.code, "HTTP ${stream.code}")
            delay(retry.nextDelayMs(failure) ?: throw failure)
        }
    }

    /** Consumes whitespace and a UTF-8 BOM, leaving [input] at the first JSON token, which is returned (-1 when empty). */
    private fun skipToFirstToken(input: BufferedInputStream): Int {
        while (true) {
            input.mark(1)
            val b = input.read()
            if (b == -1) return -1
            if (b == 0xEF || b == 0xBB || b == 0xBF || b.toChar().isWhitespace()) continue
            input.reset()
            return b
        }
    }

    @Serializable data class UserInfo(
        val username: String? = null,
        val status: String? = null,
        @SerialName("max_connections") val maxConnections: Int? = null,
        @SerialName("active_cons") val activeCons: Int? = null,
        /** Unix-seconds string on real servers (XCIPTV stores the same shape); null when unlimited. */
        @SerialName("exp_date") val expiryDate: String? = null,
        @SerialName("allowed_output_formats") val allowedOutputFormats: List<String>? = null,
    )

    @Serializable data class ServerInfo(
        val url: String? = null,
        val port: String? = null,
    )

    /** A cheap reachability check for health monitoring; sources that are costly to sign in to override it. */
    open suspend fun ping() {
        authenticate()
    }

    /** The server answered as a provider and refused this line; [status] is its own word for why, when it gave one. */
    class LineRefusedException(
        val status: String?,
    ) : IllegalStateException(status ?: "Credentials rejected")

    /** The address answered, but not with a provider's sign-in reply. */
    class NotAProviderException : IllegalStateException("Unexpected auth payload")

    open suspend fun authenticate(): Pair<UserInfo?, ServerInfo?> {
        val obj = api("") as? JsonObject ?: throw NotAProviderException()
        val userInfo = obj["user_info"] as? JsonObject ?: throw NotAProviderException()
        // Standard Xtream rejection carries auth:0 + status; legacy shapes send an empty {}.
        val auth = userInfo["auth"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 1
        if (auth == 0) {
            val status = (userInfo["status"] as? JsonPrimitive)?.content
            throw LineRefusedException(status)
        }
        val user = json.decodeFromJsonElement<UserInfo>(userInfo)
        // Panels can answer auth:1 and still flag the line; "Active" is the only status that streams.
        user.status
            ?.trim()
            ?.takeIf { it.lowercase() in DEAD_LINE_STATUSES }
            ?.let { throw LineRefusedException(it) }
        allowedFormats = normalizeOutputFormats(user.allowedOutputFormats)
        val server = obj["server_info"]?.let { json.decodeFromJsonElement<ServerInfo>(it) }
        return user to server
    }

    @Serializable data class Category(
        val category_id: String = "",
        val category_name: String = "",
    )

    @Serializable data class LiveStream(
        val num: Int = 0,
        val name: String = "",
        @SerialName("stream_id") val streamId: Long = 0,
        @SerialName("stream_icon") val icon: String? = null,
        @SerialName("epg_channel_id") val epgId: String? = null,
        @SerialName("category_id") val categoryId: String? = null,
        /** Server-side catch-up window in days; blank/null/0 = this channel has none. */
        @SerialName("tv_archive") val tvArchive: String? = null,
        @SerialName("tv_archive_duration") val tvArchiveDuration: String? = null,
        /** Provider-supplied play URL that replaces the built-in /live/ shape when present. */
        /** Provider-level stream-id override some portals use in their own URLs. */
    ) {
        // `tv_archive` is a 1/0 catch-up flag, not a day count; the window length in days
        // comes from `tv_archive_duration`. Only a channel with the flag on has catch-up.
        val catchupDays: Int
            get() {
                val enabled = tvArchive?.trim() == "1" || tvArchive?.trim()?.equals("true", true) == true
                if (!enabled) return 0
                return tvArchiveDuration?.trim()?.toIntOrNull() ?: 0
            }
    }

    open suspend fun liveCategories(): List<Category> = englishOnly(decodeList(api("get_live_categories")))

    open suspend fun liveStreams(categoryId: String? = null): List<LiveStream> =
        liveBlocked().let { blocked ->
            apiList("get_live_streams", categoryFilter(categoryId), LiveStream.serializer()) { keep(it.name, it.categoryId, blocked) }
        }

    @Serializable data class EpgEntry(
        val title: String? = null,
        val description: String? = null,
        @SerialName("start") val start: String? = null,
        @SerialName("end") val end: String? = null,
        @SerialName("start_timestamp") val startTs: String? = null,
        @SerialName("stop_timestamp") val stopTs: String? = null,
    )

    /** Providers vary: titles may be base64. Normalize. */
    open suspend fun shortEpg(
        streamId: Long,
        limit: Int = 3,
    ): List<EpgEntry> {
        val listings =
            (api("get_short_epg", "&stream_id=$streamId&limit=$limit") as? JsonObject)?.get("epg_listings") as? JsonArray
                ?: return emptyList()
        return listings
            .mapNotNull {
                suspendRunCatching { json.decodeFromJsonElement<EpgEntry>(it) }.getOrNull()
            }.map { ep ->
                ep.copy(title = panelText(ep.title), description = panelText(ep.description))
            }
    }

    /** The channel's whole listing window (past and upcoming); falls back to [shortEpg] when the provider has no table. */
    open suspend fun epgTable(streamId: Long): List<EpgEntry> {
        val listings =
            suspendRunCatching {
                api("get_simple_data_table", "&stream_id=$streamId").jsonObject["epg_listings"]?.jsonArray
            }.getOrNull()
        val decoded = listings?.mapNotNull { suspendRunCatching { json.decodeFromJsonElement<EpgEntry>(it) }.getOrNull() }.orEmpty()
        if (decoded.isEmpty()) return shortEpg(streamId, 12)

        return decoded.map { ep ->
            ep.copy(title = panelText(ep.title), description = panelText(ep.description))
        }
    }

    @Serializable data class VodStream(
        val name: String = "",
        @SerialName("stream_id") val streamId: Long = 0,
        @SerialName("stream_icon") val icon: String? = null,
        val rating: String? = null,
        @SerialName("container_extension") val ext: String? = "mp4",
        @SerialName("category_id") val categoryId: String? = null,
        @SerialName("added") val added: String? = null,
    ) {
        /** [name] as the viewer reads it, without the provider's language tags, release junk and year. */
        val title: MediaTitle by lazy(LazyThreadSafetyMode.PUBLICATION) { MediaTitle.parse(name) }

        /** [rating] as a score, when the panel sent one. */
        val score: Rating? get() = Rating.parse(rating)
    }

    @Serializable data class VodInfo(
        val name: String? = null,
        val plot: String? = null,
        val cast: String? = null,
        val director: String? = null,
        val genre: String? = null,
        val duration: String? = null,
        val releasedate: String? = null,
        @SerialName("backdrop_path") val backdropPath: List<String>? = null,
        @SerialName("youtube_trailer") val youtubeTrailer: String? = null,
        /** Read as text: panels send a number, a quoted number or an empty string. */
        @SerialName("duration_secs") val durationSecs: String? = null,
        val video: VideoFacts? = null,
        val audio: AudioFacts? = null,
        /** The file type from the title's movie_data block, for pages opened without a listing row. */
        val containerExtension: String? = null,
    ) {
        val backdrop: String? get() = firstLink(backdropPath)
        val trailerKey: String? get() = youTubeKey(youtubeTrailer)
        val runtimeMinutes: Int? get() = runtimeMinutes(durationSecs, duration)
    }

    /** The probe of a file's picture the panel ran when it imported the title. */
    @Serializable data class VideoFacts(
        val width: String? = null,
        val height: String? = null,
    )

    /** The probe of a file's sound the panel ran when it imported the title. */
    @Serializable data class AudioFacts(
        val channels: String? = null,
    )

    open suspend fun vodStreams(categoryId: String? = null): List<VodStream> =
        vodBlocked().let { blocked ->
            apiList("get_vod_streams", categoryFilter(categoryId), VodStream.serializer()) { keep(it.name, it.categoryId, blocked) }
        }

    open suspend fun movieCategories(): List<Category> = englishOnly(decodeList(api("get_vod_categories")))

    open suspend fun vodInfo(vodId: Long): VodInfo? {
        val obj = api("get_vod_info", "&vod_id=$vodId") as? JsonObject ?: return null
        val info = obj["info"] ?: return null
        val ext = (obj["movie_data"] as? JsonObject)?.get("container_extension") as? JsonPrimitive
        return suspendRunCatching { json.decodeFromJsonElement<VodInfo>(readable(info, VOD_INFO_SHAPES)) }
            .getOrNull()
            ?.copy(containerExtension = ext?.contentOrNull)
    }

    @Serializable data class Series(
        @SerialName("series_id") val seriesId: Long = 0,
        val name: String = "",
        val cover: String? = null,
        val plot: String? = null,
        val cast: String? = null,
        val director: String? = null,
        val genre: String? = null,
        val releaseDate: String? = null,
        @SerialName("last_modified") val lastModified: String? = null,
        val rating: String? = null,
        @SerialName("backdrop_path") val backdropPath: List<String>? = null,
        @SerialName("youtube_trailer") val youtubeTrailer: String? = null,
        @SerialName("episode_run_time") val episodeRunTime: String? = null,
        @SerialName("category_id") val categoryId: String? = null,
    ) {
        val backdrop: String? get() = firstLink(backdropPath)
        val trailerKey: String? get() = youTubeKey(youtubeTrailer)

        /** [name] as the viewer reads it, without the provider's language tags, release junk and year. */
        val title: MediaTitle by lazy(LazyThreadSafetyMode.PUBLICATION) { MediaTitle.parse(name) }

        /** [rating] as a score, when the panel sent one. */
        val score: Rating? get() = Rating.parse(rating)
    }

    /** Per-episode metadata from get_series_info's episode objects; panels differ in what they fill, so every
     *  member is optional and episodes without the block decode exactly as they always have. Numbers are read as
     *  text: panels send them bare, quoted or empty. */
    @Serializable data class EpisodeInfo(
        @SerialName("movie_image") val movieImage: String? = null,
        val plot: String? = null,
        val duration: String? = null,
        @SerialName("duration_secs") val durationSecs: String? = null,
    ) {
        val runtimeMinutes: Int? get() = runtimeMinutes(durationSecs, duration)
    }

    @Serializable data class Episode(
        val id: String = "",
        val title: String = "",
        @SerialName("episode_num") val episodeNum: Int = 0,
        @SerialName("container_extension") val ext: String? = "mp4",
        /** The episode's info block, which carries the per-episode still on panels that send one. */
        val info: EpisodeInfo? = null,
        /** The same still some panels mirror at the episode's top level instead of inside the info block. */
        @SerialName("movie_image") val movieImage: String? = null,
        /** Rarer mirror of the still under a second top-level name. */
        @SerialName("cover_big") val coverBig: String? = null,
    ) {
        /** The episode's own still, whichever member the panel filled; blank reads as missing so callers fall back. */
        val art: String? get() = sequenceOf(info?.movieImage, movieImage, coverBig).firstOrNull { !it.isNullOrBlank() }
    }

    open suspend fun seriesCategories(): List<Category> = englishOnly(decodeList(api("get_series_categories")))

    open suspend fun series(categoryId: String? = null): List<Series> =
        seriesBlocked().let { blocked ->
            apiList("get_series", categoryFilter(categoryId), Series.serializer()) { keep(it.name, it.categoryId, blocked) }
        }

    /** A series page's data: the show's own details, when the source has them, and its episodes by season number. */
    class SeriesDetails(
        val info: Series?,
        val seasons: Map<Int, List<Episode>>,
    )

    /** One get_series_info answer: its `info` block and its `episodes["1"][0..n]`. */
    open suspend fun seriesDetails(seriesId: Long): SeriesDetails {
        val el = api("get_series_info", "&series_id=$seriesId") as? JsonObject ?: return SeriesDetails(null, emptyMap())
        val info =
            el["info"]?.let {
                suspendRunCatching {
                    json.decodeFromJsonElement<Series>(
                        readable(it, SERIES_INFO_SHAPES),
                    )
                }.getOrNull()
            }
        val eps = el["episodes"] as? JsonObject ?: return SeriesDetails(info, emptyMap())
        val out = mutableMapOf<Int, List<Episode>>()
        for ((k, v) in eps) {
            // Most panels list a season's episodes; some key them by index instead.
            val arr = (v as? JsonArray) ?: (v as? JsonObject)?.values ?: continue
            out[k.toIntOrNull() ?: continue] =
                arr.mapNotNull {
                    suspendRunCatching { json.decodeFromJsonElement<Episode>(readableEpisode(it)) }.getOrNull()
                }
        }
        return SeriesDetails(info, out)
    }

    /** Episodes keyed by season number. */
    suspend fun seriesEpisodes(seriesId: Long): Map<Int, List<Episode>> = seriesDetails(seriesId).seasons

    /** An episode with its `info` block made readable first, then its own members. */
    private fun readableEpisode(el: JsonElement): JsonElement {
        val obj = el as? JsonObject ?: return el
        val info = obj["info"] as? JsonObject ?: return readable(obj, EPISODE_SHAPES)
        return readable(JsonObject(obj + ("info" to readable(info, EPISODE_INFO_SHAPES))), EPISODE_SHAPES)
    }

    /** Playlist-declared headers/DRM for this exact URL; providers without metadata return null. */
    open fun streamMeta(url: String): StreamMetadata? = null

    /** Path segments must be URL-safe: providers reject raw spaces/symbols in credentials. */
    protected fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** True when [url] is a stream of this account: every stream path is `kind/user/password/…` under [baseUrl]. */
    fun ownsStream(url: String): Boolean =
        username.isNotEmpty() && url.startsWith("$baseUrl/") &&
            url.removePrefix("$baseUrl/").split('/').getOrNull(1) == enc(username)

    /** True when the line may serve raw MPEG-TS; unknown lists keep the HLS default the app always used. */
    private fun servesTs(): Boolean = allowedFormats?.let { "ts" in it || "mpegts" in it } ?: false

    /**
     * [hls] null picks what the line serves: TS first when allowed, because one open socket rides an
     * overloaded panel (whole audience on one match) far better than a per-segment request storm;
     * HLS when the line does not serve TS or never said. True/false force one shape.
     */
    open fun liveUrl(
        id: Long,
        hls: Boolean? = null,
    ): String {
        val useHls = hls ?: !servesTs()
        return "$baseUrl/live/${enc(username)}/${enc(password)}/$id.${if (useHls) "m3u8" else "ts"}"
    }

    /**
     * Xtream catch-up via the query form (widely supported): the live URL narrowed
     * to an archive window. `utc` = window start, `lutc` = window end, epoch seconds.
     * Providers without timeshift ignore the params and serve live.
     */
    open fun timeshiftUrl(
        id: Long,
        startMs: Long,
        endMs: Long,
        hls: Boolean? = null,
    ): String = "${liveUrl(id, hls)}?utc=${startMs / 1000}&lutc=${endMs / 1000}"

    open fun movieUrl(
        id: Long,
        ext: String?,
    ): String = "$baseUrl/movie/${enc(username)}/${enc(password)}/$id.${ext ?: "mp4"}"

    open fun episodeUrl(
        id: String,
        ext: String?,
    ): String = "$baseUrl/series/${enc(username)}/${enc(password)}/$id.${ext ?: "mp4"}"

    private fun englishOnly(cats: List<Category>): List<Category> =
        if (AppPreferences.language.englishOnly) {
            val wanted = AppPreferences.language.contentLanguages
            cats.filter { LanguageFilter.keep(it.category_name, wanted) }
        } else {
            cats
        }

    private fun keep(
        name: String,
        categoryId: String?,
        blocked: Set<String>,
    ): Boolean =
        !AppPreferences.language.englishOnly ||
            (categoryId !in blocked && LanguageFilter.keep(name, AppPreferences.language.contentLanguages))

    private var liveBlockedIds: Set<String>? = null
    private var vodBlockedIds: Set<String>? = null
    private var seriesBlockedIds: Set<String>? = null
    private var blockedFor: Set<LanguageFilter.Lang>? = null

    /** Category blocks depend on the picked languages, so a new selection starts them over. */
    private fun syncBlocked() {
        val wanted = AppPreferences.language.contentLanguages
        if (blockedFor != wanted) {
            blockedFor = wanted
            liveBlockedIds = null
            vodBlockedIds = null
            seriesBlockedIds = null
        }
    }

    private suspend fun liveBlocked(): Set<String> {
        syncBlocked()
        val bf = requireNotNull(blockedFor)
        return liveBlockedIds ?: LanguageFilter.blockedCategoryIds(rawCategories("get_live_categories"), bf).also { liveBlockedIds = it }
    }

    private suspend fun vodBlocked(): Set<String> {
        syncBlocked()
        val bf = requireNotNull(blockedFor)
        return vodBlockedIds ?: LanguageFilter.blockedCategoryIds(rawCategories("get_vod_categories"), bf).also { vodBlockedIds = it }
    }

    private suspend fun seriesBlocked(): Set<String> {
        syncBlocked()
        val bf = requireNotNull(blockedFor)
        return seriesBlockedIds
            ?: LanguageFilter.blockedCategoryIds(rawCategories("get_series_categories"), bf).also { seriesBlockedIds = it }
    }

    private suspend fun rawCategories(action: String): List<Category> =
        suspendRunCatching { decodeList<Category>(api(action)) }.getOrDefault(emptyList())

    private fun categoryFilter(categoryId: String?): String = categoryId?.let { "&category_id=$it" } ?: ""

    private inline fun <reified T> decodeList(el: JsonElement): List<T> = decodeList(serializer<T>(), el)

    private fun <T> decodeList(
        row: DeserializationStrategy<T>,
        el: JsonElement,
    ): List<T> {
        val arr = if (el is JsonArray) el else (el as? JsonObject)?.values?.firstOrNull() as? JsonArray ?: return emptyList()
        return arr.mapNotNull { suspendRunCatching { json.decodeFromJsonElement(row, it) }.getOrNull() }
    }
}

/**
 * Panel text some panels send base64-encoded (EPG titles and descriptions). Decoding is only safe when the text
 * really is base64: Android's decoder skips characters outside the alphabet instead of refusing them, so decoding
 * plain text yields mojibake. A candidate must be well-formed, decode to printable UTF-8 and re-encode identically.
 */
internal fun panelText(raw: String?): String? {
    val text = raw ?: return null
    val compact = text.filterNot { it.isWhitespace() }
    if (compact.isEmpty() || compact.length % 4 != 0 || !BASE64_BODY.matches(compact)) return text
    val bytes =
        try {
            Base64.decode(compact, Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            return text
        }
    val decoded = bytes.toString(Charsets.UTF_8)
    if (decoded.isEmpty() || '\uFFFD' in decoded || decoded.any { it.isISOControl() && it != '\n' && it != '\r' }) return text
    return if (Base64.encodeToString(bytes, Base64.NO_WRAP) == compact) decoded else text
}

private const val MAX_WRAPPED_LIST_BYTES = 4L * 1024 * 1024

private val BASE64_BODY = Regex("^[A-Za-z0-9+/]+={0,2}$")

/** Login-declared output formats, lowercased and blank-free; null when the panel said nothing usable. */
internal fun normalizeOutputFormats(raw: List<String>?): Set<String>? =
    raw?.mapNotNull { it.trim().lowercase().takeIf(String::isNotEmpty) }?.toSet()?.takeIf { it.isNotEmpty() }
