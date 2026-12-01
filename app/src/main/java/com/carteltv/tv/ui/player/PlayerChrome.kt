package com.carteltv.tv.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.carteltv.tv.R
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusElevation

/**
 * The picture is the content, so the player stays dark and spare. Its panes are solid sheets in the selected
 * broadcast ground instead of a fixed black, while light ink and the picture's own colour carry focus.
 */
internal object PlayerChrome {
    val floor: Color get() = ThemeSemantics.stage
    val ink: Color get() = ThemeSemantics.textPrimary
    val inkMuted: Color get() = lerp(ink, ThemeSemantics.textSecondary, 0.6f)
    val inkDim: Color get() = ThemeSemantics.textTertiary
    val track: Color get() = ink.copy(alpha = 0.20f)
    val buffered: Color get() = ink.copy(alpha = 0.38f)
    val scrimTop: Color get() = ThemeSemantics.stage.copy(alpha = 0.74f)
    val scrimBottom: Color get() = ThemeSemantics.stage.copy(alpha = 0.90f)
    val hairline: Color get() = ink.copy(alpha = 0.14f)

    /** A solid sheet for panes, cards and notes over bare video: it reads on any frame. */
    val sheet: Color get() = ThemeSemantics.mediaInk.copy(alpha = 0.94f)

    /** Quiet wells for placeholders and the YouTube rows; player controls are clear until focused. */
    val well: Color get() = ink.copy(alpha = 0.08f)
    val wellStrong: Color get() = ink.copy(alpha = 0.16f)
    val focusFill: Color get() = ThemeSemantics.textEmphatic
    val onFocusFill: Color get() = ThemeSemantics.stage

    /** Lifts text off a bright frame where it sits on the picture without a pane behind it. */
    val textLift = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), blurRadius = 10f)
}

/** Clocks, channel numbers and durations: the broadcast face with tabular figures, so they hold their width as they tick. */
internal val PlayerTabular: TextStyle get() = TextStyle(fontFamily = ThemeSpec.Font.broadcast, fontFeatureSettings = TABULAR)

/** A pane floating over the picture: the solid [PlayerChrome.sheet] seated on the pane shadow, with a hairline
 *  edge, so it reads on any frame. */
internal fun Modifier.playerPane(shape: Shape): Modifier =
    this
        .shadow(ThemeSpec.Elevation.pane, shape, clip = false)
        .clip(shape)
        .background(PlayerChrome.sheet)
        .border(ThemeSpec.Focus.idleWidth, PlayerChrome.hairline, shape)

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

/** The transport's keys, its play button and the light that travels between them share one shape. */
internal val PlayerKeyShape = RoundedCornerShape(ThemeSpec.Card.cornerSm)

/**
 * A player control: clear at rest, so the picture shows round it, and the solid light fill on its focus shadow when
 * focused. [active] (its panel is open, its mode is on) underlines it in the accent.
 */
@Composable
internal fun Modifier.playerKey(
    focused: Boolean,
    active: Boolean,
    shape: Shape,
): Modifier {
    val accent = ThemeSemantics.accent
    return this
        .focusElevation(focused, shape)
        .clip(shape)
        .background(if (focused) PlayerChrome.focusFill else Color.Transparent)
        .drawWithContent {
            drawContent()
            if (active && !focused) {
                val inset = ThemeSpec.Space.lg.toPx()
                val bar = Size(size.width - 2 * inset, ThemeSpec.Focus.ringWidth.toPx())
                drawRect(accent, topLeft = Offset(inset, size.height - bar.height - ThemeSpec.Space.xs.toPx()), size = bar)
            }
        }
}

/** A live marker: a solid dot in the live colour. No animation — the colour carries the state. */
@Composable
internal fun LiveDot(
    modifier: Modifier = Modifier,
    color: Color = PlayerChrome.ink,
) {
    Box(
        modifier
            .size(6.dp)
            .clip(CircleShape)
            .background(color),
    )
}

/** "1h 51m left", "42m left", "Under a minute left". */
@Composable
internal fun timeLeftLabel(remainingMs: Long): String {
    val totalMinutes = (remainingMs.coerceAtLeast(0L) + 59_999L) / 60_000L
    return when {
        remainingMs <= 0L -> stringResource(R.string.player_finished)
        totalMinutes <= 1L -> stringResource(R.string.player_under_a_minute_left)
        totalMinutes < 60L -> stringResource(R.string.player_m_left, totalMinutes)
        else -> stringResource(R.string.player_h_m_left, totalMinutes / 60, totalMinutes % 60)
    }
}
