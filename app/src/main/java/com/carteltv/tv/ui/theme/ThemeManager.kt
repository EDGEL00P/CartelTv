package com.carteltv.tv.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.carteltv.tv.AppScope
import com.carteltv.tv.data.preferences.SeasonalThemePreferences
import com.carteltv.tv.data.preferences.SeasonalThemeSettings
import com.carteltv.tv.data.weather.Place
import com.carteltv.tv.data.weather.SunMoonTimes
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random

/** How long one wallpaper stays up before the next in the theme's set. */
private const val WALLPAPER_SLOT_MILLIS = 30 * 60_000L

/** The fallback daylight window in local hours, for polar nights and midnight sun when the sun has no rise or set. */
private const val DAY_START = 8
private const val DAY_END = 18

/**
 * The theme on screen. It is the calendar's ([ThemeScheduler]) unless the viewer holds one; it is recalculated at
 * launch, on every return to the app (the box sleeps through midnight more often than not) and at midnight. The
 * wallpaper moves on every [WALLPAPER_SLOT_MILLIS] within the theme's photos.
 *
 * State is Compose snapshot state, so every reader of [current] (all of [ThemeSemantics]) repaints when it changes.
 */
object ThemeManager {
    var settings by mutableStateOf(SeasonalThemeSettings())
        private set

    private var today by mutableStateOf(LocalDate.now())
    private var slot by mutableLongStateOf(slotAt(System.currentTimeMillis()))

    /** The calendar's theme for today, whatever the viewer holds. */
    var scheduled by mutableStateOf(ThemeScheduler.themeOn(today, settings.labourDay))
        private set

    var current by mutableStateOf(scheduled)
        private set

    /** True while the sun is up: the stage takes the theme's lighter day presentation from sunrise to sunset,
     *  evening returns to dark. Flipped by [refresh] and by the tick loop's extra wake at the sun's boundaries. */
    var daylight by mutableStateOf(isDaylight(System.currentTimeMillis()))
        private set

    val currentRoles: ThemeRoles get() = if (daylight) current.dayRoles else current.roles

    fun observe(): Flow<SeasonalTheme> = snapshotFlow { current }

    fun start(context: Context) {
        AppScope.io.launch {
            SeasonalThemePreferences.settings(context).collect {
                settings = it
                resolve()
            }
        }
        AppScope.io.launch { WallpaperLibrary.scan(context) }
        AppScope.io.launch {
            while (true) {
                delay(untilNextTick())
                refresh()
            }
        }
    }

    /** Re-reads the date, the wallpaper slot and the daylight state. */
    fun refresh() {
        today = LocalDate.now()
        slot = slotAt(System.currentTimeMillis())
        daylight = isDaylight(System.currentTimeMillis())
        resolve()
    }

    /** Holds [theme] until automatic switching is turned back on. */
    suspend fun apply(
        context: Context,
        theme: SeasonalTheme,
    ) = SeasonalThemePreferences.hold(context, theme)

    /**
     * [theme]'s photo for this slot: a glamour photo when the viewer allows them and the theme has one, else a scene.
     * Scenes follow the light when the theme has day/night photos; a theme with only one mood shows it at any hour.
     * Null when the theme has no photos at all, and the stage shows plain.
     */
    fun wallpaper(theme: SeasonalTheme): String? {
        val glamour = WallpaperLibrary.photos(theme, WallpaperKind.GLAMOUR).takeIf { glamourAllowed() }.orEmpty()
        val pool = glamour.ifEmpty { moodPhotos(WallpaperLibrary.photos(theme, WallpaperKind.SCENE)) }
        if (pool.isEmpty()) return null
        val position = Math.floorMod(slot, pool.size.toLong()).toInt()
        return when (settings.order) {
            WallpaperOrder.IN_ORDER -> pool[position]

            // Each pass through the set is its own shuffle, so no photo repeats until all have shown.
            WallpaperOrder.SHUFFLE -> pool.shuffled(Random(slot / pool.size + theme.ordinal))[position]
        }
    }

    private fun moodPhotos(photos: List<String>): List<String> {
        if (photos.isEmpty()) return photos
        val day = photos.filter(::isDayPhoto)
        val night = photos.filter(::isNightPhoto)
        if (day.isEmpty() && night.isEmpty()) return photos
        val neutral = photos.filter { !isDayPhoto(it) && !isNightPhoto(it) }
        val chosen = (if (daylight) day else night) + neutral
        return chosen.ifEmpty { photos }
    }

    private fun isDayPhoto(photo: String): Boolean = photoName(photo).let { it == "day.jpg" || it.endsWith("_day.jpg") }

    private fun isNightPhoto(photo: String): Boolean = photoName(photo).let { it == "night.jpg" || it.endsWith("_night.jpg") }

    private fun photoName(photo: String): String = photo.substringAfterLast('/').lowercase()

    private fun resolve() {
        scheduled = ThemeScheduler.themeOn(today, settings.labourDay)
        current = if (settings.auto) scheduled else settings.manual
    }

    private fun untilNextTick(): Long {
        val now = LocalDateTime.now()
        val midnight = Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay()).toMillis()
        val nextSlot = WALLPAPER_SLOT_MILLIS - System.currentTimeMillis() % WALLPAPER_SLOT_MILLIS
        val nextDaylight = millisUntilNextDaylightBoundary(System.currentTimeMillis())
        return minOf(midnight, nextSlot, nextDaylight)
    }

    private fun slotAt(millis: Long) = millis / WALLPAPER_SLOT_MILLIS

    private fun isDaylight(millis: Long): Boolean {
        val now = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        val sun = sunOn(now.toLocalDate())
        val rise = sun.sunrise
        val set = sun.sunset
        val minute = now.hour * 60 + now.minute
        return if (rise != null && set != null) minute in rise until set else now.hour in DAY_START until DAY_END
    }

    /** The sun's events for the date, at the weather place the box already follows. Offline, about a minute accurate. */
    private fun sunOn(date: LocalDate): SunMoonTimes.SunDay {
        val place = Place.current()
        val midnight = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return SunMoonTimes.sunDay(midnight, place.lat, place.lon)
    }

    /** Millis until the next sunrise or sunset local, so the stage moves with the light, not just with the calendar.
     *  Tomorrow's events differ by a minute or two; the midnight tick recomputes them before that can matter. */
    private fun millisUntilNextDaylightBoundary(millis: Long): Long {
        val now = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        val sun = sunOn(now.toLocalDate())
        val targets =
            if (sun.sunrise != null && sun.sunset != null) {
                listOf(sun.sunrise, sun.sunset)
            } else {
                listOf(DAY_START * 60, DAY_END * 60)
            }
        val minute = now.hour * 60 + now.minute
        val nextMinute = targets.filter { it > minute }.minOrNull()
        val next =
            if (nextMinute != null) {
                now.toLocalDate().atTime(nextMinute / 60, nextMinute % 60)
            } else {
                now.toLocalDate().plusDays(1).atTime(targets.min() / 60, targets.min() % 60)
            }
        return Duration.between(now.toInstant(), next.toInstant(now.offset)).toMillis()
    }
}
