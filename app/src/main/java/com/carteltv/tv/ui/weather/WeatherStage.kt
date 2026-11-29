package com.carteltv.tv.ui.weather

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.carteltv.tv.data.weather.Sky
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.glassBackdropSource
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The living sky the Weather screen stands on: the current condition drawn for the hour (drifting cloud, stars at
 * night, distant lightning in a storm), falling rain or snow that leans with the real wind, and the scrims that keep
 * light ink legible on it. It is a glass backdrop source, so every card frosts the actual sky. The top and start edges
 * feather into the shell backdrop so neither the bar nor the rail sits on a seam. System "remove animations" holds
 * all of it still.
 */
@Composable
internal fun WeatherStage(
    sky: Sky,
    isDay: Boolean,
    windKmh: Double,
    windDirDeg: Int,
    modifier: Modifier = Modifier,
) {
    val twinkle = rememberAmbientPhase(active = !isDay && (sky == Sky.CLEAR || sky == Sky.PARTLY), periodMs = 6_000)
    val fall = rememberAmbientPhase(active = sky.wet, periodMs = if (sky == Sky.SNOW) SNOW_LOOP_MS else RAIN_LOOP_MS)
    val stage = ThemeSemantics.stage
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val top = (FEATHER.toPx() / size.height).coerceIn(0f, 0.5f)
                val start = (FEATHER.toPx() / size.width).coerceIn(0f, 0.5f)
                drawRect(Brush.verticalGradient(0f to Color.Transparent, top to Color.Black), blendMode = BlendMode.DstIn)
                drawRect(Brush.horizontalGradient(0f to Color.Transparent, start to Color.Black), blendMode = BlendMode.DstIn)
            }.glassBackdropSource(),
    ) {
        SkyScene(sky, isDay, twinkle, drift = true)
        if (sky.wet) Precipitation(sky, windKmh, windDirDeg, fall)
        // Two scrims: the floor darkens toward the bottom where the dense rows sit, and the left third holds the hero
        // reading off the brightest part of the sky.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to stage.copy(alpha = 0.30f),
                    0.45f to stage.copy(alpha = 0.50f),
                    1f to stage.copy(alpha = 0.90f),
                ),
            ),
        )
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to stage.copy(alpha = 0.55f), 0.6f to Color.Transparent)))
    }
}

private val FEATHER = 56.dp

/** One loop of the fall; every particle covers a whole number of screen heights per loop, so the loop is seamless. */
private const val RAIN_LOOP_MS = 3_600
private const val SNOW_LOOP_MS = 16_000

/** x, y start, speed (screens per loop, whole), and a size factor; fixed so the weather looks the same every visit. */
private data class Drop(
    val x: Float,
    val y: Float,
    val speed: Int,
    val size: Float,
)

private val Drops: List<Drop> =
    Random(20261128).let { r -> List(140) { Drop(r.nextFloat(), r.nextFloat(), 2 + r.nextInt(3), 0.6f + r.nextFloat() * 0.8f) } }

@Composable
private fun Precipitation(
    sky: Sky,
    windKmh: Double,
    windDirDeg: Int,
    phase: State<Float>,
) {
    val count =
        when (sky) {
            Sky.DRIZZLE -> 60
            Sky.SNOW -> 90
            Sky.STORM -> 140
            else -> 110
        }
    // Wind is reported as where it blows FROM; the drops travel toward the opposite bearing. East is screen-right.
    val toward = ((windDirDeg + 180) % 360) * PI / 180.0
    val lean = (sin(toward) * min(windKmh / 40.0, 1.0) * 0.45).toFloat()
    val ink = ThemeSemantics.onMedia
    Canvas(Modifier.fillMaxSize()) {
        val p = phase.value
        for (i in 0 until count) {
            val d = Drops[i]
            if (sky == Sky.SNOW) {
                val y = ((d.y + p) % 1f) * size.height
                val sway = sin((p * 3 + d.x * 7) * 2 * PI).toFloat() * 10.dp.toPx() * d.size
                val x = ((d.x + lean * (y / size.height) * 0.3f + 1f) % 1f) * size.width + sway
                drawCircle(ink.copy(alpha = 0.55f * d.size.coerceAtMost(1f)), radius = 2.2.dp.toPx() * d.size, center = Offset(x, y))
            } else {
                val len = (if (sky == Sky.DRIZZLE) 10.dp else 22.dp).toPx() * d.size
                val y = ((d.y + p * d.speed) % 1f) * (size.height + len) - len
                val x = ((d.x + lean * (y / size.height) * 0.25f + 1f) % 1f) * size.width
                val dx = lean * len
                drawLine(
                    ink.copy(alpha = (if (sky == Sky.STORM) 0.34f else 0.26f) * d.size.coerceAtMost(1f)),
                    Offset(x, y),
                    Offset(x + dx, y + len),
                    strokeWidth = (if (sky == Sky.DRIZZLE) 1.dp else 1.4.dp).toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}
