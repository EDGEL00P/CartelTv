package com.carteltv.tv.ui.weather

import androidx.compose.ui.graphics.asAndroidBitmap
import com.carteltv.tv.data.weather.RadarFeed
import com.carteltv.tv.data.weather.StormMath
import com.carteltv.tv.data.weather.TileCache
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt

/** One reflectivity core found on the newest radar frame, with where it sits and how strong it is. */
data class RadarCell(
    val lat: Double,
    val lon: Double,
    val level: Int,
)

/**
 * Storm cells as the radar draws them: connected cores above [THRESHOLD] on the newest frame, with the advected motion
 * from [RadarNowcast] and a closing ETA for the nearest core. It is the identification half of a SCIT-style tracker and
 * needs no lightning feed, so it also works where the strikes are not watched.
 */
data class RadarCells(
    val count: Int,
    val strongestLevel: Int,
    val speedKmh: Double?,
    val bearing: Int?,
    val etaMin: Int?,
) {
    companion object {
        private const val THRESHOLD = 4
        private const val GRID = 64
        private const val MIN_CELLS = 3
        private const val FRAME_HOURS = 600.0 / 3_600.0
        private const val EARTH_KM = 40_075.0167

        suspend fun analyse(
            state: RadarState,
            lat: Double,
            lon: Double,
        ): RadarCells? {
            val m = state.manifest ?: return null
            if (m.frames.isEmpty()) return null
            val z = state.zoom.coerceAtMost(m.provider.maxZoom)
            val tiles = 1 shl z
            val wx = worldX(lon, z)
            val wy = worldY(lat, z)
            val wx0 = floor(wx)
            val wy0 = floor(wy)
            val tx = ((wx.toInt() % tiles) + tiles) % tiles
            val ty = wy.toInt().coerceIn(0, tiles - 1)
            val bmp = TileCache.load(RadarFeed.radarUrl(m, m.frames.last(), z, tx, ty))?.asAndroidBitmap() ?: return null
            if (bmp.width < GRID || bmp.height < GRID) return null

            val stepX = bmp.width / GRID
            val stepY = bmp.height / GRID
            val level =
                IntArray(GRID * GRID) { i ->
                    RadarFeed.level(bmp.getPixel((i % GRID) * stepX, (i / GRID) * stepY), m.provider)
                }

            // 4-neighbour flood fill over the wet cells, collecting each core's centroid, peak and size.
            val seen = BooleanArray(level.size)
            val cells = ArrayList<RadarCell>()
            val tileKm = EARTH_KM * cos(Math.toRadians(lat)) / tiles
            for (start in level.indices) {
                if (seen[start] || level[start] < THRESHOLD) continue
                var count = 0
                var peak = 0
                var sumX = 0.0
                var sumY = 0.0
                val stack = ArrayDeque<Int>()
                stack.addLast(start)
                seen[start] = true
                while (stack.isNotEmpty()) {
                    val i = stack.removeLast()
                    val x = i % GRID
                    val y = i / GRID
                    count++
                    peak = maxOf(peak, level[i])
                    sumX += x
                    sumY += y

                    fun push(
                        nx: Int,
                        ny: Int,
                    ) {
                        if (nx !in 0 until GRID || ny !in 0 until GRID) return
                        val j = ny * GRID + nx
                        if (!seen[j] && level[j] >= THRESHOLD) {
                            seen[j] = true
                            stack.addLast(j)
                        }
                    }
                    push(x + 1, y)
                    push(x - 1, y)
                    push(x, y + 1)
                    push(x, y - 1)
                }
                if (count < MIN_CELLS) continue
                val cx = (sumX / count + 0.5) / GRID
                val cy = (sumY / count + 0.5) / GRID
                cells += RadarCell(latOf(wy0 + cy, z), lonOf(wx0 + cx, z), peak)
            }
            if (cells.isEmpty()) return RadarCells(0, 0, null, null, null)

            // Motion is the same advected vector the loop uses, converted from tiles per frame to km/h.
            val motion = state.nowcast
            val speed = motion?.let { Math.hypot(it.dx.toDouble(), it.dy.toDouble()) * tileKm / FRAME_HOURS }
            val bearing = motion?.let { (Math.toDegrees(Math.atan2(it.dx.toDouble(), -it.dy.toDouble())) + 360) % 360 }

            // ETA only where the cells are actually closing on the place: bearing agreement within 45 degrees.
            val nearest = cells.minByOrNull { StormMath.km(lat, lon, it.lat, it.lon) }
            val eta =
                if (nearest != null && speed != null && bearing != null && speed > 1.0) {
                    val away = StormMath.bearing(nearest.lat, nearest.lon, lat, lon)
                    if (Math.abs(((away - bearing + 540) % 360) - 180) <= 45) {
                        (StormMath.km(nearest.lat, nearest.lon, lat, lon) / speed * 60).roundToInt().takeIf { it in 1..180 }
                    } else {
                        null
                    }
                } else {
                    null
                }
            return RadarCells(
                count = cells.size,
                strongestLevel = cells.maxOf { it.level },
                speedKmh = speed,
                bearing = bearing?.roundToInt(),
                etaMin = eta,
            )
        }
    }
}
