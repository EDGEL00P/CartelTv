package com.carteltv.tv.ui.theme

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import com.carteltv.tv.R
import com.carteltv.tv.data.events.HolidayKind
import com.carteltv.tv.data.events.Holidays
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Labour Day falls on a different Monday in each state; the viewer picks theirs. */
enum class LabourDay(
    @param:StringRes val label: Int,
    private val month: Month,
    private val mondayOfMonth: Int,
) {
    WESTERN_AUSTRALIA(R.string.labour_day_wa, Month.MARCH, 1),
    VICTORIA_TASMANIA(R.string.labour_day_vic_tas, Month.MARCH, 2),
    QUEENSLAND_NORTHERN_TERRITORY(R.string.labour_day_qld_nt, Month.MAY, 1),
    NEW_SOUTH_WALES_ACT_SOUTH_AUSTRALIA(R.string.labour_day_nsw_act_sa, Month.OCTOBER, 1),
    ;

    fun dateIn(year: Int): LocalDate = Holidays.nthWeekday(year, month.value, DayOfWeek.MONDAY, mondayOfMonth)

    companion object {
        val DEFAULT = NEW_SOUTH_WALES_ACT_SOUTH_AUSTRALIA
    }
}

/**
 * Which theme a date wears. Every holiday is dressed from a little before its day to a little after, so the windows
 * overlap (Halloween runs into the Melbourne Cup, which runs into Christmas). Of the holidays whose window covers the
 * date, one whose day is still to come beats one already past, then the nearer day wins, then [tier]: 1 Christmas,
 * 2 Halloween and the Cup, 3 the rest. With no holiday in season the date falls back to summer (December to
 * February), winter (June to August) or the default.
 */
object ThemeScheduler {
    private class Window(
        val theme: SeasonalTheme,
        val start: LocalDate,
        val end: LocalDate,
        val day: LocalDate,
        val tier: Int,
    )

    fun themeOn(
        date: LocalDate,
        labourDay: LabourDay,
    ): SeasonalTheme =
        windowsIn(date.year, labourDay)
            .filter { !date.isBefore(it.start) && !date.isAfter(it.end) }
            .minWithOrNull(
                compareBy<Window>({ it.day.isBefore(date) }, { abs(ChronoUnit.DAYS.between(date, it.day)) }, { it.tier }),
            )?.theme
            ?: seasonOf(date)

    /** The festival the window's own day falls on, or null on any other day and for seasons. */
    fun festivalOn(
        date: LocalDate,
        labourDay: LabourDay,
    ): SeasonalTheme? =
        windowsIn(date.year, labourDay)
            .filter { !date.isBefore(it.start) && !date.isAfter(it.end) }
            .minWithOrNull(
                compareBy<Window>({ it.day.isBefore(date) }, { abs(ChronoUnit.DAYS.between(date, it.day)) }, { it.tier }),
            )?.takeIf {
                it.day == date && it.theme != SeasonalTheme.EVERGREEN && it.theme != SeasonalTheme.SUMMER &&
                    it.theme != SeasonalTheme.WINTER && it.theme != SeasonalTheme.AUTUMN && it.theme != SeasonalTheme.SPRING
            }?.theme

    private fun windowsIn(
        year: Int,
        labourDay: LabourDay,
    ): List<Window> {
        fun date(
            month: Month,
            day: Int,
        ) = LocalDate.of(year, month, day)

        val easter = Holidays.easter(year)
        val labour = labourDay.dateIn(year)
        val cup = Holidays.nthWeekday(year, Month.NOVEMBER.value, DayOfWeek.TUESDAY, 1)
        val kings = Holidays.nthWeekday(year, Month.JUNE.value, DayOfWeek.MONDAY, 2)
        val lunar = lunarNewYear(year)
        val eid = eidFitr(year)
        val diwali = diwali(year)
        return listOf(
            Window(SeasonalTheme.CHRISTMAS, date(Month.NOVEMBER, 1), date(Month.DECEMBER, 31), date(Month.DECEMBER, 25), tier = 1),
            Window(SeasonalTheme.HALLOWEEN, date(Month.OCTOBER, 1), date(Month.NOVEMBER, 5), date(Month.OCTOBER, 31), tier = 2),
            Window(SeasonalTheme.MELBOURNE_CUP, date(Month.OCTOBER, 20), date(Month.NOVEMBER, 10), cup, tier = 2),
            Window(SeasonalTheme.NEW_YEAR, date(Month.JANUARY, 1), date(Month.JANUARY, 7), date(Month.JANUARY, 1), tier = 3),
            Window(SeasonalTheme.AUSTRALIA_DAY, date(Month.JANUARY, 15), date(Month.JANUARY, 31), date(Month.JANUARY, 26), tier = 3),
            Window(SeasonalTheme.VALENTINES, date(Month.FEBRUARY, 1), date(Month.FEBRUARY, 16), date(Month.FEBRUARY, 14), tier = 3),
            Window(SeasonalTheme.EASTER, easter.minusDays(EASTER_LEAD_DAYS), easter.plusDays(EASTER_TAIL_DAYS), easter, tier = 3),
            Window(SeasonalTheme.ANZAC_DAY, date(Month.APRIL, 18), date(Month.APRIL, 30), date(Month.APRIL, 25), tier = 3),
            Window(SeasonalTheme.KINGS_BIRTHDAY, date(Month.JUNE, 1), date(Month.JUNE, 15), kings, tier = 3),
            Window(SeasonalTheme.LABOUR_DAY, labour.minusDays(LABOUR_LEAD_DAYS), labour.plusDays(LABOUR_TAIL_DAYS), labour, tier = 3),
            // The rest of the calendar's holidays dress from the theme whose language already fits:
            // St Patrick's in the spruce ground, Remembrance Day in the poppy window's sombre green.
            Window(SeasonalTheme.EVERGREEN, date(Month.MARCH, 13), date(Month.MARCH, 19), date(Month.MARCH, 17), tier = 3),
            Window(SeasonalTheme.ANZAC_DAY, date(Month.NOVEMBER, 8), date(Month.NOVEMBER, 13), date(Month.NOVEMBER, 11), tier = 3),
            // The world's biggest festivals, which the calendar used to miss entirely. Lunar dates move
            // against the Gregorian year, so they come from published tables; Eid follows moon sighting,
            // which varies by a day or so, and its window is generous enough to absorb that.
            lunar?.let { Window(SeasonalTheme.LUNAR_NEW_YEAR, it.minusDays(7), it.plusDays(5), it, tier = 2) },
            diwali?.let { Window(SeasonalTheme.DIWALI, it.minusDays(5), it.plusDays(3), it, tier = 2) },
            eid?.let { Window(SeasonalTheme.EID, it.minusDays(10), it.plusDays(5), it, tier = 2) },
        ).filterNotNull()
    }

    private fun seasonOf(date: LocalDate): SeasonalTheme =
        when (date.month) {
            Month.DECEMBER, Month.JANUARY, Month.FEBRUARY -> SeasonalTheme.SUMMER
            Month.MARCH, Month.APRIL, Month.MAY -> SeasonalTheme.AUTUMN
            Month.JUNE, Month.JULY, Month.AUGUST -> SeasonalTheme.WINTER
            Month.SEPTEMBER, Month.OCTOBER, Month.NOVEMBER -> SeasonalTheme.SPRING
            else -> SeasonalTheme.EVERGREEN
        }

    private const val EASTER_LEAD_DAYS = 14L
    private const val EASTER_TAIL_DAYS = 5L
    private const val LABOUR_LEAD_DAYS = 7L
    private const val LABOUR_TAIL_DAYS = 1L

    /**
     * Lunar calendar observances, from published astronomical tables (timeanddate.org), Gregorian dates in the
     * year given; null outside the table, and the theme simply does not dress that year. Eid al-Fitr's actual
     * day follows moon sighting and shifts by a day or so around the table value - treated the same way the
     * broadcasters treat it: a generous window, not a false promise of precision.
     */
    private val LUNAR_NEW_YEAR_DATES =
        mapOf(
            2026 to LocalDate.of(2026, Month.FEBRUARY, 17),
            2027 to LocalDate.of(2027, Month.FEBRUARY, 6),
            2028 to LocalDate.of(2028, Month.JANUARY, 26),
            2029 to LocalDate.of(2029, Month.FEBRUARY, 13),
            2030 to LocalDate.of(2030, Month.FEBRUARY, 3),
        )
    private val EID_FITR_DATES =
        mapOf(
            2026 to LocalDate.of(2026, Month.MARCH, 20),
            2027 to LocalDate.of(2027, Month.MARCH, 10),
            2028 to LocalDate.of(2028, Month.FEBRUARY, 26),
            2029 to LocalDate.of(2029, Month.FEBRUARY, 15),
            2030 to LocalDate.of(2030, Month.FEBRUARY, 5),
        )
    private val DIWALI_DATES =
        mapOf(
            2026 to LocalDate.of(2026, Month.NOVEMBER, 8),
            2027 to LocalDate.of(2027, Month.NOVEMBER, 5),
            2028 to LocalDate.of(2028, Month.OCTOBER, 17),
            2029 to LocalDate.of(2029, Month.NOVEMBER, 7),
            2030 to LocalDate.of(2030, Month.OCTOBER, 27),
        )

    private fun lunarNewYear(year: Int): LocalDate? = LUNAR_NEW_YEAR_DATES[year]

    private fun eidFitr(year: Int): LocalDate? = EID_FITR_DATES[year]

    private fun diwali(year: Int): LocalDate? = DIWALI_DATES[year]
}

/**
 * The colour a holiday lights its Home countdown in: the accent of the theme that dresses it, so the widget and the
 * app around it agree. Holidays with no theme of their own stay white.
 */
internal fun holidayWash(kind: HolidayKind): Color =
    when (kind) {
        HolidayKind.NEW_YEAR, HolidayKind.NEW_YEARS_EVE -> SeasonalTheme.NEW_YEAR

        HolidayKind.VALENTINE -> SeasonalTheme.VALENTINES

        HolidayKind.EASTER -> SeasonalTheme.EASTER

        HolidayKind.HALLOWEEN -> SeasonalTheme.HALLOWEEN

        HolidayKind.CHRISTMAS, HolidayKind.BOXING_DAY -> SeasonalTheme.CHRISTMAS

        HolidayKind.LUNAR_NEW_YEAR -> SeasonalTheme.LUNAR_NEW_YEAR

        HolidayKind.ST_PATRICK, HolidayKind.NATIONAL_DAY, HolidayKind.THANKSGIVING,
        HolidayKind.BONFIRE_NIGHT, HolidayKind.REMEMBRANCE,
        -> null
    }?.roles?.accent ?: Color.White
