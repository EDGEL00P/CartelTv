package com.carteltv.tv.ui.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.carteltv.tv.ui.theme.luxeAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * The picture's own light. While [active], the playing frame is read a few times a second at thumbnail
 * size and reduced to the colour leading the scene, so the deck's shadow carries the tint of what is on
 * screen the way a room picks up a television's glow.
 *
 * It reads the frame with [PixelCopy], which works on the `SurfaceView` that no blur can capture. A
 * protected (DRM) or tunnelled surface answers with no data; the light then rests at [Color.Transparent]
 * and the player is lit in the preset's colour.
 */
@Composable
private fun rememberFrameAmbient(
    source: () -> SurfaceView?,
    active: Boolean,
): State<Color> {
    val lead = remember { mutableStateOf(Color.Transparent) }
    LaunchedEffect(source, active) {
        if (!active) return@LaunchedEffect
        // A copy that is cancelled mid-flight still writes into its bitmap, so each run owns its own and
        // leaves it to the collector rather than recycling it under a pending copy.
        val frame = Bitmap.createBitmap(SAMPLE_W, SAMPLE_H, Bitmap.Config.ARGB_8888)
        while (isActive) {
            val view = source()
            if (view != null && copyFrame(view, frame)) {
                lead.value = withContext(Dispatchers.Default) { leadColour(frame) } ?: Color.Transparent
            }
            delay(SAMPLE_EVERY_MS)
        }
    }
    return animateColorAsState(lead.value, tween(AMBIENT_FADE_MS), label = "frameAmbient")
}

/**
 * A player's floor: the box its picture and every layer over it stand in. The layers are lit by the picture
 * through [LocalPlayerLight], which is read from [source] while [lit] says a layer is up to show it.
 */
@Composable
internal fun PlayerFloor(
    source: () -> SurfaceView?,
    lit: Boolean,
    modifier: Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val light = rememberFrameAmbient(source, lit)
    CompositionLocalProvider(LocalPlayerLight provides light) { Box(modifier, content = content) }
}

private suspend fun copyFrame(
    view: SurfaceView,
    into: Bitmap,
): Boolean {
    val surface = view.holder.surface
    if (surface == null || !surface.isValid || view.width == 0 || view.height == 0) return false
    return suspendCancellableCoroutine { done ->
        runCatching {
            PixelCopy.request(view, into, { result -> if (done.isActive) done.resume(result == PixelCopy.SUCCESS) }, mainHandler)
        }.onFailure { if (done.isActive) done.resume(false) }
    }
}

/**
 * The colour that leads a frame: pixels count by how colourful and how lit they are, so a grey sky or a
 * black bar does not wash the answer out. A frame with no real colour (black, grey, a protected surface)
 * has no lead. The answer is one of the app's own tones, so a dark scene and a bright one glow alike.
 */
internal fun leadColour(frame: Bitmap): Color? {
    var r = 0.0
    var g = 0.0
    var b = 0.0
    var weight = 0.0
    val hsv = FloatArray(3)
    for (y in 0 until frame.height) {
        for (x in 0 until frame.width) {
            val p = frame.getPixel(x, y)
            android.graphics.Color.colorToHSV(p, hsv)
            val w = (hsv[1] * hsv[2]).toDouble().let { it * it }
            r += ((p shr 16) and 0xFF) * w
            g += ((p shr 8) and 0xFF) * w
            b += (p and 0xFF) * w
            weight += w
        }
    }
    if (weight / (frame.width * frame.height) < MIN_COLOURFULNESS) return null
    return luxeAccent(Color((r / weight).toInt(), (g / weight).toInt(), (b / weight).toInt()))
}

private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

private const val SAMPLE_W = 32
private const val SAMPLE_H = 18
private const val SAMPLE_EVERY_MS = 1_200L
private const val AMBIENT_FADE_MS = 900

/** Mean squared saturation x value under which a frame counts as colourless. */
private const val MIN_COLOURFULNESS = 0.004
