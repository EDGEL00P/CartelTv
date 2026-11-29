package com.carteltv.tv.ui.home

import androidx.annotation.StringRes
import com.carteltv.tv.R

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

/** The episode tail the player titles carry: "Show S1 E2", "Show S1E2", and an episode's own name after a colon. */
private val EPISODE_TAIL = Regex("""\s+[sS](\d{1,2})\s*[eE](\d{1,4})(?:\s*[:\-\u2013]\s*.*)?$""")

/**
 * A language tag some feeds set in front of a title ("EN My Name Is Earl"). Only tags that are never the first
 * word of an English title are listed: "IT Crowd", "NO TIME TO DIE", "US Marshals" and "EL CAMINO" keep theirs.
 */
private val LANGUAGE_LEAD = Regex("""^(?:AR|BN|CS|EN|ES|FR|HI|HU|JA|KO|NL|PL|PT|RO|RU|SV|TA|TE|TH|TR|UA|UR|VI|ZH)\s+""")

/**
 * Reads a title the way a person does. The player stores an episode as one line, so the show's name comes
 * out as the title and the episode's place is kept apart for the line beneath. Anything else is left as it is.
 */
internal fun splitTitle(raw: String): TitleParts {
    val tail = EPISODE_TAIL.find(raw)
    val head = if (tail != null) raw.substring(0, tail.range.first) else raw
    val name = LANGUAGE_LEAD.replace(head, "").trim().ifBlank { raw.trim() }
    return TitleParts(
        name = name,
        season = tail?.groupValues?.get(1)?.toIntOrNull(),
        episode = tail?.groupValues?.get(2)?.toIntOrNull(),
    )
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
