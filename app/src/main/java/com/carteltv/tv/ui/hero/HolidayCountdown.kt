package com.carteltv.tv.ui.hero

import android.content.Context
import com.carteltv.tv.R
import com.carteltv.tv.data.events.Holiday
import com.carteltv.tv.data.events.HolidayRegion
import com.carteltv.tv.data.events.Holidays
import com.carteltv.tv.ui.components.TvDialogs
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val SECOND_MS = 1_000L
private const val MINUTE_MS = 60 * SECOND_MS
private const val HOUR_MS = 60 * MINUTE_MS
private const val DAY_MS = 24 * HOUR_MS

// The notice dialog shows six lines of message.
private const val LISTED_HOLIDAYS = 6

internal data class HolidayTime(
    val days: String,
    val hours: String,
    val minutes: String,
    val seconds: String,
    val arrived: Boolean,
)

internal fun holidayTime(remainingMs: Long): HolidayTime {
    val ms = remainingMs.coerceAtLeast(0L)
    return HolidayTime(
        days = (ms / DAY_MS).toString(),
        hours = "%02d".format(ms % DAY_MS / HOUR_MS),
        minutes = "%02d".format(ms % HOUR_MS / MINUTE_MS),
        seconds = "%02d".format(ms % MINUTE_MS / SECOND_MS),
        arrived = remainingMs <= 0L,
    )
}

internal fun holidayDate(
    holiday: Holiday,
    locale: Locale,
): String = holiday.date.format(DateTimeFormatter.ofPattern("EEE d MMM", locale))

/** The next year's holidays, soonest first, as a notice. */
internal fun showUpcomingHolidays(
    ctx: Context,
    today: LocalDate,
    region: HolidayRegion,
) {
    val locale = ctx.resources.configuration.locales[0]
    val lines =
        Holidays
            .upcoming(today, region, count = LISTED_HOLIDAYS, leadDays = 365)
            .joinToString("\n") { "${holidayDate(it, locale)}  ·  ${it.name}" }
    TvDialogs.info(ctx.getString(R.string.home_holiday_upcoming), lines)
}
