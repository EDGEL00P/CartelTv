package com.carteltv.tv.ui.home

import com.carteltv.tv.data.preferences.LibraryPreferences
import com.carteltv.tv.data.preferences.WatchHistoryPreferences
import com.carteltv.tv.data.trakt.TraktClient
import com.carteltv.tv.data.watch.WatchHistoryStore
import com.carteltv.tv.data.watch.WatchNextPublisher
import com.carteltv.tv.ui.catalog.traktRef

/** A title reduced to what makes two spellings the same. */
internal fun titleKey(raw: String): String = raw.lowercase().filter { it.isLetterOrDigit() }

/** The player's own resume points that stand on Up Next: no live channels, one card per show, the episode played last first. */
internal fun resumeRecents(
    recents: List<WatchHistoryPreferences.RecentEntry>,
    limit: Int,
): List<WatchHistoryPreferences.RecentEntry> =
    recents
        .filterNot { it.ref.startsWith("live:") }
        // Finished titles leave the row: a completed film has nothing left to continue.
        .filterNot { WatchNextPublisher.isComplete(it.positionMs, it.durationMs) }
        .filter { it.url.isNotBlank() }
        .filter { WatchHistoryStore.presentable(splitTitle(it.title).name) }
        .distinctBy { titleKey(splitTitle(it.title).name) }
        .take(limit)

/** A saved or watchlisted title; [ref] is the library's id for it. */
internal data class ListedTitle(
    val ref: String,
    val type: String,
    val title: String,
    val year: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
)

/** The library's own saves first, as stored (newest first), then what only the Trakt watchlist holds. */
internal fun myList(
    saved: List<LibraryPreferences.Entry>,
    watchlist: List<TraktClient.WatchlistItem>,
    limit: Int,
): List<ListedTitle> {
    val own =
        saved.map {
            ListedTitle(it.id, it.type, it.name, it.year.ifBlank { null }, it.poster.ifBlank { null }, it.backdrop.ifBlank { null })
        }
    val tracked =
        watchlist.mapNotNull { w ->
            val type = if (w.series) "series" else "movie"
            traktRef(type, w.imdb, w.tmdb)?.let { ListedTitle(it, type, w.title, w.year?.toString()) }
        }
    return (own + tracked).distinctBy { "${it.type}:${titleKey(it.title)}" }.take(limit)
}

/** Episodes already out and not yet watched, newest first, one card per show. */
internal fun airedEpisodes(
    calendar: List<TraktClient.CalendarEpisode>,
    nowMs: Long,
    watched: (TraktClient.CalendarEpisode) -> Boolean,
): List<TraktClient.CalendarEpisode> =
    calendar
        .filter { e -> e.airedMs != null && e.airedMs <= nowMs && !watched(e) }
        .sortedByDescending { it.airedMs }
        .distinctBy { titleKey(it.show) }

/** Favourite channels first, then those watched lately ([recent] is newest first), then the provider's own order. */
internal fun <T> ownChannelsFirst(
    channels: List<T>,
    favourites: Set<String>,
    recent: List<String>,
    limit: Int,
    ref: (T) -> String,
): List<T> {
    val recency = recent.distinct().withIndex().associate { (i, r) -> r to i + 1 }
    return channels
        .sortedBy { c -> ref(c).let { r -> if (r in favourites) 0 else recency[r] ?: Int.MAX_VALUE } }
        .take(limit)
}

/** Games of followed teams first, then the favourite league's, each group in [order]. */
internal fun <T> followedFirst(
    games: List<T>,
    followed: (T) -> Boolean,
    favourite: (T) -> Boolean,
    order: Comparator<T>,
): List<T> =
    games
        .map { Triple(it, followed(it), favourite(it)) }
        .sortedWith(compareBy<Triple<T, Boolean, Boolean>>({ !it.second }, { !it.third }).thenBy(order) { it.first })
        .map { it.first }

/** The settings id a shelf answers to. Film catalogue rows come and go with the provider, so they move as one. */
internal fun homeRowId(shelfKey: String): String =
    if (shelfKey == "popular" || shelfKey.startsWith("vod:") || shelfKey.startsWith("cine:")) "catalog" else shelfKey

/** [rows] without the hidden ones, in the viewer's order. */
internal fun <T> arrangeRows(
    rows: List<T>,
    order: List<String>,
    hidden: Set<String>,
    key: (T) -> String,
): List<T> =
    rows
        .filterNot { homeRowId(key(it)) in hidden }
        .sortedBy { order.indexOf(homeRowId(key(it))) }

/** [candidates] without any whose title is already among [shown], however it is spelled there. Order is kept. */
internal fun <T> unseenTitles(
    candidates: List<T>,
    shown: Iterable<String>,
    title: (T) -> String,
): List<T> {
    val names = shown.map(::titleKey).toSet()
    return candidates.filter { titleKey(title(it)) !in names }
}
