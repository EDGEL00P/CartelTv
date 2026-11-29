package com.carteltv.tv.ui.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.carteltv.tv.R
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.cornerOf
import com.carteltv.tv.ui.theme.glassFill
import com.carteltv.tv.ui.theme.halo

/**
 * The picture is the content, so the player stays dark and spare. Its smoked surfaces inherit the selected
 * broadcast ground instead of a fixed black, while light ink and the picture's own colour carry focus.
 */
internal object PlayerChrome {
    val floor: Color get() = ThemeSemantics.stage
    val ink: Color get() = ThemeSemantics.textPrimary
    val inkMuted: Color get() = lerp(ink, ThemeSemantics.textSecondary, 0.6f)
    val inkDim: Color get() = ThemeSemantics.textTertiary
    val track: Color get() = ink.copy(alpha = 0.20f)
    val buffered: Color get() = ink.copy(alpha = 0.38f)
    val scrimTop: Color get() = ThemeSemantics.stage.copy(alpha = 0.55f)
    val scrimBottom: Color get() = ThemeSemantics.stage.copy(alpha = 0.90f)
    val chip: Color get() = ThemeSemantics.mediaInk.copy(alpha = 0.42f)
    val hairline: Color get() = ink.copy(alpha = 0.14f)

    /** Smoked glass in the preset's own ground: the tint a pane carries over the frame (the player never backdrop-blurs). */
    val glassTop: Color get() = ThemeSemantics.mediaInk.copy(alpha = 0.50f)
    val glassHeavyTop: Color get() = ThemeSemantics.mediaInk.copy(alpha = 0.60f)
    val glassHeavyBottom: Color get() = ThemeSemantics.stage.copy(alpha = 0.72f)

    /** Specular rim along a pane's top edge, fading toward the bottom. */
    val rim: Color get() = ink.copy(alpha = 0.20f)
    val rimSoft: Color get() = ink.copy(alpha = 0.07f)

    /** Quiet wells for controls that need a resting shape; the focused control is a solid light capsule. */
    val well: Color get() = ink.copy(alpha = 0.08f)
    val wellStrong: Color get() = ink.copy(alpha = 0.16f)
    val focusFill: Color get() = ThemeSemantics.textEmphatic
    val onFocusFill: Color get() = ThemeSemantics.stage

    /** Lifts text off a bright frame where it sits on the picture without a pane behind it. */
    val textLift = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), blurRadius = 10f)
}

/** Clocks, channel numbers and durations: the broadcast face with tabular figures, so they hold their width as they tick. */
internal val PlayerTabular: TextStyle get() = TextStyle(fontFamily = ThemeSpec.Font.broadcast, fontFeatureSettings = TABULAR)

/**
 * A floating smoked pane: translucent tint and a rim of light along the top edge.
 *
 * Player glass never backdrop-blurs. It floats over a Media3 `PlayerView`, which renders into a
 * `SurfaceView` — a separate hardware surface Haze cannot capture (see PlayerScreen's glassState).
 * A blur source that goes stale the instant playback buffers makes the chip strobe between the live
 * capture and its fallback tint, so the player uses the smoked-tint path everywhere.
 */
@Composable
internal fun Modifier.playerGlass(
    shape: Shape,
    heavy: Boolean = false,
): Modifier =
    this
        .clip(shape)
        .glassFill(if (heavy) PlayerChrome.glassHeavyTop else PlayerChrome.glassTop, blur = false)
        .border(1.dp, Brush.verticalGradient(listOf(PlayerChrome.rim, PlayerChrome.rimSoft, Color.Transparent)), shape)
        .drawWithContent {
            drawContent()
            drawRect(
                Brush.verticalGradient(listOf(PlayerChrome.rimSoft, Color.Transparent), startY = 0f, endY = 44f),
                size = Size(size.width, 44f),
            )
        }

/**
 * The deck: a bottom sheet, not a card. It has no shadow, no outline and no corner; its scrim eases in
 * from the picture so the frame keeps showing through the top of the controls.
 */
@Composable
internal fun Modifier.playerDeck(): Modifier =
    this
        .background(
            Brush.verticalGradient(
                colorStops =
                    arrayOf(
                        0f to Color.Transparent,
                        0.22f to PlayerChrome.floor.copy(alpha = 0.34f),
                        0.55f to PlayerChrome.floor.copy(alpha = 0.72f),
                        1f to PlayerChrome.floor.copy(alpha = 0.92f),
                    ),
            ),
        )

/**
 * The picture's own colour, read and provided by [PlayerFloor]. It is transparent while the picture cannot be
 * read or has no colour to give.
 */
internal val LocalPlayerLight = compositionLocalOf<State<Color>?> { null }

/**
 * The colour the player is lit in: the picture's where it has one, else the preset's. The deck's cards glow in the
 * colour of the art in hand; here the art is what is playing. Call the answer while drawing, so a new sample
 * repaints without recomposing anything over the video.
 */
@Composable
internal fun playerLight(): () -> Color {
    val picture = LocalPlayerLight.current
    val preset = ThemeSemantics.accent
    return { picture?.value?.compositeOver(preset) ?: preset }
}

/** A run of progress, filled in the colour the player is lit in. */
@Composable
internal fun Modifier.playerLit(): Modifier {
    val light = playerLight()
    return drawBehind { drawRect(light()) }
}

/** Focus is light, not an outline: the bloom a focused card carries on the deck, round the lit control. */
@Composable
internal fun Modifier.playerHalo(
    focused: Boolean,
    shape: Shape,
): Modifier {
    val light = playerLight()
    return if (focused) drawBehind { halo(light(), cornerOf(shape)) } else this
}

/**
 * A player key: a bare glyph at rest, a lit capsule with a halo on focus. [active] (its panel is open,
 * its mode is on) gives it a quiet well and a small accent pip under the glyph.
 */
@Composable
internal fun Modifier.playerKey(
    focused: Boolean,
    active: Boolean,
    shape: Shape,
): Modifier {
    val pip = ThemeSemantics.accent
    return this
        .playerHalo(focused, shape)
        .clip(shape)
        .background(
            when {
                focused -> PlayerChrome.focusFill
                active -> PlayerChrome.wellStrong
                else -> Color.Transparent
            },
        ).drawWithContent {
            drawContent()
            if (active && !focused) {
                drawCircle(pip, radius = 2.dp.toPx(), center = Offset(size.width / 2f, size.height - 5.dp.toPx()))
            }
        }
}

/** A small control well: a quiet tint at rest, the solid light capsule with a halo on focus. */
@Composable
internal fun Modifier.playerWell(
    focused: Boolean,
    shape: Shape,
): Modifier =
    this
        .playerHalo(focused, shape)
        .clip(shape)
        .background(if (focused) PlayerChrome.focusFill else PlayerChrome.well, shape)

/** A softly pulsing live dot: the only ambient motion on the deck. */
@Composable
internal fun LiveDot(
    modifier: Modifier = Modifier,
    color: Color = PlayerChrome.ink,
) {
    val pulse =
        rememberInfiniteTransition(label = "liveDot").animateFloat(
            initialValue = 0.40f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1_100, easing = LinearEasing), RepeatMode.Reverse),
            label = "liveDotPulse",
        )
    Box(modifier.size(6.dp).clip(CircleShape).drawBehind { drawRect(color.copy(alpha = pulse.value)) })
}

/** "1h 51m left", "42m left", "Under a minute left". */
@androidx.compose.runtime.Composable
internal fun timeLeftLabel(remainingMs: Long): String {
    val totalMinutes = (remainingMs.coerceAtLeast(0L) + 59_999L) / 60_000L
    return when {
        remainingMs <= 0L -> stringResource(R.string.player_finished)
        totalMinutes <= 1L -> stringResource(R.string.player_under_a_minute_left)
        totalMinutes < 60L -> stringResource(R.string.player_m_left, totalMinutes)
        else -> stringResource(R.string.player_h_m_left, totalMinutes / 60, totalMinutes % 60)
    }
}
