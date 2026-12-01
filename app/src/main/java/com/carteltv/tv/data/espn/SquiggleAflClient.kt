package com.carteltv.tv.data.espn

import android.util.Log
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.arr
import com.carteltv.tv.data.network.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * AFL from Squiggle (api.squiggle.com.au), the community dataset that carries the score and the round the AFL's
 * own feed keeps behind a key. Squiggle answers a whole season in one call and has no per-game endpoint, so a day
 * is filtered out of the season here rather than asked for.
 *
 * Checked against the live API in December 2026: `?q=games;year=2025;round=15` returns finished games with
 * `complete` at 100 and `timestr` at "Full Time". No live round was available (the next season starts in March),
 * so the in-play fields — `complete` between 1 and 99, and the `Qn mm:ss` clock inside `timestr` — are read
 * defensively and fall back to upcoming rather than throwing.
 */
class SquiggleAflClient : ScoreboardSource {
    override suspend fun scoreboard(
        sportPath: String,
        date: String?,
    ): List<EspnScoreboardClient.Score> = scoreboardOrNull(sportPath, date).orEmpty()

    /** An empty list for any other league (nothing to ask), null when Squiggle could not be read and nothing was held. */
    override suspend fun scoreboardOrNull(
        sportPath: String,
        date: String?,
    ): List<EspnScoreboardClient.Score>? {
        if (sportPath != PATH) return emptyList()
        // The day is the viewer's, not the feed's: Squiggle has no date query at all, so the season is bucketed
        // by each game's own start on the sports clock and the asked-for day picks the games out of it.
        val day = date?.takeIf { it.length == 8 } ?: LocalDate.now(SportsTimeZone.live).format(DAY)
        val year = day.substring(0, 4).toIntOrNull() ?: return null
        val games = seasonOrNull(year) ?: return null
        return games.filter { dayOf(it) == day }.mapNotNull(::toScore)
    }

    /**
     * `q` is one semicolon-delimited parameter and Squiggle rejects a query whose ';' arrives percent-encoded, so
     * the URL is assembled as a string rather than through a builder. Whether the ';' survives is the transport's
     * call, not this string's, so the URL OkHttp actually used is read back and both spellings are tried: a literal
     * ';' first, and `%3B` only when the literal form answers with no games. A change in the canonicaliser or at the
     * server then costs one extra request instead of an empty guide, and the line logged below is the evidence of
     * what this device put on the wire.
     */
    private suspend fun requestSeason(year: Int): List<JsonObject>? {
        val literal = attemptSeason(year, SEPARATOR_LITERAL)
        if (literal == null || literal.isNotEmpty()) return literal
        return attemptSeason(year, SEPARATOR_ENCODED)?.takeIf { it.size > literal.size } ?: literal
    }

    private suspend fun attemptSeason(
        year: Int,
        separator: String,
    ): List<JsonObject>? {
        val (finalUrl, body) =
            try {
                HttpSupport.getWithFinalUrl(
                    "$BASE?q=games${separator}year=$year",
                    headers = mapOf("User-Agent" to USER_AGENT),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return null
            }
        val games =
            try {
                HttpSupport.lenientJson.parseToJsonElement(body).jsonObject.arr("games").filterIsInstance<JsonObject>()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return null
            }
        Log.i(TAG, "season $year sent ${HttpSupport.redact(finalUrl)} games=${games.size}")
        return games
    }

    /**
     * A season as Squiggle sent it. A week of the guide asks for seven days of one payload, and that payload is
     * about 100 KB (216 games for 2025), so it is held: while nothing is in play it cannot change at all.
     */
    private class Season(val fetchedAtMs: Long, val ttlMs: Long, val games: List<JsonObject>)

    private val seasons = ConcurrentHashMap<Int, Season>()

    /** In-flight season loads, one lock per year; see [seasonOrNull]. */
    private val seasonLocks = ConcurrentHashMap<Int, Mutex>()

    /**
     * The season's games, from the cache while it is fresh and from the last good fetch when the feed fails: a
     * dropped connection leaves the guide on last week's copy rather than blanking it.
     *
     * A season is the unit Squiggle answers in and the repository's lock is per league and day, so a cold guide
     * asking for two different days reaches here twice with the cache still empty. Both callers wait here instead,
     * and the second finds the first one's payload: one request per season, not one per day.
     */
    private suspend fun seasonOrNull(year: Int): List<JsonObject>? {
        freshSeason(year)?.let { return it }
        return seasonLocks.getOrPut(year) { Mutex() }.withLock {
            freshSeason(year) ?: loadSeason(year)
        }
    }

    /** The held season while it is still fresh; null when it is absent or due a refetch. */
    private fun freshSeason(year: Int): List<JsonObject>? {
        val season = seasons[year] ?: return null
        return season.games.takeIf { System.currentTimeMillis() - season.fetchedAtMs < season.ttlMs }
    }

    private suspend fun loadSeason(year: Int): List<JsonObject>? {
        val games = requestSeason(year) ?: return seasons[year]?.games
        val live = games.any { (it["complete"]?.jsonPrimitive?.intOrNull ?: 0) in 1 until COMPLETE_DONE }
        seasons[year] = Season(System.currentTimeMillis(), if (live) LIVE_TTL_MS else IDLE_TTL_MS, games)
        return games
    }

    companion object {
        const val PATH = "australian-football/afl"

        private const val TAG = "Squiggle"

        /** Squiggle asks callers to identify themselves in the User-Agent and blocks the default one. */
        private const val USER_AGENT = "CartelTV/1.0 (Android TV sports guide)"
        private const val SEPARATOR_LITERAL = ";"
        private const val SEPARATOR_ENCODED = "%3B"
        private const val BASE = "https://api.squiggle.com.au/"
        /** A round under way moves every minute or so; a season with nothing live cannot move at all. */
        private const val LIVE_TTL_MS = 60_000L
        private const val IDLE_TTL_MS = 15 * 60_000L

        /** `complete` is a percentage: 100 is finished, 1..99 is under way, 0 is not started. */
        private const val COMPLETE_DONE = 100

        private val DAY: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
        private val QUARTER = Regex("""Q([1-4])\s*(\d{1,2}):(\d{2})""", RegexOption.IGNORE_CASE)

        /**
         * The clubs' broadcast codes by Squiggle's team id. Squiggle sends names only, and a crest needs the code
         * the viewer knows ("WBD", not "WES" from Western Bulldogs).
         */
        private val CODES =
            mapOf(
                1 to "ADE", 2 to "BRI", 3 to "CAR", 4 to "COL", 5 to "ESS", 6 to "FRE", 7 to "GEE", 8 to "GCS",
                9 to "GWS", 10 to "HAW", 11 to "MEL", 12 to "NOR", 13 to "POR", 14 to "RIC", 15 to "STK", 16 to "SYD",
                17 to "WCE", 18 to "WBD",
            )

        /** The day a game starts on, on the sports clock; null when the row carries no usable start. */
        private fun dayOf(g: JsonObject): String? {
            val seconds = g["unixtime"]?.jsonPrimitive?.intOrNull ?: return null
            if (seconds <= 0) return null
            return Instant.ofEpochSecond(seconds.toLong()).atZone(SportsTimeZone.live).toLocalDate().format(DAY)
        }

        /**
         * The state a row is in. `complete` decides when it says anything at all; at zero the clock string is the
         * only evidence, because a scoreless opening minute and a game not yet played both read 0.
         */
        private fun stateOf(
            complete: Int,
            stamp: String,
        ): String =
            when {
                complete >= COMPLETE_DONE -> "post"
                complete > 0 -> "in"
                QUARTER.containsMatchIn(stamp) -> "in"
                stamp.startsWith("Full Time", ignoreCase = true) || stamp.startsWith("Final", ignoreCase = true) -> "post"
                else -> "pre"
            }

        /** Quarter and clock as the bug reads them: "Q3 04:18" becomes period 3 and "04:18". */
        private fun periodAndClock(stamp: String): Pair<Int?, String?> {
            val m = QUARTER.find(stamp) ?: return null to null
            val period = m.groupValues[1].toIntOrNull()
            val clock = m.groupValues[2].padStart(2, '0') + ":" + m.groupValues[3]
            return period to clock
        }

        private fun detailOf(
            state: String,
            stamp: String,
            period: Int?,
        ): String =
            when (state) {
                "in" -> stamp.ifBlank { period?.let { "Q$it" } ?: "Live" }
                "post" -> "Final"
                else -> ""
            }

        /** The feed sends scores as text and leaves them off before the first bounce. */
        private fun score(
            g: JsonObject,
            key: String,
        ): String? = g.str(key)?.trim()?.takeIf { it.isNotEmpty() }

        private fun code(team: String, id: Int?): String =
            CODES[id] ?: team.filter { it.isLetter() }.take(3).uppercase(Locale.ROOT).ifEmpty { "?" }

        private fun toScore(g: JsonObject): EspnScoreboardClient.Score? {
            val home = g.str("hteam")?.takeIf { it.isNotBlank() } ?: return null
            val away = g.str("ateam")?.takeIf { it.isNotBlank() } ?: return null
            val homeId = g["hteamid"]?.jsonPrimitive?.intOrNull
            val awayId = g["ateamid"]?.jsonPrimitive?.intOrNull
            val complete = g["complete"]?.jsonPrimitive?.intOrNull ?: 0
            val stamp = g.str("timestr").orEmpty()
            val state = stateOf(complete, stamp)
            val (period, clock) = periodAndClock(stamp)
            val detail = detailOf(state, stamp, period)
            return EspnScoreboardClient.Score(
                name = "$away at $home",
                detail = detail,
                state = state,
                logoA = null,
                abbrA = code(home, homeId),
                scoreA = score(g, "hscore"),
                logoB = null,
                abbrB = code(away, awayId),
                scoreB = score(g, "ascore"),
                nameA = home,
                nameB = away,
                startMs = (g["unixtime"]?.jsonPrimitive?.intOrNull ?: 0) * 1000L,
                venue = g.str("venue")?.takeIf { it.isNotBlank() },
                period = period ?: 0,
                clock = clock.takeIf { state == "in" },
                shortDetail = detail.takeIf { it.isNotBlank() },
                leaguePath = PATH,
                eventId = g["id"]?.jsonPrimitive?.intOrNull?.toString(),
            )
        }
    }
}
