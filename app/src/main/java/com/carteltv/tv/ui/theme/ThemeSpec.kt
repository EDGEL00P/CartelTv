package com.carteltv.tv.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Component and motion constants: radii, the type ramp, faces, safe margins, the spacing ladder,
 * layout components, elevation, focus geometry and motion curves. Colour always comes from
 * [ThemeSemantics]; sizes follow [ThemeTypography.scale].
 */
object ThemeSpec {
    /** Corner radii: one tight scale, so a shape reads as cut rather than inflated. Nothing is fully rounded. */
    object Card {
        val cornerXs: Dp = 6.dp // spec tags, badges and status labels
        val cornerSm: Dp = 8.dp // buttons, chips, tabs, rows and small tiles
        val corner: Dp = 12.dp // cards and posters
        val cornerLg: Dp = 16.dp // feature cards, panels, dialogs and sheets

        /** The one spec-tag shape every tag, badge and status label wears: a square with the far corner cut,
         *  a broadcast lower-third rather than a pill. */
        val tagShape = CutCornerShape(topEnd = cornerXs)
    }

    /** Type scale for a 10-foot screen (the Shield lays out 960dp wide at 1080p). It follows Android TV's own
     *  ramp — a row title where tv-material sets titleLarge, body text at its bodyLarge, nothing under 14sp —
     *  because the concept's px ÷ 2 left the smallest lines at 12px on a TV, too small to read across a room.
     *  Every size is read through [ThemeTypography.scale], so the viewer's text-size setting moves the whole
     *  hierarchy and no call site changes. Colour always comes from ThemeSemantics. */
    object Type {
        /** The design sizes, before the viewer's scale is applied. */
        private const val BASE_DISPLAY = 36f
        private const val BASE_TEMPERATURE = 84f
        private const val BASE_TITLE_L = 26f
        private const val BASE_TITLE = 20f
        private const val BASE_CARD_TITLE = 18f
        private const val BASE_BODY = 20f
        private const val BASE_CELL = 16f
        private const val BASE_META = 16f
        private const val BASE_LABEL = 14f
        private const val BASE_MICRO = 14f
        private const val BASE_SCORE = 36f

        /** A design size in sp at the viewer's current scale. */
        fun scaled(base: Float): androidx.compose.ui.unit.TextUnit = (base * ThemeTypography.scale).sp

        val display get() = scaled(BASE_DISPLAY) // hero title — displaySmall
        val temperature get() = scaled(BASE_TEMPERATURE) // high-contrast weather temperature — dedicated display numeral
        val titleL get() = scaled(BASE_TITLE_L) // screen mastheads — headlineMedium
        val title get() = scaled(BASE_TITLE) // row titles, modal heads — titleLarge
        val cardTitle get() = scaled(BASE_CARD_TITLE) // card titles — titleMedium
        val body get() = scaled(BASE_BODY) // primary rows, nav tabs, buttons — bodyLarge
        val cell get() = scaled(BASE_CELL) // guide grid cell titles — bodyMedium
        val meta get() = scaled(BASE_META) // secondary copy — bodyMedium
        val label get() = scaled(BASE_LABEL) // badges, callouts — labelLarge
        val micro get() = scaled(BASE_MICRO) // metadata, view counts — labelMedium
        val score get() = scaled(BASE_SCORE) // tabular scoreboard numerals — displaySmall

        /** A size in between two rungs of the ramp, for the few places a role does not fit — card captions,
         *  scorebug numerals. Scales with the rest. */
        fun between(base: Float): androidx.compose.ui.unit.TextUnit = scaled(base)

        /**
         * Tight headline setting for display type; tracked setting for the only all-caps text, pairing codes and the
         * stage eyebrow. Everything else is sentence case and keeps the type's own spacing. Both follow the scale.
         */
        val trackHeadline get() = (-0.5f * ThemeTypography.scale).sp
        val trackCaps get() = (1.5f * ThemeTypography.scale).sp

        /** A line height that follows a size the caller already scaled, so leading never drifts from its text. */
        fun leading(
            size: androidx.compose.ui.unit.TextUnit,
            factor: Float = 1.2f,
        ): androidx.compose.ui.unit.TextUnit = (size.value * factor).sp
    }

    /**
     * Faces: Google Sans Flex carries headers, plates, labels and body copy (x-height 0.51em against
     * Outfit's 0.46em, open apertures at 12-16sp from ten feet, real `tnum`); Google Sans Code carries
     * scores and clocks until callers move to broadcast + TABULAR; Atkinson Hyperlegible Next backs the
     * accessibility toggle. Every face is variable, so each declared weight is an axis setting, not a file.
     * Source: google/fonts commit 5026800714d07231937d92eb4cceabf06e05d74e, SIL OFL 1.1. The two Google
     * Sans cuts are subset to Latin + UI symbols and pinned to upright, unrounded, normal width, so they
     * ship renamed (CTV Sans / CTV Mono) per the upstream TRADEMARKS.md.
     */
    object Font {
        /** Optical size per role: the text master below headline size, the display master above it. */
        private const val OPSZ_TEXT = 18f
        private const val OPSZ_DISPLAY = 36f

        private fun flex(
            opsz: Float,
            vararg weights: Int,
        ): FontFamily =
            FontFamily(
                weights.map { w ->
                    androidx.compose.ui.text.font.Font(
                        com.carteltv.tv.R.font.sans_flex,
                        androidx.compose.ui.text.font
                            .FontWeight(w),
                        variationSettings =
                            FontVariation.Settings(
                                FontVariation.weight(w),
                                FontVariation.Setting("opsz", opsz),
                            ),
                    )
                },
            )

        private fun variable(
            res: Int,
            vararg weights: Int,
        ): FontFamily =
            FontFamily(
                weights.map { w ->
                    androidx.compose.ui.text.font.Font(
                        res,
                        androidx.compose.ui.text.font
                            .FontWeight(w),
                        variationSettings = FontVariation.Settings(FontVariation.weight(w)),
                    )
                },
            )

        private val sansText: FontFamily = flex(OPSZ_TEXT, 400, 500, 600, 700, 800, 900)
        private val sansDisplay: FontFamily = flex(OPSZ_DISPLAY, 400, 500, 600, 700, 800, 900)
        private val sansCode: FontFamily = variable(com.carteltv.tv.R.font.sans_code, 400, 500, 600, 700, 800)

        /** Headers — the display optical master: tighter spacing and finer joins for 26sp and up. */
        val display: FontFamily get() = ThemeTypography.resolve(sansDisplay)

        /** Plates, shelf heads, badges. Pair with TABULAR for digits that must not jitter. */
        val broadcast: FontFamily get() = ThemeTypography.resolve(sansText)

        /** Long-form copy. */
        val body: FontFamily get() = ThemeTypography.resolve(sansText)

        /** Scores, clocks, timestamps — Google Sans Code; the mono option and the accessibility face land here. */
        val mono: FontFamily get() = ThemeTypography.resolveNumeral(sansCode, sansCode)

        /** The accessibility reading face — Atkinson Hyperlegible Next. */
        val dyslexia: FontFamily =
            variable(com.carteltv.tv.R.font.atkinson_hyperlegible_next, 400, 500, 600, 700, 800)
    }

    /**
     * Overscan-safe margins for the 960x540dp design canvas (Android TV layout guide): 5% of the width and height.
     * dp scales this to 720p, 1080p and 4K panels, so it is the one edge inset for every screen. Text, focus and
     * controls stay inside it; backdrops and rows may still run under it.
     */
    object Safe {
        val horizontal = 48.dp
        val vertical = 27.dp
    }

    /** Concept spacing ladder (4/8/16/24/32px) ÷ 2 for the Shield's density. */
    object Space {
        val hair = 1.dp // the seam between stacked rows, and badge micro-pad
        val xs = 2.dp
        val sm = 4.dp
        val md = 8.dp
        val lg = 12.dp
        val xl = 16.dp
        val margin = xl // page-content inset: pages pad content by this so it lands on the safe margin
        val gutter = xl // gap between cards in a rail, shelf or grid
        val cozy = 6.dp // in-card padding, chip gaps — concept 12px
    }

    /** Stable layout components shared across Home, browse screens, overlays and dialogs. */
    object Layout {
        val target: Dp = 48.dp // the minimum height of anything the remote can land on
        val control: Dp = 44.dp // square icon control inside a row
        val appOverlaySheetWidth: Dp = 120.dp
        val dialogCompact: Dp = 320.dp
        val dialogStandard: Dp = 480.dp
        val dialogWide: Dp = 680.dp

        // Page measures (docs/design/screen-grammar.md, Page): the single reading column and the indexed root's
        // rail and content. One home, so a page and its index cannot drift apart.
        val pageWidth: Dp = 720.dp
        val indexRail: Dp = 280.dp
        val indexContent: Dp = 560.dp
        val sectionGap: Dp = 24.dp

        // Shell and Stage measures: the bar's place and height, and the hero's copy column over the shelves' start.
        val barTop: Dp = 27.dp
        val barHeight: Dp = 48.dp
        val heroWidth: Dp = 520.dp
        // Home's stage is the first thing a viewer sees: give the photograph enough height to read as
        // a cover, not a strip, while leaving the first rail in view. The copy row still takes its own
        // band below the art.
        val rowsTop: Dp = 320.dp
        val leadRowsTop: Dp = 300.dp

        // Board measures (docs/design/screen-grammar.md, Board): the guide's sticky channel column, one programme
        // row, the time ruler above it and the readout line above that; the Now board's rail, lane, number and
        // mark; the Sports preview; the Multiview gutter. One home, so the variants cannot drift apart.
        val boardRail: Dp = 304.dp
        val boardLane: Dp = 56.dp
        val boardNumber: Dp = 32.dp
        val boardLogo: Dp = 36.dp
        val boardChannel: Dp = 44.dp // the channel plate's mark, in the programme panel
        val boardGridHead: Dp = 216.dp // room for a full channel name beside its number and mark, at ten feet
        val boardGridHeadLarge: Dp = 264.dp // the same column at 140% text, where the name needs more of the row
        val boardGridRow: Dp = 76.dp
        val boardGridHeader: Dp = 34.dp
        val boardReadout: Dp = 32.dp
        val boardReadoutLarge: Dp = 40.dp // the readout's second line at 140% text
        // The Scores board: one game row (two stacked sides), a team's mark, and the score column both sides' figures
        // share, so a column of scores never reflows. The row is sized for ten feet, not for a phone's ticker: two
        // 44 dp sides hold a 40 dp mark and the 36 sp scoreboard numeral (`Type.score`) that the row is built around.
        val scoreFeature: Dp = 184.dp // the live game's plate at the top of the scores board
        val scoreFeatureMark: Dp = 56.dp // the feature's crest plate and the mark that sits on it
        val scoreFeatureCrest: Dp = 44.dp
        val scoreRow: Dp = 88.dp
        val scoreCrest: Dp = 40.dp
        val scorePlate: Dp = 40.dp // a scorecell's crest plate, in the side's own colour
        val scorePlateCrest: Dp = 30.dp
        val scoreColumn: Dp = 64.dp
        val boardPreviewWidth: Dp = 270.dp
        val boardPreviewHeight: Dp = 152.dp
        val boardMultiviewGutter: Dp = 8.dp
    }

    /** Shadow depth, black only: it seats a surface over what is behind it and never tints it. */
    object Elevation {
        val focus: Dp = 10.dp // a focused card or control lifting off its row
        val pane: Dp = 18.dp // dialogs, sheets and the nav folder floating over the screen
    }

    /** Focus: the focused thing lifts (scale and shadow), brightens its surface and wears a bright border. */
    object Focus {
        val ring: Color get() = ThemeSemantics.focusRing
        val ringWidth: Dp = 3.dp // reads from across a room without a glow
        val idleWidth: Dp = 1.dp // idle hairline
        val lift: Float = 1.06f // clear feedback without colliding with siblings
        val liftHero: Float = 1.03f // full-width heroes: the least lift that still reads
        val liftCompact: Float = 1.04f // rows, small tiles — kept tight for density
        val liftPoster: Float = 1.08f // focused art lifts gently
        val liftIcon: Float = 1.06f // tiny round targets
        val pressed: Float = 0.97f // OK held down: a subtle press, not a large dip
        val hoverLift: Float = 1.02f // quiet pointer precursor
    }

    /** Motion — concept curves and durations. */
    object Motion {
        // durations, ms
        const val DUR_FAST = 150 // presses, ripples of state — concept exit
        const val DUR_MID = 200 // focus travel, scrims — concept transitions
        const val DUR_SLOW = 300 // scene entrances — concept slide/fade

        // curves
        val easeStandard = CubicBezierEasing(0.40f, 0.00f, 0.20f, 1.00f) // concept cubic-bezier(0.4,0,0.2,1)
        val easeEnter = CubicBezierEasing(0.00f, 0.00f, 0.20f, 1.00f) // ease-out — entrances
        val easeExit = CubicBezierEasing(0.40f, 0.00f, 1.00f, 1.00f) // accelerate out

        /** The one focus spring: Material 3 Expressive "default spatial" (ExpressiveMotionTokens in
         *  material3 1.5.0: damping 0.8, stiffness 380), a little give and one visible settle. */
        fun focusSpring() = spring<Float>(dampingRatio = 0.8f, stiffness = 380f)

        /** Scene fades, scrim dissolves. */
        fun <T> tweenMid() = tween<T>(DUR_MID, easing = easeStandard)

        fun <T> tweenFast() = tween<T>(DUR_FAST, easing = easeExit)

        fun <T> tweenSlow() = tween<T>(DUR_SLOW, easing = easeEnter)
    }
}
