package com.carteltv.tv.ui.theme

import androidx.annotation.StringRes
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.tv.material3.ColorScheme
import androidx.tv.material3.darkColorScheme
import com.carteltv.tv.R
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * A theme's colours. [surface] carries the card opacity in its alpha.
 */
data class ThemePalette(
    val primary: Color,
    val secondary: Color,
    val accent: Color,
    val surface: Color,
    val onSurface: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val iconTint: Color = onSurface,
    val statusBar: Color = surface.copy(alpha = 1f),
    val navigationBar: Color = statusBar,
)

enum class SeasonalTheme(
    @param:StringRes val label: Int,
    val palette: ThemePalette,
) {
    // Neutral ground with a warm-red whisper; the colour is the neon red, green and gold.
    CHRISTMAS(
        R.string.theme_christmas,
        ThemePalette(
            primary = Color(0xFFFF1744),
            secondary = Color(0xFF00E676),
            accent = Color(0xFFFFD600),
            surface = Color(0xCC201918),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFFBDCD9),
        ),
    ),

    // Neutral ground with an indigo whisper; the colour is the neon gold, cornflower and pink.
    NEW_YEAR(
        R.string.theme_new_year,
        ThemePalette(
            primary = Color(0xFF5B8CFF),
            secondary = Color(0xFFFF5CA8),
            accent = Color(0xFFFFD60A),
            surface = Color(0xCC191A20),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFDCE4FD),
        ),
    ),

    // Neutral ground with a national-green whisper; the colour is the national green (Pantone 348 C), neon mint and gold.
    AUSTRALIA_DAY(
        R.string.theme_australia_day,
        ThemePalette(
            primary = Color(0xFF00843D),
            secondary = Color(0xFF00E05A),
            accent = Color(0xFFFFCD00),
            surface = Color(0xCC161C18),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFD3ECDB),
        ),
    ),

    // Neutral ground with a rose whisper; the colour is the raspberry, peach and pink.
    VALENTINES(
        R.string.theme_valentines,
        ThemePalette(
            primary = Color(0xFFE0115F),
            secondary = Color(0xFFFFD08A),
            accent = Color(0xFFFF9BBA),
            surface = Color(0xCC1F181B),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFF9DBE6),
        ),
    ),

    // Neutral ground with a violet whisper; the colour is the daffodil yellow, lilac and mint.
    EASTER(
        R.string.theme_easter,
        ThemePalette(
            primary = Color(0xFFC9A7FF),
            secondary = Color(0xFF7DFFC4),
            accent = Color(0xFFFFE14D),
            surface = Color(0xCC1A1A20),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFE3E1FB),
        ),
    ),

    // Neutral ground with an amber whisper; the colour is the turning leaves and the lake below them.
    AUTUMN(
        R.string.theme_autumn,
        ThemePalette(
            primary = Color(0xFFE88A3C),
            secondary = Color(0xFFF0C75E),
            accent = Color(0xFF7FC9B8),
            surface = Color(0xCC1D1712),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFF4E1CC),
        ),
    ),

    // Neutral ground with a sage whisper; the colour is the poppy red, rosemary and medal gold.
    ANZAC_DAY(
        R.string.theme_anzac_day,
        ThemePalette(
            primary = Color(0xFFFF3B30),
            secondary = Color(0xFFA8C97F),
            accent = Color(0xFFD4AF37),
            surface = Color(0xCC1B1B15),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFE5E7CD),
        ),
    ),

    // Neutral ground with a royal-purple whisper; the colour is the gold, violet and rose.
    KINGS_BIRTHDAY(
        R.string.theme_kings_birthday,
        ThemePalette(
            primary = Color(0xFFBF40FF),
            secondary = Color(0xFFFF5A7A),
            accent = Color(0xFFFFD700),
            surface = Color(0xCC1C191F),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFECDEF6),
        ),
    ),

    // Neutral ground with a pumpkin whisper; the colour is the orange, violet and acid green.
    HALLOWEEN(
        R.string.theme_halloween,
        ThemePalette(
            primary = Color(0xFFFF7A00),
            secondary = Color(0xFFC77DFF),
            accent = Color(0xFFB6FF00),
            surface = Color(0xCC1F1916),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFF9DED1),
        ),
    ),

    // Neutral ground with a turf whisper; the colour is the neon rose, Cup gold and racing green.
    MELBOURNE_CUP(
        R.string.theme_melbourne_cup,
        ThemePalette(
            primary = Color(0xFF76FF03),
            secondary = Color(0xFFFFD700),
            accent = Color(0xFFFF95BA),
            surface = Color(0xCC181C17),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFDAEBD4),
        ),
    ),

    // Neutral ground with a denim whisper; the colour is the safety orange, labour blue and gold.
    LABOUR_DAY(
        R.string.theme_labour_day,
        ThemePalette(
            primary = Color(0xFF3F6FB5),
            secondary = Color(0xFFFFD43B),
            accent = Color(0xFFFF8A1F),
            surface = Color(0xCC171B20),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFD5E6FC),
        ),
    ),

    // Neutral ground with an aqua whisper; the colour is the coral, turquoise and sun gold.
    SUMMER(
        R.string.theme_summer,
        ThemePalette(
            primary = Color(0xFF00E5D4),
            secondary = Color(0xFFFFD23F),
            accent = Color(0xFFFF5E5B),
            surface = Color(0xCC141C1D),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFCBECF0),
        ),
    ),

    // Neutral ground with an ice-blue whisper; the colour is the cyan, royal blue and periwinkle.
    WINTER(
        R.string.theme_winter,
        ThemePalette(
            primary = Color(0xFF2979FF),
            secondary = Color(0xFF9D8CFF),
            accent = Color(0xFF00E5FF),
            surface = Color(0xCC161B20),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFD2E8FB),
        ),
    ),

    // Neutral ground with a plum whisper; the colour is the blossom, new leaf and early sun.
    SPRING(
        R.string.theme_spring,
        ThemePalette(
            primary = Color(0xFFE88AA6),
            secondary = Color(0xFFA8C98A),
            accent = Color(0xFFFFD36E),
            surface = Color(0xCC1C171E),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFF5DFE7),
        ),
    ),

    // Neutral ground with a lacquer-red whisper; the colour is the lantern gold and jade: the widest festival in East and Southeast Asia.
    LUNAR_NEW_YEAR(
        R.string.theme_lunar_new_year,
        ThemePalette(
            primary = Color(0xFFFF3B30),
            secondary = Color(0xFFF5C518),
            accent = Color(0xFF2FD48E),
            surface = Color(0xCC201917),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFFBE3D6),
        ),
    ),

    // Neutral night ground with an indigo whisper; the colour is the marigold, magenta spark and diya flame: the festival of lights.
    DIWALI(
        R.string.theme_diwali,
        ThemePalette(
            primary = Color(0xFFFFB547),
            secondary = Color(0xFFFF4FA3),
            accent = Color(0xFF7BE0FF),
            surface = Color(0xCC1B1A20),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFF3E4FA),
        ),
    ),

    // Neutral night ground with an emerald whisper; the colour is the crescent gold and lantern silver.
    EID(
        R.string.theme_eid,
        ThemePalette(
            primary = Color(0xFF1FBF8F),
            secondary = Color(0xFFF5C518),
            accent = Color(0xFFCFE8E0),
            surface = Color(0xCC151C1A),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFD8F0E6),
        ),
    ),

    // Neutral ground with a spruce whisper; the colour is the ember orange, sage and blossom. The glass
    // sits a step more opaque than the default: the warm scene photographs bled brown through the panels
    // and muddied the ground. The everyday theme. Named for what it is - the theme that is always in
    // season - not "default", which says nothing about what it looks like or when it wears.
    EVERGREEN(
        R.string.theme_default,
        ThemePalette(
            primary = Color(0xFF2FA58C),
            secondary = Color(0xFFF7A8C4),
            accent = Color(0xFFFF9E6D),
            surface = Color(0xCC151C1A),
            onSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFFFFFFFF),
            textSecondary = Color(0xFFCDEDE4),
        ),
    ),
    ;

    val id: String = name.lowercase()

    /** Where this theme's packaged and copied photos live. Evergreen keeps the historic `default` folder. */
    val wallpaperFolder: String get() = if (this == EVERGREEN) "default" else id

    /** The roles as scheduled: the dark evening stage. The day variant lifts the same hues for daylight viewing
     *  ([ThemeManager.daylight]); every ink re-derives against the lighter ground, so contrast holds by construction. */
    val roles: ThemeRoles by lazy { ThemeRoles(palette) }
    val dayRoles: ThemeRoles by lazy { ThemeRoles(palette, STAGE_LIGHTNESS_DAY) }

    companion object {
        fun fromId(id: String?): SeasonalTheme? = entries.firstOrNull { it.id == id }
    }
}

/** Black or white, whichever contrasts more with [fill] (an accent, a team colour): the two tie at relative luminance ≈0.179. */
fun inkOn(fill: Color): Color = if (fill.luminance() > 0.179f) NeutralPrimitives.stageBottom else NeutralPrimitives.ink

/**
 * The roles the app paints with, derived from a palette. The specified colours are kept where they read; where one
 * would fail on the dark stage (a navy primary, a grey accent) the role takes the next colour of the palette that
 * does, lifted in Oklab lightness to the contrast it needs.
 */
class ThemeRoles internal constructor(
    palette: ThemePalette,
    stageLightness: Float = STAGE_LIGHTNESS,
) {
    /** Every screen's floor: the surface's hue at ground lightness, so cards and the ground are one family. */
    val stage: Color = tone(palette.surface, stageLightness, STAGE_MAX_CHROMA)

    /** Plates are opaque: the palette's surface composited over the floor, so no artwork shows through a card. */
    val surfaceRest: Color = palette.surface.compositeOver(stage)
    val surfaceRaised: Color = palette.surface.lifted(RAISED_LIFT).compositeOver(stage)
    val surfaceFocus: Color = palette.surface.lifted(FOCUS_LIFT).compositeOver(stage)

    /** Light from above: the lit top of a resting plate, fading to its base, so a surface reads sculpted rather than flat. */
    val surfaceLit: Color = palette.surface.lifted(TOP_LIGHT_LIFT).compositeOver(stage)
    val surfaceRaisedLit: Color = surfaceRaised.lifted(TOP_LIGHT_LIFT).compositeOver(stage)

    /** The specular seam along a resting plate's top edge: a step brighter than the hairline, where the light catches. */
    val specular: Color = palette.onSurface.copy(alpha = SPECULAR_OPACITY)

    /** Panes are opaque: a dialog, sheet or folder is a plate over the app, never a see-through veil. */
    val surfaceModal: Color = palette.surface.lifted(MODAL_LIFT).compositeOver(stage)

    val ink: Color = palette.textPrimary

    // Several palettes set secondary text a shade off white; held a step below the ink, idle and selected still differ.
    val ink2: Color = palette.textSecondary.below(ink)
    val ink3: Color =
        firstReadable(
            listOf(lerp(ink2, palette.surface.compositeOver(stage), 0.30f), lerp(ink, stage, 0.40f)),
            on = palette.surface.compositeOver(stage),
            contrast = TEXT_CONTRAST,
        )
    val hairline: Color = palette.onSurface.copy(alpha = HAIRLINE_OPACITY)

    /** Icons at rest, in the palette's tint and the same step below the ink, so the selected one stands out. */
    val icon: Color = palette.iconTint.below(ink)

    /**
     * The lightest ground the accent and tag are set on as text: a focused or selected row over the stage. Clearing
     * it clears the darker cards and the stage too, so a label still reads on a saturated card in every state.
     */
    private val textGround: Color = surfaceFocus.compositeOver(stage)

    /** Selection, LIVE and the section labels: the first chromatic colour of accent, primary, secondary. */
    private val accentSource: Color =
        listOf(palette.accent, palette.primary, palette.secondary, palette.textSecondary).firstOrNull { it.isChromatic() }
            ?: palette.textPrimary
    val accent: Color = accentSource.readableOn(textGround, TEXT_CONTRAST)

    /** Tags, data marks and ribbons: the palette's next chromatic colour, else the accent. */
    val tag: Color =
        listOf(palette.secondary, palette.textSecondary, palette.primary, palette.accent)
            .firstOrNull { it != accentSource && it.isChromatic() }
            ?.readableOn(textGround, TEXT_CONTRAST)
            ?: accent

    val signature: Color = palette.primary
    val accentBright: Color = lerp(accent, Color.White, 0.30f)
    val accentShadow: Color = lerp(stage, accent, 0.38f)
    val onAccent: Color = inkOn(accent)
    val focusRing: Color = lerp(ink, Color.White, 0.45f)
    val mediaInk: Color = lerp(stage, signature, 0.12f)

    /** A settled result: the broadcast green, lifted toward the tag so it belongs on this stage. */
    val win: Color = lerp(ThemePrimitives.ledgerGreen, tag, 0.30f)

    /** Alarms and destructive actions: the house scarlet, warmed toward the accent. */
    val danger: Color = lerp(ThemePrimitives.scarlet, accent, 0.18f).readableOn(textGround, TEXT_CONTRAST)
    val warning: Color = lerp(ThemePrimitives.warning, tag, 0.22f)

    /** Material's slots, every one set here so none of the library's own palette shows through. */
    val colorScheme: ColorScheme =
        darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = palette.primary,
            onPrimaryContainer = inkOn(palette.primary),
            inversePrimary = accentShadow,
            secondary = tag,
            onSecondary = inkOn(tag),
            secondaryContainer = surfaceModal,
            onSecondaryContainer = ink,
            tertiary = palette.accent,
            onTertiary = inkOn(palette.accent),
            tertiaryContainer = surfaceRaised,
            onTertiaryContainer = ink,
            background = stage,
            onBackground = ink,
            surface = surfaceRest,
            onSurface = palette.onSurface,
            surfaceVariant = surfaceRaised,
            onSurfaceVariant = ink2,
            surfaceTint = accent,
            inverseSurface = ink,
            inverseOnSurface = stage,
            error = danger,
            onError = inkOn(danger),
            errorContainer = lerp(stage, danger, 0.30f),
            onErrorContainer = ink,
            border = hairline,
            borderVariant = hairline,
            scrim = stage.copy(alpha = SCRIM_MODAL_OPACITY),
        )

    internal companion object {
        const val SCRIM_MODAL_OPACITY = 0.70f
    }
}

private const val STAGE_LIGHTNESS = 0.22f

/** The daylight stage: the same hues, airier ground — the room's light, not a different theme. Device A/B: 0.27 read
 *  indistinguishable from evening on the SHIELD; 0.32 keeps the family and reads as daylight. */
private const val STAGE_LIGHTNESS_DAY = 0.32f

/** Device finding: a chroma-cap of 0.12 tinted stage, cards and panels in one hue and the whole screen read
 *  monotone. The modern model is a near-neutral ground where artwork and the accent carry the colour and the
 *  theme's hue lives in the ambience and wallpaper instead. */
private const val STAGE_MAX_CHROMA = 0.03f
private const val RAISED_LIFT = 0.04f
private const val FOCUS_LIFT = 0.105f
private const val MODAL_LIFT = -0.03f
private const val HAIRLINE_OPACITY = 0.22f
private const val TOP_LIGHT_LIFT = 0.03f
private const val SPECULAR_OPACITY = 0.38f

/** The Oklab lightness between ink and secondary ink: white over the old house grey #B3B3B3. */
private const val INK_STEP = 0.2f

/** WCAG AA for text; the accent and tag are both set as text (section labels, info values). */
private const val TEXT_CONTRAST = 4.5f

/** Below this Oklab chroma a colour reads as grey or cream, which a selection beside the white focus cannot be. */
private const val CHROMATIC_MIN = 0.07f
private const val LIFT_STEP = 0.01f

private fun Color.isChromatic(): Boolean {
    val lab = convert(ColorSpaces.Oklab)
    return hypot(lab.green, lab.blue) >= CHROMATIC_MIN
}

private fun contrast(
    a: Color,
    b: Color,
): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
}

private fun firstReadable(
    candidates: List<Color>,
    on: Color,
    contrast: Float,
): Color = candidates.firstOrNull { contrast(it, on) >= contrast } ?: candidates.last().readableOn(on, contrast)

/** This hue, raised in Oklab lightness until it reaches [ratio] against [ground]; unchanged when it already does. */
private fun Color.readableOn(
    ground: Color,
    ratio: Float,
): Color {
    val lab = convert(ColorSpaces.Oklab)
    var lightness = lab.red
    var color = this
    while (contrast(color, ground) < ratio && lightness < 1f) {
        lightness = min(1f, lightness + LIFT_STEP)
        color = Color(lightness, lab.green, lab.blue, alpha, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
    }
    return color
}

/** This hue at no more than [ink]'s Oklab lightness less [INK_STEP]. */
private fun Color.below(ink: Color): Color {
    val lab = convert(ColorSpaces.Oklab)
    val ceiling = ink.convert(ColorSpaces.Oklab).red - INK_STEP
    return if (lab.red <= ceiling) this else Color(ceiling, lab.green, lab.blue, alpha, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
}

private fun Color.lifted(by: Float): Color {
    val lab = convert(ColorSpaces.Oklab)
    return Color((lab.red + by).coerceIn(0f, 1f), lab.green, lab.blue, alpha, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
}

/** [of]'s hue at [lightness], opaque. Its chroma falls in step with the lightness, so the tone keeps the colour's saturation, up to [maxChroma]. */
private fun tone(
    of: Color,
    lightness: Float,
    maxChroma: Float,
): Color {
    val lab = of.convert(ColorSpaces.Oklab)
    val chroma = hypot(lab.green, lab.blue)
    val scale = if (chroma > 0f) min(chroma * lightness / lab.red, maxChroma) / chroma else 0f
    return Color(lightness, lab.green * scale, lab.blue * scale, 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
}

val LocalSeasonalTheme = staticCompositionLocalOf { ThemeManager.current }
