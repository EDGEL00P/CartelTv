package com.carteltv.tv.data.espn

/**
 * Pure prev→now diff for one followed game, LiveMatches-style: the poller hands two
 * snapshots to [diff] and gets the single event worth shouting about, or null when
 * only the clock moved. No Android types; every transition is unit-testable.
 */
object ScoreDifferential {

    enum class Event { KICKOFF, SCORE, FINAL }

    /** A turn worth tuning in for. It is a standing condition, so the caller announces each one once per game. */
    enum class Moment { CLOSE, OVERTIME }

    /** What is happening late in [now], by the rules of the sport in [leaguePath]; null for an ordinary stretch. */
    fun moment(leaguePath: String, now: EspnScoreboardClient.Score): Moment? {
        if (now.state != "in") return null
        val sport = leaguePath.substringBefore('/')
        val regulation = when (sport) {
            "football" -> 4
            "basketball" -> if (leaguePath.endsWith("/mens-college-basketball")) 2 else 4
            "hockey" -> 3
            "baseball" -> 9
            "soccer" -> 2
            else -> return null
        }
        if (now.period > regulation) return Moment.OVERTIME
        val a = now.scoreA?.toIntOrNull() ?: return null
        val b = now.scoreB?.toIntOrNull() ?: return null
        val margin = kotlin.math.abs(a - b)
        val last = now.period == regulation
        val left = secondsShown(now.clock)
        val close = when (sport) {
            "football" -> last && margin <= 8 && left != null && left <= 5 * 60
            "basketball" -> last && margin <= 5 && left != null && left <= 5 * 60
            "hockey" -> last && margin <= 1 && left != null && left <= 10 * 60
            "baseball" -> now.period >= regulation - 1 && margin <= 1
            // Soccer clocks count up: "78'", "90'+3'".
            else -> last && margin <= 1 && (now.clock?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0) >= 75
        }
        return if (close) Moment.CLOSE else null
    }

    /** A countdown clock in seconds: "4:12", or "42.7" inside the last minute. */
    private fun secondsShown(clock: String?): Double? {
        val parts = clock?.split(':') ?: return null
        val seconds = parts.last().toDoubleOrNull() ?: return null
        return if (parts.size == 2) parts[0].toIntOrNull()?.let { it * 60 + seconds } else seconds
    }

    /**
     * One event per poll cycle: kickoff beats a score that lands in the same cycle,
     * and final beats everything. Null when nothing changed, or when only the clock
     * or status detail moved (the caller re-baselines those without alerting).
     */
    fun diff(prev: EspnScoreboardClient.Score?, now: EspnScoreboardClient.Score): Event? {
        if (prev == null) return null
        if (prev.state == "post") return null
        return when {
            prev.state == "pre" && now.state == "in" -> Event.KICKOFF
            now.state == "post" -> Event.FINAL
            prev.scoreA != now.scoreA || prev.scoreB != now.scoreB -> Event.SCORE
            else -> null
        }
    }
}
