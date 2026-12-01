package com.carteltv.tv.data.stremio

import com.carteltv.tv.data.youtube.YouTubeVideoId

import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.Rating
import com.carteltv.tv.data.network.HttpFailure
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.arr
import com.carteltv.tv.data.network.isHttpUrl
import com.carteltv.tv.data.network.str
import com.carteltv.tv.engine.playback.SideSubtitle
import com.carteltv.tv.engine.playback.SourceDetails
import com.carteltv.tv.util.trimTrailingSlash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.net.HttpURLConnection

/**
 * Stremio addon protocol v3 (stremio.github.io/addon-protocol):
 *   manifest: GET {base}/manifest.json
 *   catalog : GET {base}/catalog/{type}/{id}/{extra}.json
 *   meta    : GET {base}/meta/{type}/{id}.json
 *   streams : GET {base}/stream/{type}/{id}.json
 *   subtitles: GET {base}/subtitles/{type}/{id}.json
 *
 * Streams arrive either as plain urls (play direct) or infoHash+sources
 * (torrents → bridged through the linked debrid provider).
 */
class StremioClient(
    val baseUrl: String,
) {
    private val json get() = HttpSupport.lenientJson

    // Read as Stremio's transport reads it: each resource path takes the place of `/manifest.json`, so a query an
    // add-on keeps its settings in (`…/manifest.json?key=…`) goes out with every request.
    private var query: String = baseUrl.substring(baseUrl.substringBefore('?').length)
    private var root: String = baseUrl.substringBefore('?').removeSuffix(MANIFEST_PATH).trimTrailingSlash()

    /** Adopt the manifest's final URL after redirects (Stremio bug #2779): resource paths replace `/manifest.json`. */
    private fun adoptFinalUrl(finalUrl: String) {
        val clean = finalUrl.substringBefore('#')
        val path = clean.substringBefore('?')
        if (!path.endsWith(MANIFEST_PATH, ignoreCase = true)) return
        query = clean.substring(path.length)
        root = path.removeSuffix(MANIFEST_PATH).trimTrailingSlash()
    }

    @Serializable data class Manifest(
        val id: String = "",
        val name: String = "",
        val version: String = "0",
        val description: String? = null,
        /** Real manifests name their settings page here as well as under `behaviorHints`. */
        val configurationUrl: String? = null,
        val types: List<String> = emptyList(),
        val catalogs: List<CatalogDecl> = emptyList(),
        /** `addonCatalogs`: the collections this add-on publishes other add-ons under (the `addon_catalog` resource). */
        val addonCatalogs: List<CatalogDecl> = emptyList(),
        val resources: List<JsonElement> = emptyList(),
        val idPrefixes: List<String>? = null,
        @SerialName("logo") val logo: String? = null,
        val behaviorHints: Hints? = null,
    ) {
        /** Protocol manifest `behaviorHints`: adult, p2p, and whether `/configure` is wanted (or required). */
        @Serializable data class Hints(
            val adult: Boolean = false,
            val p2p: Boolean = false,
            val configurable: Boolean = false,
            val configurationRequired: Boolean = false,
        )

        /** One `resources` entry, resolved: a string entry inherits the manifest's types and idPrefixes. */
        data class ResourceDecl(
            val name: String,
            val types: List<String>,
            val idPrefixes: List<String>?,
        )

        /** Protocol `resources`, normalized once so filtering, the add-on list and event routing read one shape. */
        val resourceDecls: List<ResourceDecl>
            get() =
                resources.mapNotNull { entry ->
                    when (entry) {
                        is JsonPrimitive -> {
                            entry.takeIf { it.isString }?.content?.takeIf(String::isNotBlank)
                                ?.let { ResourceDecl(it, types, idPrefixes) }
                        }

                        is JsonObject -> {
                            entry.str("name")?.takeIf(String::isNotBlank)?.let { name ->
                                ResourceDecl(
                                    name = name,
                                    types = entry["types"]?.strings() ?: types,
                                    idPrefixes = entry["idPrefixes"]?.strings() ?: idPrefixes,
                                )
                            }
                        }

                        else -> {
                            null
                        }
                    }
                }

        /** The resources this add-on declares, in manifest order, lower case and deduplicated. */
        val resourceNames: List<String>
            get() = resourceDecls.map { it.name.lowercase() }.distinct()

        /** Whether the manifest names [resource] at all, before any type or id filtering. */
        fun declares(resource: String): Boolean = resourceNames.any { it.equals(resource, ignoreCase = true) }

        /** An add-on that publishes collections: `addon_catalog` plus at least one `addonCatalogs` entry. */
        val publishesCollections: Boolean get() = declares(StremioClient.RESOURCE_ADDON_CATALOG) && addonCatalogs.isNotEmpty()

        /**
         * Protocol request filtering: [resource] is served when a `resources` entry names it, its types
         * (a string entry falls back to the manifest's) include [type], and [id] starts with one of its
         * idPrefixes (falling back to the manifest's; none at all matches every id).
         *
         * `addon_catalog` is the exception: its type and id name a collection of add-ons (`all`, `other`), not a media
         * item, so a manifest that declares the resource answers for every collection it lists.
         */
        fun serves(
            resource: String,
            type: String,
            id: String,
        ): Boolean {
            val decls = resourceDecls.filter { it.name.equals(resource, ignoreCase = true) }
            if (decls.isEmpty()) return false
            if (resource.equals(StremioClient.RESOURCE_ADDON_CATALOG, ignoreCase = true)) return true
            return decls.any { decl ->
                type.lowercase() in decl.types.map { it.lowercase() } &&
                    (decl.idPrefixes.isNullOrEmpty() || decl.idPrefixes.any { id.startsWith(it) })
            }
        }

        private fun JsonElement.strings(): List<String>? = (this as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }

        @Serializable data class CatalogDecl(
            val type: String = "movie",
            val id: String = "",
            val name: String? = null,
            @SerialName("extra") val extraProps: List<ExtraDecl>? = null,
            val extraSupported: List<String> = emptyList(),
            val extraRequired: List<String> = emptyList(),
        ) {
            /** The catalog's extra properties: `extra` when the manifest has it, else the legacy name lists, as Stremio core reads them. */
            val extra: List<ExtraDecl>
                get() = extraProps ?: extraSupported.map { ExtraDecl(it, isRequired = it in extraRequired) }

            /** Stremio's rule for a request carrying [names]: the catalog declares each of them, and they include every required one. */
            fun supports(names: Set<String>): Boolean =
                names.all { n -> extra.any { it.name == n } } && extra.all { !it.isRequired || it.name in names }

            /** Listable as is, with nothing to fill in (Stremio's board shows only these). */
            val isBrowsable: Boolean get() = supports(emptySet())

            val isSearchable: Boolean get() = supports(setOf(EXTRA_SEARCH))

            val isPaged: Boolean get() = extra.any { it.name == EXTRA_SKIP }

            @Serializable data class ExtraDecl(
                val name: String = "",
                val isRequired: Boolean = false,
            )
        }
    }

    @Serializable data class Metum(
        val id: String = "",
        val type: String? = null,
        val name: String = "",
        val poster: String? = null,
        val background: String? = null,
        val logo: String? = null,
        val description: String? = null,
        val releaseInfo: String? = null,
        val imdbRating: String? = null,
        val genres: List<String> = emptyList(),
        val cast: List<String> = emptyList(),
        val director: List<String> = emptyList(),
        val runtime: String? = null,
        val posterShape: String? = null,
        val videos: List<Video> = emptyList(),
        val trailers: List<Trailer> = emptyList(),
        val links: List<Link> = emptyList(),
        val aliases: JsonElement? = null,
    ) {
        /** [imdbRating] as a score. Add-ons fill it with TMDB votes too, so it names no source. */
        val score: Rating? get() = Rating.parse(imdbRating)

        /** First YouTube trailer/clip id the addon declares, for the detail page's trailer button. */
        val trailerYoutubeId: String?
            get() =
                trailers.firstNotNullOfOrNull { it.youtubeId() }
                    ?: videos.firstNotNullOfOrNull { v -> v.trailers.firstNotNullOfOrNull { it.youtubeId() } }

        /** Names from protocol `links`, used when the legacy cast/director/genres arrays are absent. */
        fun linkNames(category: String): List<String> =
            links.filter { it.category.equals(category, ignoreCase = true) }.mapNotNull { it.name.takeIf(String::isNotBlank) }

        @Serializable data class Video(
            val id: String = "",
            val title: String? = null,
            val season: Int? = null,
            val episode: Int? = null,
            val thumbnail: String? = null,
            val overview: String? = null,
            val released: String? = null,
            val trailers: List<Trailer> = emptyList(),
        )

        /** Protocol trailer: legacy `{source,type}` with a YouTube id, or a stream object carrying `ytId`/`url`. */
        @Serializable data class Trailer(
            val source: String? = null,
            val type: String? = null,
            val ytId: String? = null,
            val url: String? = null,
        ) {
            fun youtubeId(): String? = YouTubeVideoId.normalize(ytId ?: source)
        }

        @Serializable data class Link(
            val name: String = "",
            val category: String = "",
            val url: String? = null,
        )
    }

    @Serializable data class StreamTuple(
        val title: String? = null,
        val url: String? = null, // direct http(s)
        val infoHash: String? = null, // torrent
        val sources: List<String> = emptyList(), // tracker announce urls
        /** Which file of the torrent plays, in the torrent's own file order; null lets the debrid bridge pick. */
        val fileIdx: Int? = null,
        /** A YouTube video, played by the YouTube screen. */
        val ytId: String? = null,
        /** A link this app does not play itself; the system opens it (Stremio `externalUrl`). */
        val externalUrl: String? = null,
        /** An NZB an indexer offered; resolved through the linked debrid's Usenet cache. */
        val nzbUrl: String? = null,
        /** `behaviorHints.proxyHeaders.request`: headers the stream's server wants on every request. */
        val requestHeaders: Map<String, String> = emptyMap(),
        val name: String? = null,
        val description: String? = null,
        /** The add-on that answered, for grouping and hiding a source. */
        val addon: String? = null,
        /** Release file name from `behaviorHints.filename`, when the add-on sends one. */
        val filename: String? = null,
        /** Subtitles the add-on ships with this stream, on top of the subtitle resource. */
        val subtitles: List<Subtitle> = emptyList(),
        /** `behaviorHints.bingeGroup`: streams sharing a group auto-play the next episode. */
        val bingeGroup: String? = null,
        /** `behaviorHints.notWebReady`: the URL is not a plain https MP4; the player should not assume web readiness. */
        val notWebReady: Boolean = false,
        /** `behaviorHints.countryWhitelist`: ISO 3166-1 alpha-3 codes, lower case, where the stream is allowed. */
        val countryWhitelist: List<String> = emptyList(),
        /** Already held by the linked debrid account. */
        val cached: Boolean = false,
        /** The release's size, when a built-in source measured it; add-on streams state theirs in their text. */
        @Transient val sizeBytes: Long? = null,
        /** The torrent's seeders, when a built-in source counted them; add-on streams state theirs in their text. */
        @Transient val seeders: Int? = null,
    ) {
        /** Everything the release parser can read: the title, the description and the file name. */
        val releaseText: String get() = listOfNotNull(filename, title, description, name).joinToString(" ")

        /** What a badge pack is matched against, each on its own, as Nuvio reads a stream. */
        val badgeTexts: List<String> get() = listOfNotNull(filename, name, title, description, addon)

        val torrent: TorrentRef? get() = infoHash?.let { TorrentRef(it, sources, fileIdx, filename) }

        /** What the player keeps about this source once it plays. */
        val details: SourceDetails
            get() =
                SourceDetails(
                    badgeTexts,
                    requestHeaders,
                    subtitles = subtitles.map { SideSubtitle(it.url, it.lang, it.subtitleFileName) },
                )
    }

    private suspend fun getJson(url: String): String =
        HttpSupport.get(
            url,
            headers = mapOf("Accept" to "application/json"),
            connectMs = 10_000,
            readMs = 25_000,
        )

    /** `{root}/{resource}/{type}/{id}[/{extra}].json`, every part percent-encoded as Stremio and Nuvio send it. */
    private fun resourceUrl(
        resource: String,
        type: String,
        id: String,
        extra: List<Pair<String, String>> = emptyList(),
    ): String {
        val extraPart =
            if (extra.isEmpty()) {
                ""
            } else {
                "/" +
                    extra.joinToString("&") { (name, value) -> "${uriComponent(name)}=${uriComponent(value)}" }
            }
        return "$root/${uriComponent(resource)}/${uriComponent(type)}/${uriComponent(id)}$extraPart.json$query"
    }

    suspend fun manifest(): Manifest =
        withContext(Dispatchers.Default) {
            val (finalUrl, body) =
                HttpSupport.getWithFinalUrl(
                    "$root$MANIFEST_PATH$query",
                    headers = mapOf("Accept" to "application/json"),
                    connectMs = 10_000,
                    readMs = 25_000,
                )
            adoptFinalUrl(finalUrl)
            manifestFrom(body)
        }

    suspend fun catalog(
        type: String,
        catalogId: String,
        skip: Int = 0,
        search: String? = null,
    ): List<Metum> =
        withContext(Dispatchers.Default) {
            val extra =
                listOfNotNull(
                    search?.takeIf { it.isNotBlank() }?.let { EXTRA_SEARCH to it },
                    skip.takeIf { it > 0 }?.let { EXTRA_SKIP to it.toString() },
                )
            // A failed request throws: an empty list means the catalog really has nothing there.
            val response = json.parseToJsonElement(getJson(resourceUrl("catalog", type, catalogId, extra))).jsonObject
            response.arr("metas").mapNotNull { el ->
                suspendRunCatching { json.decodeFromJsonElement<Metum>(el) }.getOrNull()?.absoluteUrls()
            }
        }

    /** Null when the add-on does not list [id] (a 404, or no readable meta in its answer); throws when it cannot be reached. */
    suspend fun meta(
        type: String,
        id: String,
    ): Metum? =
        withContext(Dispatchers.Default) {
            val body =
                try {
                    getJson(resourceUrl("meta", type, id))
                } catch (e: HttpFailure) {
                    if (e.code == HttpURLConnection.HTTP_NOT_FOUND) return@withContext null
                    throw e
                }
            json.parseToJsonElement(body).jsonObject["meta"]?.let {
                suspendRunCatching { json.decodeFromJsonElement<Metum>(it) }.getOrNull()?.absoluteUrls()
            }
        }

    suspend fun streams(
        type: String,
        id: String,
    ): List<StreamTuple> =
        withContext(Dispatchers.Default) {
            // A failed request throws, so the picker can say how many add-ons did not respond.
            val response = json.parseToJsonElement(getJson(resourceUrl("stream", type, id))).jsonObject
            response.arr("streams").mapNotNull { el -> (el as? JsonObject)?.let(::stream)?.absoluteUrls() }
        }

    /**
     * One protocol stream object. A row that names nothing at all is dropped; `externalUrl`-only rows
     * are kept and opened by the system, as Stremio does.
     */
    private fun stream(o: JsonObject): StreamTuple? {
        val url = o.str("url")
        val infoHash = o.str("infoHash")
        val ytId = o.str("ytId")
        val externalUrl = o.str("externalUrl")
        if (url == null && infoHash == null && ytId == null && externalUrl.isNullOrBlank()) return null
        val hints = o["behaviorHints"] as? JsonObject
        val proxyRequest = (hints?.get("proxyHeaders") as? JsonObject)?.get("request") as? JsonObject
        val subs =
            (o["subtitles"] as? JsonArray)
                ?.mapNotNull { el ->
                    runCatching { json.decodeFromJsonElement<Subtitle>(el) }.getOrNull()?.takeIf { it.url.isNotBlank() }
                }.orEmpty()
        val whitelist =
            (hints?.get("countryWhitelist") as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.content?.takeIf(String::isNotBlank)?.lowercase() }
                .orEmpty()
        return StreamTuple(
            title = o.str("title") ?: o.str("name"),
            url = absoluteUrl(url),
            infoHash = infoHash,
            sources = (o["sources"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList(),
            fileIdx = (o["fileIdx"] as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 },
            ytId = ytId,
            externalUrl = externalUrl?.takeIf(String::isNotBlank),
            requestHeaders =
                proxyRequest
                    ?.mapNotNull { (key, value) -> (value as? JsonPrimitive)?.content?.let { key to it } }
                    ?.toMap()
                    .orEmpty(),
            name = o.str("name"),
            description = o.str("description"),
            filename = hints?.str("filename"),
            subtitles = subs.map { it.copy(url = absoluteUrl(it.url) ?: it.url) },
            bingeGroup = hints?.str("bingeGroup"),
            notWebReady = (hints?.get("notWebReady") as? JsonPrimitive)?.content?.toBooleanStrictOrNull() == true,
            countryWhitelist = whitelist,
        )
    }

    /**
     * The addon protocol lets every answer carry relative URLs, which Stremio core resolves against the manifest
     * URL; raw relative art fails the image loader and a relative stream url fails the player. Absolute, `data:` and
     * protocol-relative urls pass through; anything unresolvable keeps its original text.
     */
    private fun absoluteUrl(raw: String?): String? {
        if (raw.isNullOrBlank() || raw.isHttpUrl() || raw.startsWith("data:")) return raw
        return runCatching {
            java.net
                .URI("$root$MANIFEST_PATH")
                .resolve(raw)
                .toString()
        }.getOrNull() ?: raw
    }

    private fun Metum.absoluteUrls(): Metum =
        copy(
            poster = absoluteUrl(poster),
            background = absoluteUrl(background),
            logo = absoluteUrl(logo),
            videos = videos.map { v -> v.copy(thumbnail = absoluteUrl(v.thumbnail)) },
        )

    private fun StreamTuple.absoluteUrls(): StreamTuple = copy(url = absoluteUrl(url))

    /** The protocol's subtitle object is id, url and lang; OpenSubtitles' add-on also names the release file. */
    @Serializable data class Subtitle(
        val url: String = "",
        val lang: String = "",
        val subtitleFileName: String? = null,
    )

    suspend fun subtitles(
        type: String,
        id: String,
    ): List<Subtitle> =
        withContext(Dispatchers.Default) {
            val response = json.parseToJsonElement(getJson(resourceUrl("subtitles", type, id))).jsonObject
            response.arr("subtitles").mapNotNull { el ->
                suspendRunCatching { json.decodeFromJsonElement<Subtitle>(el) }
                    .getOrNull()
                    ?.let { it.copy(url = absoluteUrl(it.url) ?: it.url) }
                    ?.takeIf { it.url.isHttpUrl() }
            }
        }

    /** One entry of an `addon_catalog` answer: another add-on's manifest, and the transport that serves it. */
    @Serializable data class CatalogAddon(
        val transportName: String = "http",
        val transportUrl: String = "",
        val manifest: Manifest = Manifest(),
    )

    @Serializable private data class CatalogAddonAnswer(
        val addons: List<CatalogAddon> = emptyList(),
    )

    /**
     * `addon_catalog`: the add-ons a collection publishes. Entries are kept only when they travel over http and name
     * their manifest, since those are the ones this app can install; a protocol-relative or relative transport url is
     * resolved against the collection's manifest path first. A collection that cannot be read answers nothing.
     */
    suspend fun addonCatalog(
        type: String,
        id: String,
    ): List<CatalogAddon> =
        withContext(Dispatchers.Default) {
            val body = json.parseToJsonElement(getJson(resourceUrl(RESOURCE_ADDON_CATALOG, type, id)))
            val answer = suspendRunCatching { manifestJson.decodeFromJsonElement<CatalogAddonAnswer>(body) }.getOrNull()
            answer?.addons.orEmpty().mapNotNull { entry ->
                val url = normalizeBaseUrl(absoluteUrl(entry.transportUrl) ?: entry.transportUrl)
                entry
                    .takeIf { url.isHttpUrl() && it.transportName.equals("http", ignoreCase = true) }
                    ?.copy(transportUrl = url, manifest = entry.manifest.absoluteUrls())
            }
        }

    private fun Manifest.absoluteUrls(): Manifest = copy(logo = absoluteUrl(logo))

    /**
     * One `player` or `library` event. The protocol ignores the answer; a failed post is dropped.
     * Callers opt in first — these carry the viewer's watch activity.
     */
    suspend fun event(
        resource: String,
        type: String,
        id: String,
        extra: List<Pair<String, String>>,
    ) {
        withContext(Dispatchers.Default) {
            suspendRunCatching {
                HttpSupport.get(
                    resourceUrl(resource, type, id, extra),
                    headers = mapOf("Accept" to "application/json"),
                    connectMs = 5_000,
                    readMs = 8_000,
                )
            }
        }
    }

    companion object {
        private const val MANIFEST_PATH = "/manifest.json"

        /** The protocol resource a collection add-on answers: `/addon_catalog/{type}/{id}.json`. */
        const val RESOURCE_ADDON_CATALOG = "addon_catalog"

        const val EXTRA_SEARCH = "search"
        const val EXTRA_SKIP = "skip"

        // encodeURIComponent's unreserved set, the one Stremio core encodes add-on paths with.
        private const val URI_UNRESERVED = "-_.!~*'()"

        private fun uriComponent(value: String): String =
            buildString {
                value.toByteArray(Charsets.UTF_8).forEach { byte ->
                    val code = byte.toInt() and 0xFF
                    val char = code.toChar()
                    if ((char in 'a'..'z') || (char in 'A'..'Z') || (char in '0'..'9') || char in URI_UNRESERVED) {
                        append(char)
                    } else {
                        append('%').append("%02X".format(code))
                    }
                }
            }

        /** Official Cinemeta: Stremio's stock metadata addon, installed by default like any other, and removable. */
        const val CINEMETA = "https://v3-cinemeta.strem.io/manifest.json"

        /** The add-on's `/configure` page, with its settings query kept; null when the manifest does not ask for one. */
        fun configureUrl(
            baseUrl: String,
            manifest: Manifest,
        ): String? =
            manifest.behaviorHints
                ?.takeIf { it.configurable || it.configurationRequired }
                ?.let {
                    val base = baseUrl.substringBefore("/manifest.json").trimEnd('/')
                    val q = baseUrl.substringAfter('?', "")
                    base + "/configure" + (if (q.isNotBlank()) "?$q" else "")
                } ?: manifest.configurationUrl?.takeIf { it.isHttpUrl() }

        /** Reads a manifest the way Stremio does: single-value lists wrapped, null lists become empty, ids numeric-coerced. */
        private val manifestJson =
            Json {
                ignoreUnknownKeys = true
                isLenient = true
                coerceInputValues = true
            }

        internal fun manifestFrom(body: String): Manifest {
            val root =
                HttpSupport.lenientJson.parseToJsonElement(body) as? JsonObject
                    ?: throw IllegalStateException("add-on manifest is not a JSON object")
            val out = root.toMutableMap()

            fun list(
                key: String,
                nullable: Boolean = false,
            ) {
                out[key] =
                    when (val v = out[key]) {
                        null, JsonNull -> if (nullable) JsonNull else JsonArray(emptyList())
                        is JsonArray -> v
                        else -> JsonArray(listOf(v))
                    }
            }
            list("types")
            list("catalogs")
            list("addonCatalogs")
            list("resources")
            list("idPrefixes", nullable = true)
            for (key in listOf("id", "name", "version")) {
                (out[key] as? JsonPrimitive)?.takeIf { !it.isString }?.let { out[key] = JsonPrimitive(it.content) }
            }
            (out["resources"] as? JsonArray)?.let { resources ->
                out["resources"] =
                    JsonArray(
                        resources.mapNotNull { entry ->
                            when (entry) {
                                is JsonPrimitive -> {
                                    entry.takeIf { it.isString }
                                }

                                is JsonObject -> {
                                    entry.takeIf { it["name"] is JsonPrimitive }?.let { obj ->
                                        val copy = obj.toMutableMap()
                                        copy["types"] = arrayOrNull(copy["types"])
                                        copy["idPrefixes"] = arrayOrNull(copy["idPrefixes"])
                                        JsonObject(copy)
                                    }
                                }

                                else -> {
                                    null
                                }
                            }
                        },
                    )
            }
            for (key in listOf("catalogs", "addonCatalogs")) {
                (out[key] as? JsonArray)?.let { declared -> out[key] = JsonArray(declared.filterIsInstance<JsonObject>()) }
            }
            return runCatching { manifestJson.decodeFromJsonElement<Manifest>(JsonObject(out)) }
                .getOrElse { throw IllegalStateException("invalid add-on manifest: ${it.message}", it) }
        }

        private fun arrayOrNull(value: JsonElement?): JsonElement =
            when (value) {
                null, JsonNull -> JsonNull
                is JsonArray -> value
                else -> JsonArray(listOf(value))
            }

        fun normalizeBaseUrl(raw: String): String =
            raw
                .trim()
                .let {
                    when {
                        it.isBlank() -> it
                        it.startsWith("stremio://", ignoreCase = true) -> "https://" + it.substring("stremio://".length)
                        it.isHttpUrl() -> it
                        else -> "https://$it"
                    }
                }.trimEnd('/')
    }
}

/**
 * Alternate titles from Cinemeta meta: entries may be plain strings or
 * {title|name} objects; blank and malformed entries are skipped.
 */
fun StremioClient.Metum.titleAliases(): List<String> =
    (aliases as? JsonArray)
        .orEmpty()
        .mapNotNull { element ->
            when (element) {
                is JsonPrimitive -> {
                    element.content.takeIf { it.isNotBlank() }
                }

                is JsonObject -> {
                    ((element["title"] as? JsonPrimitive) ?: (element["name"] as? JsonPrimitive))
                        ?.content
                        ?.takeIf { it.isNotBlank() }
                }

                else -> {
                    null
                }
            }
        }.distinct()
