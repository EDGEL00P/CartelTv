package com.carteltv.tv.data.espn

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/**
 * Remote data source for ESPN's public scoreboard API. It only fetches and maps; caching, sharing requests and
 * snapshots belong to [ScoreboardRepository], and parsing to [EspnScoreboardMapper].
 */
class EspnScoreboardClient : ScoreboardSource {
    @Serializable data class Score(
        val name: String,
        val detail: String,
        val state: String,
        val logoA: String?,
        val abbrA: String?,
        val scoreA: String?,
        val logoB: String?,
        val abbrB: String?,
        val scoreB: String?,
        val nameA: String? = null,
        val nameB: String? = null,
        val recordA: String? = null,
        val recordB: String? = null,
        val startMs: Long = 0L,
        val network: String? = null,
        val leagueLogo: String? = null,
        /** Every broadcaster the source lists for the game, [network] first; sources disagree on who airs what. */
        val networks: List<String> = emptyList(),
        /** The ground ("Lenovo Center") and where it is ("Raleigh, NC"), when the feed says. */
        val venue: String? = null,
        val location: String? = null,
        /** True for an arena or roofed ground, where the weather does not matter; null when the feed does not say. */
        val indoor: Boolean? = null,
        /** Editor's notes for the event ("Grand Final", "Game 7") — how a big game is recognised. */
        val notes: List<String> = emptyList(),
        /**
         * Period/half/quarter number (0 before the start) and the clock exactly as the feed shows it. The
         * direction is the sport's: clock sports count down ("5:32" is time left), soccer counts up ("67'" is
         * time played, "90'+3'" past regulation).
         */
        val period: Int = 0,
        val clock: String? = null,
        /** The feed's own one-line status: "End of 1st", "Halftime", "Final", "FT", "3/17 - 1:30 AM EDT". */
        val shortDetail: String? = null,
        /** Each team's brand colours as the feed gives them: six hex digits, no "#". A is the home side, B the away side. */
        val colorA: String? = null,
        val altColorA: String? = null,
        val colorB: String? = null,
        val altColorB: String? = null,
        /** The book's line in its parts, so a header can name the book and show both prices; null when no active book. */
        val odds: Odds? = null,
        /** ESPN's team ids (A is the home side), and the league path the board came from: the key a game's photo is found by. */
        val idA: String? = null,
        val idB: String? = null,
        val leaguePath: String? = null,
        /** A real game/highlight image from the scoreboard, when the feed supplies one. */
        val image: String? = null,
        /** ESPN's id for the game, the key to its summary; null for games from other sources. */
        val eventId: String? = null,
        /** ESPN's id for the ground, the key to its photograph. */
        val venueId: String? = null,
        /** Live play state while a game is under way: down/distance/field position for American football, possession where the feed provides it. */
        val situation: Situation? = null,
        /** Over without being played (cancelled, postponed): no score and no result; [shortDetail] says which. */
        val calledOff: Boolean = false,
        /** A live score the viewer's delay has not served yet: the board knows it, the scorebug must not show it. */
        val held: Boolean = false,
        /**
         * The feed's own clock in seconds while the game is on. The direction is the sport's: clock sports send
         * time left, soccer sends time elapsed, so the same number means opposite things and must not be read as
         * one. Null before the start and after the end.
         */
        val clockSeconds: Double? = null,
    ) {
        /** The key a game is followed, alerted and listed under: two games can share a name (a doubleheader). */
        val key: String get() = eventId ?: "$name@$startMs"
    }

    /** Live play state: football down/distance/red zone, baseball count/outs/bases, hockey power play, or possession. */
    @Serializable data class Situation(
        val downDistance: String? = null,
        val spot: String? = null,
        /** Yards from the ball to the end zone the offence is attacking, when the feed gives the number: 3 on the 3. */
        val yardsToEndZone: Int? = null,
        val possession: String? = null,
        /** Inside the defence's 20-yard line on a live down; false between plays such as a kickoff or an extra point. */
        val redZone: Boolean = false,
        val balls: Int? = null,
        val strikes: Int? = null,
        val outs: Int? = null,
        val onFirst: Boolean = false,
        val onSecond: Boolean = false,
        val onThird: Boolean = false,
        val isPowerPlay: Boolean = false,
    )

    /** The book's own line, as names and numbers rather than one sentence. */
    @Serializable data class Odds(
        val book: String? = null,
        /** The spread as the feed writes it: "CIN -6.5". */
        val spread: String? = null,
        /** The total, assembled from the feed's over/under number. */
        val total: String? = null,
        val homeMoneyLine: String? = null,
        val awayMoneyLine: String? = null,
    ) {
        /** "CIN -6.5 \u00b7 O/U 45.5": the halves a schedule row has room for. */
        val line: String? get() = listOfNotNull(spread, total).joinToString(" \u00b7 ").ifBlank { null }
    }

    /** [date] is yyyyMMdd; null means today. */
    override suspend fun scoreboard(
        sportPath: String,
        date: String?,
    ): List<Score> = scoreboardOrNull(sportPath, date) ?: emptyList()

    /** Null when the request or the document failed; an empty list only when ESPN really lists no games. */
    override suspend fun scoreboardOrNull(
        sportPath: String,
        date: String?,
    ): List<Score>? =
        try {
            // Paths another source assembles (national cricket sides, boxing) are no ESPN league; there is nothing to ask.
            if (sportPath in CricketInternationalsClient.PATHS || sportPath in BoxingClient.PATHS) return emptyList()
            val body = EspnApi.get("$BASE_URL/$sportPath/scoreboard${query(sportPath, date)}")
            EspnScoreboardMapper
                .toScores(body, maxEvents = if (sportPath in COLLEGE_QUERY) MAX_COLLEGE_EVENTS else MAX_EVENTS)
                .map { it.copy(leaguePath = sportPath) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    companion object {
        private const val BASE_URL = "https://site.api.espn.com/apis/site/v2/sports"
        private const val MAX_EVENTS = 30
        private const val MAX_COLLEGE_EVENTS = 150

        /** College boards show only a few featured games unless the division and a page size are asked for. */
        private val COLLEGE_QUERY =
            mapOf(
                "football/college-football" to "groups=80&limit=150",
                "basketball/mens-college-basketball" to "groups=50&limit=150",
                "basketball/womens-college-basketball" to "groups=50&limit=150",
            )

        internal fun query(
            sportPath: String,
            date: String?,
        ): String {
            val params = listOfNotNull(date?.let { "dates=$it" }, COLLEGE_QUERY[sportPath])
            return if (params.isEmpty()) "" else params.joinToString("&", prefix = "?")
        }
    }
}
