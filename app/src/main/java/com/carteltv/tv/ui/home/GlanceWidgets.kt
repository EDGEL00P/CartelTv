package com.carteltv.tv.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.weather.Sky
import com.carteltv.tv.data.weather.WeatherUnits
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.components.edgeFade
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.weather.SkyGlyph
import com.carteltv.tv.ui.weather.SkyScene
import com.carteltv.tv.ui.weather.rememberAmbientPhase
import kotlin.math.PI
import kotlin.math.sin

/** Current conditions where the box is. [detail] is the one extra line worth reading (nowcast, humidity). */
internal data class WeatherNow(
    val tempC: Double,
    val code: Int,
    val isDay: Boolean,
    val phase: DayPhase,
    val place: String,
    val localTime: String,
    val highC: Double?,
    val lowC: Double?,
    val detail: String?,
) {
    val sky: Sky get() = Sky.of(code)
}

private val GlancePad = ThemeSpec.Space.lg

/** Readable over photographs: a soft dark halo under light ink. */
private val InkShadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1.5f), 8f)

// ─────────────────────────── shared pieces ───────────────────────────

/** The widget's tracked caps label, with an optional right-hand note in the same voice. */
@Composable
private fun GlanceHeader(
    label: String,
    modifier: Modifier = Modifier,
    note: String? = null,
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy),
    ) {
        Text(
            label.uppercase(LocalLocale.current.platformLocale),
            fontSize = ThemeSpec.Type.micro,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            letterSpacing = ThemeSpec.Type.trackCaps,
            color = ThemeSemantics.onMedia.copy(alpha = 0.86f),
            style = TextStyle(shadow = InkShadow),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        note?.let {
            Text(
                it,
                fontSize = ThemeSpec.Type.micro,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = FontWeight.Medium,
                color = ThemeSemantics.onMediaMuted,
                style = TextStyle(shadow = InkShadow, fontFeatureSettings = TABULAR),
                maxLines = 1,
            )
        }
    }
}

// ─────────────────────────── weather ───────────────────────────

/**
 * A window onto the sky: the condition's photograph (or, for a clear sky, a drawn day or night sky with
 * its sun glow or stars), the condition glyph floating in the corner, and the temperature set large.
 */
@Composable
internal fun WeatherWidget(
    w: WeatherNow,
    focused: Boolean,
    modifier: Modifier,
) {
    val sky = w.sky
    val phase = rememberAmbientPhase(focused, periodMs = 3_600)
    Box(modifier) {
        // Only the picture fades into the banner; the reading stays crisp.
        Box(Modifier.matchParentSize().edgeFade().background(ThemeSemantics.mediaInk)) {
            SkyScene(sky, w.isDay, phase)
            // Dawn and dusk light the horizon.
            if (w.phase == DayPhase.DAWN || w.phase == DayPhase.DUSK) {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0.3f to Color.Transparent, 1f to ThemeSemantics.accent.copy(alpha = 0.45f)),
                    ),
                )
            }
            // Copy sits on the left and the bottom: darken those edges, leave the sky open at the top right.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.55f), 0.7f to Color.Black.copy(alpha = 0.05f)),
                ),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f)),
                ),
            )
        }
        // The glyph drifts a few dp while the widget has focus.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = ThemeSpec.Space.md, end = ThemeSpec.Space.md)
                .size(60.dp)
                .graphicsLayer { translationY = sin(phase.value * 2f * PI.toFloat()) * 3.dp.toPx() },
        ) {
            SkyGlyph(sky, w.isDay, Modifier.fillMaxSize())
        }
        Column(Modifier.fillMaxSize().padding(GlancePad)) {
            GlanceHeader(w.place, note = w.localTime, modifier = Modifier.padding(end = 60.dp))
            Spacer(Modifier.weight(1f))
            val tempSize = ThemeSpec.Type.between(44f)
            Text(
                WeatherUnits.temp(w.tempC),
                fontSize = tempSize,
                lineHeight = tempSize,
                fontFamily = ThemeSpec.Font.display,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = ThemeSpec.Type.trackHeadline,
                color = ThemeSemantics.onMedia,
                style = TextStyle(shadow = InkShadow, fontFeatureSettings = TABULAR),
                maxLines = 1,
            )
            Text(
                stringResource(if (Sky.describeRes(w.code) == R.string.weather_sky_unknown) sky.labelRes else Sky.describeRes(w.code)),
                fontSize = ThemeSpec.Type.meta,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = FontWeight.SemiBold,
                color = ThemeSemantics.onMedia,
                style = TextStyle(shadow = InkShadow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (w.highC != null && w.lowC != null) {
                RangeBar(w.tempC, w.lowC, w.highC, ThemeSemantics.accent, Modifier.padding(top = ThemeSpec.Space.cozy))
            }
            w.detail?.let {
                Text(
                    it,
                    modifier = Modifier.padding(top = ThemeSpec.Space.xs),
                    fontSize = ThemeSpec.Type.micro,
                    fontFamily = ThemeSpec.Font.body,
                    fontWeight = FontWeight.Medium,
                    color = ThemeSemantics.onMediaMuted,
                    style = TextStyle(shadow = InkShadow),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Today's low to high, with a marker where the temperature stands now. */
@Composable
private fun RangeBar(
    tempC: Double,
    lowC: Double,
    highC: Double,
    accent: Color,
    modifier: Modifier,
) {
    val at = if (highC > lowC) ((tempC - lowC) / (highC - lowC)).toFloat().coerceIn(0f, 1f) else 0.5f
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy),
    ) {
        RangeEnd(WeatherUnits.temp(lowC))
        Canvas(Modifier.weight(1f).height(8.dp)) {
            val dot = size.height / 2
            val mid = Offset(dot + (size.width - 2 * dot) * at, dot)
            drawLine(
                Brush.horizontalGradient(listOf(Color(0xFF58D5FF), Color(0xFFFFD166), Color(0xFFFF6B5C))),
                Offset(dot, dot),
                Offset(size.width - dot, dot),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(accent.copy(alpha = 0.45f), radius = dot * 1.6f, center = mid)
            drawCircle(Color.White, radius = dot * 0.8f, center = mid)
        }
        RangeEnd(WeatherUnits.temp(highC))
    }
}

@Composable
private fun RangeEnd(value: String) {
    Text(
        value,
        fontSize = ThemeSpec.Type.micro,
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = FontWeight.Bold,
        color = ThemeSemantics.onMedia,
        style = TextStyle(shadow = InkShadow, fontFeatureSettings = TABULAR),
        maxLines = 1,
    )
}
