package com.carteltv.tv.ui.hero

import android.content.Context
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import com.carteltv.tv.core.suspendRunCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/** What one piece of art turns out to be once read: its shape, and the colour that leads it. */
internal data class ArtRead(
    val aspect: Float,
    val tint: Color,
) {
    /** Taller than a frame: a poster, which stands whole rather than fills. */
    val poster: Boolean get() = aspect < POSTER_ASPECT
}

/** Below this width-to-height ratio, art is a poster rather than a frame. */
private const val POSTER_ASPECT = 1.3f

/** Art is read at this many pixels on its long side: enough to tell its shape and take its leading colour. */
private const val ART_READ_PX = 24

/** Each read, by URL: a slide that comes back round is not decoded again. */
private val reads = ConcurrentHashMap<String, ArtRead>()

/**
 * Reads [url] small: once for its shape, once for the colour of its left quarter, which is the part of the band
 * the navigation bar sits over. Null when there is nothing to read, so the caller falls back on its own ground.
 */
internal suspend fun readArt(
    ctx: Context,
    url: String,
): ArtRead? {
    reads[url]?.let { return it }
    val read =
        withContext(Dispatchers.IO) {
            // Hardware bitmaps answer no pixel questions, so this one is asked for in software.
            val request =
                ImageRequest
                    .Builder(ctx)
                    .data(url)
                    .size(ART_READ_PX)
                    .allowHardware(false)
                    .build()
            val bitmap =
                (suspendRunCatching { SingletonImageLoader.get(ctx).execute(request) }.getOrNull() as? SuccessResult)
                    ?.image
                    ?.let { (it as? BitmapImage)?.bitmap }
            if (bitmap == null || bitmap.width < 2 || bitmap.height < 2) {
                null
            } else {
                var red = 0
                var green = 0
                var blue = 0
                var count = 0
                for (x in 0 until max(1, bitmap.width / 4)) {
                    for (y in 0 until bitmap.height) {
                        val p = bitmap.getPixel(x, y)
                        red += (p shr 16) and 0xFF
                        green += (p shr 8) and 0xFF
                        blue += p and 0xFF
                        count++
                    }
                }
                ArtRead(bitmap.width / bitmap.height.toFloat(), Color(red / count, green / count, blue / count))
            }
        }
    read?.let { reads[url] = it }
    return read
}
