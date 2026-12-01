package com.carteltv.tv.ui.nav
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.ui.components.ControlInset
import com.carteltv.tv.ui.components.IDLE_MS
import com.carteltv.tv.ui.components.idleDrift
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.components.scrollEdgeFade
import com.carteltv.tv.ui.theme.CartelBackdrop
import com.carteltv.tv.ui.theme.LocalInScreenScaffold
import com.carteltv.tv.ui.theme.ThemeAccessibility
import com.carteltv.tv.ui.theme.ThemeManager
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusScaleState
import com.carteltv.tv.ui.theme.focusSurface
import kotlinx.coroutines.delay

/**
 * The standard content padding for a dock page: one step above the first row, and a full gutter of bleed
 * below so the last row runs off screen instead of stopping short.
 */
val PagePadding =
    PaddingValues(
        start = ThemeSpec.Space.margin,
        end = ThemeSpec.Safe.horizontal,
        top = ThemeSpec.Space.md,
        bottom = ThemeSpec.Space.margin,
    )

/**
 * The one frame for every section page: backdrop, the inset under the top bar, then the page.
 * The bar already names the section and carries the clock and actions, so a page has no header of its own;
 * it brings its own grid or list with [PagePadding].
 */
@Composable
internal fun ScreenPage(
    modifier: Modifier = Modifier,
    /** A page whose first row runs to the top edge (a full-bleed billboard) skips the overscan inset. */
    bleedTop: Boolean = false,
    /** The same page also pays its own start gutter: with no shell inset it lines copy up on [ThemeSpec.Safe.horizontal]. */
    bleedStart: Boolean = false,
    content: @Composable () -> Unit,
) {
    ScreenScaffold(bleedTop = bleedTop, bleedStart = bleedStart) {
        // With the global bar hidden (YouTube Music) nothing else holds the left edge off the screen, so the frame adds
        // what the page's own gutter lacks to reach the safe margin.
        val railless = if (ShellChrome.barHidden) ThemeSpec.Safe.horizontal - ThemeSpec.Space.margin else 0.dp
        Box(modifier.fillMaxSize().padding(start = railless)) { content() }
    }
}

/**
 * The one sub-navigation row, for [SubNavTab]s and the chips beside them. Labels sit on the page gutter (the row starts
 * a [ControlInset] early, so pills open into the margin), the row is one focus group that remembers its place, and an
 * edge that can scroll further fades out rather than slicing a label, the way tvOS truncates a long tab bar.
 */
@Composable
internal fun PageChipRow(
    modifier: Modifier = Modifier,
    gutter: Dp = ThemeSpec.Space.margin,
    content: LazyListScope.() -> Unit,
) {
    val state = rememberLazyListState()
    LazyRow(
        modifier.scrollEdgeFade(state).restoreRowFocus(),
        state = state,
        contentPadding =
            PaddingValues(
                // The row starts a ControlInset early so its first pill opens into the margin, but a page that already
                // pads its own start asks for gutter 0, and the shift must not cross zero: a negative padding throws.
                start = (gutter - ControlInset).coerceAtLeast(0.dp),
                end = ThemeSpec.Safe.horizontal,
                top = ThemeSpec.Space.xs,
                bottom = ThemeSpec.Space.cozy,
            ),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** True once the screen has been left alone for [IDLE_MS]: a page drifts its own artwork by it, as the frame drifts its photo. */
internal val LocalScreenIdle = compositionLocalOf { false }

/**
 * Whether the shell draws the seasonal wallpaper for a route. Only a Stage keeps it, and only as the art
 * fallback behind a title with no picture; Home's banner and Weather's sky own their art, and a Shelf,
 * Board or Page sits on the floor. The route matrix in `docs/design/screen-grammar.md` owns the mapping.
 */
internal val Route.showsWallpaper: Boolean
    get() =
        when (this) {
            Route.ProviderVod, Route.Movies, Route.SeriesBrowse, Route.Discover,
            is Route.Meta, is Route.Movie, is Route.Series, -> true
            Route.Home, Route.Search, Route.Settings, Route.LiveTv, Route.Scores, Route.Weather,
            Route.Guide, Route.YouTube, Route.YouTubeMusic, Route.Recents,
            Route.Library, Route.Login, Route.Browser, is Route.Player, -> false
        }

/**
 * Frame for every top-level section: themed backdrop and the screen under the top bar.
 * Content runs to the bottom edge so rows bleed off screen instead of being cut at the overscan line.
 *
 * A screen whose first row should run under an inset passes [bleedTop] or [bleedStart]: the frame then
 * leaves that edge alone, and the screen keeps the overscan as its own content padding.
 */
@Composable
internal fun ScreenScaffold(
    bleedTop: Boolean = false,
    bleedStart: Boolean = false,
    content: @Composable () -> Unit,
) {
    // Left alone on a screen, its photo drifts the way the deck's artwork does.
    var presses by remember { mutableIntStateOf(0) }
    var inside by remember { mutableStateOf(false) }
    var idle by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(presses, inside, windowFocused) {
        idle = false
        if (!inside || !windowFocused || ThemeAccessibility.systemAnimationsRemoved) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(IDLE_MS)
            idle = true
        }
    }
    val watched =
        Modifier
            .fillMaxSize()
            .onFocusChanged { inside = it.hasFocus }
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) presses++
                false
            }
    val wallpaper = Nav.current.showsWallpaper
    Box(watched) {
        if (wallpaper) StageWallpaper(idle) else Box(Modifier.fillMaxSize().background(ThemeSemantics.stage))
        AmbientRoom()
        Column(
            Modifier.fillMaxSize().padding(
                start = if (ShellChrome.barHidden || bleedStart) 0.dp else ShellInsetStart,
                top = if (bleedTop) 0.dp else ShellTop,
            ),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                CompositionLocalProvider(
                    LocalInScreenScaffold provides true,
                    LocalScreenIdle provides idle,
                ) { content() }
            }
        }
    }
}

/**
 * The room every screen stands in. Two low, wide pools of the theme's light fall from the top-right and
 * rise from the bottom-left; a soft lens vignette then seats the content in the middle. It is painted over
 * artwork as well as flat stage, so a photo gets the same graded, cinematic depth as a list.
 *
 * Alpha is deliberately below the threshold of a visible tint: it should never compete with a poster or
 * make a title harder to read, only keep large empty areas from reading as a dead black field.
 */
@Composable
private fun AmbientRoom() {
    val accent = ThemeSemantics.accent
    val signature = ThemeSemantics.signature
    val floor = ThemeSemantics.stage
    Box(
        Modifier.fillMaxSize().drawBehind {
            drawRect(
                Brush.radialGradient(
                    listOf(accent.copy(alpha = 0.085f), Color.Transparent),
                    center = Offset(size.width * 0.82f, -size.height * 0.04f),
                    radius = size.width * 0.62f,
                ),
            )
            drawRect(
                Brush.radialGradient(
                    listOf(signature.copy(alpha = 0.06f), Color.Transparent),
                    center = Offset(size.width * 0.06f, size.height * 1.02f),
                    radius = size.width * 0.56f,
                ),
            )
            drawRect(
                Brush.radialGradient(
                    listOf(Color.Transparent, Color.Transparent, floor.copy(alpha = 0.32f)),
                    center = Offset(size.width * 0.5f, size.height * 0.48f),
                    radius = size.maxDimension * 0.78f,
                ),
            )
        },
    )
}

/**
 * A Stage's fallback art: the sharp wallpaper with the one theme handover, so a season change reads as a
 * single cinematic move. Only a Stage composes it; a Shelf, Board or Page never pays for the animation.
 */
@Composable
private fun StageWallpaper(idle: Boolean) {
    val theme = ThemeManager.current
    val reducedMotion = ThemeAccessibility.systemAnimationsRemoved
    val settle =
        remember(theme, reducedMotion) {
            androidx.compose.animation.core
                .Animatable(if (reducedMotion) 1f else 0f)
        }
    LaunchedEffect(theme, reducedMotion) {
        if (reducedMotion) {
            settle.snapTo(1f)
        } else {
            settle.animateTo(
                1f,
                androidx.compose.animation.core
                    .tween(ThemeSpec.Motion.DUR_SLOW, easing = ThemeSpec.Motion.easeEnter),
            )
        }
    }
    CartelBackdrop(
        photoModifier =
            Modifier.idleDrift(idle).graphicsLayer {
                val at = settle.value
                scaleX = 1f + 0.04f * (1f - at)
                scaleY = 1f + 0.04f * (1f - at)
                alpha = at
            },
    )
}

/** The card surface for rows and tiles: [focusSurface] at the standard corner under the house focus lift. */
@Composable
fun Modifier.cardSurface(
    focused: Boolean,
    lift: Float = ThemeSpec.Focus.liftCompact,
    // A card's resting edge is the hairline, so tiles read as crisp boxes over the backdrop, not floating art.
    idle: Color = ThemeSemantics.hairline,
    pressed: Boolean = false,
): Modifier =
    this
        .focusLift(focusScaleState(focused, lift, pressed))
        .focusSurface(focused, RoundedCornerShape(ThemeSpec.Card.cornerLg), idle)
