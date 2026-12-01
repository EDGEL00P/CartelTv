package com.carteltv.tv.ui.catalog
import android.content.res.Resources
import androidx.annotation.StringRes
import com.carteltv.tv.AppScope
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.CollectionThemes
import com.carteltv.tv.data.discovery.DiscoveryFeeds
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.stremio.AddonLibrary
import com.carteltv.tv.data.stremio.StremioClient
import com.carteltv.tv.data.xtream.LanguageFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val MAX_ROWS = 12
private const val MAX_CATALOG_ITEMS = 100
private const val MAX_CATALOG_PAGES = 10
private const val CATALOG_ROW_TTL_MS = 30 * 60_000L
private const val MAX_ENTRIES = 16

/** Short in-memory cache for built rails so revisiting On Demand does not refetch the same rows. */
private object RowCache {
    private data class Entry(
        val at: Long,
        val rows: List<CatalogRow>,
    )

    private val lock = Mutex()

    // Access order, so the rows a viewer has been longest without drop first.
    private val map = LinkedHashMap<String, Entry>(64, 0.75f, true)
    private val revalidating = mutableSetOf<String>()

    suspend fun get(
        key: String,
        onUpdated: (suspend (List<CatalogRow>) -> Unit)? = null,
        load: suspend () -> List<CatalogRow>,
    ): List<CatalogRow> {
        val now = System.currentTimeMillis()
        val cached = lock.withLock { map[key] }
        if (cached != null && now - cached.at < CATALOG_ROW_TTL_MS) return cached.rows
        // Stale-while-revalidate: the last answer paints now; a newer one replaces it when it lands.
        if (cached != null && onUpdated != null) {
            val fresh = synchronized(revalidating) { revalidating.add(key) }
            if (fresh) {
                AppScope.io.launch {
                    val rows = suspendRunCatching { load() }.getOrNull()
                    synchronized(revalidating) { revalidating.remove(key) }
                    if (rows != null && rows.isNotEmpty()) {
                        lock.withLock { put(key, Entry(System.currentTimeMillis(), rows)) }
                        onUpdated(rows)
                    }
                }
            }
            return cached.rows
        }
        val rows = load()
        if (rows.isNotEmpty()) lock.withLock { put(key, Entry(System.currentTimeMillis(), rows)) }
        return rows
    }

    private fun put(
        key: String,
        entry: Entry,
    ) {
        map[key] = entry
        while (map.size > MAX_ENTRIES) map.remove(map.keys.first())
    }

    /** Drops addon rails so the next load refetches them (install, remove, reorder). */
    suspend fun invalidateStremio() {
        lock.withLock { map.keys.removeAll { it.startsWith("stremio:") } }
    }
}

/** Clears cached add-on catalog rails; the next Movies/Shows/Home load fetches the current addon set. */
internal suspend fun invalidateCatalogRows() = RowCache.invalidateStremio()

/** Kitsu and other anime add-ons list movies and series together under this catalog type; each item names its own. */
private const val ANIME_TYPE = "anime"

internal data class CatalogRow(
    val title: String,
    val items: List<StremioClient.Metum>,
    /** First-party rails name themselves from resources; add-on and shelf rails carry their source's [title]. */
    @StringRes val titleRes: Int? = null,
)

/** Words in an add-on's own (English) catalog name that already say what kind of title it lists. */
private val KIND_WORDS = mapOf("movie" to listOf("movie", "film"), "series" to listOf("series", "show", "tv"))

/**
 * One row per installed-add-on catalog of [type] that needs no required extra (e.g. search), plus the [type] items of
 * anime catalogs. A catalog named for its list alone ("Popular") gets the kind after it ("Popular movies"). Throws
 * when every catalog failed, so the page can say so instead of showing an empty catalogue.
 */
internal suspend fun loadCatalogRows(
    resources: Resources,
    type: String,
    maxRows: Int = MAX_ROWS,
    /** Called with a newer answer after a stale one has already been returned (stale-while-revalidate). */
    onUpdated: (suspend (List<CatalogRow>) -> Unit)? = null,
): List<CatalogRow> {
    val langKey =
        if (AppPreferences.language.englishOnly) {
            AppPreferences.language.contentLanguages
                .map { it.code }
                .sorted()
                .joinToString(",")
        } else {
            "all"
        }
    val addonSig = AddonLibrary.defaultUrls().joinToString("|")
    return RowCache.get("stremio:$type:$maxRows:$langKey:$addonSig", onUpdated = onUpdated) {
        // Unreachable manifests must not read as an empty catalogue: if every configured add-on failed to
        // answer, the page says so instead of silently showing only the provider's list.
        val addons = AddonLibrary.refresh()
        if (addons.isEmpty() && AddonLibrary.defaultUrls().isNotEmpty()) {
            throw java.io.IOException("no add-on manifest answered: ${AddonLibrary.lastErrors.joinToString("; ")}")
        }
        val kindWords = KIND_WORDS[type].orEmpty()
        val named = if (type == "series") R.string.catalog_rail_shows else R.string.catalog_rail_movies
        val wanted = if (AppPreferences.language.englishOnly) AppPreferences.language.contentLanguages else null
        val rows =
            coroutineScope {
                catalogSources(AddonLibrary.refresh(), type)
                    .take(maxRows)
                    .map { (addon, cd) ->
                        async {
                            suspendRunCatching { addon.catalogItems(cd) }.map { fetched ->
                                val items =
                                    fetched
                                        .filter { cd.type == type || it.type == type }
                                        .filter { wanted == null || LanguageFilter.keep(it.name, wanted) }
                                val base = (cd.name ?: cd.id).trim()
                                val title =
                                    if (kindWords.any { base.contains(it, ignoreCase = true) }) {
                                        base
                                    } else {
                                        resources.getString(named, base)
                                    }
                                CatalogRow(title, items)
                            }
                        }
                    }.awaitAll()
            }
        // Some catalogs answering is a page; none answering is a failure the page says, not an empty catalogue.
        if (rows.isNotEmpty() && rows.all { it.isFailure }) rows.first().getOrThrow()
        mergeCatalogRows(rows.mapNotNull { it.getOrNull() })
    }
}

/**
 * The house's own content Sections: trending, popular, top rated, coming soon and in cinemas, fed by real TMDB
 * metadata. One rail per feed; the page's media kind picks the movie or series leg of each.
 */
internal suspend fun loadContentRows(
    apiKey: String,
    media: String,
): List<CatalogRow> =
    RowCache.get("content:$media") {
        DiscoveryFeeds.content(apiKey, media).map { row ->
            CatalogRow("", row.cards.map { c -> tmdbMetum(media, c) }, row.titleRes)
        }
    }

/** Every TMDB genre for the media kind ("movie"/"tv") as its own first-party rail; empty feeds drop silently. */
internal suspend fun loadGenreRows(
    apiKey: String,
    kind: String,
    genres: List<DiscoveryFeeds.Genre>,
): List<CatalogRow> =
    RowCache.get("genres:$kind") {
        coroutineScope {
            genres
                .map { genre ->
                    async {
                        val cards = suspendRunCatching { DiscoveryFeeds.discover(apiKey, kind, genre.id) }.getOrDefault(emptyList())
                        if (cards.isEmpty()) null else CatalogRow(genre.name, cards.map { c -> tmdbMetum(kind, c) })
                    }
                }.awaitAll()
                .filterNotNull()
        }
    }

/** CartelTV's own theme Sections, resolved against TMDB's real per-kind genres; unresolvable themes drop silently. */
internal suspend fun loadThemeRows(
    apiKey: String,
    kind: String,
    genres: List<DiscoveryFeeds.Genre>,
): List<CatalogRow> =
    RowCache.get("themes:$kind") {
        coroutineScope {
            CollectionThemes.THEMES
                .map { theme ->
                    async {
                        val ids = theme.genreNames.mapNotNull { name -> matchGenre(genres, name) }
                        if (theme.genreNames.isNotEmpty() && ids.isEmpty()) return@async null
                        val query =
                            buildString {
                                append("discover/").append(kind).append("?sort_by=").append(theme.sortBy)
                                if (ids.isNotEmpty()) append("&with_genres=").append(ids.joinToString("|"))
                                append(theme.extraQuery)
                            }
                        val cards = DiscoveryFeeds.path(apiKey, query)
                        if (cards.isEmpty()) null else CatalogRow(theme.key, cards.map { c -> tmdbMetum(kind, c) }, theme.title)
                    }
                }.awaitAll()
                .filterNotNull()
        }
    }

private fun matchGenre(
    genres: List<DiscoveryFeeds.Genre>,
    name: String,
): Int? =
    genres.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
        ?: genres.firstOrNull { it.name.contains(name, ignoreCase = true) }?.id

/** Real-metadata title → house tile: TMDB id namespaced by kind, correct series/movie type, art + rating. */
private fun tmdbMetum(
    media: String,
    c: DiscoveryFeeds.Card,
): StremioClient.Metum =
    StremioClient.Metum(
        id = "tmdb:${if (media == "tv") "tv" else "movie"}:${c.id}",
        type = if (media == "tv") "series" else "movie",
        name = c.title,
        poster = DiscoveryFeeds.posterUrl(c.poster),
        // The stage paints the picked title full-screen; a portrait poster stretched across it is the one thing
        // a streaming billboard never shows, so the feed's own 16:9 still rides along for the backdrop.
        background = DiscoveryFeeds.backdropUrl(c.backdrop),
        // The overview is already in the feed: the hero says what the title is about without another lookup.
        description = c.overview?.takeIf { it.isNotBlank() },
        releaseInfo = c.year,
        imdbRating = c.rating?.figure,
    )

/**
 * Every page of [catalog] up to the caps; a catalog that declares no `skip` has only the one. A failed first page
 * throws; a later page that fails ends the list at the pages already read.
 */
private suspend fun AddonLibrary.Loaded.catalogItems(catalog: StremioClient.Manifest.CatalogDecl): List<StremioClient.Metum> {
    val items = mutableListOf<StremioClient.Metum>()
    val seenIds = mutableSetOf<String>()
    var skip = 0
    var pages = 0
    while (pages < MAX_CATALOG_PAGES && items.size < MAX_CATALOG_ITEMS) {
        val batch =
            try {
                client.catalog(catalog.type, catalog.id, skip = skip)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (pages == 0) throw e
                break
            }
        if (batch.isEmpty()) break
        var added = 0
        batch.forEach { metum ->
            if (seenIds.add(metum.id)) {
                items += metum
                added += 1
            }
        }
        if (added == 0 || !catalog.isPaged) break
        skip += batch.size
        pages += 1
    }
    return items.take(MAX_CATALOG_ITEMS)
}

/**
 * The browsable catalogs (no required extra such as search) of [type], then the anime ones, whose items are sorted
 * by their own type. Cinemeta's stock lists are only the fallback: AIOMetadata, AIOStreams and similar all-in-one
 * add-ons re-serve the same Popular/Featured lists, so keeping both showed every rail twice; an anime list does not
 * stand in for them. Metadata is unaffected: it comes from whichever installed addon serves meta.
 */
internal fun catalogSources(
    addons: List<AddonLibrary.Loaded>,
    type: String,
): List<Pair<AddonLibrary.Loaded, StremioClient.Manifest.CatalogDecl>> {
    val browsable =
        addons.flatMap { a ->
            a.manifest.catalogs
                .filter { it.isBrowsable && (it.type == type || it.type == ANIME_TYPE) }
                .map { a to it }
        }
    val replacesCinemeta = browsable.any { (a, cd) -> cd.type == type && !AddonLibrary.isCinemeta(a) }
    return browsable
        .filterNot { (a, _) -> replacesCinemeta && AddonLibrary.isCinemeta(a) }
        .sortedBy { (_, cd) -> cd.type != type }
}

/** One rail per list name: two add-ons serving "Popular Movies" become one rail, each title once, first source first. */
internal fun mergeCatalogRows(rows: List<CatalogRow>): List<CatalogRow> =
    rows
        .groupBy { r -> r.title.lowercase().filter { it.isLetterOrDigit() } }
        .values
        .map { same -> CatalogRow(same.first().title, same.flatMap { it.items }.distinctBy { it.id }) }
        .filter { it.items.isNotEmpty() }
