package com.carteltv.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * One colour scheme: a dark [canvasPrimary] ground, a [signature] surface tone, the [accentPrimary] that carries
 * selection, LIVE and focus, and a [secondary] for tags and data marks. [isDay] is the lighter daytime cut of the
 * same look.
 */
data class BroadcastTheme(
    val id: String,
    val label: String,
    val canvasPrimary: Color,
    val signature: Color,
    val accentPrimary: Color,
    val secondary: Color,
    val isDay: Boolean = false,
) {
    /** The secondary washed nearly to white: pinstripes and key light. */
    val highlight: Color get() = lerp(secondary, Color.White, 0.70f)

    val focusGlowTint: Color get() = accentPrimary.copy(alpha = 0.38f)

    /** The accent lifted toward white, for accent-coloured text on the canvas. */
    val accentBright: Color get() = lerp(accentPrimary, Color.White, 0.30f)
    val accentShadow: Color get() = lerp(canvasPrimary, accentPrimary, 0.38f)

    /** Glass and ink tinted with the signature hue: see [NeutralTones]. */
    val neutrals: NeutralTones = NeutralTones(signature)
    val focusRingTint: Color get() = lerp(neutrals.ink, Color.White, 0.45f)

    /** Black or white, whichever contrasts more with the accent: the two tie at relative luminance ≈0.179. */
    val onAccent: Color get() = if (accentPrimary.luminance() > 0.179f) Color.Black else Color.White

    /** A settled result: the broadcast green, lifted toward the look's own secondary so it belongs on this stage. */
    val win: Color get() = lerp(ThemePrimitives.ledgerGreen, secondary, 0.30f)

    /** Alarms and destructive actions: the house scarlet, warmed toward the accent so it sits in the same room. */
    val danger: Color get() = lerp(ThemePrimitives.scarlet, accentPrimary, 0.18f)

    /** Warnings: the broadcast amber, nudged toward the look's secondary. */
    val warning: Color get() = lerp(ThemePrimitives.warning, secondary, 0.22f)
}

/**
 * A scheme's neutral ladder, built the way Radix Colors and Material 3 build dark surfaces: greys carry a little of
 * the brand hue. Each step keeps the OKLCH lightness of the house neutral it replaces (Oklab L is the cube root of
 * luminance for a grey), so text contrast and glass depth are the same on every scheme and only the hue changes.
 * Chroma is capped by the signature's own, so a grey scheme stays grey.
 */
class NeutralTones(
    signature: Color,
) {
    private val hue: Float
    private val brandChroma: Float

    init {
        val lab = signature.convert(ColorSpaces.Oklab)
        hue = atan2(lab.blue, lab.green)
        brandChroma = hypot(lab.green, lab.blue)
    }

    private fun tone(
        lightness: Float,
        maxChroma: Float,
        alpha: Float = 1f,
    ): Color {
        val chroma = min(brandChroma, maxChroma)
        return Color(lightness, chroma * cos(hue), chroma * sin(hue), alpha, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
    }

    val glass = tone(0.191f, 0.030f, 0.42f) // resting glass (was #141414 at 42%)
    val glassFocus = tone(0.218f, 0.030f, 0.55f) // focused glass (#1A1A1A at 55%)
    val glassStrong = tone(0.226f, 0.030f, 0.62f) // selected and raised glass (#1C1C1C at 62%)

    // Modal glass. A sheet's text sits over the page's text and Android 11 cannot blur behind a window,
    // so the page may tint the sheet but must not read through it.
    val modal = tone(0.134f, 0.025f, 0.92f)
    val ink = tone(0.985f, 0.030f) // primary text — near-white with the preset's hue
    val ink2 = tone(0.767f, 0.016f) // secondary text (#B3B3B3)
    val ink3 = tone(0.600f, 0.020f) // tertiary text (#808080)
    val hairline = tone(0.960f, 0.030f, 0.22f) // glass rim (white at 22%)
}

/**
 * A look is two colours and a ground hue, in cool jewel tones and platinum. On screen the accent and ground follow the
 * photo behind (see [matchedTo]); the look's own stand in the picker and for a grey photo.
 * ThemeLookTest holds every look to 4.5:1 for both colours on the ground, and to accents that differ from each other.
 */
internal class ThemeLook(
    val id: String,
    private val label: String,
    val accent: Color,
    private val secondary: Color,
    private val groundHue: Float,
) {
    val night = theme(isDay = false)
    val day = theme(isDay = true)

    private fun theme(isDay: Boolean): BroadcastTheme {
        val (canvas, surface) = ground(groundHue, isDay)
        return BroadcastTheme(
            id = id,
            label = label,
            // A near-black ground with only a trace of the look's hue: the colour lives in the accent,
            // not in the wall behind it, so every look reads as the same dark room lit differently.
            canvasPrimary = canvas,
            signature = surface,
            accentPrimary = accent,
            secondary = secondary,
            isDay = isDay,
        )
    }
}

/** The ground and surface tones a scheme stands on: [hue] on one lightness ladder. */
private fun ground(
    hue: Float,
    isDay: Boolean,
): Pair<Color, Color> {
    val lift = if (isDay) 1f else 0f
    return oklch(0.135f + 0.035f * lift, 0.018f, hue) to oklch(0.235f + 0.045f * lift, 0.035f, hue)
}

/** This scheme re-toned to [lead], the colour leading the photo behind it; a grey photo leaves the look's own. */
internal fun BroadcastTheme.matchedTo(lead: Color?): BroadcastTheme {
    val accent = lead?.let(::luxeAccent) ?: return this
    val (canvas, surface) = ground(luxeHue(lead), isDay)
    return copy(canvasPrimary = canvas, signature = surface, accentPrimary = accent)
}

/**
 * The picker's choices and the scheme on screen. A choice is either one look or [SEASONAL], which follows the
 * device's calendar (see ThemeSeason.kt); either way [current] switches between day and night with the sun.
 */
object BroadcastThemes {
    const val SEASONAL = "seasonal"

    // Mint and platinum.
    internal val SPRING = ThemeLook("spring", "Spring", oklch(0.84f, 0.09f, 160f), oklch(0.86f, 0.025f, 250f), groundHue = 170f)

    // Aqua and platinum.
    internal val SUMMER = ThemeLook("summer", "Summer", oklch(0.8f, 0.11f, 200f), oklch(0.86f, 0.025f, 250f), groundHue = 230f)

    // Petrol and mist.
    internal val AUTUMN = ThemeLook("autumn", "Autumn", oklch(0.64f, 0.09f, 205f), oklch(0.84f, 0.04f, 200f), groundHue = 220f)

    // Platinum and frost.
    internal val WINTER = ThemeLook("winter", "Winter", oklch(0.86f, 0.02f, 250f), oklch(0.84f, 0.07f, 205f), groundHue = 250f)

    // Jade and platinum.
    internal val LUNAR_NEW_YEAR = ThemeLook("lunar_new_year", "Lunar New Year", oklch(0.74f, 0.11f, 175f), oklch(0.86f, 0.025f, 250f), groundHue = 190f)

    // Silver blue and platinum.
    internal val VALENTINES = ThemeLook("valentines", "Valentine's", oklch(0.76f, 0.045f, 255f), oklch(0.88f, 0.02f, 250f), groundHue = 245f)

    // Emerald and mint.
    internal val ST_PATRICKS = ThemeLook("st_patricks", "St Patrick's", oklch(0.66f, 0.13f, 152f), oklch(0.84f, 0.07f, 165f), groundHue = 165f)

    // Ice and mint.
    internal val EASTER = ThemeLook("easter", "Easter", oklch(0.9f, 0.075f, 200f), oklch(0.84f, 0.07f, 165f), groundHue = 210f)

    // Cobalt and ice.
    internal val HALLOWEEN = ThemeLook("halloween", "Halloween", oklch(0.62f, 0.15f, 255f), oklch(0.84f, 0.07f, 205f), groundHue = 245f)

    // Steel blue and platinum.
    internal val THANKSGIVING = ThemeLook("thanksgiving", "Thanksgiving", oklch(0.68f, 0.035f, 230f), oklch(0.86f, 0.025f, 250f), groundHue = 240f)

    // Evergreen and platinum.
    internal val CHRISTMAS = ThemeLook("christmas", "Christmas", oklch(0.74f, 0.15f, 148f), oklch(0.88f, 0.02f, 250f), groundHue = 160f)

    // Sapphire and platinum.
    internal val FIREWORKS = ThemeLook("fireworks", "Fireworks", oklch(0.72f, 0.11f, 250f), oklch(0.88f, 0.02f, 250f), groundHue = 245f)

    /** Seasons, then holidays in calendar order. */
    private val looks =
        listOf(
            SPRING,
            SUMMER,
            AUTUMN,
            WINTER,
            LUNAR_NEW_YEAR,
            VALENTINES,
            ST_PATRICKS,
            EASTER,
            HALLOWEEN,
            THANKSGIVING,
            CHRISTMAS,
            FIREWORKS,
        )

    val choices: List<String> = listOf(SEASONAL) + looks.map { it.id }

    /** The picker's selection. */
    val chosen = mutableStateOf(SEASONAL)

    /** The scheme on screen. */
    val current = mutableStateOf(SPRING.night)

    /** Unknown ids, including retired presets, fall back to [SEASONAL]. */
    fun select(id: String) {
        chosen.value = id.takeIf { it in choices } ?: SEASONAL
        refresh()
    }

    /** The look whose photo was last read, and the colour leading it. */
    private var photoLead: Pair<String, Color?>? = null

    /** The backdrop reports its photo here, so the scheme on screen takes its colour from it. */
    internal fun matchPhoto(
        id: String,
        lead: Color?,
    ) {
        photoLead = id to lead
        refresh()
    }

    /** Re-reads the device's date, place and sun; a no-op on screen when nothing changed. */
    fun refresh() {
        val theme = themeFor(chosen.value, deviceMoment())
        current.value = theme.matchedTo(photoLead?.takeIf { it.first == theme.id }?.second)
    }

    internal fun themeFor(
        choice: String,
        moment: ThemeMoment,
    ): BroadcastTheme {
        val id = if (choice == SEASONAL) seasonalLookId(moment) else choice
        val look = looks.first { it.id == id }
        return if (moment.isDay) look.day else look.night
    }
}

val LocalBroadcastTheme = staticCompositionLocalOf { BroadcastThemes.current.value }

@Composable
fun BroadcastThemeProvider(
    theme: BroadcastTheme,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalBroadcastTheme provides theme, content = content)
}
