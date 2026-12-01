package com.carteltv.tv.ui.theme

/**
 * The phone page's palette. The TV is always dark; a phone held in daylight needs the inverse, so these
 * light surfaces are the one deliberate exception and stay here with every other colour decision.
 * [com.carteltv.tv.companion.CompanionPage] interpolates them into its CSS; the page keeps the phone's own
 * system face because a TV display face is the wrong instrument on a phone.
 */
internal object CompanionPalette {
    const val background = "#F5F5F7"
    const val surface = "#FFFFFF"
    const val surfaceRaised = "#F0F0F3"
    const val surfaceSunken = "#E5E5EA"
    const val line = "#D8D8DD"
    const val ink = "#111113"
    const val inkSecondary = "#5C5C61"
    const val accent = "#B8923F"
    const val accentDeep = "#8F6B1F"
    const val onAccent = "#0A0E0C"
    const val ok = "#1E7A3C"
    const val bad = "#C23B2E"
    const val padShadow = "#0000001A"
}
