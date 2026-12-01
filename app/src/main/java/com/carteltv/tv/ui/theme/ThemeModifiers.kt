package com.carteltv.tv.ui.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp

/**
 * The focus executables: every ephemeral D-pad indicator and the shared surface language route
 * through these, so focus reads the same house-wide. Selection (accent) stays at call sites; it is
 * identity, not focus.
 */

/** Ring only — for sites that manage their own transform and shadow.
 *  Focused = the crisp white ring. Idle keeps whatever hairline the caller asked for. */
fun Modifier.focusRing(
    focused: Boolean,
    shape: Shape,
    idle: Color = Color.Transparent,
): Modifier =
    if (focused) {
        border(ThemeSpec.Focus.ringWidth, ThemeSpec.Focus.ring, shape)
    } else {
        border(ThemeSpec.Focus.idleWidth, idle, shape)
    }

/**
 * THE shared focus scale. One spring, one curve, house-wide.
 * Usage: `val sc = focusScaleState(focused)` then `.focusLift(sc)`. The animated value is only read
 * in the draw layer, so the spring does not recompose the tile on every frame.
 */
@Composable
fun focusScaleState(
    focused: Boolean,
    lift: Float = ThemeSpec.Focus.lift,
    pressed: Boolean = false,
): State<Float> {
    val view = androidx.compose.ui.platform.LocalView.current
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        // Skip the first pass so tiles composed already-focused stay silent; honours the system sound-effects setting.
        if (focused && settled &&
            com.carteltv.tv.data.preferences.AppPreferences.general.focusSounds
        ) {
            view.playSoundEffect(android.view.SoundEffectConstants.NAVIGATION_DOWN)
        }
        settled = true
    }
    return if (ThemeAccessibility.systemAnimationsRemoved) {
        // No spring: focus lifts land instantly instead of animating.
        remember(focused, pressed) {
            mutableStateOf(
                if (pressed) {
                    ThemeSpec.Focus.pressed
                } else if (focused) {
                    lift
                } else {
                    1f
                },
            )
        }
    } else {
        animateFloatAsState(
            targetValue =
                if (pressed) {
                    ThemeSpec.Focus.pressed
                } else if (focused) {
                    lift
                } else {
                    1f
                },
            animationSpec = ThemeSpec.Motion.focusSpring(),
            label = "focusScale",
        )
    }
}

/** Every control (button, chip, tab) wears this rounded rectangle: never a capsule. */
private val ControlShape = RoundedCornerShape(ThemeSpec.Card.cornerSm)

/** The surface every control wears: [ThemeSemantics.controlFill] over the house compact lift and the focus shadow,
 *  with the hairline only at rest. Pair its content with [ThemeSemantics.controlInk]. */
@Composable
fun Modifier.controlSurface(
    focused: Boolean,
    selected: Boolean = false,
    pressed: Boolean = false,
    rest: Color = ThemeSemantics.surfaceRest,
): Modifier {
    val fill = ThemeSemantics.controlFill(focused, selected, rest)
    // Resting and selected controls are milled from one piece: a barely lifted top face catches the
    // room light and falls into the body colour, so a chip reads as a solid object, not a flat swatch.
    val top = if (focused) fill else lerp(fill, Color.White, if (selected) 0.10f else 0.045f)
    return this
        .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed))
        .focusElevation(focused, ControlShape)
        .clip(ControlShape)
        .background(Brush.verticalGradient(listOf(top, fill)))
        .border(ThemeSpec.Focus.idleWidth, if (focused || selected) Color.Transparent else ThemeSemantics.hairline, ControlShape)
        .then(if (focused) Modifier else Modifier.specularTopEdge(alpha = 0.55f))
}

/** Applies [focusScaleState] in the draw layer; the State is read there, never in composition. */
fun Modifier.focusLift(scale: State<Float>): Modifier =
    graphicsLayer {
        val s = scale.value
        scaleX = s
        scaleY = s
    }

/** The shadow a focused [shape] casts as it lifts off its row; nothing at rest. Goes before the clip. */
fun Modifier.focusElevation(
    focused: Boolean,
    shape: Shape,
): Modifier = if (focused) shadow(ThemeSpec.Elevation.focus, shape, clip = false) else this

/**
 * THE card surface: a tuned dark at rest, lit from above — the top of the plate a step lighter than its foot,
 * with a specular seam along the top edge; on focus a lighter surface, the bright ring and the focus shadow.
 * The caller lifts it ([focusLift]). [idle] is the resting edge: the hairline, the accent for an active card, or
 * transparent for none.
 */
fun Modifier.focusSurface(
    focused: Boolean,
    shape: Shape,
    idle: Color = ThemeSemantics.hairline,
): Modifier =
    this
        .focusElevation(focused, shape)
        .clip(shape)
        .then(
            if (focused) {
                Modifier.background(ThemeSemantics.surfaceFocus)
            } else {
                Modifier.background(Brush.verticalGradient(listOf(ThemeSemantics.surfaceLit, ThemeSemantics.surfaceRest)))
            },
        ).then(
            if (focused) {
                Modifier.border(ThemeSpec.Focus.ringWidth, ThemeSpec.Focus.ring, shape)
            } else {
                Modifier.border(ThemeSpec.Focus.idleWidth, idle, shape).specularTopEdge()
            },
        )

/** The specular seam: a 1dp light line along a plate's top edge, drawn over its edge stroke so the light catches
 *  the rim. The caller's clip keeps it inside the shape; nothing on a focused surface, where the ring is the light. */
fun Modifier.specularTopEdge(): Modifier =
    specularTopEdge(alpha = 1f)

/** The same seam at a given strength, for small controls where a full-white line would read as a border. */
fun Modifier.specularTopEdge(alpha: Float): Modifier =
    drawWithContent {
        drawContent()
        val stroke = 1.dp.toPx()
        val light = ThemeSemantics.specular.copy(alpha = ThemeSemantics.specular.alpha * alpha)
        // The seam catches in the middle of the plate and lets go at both corners: a lit edge, not an outline.
        drawRect(
            Brush.horizontalGradient(
                listOf(Color.Transparent, light.copy(alpha = light.alpha * 0.34f), light, light.copy(alpha = light.alpha * 0.30f), Color.Transparent),
            ),
            topLeft = Offset(0f, 0f),
            size = Size(size.width, stroke),
        )
    }

/**
 * THE board row: a broadcast table line, not a card. At rest it is the floor under a 1 dp foot rule; focused it
 * raises to the focus surface inside the white ring; a live row carries the accent along its leading edge, the
 * mark the guide's live blocks wear. A row keeps its height in every state, so a column of scores never reflows.
 */
fun Modifier.boardRow(
    focused: Boolean,
    shape: Shape,
    live: Boolean = false,
    // The row's foot rule. Off for a cell inside a row that draws one rule across its whole width.
    foot: Boolean = true,
): Modifier =
    this
        .focusElevation(focused, shape)
        .clip(shape)
        .background(if (focused) ThemeSemantics.surfaceFocus else Color.Transparent)
        .drawBehind {
            if (live && !focused) drawRect(ThemeSemantics.accent, size = Size(2.dp.toPx(), size.height))
            if (foot) {
                val stroke = 1.dp.toPx()
                val footY = size.height - stroke / 2f
                drawLine(ThemeSemantics.hairline, Offset(0f, footY), Offset(size.width, footY), stroke)
            }
        }
        .then(if (focused) Modifier.border(ThemeSpec.Focus.ringWidth, ThemeSpec.Focus.ring, shape) else Modifier)

/** A floating pane: dialogs, sheets, the nav folder and other chrome over content. Opaque, seated on the pane
 *  shadow, with a hairline edge so it separates from a dark screen behind it. [edge] is the resting edge: the
 *  hairline, or a state colour (the PIN gate's danger) for a pane whose edge carries a state. */
fun Modifier.floatingPane(
    shape: Shape,
    fill: Color = ThemeSemantics.surfaceModal,
    edge: Color = ThemeSemantics.hairline,
): Modifier =
    this
        .shadow(ThemeSpec.Elevation.pane, shape, clip = false)
        .clip(shape)
        // A pane is a plate too: its top face takes a whisper of room light, then settles to the modal body.
        .background(Brush.verticalGradient(listOf(lerp(fill, ThemeSemantics.surfaceLit, 0.45f), fill)))
        .border(ThemeSpec.Focus.idleWidth, edge, shape)
        .specularTopEdge(alpha = 0.75f)
