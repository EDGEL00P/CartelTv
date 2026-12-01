package com.carteltv.tv.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import com.carteltv.tv.ui.nav.ShellStart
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

private val GlyphSize = 112.dp

/**
 * The one veil over a hero photograph: a soft left-hand fall into the stage for the editorial column, and a
 * shallow foot for the controls and pager. The right half is left alone, so the picture remains the subject.
 */
@Composable
internal fun HeroScrim() {
    Box(
        Modifier.fillMaxSize().drawBehind {
            drawRect(
                Brush.horizontalGradient(
                    0f to ThemeSemantics.stage.copy(alpha = 0.84f),
                    0.34f to ThemeSemantics.stage.copy(alpha = 0.56f),
                    0.66f to ThemeSemantics.stage.copy(alpha = 0.18f),
                    1f to Color.Transparent,
                ),
            )
            drawRect(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.58f to ThemeSemantics.stage.copy(alpha = 0.06f),
                    1f to ThemeSemantics.stage.copy(alpha = 0.56f),
                ),
            )
        },
    )
}

/** The weather slide: the sky as authored, with the temperature set as the cover line and the glyph as a mark. */
@Composable
internal fun WeatherBanner(
    w: WeatherNow,
    focused: Boolean,
    modifier: Modifier,
) {
    val phase = rememberAmbientPhase(focused, periodMs = 3_600)
    Box(modifier) {
        SkyScene(w.sky, w.isDay, phase)
        HeroScrim()
        if (w.phase == DayPhase.DAWN || w.phase == DayPhase.DUSK) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.3f to Color.Transparent, 1f to ThemeSemantics.accent.copy(alpha = 0.22f)),
                ),
            )
        }
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = ThemeSpec.Safe.horizontal + ThemeSpec.Space.xl)
                .size(GlyphSize)
                .graphicsLayer { translationY = sin(phase.value * 2f * PI.toFloat()) * 4.dp.toPx() },
        ) {
            SkyGlyph(w.sky, w.isDay, Modifier.fillMaxSize())
        }
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = ShellStart, end = ThemeSpec.Safe.horizontal)
                .widthIn(max = ThemeSpec.Layout.heroWidth),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        ) {
            HeroOverline(w.place)
            Spacer(Modifier.height(ThemeSpec.Space.xs))
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg)) {
                Text(
                    WeatherUnits.temp(w.tempC),
                    fontSize = ThemeSpec.Type.temperature,
                    lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.temperature, 0.9f),
                    fontFamily = ThemeSpec.Font.display,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                    color = ThemeSemantics.onMedia,
                    style = TextStyle(shadow = ThemeSemantics.onMediaShadow, fontFeatureSettings = TABULAR),
                    maxLines = 1,
                )
                Column(
                    Modifier.padding(bottom = ThemeSpec.Space.lg),
                    verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
                ) {
                    Text(
                        stringResource(
                            if (Sky.describeRes(w.code) == R.string.weather_sky_unknown) w.sky.labelRes else Sky.describeRes(w.code),
                        ),
                        fontSize = ThemeSpec.Type.meta,
                        fontFamily = ThemeSpec.Font.broadcast,
                        fontWeight = FontWeight.SemiBold,
                        color = ThemeSemantics.onMedia,
                        style = TextStyle(shadow = ThemeSemantics.onMediaShadow),
                        maxLines = 1,
                    )
                    val high = w.highC
                    val low = w.lowC
                    if (high != null && low != null) {
                        Text(
                            stringResource(R.string.home_weather_high_low, WeatherUnits.temp(high), WeatherUnits.temp(low)),
                            fontSize = ThemeSpec.Type.meta,
                            fontFamily = ThemeSpec.Font.broadcast,
                            fontWeight = FontWeight.Medium,
                            color = ThemeSemantics.onMediaMuted,
                            style = TextStyle(shadow = ThemeSemantics.onMediaShadow, fontFeatureSettings = TABULAR),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Text(
                listOfNotNull(w.localTime, w.detail?.takeIf { it.isNotBlank() }).joinToString("  ·  "),
                fontSize = ThemeSpec.Type.meta,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = FontWeight.Medium,
                color = ThemeSemantics.onMediaMuted,
                style = TextStyle(shadow = ThemeSemantics.onMediaShadow, fontFeatureSettings = TABULAR),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The cover's small tracked overline, with the theme accent as a rule instead of a decorative icon. */
@Composable
internal fun HeroOverline(text: String, color: Color = ThemeSemantics.accent) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
        Box(
            Modifier
                .width(ThemeSpec.Space.xl)
                .height(ThemeSpec.Space.hair)
                .background(color),
        )
        Text(
            text.uppercase(),
            fontSize = ThemeSpec.Type.meta,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            letterSpacing = ThemeSpec.Type.trackCaps,
            color = color,
            style = TextStyle(shadow = ThemeSemantics.onMediaShadow),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
