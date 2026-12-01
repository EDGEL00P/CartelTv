package com.carteltv.tv.ui.components

import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Text
import com.carteltv.tv.ui.nav.MenuKeyHub
import com.carteltv.tv.ui.nav.ShellChrome
import com.carteltv.tv.ui.nav.barShown
import com.carteltv.tv.ui.nav.ShellStart
import com.carteltv.tv.ui.nav.ShellTop
import com.carteltv.tv.ui.theme.ThemeAccessibility
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.ThemeTypography
import com.carteltv.tv.ui.theme.controlSurface
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

// The one browsing stage: the picked card's copy on its own artwork, over shelves of flat cards.

/** A shelf's card size. Posters carry their own titles; the others are captioned below. */
internal enum class DeckShape(
    val width: Int,
    val height: Int,
) {
    POSTER(124, 186),
    WIDE(210, 118),
    TILE(150, 86),
    ;

    val captioned: Boolean get() = this != POSTER
}

internal class DeckCard(
    val key: String,
    val title: String,
    val onClick: () -> Unit,
    /**
     * False for a portrait or a still that is information only. The deck is one focus node over the shelf, so such
     * a card stays focusable (the shelf is browsed with the D-pad) but offers no Select action.
     */
    val actionable: Boolean = true,
    val subtitle: String? = null,
    val art: String? = null,
    /** Shown behind the stage while this card is picked. */
    val backdrop: String? = art,
    /** Finds the picture behind the stage for a card that has no [backdrop] to hand. */
    val loadBackdrop: (suspend () -> String?)? = null,
    val progress: Float = 0f,
    val badge: String? = null,
    val menu: (() -> Unit)? = null,
    /** The hero's synopsis, or [loadDescription] when the listing carries none. */
    val description: String? = null,
    val loadDescription: (suspend () -> String?)? = null,
    val primaryLabel: String,
    val secondaryLabel: String? = null,
    val onSecondary: (() -> Unit)? = null,
    /** What the primary button does when it is not what selecting the card does. */
    val onPrimary: (() -> Unit)? = null,
    /** Two colours washed in from the sides in place of artwork (a game's teams). */
    val wash: Pair<Color, Color>? = null,
    /** Replaces the standard title and lines above the buttons. */
    val headline: (@Composable () -> Unit)? = null,
    /** Replaces the standard artwork and caption face. */
    val face: (@Composable BoxScope.(focused: Boolean) -> Unit)? = null,
    /**
     * The contextual call-out above the hero's title: the shelf the title came from, said in caps. A card that
     * carries one, a score or facts is drawn as a billboard (see [billboard]); the rest keep the plain hero.
     */
    val eyebrow: String? = null,
    /** The title's score as its source labels it ("7.4/10"), drawn as the hero's spec tag beside the facts. */
    val score: String? = null,
    /** The title's facts in the hero's line — year, runtime or seasons, certificate — joined by the media dot. */
    val facts: List<String> = emptyList(),
    /** The title's genres, continuing the hero's facts line after the facts. */
    val genres: List<String> = emptyList(),
)

/** A card with anything to say about itself reads as a billboard; a plain card keeps the title-only hero. */
private val DeckCard.billboard: Boolean
    get() = eyebrow != null || score != null || facts.isNotEmpty() || genres.isNotEmpty()

internal class DeckRail(
    val key: String,
    val title: String,
    val shape: DeckShape,
    val cards: List<DeckCard>,
    roomy: Boolean = true,
    /** A paged listing's ask for its next page, made while the picked card nears the end of the shelf. */
    val onNearEnd: (() -> Unit)? = null,
    /** A chart shelf: a giant rank numeral stands beside each card, so the rail reads as a Top 10. */
    val ranked: Boolean = false,
) {
    /** A short shelf has room for bigger cards, unless the page's header takes it. Posters already reach the foot of the screen. */
    private val scale = if (roomy && shape != DeckShape.POSTER && cards.size <= ROOMY_CARDS) ROOMY_SCALE else 1f
    val cardWidth: Dp = (shape.width * scale).dp
    val cardHeight: Dp = (shape.height * scale).dp

    /** The whole shelf: title, cards and, where cards are captioned, the caption. Measured at the current text setting. */
    @Composable
    fun shelfHeight(captions: Boolean = true): Dp = nameBand() + cardHeight + if (captions && shape.captioned) captionBand() else ShelfFoot
}

/** A page about one title: its own lines and buttons stand in for the picked card's. */
internal class DeckLead(
    val backdrop: String?,
    /** [primary] goes on the button that takes the page's focus, [others] on every other button. */
    val content: @Composable (primary: Modifier, others: Modifier) -> Unit,
)

private const val RESTORE_WAIT_MS = 1500L
private const val SETTLE_MS = 350L

/** How long after a key press a focus change still counts as the viewer's own, not the page's own animation. */
private const val SPONTANEOUS_MS = 400L
private const val ROOMY_CARDS = 3
private const val ROOMY_SCALE = 1.25f

/** How far the picked card's picture pushes in past its frame's own lift. */
private const val ART_PUSH = 0.06f
private val NameHeight = 40.dp
private val CaptionHeight = 48.dp

/** A line of [type] at the current text setting, in dp: the ramp is `.sp`, so both the viewer's text dial and the
 *  system font scale land here, and a band measured in fixed dp would hold text taller than itself. */
@Composable
private fun lineDp(
    type: TextUnit,
    factor: Float,
): Dp = with(LocalDensity.current) { type.toDp() } * factor

/** The shelf's name band: one line of [ThemeSpec.Type.title], and never under [NameHeight]. */
@Composable
private fun nameBand(): Dp = maxOf(NameHeight, ThemeSpec.Space.cozy + lineDp(ThemeSpec.Type.title, 1.25f))

/** The caption band: the card's title line over its subtitle line, and never under [CaptionHeight]. */
@Composable
private fun captionBand(): Dp =
    maxOf(
        CaptionHeight,
        ThemeSpec.Space.cozy + lineDp(ThemeSpec.Type.micro, 1.3f) + lineDp(ThemeSpec.Type.micro, 1.27f),
    )
private val ShelfFoot = 14.dp
// The canvas breathes: a rail is a magazine section, separated from the next by more than the
// optical gap between two cards. These two values set the page's whole vertical rhythm.
private val ShelfGap = 20.dp
private val CardGap = 16.dp

/** The lane a chart numeral stands in, before its card. */
private val RankLane = 64.dp

/** The poster title sits in a bottom fade; this is the run-in above the first line, so the fade is not a hard bar. */
private val PosterScrimTop = 30.dp

/** The opening: the banner and the hero settle once, top down. The shelves are still; they do not animate in. */
private val HeroRise = 18.dp

/** How close to the end of a shelf, or of the page, a paged listing asks for more. */
private const val PAGE_AHEAD_CARDS = 6
private const val PAGE_AHEAD_RAILS = 1

/** How many cards past the right edge have their art loaded before they slide in. */
private const val PrefetchCards = 4

private val CardShape = RoundedCornerShape(ThemeSpec.Card.cornerLg)

/** The band the hero stands in, for an overlay that fills its right-hand side. */
internal val LocalDeckSelection = androidx.compose.runtime.staticCompositionLocalOf<DeckCard?> { null }
internal val DeckBannerTop = ShellTop + ThemeSpec.Space.sm
private val RowsGap = 12.dp
internal val DeckBannerHeight = ThemeSpec.Layout.rowsTop - RowsGap - DeckBannerTop

/** The share of the banner's height the hero's band may take. Past it the banner's own reading plate has nothing to
 *  stand on, so the hero's synopsis is what yields instead (see [SynopsisLines]). */
private const val BannerGiveUpCeiling = 0.45f

/** Two lines of title at 1.2 leading. */
private const val HeroTitleLines = 2.4f

/** The leading the caption and the synopsis are set at. */
private const val HeroCopyLeading = 1.2f

/** A rounding hair: the design case fits its two synopsis lines exactly, so the comparison needs one. */
private val SynopsisSlack = 0.5.dp

/**
 * The furthest the hero's copy is drawn past its design type: the app's dial and the system font scale multiplied. Past
 * it the band takes half the page at 120% x 1.3, so the copy stops growing and the rest of the dial reaches the shelves.
 */
private const val HeroTypeCeiling = 1.3f

/**
 * The scale the hero's copy is drawn at: the viewer's setting, up to [HeroTypeCeiling]. [heroCopy] measures the same
 * value, so the band and the type it holds cannot disagree about how big the copy is.
 */
@Composable
private fun heroTypeScale(): Float {
    val dial = ThemeTypography.scale
    if (dial <= 0f) return 1f
    return minOf(dial * LocalDensity.current.fontScale, HeroTypeCeiling)
}

/**
 * Draws [content] at the hero's capped type: [HeroTypeCeiling] is where the copy stops growing, in every hero form.
 * `ThemeSpec.Type` carries the app's dial inside its sp, so capping the density's font scale to `ceiling / dial` is what
 * caps the drawn text; [heroCopy] measures the same figure for the band.
 */
@Composable
private fun HeroCapped(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val ceiling = heroTypeScale()
    val dial = ThemeTypography.scale
    val cappedDensity =
        remember(density, ceiling, dial) {
            Density(density.density, if (dial > 0f) ceiling / dial else density.fontScale)
        }
    CompositionLocalProvider(LocalDensity provides cappedDensity) { content() }
}

/**
 * The hero's copy as [Hero] stacks it, at one text setting: the parts, so every band figure comes from the same place.
 * The synopsis is held apart because it is the block that flexes.
 */
private class HeroCopy(
    val padding: Dp,
    val title: Dp,
    val caption: Dp,
    val gap: Dp,
    val buttons: Dp,
    val synopsisLine: Dp,
) {
    /** Everything the copy needs before a line of synopsis. */
    val fixed: Dp get() = padding + title + caption + gap + buttons

    /** The synopsis block at [lines] lines, its spacer included. */
    fun synopsis(lines: Int): Dp = if (lines <= 0) 0.dp else ThemeSpec.Space.xs + synopsisLine * lines.toFloat()
}

/**
 * The hero's copy at the viewer's text setting and at the design one, and the two figures the band is built from. One
 * model, so the band's growth, the design's overhang and the synopsis budget cannot drift apart: they were three
 * hand-mirrored copies of the same arithmetic before.
 */
private class HeroCopyModel(
    val now: HeroCopy,
    val design: HeroCopy,
) {
    /** How much taller the copy is than at the design type: only its type grows, the padding, gap and buttons are dp. */
    val growth: Dp get() = maxOf(0.dp, now.fixed - design.fixed)

    /** What the design lets the copy reach past the band's content box: its two synopsis lines and their spacer. */
    val overhang: Dp get() = maxOf(0.dp, design.fixed + design.synopsis(2) - DeckBannerHeight)

    /** How many synopsis lines fit in [content] at the viewer's setting, 0 to 2. */
    fun synopsisLines(content: Dp): Int {
        val room = content - now.fixed + overhang + SynopsisSlack
        return when {
            room >= now.synopsis(2) -> 2
            room >= now.synopsis(1) -> 1
            else -> 0
        }
    }
}

/**
 * The copy at the viewer's setting and at the design one. The system font scale is already inside `now`: a line is
 * `type.value * fontScale`, and the design's is that less the app's own text dial, so [HeroCopyModel.growth] follows
 * both.
 */
@Composable
private fun heroCopy(): HeroCopyModel {
    val scale = ThemeTypography.scale
    val viewer = heroTypeScale()
    fun line(
        type: TextUnit,
        leading: Float,
        at: Float,
    ): Dp = ((if (scale > 0f) type.value / scale else 0f) * leading * at).dp
    fun copyAt(at: Float) =
        HeroCopy(
            padding = ThemeSpec.Space.lg * 2,
            title = line(ThemeSpec.Type.display, HeroTitleLines, at),
            caption = line(ThemeSpec.Type.meta, HeroCopyLeading, at),
            gap = ThemeSpec.Space.md,
            buttons = ThemeSpec.Layout.target,
            synopsisLine = line(ThemeSpec.Type.meta, HeroCopyLeading, at),
        )
    return HeroCopyModel(copyAt(viewer), copyAt(1f))
}

/** How much height the hero's band takes at the current text setting, bounded so the band never eats the page. */
@Composable
private fun heroGiveUp(): Dp = minOf(heroCopy().growth, DeckBannerHeight * BannerGiveUpCeiling)

/** The band the hero's copy stands in: the design band, grown by the text setting. */
@Composable
internal fun deckRowsTop(): Dp = ThemeSpec.Layout.rowsTop + heroGiveUp()

/** Home's banner: the band's growth comes out of it, so the banner's foot stays just above the copy row. */
@Composable
internal fun deckBannerHeight(): Dp = DeckBannerHeight - heroGiveUp()

/** A lead page's shelves start a step lower; they take the same growth, since the copy above them is type as well. */
@Composable
internal fun deckLeadRowsTop(): Dp = ThemeSpec.Layout.leadRowsTop + heroGiveUp()

/** How many synopsis lines the copy has room for in [content] at the viewer's setting (see [HeroCopyModel]). */
@Composable
private fun synopsisLines(content: Dp): Int = heroCopy().synopsisLines(content)

/**
 * Hero on top, rails below. The rails are one focus stop: LEFT and RIGHT move along the current rail and wrap, UP and
 * DOWN change rail, and UP from the first rail goes to the hero's buttons. [zone] remembers the place for Back.
 * Left alone, it moves by itself (see DeckLife.kt).
 */
@Composable
internal fun DeckStage(
    rails: List<DeckRail>,
    zone: String,
    entry: FocusRequester,
    modifier: Modifier = Modifier,
    entryEnabled: Boolean = true,
    resetTick: Int = 0,
    lead: DeckLead? = null,
    heroWidth: Dp = ThemeSpec.Layout.heroWidth,
    /**
     * Room kept under the top bar for a page's own row of tabs, drawn by the [overlay]. Such a page keeps focus where
     * the viewer put it when a filter empties the rails and fills them again.
     */
    topInset: Dp = 0.dp,
    /** A paged page's ask for more shelves, made while the viewer is on its last ones. */
    onNearLastRail: (() -> Unit)? = null,
    /**
     * Extra band height a page reserves for its own copy row under the overlay's banner: [rowsTop]
     * grows by it and the deck's hero copy renders in that bottom strip as a compact hero (title,
     * caption, buttons and, where the band has room, the synopsis). Zero keeps every other page as it is.
     */
    heroCopyRow: Dp = 0.dp,
    overlay: @Composable BoxScope.(downTo: FocusRequester) -> Unit = {},
) {
    val live = rails.filter { it.cards.isNotEmpty() }
    val remembered = remember { FocusMemoryStore.peek(zone) }
    // The picked card of each rail, by key, so arriving data never moves the viewer's place.
    val picked = remember { mutableStateMapOf<String, String>() }
    var railKey by remember { mutableStateOf<String?>(null) }
    val deckFocus = remember { FocusRequester() }

    val railAt = live.indexOfFirst { it.key == railKey }.coerceAtLeast(0)
    val rail = live.getOrNull(railAt)
    val cardAt = rail?.let { r -> r.cards.indexOfFirst { it.key == picked[r.key] }.coerceAtLeast(0) } ?: 0
    val card = rail?.cards?.getOrNull(cardAt)

    // Asked ahead of the end, so the next page is there before the viewer reaches it.
    LaunchedEffect(rail?.key, cardAt, rail?.cards?.size) {
        val r = rail ?: return@LaunchedEffect
        if (cardAt >= r.cards.size - PAGE_AHEAD_CARDS) r.onNearEnd?.invoke()
    }
    val moreRails by rememberUpdatedState(onNearLastRail)
    LaunchedEffect(railAt, live.size) {
        if (live.isNotEmpty() && railAt >= live.lastIndex - PAGE_AHEAD_RAILS) moreRails?.invoke()
    }

    var restored by remember { mutableStateOf(remembered == null) }
    LaunchedEffect(live.map { it.key to it.cards.size }) {
        if (restored) return@LaunchedEffect
        val rememberedKey = remembered ?: return@LaunchedEffect
        val target = live.firstOrNull { r -> r.cards.any { "${r.key}/${it.key}" == rememberedKey } } ?: return@LaunchedEffect
        railKey = target.key
        picked[target.key] = rememberedKey.removePrefix("${target.key}/")
        restored = true
        if (!ShellChrome.barFocused) deckFocus.awaitFocus(60)
    }
    // A remembered card that no longer exists must not leave the page without focus.
    LaunchedEffect(Unit) {
        if (restored) return@LaunchedEffect
        delay(RESTORE_WAIT_MS)
        if (!restored) {
            restored = true
            if (!ShellChrome.barFocused) entry.awaitFocus(60)
        }
    }
    var seenTick by remember { mutableIntStateOf(resetTick) }
    LaunchedEffect(resetTick) {
        if (resetTick != seenTick) {
            seenTick = resetTick
            picked.clear()
            railKey = null
            FocusMemoryStore.clear(zone)
        }
    }
    DisposableEffect(Unit) {
        ShellChrome.lastContentFocus = entry
        onDispose {
            if (ShellChrome.lastContentFocus === entry ||
                ShellChrome.lastContentFocus === deckFocus
            ) {
                ShellChrome.lastContentFocus = null
            }
        }
    }

    var presses by remember { mutableIntStateOf(0) }
    var inside by remember { mutableStateOf(false) }
    var heroCopyFocused by remember { mutableStateOf(false) }
    var widgetFocused by remember { mutableStateOf(false) }
    var entered by remember { mutableStateOf(false) }
    var onSecondary by remember { mutableStateOf(false) }
    var idle by remember { mutableStateOf(false) }
    val inHand by rememberUpdatedState(rail)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    // Coming back from a pushed screen the window can still be handing focus over while the restore above
    // spends its frames; if the stage holds none once it is live, take the remembered place again.
    if (remembered != null) {
        LaunchedEffect(windowFocused, restored) {
            if (windowFocused && restored && !inside && !ShellChrome.barFocused) deckFocus.awaitFocus(60)
        }
    }
    LaunchedEffect(presses, inside, windowFocused, lead == null) {
        idle = false
        if (!inside || !windowFocused || ThemeAccessibility.systemAnimationsRemoved) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(IDLE_MS)
            idle = true
            // A page about one title keeps its shelves still. So does a focused second button: the next card may not have one.
            val toured = inHand?.takeIf { lead == null && !onSecondary } ?: return@repeatOnLifecycle
            val keys = toured.cards.map { it.key }
            for (next in tourKeys(keys, picked[toured.key] ?: keys.first())) {
                delay(ROTATE_MS)
                picked[toured.key] = next
            }
        }
    }

    val wash = if (lead != null) null else card?.wash
    val art = if (lead != null) lead.backdrop else card?.backdrop
    val tint by rememberDeckTint(own = wash?.first, art = art)
    // The camera: the backdrop drifts against row travel, so the stage breathes with the focus.
    val camera =
        remember {
            androidx.compose.animation.core
                .Animatable(0f)
        }
    LaunchedEffect(railAt) {
        if (ThemeAccessibility.systemAnimationsRemoved) {
            camera.snapTo(railAt.toFloat())
        } else {
            camera.animateTo(railAt.toFloat(), tween(ThemeSpec.Motion.DUR_SLOW, easing = ThemeSpec.Motion.easeStandard))
        }
    }
    val watched =
        modifier
            .fillMaxSize()
            .onFocusChanged {
                inside = it.hasFocus
                if (it.hasFocus) entered = true
            }.onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) presses++
                false
            }

    CompositionLocalProvider(LocalDeckTint provides tint.takeIf { it != ThemeSemantics.accent }) {
        Box(watched) {
            // The overlay is drawn even with no cards, so a filter that empties the rails keeps its own focus.
            val staged = lead != null || card != null
            if (staged) {
                DeckBackdrop(
                    art,
                    wash,
                    tint,
                    drifting = idle,
                    loadKey = card?.key,
                    load = card?.loadBackdrop.takeIf { lead == null },
                )
            }
            // Runs again when the first cards land, so the stage opens with something on it.
            val arrival = key(staged) { rememberArrival() }

            val heroModifier =
                Modifier
                    .onFocusChanged { if (it.hasFocus) ShellChrome.lastContentFocus = entry }
                    .focusProperties {
                        down = if (card != null) deckFocus else FocusRequester.Cancel
                        // Up leaves for the top bar. The page's own banner (Home's carousel) sits between the two and
                        // would otherwise take the press, putting the ring on a photograph instead of a title.
                        up = if (barShown) ShellChrome.barFocus else FocusRequester.Cancel
                    }
            val secondary = heroModifier.onFocusChanged { onSecondary = it.isFocused }
            val primary =
                if (staged) {
                    heroModifier.entryFocus(
                        enabled = entryEnabled && remembered == null && !(topInset > 0.dp && entered),
                        requester = entry,
                    )
                } else {
                    heroModifier
                }
            val rowsTop = (if (lead != null) deckLeadRowsTop() else deckRowsTop()) + topInset + heroCopyRow
            // A caption band is part of its shelf's height. When it cannot stand above the screen's foot at this
            // text size, the page drops captions for every rail rather than clipping them: cards are art first,
            // and the hero copy names the focused one. It scans every shelf, never just the focused one, so focus
            // never changes the layout.
            val showCaptions =
                live.none { shelf ->
                    // A poster shelf never carries captions, so only a captioned shelf can lose one to the foot.
                    shelf.shape.captioned &&
                        rowsTop + shelf.shelfHeight() > LocalConfiguration.current.screenHeightDp.dp
                }
            // The hero's own content box: from under the bar to just above the shelves.
            val copyBox = rowsTop - RowsGap - DeckBannerTop - topInset
            // The overlay (Home's widget carousel) sits with the backdrop, under the copy: its slides run
            // full scale and the picked title and buttons compose on top of whatever the slide is showing.
            // The pane reacts to selection, not to whatever the deck happens to show: while focus lives
            // in the deck the widget adjusts to the picked card, and when it leaves - back to the nav or
            // the top bar - the season's own widgets return.
            // The selection pane yields to the widgets whenever focus is on the hero copy or the widget
            // row itself: the two information surfaces are never on stage together, fighting for meaning.
            // On Home the overlay owns the hero while the viewer is on the nav or the carousel: one surface
            // speaks at a time. A page that reserves a hero copy row keeps its copy out of the carousel's way.
            val homeStage = heroCopyRow > 0.dp
            val selection = card.takeIf { inside && !widgetFocused && (!heroCopyFocused || homeStage) }
            CompositionLocalProvider(LocalDeckSelection provides selection) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .onFocusChanged { widgetFocused = it.hasFocus }
                        .arriving(arrival, HeroRise),
                ) { overlay(deckFocus) }
            }
            // The page's banner turns by itself. A focus it takes with no key pressed is its own animation, not the
            // viewer's, so the copy takes it back. Gated on [entered]: on first composition the entry focus has not
            // landed yet, and fighting it would leave the page with no focused node at all.
            LaunchedEffect(widgetFocused) {
                if (!widgetFocused || !entered || ShellChrome.barFocused) return@LaunchedEffect
                if (SystemClock.uptimeMillis() - ShellChrome.lastKeyAt <= SPONTANEOUS_MS) return@LaunchedEffect
                withFrameNanos { }
                if (widgetFocused) entry.tryFocus()
            }
            // Sits on the shelves, so a short hero leaves the artwork above it clear. The copy stands on the picture,
            // over the backdrop's scrim, on the same margin as the shelves. With [heroCopyRow] the copy holds the
            // band's bottom strip instead, clear of the overlay's banner above it.
            Box(
                Modifier
                    .height(rowsTop - RowsGap)
                    .padding(start = ShellStart, top = DeckBannerTop + topInset)
                    .arriving(arrival, HeroRise)
                    .onFocusChanged { heroCopyFocused = it.hasFocus },
                contentAlignment = Alignment.BottomStart,
            ) {
                if (lead != null) {
                    Column(Modifier.padding(vertical = ThemeSpec.Space.lg)) {
                        lead.content(primary, heroModifier)
                    }
                } else if (card != null && rail != null) {
                    if (heroCopyRow > 0.dp) {
                        // Home: the deck's copy belongs to the focused card. While the viewer is on the nav,
                        // or has stepped into the AIO carousel, the overlay's editorial slide owns the band.
                        if ((!entered || inside) && !widgetFocused) {
                            HeroCompact(card, primary, secondary, Modifier.width(heroWidth), synopsisLines(copyBox))
                        }
                    } else if (card.billboard) {
                        BillboardHero(card, primary, secondary, Modifier.width(heroWidth), synopsisLines(copyBox))
                    } else {
                        Hero(card, primary, secondary, Modifier.width(heroWidth), synopsisLines(copyBox))
                    }
                }
            }
            // A refresh can take the hero's second button away while it holds focus (a game ending under the hero, a
            // page's data changing): the node leaves composition and focus goes with it, leaving the D-pad dead.
            // Take focus back onto the card, and clear the latch the idle tour reads.
            val secondaryShown = card?.let { it.secondaryLabel != null && it.onSecondary != null } == true
            LaunchedEffect(secondaryShown) {
                if (!secondaryShown && onSecondary) {
                    onSecondary = false
                    if (!ShellChrome.barFocused) deckFocus.tryFocus()
                }
            }
            if (card == null || rail == null) return@Box

            // One focus node over the first slot, outliving the rails that move under it.
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()

            // The rail in hand, the one just left (fading away) and the next one peeking below.
            for (i in (railAt - 1).coerceAtLeast(0)..(railAt + 1).coerceAtMost(live.lastIndex)) {
                val r = live[i]
                key(r.key) {
                    val away = i - railAt
                    val top by animateDpAsState(
                        when {
                            away < 0 -> rowsTop - nameBand()
                            away == 0 -> rowsTop
                            else -> rowsTop + rail.shelfHeight(showCaptions) + ShelfGap
                        },
                        tween(ThemeSpec.Motion.DUR_SLOW),
                        label = "railTop",
                    )
                    val alpha by animateFloatAsState(if (away < 0) 0f else 1f, tween(ThemeSpec.Motion.DUR_MID), label = "railAlpha")
                    val at = r.cards.indexOfFirst { it.key == picked[r.key] }.coerceAtLeast(0)
                    Rail(
                        r,
                        at,
                        current = away == 0,
                        focused = away == 0 && focused,
                        captions = showCaptions,
                        modifier =
                            Modifier
                                .offset { IntOffset(0, top.roundToPx()) }
                                .graphicsLayer { this.alpha = alpha },
                    )
                }
            }

            val memory = "${rail.key}/${card.key}"
            LaunchedEffect(focused, memory) {
                if (focused) {
                    // Held by key from here, so a rail arriving above does not swap the one in hand.
                    railKey = rail.key
                    FocusMemoryStore.remember(zone, memory)
                    ShellChrome.lastContentFocus = deckFocus
                }
            }
            DisposableEffect(card.menu, focused) {
                val menu = card.menu
                MenuKeyHub.set(
                    menu?.let { open ->
                        {
                            open()
                            true
                        }
                    },
                    enabled = menu != null && focused,
                )
                onDispose { MenuKeyHub.set(null, enabled = true) }
            }
            val width = animateDpAsState(rail.cardWidth, tween(ThemeSpec.Motion.DUR_MID), label = "slotW")
            val height = animateDpAsState(rail.cardHeight, tween(ThemeSpec.Motion.DUR_MID), label = "slotH")
            Box(
                Modifier
                    // The card follows its numeral lane, so the ring and the row's one click target stand on the art.
                    .offset(x = ShellStart + if (rail.ranked) RankLane else 0.dp, y = rowsTop + nameBand())
                    // Read at measure time, so a change of card size does not recompose the deck each frame.
                    .layout { measurable, constraints ->
                        val box =
                            measurable.measure(
                                constraints.constrain(Constraints.fixed(width.value.roundToPx(), height.value.roundToPx())),
                            )
                        layout(box.width, box.height) { box.place(0, 0) }
                    }.focusRequester(deckFocus)
                    .focusProperties {
                        up = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    }.onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val count = rail.cards.size
                        when (ev.key) {
                            Key.DirectionLeft -> {
                                picked[rail.key] = rail.cards[(cardAt - 1 + count) % count].key
                            }

                            Key.DirectionRight -> {
                                picked[rail.key] = rail.cards[(cardAt + 1) % count].key
                            }

                            Key.DirectionDown -> {
                                live.getOrNull(railAt + 1)?.let { railKey = it.key }
                            }

                            Key.DirectionUp -> {
                                // A head with nothing to focus leaves the press to the system's own search.
                                if (railAt > 0) {
                                    railKey = live[railAt - 1].key
                                } else if (!entry.tryFocus()) {
                                    return@onPreviewKeyEvent false
                                }
                            }

                            else -> {
                                return@onPreviewKeyEvent false
                            }
                        }
                        true
                    }.semantics { contentDescription = card.title }
                    // One focus handler for every card: swapping the modifier by card would drop focus with it.
                    .then(
                        if (card.actionable) {
                            Modifier.combinedClickableNoIndication(
                                interactionSource = interaction,
                                onLongClick = card.menu,
                                onClick = card.onClick,
                            )
                        } else {
                            // Focusable, so the shelf still browses, but no click action: Select does not read as broken
                            // and accessibility does not announce a control that does nothing.
                            Modifier.focusable(interactionSource = interaction)
                        },
                    )
                    .drawBehind {
                        if (focused) {
                            // Around the card as it stands lifted, just outside its edge.
                            val grow = (ThemeSpec.Focus.liftPoster - 1f) / 2f
                            val ring = ThemeSpec.Focus.ringWidth.toPx()
                            inset(-size.width * grow - ring / 2f, -size.height * grow - ring / 2f) {
                                val corner = CornerRadius(ThemeSpec.Card.cornerLg.toPx() + ring / 2f)
                                drawRoundRect(ThemeSemantics.focusRing, cornerRadius = corner, style = Stroke(ring))
                            }
                        }
                    }.zIndex(1f),
            )
        }
    }
}

/**
 * The picked title's art or colours behind everything. A title with no [art] asks [load] for a picture; [loadKey]
 * names the title it is asked for.
 */
@Composable
internal fun DeckBackdrop(
    art: String?,
    wash: Pair<Color, Color>?,
    tint: Color,
    drifting: Boolean,
    loadKey: Any? = null,
    load: (suspend () -> String?)? = null,
    drift: () -> Float = { 0f },
) {
    val stage = ThemeSemantics.stage
    val find by rememberUpdatedState(load)
    // Held until the viewer settles, so turning a rail does not fetch every card it passes.
    val settled by produceState(art, art, loadKey) {
        delay(SETTLE_MS)
        value = art ?: find?.let { runCatchingCancellable { it() } }
    }
    // The colours are the whole stage until a picture arrives, then only an edge to it.
    val washAlpha by animateFloatAsState(if (settled == null) 0.7f else 0.3f, tween(ThemeSpec.Motion.DUR_SLOW), label = "wash")
    Box(Modifier.fillMaxSize()) {
        // The photograph is the camera's subject: it drifts a step against row travel, so the stage
        // breathes with the focus. The value is read in the draw layer, so row moves never recompose.
        Crossfade(
            settled,
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = -drift()
                    // Over-scale, so the drift never bares an edge.
                    scaleX = 1.04f
                    scaleY = 1.04f
                }.idleDrift(drifting),
            animationSpec = tween(ThemeSpec.Motion.DUR_SLOW),
            label = "backdrop",
        ) { url ->
            if (url != null) CardArtwork(url, "", Modifier.fillMaxSize())
        }
        Box(
            Modifier.fillMaxSize().drawBehind {
                if (wash != null) {
                    drawRect(Brush.horizontalGradient(0f to wash.first.copy(alpha = washAlpha), 0.42f to Color.Transparent))
                    drawRect(Brush.horizontalGradient(0.58f to Color.Transparent, 1f to wash.second.copy(alpha = washAlpha)))
                }
                // The copy and the shelves stand on the picture itself: the scrim darkens it from the left, under the text,
                // and from the foot, under the shelves, and leaves the right of the frame clear.
                drawRect(
                    Brush.horizontalGradient(0f to stage.copy(alpha = 0.9f), 0.5f to stage.copy(alpha = 0.68f), 0.82f to Color.Transparent),
                )
                drawRect(
                    Brush.verticalGradient(
                        0.3f to Color.Transparent,
                        0.56f to stage.copy(alpha = 0.6f),
                        1f to stage.copy(alpha = 0.94f),
                    ),
                )
                // The scene's own colour, echoed under the stage as a whisper of ambient light - a trace,
                // not a wash: at full wash strength a bright photograph gilds the whole lower frame.
                drawRect(
                    Brush.verticalGradient(0.45f to Color.Transparent, 0.8f to tint.copy(alpha = 0.10f), 1f to tint.copy(alpha = 0.10f)),
                )
            },
        )
    }
}

/**
 * The buttons are the same two nodes whatever the card, so focus stays on them while the rails fill in
 * and the picked title changes under it.
 */
@Composable
private fun Hero(
    card: DeckCard,
    primary: Modifier,
    secondary: Modifier,
    modifier: Modifier,
    synopsisLines: Int,
) {
    HeroCapped {
        Column(modifier.padding(vertical = ThemeSpec.Space.lg)) {
            Column(Modifier.landing(card.key)) {
                // A headline replaces the whole copy block: a game's matchup already carries its state and
                // facts, so drawing the card's caption under it would say the same thing twice.
                val headline = card.headline
                if (headline != null) headline() else TitleBlock(card, synopsisLines)
            }
            Spacer(Modifier.height(ThemeSpec.Space.md))
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                DeckButton(card.primaryLabel, primary = true, modifier = primary, onClick = card.onPrimary ?: card.onClick)
                if (card.secondaryLabel != null && card.onSecondary != null) {
                    DeckButton(card.secondaryLabel, primary = false, modifier = secondary, onClick = card.onSecondary)
                }
            }
        }
    }
}

/** The hero as a copy-row strip: title (auto-sized, two lines at most), the card's caption under it, and
 *  the same two buttons under the copy. The strip never grows, so its synopsis draws only for the lines the band has
 *  room for and takes the overhang when it does (see [synopsisLines]). The buttons sit below rather than beside the
 *  copy so a matchup (two crests and a score) keeps its full width. */
@Composable
private fun HeroCompact(
    card: DeckCard,
    primary: Modifier,
    secondary: Modifier,
    modifier: Modifier,
    synopsisLines: Int,
) {
    HeroCapped {
        Column(
            modifier.padding(vertical = ThemeSpec.Space.sm, horizontal = ThemeSpec.Space.sm),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
        ) {
            Column(Modifier.landing(card.key)) {
                // A headline replaces the title, caption and synopsis: its own facts line is the readout, so a
                // matchup's status is not drawn a second time under it.
                val headline = card.headline
                if (headline != null) {
                    headline()
                } else {
                    AutoSizeText(
                        card.title,
                        fontSize = ThemeSpec.Type.display,
                        fontFamily = ThemeSpec.Font.display,
                        fontWeight = FontWeight.Bold,
                        color = ThemeSemantics.textPrimary,
                        // A long title (most of YouTube) shrinks before it ever ellipsizes: the strip
                        // is narrower than the old hero, and no copy on Home may lose its end.
                        minScale = 0.55f,
                        maxLines = 2,
                    )
                    // The facts line is the hero's readout line: the catalogue's year · runtime · rating, at meta size.
                    card.subtitle?.takeIf { it.isNotBlank() }?.let {
                        HeroLine(it, ThemeSemantics.textSecondary, size = ThemeSpec.Type.meta)
                    }
                    SynopsisLines(card, synopsisLines, ThemeSemantics.textSecondary)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                DeckButton(card.primaryLabel, primary = true, modifier = primary, onClick = card.onPrimary ?: card.onClick)
                if (card.secondaryLabel != null && card.onSecondary != null) {
                    DeckButton(card.secondaryLabel, primary = false, modifier = secondary, onClick = card.onSecondary)
                }
            }
        }
    }
}

/**
 * The catalogue's hero: a contextual eyebrow, the title, one facts line carrying the score tag, a line of
 * synopsis and the buttons. Every colour is a theme role and every size a rung of [ThemeSpec.Type], so the
 * billboard reads the same on every seasonal preset — only the accent under the eyebrow changes with the theme.
 * The band fits an eyebrow and a facts line, so the synopsis gives way first (one line) before the buttons do.
 */
@Composable
private fun BillboardHero(
    card: DeckCard,
    primary: Modifier,
    secondary: Modifier,
    modifier: Modifier,
    synopsisLines: Int,
) {
    HeroCapped {
        Column(
            modifier.padding(vertical = ThemeSpec.Space.sm),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        ) {
            Column(Modifier.landing(card.key)) {
                card.eyebrow?.takeIf { it.isNotBlank() }?.let {
                    DeckEyebrow(it)
                    Spacer(Modifier.height(ThemeSpec.Space.xs))
                }
                AutoSizeText(
                    card.title,
                    fontSize = ThemeSpec.Type.display,
                    fontFamily = ThemeSpec.Font.display,
                    fontWeight = FontWeight.Bold,
                    color = ThemeSemantics.onMedia,
                    minScale = 0.7f,
                    // A long title takes a second line rather than losing its end.
                    maxLines = 2,
                )
                BillboardFacts(card)
                SynopsisLines(card, synopsisLines.coerceAtMost(1), ThemeSemantics.onMediaMuted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                DeckButton(card.primaryLabel, primary = true, modifier = primary, onClick = card.onPrimary ?: card.onClick)
                if (card.secondaryLabel != null && card.onSecondary != null) {
                    DeckButton(card.secondaryLabel, primary = false, modifier = secondary, onClick = card.onSecondary)
                }
            }
        }
    }
}

/** The score tag, then the facts and genres as one media line: "8.1/10  2024 · 2h 8m · Drama". */
@Composable
private fun BillboardFacts(card: DeckCard) {
    val facts = (card.facts + card.genres).filter { it.isNotBlank() }
    val score = card.score?.takeIf { it.isNotBlank() }
    if (score == null && facts.isEmpty()) return
    Row(
        Modifier.padding(top = ThemeSpec.Space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        if (score != null) {
            Text(
                score,
                fontSize = ThemeSpec.Type.label,
                fontFamily = ThemeSpec.Font.mono,
                fontWeight = FontWeight.Bold,
                color = ThemeSemantics.onMedia,
                maxLines = 1,
                modifier =
                    Modifier
                        .clip(ThemeSpec.Card.tagShape)
                        .background(ThemeSemantics.scrimChip)
                        .border(ThemeSpec.Focus.idleWidth, ThemeSemantics.onMediaMuted, ThemeSpec.Card.tagShape)
                        .padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.xs),
            )
        }
        if (facts.isNotEmpty()) {
            Text(
                facts.joinToString(com.carteltv.tv.ui.youtube.META_SEPARATOR),
                fontSize = ThemeSpec.Type.meta,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = FontWeight.SemiBold,
                color = ThemeSemantics.onMedia,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TitleBlock(
    card: DeckCard,
    synopsisLines: Int,
) {
    AutoSizeText(
        card.title,
        fontSize = ThemeSpec.Type.display,
        fontFamily = ThemeSpec.Font.display,
        fontWeight = FontWeight.Bold,
        color = ThemeSemantics.onMedia,
        minScale = 0.7f,
        // A long title (most of YouTube) takes a second line rather than losing its end.
        maxLines = 2,
    )
    // A line the card has nothing for is left out, so the hero is as tall as what it says: an app is a name and its
    // buttons, not a name over an empty box.
    card.subtitle?.takeIf { it.isNotBlank() }?.let {
        HeroLine(it, ThemeSemantics.onMedia, size = ThemeSpec.Type.meta)
    }
    SynopsisLines(card, synopsisLines, ThemeSemantics.onMedia)
}

/**
 * The card's synopsis at [lines] lines in [color]: its own words, or the ones [DeckCard.loadDescription] fetches. The
 * lines come from the band's budget (see [synopsisLines]), down to none, so the copy keeps the overhang the design
 * draws for it instead of being clamped to the band's content box; both heroes draw through here.
 */
@Composable
private fun SynopsisLines(
    card: DeckCard,
    lines: Int,
    color: Color,
) {
    val load = card.loadDescription
    // True while a fetch is in flight. It ends whatever the fetch returns, so a title with no plot (or one whose
    // fetch failed) draws nothing rather than holding blank lines under the caption.
    var pending by remember(card.key) { mutableStateOf(card.description == null && load != null) }
    val description by produceState(card.description, card.key) {
        value = card.description
        if (value == null && load != null) {
            delay(SETTLE_MS)
            value = runCatchingCancellable { load() }
        }
        pending = false
    }
    if (lines > 0 && (!description.isNullOrBlank() || pending)) {
        Spacer(Modifier.height(ThemeSpec.Space.xs))
        // A synopsis still on its way holds its lines, so the hero does not grow when it lands.
        HeroLine(
            description.orEmpty(),
            color,
            ThemeSpec.Type.meta,
            maxLines = lines,
            minLines = if (pending) lines else 1,
        )
    }
}

private suspend fun <T> runCatchingCancellable(block: suspend () -> T): T? =
    try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: java.io.IOException) {
        // The synopsis is optional: the hero stands without it.
        null
    }

@Composable
private fun HeroLine(
    text: String,
    color: Color,
    size: TextUnit = ThemeSpec.Type.label,
    maxLines: Int = 1,
    minLines: Int = 1,
) {
    Text(
        text,
        fontSize = size,
        fontFamily = ThemeSpec.Font.broadcast,
        color = color,
        maxLines = maxLines,
        minLines = minLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun DeckEyebrow(text: String) {
    Text(
        text.uppercase(LocalLocale.current.platformLocale),
        fontSize = ThemeSpec.Type.micro,
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = FontWeight.Bold,
        letterSpacing = ThemeSpec.Type.trackCaps * 2f,
        color = LocalDeckTint.current?.let { lerp(it, ThemeSemantics.textEmphatic, 0.45f) } ?: ThemeSemantics.accentBright,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun DeckButton(
    label: String,
    primary: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    // The house control over the artwork as well: the primary rests on the accent, focus is the white key light.
    Box(
        modifier
            // A short label is still the house 48dp target once the remote lands on it.
            .heightIn(min = ThemeSpec.Layout.target)
            .controlSurface(focused, selected = primary, pressed = pressed)
            .clickableTv(interaction, onClick = onClick)
            .padding(horizontal = ThemeSpec.Space.xl),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = ThemeSpec.Type.meta,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = if (focused || primary) FontWeight.Bold else FontWeight.SemiBold,
            color = ThemeSemantics.controlInk(focused, selected = primary),
            maxLines = 1,
        )
    }
}

@Composable
private fun Rail(
    rail: DeckRail,
    at: Int,
    current: Boolean,
    focused: Boolean,
    captions: Boolean,
    modifier: Modifier,
) {
    val count = rail.cards.size
    // An unbounded cursor, so the step from the last card to the first goes one on, not all the way back.
    var cursor by remember { mutableIntStateOf(at) }
    var step = at - cursor.mod(count)
    if (step > count / 2) step -= count
    if (step < -count / 2) step += count
    val target = cursor + step
    LaunchedEffect(target) { cursor = target }
    // Changes every frame of a slide: read it only in layout and draw. Composition follows [centre].
    val position = animateFloatAsState(target.toFloat(), tween(ThemeSpec.Motion.DUR_MID), label = "along")
    val lift by animateFloatAsState(if (focused) 1f else 0f, tween(ThemeSpec.Motion.DUR_MID), label = "lift")
    val shape = rail.shape
    // A chart shelf gives every card a numeral lane before it; the pitch and the focus slot follow the same lane.
    val rankLane = if (rail.ranked) RankLane else 0.dp
    val pitch = rankLane + rail.cardWidth + CardGap
    // As many as reach the right edge; a short rail is not repeated to fill it.
    val after = minOf(count - 1, ((LocalConfiguration.current.screenWidthDp.dp - ShellStart) / pitch).toInt())
    val before = if (count > 1) 1 else 0
    val centre by remember(position) { derivedStateOf { position.value.roundToInt() } }
    val prefetch =
        (0..minOf(after + if (current) PrefetchCards else 0, count - 1)).mapNotNull { step ->
            val card = rail.cards[(centre + step).mod(count)]
            card.art?.takeIf { card.face == null && it.isNotBlank() }
        }
    if (prefetch.isNotEmpty()) PrefetchArt(prefetch, rail.cardWidth, rail.cardHeight)

    Box(modifier.fillMaxWidth().height(rail.shelfHeight(captions))) {
        // A shelf title is an editorial masthead: a short accent tick gives it a place on the page
        // before the rail starts, without another filled control competing with the artwork.
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = ShellStart, top = ThemeSpec.Space.cozy, end = ThemeSpec.Safe.horizontal),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(15.dp)
                    .background(ThemeSemantics.accent),
            )
            Spacer(Modifier.width(ThemeSpec.Space.md))
            Text(
                rail.title,
                fontSize = ThemeSpec.Type.title,
                fontFamily = ThemeSpec.Font.display,
                fontWeight = FontWeight.SemiBold,
                color = ThemeSemantics.onMedia,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            // The section rule carries the eye from the title to the edge of the shelf, the way an
            // editorial divider does; it stays visual only, so a long title still ellipsizes first.
            Spacer(Modifier.width(ThemeSpec.Space.lg))
            Box(
                Modifier
                    .width(64.dp)
                    .height(ThemeSpec.Space.hair)
                    .background(ThemeSemantics.onMedia.copy(alpha = 0.24f)),
            )
        }
        for (slot in centre - before..centre + after) {
            val index = slot.mod(count)
            val card = rail.cards[index]
            key(slot) {
                fun offset() = slot - position.value

                fun near() = (1f - abs(offset())).coerceAtLeast(0f)
                Column(
                    Modifier
                        .offset(x = ShellStart, y = nameBand())
                        .layout { measurable, constraints ->
                            val column = measurable.measure(constraints)
                            layout(column.width, column.height) { column.place(0, 0, zIndex = near()) }
                        }.width(rankLane + rail.cardWidth)
                        .graphicsLayer {
                            val d = offset()
                            translationX = d * pitch.toPx()
                            // A card leaving to the left fades rather than sliding off the screen.
                            val edge = (1f + d).coerceIn(0f, 1f)
                            // When this rail holds focus, siblings recede so the picked card owns the eye.
                            val recede = 1f - 0.22f * lift * (1f - near())
                            alpha = edge * recede
                        },
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        if (rail.ranked) RankNumeral(index + 1, rail.cardHeight)
                        Box(
                            Modifier
                                .size(rail.cardWidth, rail.cardHeight)
                                .graphicsLayer {
                                    val picked = near() * lift
                                    val s = 1f + (ThemeSpec.Focus.liftPoster - 1f) * picked
                                    scaleX = s
                                    scaleY = s
                                    // The picked card rises off its shelf as well as growing.
                                    shadowElevation = ThemeSpec.Elevation.focus.toPx() * picked
                                    this.shape = CardShape
                                }.clip(CardShape)
                                .background(ThemeSemantics.surfaceRaised),
                        ) {
                            val face = card.face
                            if (face !=
                                null
                            ) {
                                face(current && slot == centre)
                            } else {
                                ArtFace(card, poster = shape == DeckShape.POSTER) { near() * lift }
                            }
                            card.badge?.let { Badge(it) }
                            if (card.progress > 0f) Progress(card.progress)
                        }
                    }
                    if (captions && shape.captioned) {
                        Caption(
                            card,
                            Modifier
                                .padding(start = rankLane)
                                .graphicsLayer { translationY = ThemeSpec.Space.cozy.toPx() * near() * lift },
                        )
                    }
                }
            }
        }
    }
}

/** The chart numeral: a display figure as tall as the shelf allows, set against the card's left edge. */
@Composable
private fun RankNumeral(
    rank: Int,
    height: Dp,
) {
    Box(
        Modifier.width(RankLane).height(height).padding(end = ThemeSpec.Space.xs),
        contentAlignment = Alignment.BottomEnd,
    ) {
        AutoSizeText(
            rank.toString(),
            fontSize = ThemeSpec.Type.temperature,
            fontFamily = ThemeSpec.Font.display,
            fontWeight = FontWeight.Black,
            color = ThemeSemantics.onMedia.copy(alpha = 0.9f),
            letterSpacing = ThemeSpec.Type.trackHeadline,
            minScale = 0.5f,
        )
    }
}

/** A captioned card's two lines under its art. Shared with the horizon title page, so a card is one implementation. */
@Composable
internal fun Caption(
    card: DeckCard,
    modifier: Modifier,
) {
    Column(modifier.fillMaxWidth().padding(top = ThemeSpec.Space.cozy)) {
        val titleSize = ThemeSpec.Type.micro
        Text(
            card.title,
            fontSize = titleSize,
            lineHeight = ThemeSpec.Type.leading(titleSize, 1.3f),
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.SemiBold,
            color = ThemeSemantics.onMedia,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!card.subtitle.isNullOrBlank()) {
            val subSize = ThemeSpec.Type.micro
            Text(
                card.subtitle,
                fontSize = subSize,
                lineHeight = ThemeSpec.Type.leading(subSize, 1.27f),
                fontFamily = ThemeSpec.Font.broadcast,
                color = ThemeSemantics.onMediaMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** How far in a title is: the shared resume bar along the card's foot, inside its frame. */
@Composable
private fun BoxScope.Progress(progress: Float) {
    TileProgress(progress, Modifier.align(Alignment.BottomStart))
}

/** A card's face: its art, pushed in as it is picked, with the poster's own title only when no art can carry it. */
@Composable
internal fun BoxScope.ArtFace(
    card: DeckCard,
    poster: Boolean,
    /** How picked the card is, 0 to 1, read as it is drawn: the picture pushes in inside its frame. */
    picked: () -> Float,
) {
    // A poster carries its own title, so one is written on it only when there is no picture to carry it.
    var missing by remember(card.art) { mutableStateOf(card.art.isNullOrBlank()) }
    val pushed =
        Modifier.fillMaxSize().graphicsLayer {
            val s = 1f + ART_PUSH * picked()
            scaleX = s
            scaleY = s
        }
    // A boxed card's caption and the failure plate already name it; only a poster with its art in place
    // relies on the art's own description.
    CardArtwork(
        card.art,
        card.title,
        pushed,
        onFailed = { missing = true },
        contentDescription = if (poster && !missing) card.title else null,
    )
    if (poster && missing) PosterTitle(card.title, card.subtitle)
}

@Composable
private fun BoxScope.PosterTitle(
    title: String,
    subtitle: String?,
) {
    Column(
        Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, ThemeSemantics.stage.copy(alpha = 0.9f))))
            .padding(start = ThemeSpec.Space.md, end = ThemeSpec.Space.md, top = PosterScrimTop, bottom = ThemeSpec.Space.lg),
    ) {
        val titleSize = ThemeSpec.Type.label
        Text(
            title,
            fontSize = titleSize,
            lineHeight = ThemeSpec.Type.leading(titleSize, 1.25f),
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.onMedia,
            style = TextStyle(shadow = ThemeSemantics.onMediaShadow),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            val subSize = ThemeSpec.Type.micro
            Text(
                subtitle,
                fontSize = subSize,
                lineHeight = ThemeSpec.Type.leading(subSize, 1.26f),
                fontFamily = ThemeSpec.Font.broadcast,
                color = ThemeSemantics.onMediaMuted,
                style = TextStyle(shadow = ThemeSemantics.onMediaShadow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BoxScope.Badge(text: String) {
    TileBadge(text, Modifier.align(Alignment.TopStart))
}
