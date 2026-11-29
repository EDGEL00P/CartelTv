package com.carteltv.tv.ui.theme

import androidx.compose.ui.graphics.Color
import com.carteltv.tv.data.events.HolidayKind
import com.carteltv.tv.data.events.HolidayRegion
import com.carteltv.tv.data.events.Holidays
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.weather.SunMoonTimes
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** What the theme needs to know about here and now. */
internal data class ThemeMoment(
    val today: LocalDate,
    val region: HolidayRegion,
    val southern: Boolean,
    val isDay: Boolean,
)

/** How long before a holiday the seasonal theme dresses up for it; it holds through the day itself. */
private const val THEME_HOLIDAY_LEAD_DAYS = 21L

/** The sun's altitude at sunrise and sunset, allowing for refraction and its own radius. */
private const val SUNSET_ALTITUDE = -0.833

private val southernCountries = setOf("AU", "NZ", "ZA", "AR", "CL", "UY", "PY", "BR", "PE", "BO", "NA", "BW", "MZ", "ZW")

/** The next holiday inside the lead window, else the season. */
internal fun seasonalLookId(moment: ThemeMoment): String =
    Holidays.upcoming(moment.today, moment.region, count = Int.MAX_VALUE, leadDays = THEME_HOLIDAY_LEAD_DAYS)
        .firstNotNullOfOrNull { lookFor(it.kind) }
        ?.id
        ?: seasonLook(moment.today.monthValue, moment.southern).id

/** Remembrance days are solemn, so they never dress the app. */
internal fun lookFor(kind: HolidayKind): ThemeLook? =
    when (kind) {
        HolidayKind.NEW_YEAR, HolidayKind.NEW_YEARS_EVE, HolidayKind.NATIONAL_DAY, HolidayKind.BONFIRE_NIGHT -> BroadcastThemes.FIREWORKS
        HolidayKind.LUNAR_NEW_YEAR -> BroadcastThemes.LUNAR_NEW_YEAR
        HolidayKind.VALENTINE -> BroadcastThemes.VALENTINES
        HolidayKind.ST_PATRICK -> BroadcastThemes.ST_PATRICKS
        HolidayKind.EASTER -> BroadcastThemes.EASTER
        HolidayKind.HALLOWEEN -> BroadcastThemes.HALLOWEEN
        HolidayKind.THANKSGIVING -> BroadcastThemes.THANKSGIVING
        HolidayKind.CHRISTMAS, HolidayKind.BOXING_DAY -> BroadcastThemes.CHRISTMAS
        HolidayKind.REMEMBRANCE -> null
    }

/**
 * The colour a holiday lights its Home widget in: the matching look's accent, so the widget and the app around it
 * always agree. Remembrance stays neutral out of respect for its subject.
 */
internal fun holidayWash(kind: HolidayKind): Color = lookFor(kind)?.accent ?: Color.White

/** Meteorological seasons: three whole months each, six months apart across the equator. */
private fun seasonLook(
    month: Int,
    southern: Boolean,
): ThemeLook =
    when (if (southern) (month + 5) % 12 + 1 else month) {
        3, 4, 5 -> BroadcastThemes.SPRING
        6, 7, 8 -> BroadcastThemes.SUMMER
        9, 10, 11 -> BroadcastThemes.AUTUMN
        else -> BroadcastThemes.WINTER
    }

/**
 * Read from the box itself: its clock, the country of its time zone (its locale if the zone names none), and the
 * stored weather location for the hemisphere and the sun. Without a location, day is 7am to 6pm.
 */
internal fun deviceMoment(): ThemeMoment {
    val now = LocalDateTime.now()
    val country =
        android.icu.util.TimeZone.getRegion(ZoneId.systemDefault().id).takeIf { it.length == 2 && it != "ZZ" }
            ?: Locale.getDefault().country
    val located = AppPreferences.hasWeatherLocation
    return ThemeMoment(
        today = now.toLocalDate(),
        region = Holidays.regionOf(country),
        southern = if (located) AppPreferences.weatherLat < 0 else country in southernCountries,
        isDay =
            if (located) {
                SunMoonTimes.sunPos(System.currentTimeMillis(), AppPreferences.weatherLat, AppPreferences.weatherLon).altDeg > SUNSET_ALTITUDE
            } else {
                now.hour in 7..17
            },
    )
}
