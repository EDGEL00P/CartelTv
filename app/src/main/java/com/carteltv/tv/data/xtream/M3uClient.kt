package com.carteltv.tv.data.xtream

import com.carteltv.tv.AppScope
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.OkHttpTransport
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.provider.ProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException

/**
 * An M3U playlist presented through the same surface as an Xtream server, so every screen works unchanged.
 * Channels, movies and series are told apart by link shape and name (see [M3uParser.kindOf]). The playlist is
 * downloaded once and reused for [TTL_MS]; the guide comes from the playlist's own `url-tvg` header or from the
 * guide links the user adds. The downloaded text is kept on disk as it arrives: a launch parses that instead of
 * downloading the playlist again, and a copy past [TTL_MS] is revalidated with its ETag/Last-Modified behind the
 * caller.
 */
class M3uClient(
    private val playlistUrl: String,
) : XtreamClient(playlistUrl, "", "") {
    override val kind: ProviderType get() = ProviderType.M3U

    /** The playlist server answered, but with [code] instead of the playlist. */
    class PlaylistRefusedException(
        val code: Int,
    ) : IllegalStateException("Playlist answered HTTP $code")

    /** One parsed playlist: the guide links it declared, and the maps every screen reads off its entries. */
    private class Loaded(
        entries: List<M3uParser.Entry>,
        val guides: List<String>,
        @Volatile var at: Long,
        /** The ETag or Last-Modified the server gave this download (see [ProviderUrlValidator]); blank when it gave none. */
        val validator: String,
    ) {
        val live = ArrayList<M3uParser.Entry>()
        val movies = ArrayList<M3uParser.Entry>()
        val shows = LinkedHashMap<String, MutableList<M3uParser.Episode>>()
        val urls = HashMap<Long, String>()
        val catchup = HashMap<Long, M3uParser.Entry>()
        val byUrl = HashMap<String, M3uParser.Entry>()
        val showIds: Map<Long, String>

        init {
            for (e in entries) {
                when (M3uParser.kindOf(e)) {
                    M3uParser.Kind.LIVE -> live += e
                    M3uParser.Kind.MOVIE -> movies += e
                    M3uParser.Kind.SERIES ->
                        M3uParser.episodeOf(e)?.let { (show, ep) -> shows.getOrPut(show) { ArrayList() } += ep }
                            ?: run { movies += e }
                }
            }
            val every = live + movies + shows.values.flatten().map { it.entry }
            every.forEach {
                urls[M3uParser.idOf(it.url)] = it.url
                byUrl[it.url] = it
                byUrl.putIfAbsent(it.url.substringBefore('?'), it)
            }
            live.forEach { if (it.catchupSource.isNotBlank()) catchup[M3uParser.idOf(it.url)] = it }
            showIds = shows.keys.associateBy { M3uParser.idOf("series:$it") }
        }
    }

    /** The saved playlist's validator, kept beside its text so a later launch can ask whether it changed. */
    @Serializable
    private class SavedPlaylist(val validator: String)

    private val savedMeta = PayloadDiskCache("m3u_playlist.json", SavedPlaylist.serializer())

    /** Cleaned up on every save, so a truncated download can never be mistaken for a listing. */
    private class Saved(val playlist: M3uParser.Playlist, val validator: String, val savedAt: Long)

    @Volatile private var loaded: Loaded? = null
    private val gate = Mutex()

    private suspend fun playlist(force: Boolean = false): Loaded =
        gate.withLock {
            val cur = loaded
            val now = System.currentTimeMillis()
            if (!force && cur != null && now - cur.at < TTL_MS) return cur
            // A playlist an earlier launch saved is parsed straight from disk: no download in front of the first
            // screen. Too old to trust is still served, and the conditional request runs behind the caller.
            if (!force && cur == null) {
                val saved = saved(now)
                if (saved != null) {
                    val listing = Loaded(saved.playlist.entries, saved.playlist.guideUrls, now, saved.validator)
                    loaded = listing
                    if (now - saved.savedAt >= TTL_MS) AppScope.io.launch { revalidate(saved.validator) }
                    return listing
                }
            }
            val result = download(if (force) "" else cur?.validator.orEmpty())
            val parsed = result.playlist
            if (parsed == null) {
                // 304: the stored playlist is still current, so it is not downloaded or parsed again.
                val c = requireNotNull(cur)
                c.at = now
                return c
            }
            // The download has already written the text and its validator; nothing more to keep.
            val listing = Loaded(parsed.entries, parsed.guideUrls, now, result.validator)
            loaded = listing
            listing
        }

    /** Asks the server whether the saved playlist changed; 200 replaces it, 304 only renews its age. */
    private suspend fun revalidate(validator: String) {
        // The held playlist stays readable while the request runs: the gate is not held across the network.
        val due = gate.withLock { loaded?.let { System.currentTimeMillis() - it.at >= TTL_MS } == true }
        if (!due) return
        val result = suspendRunCatching { download(validator) }.getOrNull() ?: return
        val parsed = result.playlist
        gate.withLock {
            val cur = loaded ?: return@withLock
            if (parsed == null) {
                // 304: the saved playlist is still current, so only its age is renewed.
                cur.at = System.currentTimeMillis()
                return@withLock
            }
            val listing = Loaded(parsed.entries, parsed.guideUrls, System.currentTimeMillis(), result.validator)
            loaded = listing
        }
    }

    /** The playlist text an earlier launch saved, or null when none was kept or it is too old to stand. */
    private suspend fun saved(now: Long): Saved? {
        val dir = CatalogDiskCache.dir ?: return null
        val key = CatalogDiskCache.accountKey(this)
        return withContext(Dispatchers.IO) {
            val meta = savedMeta.read(dir, key, now) ?: return@withContext null
            val text = File(dir, SAVED_TEXT)
            if (!text.isFile) return@withContext null
            val playlist =
                runCatching {
                    text.inputStream().bufferedReader(Charsets.UTF_8).use { M3uParser.parse(it.lineSequence()) }
                }.getOrNull()?.takeIf { it.entries.isNotEmpty() }
                    ?: return@withContext null
            Saved(playlist, meta.payload.validator, meta.savedAt)
        }
    }

    /** Puts the downloaded text in place and records its validator, so the next launch parses it instead. */
    private fun commit(
        tmp: File,
        dir: File,
        validator: String,
    ) {
        if (!tmp.renameTo(File(dir, SAVED_TEXT))) {
            tmp.delete()
            return
        }
        savedMeta.write(dir, CatalogDiskCache.accountKey(this), System.currentTimeMillis(), SavedPlaylist(validator))
    }

    /** [playlist] is null when the server answered 304 Not Modified. */
    private class Download(
        val playlist: M3uParser.Playlist?,
        val validator: String,
    )

    private suspend fun download(known: String): Download {
        val headers = mutableMapOf<String, String>()
        headers["User-Agent"] = OkHttpTransport.USER_AGENT
        ProviderUrlValidator.requestHeader(known)?.let { (name, value) -> headers[name] = value }

        return try {
            HttpSupport.getStream(playlistUrl, headers, connectMs = 15_000, readMs = 60_000).use { stream ->
                if (stream.code == 304) {
                    // A 304 to a request that sent no validator leaves nothing to reuse.
                    if (known.isBlank()) throw PlaylistRefusedException(stream.code)
                    return Download(null, known)
                }
                if (stream.code !in 200..299) throw PlaylistRefusedException(stream.code)

                val validator =
                    ProviderUrlValidator.of(
                        stream.headers["ETag"]?.firstOrNull(),
                        stream.headers["Last-Modified"]?.firstOrNull(),
                    )

                // OkHttp transparently decompresses gzip; the limited reader caps the decoded playlist.
                val input = LimitedInputStream(stream.body, MAX_BYTES)
                // The playlist's own text is what gets saved, so headers and DRM survive a reload because the parser
                // reads them again, and the saved copy is no larger than the download itself.
                val dir = CatalogDiskCache.dir
                val tmp = dir?.let { File(it, "$SAVED_TEXT.tmp") }
                val playlist =
                    if (tmp == null) {
                        input.bufferedReader(Charsets.UTF_8).use { M3uParser.parse(it.lineSequence()) }
                    } else {
                        withContext(Dispatchers.IO) {
                            tmp.outputStream().use { out -> input.copyTo(out) }
                            val parsed = tmp.inputStream().bufferedReader(Charsets.UTF_8).use { M3uParser.parse(it.lineSequence()) }
                            if (parsed.entries.isNotEmpty()) commit(tmp, dir, validator)
                            parsed
                        }
                    }
                Download(playlist, validator)
            }
        } catch (e: IOException) {
            throw IOException(HttpSupport.redact(e.message).ifBlank { "Could not download the playlist" })
        }
    }

    override suspend fun authenticate(): Pair<UserInfo?, ServerInfo?> {
        val p = playlist(force = true)
        if (p.live.isEmpty() && p.movies.isEmpty() && p.shows.isEmpty()) {
            throw IllegalStateException("No channels found. Is this an M3U playlist link?")
        }
        return null to null
    }

    /** Only asks the server for the headers, so a health check never downloads the whole playlist. */
    override suspend fun ping() {
        val headers = mapOf("User-Agent" to OkHttpTransport.USER_AGENT)
        val (code, _, _) = HttpSupport.requestFull(playlistUrl, "HEAD", headers, connectMs = 10_000, readMs = 10_000)
        // A host that refuses HEAD still serves the playlist; ask for its first byte instead.
        val answer =
            if (code == 405 || code == 501) {
                HttpSupport.requestFull(playlistUrl, "GET", headers + ("Range" to "bytes=0-0"), connectMs = 10_000, readMs = 10_000).first
            } else {
                code
            }
        if (answer == -1) throw IOException("No answer from the playlist server")
        if (answer !in 200..299) throw PlaylistRefusedException(answer)
    }

    override fun defaultGuideUrl(): String = loaded?.guides?.firstOrNull().orEmpty()

    private fun categories(entries: Collection<String>): List<Category> =
        entries.filter { it.isNotBlank() }.distinct().map { Category(it, it) }

    private fun visible(cats: List<Category>): List<Category> =
        if (AppPreferences.language.englishOnly) {
            cats.filter {
                LanguageFilter.keep(it.category_name, AppPreferences.language.contentLanguages)
            }
        } else {
            cats
        }

    private fun blocked(cats: List<Category>): Set<String> =
        if (AppPreferences.language.englishOnly) {
            LanguageFilter.blockedCategoryIds(
                cats,
                AppPreferences.language.contentLanguages,
            )
        } else {
            emptySet()
        }

    private fun keep(
        name: String,
        cat: String?,
        blocked: Set<String>,
    ) = !AppPreferences.language.englishOnly || (cat !in blocked && LanguageFilter.keep(name, AppPreferences.language.contentLanguages))

    override suspend fun liveCategories(): List<Category> = visible(categories(playlist().live.map { it.group }))

    override suspend fun liveStreams(categoryId: String?): List<LiveStream> {
        val p = playlist()
        val block = blocked(categories(p.live.map { it.group }))
        return p.live
            .asSequence()
            .filter { categoryId == null || it.group == categoryId }
            .filter { keep(it.name, it.group.ifBlank { null }, block) }
            .mapIndexed { i, e ->
                LiveStream(
                    num = i + 1,
                    name = e.name,
                    streamId = M3uParser.idOf(e.url),
                    icon = e.logo.ifBlank { null },
                    epgId = e.tvgId.ifBlank { null },
                    categoryId = e.group.ifBlank { null },
                )
            }.toList()
    }

    override suspend fun shortEpg(
        streamId: Long,
        limit: Int,
    ): List<EpgEntry> = emptyList()

    override suspend fun epgTable(streamId: Long): List<EpgEntry> = emptyList()

    override suspend fun movieCategories(): List<Category> = visible(categories(playlist().movies.map { it.group }))

    override suspend fun vodStreams(categoryId: String?): List<VodStream> {
        val p = playlist()
        val block = blocked(categories(p.movies.map { it.group }))
        return p.movies
            .asSequence()
            .filter { categoryId == null || it.group == categoryId }
            .filter { keep(it.name, it.group.ifBlank { null }, block) }
            .map { e ->
                VodStream(
                    name = e.name,
                    streamId = M3uParser.idOf(e.url),
                    icon = e.logo.ifBlank { null },
                    ext =
                        e.url
                            .substringBefore('?')
                            .substringAfterLast('.', "mp4")
                            .take(5)
                            .ifBlank { "mp4" },
                    categoryId = e.group.ifBlank { null },
                )
            }.toList()
    }

    override suspend fun vodInfo(vodId: Long): VodInfo? {
        val e = playlist().movies.firstOrNull { M3uParser.idOf(it.url) == vodId } ?: return null
        return VodInfo(name = e.name, genre = e.group.ifBlank { null })
    }

    override suspend fun seriesCategories(): List<Category> =
        visible(
            categories(
                playlist()
                    .shows.values
                    .flatten()
                    .map { it.entry.group },
            ),
        )

    override suspend fun series(categoryId: String?): List<Series> {
        val p = playlist()
        return p.shows.entries
            .asSequence()
            .filter { (_, eps) -> categoryId == null || eps.first().entry.group == categoryId }
            .filter { (name, eps) ->
                keep(
                    name,
                    eps
                        .first()
                        .entry.group
                        .ifBlank { null },
                    emptySet(),
                )
            }.map { (name, eps) ->
                Series(
                    seriesId = M3uParser.idOf("series:$name"),
                    name = name,
                    cover =
                        eps
                            .first()
                            .entry.logo
                            .ifBlank { null },
                    categoryId =
                        eps
                            .first()
                            .entry.group
                            .ifBlank { null },
                )
            }.toList()
    }

    /** A playlist carries no show details beyond the listing's own, so only the episodes come back. */
    override suspend fun seriesDetails(seriesId: Long): SeriesDetails {
        val p = playlist()
        val name = p.showIds[seriesId] ?: return SeriesDetails(null, emptyMap())
        val seasons =
            p.shows[name]
                .orEmpty()
                .sortedWith(compareBy({ it.season }, { it.number }))
                .groupBy({ it.season }) {
                    Episode(
                        id = M3uParser.idOf(it.entry.url).toString(),
                        title = it.title,
                        episodeNum = it.number,
                        ext =
                            it.entry.url
                                .substringBefore('?')
                                .substringAfterLast('.', "mp4")
                                .take(5),
                    )
                }
        return SeriesDetails(null, seasons)
    }

    private fun urlFor(id: Long): String =
        checkNotNull(loaded) { "The playlist has not loaded" }.urls[id]
            ?: throw IllegalArgumentException("No playlist entry for id $id")

    override fun liveUrl(
        id: Long,
        hls: Boolean?,
    ): String = urlFor(id)

    override fun timeshiftUrl(
        id: Long,
        startMs: Long,
        endMs: Long,
        hls: Boolean?,
    ): String {
        val live = urlFor(id)
        val e = loaded?.catchup?.get(id) ?: return live
        return M3uParser.catchupUrl(e.catchupSource, live, startMs, endMs)
    }

    override fun movieUrl(
        id: Long,
        ext: String?,
    ): String = urlFor(id)

    override fun streamMeta(url: String): StreamMetadata? {
        val l = loaded ?: return null
        // A provider switch may have replaced the playlist since the URL was produced: a miss
        // simply plays without headers, never with another channel's headers.
        val e = l.byUrl[url] ?: l.byUrl[url.substringBefore('?')] ?: return null
        if (e.headers.isEmpty() && e.drm == null) return null
        return StreamMetadata(e.headers, e.drm)
    }

    override fun episodeUrl(
        id: String,
        ext: String?,
    ): String = urlFor(requireNotNull(id.toLongOrNull()) { "Not a playlist episode id: $id" })

    companion object {
        private const val TTL_MS = 10 * 60_000L

        /** Largest playlist read, before or after gzip; a hostile or broken link must not exhaust a low-RAM TV. */
        private const val MAX_BYTES = 40_000_000L

        /** The saved playlist, raw: the exact text the server sent, parsed again on the next launch. */
        private const val SAVED_TEXT = "m3u_playlist.m3u"
    }
}
