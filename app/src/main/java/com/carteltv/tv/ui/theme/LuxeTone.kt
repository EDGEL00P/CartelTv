package com.carteltv.tv.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/*
 * How a colour found in a photo or a piece of art becomes one the app will wear: emerald, teal or sapphire, else
 * platinum. Never pink, purple, brown or any other warm tone.
 */

/** Below this Oklab chroma a colour is grey, and a grey accent or glow reads as a fault. */
private const val GREY_CHROMA = 0.03f

private const val LUXE_LIGHTNESS = 0.76f
private const val LUXE_MIN_CHROMA = 0.06f
private const val LUXE_MAX_CHROMA = 0.11f

/** The hues worn as they are, emerald through sapphire. Outside them a muted tone reads as pink, brown or khaki. */
private const val COOL_FROM = 145f
private const val COOL_TO = 255f

private const val PLATINUM_HUE = 250f
private const val PLATINUM_LIGHTNESS = 0.84f
private const val PLATINUM_CHROMA = 0.025f

private const val HUE_BINS = 24

/** Near-black pixels carry a hue the eye never sees. */
private const val SEEN_LIGHTNESS = 0.25f

/** An sRGB colour from OKLCH: lightness 0–1, chroma, hue in degrees. */
internal fun oklch(
    lightness: Float,
    chroma: Float,
    degrees: Float,
): Color {
    val radians = degrees * PI.toFloat() / 180f
    return Color(lightness, chroma * cos(radians), chroma * sin(radians), 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
}

private fun hueOf(
    a: Float,
    b: Float,
): Float = (atan2(b, a) * 180f / PI.toFloat() + 360f) % 360f

/** [color]'s hue as a luxury tone; null for greys. */
internal fun luxeAccent(color: Color): Color? {
    val lab = color.convert(ColorSpaces.Oklab)
    val chroma = hypot(lab.green, lab.blue)
    if (chroma < GREY_CHROMA) return null
    if (!isCool(hueOf(lab.green, lab.blue))) return oklch(PLATINUM_LIGHTNESS, PLATINUM_CHROMA, PLATINUM_HUE)
    return oklch(LUXE_LIGHTNESS, chroma.coerceIn(LUXE_MIN_CHROMA, LUXE_MAX_CHROMA), luxeHue(color))
}

private fun isCool(hue: Float): Boolean = hue in COOL_FROM..COOL_TO

/** [color]'s hue in degrees, with every warm, pink or purple hue turned to platinum's. */
internal fun luxeHue(color: Color): Float {
    val lab = color.convert(ColorSpaces.Oklab)
    val hue = hueOf(lab.green, lab.blue)
    return if (isCool(hue)) hue else PLATINUM_HUE
}

/** The colour that leads a picture: the mean of its heaviest hue, weighted by chroma. Null for a grey picture. */
internal fun leadingColor(pixels: IntArray): Color? {
    val weight = FloatArray(HUE_BINS)
    val sumL = FloatArray(HUE_BINS)
    val sumA = FloatArray(HUE_BINS)
    val sumB = FloatArray(HUE_BINS)
    for (pixel in pixels) {
        val lab = Color(pixel).convert(ColorSpaces.Oklab)
        val chroma = hypot(lab.green, lab.blue)
        if (chroma < GREY_CHROMA || lab.red < SEEN_LIGHTNESS) continue
        val bin = (hueOf(lab.green, lab.blue) / (360f / HUE_BINS)).toInt().coerceIn(0, HUE_BINS - 1)
        weight[bin] += chroma
        sumL[bin] += lab.red * chroma
        sumA[bin] += lab.green * chroma
        sumB[bin] += lab.blue * chroma
    }
    val best = weight.indices.maxBy { weight[it] }
    val total = weight[best]
    if (total == 0f) return null
    return Color(sumL[best] / total, sumA[best] / total, sumB[best] / total, 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
}
