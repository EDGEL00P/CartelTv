package com.carteltv.tv.ui.catalog

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.WatchHistoryPreferences
import com.carteltv.tv.data.stremio.StremioClient
import com.carteltv.tv.data.watch.WatchHistoryStore
import com.carteltv.tv.data.watch.WatchNextPublisher
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.ui.components.rememberAppStarted
import com.carteltv.tv.ui.components.tidyRailTitle
import com.carteltv.tv.ui.home.splitTitle
import com.carteltv.tv.ui.home.titleKey
import com.carteltv.tv.ui.live.GuideMetadata
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** The order a rail's titles take: the source's own, alphabetical, best-rated, newest release or latest addition first. */
internal enum class CatalogSort(
    @StringRes val label: Int,
) {
    FEATURED(R.string.catalog_sort_featured),
    AZ(R.string.catalog_sort_az),
    TOP_RATED(R.string.catalog_sort_top_rated),
    NEWEST(R.string.catalog_sort_newest),
    ADDED(R.string.catalog_recently_added),
}

/** What a browse item reduces to for ordering: its name, and the rating the source carries. */
internal data class CatalogSortKey(
    val title: String,
    val rating: Double? = null,
    val year: Int? = null,
    val added: Long? = null,
)

/** [items] in [sort] order. FEATURED keeps the source's own order; the others are stable, so titles the
 *  source ranks equal never swap places under them. Each item's [key] is read once: a provider's key parses
 *  the title, and a sort that asked for it on every comparison stalled a catalog of thousands. */
internal fun <T> sortedForBrowse(
    items: List<T>,
    sort: CatalogSort,
    key: (T) -> CatalogSortKey,
): List<T> {
    val order: Comparator<Pair<T, CatalogSortKey>> =
        when (sort) {
            CatalogSort.FEATURED -> {
                return items
            }

            CatalogSort.AZ -> {
                return items.map { it to key(it).title.lowercase() }.sortedBy { it.second }.map { it.first }
            }

            CatalogSort.TOP_RATED -> {
                compareByDescending { it.second.rating ?: Double.NEGATIVE_INFINITY }
            }

            CatalogSort.NEWEST -> {
                compareByDescending<Pair<T, CatalogSortKey>> { it.second.year ?: Int.MIN_VALUE }
                    .thenByDescending { it.second.added ?: Long.MIN_VALUE }
            }

            CatalogSort.ADDED -> {
                compareByDescending { it.second.added ?: Long.MIN_VALUE }
            }
        }
    return items.map { it to key(it) }.sortedWith(order).map { it.first }
}

/** The sort key of a Stremio catalog item: its name and its rating. */
internal fun metumSortKey(m: StremioClient.Metum): CatalogSortKey =
    CatalogSortKey(m.name, m.score?.value, year = m.releaseInfo?.take(4)?.toIntOrNull())

/** The sort key of a provider film: IPTV film names carry the year ("The Matrix (1999)"). */
internal fun movieSortKey(m: XtreamClient.VodStream): CatalogSortKey =
    CatalogSortKey(m.title.name, m.score?.value, m.title.year?.toIntOrNull(), m.added?.toLongOrNull())

/** The sort key of a provider series: its first-aired year and the panel's last change to it. */
internal fun seriesSortKey(s: XtreamClient.Series): CatalogSortKey =
    CatalogSortKey(s.title.name, s.score?.value, s.releaseDate?.take(4)?.toIntOrNull(), s.lastModified?.toLongOrNull())

/** Provider VOD categories that are adult-only. Matched on the raw name so "18+", "XXX", "Adult" and
 *  their common IPTV spellings are caught; "Adult Swim"/"Adult Animation" are left alone. */
internal fun isAdultCategory(category: XtreamClient.Category): Boolean {
    val n = category.category_name.lowercase()
    return "xxx" in n || "porn" in n || "erotic" in n || "nsfw" in n ||
        Regex("""\b18\s*\+""").containsMatchIn(n) ||
        (Regex("""\badults?\b""").containsMatchIn(n) && "swim" !in n && "animation" !in n)
}

/** A provider category as the genre chips know it: the rail title tidied ("[EN] DISNEY" → "Disney"). */
internal fun genreOf(category: XtreamClient.Category): String = tidyRailTitle(category.category_name)

/** The genre chips: every provider category name, tidied, one chip however the source cased it. */
internal fun genreChips(categories: List<XtreamClient.Category>): List<String> =
    categories
        .filterNot(::isAdultCategory)
        .map(::genreOf)
        .filter { it.isNotBlank() }
        .distinctBy { it.lowercase() }

/** The provider categories a genre pick leaves on the page: its own rails — matched however the source
 *  cased the name — or every one of them for All. Adult categories never surface. */
internal fun visibleCategoriesFor(
    categories: List<XtreamClient.Category>,
    genre: String?,
): List<XtreamClient.Category> {
    val safe = categories.filterNot(::isAdultCategory)
    return if (genre == null) safe else safe.filter { genreOf(it).equals(genre, ignoreCase = true) }
}

/** One rail of history is enough: a dozen cards covers a sitting. */
internal const val CONTINUE_WATCHING_CAP = 12

/** The refs each On Demand catalog resumes. Xtream films play under "movie:", Stremio films under "stremio:",
 *  and every episode — Xtream or Stremio — under "series:", so the Movies page takes both film prefixes and
 *  the Shows page the series one. */
private val MOVIE_REF_PREFIXES = listOf("movie:", "stremio:")

/** The catalog's Continue watching: its own kind of plays, each with a playable URL, one card per title
 *  however the episode spelled it, in the history's own recency order, capped at [CONTINUE_WATCHING_CAP]. */
internal fun catalogContinueWatching(
    recents: List<WatchHistoryPreferences.RecentEntry>,
    movieCatalog: Boolean,
    limit: Int = CONTINUE_WATCHING_CAP,
): List<WatchHistoryPreferences.RecentEntry> {
    val prefixes = if (movieCatalog) MOVIE_REF_PREFIXES else listOf("series:")
    return recents
        .filter { e ->
            e.url.isNotBlank() && prefixes.any { e.ref.startsWith(it) } &&
                // A title watched to the end is not something to continue.
                !WatchNextPublisher.isComplete(e.positionMs, e.durationMs) &&
                WatchHistoryStore.presentable(splitTitle(e.title).name)
        }.distinctBy { titleKey(splitTitle(it.title).name) }
        .take(limit)
}

/** Continue watching as the browse page holds it: the cards, and the removal a long-press asks for. */
internal data class ContinueWatching(
    val entries: List<WatchHistoryPreferences.RecentEntry>,
    val onRemoved: (String) -> Unit,
)

/** Counts the host Activity's resumes: the player runs in its own Activity, so coming back from playback is one,
 *  and what was read from the watch history before it is stale. */
@Composable
internal fun rememberResumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return tick
}

/** The catalog's Continue watching, fresh whenever the player notes a playback (the host Activity resumes)
 *  or a card is removed — the same refresh Home's own row uses. */
@Composable
internal fun rememberContinueWatching(movieCatalog: Boolean): ContinueWatching {
    val resumes = rememberResumeTick()
    var removals by remember { mutableIntStateOf(0) }
    val entries =
        remember(resumes, removals, movieCatalog) { catalogContinueWatching(AppPreferences.watchHistory.recentEntries(), movieCatalog) }
    return ContinueWatching(entries, onRemoved = { ref ->
        AppPreferences.watchHistory.removeRecentByRef(ref)
        removals++
    })
}

/** Art for history saved without a picture: the Cinemeta/TMDB lookup Home's Continue row shares, backdrop
 *  first because Continue watching cards are 16:9. Silent on a miss: the card's title still names it. */
@Composable
internal fun rememberCwArt(entries: List<WatchHistoryPreferences.RecentEntry>): Map<String, String> {
    var art by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val started = rememberAppStarted()
    LaunchedEffect(started, entries) {
        if (!started) return@LaunchedEffect
        val missing =
            entries
                .filter { it.poster.isBlank() }
                .distinctBy { GuideMetadata.cwArtKey(it.title) }
                .filter { !art.containsKey(GuideMetadata.cwArtKey(it.title)) }
        if (missing.isEmpty()) return@LaunchedEffect
        val found =
            coroutineScope {
                missing
                    .map { e ->
                        async {
                            val key = GuideMetadata.cwArtKey(e.title)
                            val rich = suspendRunCatching { GuideMetadata.lookup(GuideMetadata.cwLookupTitle(e.title)) }.getOrNull()
                            val url = rich?.let { it.backdrop ?: it.poster }
                            if (url != null) key to url else null
                        }
                    }.awaitAll()
                    .filterNotNull()
                    .toMap()
            }
        if (found.isNotEmpty()) art = art + found
    }
    return art
}

/** The focused-poster caption a provider tile shows: its parts joined — "1999 · 7.4/10" — or null when the
 *  source carried none of them. */
internal fun posterMeta(vararg parts: String?): String? = parts.filterNotNull().joinToString(" · ").ifBlank { null }
