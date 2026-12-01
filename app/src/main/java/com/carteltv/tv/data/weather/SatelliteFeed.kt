package com.carteltv.tv.data.weather

import java.time.Instant

/**
 * Himawari-9 cloud-top imagery through NASA's Global Imagery Browse Services: 10-minute geostationary Band 13
 * (clean infrared) tiles in the web-mercator pyramid, keyless, about 40 minutes behind the clock. It gives the radar
 * page satellite context where no radar network exists (Australia, the Pacific), and it works day and night.
 */
object SatelliteFeed {
    private const val BASE = "https://gibs.earthdata.nasa.gov/wmts/epsg3857/best"
    private const val LAYER = "Himawari_AHI_Band13_Clean_Infrared"

    /** GIBS publishes to this zoom for this layer; deeper map zooms draw the same tile scaled. */
    const val MAX_ZOOM = 6

    /** Around 40 minutes of latency; snap to the 10-minute slot that should already be there. */
    fun timeSec(nowMs: Long = System.currentTimeMillis()): Long = ((nowMs - 45 * 60_000L) / 600_000L) * 600L

    fun url(
        z: Int,
        x: Int,
        y: Int,
        timeSec: Long,
    ): String = "$BASE/$LAYER/default/${Instant.ofEpochSecond(timeSec)}/GoogleMapsCompatible_Level6/$z/$x/$y.png"
}
