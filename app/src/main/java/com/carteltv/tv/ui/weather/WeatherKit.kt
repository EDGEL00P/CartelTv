package com.carteltv.tv.ui.weather

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.weather.Forecast
import com.carteltv.tv.data.weather.Sky
import com.carteltv.tv.ui.components.ClockFormat
import com.carteltv.tv.ui.components.clickableNoIndication
import com.carteltv.tv.ui.nav.cardSurface
import com.carteltv.tv.ui.theme.ThemeAccessibility
import com.carteltv.tv.ui.theme.ThemeSpec
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Local-naive ISO ("2026-11-21T15:00") read as a local time, so weather clocks word exactly like every other clock. */
private fun isoLocalMs(iso: String): Long =
    LocalDateTime
        .parse(iso.take(16))
        .atZone(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()

/** "2026-11-21T15:00" → "3 PM" / "15:00", honouring the house clock setting. */
fun hourLabel(iso: String): String =
    runCatching { ClockFormat.hour(isoLocalMs(iso), AppPreferences.clock24) }
        .getOrDefault(iso.substring(11, 16))

/** "2026-11-21T04:46" → "4:46 AM" / "04:46". */
fun clockText(iso: String): String =
    runCatching { ClockFormat.time(isoLocalMs(iso), AppPreferences.clock24) }
        .getOrDefault(iso.substring(11, 16))

/** Epoch milliseconds → "4:46 AM" / "16:46", honouring the house clock setting. */
fun clockText(ms: Long): String = ClockFormat.time(ms, AppPreferences.clock24)

/** Minutes since local midnight (may exceed 1440 for tomorrow) → "6:03 PM" / "18:03". */
fun minuteText(minute: Int): String {
    val m = ((minute % 1440) + 1440) % 1440
    val cal =
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, m / 60)
            set(Calendar.MINUTE, m % 60)
        }
    return ClockFormat.time(cal.timeInMillis, AppPreferences.clock24)
}

fun durationText(
    context: Context,
    minutes: Double,
): String = context.getString(R.string.weather_duration, (minutes / 60).toInt(), (minutes % 60).toInt())

private val dayNameFmt = DateTimeFormatter.ofPattern("EEEE", Locale.getDefault())
private val dayShortFmt = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

/** A calendar date ("2026-11-21"); trailing time text is ignored. */
private fun calendarDate(date: String): LocalDate? = runCatching { LocalDate.parse(date.take(10)) }.getOrNull()

fun dayName(
    context: Context,
    date: String,
    index: Int,
): String {
    if (index == 0) return context.getString(R.string.weather_today)
    return calendarDate(date)?.format(dayNameFmt) ?: date
}

fun dayShort(date: String): String = calendarDate(date)?.format(dayShortFmt) ?: date

fun agoText(
    context: Context,
    sec: Long,
): String =
    when {
        sec < 60 -> context.getString(R.string.weather_just_now)
        sec < 3600 -> context.getString(R.string.weather_min_ago, sec / 60)
        else -> context.getString(R.string.weather_hours_min_ago, sec / 3600, sec % 3600 / 60)
    }

/** "Rain in ~25 min" style line from the 15-minute series, or null when there is no series. */
fun Forecast.nowcastText(context: Context): String? {
    if (nowcast.isEmpty()) return null
    val wet = nowcast[0] >= 0.1
    val flip = nowcast.indexOfFirst { (it >= 0.1) != wet }
    val word = context.getString(if (now.sky == Sky.SNOW) R.string.weather_snow else R.string.weather_rain)
    val hours = nowcast.size / 4
    return when {
        wet && flip > 0 -> {
            context.getString(R.string.weather_nowcast_easing, word, spanText(context, flip * 15))
        }

        wet -> {
            context.getString(R.string.weather_nowcast_continues, word, hours)
        }

        flip >= 0 -> {
            context.getString(R.string.weather_nowcast_in, word, spanText(context, flip * 15))
        }

        else -> {
            context.getString(
                R.string.weather_nowcast_none,
                if (hours == 1) {
                    context.getString(R.string.weather_hour_one)
                } else {
                    context.getString(R.string.weather_hours, hours)
                },
            )
        }
    }
}

private fun spanText(
    context: Context,
    minutes: Int,
): String =
    when {
        minutes < 60 -> context.getString(R.string.weather_span_min, minutes)
        minutes % 60 == 0 -> context.getString(R.string.weather_span_hours, minutes / 60)
        else -> context.getString(R.string.weather_span_hours_min, minutes / 60, minutes % 60)
    }

/** Liquid-glass card: the house card surface (glass fill, accent edge on focus, white ring + glow, compact lift). */
@Composable
fun Modifier.weatherCard(
    focused: Boolean,
    lift: Float = ThemeSpec.Focus.liftCompact,
    pressed: Boolean = false,
): Modifier = this.cardSurface(focused, lift, pressed = pressed)

/** A card-shaped D-pad stop. Content-only tiles need one so the list can scroll to them. */
@Composable
fun WeatherFocusCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .weatherCard(focused, pressed = pressed)
            .onFocusChanged { focused = it.isFocused }
            .let { if (onClick != null) it.clickableNoIndication(interaction, onClick) else it.focusable() },
    ) { content() }
}

/**
 * The condition as a Meteocons icon converted to an Android vector (MIT, see NOTICE). The night faces are the same
 * vectors with the sun swapped for a crescent moon; pass [isDay] wherever the reading has an hour.
 */
@Composable
fun WeatherIcon(
    sky: Sky,
    modifier: Modifier = Modifier.size(48.dp),
    isDay: Boolean = true,
) {
    Image(
        painterResource(weatherIcon(sky, isDay)),
        contentDescription = stringResource(sky.labelRes),
        contentScale = ContentScale.Fit,
        modifier = modifier,
    )
}

private fun weatherIcon(
    sky: Sky,
    isDay: Boolean,
): Int =
    when (sky) {
        Sky.CLEAR -> if (isDay) R.drawable.mc_clear_day_svg else R.drawable.mc_clear_night_svg
        Sky.PARTLY -> if (isDay) R.drawable.mc_partly_cloudy_day_svg else R.drawable.mc_partly_cloudy_night_svg
        Sky.CLOUDY -> if (isDay) R.drawable.mc_overcast_day_svg else R.drawable.mc_overcast_night_svg
        Sky.FOG -> if (isDay) R.drawable.mc_fog_day_svg else R.drawable.mc_fog_night_svg
        Sky.DRIZZLE -> if (isDay) R.drawable.mc_partly_cloudy_day_drizzle_svg else R.drawable.mc_partly_cloudy_night_drizzle_svg
        Sky.RAIN -> if (isDay) R.drawable.mc_partly_cloudy_day_rain_svg else R.drawable.mc_partly_cloudy_night_rain_svg
        Sky.SNOW -> if (isDay) R.drawable.mc_partly_cloudy_day_snow_svg else R.drawable.mc_partly_cloudy_night_snow_svg
        Sky.STORM -> if (isDay) R.drawable.mc_thunderstorms_day_rain_svg else R.drawable.mc_thunderstorms_night_rain_svg
    }

@Composable
fun BoltGlyph(
    color: Color,
    modifier: Modifier = Modifier.size(18.dp),
) {
    Image(
        painterResource(R.drawable.ph_lightning),
        contentDescription = null,
        colorFilter =
            androidx.compose.ui.graphics.ColorFilter
                .tint(color),
        modifier = modifier,
    )
}

// ─────────────────────────── sky art, shared by the Today widget and the hero outlook ───────────────────────────

/**
 * A 0→1 phase that loops while [active] and rests at 0 otherwise (or when system animations are off). An infinite
 * transition, so the frame clock and Compose's test idling both treat it as the ambient loop it is.
 */
@Composable
internal fun rememberAmbientPhase(
    active: Boolean,
    periodMs: Int,
): State<Float> {
    if (!active || ThemeAccessibility.systemAnimationsRemoved) return AtRest
    return rememberInfiniteTransition(label = "ambient").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(periodMs, easing = LinearEasing)),
        label = "phase",
    )
}

private val AtRest: State<Float> = mutableFloatStateOf(0f)

/**
 * The sky behind a reading, drawn rather than photographed so it is right at any size and any hour: a gradient for the
 * condition and time of day, the sun's or moon's bloom, stars that twinkle with [phase] on a clear or broken night,
 * and cloud (or fog bands) at two depths. With [drift] the cloud travels across the frame and a storm flickers with
 * distant lightning; without it the sky holds still. No scrims: the caller lays its own.
 */
@Composable
internal fun SkyScene(
    sky: Sky,
    isDay: Boolean,
    phase: State<Float>,
    modifier: Modifier = Modifier.fillMaxSize(),
    drift: Boolean = false,
) {
    val look = remember(sky, isDay) { skyLook(sky, isDay) }
    val travel = rememberAmbientPhase(active = drift && look.clouds > 0, periodMs = SKY_DRIFT_MS)
    Box(
        modifier.clipToBounds().drawWithCache {
            val backdrop = Brush.verticalGradient(listOf(look.top, look.bottom))
            val bloom =
                Brush.radialGradient(
                    listOf(look.bloom, Color.Transparent),
                    center = Offset(size.width * 0.84f, size.height * 0.24f),
                    radius = size.maxDimension * 0.55f,
                )
            val puff = softDisc(look.cloud)
            val flash = softDisc(LightningGlow)
            val parts = if (look.bands) BandParts else CloudParts
            onDrawBehind {
                val w = size.width
                val h = size.height
                drawRect(backdrop)
                if (look.bloom.alpha > 0f) drawRect(bloom)
                if (look.stars > 0f) {
                    val t = phase.value * 2f * PI.toFloat()
                    Stars.forEachIndexed { i, (x, y, r) ->
                        val twinkle = 0.55f + 0.45f * ((sin(t + i * 1.7f) + 1f) / 2f)
                        drawCircle(
                            Color.White.copy(alpha = 0.75f * twinkle * look.stars),
                            radius = r.dp.toPx(),
                            center =
                                Offset(
                                    x * w,
                                    y * h,
                                ),
                        )
                    }
                }
                val t = travel.value
                if (look.lightning) {
                    val strike = Strikes.indexOfLast { it <= t }
                    val level = if (strike >= 0) strikeLevel((t - Strikes[strike]) * SKY_DRIFT_MS) else 0f
                    // Behind the cloud, so the flash lights the sky and the cloud stays a silhouette against it.
                    if (level > 0f) disc(flash, (0.2f + 0.6f * (strike * 0.37f % 1f)) * w, 0.22f * h, 0.42f * w, 0.3f * w, level)
                }
                // Far cloud first: smaller, fainter and half the speed of the near layer.
                for (depth in 1..2) {
                    for (i in 0 until look.clouds) {
                        val c = Clouds[i]
                        if (c.depth != depth) continue
                        val cw = c.width * w
                        val cx = ((c.x + t * depth) % 1f * (1f + 2f * WRAP) - WRAP) * w
                        val cy = (if (look.bands) 0.3f + c.y * 1.2f else c.y) * h
                        for (k in parts.indices step 4) {
                            disc(
                                puff,
                                cx + parts[k] * cw,
                                cy + parts[k + 1] * cw,
                                parts[k + 2] * cw,
                                parts[k + 3] * cw,
                                if (depth ==
                                    1
                                ) {
                                    0.7f
                                } else {
                                    1f
                                },
                            )
                        }
                    }
                }
            }
        },
    )
}

/** How one sky is drawn: its gradient, the sun's or moon's bloom, how bright the stars are, and its cloud. */
private class SkyLook(
    val top: Color,
    val bottom: Color,
    val bloom: Color,
    val stars: Float,
    val cloud: Color,
    val clouds: Int,
    val bands: Boolean,
    val lightning: Boolean,
)

private fun skyLook(
    sky: Sky,
    day: Boolean,
): SkyLook {
    val open = sky == Sky.CLEAR || sky == Sky.PARTLY
    val (top, bottom) =
        when (sky) {
            Sky.CLEAR -> DaySkyTop to DaySkyBottom
            Sky.PARTLY -> Color(0xFF3A80D8) to Color(0xFF123566)
            Sky.CLOUDY -> Color(0xFF5F6E84) to Color(0xFF242C3A)
            Sky.FOG -> Color(0xFF7B8693) to Color(0xFF3A424C)
            Sky.DRIZZLE -> Color(0xFF4C5C72) to Color(0xFF1C2431)
            Sky.RAIN -> Color(0xFF38475C) to Color(0xFF131A24)
            Sky.SNOW -> Color(0xFF8090A8) to Color(0xFF2D3747)
            Sky.STORM -> Color(0xFF2B3047) to Color(0xFF0A0C14)
        }
    val cloud =
        when (sky) {
            Sky.CLEAR -> Color.Transparent
            Sky.PARTLY -> Color(0x99FFFFFF)
            Sky.CLOUDY -> Color(0x6BD3DBE6)
            Sky.FOG -> Color(0x52DCE2E8)
            Sky.DRIZZLE -> Color(0x61A3B0C2)
            Sky.RAIN -> Color(0x66808DA0)
            Sky.SNOW -> Color(0x70EDF2F8)
            Sky.STORM -> Color(0x80595F7C)
        }
    // An open night is the full night sky; under cloud a little of the day's grey stays in it.
    val dusk = if (open) 1f else 0.8f
    return SkyLook(
        top = if (day) top else lerp(top, NightSkyTop, dusk),
        bottom = if (day) bottom else lerp(bottom, NightSkyBottom, dusk),
        bloom =
            when {
                sky == Sky.CLEAR -> if (day) SunGlow.copy(alpha = 0.55f) else MoonGlow.copy(alpha = 0.22f)
                sky == Sky.PARTLY -> if (day) SunGlow.copy(alpha = 0.42f) else MoonGlow.copy(alpha = 0.18f)
                day && sky != Sky.STORM -> OvercastGlow
                else -> Color.Transparent
            },
        stars =
            when {
                day -> 0f
                sky == Sky.CLEAR -> 1f
                sky == Sky.PARTLY -> 0.6f
                else -> 0f
            },
        cloud = if (day) cloud else lerp(cloud, NightCloud, 0.6f),
        clouds =
            when (sky) {
                Sky.CLEAR -> 0
                Sky.PARTLY -> 6
                Sky.FOG -> 10
                Sky.DRIZZLE, Sky.SNOW -> 12
                Sky.CLOUDY, Sky.RAIN -> 14
                Sky.STORM -> 16
            },
        bands = sky == Sky.FOG,
        lightning = sky == Sky.STORM,
    )
}

/** One loop of the cloud's travel: the far layer crosses the frame once, the near layer twice. */
private const val SKY_DRIFT_MS = 300_000

/** How far past each edge (in frame widths) a cloud travels before it wraps, so it is never seen to jump. */
private const val WRAP = 0.4f

/** A cloud's start, height in the frame and width (all as fractions of the frame), and its depth: 1 far, 2 near. */
private class Cloud(
    val x: Float,
    val y: Float,
    val width: Float,
    val depth: Int,
)

/** Fixed, and spread by the golden ratio so any first N of them cover the frame evenly. */
private val Clouds: List<Cloud> =
    Random(20261128).let { r ->
        List(16) { i ->
            val near = i % 2 == 0
            Cloud(
                x = (i * 0.618034f + r.nextFloat() * 0.08f) % 1f,
                y = 0.04f + r.nextFloat() * 0.5f,
                width = if (near) 0.40f + r.nextFloat() * 0.18f else 0.22f + r.nextFloat() * 0.12f,
                depth = if (near) 2 else 1,
            )
        }
    }

/** The soft discs one cloud is built from, as (dx, dy, rx, ry) in cloud widths: four billows on a flat base. */
private val CloudParts =
    floatArrayOf(
        -0.30f,
        0.06f,
        0.26f,
        0.11f,
        -0.08f,
        -0.04f,
        0.30f,
        0.15f,
        0.16f,
        0.00f,
        0.28f,
        0.13f,
        0.34f,
        0.07f,
        0.20f,
        0.09f,
        0.00f,
        0.09f,
        0.46f,
        0.09f,
    )

/** A fog bank: two long, thin discs. */
private val BandParts =
    floatArrayOf(
        0.00f,
        0.00f,
        0.62f,
        0.07f,
        0.22f,
        0.035f,
        0.40f,
        0.05f,
    )

private const val DISC = 100f

/** A disc of [color] that fades to nothing at its edge, drawn at the origin so [disc] can place and stretch it. */
private fun softDisc(color: Color): Brush =
    Brush.radialGradient(
        0f to color,
        0.55f to color.copy(alpha = color.alpha * 0.5f),
        1f to Color.Transparent,
        center = Offset.Zero,
        radius = DISC,
    )

private fun DrawScope.disc(
    brush: Brush,
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    alpha: Float,
) {
    withTransform({
        translate(cx, cy)
        scale(rx / DISC, ry / DISC, pivot = Offset.Zero)
    }) { drawCircle(brush, DISC, Offset.Zero, alpha = alpha) }
}

/** When in the drift loop each lightning strike starts: about one every half minute, unevenly. */
private val Strikes = floatArrayOf(0.03f, 0.11f, 0.20f, 0.32f, 0.41f, 0.52f, 0.60f, 0.71f, 0.83f, 0.92f)

/**
 * A strike's brightness [ms] after it starts: up, a dip, a second and weaker peak, then a slow fade. Two peaks in
 * a quarter of a second, well under the three-flashes-a-second limit for flashing content.
 */
private fun strikeLevel(ms: Float): Float =
    when {
        ms < 90f -> ms / 90f
        ms < 170f -> 1f - 0.7f * (ms - 90f) / 80f
        ms < 230f -> 0.3f + 0.5f * (ms - 170f) / 60f
        ms < 650f -> 0.8f * (1f - (ms - 230f) / 420f)
        else -> 0f
    }

/** The condition's glyph for the hour: the sun by day, the moon by night. */
@Composable
internal fun SkyGlyph(
    sky: Sky,
    isDay: Boolean,
    modifier: Modifier,
) = WeatherIcon(sky, modifier, isDay)

private val NightCloud = Color(0x66465272)
private val OvercastGlow = Color(0x1FDDE6F2)
private val LightningGlow = Color(0x8CCFD8FF)
private val DaySkyTop = Color(0xFF2F7DE1)
private val DaySkyBottom = Color(0xFF0D2E63)
private val NightSkyTop = Color(0xFF0B1238)
private val NightSkyBottom = Color(0xFF02040C)
private val SunGlow = Color(0xFFFFC85A)
private val MoonGlow = Color(0xFFBFD4FF)

/** Star positions and sizes as fractions of the box, fixed so the sky is the same every time it is drawn. */
private val Stars: List<Triple<Float, Float, Float>> =
    Random(20261128).let { r -> List(28) { Triple(r.nextFloat(), r.nextFloat() * 0.8f, 0.6f + r.nextFloat() * 1.1f) } }
