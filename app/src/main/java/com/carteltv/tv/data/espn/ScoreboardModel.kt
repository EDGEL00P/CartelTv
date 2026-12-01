package com.carteltv.tv.data.espn

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Everything a broadcast-style scorebug shows for one game, worked out without any UI: both sides with their scores,
 * the status line (game clock, a live countdown to kickoff, or the final), the local kickoff time, the ground and
 * its city, and the TV networks. Away is on the left and home on the right, as on air.
 */
object ScoreboardModel {
    enum class Phase { LIVE, UPCOMING, FINAL, POSTPONED, SUSPENDED }

    data class Side(
        val abbr: String,
        val name: String,
        val logo: String?,
        val score: String?,
        val record: String?,
    )

    data class Bug(
        val phase: Phase,
        val away: Side,
        val home: Side,
        /** "5:32 - 2nd", "Halftime", "Starts in 2h 15m", "Final". */
        val status: String,
        /** Local kickoff time for an upcoming game ("09:30"); blank otherwise. */
        val kickoff: String,
        /** "Lenovo Center · Raleigh, NC", or null when the feed names neither. */
        val place: String?,
        val networks: List<String>,
        /** The book line ("CIN -6 · O/U 54.5"); null when absent, called off, or the game is under way or final. */
        val odds: String? = null,
    )

    /** What replaces a hidden score when the spoiler shield is on. */
    const val HIDDEN = "\u2022"

    /**
     * Words the feed uses for a game stopped mid-play. Rain, lightning, fog, smoke and a plain "Delayed" all mean
     * the clock is not running, however much the feed still calls the game "in".
     */
    private val STOPPED_WORDS =
        Regex("\\b(delay|delayed|suspend|suspended|weather|rain|lightning|fog|smoke|stoppage)\\b", RegexOption.IGNORE_CASE)

    /** A game under way but not being played: stopped for weather, a suspension, or a long delay. */
    fun suspended(g: EspnScoreboardClient.Score): Boolean =
        g.state == "in" && STOPPED_WORDS.containsMatchIn(g.shortDetail ?: g.detail)

    /**
     * Where a game stands. "post" covers two different things: a game that was played and a game that never was
     * (postponed, cancelled, abandoned), so [EspnScoreboardClient.Score.calledOff] decides which.
     */
    fun phase(g: EspnScoreboardClient.Score): Phase =
        when {
            g.state == "in" && suspended(g) -> Phase.SUSPENDED
            g.state == "in" -> Phase.LIVE
            g.state == "post" && g.calledOff -> Phase.POSTPONED
            g.state == "post" -> Phase.FINAL
            else -> Phase.UPCOMING
        }

    /**
     * Time until kickoff as a countdown: "2d 3h", "2h 15m", "14:05" inside the last hour, "42s", and "Starting"
     * once it is due. [msUntil] is start minus now.
     */
    fun countdown(msUntil: Long): String {
        if (msUntil <= 0L) return "Starting"
        val totalSec = msUntil / 1000
        val days = totalSec / 86_400
        val hours = totalSec % 86_400 / 3600
        val mins = totalSec % 3600 / 60
        val secs = totalSec % 60
        return when {
            days > 0 -> "${days}d ${hours}h"
            totalSec >= 3600 -> "${hours}h ${mins}m"
            totalSec >= 60 -> "%d:%02d".format(Locale.ROOT, mins, secs)
            else -> "${secs}s"
        }
    }

    /**
     * The time at the ground ("19:15 EST") for [ms], but only when the ground's clock differs from the viewer's:
     * if both zones are on the same offset then, repeating the time would just be noise. Null if the venue zone is
     * unknown or [ms] is not a real time.
     */
    fun venueTime(
        ms: Long,
        venueZone: ZoneId?,
        viewerZone: ZoneId,
        locale: Locale = Locale.getDefault(),
    ): String? {
        if (venueZone == null || ms <= 0L) return null
        val at = Instant.ofEpochMilli(ms)
        if (venueZone.rules.getOffset(at) == viewerZone.rules.getOffset(at)) return null
        return at.atZone(venueZone).format(DateTimeFormatter.ofPattern("${EspnDateMapper.timePattern()} zzz", locale))
    }

    /** The ground and the city, joined; either alone if that is all there is. */
    fun place(
        venue: String?,
        location: String?,
    ): String? =
        listOfNotNull(venue?.trim()?.takeIf { it.isNotEmpty() }, location?.trim()?.takeIf { it.isNotEmpty() })
            .distinct()
            .joinToString(" · ")
            .ifBlank { null }

    /** The feed's own live line, else the clock, else a plain "Live". */
    private fun liveStatus(g: EspnScoreboardClient.Score): String =
        g.shortDetail?.takeIf { it.isNotBlank() } ?: g.detail.takeIf { it.isNotBlank() }
            ?: g.clock?.takeIf { it.isNotBlank() } ?: "Live"

    /** Why a game is not being played: the feed's own words, or the plainest true one when it has none. */
    private fun stoppedStatus(
        g: EspnScoreboardClient.Score,
        otherwise: String,
    ): String = g.shortDetail?.takeIf { it.isNotBlank() } ?: g.detail.takeIf { it.isNotBlank() } ?: otherwise

    /** "Final", "FT", "Final/OT" as the feed words them; anything else (a stale string) becomes plain "Final". */
    private fun finalStatus(g: EspnScoreboardClient.Score): String =
        g.shortDetail?.takeIf { it.startsWith("F", ignoreCase = true) && it.length <= 10 } ?: "Final"

    private fun side(
        abbr: String?,
        name: String?,
        logo: String?,
        score: String?,
        record: String?,
        phase: Phase,
        shielded: Boolean,
        scored: Boolean,
    ) = Side(
        // One label rule for every feed: the NRL sends "ST.", rugby sends "SOU", so punctuation goes and the
        // label is capped at three characters, or the bug reflows per league.
        abbr =
            (abbr?.takeIf { it.isNotBlank() } ?: name.orEmpty())
                .filter { it.isLetterOrDigit() }
                .take(3)
                .uppercase(Locale.ROOT)
                .ifEmpty { "?" },
        name = name?.takeIf { it.isNotBlank() } ?: abbr ?: "",
        logo = logo,
        score =
            when {
                // A game not played and one yet to start have no score to show.
                phase == Phase.UPCOMING || phase == Phase.POSTPONED || !scored -> null
                shielded -> HIDDEN
                // Cricket sends an innings with its overs and target in brackets; the bug has room for "161/5".
                else -> CricketScore.display(score) ?: score ?: "0"
            },
        record = record,
    )

    fun build(
        g: EspnScoreboardClient.Score,
        nowMs: Long,
        zone: ZoneId,
        shielded: Boolean = false,
        locale: Locale = Locale.getDefault(),
    ): Bug {
        val phase = phase(g)
        // A score the feed has not caught up to yet is held back like a shielded one: the delay is not yet served.
        val hidden = shielded || g.held
        // A fight keeps no running score, so a bout under way shows nothing rather than "0 - 0"; a game counts from 0.
        // A game called off was never played, so it shows its status, not "0 - 0".
        val scored =
            g.scoreA != null || g.scoreB != null ||
                (!g.calledOff && g.leaguePath?.let { LeagueCatalog.sportOf(it) } != LeagueCatalog.Sport.FIGHTING)
        val away = side(g.abbrB, g.nameB, g.logoB, g.scoreB, g.recordB, phase, hidden, scored)
        val home = side(g.abbrA, g.nameA, g.logoA, g.scoreA, g.recordA, phase, hidden, scored)
        val status =
            when (phase) {
                Phase.LIVE -> liveStatus(g)
                Phase.SUSPENDED -> stoppedStatus(g, "Suspended")
                Phase.POSTPONED -> stoppedStatus(g, "Postponed")
                Phase.FINAL -> finalStatus(g)
                Phase.UPCOMING -> if (g.startMs > 0) "Starts in ${countdown(g.startMs - nowMs)}" else "Upcoming"
            }
        return Bug(
            phase = phase,
            away = away,
            home = home,
            status = status,
            kickoff = if (phase == Phase.UPCOMING) EspnDateMapper.clock(g.startMs, zone, locale) else "",
            place = place(g.venue, g.location),
            networks = (listOfNotNull(g.network) + g.networks).map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            // A line is a pre-match price; once the game is under way it no longer quotes anything.
            odds = if (phase == Phase.UPCOMING && !g.calledOff) g.odds?.line else null,
        )
    }
}
