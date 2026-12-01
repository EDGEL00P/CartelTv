package com.carteltv.tv.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp

/*
 * Design system in three tiers: ThemePrimitives holds the raw concept tokens and is referenced only by
 * ThemeSemantics, the semantic roles feature code imports. ThemeSpec adds component and motion constants
 * (ThemeSpec.kt); the focus executables and surface modifiers live in ThemeModifiers.kt.
 */
object ThemePrimitives {
    val graphite = Color(0xFF48484A) // the one neutral every collapsed accent resolves to

    // neutrals

    // signals — concept semantic tokens
    val ledgerGreen = Color(0xFF46D369) // success / earned — readable status green
    val scarlet = Color(0xFFFF3B30) // destructive and error only

    // ── data colours that are not chrome ──
    val cornerRed = Color(0xFFC8102E) // red corner for athletes with no brand colour
    val cornerBlue = Color(0xFF1D4ED8) // blue corner

    val trackWhite = Color(0x33000000) // progress track over artwork

    // ── concept accent set (reserved, used sparingly) ──
    val warning = Color(0xFFFF9500) // warnings — --warning
}

/* Light ink on a dark stage. Cards, rows and sheets are opaque tuned darks a step above the ground; only scrims over
   artwork are translucent. */
object NeutralPrimitives {
    val stageBottom = Color(0xFF000000) // pure-black stage floor
    val ink = Color(0xFFFFFFFF) // text over artwork — pure white
    val ink2 = Color(0xFFB3B3B3) // muted ink over artwork; on themed surfaces use the theme's ThemeRoles
}

object ThemeSemantics {
    private val roles: ThemeRoles get() = ThemeManager.currentRoles

    // Veils are the theme's own ground at a given opacity, so a fade over artwork ends in exactly the stage colour.
    private fun veil(alpha: Float): Color = stage.copy(alpha = alpha)

    // stage
    val stage: Color get() = roles.stage // every screen's floor

    val scrim: Color get() = veil(0.30f) // a light veil over media
    val scrimModal: Color get() = veil(ThemeRoles.SCRIM_MODAL_OPACITY) // THE dialog veil
    val hairline: Color get() = roles.hairline // dividers, idle strokes

    // typography pigments
    val textPrimary: Color get() = roles.ink
    val textInverse: Color get() = roles.onAccent // readable ink on an accent fill
    val textEmphatic: Color get() = roles.ink // focused, read-aloud moments
    val textSecondary: Color get() = roles.ink2 // subtitles, idle nav tabs
    val textTertiary: Color get() = roles.ink3 // counts, captions
    val icon: Color get() = roles.icon // glyphs at rest

    // Ink for text laid directly on artwork or a light scrim, whatever the surface around it is.
    val onMedia: Color = NeutralPrimitives.ink
    val onMediaMuted: Color = NeutralPrimitives.ink2
    val onMediaInk: Color get() = NeutralPrimitives.stageBottom

    /** Paper under QR modules: phone cameras need true white, so this is not a themed ink. */
    val qrPaper: Color = NeutralPrimitives.ink

    /** The soft black halo under [onMedia] text that stands on a photograph with no scrim behind it. */
    val onMediaShadow = Shadow(NeutralPrimitives.stageBottom.copy(alpha = 0.55f), Offset(0f, 1.5f), blurRadius = 8f)
    val chip: Color get() = surfaceRest // idle chip fill
    val scrimDeep: Color get() = veil(0.45f) // bottom-of-tile / top-of-screen anchor
    val scrimChip: Color get() = veil(0.30f) // badge over artwork
    val progressTrack = ThemePrimitives.trackWhite // resume-bar track
    val numeral: Color get() = roles.ink2 // numerals, chrome rules

    // House accents read through the theme on screen, so a theme change repaints every reader.
    val accent: Color get() = roles.accent // selection, ribbons, brand
    val accentBright: Color get() = roles.accentBright
    val accentShadow: Color get() = roles.accentShadow
    val signature: Color get() = roles.signature // the theme's primary colour
    val win: Color get() = roles.win // a settled result, shown beside the dimmed loser
    private val tag: Color get() = roles.tag // the theme's second colour, readable on the stage
    val gold: Color get() = tag // premium tag — recommendation ribbons
    val info: Color get() = tag // info values and data marks
    val warning: Color get() = roles.warning // warnings
    val sports: Color get() = tag // live sports urgency

    // signals
    val danger: Color get() = roles.danger // alarms, destructive
    val live: Color get() = accent // LIVE badges and clocks follow the theme

    /** Ground under scorebugs, widgets and empty artwork: the stage lifted a little toward the signature. */
    val mediaInk: Color get() = roles.mediaInk
    val cornerRed = ThemePrimitives.cornerRed // head-to-head corners
    val cornerBlue = ThemePrimitives.cornerBlue
    val focusRing: Color get() = roles.focusRing

    // ── surface ladder: opaque tuned darks, one step of lightness per state ──
    val surfaceRest: Color get() = roles.surfaceRest // cards, rows and controls at rest
    val surfaceRaised: Color get() = roles.surfaceRaised // wells, fields and the selected row
    val surfaceFocus: Color get() = roles.surfaceFocus
    val surfaceLit: Color get() = roles.surfaceLit // lit top of a resting plate, light from above
    val surfaceRaisedLit: Color get() = roles.surfaceRaisedLit // lit top of a raised plate
    val specular: Color get() = roles.specular // the light seam along a resting plate's top edge
    val surfaceModal: Color get() = roles.surfaceModal // dialogs, sheets and floating chrome
    val scrimBase: Color get() = scrimModal
    val success: Color get() = roles.win

    // One state language for every focusable pill, chip, tab and button: focus is the white key light,
    // selection is the network accent, rest is the resting surface with a hairline. Focus outranks selection.
    fun controlFill(
        focused: Boolean,
        selected: Boolean = false,
        rest: Color = surfaceRest,
    ): Color =
        when {
            focused -> textEmphatic
            selected -> accent
            else -> rest
        }

    fun controlInk(
        focused: Boolean,
        selected: Boolean = false,
    ): Color =
        when {
            focused -> stage
            selected -> textInverse
            else -> textEmphatic
        }
}
