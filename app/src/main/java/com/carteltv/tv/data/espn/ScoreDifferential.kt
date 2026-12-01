package com.carteltv.tv.data.espn

import kotlin.math.abs

/**
 * Pure prev→now diff for one followed game, LiveMatches-style: the poller hands two
 * snapshots to [diff] and gets the single event worth shouting about, or null when
 * only the clock moved. No Android types.
 */
object ScoreDifferential {
    enum class Event { KICKOFF, SCORE, FINAL, CORRECTION }

    /** A turn worth tuning in for. It is a standing condition, so the caller announces each one once per game. */
    enum class Moment { CLOSE, OVERTIME }

    /**
     * Periods in regulation, by the sport of [leaguePath]; anything past it is overtime, extra time or a shootout.
     * Zero means the sport has no count here, so nothing late in its game can be judged.
     */
    fun regulationPeriods(leaguePath: String): Int =
        when (leaguePath.substringBefore('/')) {
            "football", "australian-football" -> 4
            // An Australian football match is four quarters; rugby league and rugby union are two halves.
            "basketball" -> if (leaguePath.endsWith("/mens-college-basketball")) 2 else 4
            "hockey" -> 3
            // Softball is seven innings; baseball is nine.
            "baseball" -> if (leaguePath.contains("softball")) 7 else 9
            "soccer", "rugby", "rugby-league" -> 2
            else -> 0
        }

    /**
     * What is happening late in [now], by the rules of the sport in [leaguePath]; null for an ordinary stretch.
     * A game stopped for weather or a suspension is not late in anything: it is not being played.
     */
    fun moment(
        leaguePath: String,
        now: EspnScoreboardClient.Score,
    ): Moment? {
        if (now.state != "in" || ScoreboardModel.suspended(now)) return null
        val sport = leaguePath.substringBefore('/')
        // Cricket counts in overs rather than periods, so its own rule replaces the regulation count entirely.
        if (sport == "cricket") return cricketMoment(now)
        val regulation = regulationPeriods(leaguePath)
        if (regulation == 0) return null
        if (now.period > regulation) return Moment.OVERTIME
        val a = now.scoreA?.toIntOrNull() ?: return null
        val b = now.scoreB?.toIntOrNull() ?: return null
        val margin = abs(a - b)
        val last = now.period == regulation
        val left = secondsShown(now.clock)
        val close =
            when (sport) {
                "football" -> last && margin <= 8 && left != null && left <= 5 * 60

                "basketball" -> last && margin <= 5 && left != null && left <= 5 * 60

                "hockey" -> last && margin <= 1 && left != null && left <= 10 * 60

                "baseball" -> now.period >= regulation - 1 && margin <= 1 && basesOpen(now)

                // Australian football and rugby count down too: the clock is time left, not time played.
                "australian-football" -> last && margin <= 12 && left != null && left <= 6 * 60

                "rugby-league", "rugby" -> last && margin <= 7 && left != null && left <= 5 * 60

                // Soccer clocks count up: "78'", "90'+3'".
                else -> last && margin <= 1 && (soccerMinutes(now) ?: 0) >= 75
            }
        return if (close) Moment.CLOSE else null
    }

    /**
     * A limited-overs chase in its closing overs with runs still needed and wickets in hand. Test cricket has no
     * overs limit and a first innings has no target, so neither is judged here; both return null.
     */
    private fun cricketMoment(now: EspnScoreboardClient.Score): Moment? {
        val chase =
            listOfNotNull(CricketScore.parse(now.scoreA), CricketScore.parse(now.scoreB))
                .firstOrNull { it.target != null } ?: return null
        val target = chase.target ?: return null
        val limit = chase.oversMax ?: return null
        val bowled = chase.overs ?: return null
        val left = CricketScore.balls(limit) - CricketScore.balls(bowled)
        val wicketsLeft = chase.wickets?.let { 10 - it } ?: return null
        val need = target - chase.runs
        // Twenty runs in the last five overs with a wicket to spare is a finish; a rout or a stroll is not.
        return Moment.CLOSE.takeIf { need in 1..20 && wicketsLeft >= 1 && left in 0..30 }
    }

    /** A runner on at least one base: a scoring threat while the game is within a run. */
    private fun basesOpen(s: EspnScoreboardClient.Score): Boolean =
        s.situation?.let { it.onFirst || it.onSecond || it.onThird } == true

    /**
     * Minutes played, read upward: the feed's own seconds when it sends them, then the display string. ESPN sends
     * soccer's `status.clock` as elapsed seconds and its display as "78'", "90'+3'", neither of which is time left,
     * so taking either as a countdown would restart a game that is nearly over.
     */
    private fun soccerMinutes(g: EspnScoreboardClient.Score): Int? =
        g.clockSeconds?.let { (it / 60.0).toInt() } ?: elapsedMinutes(g.clock)

    /** Minutes played from a soccer clock string ("78'", "90'+3'", "78:30"), when the feed sends no seconds. */
    private fun elapsedMinutes(clock: String?): Int? {
        val text = clock?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val played = text.substringBefore('+').substringBefore('\'').split(':').first()
        val minutes = played.trim().toIntOrNull() ?: return null
        val extra = text.substringAfter('+', "").takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        return minutes + extra
    }

    /** A countdown clock in seconds: "4:12", or "42.7" inside the last minute. */
    private fun secondsShown(clock: String?): Double? {
        val parts = clock?.split(':') ?: return null
        val seconds = parts.last().toDoubleOrNull() ?: return null
        return if (parts.size == 2) parts[0].toIntOrNull()?.let { it * 60 + seconds } else seconds
    }

    /**
     * Whether two score strings say the same thing. Cricket's score carries its overs and target in brackets, which
     * move every ball, so a dot ball is not a score change: only the runs and wickets count.
     */
    private fun sameScore(
        prev: String?,
        now: String?,
    ): Boolean = CricketScore.display(prev) == CricketScore.display(now)

    /**
     * One event per poll cycle: kickoff beats a score that lands in the same cycle,
     * and final beats everything. Null when nothing changed, or when only the clock
     * or status detail moved (the caller re-baselines those without alerting).
     *
     * A final is not the end of a game's history: a suspended game can resume, and a result can be corrected
     * after review, so both are compared rather than skipped.
     */
    fun diff(
        prev: EspnScoreboardClient.Score?,
        now: EspnScoreboardClient.Score,
    ): Event? {
        if (prev == null) return null
        return when {
            // A game called off has no final score to announce, and its dropped "0"s are no goal.
            now.calledOff -> null

            now.state == "in" && prev.state != "in" -> Event.KICKOFF

            // A result that moved after the whistle: a scoring change, a forfeit, an overturned no-goal.
            now.state == "post" && prev.state == "post" ->
                if (!sameScore(prev.scoreA, now.scoreA) || !sameScore(prev.scoreB, now.scoreB)) Event.CORRECTION else null

            now.state == "post" -> Event.FINAL

            !sameScore(prev.scoreA, now.scoreA) || !sameScore(prev.scoreB, now.scoreB) -> Event.SCORE

            else -> null
        }
    }
}
