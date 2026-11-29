package com.carteltv.tv.ui.player

/** The deck's pause-after timer: one press moves to the next preset above the time left, then off. */
internal object SleepPresets {
    private val MINUTES = intArrayOf(30, 60, 90)

    /** Whole minutes until [stopAtMs], rounded up; 0 when the timer is off or due. */
    fun minutesLeft(
        stopAtMs: Long,
        nowMs: Long,
    ): Int = if (stopAtMs <= nowMs) 0 else ((stopAtMs - nowMs + 59_999L) / 60_000L).toInt()

    /** The minutes to arm after a press with [left] to run; 0 turns the timer off. */
    fun next(left: Int): Int = MINUTES.firstOrNull { it > left } ?: 0
}
