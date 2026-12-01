package com.carteltv.tv.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusElevation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * One light for a row of keys. Instead of each key lighting itself, a single capsule travels to whichever
 * key holds focus and fades when focus leaves the row, so moving along the transport reads as one motion
 * rather than a light switching off here and on there.
 */
@Stable
internal class FocusGlide {
    private var host: LayoutCoordinates? = null
    private var ownerCoords: LayoutCoordinates? = null

    /** The key that holds the light, or null when focus is elsewhere. */
    var owner: Any? by mutableStateOf(null)
        private set

    /** The owner's bounds in the host's space. */
    var bounds: Rect by mutableStateOf(Rect.Zero)
        private set

    fun attachHost(coords: LayoutCoordinates) {
        host = coords
        measure()
    }

    fun claim(
        key: Any,
        coords: LayoutCoordinates,
    ) {
        ownerCoords = coords
        owner = key
        measure()
    }

    fun release(key: Any) {
        if (owner === key) {
            owner = null
            ownerCoords = null
        }
    }

    private fun measure() {
        val h = host ?: return
        val c = ownerCoords ?: return
        if (h.isAttached && c.isAttached) bounds = h.localBoundingBoxOf(c, clipBounds = false)
    }
}

/** Marks a key as a place the [glide] light can rest; it takes the light while [focused]. */
@Composable
internal fun Modifier.glideTarget(
    glide: FocusGlide?,
    focused: Boolean,
): Modifier {
    if (glide == null) return this
    val key = remember { Any() }
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val isFocused by rememberUpdatedState(focused)
    LaunchedEffect(glide, focused) {
        if (focused) coords[0]?.let { glide.claim(key, it) } else glide.release(key)
    }
    DisposableEffect(glide) { onDispose { glide.release(key) } }
    return onGloballyPositioned {
        coords[0] = it
        if (isFocused) glide.claim(key, it)
    }
}

/** The host side of a [FocusGlide]: keys' bounds are measured against the box this modifier is on. */
internal fun Modifier.glideHost(glide: FocusGlide): Modifier = onGloballyPositioned { glide.attachHost(it) }

/**
 * The travelling light itself, drawn behind the keys: a solid key in [PlayerKeyShape] with the focus shadow. It springs to
 * the new key with a little give, appears in place (it never flies in from a corner) and fades out when
 * focus leaves the row.
 */
@Composable
internal fun BoxScope.GlideLight(glide: FocusGlide) {
    val shown = glide.owner != null
    val target = glide.bounds
    val alpha = animateFloatAsState(if (shown) 1f else 0f, ThemeSpec.Motion.tweenMid(), label = "glideAlpha")
    val left = remember { Animatable(0f) }
    val top = remember { Animatable(0f) }
    val width = remember { Animatable(0f) }
    val height = remember { Animatable(0f) }
    val placed = remember { booleanArrayOf(false) }
    LaunchedEffect(target, shown) {
        if (!shown) {
            placed[0] = false
            return@LaunchedEffect
        }
        if (target.width <= 0f) return@LaunchedEffect
        if (!placed[0]) {
            left.snapTo(target.left)
            top.snapTo(target.top)
            width.snapTo(target.width)
            height.snapTo(target.height)
            placed[0] = true
        } else {
            val travel = spring<Float>(dampingRatio = 0.82f, stiffness = 520f)
            coroutineScope {
                launch { left.animateTo(target.left, travel) }
                launch { top.animateTo(target.top, travel) }
                launch { width.animateTo(target.width, travel) }
                launch { height.animateTo(target.height, travel) }
            }
        }
    }
    // Always composed: the fade and the spring are read in the draw and layout phases, so moving the
    // light never recomposes this node.
    Box(
        Modifier
            .offset { IntOffset(left.value.roundToInt(), top.value.roundToInt()) }
            .layout { measurable, _ ->
                val w = width.value.roundToInt()
                val h = height.value.roundToInt()
                val placeable = measurable.measure(Constraints.fixed(w, h))
                layout(w, h) { placeable.place(0, 0) }
            }.graphicsLayer { this.alpha = alpha.value }
            .focusElevation(true, PlayerKeyShape)
            .background(PlayerChrome.focusFill, PlayerKeyShape),
    )
}

/**
 * A deck section's entrance: it rises a little and fades in, [step] beats after the deck starts to show,
 * so the heading, the timeline and the keys arrive in order instead of as one slab.
 */
@Composable
internal fun Modifier.deckRise(step: Int): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(step * DECK_RISE_STAGGER_MS)
        progress.animateTo(1f, tween(ThemeSpec.Motion.DUR_SLOW, easing = ThemeSpec.Motion.easeEnter))
    }
    return graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 18.dp.toPx()
    }
}

private const val DECK_RISE_STAGGER_MS = 55L
