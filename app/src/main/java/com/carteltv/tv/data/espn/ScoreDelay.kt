package com.carteltv.tv.data.espn

import com.carteltv.tv.data.espn.EspnScoreboardClient.Score

/**
 * Score delay: an IPTV stream runs behind the live feed, so a goal could show in the app before it happens on
 * screen. Every change to a game's live state is kept with the time its board was fetched, and readers get the
 * version from the delay ago. Teams, start time, venue and networks are always the newest. A game seen for the
 * first time shows as it is, because there is nothing older to show.
 */
internal object ScoreDelay {
    /** The parts of a game held back. A record changes when a game ends, so it gives the result away too. */
    private data class Live(
        val state: String,
        val detail: String,
        val shortDetail: String?,
        val period: Int,
        val clock: String?,
        val scoreA: String?,
        val scoreB: String?,
        val recordA: String?,
        val recordB: String?,
        val situation: EspnScoreboardClient.Situation?,
        val calledOff: Boolean,
    )

    private class Version(
        val fetchedAtMs: Long,
        val live: Live,
    )

    private fun live(g: Score) =
        Live(g.state, g.detail, g.shortDetail, g.period, g.clock, g.scoreA, g.scoreB, g.recordA, g.recordB, g.situation, g.calledOff)

    private fun Score.showing(l: Live) =
        copy(
            state = l.state,
            detail = l.detail,
            shortDetail = l.shortDetail,
            period = l.period,
            clock = l.clock,
            scoreA = l.scoreA,
            scoreB = l.scoreB,
            recordA = l.recordA,
            recordB = l.recordB,
            situation = l.situation,
            calledOff = l.calledOff,
        )

    private const val SOON_MS = 30 * 60_000L

    /** Changes are kept back this long, so raising the delay mid-game still finds the versions it needs. */
    const val HORIZON_MS = 300_000L

    /** Board key -> game -> versions, oldest first. */
    private val history = HashMap<String, HashMap<String, ArrayDeque<Version>>>()

    /** Board key -> when its next held-back change is due. */
    private val due = HashMap<String, Long>()

    /**
     * What to show of [games], a board fetched at [fetchedAtMs]. A board older than the last one recorded for
     * [board] (a disk snapshot read after a fresh fetch, or the same cached board read again) adds no version.
     */
    @Synchronized
    fun shown(
        board: String,
        games: List<Score>,
        fetchedAtMs: Long,
        nowMs: Long,
        delayMs: Long,
    ): List<Score> {
        if (delayMs <= 0L) {
            history.clear()
            due.clear()
            return games
        }
        val byGame = history.getOrPut(board) { HashMap() }
        val seen = HashSet<String>()
        val cutoff = nowMs - delayMs
        val keepFrom = nowMs - maxOf(delayMs, HORIZON_MS)
        var next: Long? = null
        val out =
            games.map { g ->
                if (!changing(g, nowMs)) return@map g
                val id = g.key
                seen += id
                val versions = byGame.getOrPut(id) { ArrayDeque() }
                val last = versions.lastOrNull()
                if (last == null || (fetchedAtMs > last.fetchedAtMs && last.live != live(g))) {
                    versions.addLast(Version(fetchedAtMs, live(g)))
                }
                while (versions.size > 1 && versions[1].fetchedAtMs <= keepFrom) versions.removeFirst()
                // The next held-back change is the oldest one still newer than the cutoff.
                versions.firstOrNull { it.fetchedAtMs > cutoff }?.let { pending ->
                    val at = pending.fetchedAtMs + delayMs
                    next = minOf(next ?: at, at)
                }
                // The newest version that is at least the delay old. Nothing qualifies on a game first seen just
                // now, and showing its score anyway is the spoiler this whole object exists to prevent.
                val pick = versions.lastOrNull { it.fetchedAtMs <= cutoff }
                when {
                    pick == null -> g.copy(held = true)
                    pick.live == live(g) -> g
                    else -> g.showing(pick.live)
                }
            }
        byGame.keys.retainAll(seen)
        next?.let { due[board] = it } ?: due.remove(board)
        return out
    }

    /** When the next held-back change on [board] is due to show; null when none is waiting. */
    @Synchronized
    fun nextDueMs(board: String): Long? = due[board]

    /** Only a game live, about to start or just finished can change; the rest pass through untouched. */
    private fun changing(
        g: Score,
        nowMs: Long,
    ): Boolean =
        when (g.state) {
            "in" -> true

            "pre" -> g.startMs <= nowMs + SOON_MS

            // A final always goes through holding back: a suspended game resumed later, or one lasting past RECENT_MS, still gets its delay.
            "post" -> true

            else -> false
        }
}
