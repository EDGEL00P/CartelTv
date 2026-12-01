package com.carteltv.tv.data.stremio

import android.util.Log
import com.carteltv.tv.AppScope
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.debrid.RealDebridAuth
import com.carteltv.tv.data.debrid.RealDebridClient
import com.carteltv.tv.data.debrid.TorboxClient
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.net.URLEncoder
import kotlin.coroutines.cancellation.CancellationException

/**
 * The user's installed addons, in their priority order. Which addon answers a request comes from each manifest
 * (resources, types, idPrefixes), as in Stremio and Nuvio, so a metadata addon such as AIOMetadata or TMDB
 * replaces Cinemeta simply by sitting above it, or by Cinemeta being removed.
 */
object AddonLibrary {
    data class Loaded(
        val url: String,
        val manifest: StremioClient.Manifest,
        val client: StremioClient,
    )

    @Volatile private var cache: List<Loaded> = emptyList()

    @Volatile private var cachedUrls: List<String> = emptyList()

    private data class CachedLink(
        val url: String,
        val expiresAt: Long,
    )

    /** Final debrid CDN URLs, reused while fresh so a replay does not pay the resolve round trip again. */
    private val resolvedLinks = java.util.concurrent.ConcurrentHashMap<String, CachedLink>()

    private const val RD_LINK_TTL_MS = 25 * 60_000L

    /** A collection read, held briefly: reopening the Add-ons pane must not page dozens of add-ons every visit. */
    private data class CollectionRead(
        val installed: Set<String>,
        val at: Long,
        val addons: List<CollectionAddon>,
    )

    private const val COLLECTION_TTL_MS = 10 * 60_000L

    @Volatile private var collectionRead: CollectionRead? = null

    /** Drops the held collection read: installing or removing an add-on changes what the list may offer. */
    fun invalidateCollections() {
        collectionRead = null
    }

    @Volatile var lastErrors: List<String> = emptyList()
        private set

    fun defaultUrls(): List<String> = AppPreferences.addons.urls()

    /**
     * The loaded addons whose manifest serves [resource] for [type] and [id], in priority order. Cinemeta, the stock
     * default, goes last: a custom metadata addon the user installed (AIOMetadata, TMDB) wins wherever it sits.
     */
    fun serving(
        resource: String,
        type: String,
        id: String,
        addons: List<Loaded> = cache,
    ): List<Loaded> = addons.filter { it.manifest.serves(resource, type, id) }.sortedBy { isCinemeta(it) }

    /**
     * Full meta from the first addon, in the user's order, that serves it and returns a named item. Null when the
     * add-ons that answered do not list it; throws when none answered, so an outage does not read as an unknown title.
     */
    suspend fun meta(
        type: String,
        id: String,
    ): StremioClient.Metum? {
        var failure: Throwable? = null
        var answered = false
        for (addon in serving("meta", type, id, refresh())) {
            suspendRunCatching { addon.client.meta(type, id) }
                .onSuccess { meta ->
                    answered = true
                    if (meta != null && meta.name.isNotBlank()) return meta
                }.onFailure { failure = it }
        }
        if (!answered) failure?.let { throw it }
        return null
    }

    /** An add-on a collection publishes: installable by its transport url, with the collection that listed it. */
    data class CollectionAddon(
        val url: String,
        val manifest: StremioClient.Manifest,
        val collection: String,
    )

    /** Loaded add-ons that publish collections of other add-ons, in the user's order (Cinemeta, the stock one, does). */
    fun collections(addons: List<Loaded> = cache): List<Loaded> = addons.filter { it.manifest.publishesCollections }.sortedBy { isCinemeta(it) }

    /**
     * Every add-on the installed collections publish, minus the ones already installed. Each collection id is read once
     * (Cinemeta lists the same id under a dozen media types), and a url a second collection also offers is dropped, so
     * a shared add-on is listed once, not once per collection that names it.
     */
    suspend fun collectionAddons(force: Boolean = false): List<CollectionAddon> = collectionAddons(refresh(), force)

    suspend fun collectionAddons(
        list: List<Loaded>,
        force: Boolean = false,
    ): List<CollectionAddon> {
        val installed = defaultUrls().map { StremioClient.normalizeBaseUrl(it) }.toSet()
        val held = collectionRead
        // The installed set is part of the key: the same read answers a redraw, but never offers an add-on the viewer
        // has since installed or removed.
        if (!force &&
            held != null &&
            held.installed == installed &&
            System.currentTimeMillis() - held.at < COLLECTION_TTL_MS
        ) {
            return held.addons
        }
        val found =
            coroutineScope {
                collections(list)
                    .map { addon ->
                        async {
                            addon.manifest.addonCatalogs
                                .distinctBy { it.id }
                                .flatMap { decl ->
                                    suspendRunCatching { addon.client.addonCatalog(decl.type, decl.id) }
                                        .getOrNull()
                                        .orEmpty()
                                        .map { entry ->
                                            CollectionAddon(
                                                url = StremioClient.normalizeBaseUrl(entry.transportUrl),
                                                manifest = entry.manifest,
                                                collection = decl.name ?: addon.manifest.name,
                                            )
                                        }
                                }
                        }
                    }.awaitAll()
                    .flatten()
            }
        val out = found.filter { it.url.isNotBlank() && it.url !in installed }.distinctBy { it.url }
        collectionRead = CollectionRead(installed, System.currentTimeMillis(), out)
        return out
    }

    suspend fun refresh(force: Boolean = false): List<Loaded> = refresh(defaultUrls(), force)

    internal suspend fun refresh(
        urls: List<String>,
        force: Boolean = false,
    ): List<Loaded> {
        val requestedUrls = urls.toList()
        if (cache.isNotEmpty() && !force && requestedUrls == cachedUrls) return cache

        // Parallel fetch: addons are independent, and one dead addon must not add its
        // full read timeout to every other addon's load. Failures are kept per-URL so
        // the UI (and logs) can show which addons are unreachable instead of silence.
        data class Outcome(
            val loaded: Loaded?,
            val error: String?,
        )
        val outcomes =
            coroutineScope {
                requestedUrls
                    .map { url ->
                        async {
                            val c = StremioClient(url)
                            try {
                                Outcome(Loaded(url, c.manifest(), c), null)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(
                                    "AddonLibrary",
                                    "unreachable: ${HttpSupport.redact(
                                        "$url → ${e.javaClass.simpleName}: ${e.message}",
                                    )}",
                                )
                                Outcome(null, "$url → ${e.javaClass.simpleName}: ${e.message}")
                            }
                        }
                    }.map { it.await() }
            }
        lastErrors = outcomes.mapNotNull { it.error }
        // One add-on per transport URL: the same add-on synced from a Stremio account and imported from a Nuvio
        // JSON would otherwise serve every catalog and stream twice. Two configs of one add-on (different URLs) stay.
        cache = outcomes.mapNotNull { it.loaded }.distinctBy { StremioClient.normalizeBaseUrl(it.url) }
        cachedUrls = requestedUrls
        return cache
    }

    fun isCinemeta(addon: Loaded): Boolean = addon.url == StremioClient.CINEMETA || addon.manifest.id == CINEMETA_ID

    private const val CINEMETA_ID = "com.linvo.cinemeta"

    fun loaded(): List<Loaded> = cache

    /**
     * Fire-and-forget `player`/`library` event to every add-on that serves it, once the viewer
     * opted in. The protocol says the answer is unused; one unreachable add-on must not hold the rest.
     */
    fun notify(
        resource: String,
        type: String,
        id: String,
        extra: List<Pair<String, String>>,
    ) {
        if (!AppPreferences.addons.sendEvents) return
        if (resource !in setOf("player", "library")) return
        if (id.isBlank() || type.isBlank()) return
        AppScope.io.launch {
            val targets =
                runCatching { serving(resource, type, id, refresh()) }.getOrNull().orEmpty()
            targets.forEach { addon ->
                suspendRunCatching { addon.client.event(resource, type, id, extra) }
            }
        }
    }

    /** [notify] with the protocol's player extra args (`action`, `currentTime`, `duration`). */
    fun playerEvent(
        type: String,
        videoId: String,
        action: String,
        currentTimeMs: Long,
        durationMs: Long,
    ) {
        notify(
            "player",
            type,
            videoId,
            listOf(
                "action" to action,
                "currentTime" to currentTimeMs.toString(),
                "duration" to durationMs.toString(),
            ),
        )
    }

    /** [notify] for a library add/remove/watched change; [videoIds] names specific episodes when set. */
    fun libraryEvent(
        type: String,
        id: String,
        action: String,
        videoIds: List<String> = emptyList(),
    ) {
        val extra =
            buildList {
                add("action" to action)
                if (videoIds.isNotEmpty()) add("videoId" to videoIds.joinToString(","))
            }
        notify("library", type, id, extra)
    }

    /**
     * Torrent → debrid → direct url bridge, cached-only for smooth playback. TorBox first (`add_only_if_cached`,
     * permalink `requestdl?redirect=true`); Real-Debrid only a torrent already finished in the account. Nothing
     * here starts a download. The file played is the add-on's: TorBox's by [TorrentRef.filename], Real-Debrid's
     * by [TorrentRef.fileIdx] (file ids count from 1); the largest file when the add-on names none.
     */
    suspend fun resolveTorrent(torrent: TorrentRef): String? {
        // The hash is interpolated into a magnet and into a multipart body, so an add-on's text is checked first.
        if (!INFO_HASH.matches(torrent.infoHash)) return null
        val trackers = torrent.sources.filter { it.startsWith("tracker:") }.map { it.removePrefix("tracker:") }
        val magnet =
            buildString {
                append("magnet:?xt=urn:btih:${torrent.infoHash}")
                trackers.take(4).forEach { append("&tr=${URLEncoder.encode(it, "UTF-8")}") }
            }
        // TorBox goes first and only takes a torrent it already holds, so a miss costs one request, not a download.
        AppPreferences.debrid.torboxToken.takeIf { it.isNotBlank() }?.let { tok ->
            val tb =
                TorboxClient(tok)
            suspendRunCatching {
                val id = tb.addMagnet(magnet, onlyIfCached = true) ?: return@suspendRunCatching null
                repeat(8) { attempt ->
                    tb.torrent(id)?.let { t -> tb.bestLink(t, torrent.filename)?.let { return@suspendRunCatching it } }
                    if (attempt < 7) delay(500)
                }
                null
            }.getOrNull()?.let { return it }
        }
        RealDebridAuth.ensureFreshOrKeep()
        AppPreferences.debrid.debridToken.takeIf { it.isNotBlank() }?.let { tok ->
            val rd =
                RealDebridClient(tok)
            suspendRunCatching {
                val key = "rd:${tok.hashCode()}:${torrent.infoHash.lowercase()}:${torrent.fileIdx ?: -1}"
                resolvedLinks[key]?.takeIf { it.expiresAt > System.currentTimeMillis() }?.let {
                    return@suspendRunCatching it.url
                }
                val owned = ownedTorrent(rd, tok, torrent.infoHash) ?: return@suspendRunCatching null
                val fileId = torrent.fileIdx?.plus(1)
                // A list entry has no file table; fetch it when several links exist so the add-on's exact file plays.
                val detail = if (owned.links.size > 1) rd.torrentInfo(owned.id) ?: owned else owned
                val url = detail.streamLink(fileId)?.let { rd.unrestrict(it)?.download } ?: return@suspendRunCatching null
                resolvedLinks[key] = CachedLink(url, System.currentTimeMillis() + RD_LINK_TTL_MS)
                if (resolvedLinks.size > 256) {
                    val now = System.currentTimeMillis()
                    resolvedLinks.entries.removeIf { it.value.expiresAt <= now }
                }
                url
            }.getOrNull()?.let { return it }
        }
        return null
    }

    private val INFO_HASH = Regex("^[0-9a-fA-F]{40}$")

    /** The account's finished torrents, held briefly: every stream start would otherwise page the whole locker. */
    private data class Locker(
        val torrents: List<RealDebridClient.Torrent>,
        val at: Long,
    )

    private val lockers = java.util.concurrent.ConcurrentHashMap<Int, Locker>()
    private const val RD_LOCKER_TTL_MS = 30_000L
    private const val RD_PAGE = 100

    private suspend fun ownedTorrent(
        rd: RealDebridClient,
        token: String,
        infoHash: String,
    ): RealDebridClient.Torrent? {
        val key = token.hashCode()
        val now = System.currentTimeMillis()
        val list =
            lockers[key]?.takeIf { now - it.at < RD_LOCKER_TTL_MS }?.torrents
                ?: readLocker(rd).also { lockers[key] = Locker(it, System.currentTimeMillis()) }
        return list.firstOrNull { it.status == "downloaded" && it.hash.equals(infoHash, true) }
    }

    private suspend fun readLocker(rd: RealDebridClient): List<RealDebridClient.Torrent> {
        val out = mutableListOf<RealDebridClient.Torrent>()
        var page = 1
        while (page <= 3) {
            val batch = rd.torrents(page, RD_PAGE)
            out += batch
            if (batch.size < RD_PAGE) break
            page++
        }
        return out
    }

    /** NZB → TorBox Usenet cache → permalink. Cached-only (`add_only_if_cached`); nothing starts a download. */
    suspend fun resolveNzb(
        nzbUrl: String,
        filename: String? = null,
    ): String? {
        AppPreferences.debrid.torboxToken.takeIf { it.isNotBlank() }?.let { tok ->
            val tb =
                TorboxClient(tok)
            suspendRunCatching {
                val id = tb.addNzb(nzbUrl, onlyIfCached = true) ?: return@suspendRunCatching null
                repeat(8) { attempt ->
                    tb.usenetItem(id)?.let { t -> tb.bestUsenetLink(t, filename)?.let { return@suspendRunCatching it } }
                    if (attempt < 7) delay(500)
                }
                null
            }.getOrNull()?.let { return it }
        }
        return null
    }
}

/** A torrent an add-on offered, with what picks its file inside a pack: [fileIdx] in the torrent's file order, and [filename]. */
@Serializable
data class TorrentRef(
    val infoHash: String,
    val sources: List<String> = emptyList(),
    val fileIdx: Int? = null,
    val filename: String? = null,
)
