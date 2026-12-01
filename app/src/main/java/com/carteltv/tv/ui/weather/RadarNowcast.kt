package com.carteltv.tv.ui.weather

import androidx.compose.ui.graphics.asAndroidBitmap
import com.carteltv.tv.data.weather.RadarFeed
import com.carteltv.tv.data.weather.TileCache
import kotlin.math.max
import kotlin.math.min

/** Echo motion between two radar frames, as a fraction of a tile per frame interval (independent of zoom). */
data class RadarMotion(
    val dx: Float,
    val dy: Float,
) {
    fun at(step: Int): Pair<Float, Float> = (dx * step) to (dy * step)
}

/**
 * One-vector advection nowcast: block-matches the two newest frames over the tile holding the place and keeps the
 * shift with the smallest squared error, the tracking half of the rainymotion / pySTEPS class of radar extrapolation
 * models. It is what gives a provider without a server-side nowcast (RainViewer) a 0–60 minute forecast, and a
 * second, purely observational opinion where one exists.
 */
object RadarNowcast {
    /** 10-minute steps to extrapolate; RainViewer's frames are ten minutes apart. */
    const val STEPS = 6

    private const val SAMPLE = 4
    private const val SEARCH_PX = 24
    private const val MIN_MEAN_ECHO = 0.4

    suspend fun motion(
        m: RadarFeed.Manifest,
        z: Int,
        lat: Double,
        lon: Double,
    ): RadarMotion? {
        val frames = m.frames
        if (frames.size < 2) return null
        val n = 1 shl z
        val tx = ((worldX(lon, z).toInt() % n) + n) % n
        val ty = worldY(lat, z).toInt().coerceIn(0, n - 1)
        val older = TileCache.load(RadarFeed.radarUrl(m, frames[frames.lastIndex - 1], z, tx, ty)) ?: return null
        val newer = TileCache.load(RadarFeed.radarUrl(m, frames.last(), z, tx, ty)) ?: return null
        val a = grid(older.asAndroidBitmap(), m.provider) ?: return null
        val b = grid(newer.asAndroidBitmap(), m.provider) ?: return null
        if (a.size != b.size) return null

        val size = a.size
        val reach = SEARCH_PX / SAMPLE
        var bestDx = 0
        var bestDy = 0
        var bestErr = Double.MAX_VALUE
        for (dy in -reach..reach) {
            for (dx in -reach..reach) {
                var err = 0.0
                var signal = 0.0
                var count = 0
                for (y in max(0, -dy) until min(size, size - dy)) {
                    for (x in max(0, -dx) until min(size, size - dx)) {
                        val p = a.cells[(y + dy) * size + (x + dx)]
                        val q = b.cells[y * size + x]
                        val d = p - q
                        err += d * d
                        signal += p + q
                        count++
                    }
                }
                if (count == 0) continue
                // A shift that only overlaps empty sky proves nothing: the echo has to be there for the match to mean.
                if (signal / count < MIN_MEAN_ECHO) continue
                val e = err / count
                if (e < bestErr) {
                    bestErr = e
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        if (bestErr == Double.MAX_VALUE) return null
        val w = newer.width.toFloat()
        val hgt = newer.height.toFloat()
        return RadarMotion(bestDx * SAMPLE / w, bestDy * SAMPLE / hgt)
    }

    private class Grid(
        val size: Int,
        val cells: FloatArray,
    )

    /** Echo level per sampled pixel (0..10), 0 where the tile is transparent. */
    private fun grid(
        bmp: android.graphics.Bitmap,
        provider: RadarFeed.Provider,
    ): Grid? {
        if (bmp.width < SAMPLE * 4 || bmp.height < SAMPLE * 4) return null
        val size = min(bmp.width, bmp.height) / SAMPLE
        val cells = FloatArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                cells[y * size + x] = RadarFeed.level(bmp.getPixel(x * SAMPLE, y * SAMPLE), provider).toFloat()
            }
        }
        return Grid(size, cells)
    }
}
