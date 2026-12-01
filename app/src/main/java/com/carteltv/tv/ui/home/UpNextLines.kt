package com.carteltv.tv.ui.home

import androidx.annotation.StringRes
import com.carteltv.tv.R
import com.carteltv.tv.data.watch.MediaTitle

/** A stored title split into what a person reads: the film or show, and an episode's place when the title carries it. */
internal data class TitleParts(
    val name: String,
    val season: Int? = null,
    val episode: Int? = null,
) {
    /** "S1, E2": an episode's place in the terms streaming apps use. Null for a film, or when the numbers are unknown. */
    val episodeLabel: String?
        get() = if (season != null && episode != null) "S$season, E$episode" else null
}

/**
 * Reads a title the way a person does: the film or show's name without the provider's tags, and an episode's
 * place kept apart for the line beneath.
 */
internal fun splitTitle(raw: String): TitleParts {
    val title = MediaTitle.parse(raw)
    return TitleParts(name = title.name, season = title.season, episode = title.episode)
}

/** What the card for something started in this app says: what OK will do, where the episode sits, and how long is left. */
internal fun resumeLine(
    text: (Int) -> String,
    parts: TitleParts,
    positionMs: Long,
    durationMs: Long,
): String {
    val left = if (durationMs <= 0) null else String.format(text(R.string.home_minutes_left), ((durationMs - positionMs) / 60_000L).coerceAtLeast(1L))
    return listOfNotNull(text(R.string.home_continue), parts.episodeLabel, left).joinToString(" \u00b7 ")
}

/** What the card for another app's Watch Next programme says: the row the system filed it under. */
@StringRes
internal fun watchNextLine(watchNextType: Int): Int =
    when (watchNextType) {
        // android.provider.TvContract.WatchNextPrograms: WATCH_NEXT_TYPE_CONTINUE, NEXT, NEW, then WATCHLIST.
        0 -> R.string.home_continue

        1 -> R.string.home_next_episode

        2 -> R.string.home_row_new

        3 -> R.string.home_watchlist

        // The provider leaves the type out when it does not know; the repository also passes it as Int.MAX_VALUE.
        else -> R.string.home_up_next
    }
