package com.carteltv.tv.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.carteltv.tv.ui.hero.readArt
import com.carteltv.tv.ui.theme.ThemeAccessibility
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.luxeAccent
import java.time.LocalTime
import kotlinx.coroutines.delay

/* What the deck does by itself: it opens in order, its pictures and copy land rather than swap, it takes its
 * colour from the picked art, follows the clock and, left alone, drifts its backdrop and tours the shelf in hand. */

/** How long without a key press before the deck starts moving on its own. */
internal const val IDLE_MS = 6_000L
internal const val ROTATE_MS = 7_000L
private const val DRIFT_MS = 20_000
private const val DRIFT_ZOOM = 0.07f

/** Cards shown in one idle tour, the starting card included. */
private const val TOUR_CARDS = 6

/** The colour taken from the picked art; null where the theme's own accent stands. */
internal val LocalDeckTint = compositionLocalOf<Color?> { null }

private const val ARRIVE_MS = 750
private const val PUSH_MS = 1_600
private const val PUSH_ZOOM = 0.06f
private const val LAND_FROM = 0.25f
private val LandRise = 8.dp

/** 0 to 1, once, as the stage opens. Its parts read it through [arriving]. */
@Composable
internal fun rememberArrival(): State<Float> {
    val arrival = remember { Animatable(if (ThemeAccessibility.systemAnimationsRemoved) 1f else 0f) }
    LaunchedEffect(arrival) { arrival.animateTo(1f, tween(ARRIVE_MS, easing = LinearEasing)) }
    return arrival.asState()
}

/**
 * This part's place in the opening: it rises [from] below and fades in. [late] is how far through the opening
 * it starts, so the stage builds from the top down instead of appearing at once.
 */
internal fun Modifier.arriving(
    arrival: State<Float>,
    from: Dp,
    late: Float = 0f,
): Modifier =
    graphicsLayer {
        val t = ThemeSpec.Motion.easeEnter.transform(((arrival.value - late) / (1f - late)).coerceIn(0f, 1f))
        alpha = t
        translationY = from.toPx() * (1f - t)
        // No offscreen buffer: a focus halo drawn past this part's bounds must not be cut off while it fades.
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }

/** A picture's arrival: it starts a little close and eases back, so a change of title reads as a cut to a new shot. */
@Composable
internal fun Modifier.pushIn(): Modifier {
    val push = remember { Animatable(if (ThemeAccessibility.systemAnimationsRemoved) 0f else 1f) }
    LaunchedEffect(push) { push.animateTo(0f, tween(PUSH_MS, easing = ThemeSpec.Motion.easeEnter)) }
    return graphicsLayer {
        val zoom = 1f + PUSH_ZOOM * push.value
        scaleX = zoom
        scaleY = zoom
    }
}

/** Copy that follows the picked card lands each time [key] changes: a short rise out of a dimmer state. */
@Composable
internal fun Modifier.landing(key: Any?): Modifier {
    // Made at the new key's first frame, so the new words are never shown at rest and then dropped.
    val land = remember(key) { Animatable(if (ThemeAccessibility.systemAnimationsRemoved) 1f else 0f) }
    LaunchedEffect(land) { land.animateTo(1f, tween(ThemeSpec.Motion.DUR_SLOW, easing = ThemeSpec.Motion.easeEnter)) }
    return graphicsLayer {
        alpha = LAND_FROM + (1f - LAND_FROM) * land.value
        translationY = LandRise.toPx() * (1f - land.value)
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

/** A backdrop's slow push in while [drifting]: out once and held, back quickly when a key is pressed. */
@Composable
internal fun Modifier.idleDrift(drifting: Boolean): Modifier {
    val drift = remember { Animatable(0f) }
    LaunchedEffect(drifting) {
        val out = tween<Float>(DRIFT_MS, easing = LinearEasing)
        drift.animateTo(if (drifting) 1f else 0f, if (drifting) out else tween(ThemeSpec.Motion.DUR_SLOW))
    }
    return graphicsLayer {
        val zoom = 1f + DRIFT_ZOOM * drift.value
        scaleX = zoom
        scaleY = zoom
    }
}

/**
 * The keys one idle tour visits after [from]: the cards that follow it, then [from] again, so the shelf is
 * left where the viewer put it. A tour runs once.
 */
internal fun tourKeys(
    keys: List<String>,
    from: String,
): List<String> {
    if (keys.size < 2) return emptyList()
    val start = keys.indexOf(from).coerceAtLeast(0)
    return (1 until minOf(keys.size, TOUR_CARDS)).map { keys[(start + it) % keys.size] } + keys[start]
}

/** The glow for a card: its own colour when it has one, else the colour read from its art. */
@Composable
internal fun rememberDeckTint(
    own: Color?,
    art: String?,
): State<Color> {
    val context = LocalContext.current
    val read by produceState<Color?>(null, art, own) {
        value = null
        if (own == null && !art.isNullOrBlank()) {
            // Held until the viewer settles, so turning a rail does not decode every card it passes.
            delay(350)
            value = readArt(context, art)?.tint
        }
    }
    val source = own ?: read
    val target = source?.let(::luxeAccent) ?: ThemeSemantics.accent
    return animateColorAsState(target, tween(ThemeSpec.Motion.DUR_SLOW), label = "deckTint")
}

/** The light the hour casts over the artwork: warm early and late in the day, dimmer overnight. */
internal fun dayCast(hour: Int): Color =
    when (hour) {
        in 5..10 -> Color(0x14FFD9A0)
        in 11..16 -> Color.Transparent
        in 17..22 -> Color(0x17FF7A3C)
        else -> Color(0x40000A2C)
    }

@Composable
internal fun rememberDayCast(): State<Color> {
    val hour by produceState(LocalTime.now().hour) {
        while (true) {
            delay(60_000)
            value = LocalTime.now().hour
        }
    }
    return animateColorAsState(dayCast(hour), tween(ThemeSpec.Motion.DUR_SLOW), label = "dayCast")
}
