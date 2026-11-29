package com.carteltv.tv.ui.theme

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import com.carteltv.tv.R
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay

/*
 * Design system in three tiers: ThemePrimitives holds the raw concept tokens and is referenced only by
 * ThemeSemantics, the semantic roles feature code imports. ThemeSpec adds component and motion constants.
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

/* ── THE APPEARANCE (Liquid Glass dark) ──
   Light ink on a dark stage; glass is a genuinely translucent dark tint (42–62%) over a
   backdrop-blurred copy of the stage (broadcastSurface / Haze), so colour behind a panel
   frosts and ghosts through instead of vanishing behind charcoal. Legibility comes from
   the blur, not opacity; reduceTransparency restores near-solid surfaces. */
object NeutralPrimitives {
    val stageBottom = Color(0xFF000000) // pure-black stage floor
    val ink = Color(0xFFFFFFFF) // text over artwork — pure white
    val ink2 = Color(0xFFB3B3B3) // muted ink over artwork; on themed surfaces use the preset's NeutralTones
}

object ThemeSemantics {
    private fun glass(base: Color): Color = if (ThemeAccessibility.reduceTransparency) base.copy(alpha = maxOf(base.alpha, 0.96f)) else base

    // Preset hue tints every glass tier, strongest where focus lands, so a theme is visible
    // in the material itself and not only in badges and rings.
    private fun tinted(
        base: Color,
        amount: Float,
    ): Color = lerp(base, accent, amount).copy(alpha = base.alpha)

    private val neutrals: NeutralTones get() = BroadcastThemes.current.value.neutrals

    private fun focusedGlass(): Color = tinted(neutrals.glassFocus, 0.20f)

    // Veils are the preset's own ground at a given opacity, so a fade over artwork ends in exactly the stage colour.
    private fun veil(alpha: Float): Color = stage.copy(alpha = alpha)

    // stage
    val stage: Color get() = BroadcastThemes.current.value.canvasPrimary // every screen's floor

    // Glass surfaces: translucent dark over whatever the backdrop draws, so content
    // behind tints them — a smoked window, not an opaque panel.
    val panel: Color get() = glass(neutrals.glass) // resting glass — cards, rows, chips, in the preset's tinted neutral
    val scrim: Color get() = veil(0.30f) // glass over media
    val scrimModal: Color get() = veil(0.70f) // THE dialog veil
    val hairline: Color get() = neutrals.hairline // dividers, idle strokes

    // typography pigments
    val textPrimary: Color get() = neutrals.ink
    val textInverse: Color get() = BroadcastThemes.current.value.onAccent // readable ink on an accent fill
    val textEmphatic: Color get() = neutrals.ink // focused, read-aloud moments
    val textSecondary: Color get() = neutrals.ink2 // subtitles, idle nav tabs
    val textTertiary: Color get() = neutrals.ink3 // counts, captions

    // Ink for text laid directly on artwork or a light scrim, whatever the surface around it is.
    val onMedia: Color = NeutralPrimitives.ink
    val onMediaMuted: Color = NeutralPrimitives.ink2
    val onMediaInk: Color get() = NeutralPrimitives.stageBottom
    val chip: Color get() = panel // idle chip / pill fill

    // The floating panel's two stops: the preset's accent washed through white at the lit top and the stage below.
    val panelTop: Color get() = glass(lerp(Color.White, accent, 0.26f).copy(alpha = 0.14f))
    val panelBottom: Color get() = glass(lerp(stage, accent, 0.22f).copy(alpha = 0.64f))
    val scrimDeep: Color get() = veil(0.45f) // bottom-of-tile / top-of-screen anchor
    val scrimChip: Color get() = veil(0.30f) // badge over artwork
    val progressTrack = ThemePrimitives.trackWhite // resume-bar track
    val numeral: Color get() = neutrals.ink2 // numerals, chrome rules

    // House accents read through the selected broadcast theme so a selection repaints
    // every semantic color reader without changing feature call sites.
    val accent: Color get() = BroadcastThemes.current.value.accentPrimary // selection, ribbons, brand
    val accentBright: Color get() = BroadcastThemes.current.value.accentBright
    val accentShadow: Color get() = BroadcastThemes.current.value.accentShadow

    /**
     * The preset's accent as a lit two-stop fill (brand mark, focused top title) under [textInverse] ink. Dark-ink
     * presets light the top edge; white-ink presets deepen the bottom instead, so the ink keeps its contrast.
     */
    val accentFill: List<Color>
        get() =
            if (BroadcastThemes.current.value.onAccent == Color.Black) {
                listOf(accentBright, accent)
            } else {
                listOf(accent, lerp(accent, Color.Black, 0.22f))
            }
    val signature: Color get() = BroadcastThemes.current.value.signature // the broadcaster's second brand colour
    val highlight: Color get() = BroadcastThemes.current.value.highlight // its third tone: pinstripes and key light
    val win: Color get() = BroadcastThemes.current.value.win // a settled result, shown beside the dimmed loser
    private val tag: Color get() = BroadcastThemes.current.value.secondary // the look's second colour, readable on the stage
    val gold: Color get() = tag // premium tag — recommendation ribbons
    val info: Color get() = tag // info values and data marks
    val warning: Color get() = BroadcastThemes.current.value.warning // warnings
    val sports: Color get() = tag // live sports urgency

    // signals
    val danger: Color get() = BroadcastThemes.current.value.danger // alarms, destructive
    val live: Color get() = accent // LIVE badges and clocks follow the active preset

    /** Ground under scorebugs, widgets and empty artwork: the stage lifted a little toward the signature. */
    val mediaInk: Color get() = BroadcastThemes.current.value.let { lerp(it.canvasPrimary, it.signature, 0.12f) }
    val cornerRed = ThemePrimitives.cornerRed // head-to-head corners
    val cornerBlue = ThemePrimitives.cornerBlue
    val focusRing: Color get() = BroadcastThemes.current.value.focusRingTint
    val focusGlow: Color get() = BroadcastThemes.current.value.focusGlowTint

    // ── surface ladder: translucent rest, focused, raised and deep glass ──
    val surface2: Color get() = glass(tinted(neutrals.glassStrong, 0.08f)) // cards on panels, list wells
    val surface3: Color get() = glass(neutrals.modal) // modals, sheets — deep glass
    val surface4: Color get() = glass(tinted(neutrals.glassStrong, 0.08f)) // floating chrome: tooltips, flyouts
    val surfaceModal: Color get() = glass(neutrals.modal)
    val surfaceRest: Color get() = panel
    val surfaceFocus: Color get() = glass(focusedGlass())
    val surfaceSelected: Color get() = glass(tinted(neutrals.glassStrong, 0.14f))
    val surfaceRaised: Color get() = glass(tinted(neutrals.glassStrong, 0.08f))
    val surfaceFloat: Color get() = glass(neutrals.modal)
    val scrimBase: Color get() = scrimModal
    val success: Color get() = BroadcastThemes.current.value.win
    val softEdge: Color get() = hairline

    // One state language for every focusable pill, chip, tab and button: focus is the white key light,
    // selection is the network accent, rest is glass with a hairline rim. Focus outranks selection.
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

object ThemeSpec {
    /** Corner radii — modern 2026 geometry: soft cards and panels, tight chips. */
    object Card {
        val cornerSm: Dp = 8.dp // small tiles, stream rows
        val corner: Dp = 12.dp // glass cards — soft enough to read as a pane, not a tile
        val cornerLg: Dp = 20.dp // panels, modals and floating glass panes
        val pill: Dp = 24.dp // status badges, action pills — reads as a capsule at control height
    }

    /** Type scale for a 10-foot screen (the Shield lays out 960dp wide at 1080p). It follows Android TV's own
     *  ramp — a row title where tv-material sets titleLarge, body text at its bodyLarge, nothing under 12sp —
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
        private const val BASE_MICRO = 12f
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

        /** Tight headline setting for display caps; tracked setting for eyebrow/label caps. Both follow the scale. */
        val trackHeadline get() = (-0.5f * ThemeTypography.scale).sp
        val trackCaps get() = (1.5f * ThemeTypography.scale).sp

        /** A line height that follows a size the caller already scaled, so leading never drifts from its text. */
        fun leading(size: androidx.compose.ui.unit.TextUnit, factor: Float = 1.2f): androidx.compose.ui.unit.TextUnit =
            (size.value * factor).sp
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
        val onboardingWidth: Dp = 720.dp
        val onboardingTopInset: Dp = 96.dp
        val onboardingButtonPadding: Dp = 34.dp
        val appOverlaySheetWidth: Dp = 120.dp
        val dialogCompact: Dp = 320.dp
    }

    /** Glass material constants: backdrop blur, rim and pane elevation. */
    object Glass {
        val rimWidth: Dp = 1.dp // glass border width
        val blurRadius: Dp = 20.dp // frosted-glass backdrop blur (Haze / RenderEffect)
        const val noiseFactor: Float = 0.02f // faint grain so large panes do not band
        val paneElevation: Dp = 18.dp // floating panes: dialogs, player deck, nav folder
        const val rimTopAlpha: Float = 0.38f // specular rim, top edge
        const val rimBottomAlpha: Float = 0.05f // rim where the pane meets the backdrop
        val panelRadius: Dp = 22.dp // header, hero copy and shelves
        const val panelRimTopAlpha: Float = 0.55f
        const val panelRimBottomAlpha: Float = 0.28f
    }

    /** Focus constants. A crisp white core carries the indicator; the accent glow
     *  (concept --focus-glow-color) blooms behind the surface. */
    object Focus {
        val ring: Color get() = ThemeSemantics.focusRing
        val glow: Color get() = ThemeSemantics.focusGlow
        val ringWidth: Dp = 2.dp // readable white focus at ten feet
        val idleWidth: Dp = 1.dp // idle hairline
        val lift: Float = 1.06f // clear feedback without colliding with siblings
        val liftHero: Float = 1.02f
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
        const val STAGGER = 100 // per-section entrance delay — concept page load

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

/**
 * The focus executables: every ephemeral D-pad indicator routes through these. Selection (accent)
 * stays at call sites; it is identity, not focus.
 *
 * Ring only — for sites that manage their own transform and glow.
 * Focused = the crisp white ring. Idle keeps whatever hairline the caller asked for.
 */
fun Modifier.focusRing(
    focused: Boolean,
    shape: Shape,
    idle: Color = Color.Transparent,
): Modifier =
    if (focused) {
        border(ThemeSpec.Focus.ringWidth, ThemeSpec.Focus.ring, shape)
    } else {
        border(ThemeSpec.Focus.idleWidth, idle, shape)
    }

/**
 * THE shared focus scale. One spring, one curve, house-wide.
 * Usage: `val sc = focusScaleState(focused)` then `.focusLift(sc)`. The animated value is only read
 * in the draw layer, so the spring does not recompose the tile on every frame.
 */
@Composable
fun focusScaleState(
    focused: Boolean,
    lift: Float = ThemeSpec.Focus.lift,
    pressed: Boolean = false,
): State<Float> {
    val view = androidx.compose.ui.platform.LocalView.current
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        // Skip the first pass so tiles composed already-focused stay silent; honours the system sound-effects setting.
        if (focused && settled &&
            com.carteltv.tv.data.preferences.AppPreferences.focusSounds
        ) {
            view.playSoundEffect(android.view.SoundEffectConstants.NAVIGATION_DOWN)
        }
        settled = true
    }
    return if (ThemeAccessibility.systemAnimationsRemoved) {
        // No spring: focus lifts land instantly instead of animating.
        remember(focused, pressed) {
            mutableStateOf(
                if (pressed) {
                    ThemeSpec.Focus.pressed
                } else if (focused) {
                    lift
                } else {
                    1f
                },
            )
        }
    } else {
        animateFloatAsState(
            targetValue =
                if (pressed) {
                    ThemeSpec.Focus.pressed
                } else if (focused) {
                    lift
                } else {
                    1f
                },
            animationSpec = ThemeSpec.Motion.focusSpring(),
            label = "focusScale",
        )
    }
}

/** The capsule every control wears: [ThemeSemantics.controlFill] over the house compact lift, with the
 *  hairline rim only at rest. Pair its content with [ThemeSemantics.controlInk]. */
@Composable
fun Modifier.controlSurface(
    focused: Boolean,
    selected: Boolean = false,
    pressed: Boolean = false,
    rest: Color = ThemeSemantics.surfaceRest,
): Modifier =
    this
        .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed))
        .clip(CircleShape)
        .background(ThemeSemantics.controlFill(focused, selected, rest))
        .border(ThemeSpec.Focus.idleWidth, if (focused || selected) Color.Transparent else ThemeSemantics.hairline, CircleShape)

/** Applies [focusScaleState] in the draw layer; the State is read there, never in composition. */
fun Modifier.focusLift(scale: State<Float>): Modifier =
    graphicsLayer {
        val s = scale.value
        scaleX = s
        scaleY = s
    }

/** Backdrop-blur source for glass, provided by ScreenScaffold / StagedScreen / the player.
 *  Null outside those hosts (dialog host, screenshot harnesses): glass falls back to its tint. */
val LocalGlassBackdrop = androidx.compose.runtime.staticCompositionLocalOf<HazeState?> { null }

/** Specular rim: bright where light catches the top edge, dissolving down the sides. */
fun glassRimBrush(): Brush =
    Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = ThemeSpec.Glass.rimTopAlpha),
            Color.White.copy(alpha = 0.10f),
            Color.White.copy(alpha = ThemeSpec.Glass.rimBottomAlpha),
        ),
    )

/** A floating panel catches light along both rims, so its edge reads over any artwork. */
private fun panelRimBrush(): Brush =
    Brush.verticalGradient(
        0f to Color.White.copy(alpha = ThemeSpec.Glass.panelRimTopAlpha),
        0.12f to Color.White.copy(alpha = 0.10f),
        0.88f to Color.White.copy(alpha = 0.08f),
        1f to Color.White.copy(alpha = ThemeSpec.Glass.panelRimBottomAlpha),
    )

/** The in-page panel of the house glass: the header, the hero's copy and each shelf. No shadow, which would show
 *  through the translucent fill. */
fun Modifier.glassPanel(shape: Shape = RoundedCornerShape(ThemeSpec.Glass.panelRadius)): Modifier =
    clip(shape)
        .background(Brush.verticalGradient(listOf(ThemeSemantics.panelTop, ThemeSemantics.panelBottom)))
        .border(ThemeSpec.Glass.rimWidth, panelRimBrush(), shape)
        .glassLight()

/** The glass fill itself: a Haze backdrop blur where a source is provided, else the tint.
 *  [fill] is the tint over the frost; reduceTransparency forces the near-solid fallback. */
@Composable
internal fun Modifier.glassFill(
    fill: Color,
    blur: Boolean,
): Modifier {
    val hazeState = LocalGlassBackdrop.current
    return if (blur && hazeState != null && !ThemeAccessibility.reduceTransparency) {
        this.hazeEffect(
            state = hazeState,
            style =
                HazeStyle(
                    backgroundColor = ThemeSemantics.stage,
                    tint = HazeTint(fill),
                    blurRadius = ThemeSpec.Glass.blurRadius,
                    noiseFactor = ThemeSpec.Glass.noiseFactor,
                    fallbackTint = HazeTint(fill.copy(alpha = maxOf(fill.alpha, 0.85f))),
                ),
        )
    } else {
        val topAlpha = if (ThemeAccessibility.reduceTransparency) 0.98f else fill.alpha
        // An opaque fill is a request for no see-through at all, so it does not thin toward the bottom.
        val bottomAlpha =
            when {
                ThemeAccessibility.reduceTransparency -> 0.96f
                fill.alpha >= 1f -> 1f
                else -> (fill.alpha * 0.88f).coerceAtLeast(0.18f)
            }
        this.background(Brush.verticalGradient(listOf(fill.copy(alpha = topAlpha), fill.copy(alpha = bottomAlpha))))
    }
}

/**
 * THE card surface: frosted glass over the stage — backdrop blur plus a translucent tint,
 * a specular rim, and on focus the white ring and accent glow bloom.
 * Depth comes from the frost and the rim, never from an opaque repaint.
 */
@Composable
fun Modifier.broadcastSurface(
    focused: Boolean,
    shape: Shape,
    idle: Color = Color.Transparent,
    halo: Boolean = true,
    /** Dense list rows draw a solid ring while focused and go without the card finish; null means a card. */
    ringWidth: Dp? = null,
    /** Real backdrop blur, for surfaces floating over a registered backdrop source
     *  (see [glassBackdropSource]). In-content cards leave this off: their tint ghosts
     *  whatever is directly behind them, and a Haze pane would only frost the stage. */
    blur: Boolean = false,
): Modifier {
    val fill = if (focused) ThemeSemantics.surfaceFocus else ThemeSemantics.surfaceRest
    val glow = ThemeSemantics.focusGlow
    // A card is seated on its shadow and takes a pass of light when focus lands (see CARD FINISH below).
    val card = ringWidth == null
    return this
        // No elevation shadow: it would show through the translucent fill. Shadow and halo are drawn outside the shape.
        .then(if (card) Modifier.cardDepth(shape) else Modifier)
        .then(if (focused && halo) Modifier.drawBehind { halo(glow, cornerOf(shape)) } else Modifier)
        .clip(shape)
        .glassFill(fill, blur)
        .then(
            when {
                focused -> Modifier.border(ThemeSpec.Focus.ringWidth, ThemeSpec.Focus.ring, shape)
                idle != Color.Transparent -> Modifier.border(ThemeSpec.Focus.idleWidth, idle, shape)
                else -> Modifier.border(ThemeSpec.Glass.rimWidth, glassRimBrush(), shape)
            },
        ).then(if (focused && ringWidth != null) Modifier.border(ringWidth, ThemeSpec.Focus.ring, shape) else Modifier)
        .then(if (card) Modifier.focusSheen(focused) else Modifier)
        .glassLight()
}

/** A floating glass pane: dialogs, sheets, the nav folder and other chrome that floats
 *  over content rather than sitting in a rail. Heavier shadow, modal tint, same frost. Where nothing can
 *  blur what is behind it (below Android 12, or no backdrop source) the pane is solid, so page text never
 *  reads through it. */
@Composable
fun Modifier.glassPane(
    shape: Shape,
    fill: Color = ThemeSemantics.surfaceFloat,
    elevation: Dp = ThemeSpec.Glass.paneElevation,
): Modifier {
    val frosted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocalGlassBackdrop.current != null
    return this
        .shadow(elevation, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.55f), spotColor = Color.Black.copy(alpha = 0.55f))
        .clip(shape)
        .glassFill(if (frosted) fill else fill.copy(alpha = 1f), blur = true)
        .border(ThemeSpec.Glass.rimWidth, panelRimBrush(), shape)
        .glassLight()
}

/* ═══════════════ CARD FINISH ═══════════════
   What a card wears beyond its glass: a shadow that seats it on its shelf, a bloom of light round it
   when focus lands, and one pass of light across its face. All of it is drawn outside composition. */

private const val HALO_RINGS = 18
private const val HALO_PEAK = 0.62f
private const val SHADE_RINGS = 6
private const val SHADE_PEAK = 0.30f
private const val SHEEN_MS = 700
private const val SHEEN_ALPHA = 0.30f

/** Focus rests this long before the light crosses, so a held key passes over cards without setting it off. */
private const val SHEEN_WAIT_MS = 220L

/** [shape]'s corner radius at this size, for the rings drawn round it. */
internal fun DrawScope.cornerOf(shape: Shape): Float =
    (shape.createOutline(size, layoutDirection, this) as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f

/** Rings stepping out from a shape of corner [radius], each one's strength given by how far out it stands (0 to 1). */
private inline fun DrawScope.rings(
    count: Int,
    pitch: Float,
    radius: Float,
    color: (Float) -> Color,
) {
    for (i in 0 until count) {
        val out = (i + 0.5f) * pitch
        drawRoundRect(
            color(i / count.toFloat()),
            topLeft = Offset(-out, -out),
            size = Size(size.width + out * 2, size.height + out * 2),
            cornerRadius = CornerRadius(radius + out),
            // A little wider than the pitch, so neighbours meet without a seam.
            style = Stroke(pitch * 1.2f),
        )
    }
}

/** The light round a focused shape of corner [radius]: a bloom in [color], brightest at the edge, drawn only outside it. */
internal fun DrawScope.halo(
    color: Color,
    radius: Float,
) = rings(HALO_RINGS, 1.dp.toPx(), radius) { out -> color.copy(alpha = HALO_PEAK * (1f - out) * (1f - out)) }

/** Seats a card on its shelf with a soft dark edge. It stays outside [shape], so it never shows through glass. */
fun Modifier.cardDepth(shape: Shape): Modifier =
    drawBehind {
        rings(SHADE_RINGS, 1.5.dp.toPx(), cornerOf(shape)) { out -> Color.Black.copy(alpha = SHADE_PEAK * (1f - out) * (1f - out)) }
    }

/**
 * How far the pass of light has crossed a card: it runs 0 to 1 once focus has rested, and stays at 1, where nothing
 * is drawn, otherwise. [key] restarts it for a focus stop whose card changes under it.
 */
@Composable
internal fun sheenPass(
    focused: Boolean,
    key: Any? = null,
): State<Float> {
    val pass = remember { Animatable(1f) }
    LaunchedEffect(focused, key) {
        pass.snapTo(1f)
        if (focused && !ThemeAccessibility.systemAnimationsRemoved) {
            delay(SHEEN_WAIT_MS)
            pass.snapTo(0f)
            pass.animateTo(1f, tween(SHEEN_MS, easing = ThemeSpec.Motion.easeStandard))
        }
    }
    return pass.asState()
}

/** One pass of light across a card's face as focus lands on it. Goes after the clip. */
@Composable
fun Modifier.focusSheen(focused: Boolean): Modifier {
    val pass = sheenPass(focused)
    return drawWithContent {
        drawContent()
        sheen(pass.value)
    }
}

/** The pass of light itself: a leaning band of white that crosses the drawn area left to right as [pass] runs 0 to 1. */
internal fun DrawScope.sheen(pass: Float) {
    if (pass <= 0f || pass >= 1f) return
    val lean = 0.4f
    val band = maxOf(size.width * 0.45f, 48.dp.toPx())
    // The band spans this much of x + lean * y, the measure the gradient runs along.
    val span = band * (1f + lean * lean)
    val x = -span + (size.width + size.height * lean + span) * pass
    drawRect(
        Brush.linearGradient(
            0f to Color.Transparent,
            0.5f to Color.White.copy(alpha = SHEEN_ALPHA),
            1f to Color.Transparent,
            start = Offset(x, 0f),
            end = Offset(x + band, band * lean),
        ),
    )
}

/** Neutral glass light: a specular wash along the top edge, drawn after the content. */
fun Modifier.glassLight(): Modifier =
    drawWithContent {
        drawContent()
        val band = 6.dp.toPx()
        drawRect(
            brush =
                Brush.verticalGradient(
                    listOf(ThemeSemantics.textPrimary.copy(alpha = 0.16f), Color.Transparent),
                    startY = 0f,
                    endY = band,
                ),
            size = Size(size.width, band),
        )
    }

/** Kept as the shared call site for every tile and row; the material is the glass tier ladder. */
@Composable
fun Modifier.glassSurface(
    focused: Boolean,
    shape: Shape,
    idle: Color = Color.Transparent,
    halo: Boolean = true,
    ringWidth: Dp? = null,
    blur: Boolean = false,
): Modifier = broadcastSurface(focused, shape, idle, halo, ringWidth, blur)

/** Registers this content as a backdrop that [glassPane] / blurred glass frosts over.
 *  Put it on full-bleed artwork and stage washes — never on the glass itself. No-op
 *  outside a host that provides a backdrop (dialog host, harnesses). */
@Composable
fun Modifier.glassBackdropSource(): Modifier {
    val state = LocalGlassBackdrop.current ?: return this
    return this.hazeSource(state = state)
}

/* ═══════════════ ENTRANCE CHOREOGRAPHY ═══════════════
   Scenes rise once: fade 15%→100% with a gentle ascent.
   Sections stagger by ThemeSpec.Motion.STAGGER per index.
   Plays once per mount; re-runs naturally on screen re-entry.   */

@Composable
fun Modifier.enterScene(delayMs: Int = 0): Modifier {
    // System "remove animations" (ANIMATOR_DURATION_SCALE == 0): scenes appear settled, no fade or ascent.
    if (ThemeAccessibility.systemAnimationsRemoved) return this
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { } // paint one settled frame first
        if (delayMs > 0) delay(delayMs.toLong())
        entered = true
    }
    val t by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = ThemeSpec.Motion.tweenSlow(),
        label = "enterScene",
    )
    return graphicsLayer {
        alpha = 0.15f + 0.85f * t
        translationY = (1f - t) * 16f
        transformOrigin = TransformOrigin(0.5f, 0f)
    }
}

@Composable
fun CartelTheme(content: @Composable () -> Unit) {
    val broadcastTheme = BroadcastThemes.current.value
    // Every slot is set explicitly from ThemeSemantics, so the constructor's defaults never surface.
    val colorScheme =
        darkColorScheme(
            primary = ThemeSemantics.accent,
            onPrimary = ThemeSemantics.textInverse,
            primaryContainer = ThemeSemantics.accentShadow,
            onPrimaryContainer = ThemeSemantics.textEmphatic,
            background = ThemeSemantics.stage,
            onBackground = ThemeSemantics.textPrimary,
            surface = ThemeSemantics.panel,
            onSurface = ThemeSemantics.textPrimary,
            surfaceVariant = ThemeSemantics.surface2,
            onSurfaceVariant = ThemeSemantics.textSecondary,
            secondary = ThemeSemantics.accentBright,
            onSecondary = ThemeSemantics.textInverse,
            secondaryContainer = ThemeSemantics.surface3,
            onSecondaryContainer = ThemeSemantics.textPrimary,
            tertiary = ThemeSemantics.accentBright,
            onTertiary = ThemeSemantics.textInverse,
            error = ThemeSemantics.danger,
            onError = Color.White,
            border = ThemeSemantics.softEdge,
            borderVariant = ThemeSemantics.hairline,
            scrim = ThemeSemantics.scrimModal,
        )
    // The type hierarchy: Outfit carries display, headline, title, card titles, labels and body;
    // scores and clocks pick JetBrains Mono per call site.
    val base = androidx.tv.material3.Typography()
    val slab = ThemeSpec.Font.display
    val face = ThemeSpec.Font.broadcast
    val typography =
        androidx.tv.material3.Typography(
            displayLarge =
                base.displayLarge.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            displayMedium =
                base.displayMedium.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            displaySmall =
                base.displaySmall.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            headlineLarge =
                base.headlineLarge.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            headlineMedium =
                base.headlineMedium.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            headlineSmall =
                base.headlineSmall.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            titleLarge =
                base.titleLarge.copy(
                    fontFamily = slab,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                ),
            titleMedium = base.titleMedium.copy(fontFamily = face, fontWeight = FontWeight.SemiBold),
            titleSmall = base.titleSmall.copy(fontFamily = face, fontWeight = FontWeight.SemiBold),
            bodyLarge = base.bodyLarge.copy(fontFamily = ThemeSpec.Font.body),
            bodyMedium = base.bodyMedium.copy(fontFamily = ThemeSpec.Font.body),
            bodySmall = base.bodySmall.copy(fontFamily = ThemeSpec.Font.body),
            labelLarge = base.labelLarge.copy(fontFamily = face, fontWeight = FontWeight.Bold, letterSpacing = ThemeSpec.Type.trackCaps),
            labelMedium = base.labelMedium.copy(fontFamily = face, fontWeight = FontWeight.Bold, letterSpacing = ThemeSpec.Type.trackCaps),
            labelSmall = base.labelSmall.copy(fontFamily = face, fontWeight = FontWeight.Bold, letterSpacing = ThemeSpec.Type.trackCaps),
        )
    MaterialTheme(
        colorScheme = colorScheme,
        typography = typography,
        // Text with no style of its own would fall back to the platform face; this keeps every screen on Outfit.
        content = {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.tv.material3.LocalTextStyle provides
                    androidx.tv.material3.LocalTextStyle.current.merge(
                        androidx.compose.ui.text
                            .TextStyle(fontFamily = ThemeSpec.Font.body),
                    ),
            ) { BroadcastThemeProvider(broadcastTheme, content) }
        },
    )
}

/** True inside ScreenScaffold, which already draws the backdrop, header and navigation bar. */
val LocalInScreenScaffold = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Stage backdrop: the active scheme's photograph. Screens layer their own artwork over it. */
@Composable
fun CartelBackdrop(
    modifier: Modifier = Modifier,
    photoModifier: Modifier = Modifier,
) {
    if (LocalInScreenScaffold.current) return
    ThemeAmbience(LocalBroadcastTheme.current, modifier.fillMaxSize(), photoModifier = photoModifier)
}
