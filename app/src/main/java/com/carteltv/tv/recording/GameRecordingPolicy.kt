package com.carteltv.tv.recording

import kotlin.math.abs

/** The pure rules of game recording: how long a game is booked for, when it clashes, and how far it runs over. */
object GameRecordingPolicy {

    /** The scoreboard is watched from this long before the scheduled end. */
    const val WATCH_BEFORE_END_MS = 10 * 60_000L

    /** While the game is on, the end stays this far ahead; after the final whistle it covers a lagging stream. */
    private const val HOLD_MS = 5 * 60_000L

    /** The most a recording runs past its scheduled end, so a board stuck on "in" cannot fill the disk. */
    private const val MAX_OVERTIME_MS = 2 * 3600_000L

    /** A game picked up late is still booked for at least this long. */
    private const val MIN_REMAINING_MS = 30 * 60_000L

    private const val SAME_GAME_MS = 12 * 3600_000L

    /** Usual broadcast length by sport, from the start time. */
    fun expectedMs(leaguePath: String): Long = 60_000L * when (leaguePath.substringBefore('/')) {
        "football" -> 210
        "basketball" -> 150
        "baseball" -> 195
        "hockey" -> 165
        "soccer" -> 120
        else -> 180
    }

    /** What to book for a game: from its start, or from now when it is already under way. Returns start to duration. */
    fun slot(leaguePath: String, gameStartMs: Long, nowMs: Long): Pair<Long, Long> {
        val start = maxOf(gameStartMs, nowMs)
        val end = maxOf(gameStartMs + expectedMs(leaguePath), nowMs + MIN_REMAINING_MS)
        return start to end - start
    }

    /** One capture runs at a time, so any shared moment is a clash. */
    fun overlaps(startA: Long, endA: Long, startB: Long, endB: Long): Boolean = startA < endB && startB < endA

    /** Two start times that belong to one meeting, not the next one between the same sides. */
    fun sameGame(a: Long, b: Long): Boolean = abs(a - b) < SAME_GAME_MS

    /**
     * The capture's end given the latest board [state] (null when the board could not be read or no longer lists the
     * game). It only ever moves later: a game still on ("pre" means delayed) holds it ahead of now, up to the cap.
     */
    fun endAt(scheduledEnd: Long, currentEnd: Long, nowMs: Long, state: String?): Long =
        if (state == "in" || state == "pre") {
            maxOf(currentEnd, minOf(nowMs + HOLD_MS, scheduledEnd + MAX_OVERTIME_MS))
        } else {
            currentEnd
        }
}
