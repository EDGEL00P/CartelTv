package com.carteltv.tv.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.carteltv.tv.data.weather.Sky

/** Weather data inks. They colour readings and skies, not chrome, so they stay the same under every broadcast preset. */
object WeatherInks {
    /** Rain is always this blue. The theme's `info` is a graphite meant for panels and disappears on a sky. */
    val rain = Color(0xFF64B5FF)
    val sun = Color(0xFFFFC85A)
    val moon = Color(0xFFBFD4FF)
    val star = Color(0xFFFFFFFF)
    val lightning = Color(0x8CCFD8FF)
    val overcastGlow = Color(0x1FDDE6F2)
    val nightCloud = Color(0x66465272)
    val nightSkyTop = Color(0xFF0B1238)
    val nightSkyBottom = Color(0xFF02040C)

    private val mint = Color(0xFF63E6BE)
    private val yellow = Color(0xFFFFD60A)
    private val orange = Color(0xFFFF9F0A)
    private val red = Color(0xFFFF453A)

    /** Cold to hot, in °C: the ramp the day bars are coloured with. */
    private val tempRamp =
        listOf(
            -10.0 to Color(0xFF7A86FF),
            0.0 to Color(0xFF5AC8FA),
            10.0 to mint,
            20.0 to yellow,
            28.0 to orange,
            36.0 to red,
        )

    fun temperature(celsius: Double): Color {
        if (celsius <= tempRamp.first().first) return tempRamp.first().second
        val hi = tempRamp.indexOfFirst { it.first >= celsius }
        if (hi < 0) return tempRamp.last().second
        val (c0, k0) = tempRamp[hi - 1]
        val (c1, k1) = tempRamp[hi]
        return lerp(k0, k1, ((celsius - c0) / (c1 - c0)).toFloat())
    }

    /** WHO UV bands: low, moderate, high, very high, extreme. */
    fun uv(index: Double): Color =
        when {
            index < 3 -> mint
            index < 6 -> yellow
            index < 8 -> orange
            index < 11 -> red
            else -> Color(0xFFF2F7FF) // WHO violet, worn as white
        }

    /** Top and bottom of the daytime sky under [sky]. */
    fun daySky(sky: Sky): Pair<Color, Color> =
        when (sky) {
            Sky.CLEAR -> Color(0xFF2F7DE1) to Color(0xFF0D2E63)
            Sky.PARTLY -> Color(0xFF3A80D8) to Color(0xFF123566)
            Sky.CLOUDY -> Color(0xFF5F6E84) to Color(0xFF242C3A)
            Sky.FOG -> Color(0xFF7B8693) to Color(0xFF3A424C)
            Sky.DRIZZLE -> Color(0xFF4C5C72) to Color(0xFF1C2431)
            Sky.RAIN -> Color(0xFF38475C) to Color(0xFF131A24)
            Sky.SNOW -> Color(0xFF8090A8) to Color(0xFF2D3747)
            Sky.STORM -> Color(0xFF2B3047) to Color(0xFF0A0C14)
        }

    /** The daytime cloud drawn over that sky. */
    fun cloud(sky: Sky): Color =
        when (sky) {
            Sky.CLEAR -> Color.Transparent
            Sky.PARTLY -> Color(0x99FFFFFF)
            Sky.CLOUDY -> Color(0x6BD3DBE6)
            Sky.FOG -> Color(0x52DCE2E8)
            Sky.DRIZZLE -> Color(0x61A3B0C2)
            Sky.RAIN -> Color(0x66808DA0)
            Sky.SNOW -> Color(0x70EDF2F8)
            Sky.STORM -> Color(0x80595F7C)
        }
}
