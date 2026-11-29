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
import com.carteltv.tv.data.watch.WatchHistoryStore
import com.carteltv.tv.data.stremio.StremioClient
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.ui.components.rememberAppStarted
import com.carteltv.tv.ui.components.tidyRailTitle
import com.carteltv.tv.ui.home.splitTitle
import com.carteltv.tv.ui.home.titleKey
import com.carteltv.tv.ui.live.GuideMetadata
import java.util.Locale

/** The order a rail's titles take: the source's own, alphabetical, or best-rated first. */
internal enum class CatalogSort(
    @StringRes val label: Int,
) {
    FEATURED(R.string.catalog_sort_featured),
    AZ(R.string.catalog_sort_az),
    TOP_RATED(R.string.catalog_sort_top_rated),
    NEWEST(R.string.catalog_sort_newest),
}

/** What a browse item reduces to for ordering: its name, and the rating the source carries. */
internal data class CatalogSortKey(
    val title: String,
    val rating: Double? = null,
    val year: Int? = null,
    val added: Long? = null,
)

/** [items] in [sort] order. FEATURED keeps the source's own order; the others are stable, so titles the
 *  source ranks equal never swap places under them. */
internal fun <T> sortedForBrowse(
    items: List<T>,
    sort: CatalogSort,
    key: (T) -> CatalogSortKey,
): List<T> =
    when (sort) {
        CatalogSort.FEATURED -> items
        CatalogSort.AZ -> items.sortedBy { key(it).title.lowercase() }
        CatalogSort.TOP_RATED -> items.sortedByDescending { key(it).rating ?: Double.NEGATIVE_INFINITY }
        CatalogSort.NEWEST ->
            items.sortedWith(
                compareByDescending<T> { key(it).year ?: Int.MIN_VALUE }.thenByDescending { key(it).added ?: Long.MIN_VALUE },
            )
    }

/** The number a provider's rating string carries, when it is a number at all. */
internal fun ratingValue(rating: String?): Double? = rating?.trim()?.toDoubleOrNull()

/** The star label a rating becomes ("7.44" → "★ 7.4"): one decimal, always a dot, whatever the device's locale. */
internal fun ratingLabel(rating: String?): String? = ratingValue(rating)?.let { "★ " + String.format(Locale.ROOT, "%.1f", it) }

/** The sort key of a Stremio catalog item: its name and its IMDb rating. */
internal fun metumSortKey(m: StremioClient.Metum): CatalogSortKey = CatalogSortKey(m.name, ratingValue(m.imdbRating), year = m.releaseInfo?.take(4)?.toIntOrNull())

/** A provider category as the genre chips know it: the rail title tidied ("[EN] DISNEY" → "Disney"). */
internal fun genreOf(category: XtreamClient.Category): String = tidyRailTitle(category.category_name)

/** The genre chips: every provider category name, tidied, one chip however the source cased it. */
internal fun genreChips(categories: List<XtreamClient.Category>): List<String> =
    categories.map(::genreOf).filter { it.isNotBlank() }.distinctBy { it.lowercase() }

/** The provider categories a genre pick leaves on the page: its own rails — matched however the source
 *  cased the name — or every one of them for All. */
internal fun visibleCategoriesFor(
    categories: List<XtreamClient.Category>,
    genre: String?,
): List<XtreamClient.Category> = if (genre == null) categories else categories.filter { genreOf(it).equals(genre, ignoreCase = true) }

/** One rail of history is enough: a dozen cards covers a sitting, the way Netflix's own row caps itself. */
internal const val CONTINUE_WATCHING_CAP = 12

/** The refs each On Demand catalog resumes. Xtream films play under "movie:", Stremio films under "stremio:",
 *  and every episode — Xtream or Stremio — under "series:", so the Movies page takes both film prefixes and
 *  the Shows page the series one. */
private val MOVIE_REF_PREFIXES = listOf("movie:", "stremio:")

/** The catalog's Continue watching: its own kind of plays, each with a playable URL, one card per title
 *  however the episode spelled it, in the history's own recency order, capped at [CONTINUE_WATCHING_CAP]. */
internal fun catalogContinueWatching(
    recents: List<AppPreferences.RecentEntry>,
    movieCatalog: Boolean,
    limit: Int = CONTINUE_WATCHING_CAP,
): List<AppPreferences.RecentEntry> {
    val prefixes = if (movieCatalog) MOVIE_REF_PREFIXES else listOf("series:")
    return recents
        .filter { e -> e.url.isNotBlank() && prefixes.any { e.ref.startsWith(it) } && WatchHistoryStore.presentable(splitTitle(e.title).name) }
        .distinctBy { titleKey(splitTitle(it.title).name) }
        .take(limit)
}

/** Continue watching as the browse page holds it: the cards, and the removal a long-press asks for. */
internal data class ContinueWatching(
    val entries: List<AppPreferences.RecentEntry>,
    val onRemoved: (String) -> Unit,
)

/** The catalog's Continue watching, fresh whenever the player notes a playback (the host Activity resumes)
 *  or a card is removed — the same refresh Home's own row uses. */
@Composable
internal fun rememberContinueWatching(movieCatalog: Boolean): ContinueWatching {
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val entries = remember(tick, movieCatalog) { catalogContinueWatching(AppPreferences.recentEntries(), movieCatalog) }
    return ContinueWatching(entries, onRemoved = { ref ->
        AppPreferences.removeRecentByRef(ref)
        tick++
    })
}

/** Portrait art for history the player saved without a poster: the Cinemeta/TMDB lookup Home's Continue row
 *  shares, poster first because this rail's tiles are 2:3. Silent on a miss — the tile's monogram stands in. */
@Composable
internal fun rememberCwArt(entries: List<AppPreferences.RecentEntry>): Map<String, String> {
    var art by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val started = rememberAppStarted()
    LaunchedEffect(started, entries) {
        if (!started) return@LaunchedEffect
        for (e in entries.filter { it.poster.isBlank() }.distinctBy { GuideMetadata.cwArtKey(it.title) }) {
            val key = GuideMetadata.cwArtKey(e.title)
            if (art.containsKey(key)) continue
            val rich = suspendRunCatching { GuideMetadata.lookup(GuideMetadata.cwLookupTitle(e.title)) }.getOrNull()
            val url = rich?.let { it.poster ?: it.backdrop } ?: continue
            art = art + (key to url)
        }
    }
    return art
}

/** The year an IPTV title carries in brackets — "(1999)" or "[1999]" — the only year a film listing has. */
internal fun titleYear(raw: String): String? = TITLE_BRACKET_YEAR.find(raw)?.value?.filter { it.isDigit() }

private val TITLE_BRACKET_YEAR = Regex("""[(\[](?:19|20)\d{2}[)\]]""")

/** The focused-poster caption a provider tile shows: its parts joined — "1999 · ★ 7.4" — or null when the
 *  source carried none of them. */
internal fun posterMeta(vararg parts: String?): String? = parts.filterNotNull().joinToString(" · ").ifBlank { null }
