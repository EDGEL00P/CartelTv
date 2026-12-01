package com.carteltv.tv.ui.screensaver

import android.content.Context
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.tv.material3.Text
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Scale
import coil3.toBitmap
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.weather.Place
import com.carteltv.tv.data.weather.Sky
import com.carteltv.tv.data.weather.Forecast
import com.carteltv.tv.data.weather.WeatherService
import com.carteltv.tv.data.weather.WeatherUnits
import com.carteltv.tv.ui.components.AutoSizeText
import com.carteltv.tv.ui.components.DeckEyebrow
import com.carteltv.tv.ui.components.LocalDeckTint
import com.carteltv.tv.ui.components.RollingText
import com.carteltv.tv.ui.components.arriving
import com.carteltv.tv.ui.components.landing
import com.carteltv.tv.ui.components.rememberArrival
import com.carteltv.tv.ui.components.rememberClock
import com.carteltv.tv.ui.components.rememberDeckTint
import com.carteltv.tv.ui.home.weatherIsStale
import com.carteltv.tv.ui.theme.ThemeAccessibility
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.sin

/** How long a picture stands fully shown before the next one dissolves over it. */
private const val SHOW_MS = 12_000L

/** One picture dissolving into the next. Slow on purpose: a picture changing in a dark room, not a screen changing. */
private const val DISSOLVE_MS = 2_000

/** A picture's pan and zoom spans all its time on screen, both dissolves included, so it is never seen at rest. */
private const val MOVE_MS = SHOW_MS.toInt() + 2 * DISSOLVE_MS

/** With nothing to show (offline, no TMDB key, nothing watched), how long before the sources are asked again. */
private const val RETRY_MS = 60_000L

private const val MINUTE_MS = 60_000L

/** Burn-in guard: one full wander of the words, after which they are back where they started. */
private const val WANDER_MS = 64_000

/** Enough that no edge holds one set of pixels for hours, too small and slow to read as movement. */
private val WANDER = 3.dp

/**
 * A picture's slow pan and zoom, as fractions of the screen. The scale never drops under 1.08, which overhangs
 * 0.04 of the screen on each side, and no pan goes past 0.03, so an edge of the picture never comes into frame.
 * Successive pictures take the next move, so the reel alternates push and pull, across and up and down.
 */
private enum class Move(
    val scaleFrom: Float,
    val scaleTo: Float,
    val panXFrom: Float,
    val panXTo: Float,
    val panYFrom: Float,
    val panYTo: Float,
) {
    PUSH_LEFT(1.08f, 1.16f, 0.03f, -0.03f, 0f, 0f),
    PULL_DOWN(1.16f, 1.08f, 0f, 0f, -0.025f, 0.025f),
    PULL_RIGHT(1.16f, 1.08f, -0.03f, 0.03f, 0f, 0f),
    PUSH_UP(1.08f, 1.16f, 0f, 0f, 0.025f, -0.025f),
}

private class Shot(
    val slide: Slide,
    val picture: ImageBitmap,
    val move: Move,
) {
    val reveal = Animatable(0f)
    val travel = Animatable(0f)
}

/** What is on screen: the pictures, the words beside them, and whether there is anything to show at all. */
@Stable
private class Reel {
    /** The picture on screen last; while a dissolve runs, the one it is dissolving over comes first. */
    var shots by mutableStateOf(emptyList<Shot>())
        private set
    var caption by mutableStateOf<Slide?>(null)
        private set

    /** Every source came back with nothing to show. */
    var empty by mutableStateOf(false)
        private set

    /**
     * Shows the slides one after another, for as long as the dream runs. The next picture is decoded while the one
     * before it is on screen, and only a decoded picture is shown, so a dissolve never runs into a blank frame.
     */
    suspend fun play(
        context: Context,
        size: IntSize,
        still: Boolean,
    ) {
        var count = 0
        var due = 0L
        while (true) {
            var shown = 0
            for (slide in loadSlides(context)) {
                val picture = decode(context, slide.art, size) ?: continue
                delay(due - SystemClock.uptimeMillis())
                show(Shot(slide, picture, Move.entries[count % Move.entries.size]), still)
                count++
                shown++
                due = SystemClock.uptimeMillis() + SHOW_MS
            }
            if (shown == 0) {
                shots = emptyList()
                caption = null
                empty = true
                delay(RETRY_MS)
            }
        }
    }

    private suspend fun show(
        shot: Shot,
        still: Boolean,
    ) {
        empty = false
        shots = shots.takeLast(1) + shot
        if (still) {
            shot.reveal.snapTo(1f)
            caption = shot.slide
        } else {
            coroutineScope {
                // The words change halfway through, when the new picture has become the stronger of the two.
                launch {
                    delay(DISSOLVE_MS / 2L)
                    caption = shot.slide
                }
                shot.reveal.animateTo(1f, tween(DISSOLVE_MS, easing = LinearEasing))
            }
        }
        shots = listOf(shot)
    }
}

/** The picture decoded at the screen's size, covering it, so the zoom starts from full resolution. */
private suspend fun decode(
    context: Context,
    url: String,
    size: IntSize,
): ImageBitmap? {
    val request =
        ImageRequest
            .Builder(context)
            .data(url)
            .size(size.width, size.height)
            .scale(Scale.FILL)
            .build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
    return result.image.toBitmap().asImageBitmap()
}

/**
 * The house screensaver: backdrops of what the viewer is watching and what is trending, each slowly panned and
 * zoomed and dissolving into the next, with the title bottom left and the time, date and weather bottom right.
 * With animations switched off system-wide, the pictures cut and hold still.
 */
@Composable
internal fun ScreensaverScene() {
    val context = LocalContext.current
    val size = LocalWindowInfo.current.containerSize
    val still = ThemeAccessibility.systemAnimationsRemoved
    val reel = remember { Reel() }
    LaunchedEffect(size, still) {
        if (size.width > 0 && size.height > 0) reel.play(context, size, still)
    }
    val onArt = reel.shots.isNotEmpty()
    val ink by animateColorAsState(
        if (onArt) ThemeSemantics.onMedia else ThemeSemantics.textPrimary,
        tween(ThemeSpec.Motion.DUR_SLOW),
        label = "ink",
    )
    val muted by animateColorAsState(
        if (onArt) ThemeSemantics.onMediaMuted else ThemeSemantics.textSecondary,
        tween(ThemeSpec.Motion.DUR_SLOW),
        label = "muted",
    )
    val tint = rememberDeckTint(own = null, art = reel.caption?.art)
    val arrival = rememberArrival()

    Box(Modifier.fillMaxSize().background(ThemeSemantics.stage)) {
        reel.shots.forEach { shot -> key(shot) { ShotPicture(shot, still) } }
        Scrim(tint)
        Row(
            Modifier
                .fillMaxSize()
                .wander(still)
                .padding(horizontal = ThemeSpec.Safe.horizontal, vertical = ThemeSpec.Safe.vertical),
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xl),
            verticalAlignment = Alignment.Bottom,
        ) {
            CompositionLocalProvider(LocalDeckTint provides tint.value) {
                Caption(
                    reel.caption,
                    reel.empty,
                    ink,
                    muted,
                    Modifier.weight(1f).arriving(arrival, from = ThemeSpec.Space.xl),
                )
            }
            Clock(ink, muted, Modifier.arriving(arrival, from = ThemeSpec.Space.xl, late = 0.2f))
        }
    }
}

@Composable
private fun ShotPicture(
    shot: Shot,
    still: Boolean,
) {
    LaunchedEffect(shot) {
        if (!still) shot.travel.animateTo(1f, tween(MOVE_MS, easing = LinearEasing))
    }
    Image(
        shot.picture,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier =
            Modifier.fillMaxSize().graphicsLayer {
                alpha = shot.reveal.value
                // The picture under it stays opaque, so the dissolve never dims the frame on its way through.
                compositingStrategy = CompositingStrategy.ModulateAlpha
                if (!still) {
                    val move = shot.move
                    val t = shot.travel.value
                    val zoom = lerp(move.scaleFrom, move.scaleTo, t)
                    scaleX = zoom
                    scaleY = zoom
                    translationX = size.width * lerp(move.panXFrom, move.panXTo, t)
                    translationY = size.height * lerp(move.panYFrom, move.panYTo, t)
                }
            },
    )
}

/** The Home stage's scrim from the foot, under both corners' words, with the art's colour and the hour's cast. */
@Composable
private fun Scrim(tint: State<Color>) {
    val stage = ThemeSemantics.stage
    Box(
        Modifier.fillMaxSize().drawBehind {
            drawRect(
                Brush.verticalGradient(0.35f to Color.Transparent, 0.68f to stage.copy(alpha = 0.62f), 1f to stage.copy(alpha = 0.94f)),
            )
            drawRect(Brush.verticalGradient(0.45f to Color.Transparent, 1f to tint.value.copy(alpha = 0.28f)))
        },
    )
}

@Composable
private fun Caption(
    slide: Slide?,
    empty: Boolean,
    ink: Color,
    muted: Color,
    modifier: Modifier,
) {
    Box(modifier) {
        when {
            slide != null -> {
                Column(Modifier.landing(slide)) {
                    DeckEyebrow(stringResource(slide.source))
                    Spacer(Modifier.height(ThemeSpec.Space.sm))
                    AutoSizeText(
                        slide.title,
                        fontSize = ThemeSpec.Type.display,
                        fontFamily = ThemeSpec.Font.display,
                        fontWeight = FontWeight.Bold,
                        color = ink,
                        minScale = 0.7f,
                        maxLines = 2,
                    )
                    slide.detail?.let {
                        Spacer(Modifier.height(ThemeSpec.Space.xs))
                        Text(it, fontSize = ThemeSpec.Type.meta, fontFamily = ThemeSpec.Font.broadcast, color = muted, maxLines = 1)
                    }
                }
            }

            // Nothing to show: the app's name where a title would be, so the dream still says whose it is.
            empty -> {
                Text(
                    stringResource(R.string.app_name),
                    fontSize = ThemeSpec.Type.titleL,
                    fontFamily = ThemeSpec.Font.display,
                    fontWeight = FontWeight.SemiBold,
                    color = muted,
                )
            }
        }
    }
}

@Composable
private fun Clock(
    ink: Color,
    muted: Color,
    modifier: Modifier,
) {
    val now = rememberClock(MINUTE_MS)
    val weather by rememberWeather()
    // The house clock setting governs the dream too: the AM/PM marker only exists in 12-hour time.
    val clock24 = AppPreferences.general.clock24
    val locale = LocalLocale.current.platformLocale
    val digits = remember(locale, clock24) { DateTimeFormatter.ofPattern(if (clock24) "HH:mm" else "h:mm", locale) }
    val marker = remember(locale) { DateTimeFormatter.ofPattern("a", locale) }
    val date = remember(locale) { DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale) }
    val at = now.toInstant().atZone(ZoneId.systemDefault())

    Column(modifier, horizontalAlignment = Alignment.End) {
        Row {
            RollingText(
                digits.format(at),
                fontSize = ThemeSpec.Type.temperature,
                color = ink,
                fontFamily = ThemeSpec.Font.display,
                modifier = Modifier.alignByBaseline(),
            )
            if (!clock24) {
                Text(
                    marker.format(at),
                    fontSize = ThemeSpec.Type.titleL,
                    fontFamily = ThemeSpec.Font.broadcast,
                    fontWeight = FontWeight.SemiBold,
                    color = muted,
                    modifier = Modifier.alignByBaseline().padding(start = ThemeSpec.Space.md),
                )
            }
        }
        Text(date.format(at), fontSize = ThemeSpec.Type.title, fontFamily = ThemeSpec.Font.body, color = muted, maxLines = 1)
        weather
            ?.takeUnless { weatherIsStale(now.time, it.fetchedAtMs, AppPreferences.weather.weatherRefreshMin) }
            ?.let { reading ->
                Spacer(Modifier.height(ThemeSpec.Space.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                    Text(
                        WeatherUnits.temp(reading.now.tempC),
                        fontSize = ThemeSpec.Type.title,
                        fontFamily = ThemeSpec.Font.display,
                        fontWeight = FontWeight.SemiBold,
                        color = ink,
                        modifier = Modifier.alignByBaseline(),
                    )
                    Text(
                        stringResource(Sky.describeRes(reading.now.code)),
                        fontSize = ThemeSpec.Type.title,
                        fontFamily = ThemeSpec.Font.body,
                        color = muted,
                        maxLines = 1,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
            }
    }
}

/** The weather where the box is, from the same reading Home and the top bar show; nothing when no location is set. */
@Composable
private fun rememberWeather(): State<Forecast?> =
    produceState<Forecast?>(null) {
        if (!AppPreferences.weather.hasWeatherLocation) return@produceState
        while (true) {
            val place = Place.current()
            WeatherService.resolved(place.lat, place.lon)?.let { value = it }
            delay(AppPreferences.weather.weatherRefreshMin * MINUTE_MS)
        }
    }

/** A figure of eight that starts and ends where the words rest, so they never jump as it begins or loops. */
@Composable
private fun Modifier.wander(still: Boolean): Modifier {
    if (still) return this
    val phase =
        rememberInfiniteTransition(label = "wander").animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(WANDER_MS, easing = LinearEasing)),
            label = "phase",
        )
    return graphicsLayer {
        val t = phase.value
        translationX = WANDER.toPx() * sin(t)
        translationY = WANDER.toPx() * sin(2 * t)
    }
}
