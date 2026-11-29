package com.carteltv.tv.ui.home

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** The part of the day at the weather location; the weather widget is lit to match. */
internal enum class DayPhase { DAWN, DAY, DUSK, NIGHT }

/** How long either side of sunrise and sunset counts as dawn and dusk. */
private val Twilight = Duration.ofMinutes(45)

internal fun dayPhaseOf(
    localNow: LocalDateTime,
    sunriseIso: String?,
    sunsetIso: String?,
    isDay: Boolean,
): DayPhase {
    fun near(iso: String?): Boolean {
        val at = iso?.let { runCatching { LocalDateTime.parse(it.take(16)) }.getOrNull() } ?: return false
        return Duration.between(at, localNow).abs() <= Twilight
    }
    return when {
        near(sunriseIso) -> DayPhase.DAWN
        near(sunsetIso) -> DayPhase.DUSK
        isDay -> DayPhase.DAY
        else -> DayPhase.NIGHT
    }
}

/**
 * The zone the widgets keep time in. [offsetSec] is the weather location's current offset, null before a reading.
 * When it agrees with the box's own zone that zone is used, so a countdown across a clock change stays right.
 */
internal fun placeZone(
    offsetSec: Int?,
    nowMs: Long,
    system: ZoneId = ZoneId.systemDefault(),
): ZoneId =
    if (offsetSec == null || system.rules.getOffset(Instant.ofEpochMilli(nowMs)).totalSeconds == offsetSec) {
        system
    } else {
        ZoneOffset.ofTotalSeconds(offsetSec)
    }

/** A reading that has outlived its refresh by ten minutes: the fetches since have been failing. */
internal fun weatherIsStale(
    nowMs: Long,
    fetchedAtMs: Long,
    refreshMin: Int,
): Boolean = nowMs - fetchedAtMs > (maxOf(refreshMin, 10) + 10) * 60_000L
