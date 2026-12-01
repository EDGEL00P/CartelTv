package com.carteltv.tv.ui.weather

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.weather.ConvRisk
import com.carteltv.tv.data.weather.Threat
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.inkOn
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun Threat.color(): Color =
    when (this) {
        Threat.CLEAR -> ThemeSemantics.textSecondary
        Threat.DISTANT -> ThemeSemantics.info
        Threat.WATCH -> ThemeSemantics.accent
        Threat.WARNING -> ThemeSemantics.accentBright
        Threat.DANGER -> ThemeSemantics.danger
    }

@Composable
fun ConvRisk.color(): Color =
    when (this) {
        ConvRisk.NONE -> ThemeSemantics.textTertiary
        ConvRisk.LOW -> ThemeSemantics.info
        ConvRisk.MODERATE -> ThemeSemantics.accent
        ConvRisk.HIGH -> ThemeSemantics.accentBright
        ConvRisk.EXTREME -> ThemeSemantics.danger
    }

/**
 * An instrument: caps label, big tabular value, caption, and top-right either a glyph or, given [gauge] (0..1), a
 * 270° dial that reads the value at a glance. A D-pad stop.
 */
@Composable
fun WeatherTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    valueColor: Color = ThemeSemantics.textEmphatic,
    gauge: Float? = null,
    gaugeColor: Color = ThemeSemantics.accentBright,
    visual: (@Composable () -> Unit)? = null,
) {
    WeatherFocusCard(modifier.height(108.dp)) {
        Box(Modifier.fillMaxSize().padding(ThemeSpec.Space.md)) {
            Column(Modifier.align(Alignment.TopStart)) {
                InstrumentLabel(label)
                Spacer(Modifier.height(ThemeSpec.Space.sm))
                Text(
                    value,
                    fontSize = ThemeSpec.Type.title,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = ThemeSpec.Font.broadcast,
                    style = TextStyle(fontFeatureSettings = TABULAR),
                    color = valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (sub != null) {
                Text(
                    sub,
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.textSecondary,
                    fontFamily = ThemeSpec.Font.body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
            when {
                visual != null -> Box(Modifier.align(Alignment.TopEnd).padding(top = ThemeSpec.Space.xs)) { visual() }
                gauge != null -> GaugeDial(gauge, gaugeColor, Modifier.align(Alignment.TopEnd).size(44.dp))
            }
        }
    }
}

/** The heading every weather instrument wears. */
@Composable
fun InstrumentLabel(
    label: String,
    modifier: Modifier = Modifier,
) {
    Text(
        label,
        fontSize = ThemeSpec.Type.label,
        color = ThemeSemantics.textTertiary,
        modifier = modifier,
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
}

/** A 270° dial open at the bottom: hairline track, [fraction] filled in [color] with a bright tip. */
@Composable
fun GaugeDial(
    fraction: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val track = ThemeSemantics.hairline
    val f = fraction.coerceIn(0f, 1f)
    Canvas(modifier) {
        val w = 3.dp.toPx()
        val inset = w / 2 + 1.dp.toPx()
        val arc = Size(size.minDimension - inset * 2, size.minDimension - inset * 2)
        val topLeft = Offset(inset, inset)
        drawArc(track, 135f, 270f, useCenter = false, topLeft = topLeft, size = arc, style = Stroke(w, cap = StrokeCap.Round))
        if (f > 0.005f) {
            drawArc(color, 135f, 270f * f, useCenter = false, topLeft = topLeft, size = arc, style = Stroke(w, cap = StrokeCap.Round))
            val a = Math.toRadians(135.0 + 270.0 * f)
            val r = arc.width / 2
            val tip = Offset(center.x + (r * cos(a)).toFloat(), center.y + (r * sin(a)).toFloat())
            drawCircle(color.copy(alpha = 0.35f), w * 1.8f, tip)
            drawCircle(ThemeSemantics.onMedia, w * 0.6f, tip)
        }
    }
}

/** Compass ring with a Phosphor navigation arrow pointing toward [deg] (clockwise from north). */
@Composable
fun CompassArrow(
    deg: Float,
    color: Color,
    modifier: Modifier = Modifier.size(40.dp),
) {
    val ring = ThemeSemantics.hairline
    val tick = ThemeSemantics.textTertiary
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val u = size.minDimension / 100f
            val c = Offset(size.width / 2, size.height / 2)
            drawCircle(ring, 46 * u, c, style = Stroke(2.5f * u))
            drawLine(tick, Offset(c.x, 2 * u), Offset(c.x, 10 * u), strokeWidth = 3 * u)
        }
        Image(
            painterResource(R.drawable.ph_navigation_arrow),
            contentDescription = null,
            colorFilter = ColorFilter.tint(color),
            modifier = Modifier.fillMaxSize().padding(ThemeSpec.Space.md).graphicsLayer { rotationZ = deg - 45f },
        )
    }
}

/** Subtle chip that states a fact on a card, e.g. "Rising". */
@Composable
fun WeatherPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        fontSize = ThemeSpec.Type.label,
        fontWeight = FontWeight.Bold,
        color = inkOn(color),
        maxLines = 1,
        modifier =
            modifier
                .clip(
                    ThemeSpec.Card.tagShape,
                ).background(color)
                .padding(horizontal = ThemeSpec.Space.sm, vertical = ThemeSpec.Space.xs),
    )
}
