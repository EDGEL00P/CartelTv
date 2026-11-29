package com.carteltv.tv.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily

/**
 * The two dials the viewer can turn on type, held outside composition so a change repaints every screen
 * without threading a parameter through the call sites.
 *
 * [scale] multiplies every size in [ThemeSpec.Type]; [face] replaces the house faces with one reading
 * face. Both are seeded from the persisted preferences at startup (see `CartelApp.onCreate`) and
 * written back by the settings rows.
 */
object ThemeTypography {
    /** The house faces: CTV Sans for text and display, CTV Mono for numerals. */
    const val FACE_HOUSE = "house"

    /** CTV Mono everywhere: for a viewer who reads fixed-width type more easily. */
    const val FACE_MONO = "mono"

    /** Atkinson Hyperlegible Next: the accessibility face. */
    const val FACE_ACCESSIBLE = "accessible"

    /** How far the type hierarchy is scaled; 1f is the design size. */
    var scale: Float by mutableFloatStateOf(1f)

    /** The selected face id, one of [FACE_HOUSE], [FACE_MONO] or [FACE_ACCESSIBLE]. */
    var face: String by mutableStateOf(FACE_HOUSE)

    /** A scale from a persisted percent (100 = the design size), clamped to the range the picker offers. */
    fun setTextScalePercent(percent: Int) {
        scale = (percent.coerceIn(SCALE_PERCENT_MIN, SCALE_PERCENT_MAX) / 100f)
    }

    fun setTextFace(id: String) {
        face = id.takeIf { it in FACES } ?: FACE_HOUSE
    }

    /**
     * The face a role resolves to. [house] is the role's own face and is returned untouched unless the
     * viewer picked the accessibility face, which replaces everything. The mono option is deliberately
     * not handled here: it is a numeral face, so only the roles that ask for it (see [ThemeSpec.Font.mono])
     * resolve to it, and body copy keeps the house sans.
     */
    fun resolve(house: FontFamily): FontFamily =
        if (face == FACE_ACCESSIBLE) ThemeSpec.Font.dyslexia else house

    /**
     * The face a numeral role resolves to: the mono option turns scores and clocks into CTV Mono, the
     * accessibility face replaces them, and the house role is used otherwise. [mono] is passed in rather
     * than read from [ThemeSpec.Font.mono], which would recurse through this method.
     */
    fun resolveNumeral(
        house: FontFamily,
        mono: FontFamily,
    ): FontFamily =
        when (face) {
            FACE_ACCESSIBLE -> ThemeSpec.Font.dyslexia
            FACE_MONO -> mono
            else -> house
        }

    private val FACES = listOf(FACE_HOUSE, FACE_MONO, FACE_ACCESSIBLE)
    private const val SCALE_PERCENT_MIN = 80
    private const val SCALE_PERCENT_MAX = 140
}