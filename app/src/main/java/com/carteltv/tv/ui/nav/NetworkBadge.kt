package com.carteltv.tv.ui.nav
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.carteltv.tv.data.xtream.ChannelLogos
import com.carteltv.tv.ui.live.NameLogo
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A network's real logo from the bundled catalogue, or its name as a small badge when there is none. A bundled logo
 * keeps its own shape up to [maxWidth] (most are wide, and a square box shrinks them to a smudge), and a dark logo
 * (CBS's black eye) sits on a light plate so it reads on a dark screen.
 */
@Composable
internal fun NetworkBadge(name: String, size: Dp, maxWidth: Dp = size) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { ChannelLogos.ensureLoaded(ctx) }
    val logo = if (ChannelLogos.loaded) ChannelLogos.urlFor(name) else null
    val packedId = logo?.takeIf { it.startsWith("#") }?.drop(1)?.toIntOrNull()
    val packed by produceState<Pair<ImageBitmap, Boolean>?>(null, packedId) {
        value = packedId?.let { id ->
            withContext(Dispatchers.IO) { ChannelLogos.packed(ctx, id)?.let { it to LogoContrast.isDark(it) } }
        }
    }
    Box(Modifier.padding(start = ThemeSpec.Space.sm)) {
        val p = packed
        when {
            p != null -> {
                val (bmp, dark) = p
                val inset = 3.dp
                val inner = size - inset * 2
                val width = (inner * (bmp.width.toFloat() / bmp.height.coerceAtLeast(1))).coerceIn(inner, maxWidth - inset * 2)
                Box(
                    Modifier
                        .height(size)
                        .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                        .background(if (dark) ThemeSemantics.onMedia else ThemeSemantics.surfaceRest)
                        .padding(inset),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(bmp, contentDescription = name, contentScale = ContentScale.Fit, modifier = Modifier.width(width).height(inner))
                }
            }
            // Still decoding: hold the logo's place so the row does not jump when it lands.
            packedId != null -> Spacer(Modifier.size(size))
            logo != null -> NameLogo(name, size)
            else -> Box(
                Modifier.height(size).clip(RoundedCornerShape(ThemeSpec.Card.cornerSm)).background(ThemeSemantics.surfaceRest).padding(horizontal = ThemeSpec.Space.sm),
                contentAlignment = Alignment.Center,
            ) { Text(name, fontSize = ThemeSpec.Type.label, color = ThemeSemantics.accent, fontWeight = FontWeight.Bold, maxLines = 1) }
        }
    }
}

/** Whether a logo is mostly dark ink, judged on its visible pixels only (a transparent background does not count). */
internal object LogoContrast {
    // Black and navy ink fall below this; a red or green brand mark (ESPN, 0.17) still reads on the dark plate.
    private const val DARK = 0.16f

    fun isDark(bmp: ImageBitmap): Boolean {
        val all = IntArray(bmp.width * bmp.height)
        bmp.readPixels(all)
        // Every few pixels is plenty to tell the ink colour, and keeps the sum cheap on a large logo.
        val step = maxOf(1, all.size / 4096)
        return isDark(IntArray(all.size / step) { all[it * step] })
    }

    /** Pure form for tests: ARGB pixels, the mean luma of the mostly-opaque ones below [DARK]. */
    fun isDark(argb: IntArray): Boolean {
        var sum = 0f
        var n = 0
        for (px in argb) {
            if ((px ushr 24) < 128) continue
            val r = (px shr 16 and 0xFF) / 255f
            val g = (px shr 8 and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            sum += 0.2126f * r + 0.7152f * g + 0.0722f * b
            n++
        }
        return n > 0 && sum / n < DARK
    }
}
