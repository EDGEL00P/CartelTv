package com.carteltv.tv.ui.components

import androidx.compose.ui.platform.LocalLocale
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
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
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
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
import com.carteltv.tv.ui.nav.ShellStart
import com.carteltv.tv.ui.nav.ShellTop
import com.carteltv.tv.ui.theme.ThemeAccessibility
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.cardDepth
import com.carteltv.tv.ui.theme.glassLight
import com.carteltv.tv.ui.theme.glassPanel
import com.carteltv.tv.ui.theme.glassRimBrush
import com.carteltv.tv.ui.theme.halo
import com.carteltv.tv.ui.theme.sheen
import com.carteltv.tv.ui.theme.sheenPass
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

// The one browsing stage: a hero panel for the picked card over stacked glass shelves of flat cards.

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
)

internal class DeckRail(
    val key: String,
    val title: String,
    val shape: DeckShape,
    val cards: List<DeckCard>,
) {
    /** A short shelf has room for bigger cards. Posters already reach the foot of the screen. */
    private val scale = if (shape != DeckShape.POSTER && cards.size <= ROOMY_CARDS) ROOMY_SCALE else 1f
    val cardWidth: Dp = (shape.width * scale).dp
    val cardHeight: Dp = (shape.height * scale).dp

    /** The whole shelf: title, cards and, where cards are captioned, the caption. */
    val shelfHeight: Dp get() = NameHeight + cardHeight + if (shape.captioned) CaptionHeight else ShelfFoot
}

/** A page about one title: its own lines and buttons stand in for the picked card's. */
internal class DeckLead(
    val backdrop: String?,
    /** [primary] goes on the button that takes the page's focus, [others] on every other button. */
    val content: @Composable (primary: Modifier, others: Modifier) -> Unit,
)

private const val RESTORE_WAIT_MS = 1500L
private const val SETTLE_MS = 350L
private const val ROOMY_CARDS = 3
private const val ROOMY_SCALE = 1.25f

/** How far the picked card's picture pushes in past its frame's own lift. */
private const val ART_PUSH = 0.06f
private val RowsTop = 276.dp

/** A [DeckLead] says more than a card's hero does, so its shelves start lower. */
private val LeadRowsTop = 300.dp
private val NameHeight = 40.dp
private val CaptionHeight = 48.dp
private val ShelfFoot = 14.dp
private val ShelfGap = 10.dp
private val CardGap = 12.dp

/** The opening: the banner and hero settle first, then each shelf a beat after the one above it. */
private val HeroRise = 18.dp
private val ShelfRise = 36.dp
private const val SHELF_LATE = 0.2f
private const val SHELF_STAGGER = 0.15f

/** How many cards past the right edge have their art loaded before they slide in. */
private const val PrefetchCards = 4

/** Hero copy and shelves start outside the text margin, and their padding brings the text back to [ShellStart]. */
private val HeroInset = 36.dp
private val ShelfInset = 28.dp
private val HeroWidth = 520.dp
private val CardShape = RoundedCornerShape(12.dp)
private val PanelShape = RoundedCornerShape(ThemeSpec.Glass.panelRadius)

/** Where a bannered stage's one panel sits, for the overlay that fills its right-hand side. */
internal val DeckBannerInset = HeroInset
internal val DeckBannerTop = ShellTop + ThemeSpec.Space.sm
internal val DeckBannerHeight = RowsTop - 12.dp - DeckBannerTop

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
    heroWidth: Dp = HeroWidth,
    /** The hero shares one full-width panel with the [overlay] instead of standing on its own. */
    bannered: Boolean = false,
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

    var restored by remember { mutableStateOf(remembered == null) }
    LaunchedEffect(live.map { it.key to it.cards.size }) {
        if (restored) return@LaunchedEffect
        val target = live.firstOrNull { r -> r.cards.any { "${r.key}/${it.key}" == remembered } } ?: return@LaunchedEffect
        railKey = target.key
        picked[target.key] = remembered!!.removePrefix("${target.key}/")
        restored = true
        if (!ShellChrome.barFocused) deckFocus.awaitFocus()
    }
    // A remembered card that no longer exists must not leave the page without focus.
    LaunchedEffect(Unit) {
        if (restored) return@LaunchedEffect
        delay(RESTORE_WAIT_MS)
        if (!restored) {
            restored = true
            if (!ShellChrome.barFocused) entry.awaitFocus()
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
    var onSecondary by remember { mutableStateOf(false) }
    var idle by remember { mutableStateOf(false) }
    val inHand by rememberUpdatedState(rail)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val windowFocused = LocalWindowInfo.current.isWindowFocused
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
    val watched =
        modifier
            .fillMaxSize()
            .onFocusChanged { inside = it.hasFocus }
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) presses++
                false
            }

    CompositionLocalProvider(LocalDeckTint provides tint.takeIf { it != ThemeSemantics.accent }) {
        Box(watched) {
            // The overlay is drawn even with no cards, so a filter that empties the rails keeps its own focus.
            val staged = lead != null || card != null
            if (staged) {
                DeckBackdrop(art, wash, tint, drifting = idle, loadKey = card?.key, load = card?.loadBackdrop.takeIf { lead == null })
            }
            // Runs again when the first cards land, so the stage opens with something on it.
            val arrival = key(staged) { rememberArrival() }

            val heroModifier =
                Modifier
                    .onFocusChanged { if (it.hasFocus) ShellChrome.lastContentFocus = entry }
                    .focusProperties { down = if (card != null) deckFocus else FocusRequester.Cancel }
            val secondary = heroModifier.onFocusChanged { onSecondary = it.isFocused }
            val primary =
                if (staged) {
                    heroModifier.entryFocus(
                        enabled = entryEnabled && remembered == null,
                        requester = entry,
                    )
                } else {
                    heroModifier
                }
            val rowsTop = if (lead != null) LeadRowsTop else RowsTop
            if (bannered) {
                Box(
                    Modifier
                        .padding(start = DeckBannerInset, top = DeckBannerTop, end = DeckBannerInset)
                        .fillMaxWidth()
                        .height(DeckBannerHeight)
                        .arriving(arrival, HeroRise)
                        .glassPanel(PanelShape),
                )
            }
            // Sits on the shelves, so a short hero leaves the artwork above it clear.
            Box(
                Modifier.height(rowsTop - 12.dp).padding(start = HeroInset, top = DeckBannerTop).arriving(arrival, HeroRise),
                contentAlignment = Alignment.BottomStart,
            ) {
                if (lead != null) {
                    Column(Modifier.glassPanel(PanelShape).padding(horizontal = 16.dp, vertical = 10.dp)) {
                        lead.content(primary, heroModifier)
                    }
                } else if (card != null && rail != null) {
                    Hero(
                        card,
                        primary,
                        secondary,
                        Modifier.width(heroWidth).then(if (bannered) Modifier else Modifier.glassPanel(PanelShape)),
                    )
                }
            }
            Box(Modifier.fillMaxSize().arriving(arrival, HeroRise)) { overlay(deckFocus) }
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
                            away < 0 -> rowsTop - 40.dp
                            away == 0 -> rowsTop
                            else -> rowsTop + rail.shelfHeight + ShelfGap
                        },
                        tween(300),
                        label = "railTop",
                    )
                    val alpha by animateFloatAsState(if (away < 0) 0f else 1f, tween(250), label = "railAlpha")
                    val at = r.cards.indexOfFirst { it.key == picked[r.key] }.coerceAtLeast(0)
                    Rail(
                        r,
                        at,
                        current = away == 0,
                        focused = away == 0 && focused,
                        modifier =
                            Modifier
                                .offset { IntOffset(0, top.roundToPx()) }
                                .graphicsLayer { this.alpha = alpha }
                                .arriving(arrival, ShelfRise, SHELF_LATE + SHELF_STAGGER * away.coerceAtLeast(0)),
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
            val width = animateDpAsState(rail.cardWidth, tween(220), label = "slotW")
            val height = animateDpAsState(rail.cardHeight, tween(220), label = "slotH")
            // The light crosses each card the viewer comes to rest on, the idle tour's included.
            val light = sheenPass(focused, memory)
            Box(
                Modifier
                    .offset(x = ShellStart, y = rowsTop + NameHeight)
                    // The ring opens with the shelf it stands on.
                    .arriving(arrival, ShelfRise, SHELF_LATE)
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
                                if (railAt > 0) railKey = live[railAt - 1].key else entry.requestFocus()
                            }

                            else -> {
                                return@onPreviewKeyEvent false
                            }
                        }
                        true
                    }.semantics { contentDescription = card.title }
                    // One handler for every card: swapping the modifier by card would drop focus with it.
                    .combinedClickableNoIndication(interactionSource = interaction, onLongClick = card.menu, onClick = card.onClick)
                    .drawBehind {
                        if (focused) {
                            // Around the card as it stands lifted.
                            val grow = (ThemeSpec.Focus.liftPoster - 1f) / 2f
                            inset(-size.width * grow, -size.height * grow) {
                                val corner = CornerRadius(13.dp.toPx())
                                halo(tint, corner.x)
                                val pass = light.value
                                if (pass > 0f && pass < 1f) {
                                    clipPath(Path().apply { addRoundRect(RoundRect(size.toRect(), corner)) }) { sheen(pass) }
                                }
                                drawRoundRect(ThemeSemantics.focusRing, cornerRadius = corner, style = Stroke(2.dp.toPx()))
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
) {
    val stage = ThemeSemantics.stage
    val cast by rememberDayCast()
    val find by rememberUpdatedState(load)
    // Held until the viewer settles, so turning a rail does not fetch every card it passes.
    val settled by produceState(art, art, loadKey) {
        delay(SETTLE_MS)
        value = art ?: find?.let { runCatchingCancellable { it() } }
    }
    Crossfade(settled, Modifier.idleDrift(drifting), animationSpec = tween(450), label = "backdrop") { url ->
        if (url != null) CardArtwork(url, "", Modifier.fillMaxSize().pushIn())
    }
    // The colours are the whole stage until a picture arrives, then only an edge to it.
    val washAlpha by animateFloatAsState(if (settled == null) 0.7f else 0.3f, tween(450), label = "wash")
    Box(
        Modifier.fillMaxSize().drawBehind {
            if (wash != null) {
                drawRect(Brush.horizontalGradient(0f to wash.first.copy(alpha = washAlpha), 0.42f to Color.Transparent))
                drawRect(Brush.horizontalGradient(0.58f to Color.Transparent, 1f to wash.second.copy(alpha = washAlpha)))
            }
            // Light: the panels carry the contrast, so the artwork stays full-bleed.
            drawRect(Brush.horizontalGradient(0f to stage.copy(alpha = 0.65f), 0.6f to stage.copy(alpha = 0.10f)))
            drawRect(Brush.verticalGradient(0.35f to Color.Transparent, 1f to stage.copy(alpha = 0.70f)))
            drawRect(Brush.verticalGradient(0.4f to Color.Transparent, 1f to tint.copy(alpha = 0.28f)))
            drawRect(cast)
        },
    )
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
) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Column(Modifier.landing(card.key)) {
            val headline = card.headline
            if (headline != null) headline() else TitleBlock(card)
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

@Composable
private fun TitleBlock(card: DeckCard) {
    val description by produceState(card.description, card.key) {
        value = card.description
        if (value == null && card.loadDescription != null) {
            delay(SETTLE_MS)
            value = runCatchingCancellable { card.loadDescription.invoke() }
        }
    }
    AutoSizeText(
        card.title,
        fontSize = ThemeSpec.Type.display,
        fontFamily = ThemeSpec.Font.display,
        fontWeight = FontWeight.Bold,
        color = ThemeSemantics.onMedia,
        minScale = 0.7f,
    )
    HeroLine(card.subtitle.orEmpty(), ThemeSemantics.onMedia)
    Spacer(Modifier.height(ThemeSpec.Space.xs))
    HeroLine(description.orEmpty(), ThemeSemantics.onMedia, ThemeSpec.Type.meta, maxLines = 2)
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
) {
    Text(
        text,
        fontSize = size,
        fontFamily = ThemeSpec.Font.broadcast,
        color = color,
        maxLines = maxLines,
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
    val glow = LocalDeckTint.current ?: ThemeSemantics.accent
    Text(
        label,
        fontSize = ThemeSpec.Type.meta,
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = if (focused || primary) FontWeight.Bold else FontWeight.SemiBold,
        color = if (focused) ThemeSemantics.onMediaInk else ThemeSemantics.onMedia,
        maxLines = 1,
        modifier =
            modifier
                .drawBehind { if (focused) halo(glow, size.height / 2f) }
                .clip(CircleShape)
                .background(if (focused) ThemeSemantics.textEmphatic else ThemeSemantics.signature.copy(alpha = 0.15f))
                .border(1.dp, if (focused) ThemeSemantics.textEmphatic else ThemeSemantics.hairline, CircleShape)
                .clickableNoIndication(interaction, onClick)
                .padding(horizontal = 20.dp, vertical = 7.dp),
    )
}

@Composable
private fun Rail(
    rail: DeckRail,
    at: Int,
    current: Boolean,
    focused: Boolean,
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
    val position = animateFloatAsState(target.toFloat(), tween(260), label = "along")
    val lift by animateFloatAsState(if (focused) 1f else 0f, tween(ThemeSpec.Motion.DUR_MID), label = "lift")
    val shape = rail.shape
    val pitch = rail.cardWidth + CardGap
    // As many as reach the right edge; a short rail is not repeated to fill it.
    val after = minOf(count - 1, ((LocalConfiguration.current.screenWidthDp.dp - ShellStart) / pitch).toInt())
    val before = if (count > 1) 1 else 0
    val centre by remember(position) { derivedStateOf { position.value.roundToInt() } }
    if (current) {
        val next =
            (after + 1..minOf(after + PrefetchCards, count - 1)).mapNotNull { step ->
                val card = rail.cards[(centre + step).mod(count)]
                card.art?.takeIf { card.face == null && it.isNotBlank() }
            }
        PrefetchArt(next, rail.cardWidth, rail.cardHeight)
    }

    Box(modifier.fillMaxWidth().height(rail.shelfHeight)) {
        // Runs off the right edge: the rail goes on.
        Box(Modifier.fillMaxSize().offset(x = ShelfInset).glassPanel(PanelShape))
        Row(
            Modifier.fillMaxWidth().padding(start = ShellStart, top = ThemeSpec.Space.cozy, end = ThemeSpec.Safe.horizontal),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                rail.title,
                fontSize = ThemeSpec.Type.title,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = FontWeight.SemiBold,
                color = ThemeSemantics.onMedia,
                maxLines = 1,
            )
            if (current) {
                Text(
                    "${at + 1} / $count",
                    fontSize = ThemeSpec.Type.micro,
                    fontFamily = ThemeSpec.Font.broadcast,
                    color = ThemeSemantics.onMediaMuted,
                    style = TextStyle(fontFeatureSettings = TABULAR),
                )
            }
        }
        for (slot in centre - before..centre + after) {
            val card = rail.cards[slot.mod(count)]
            key(slot) {
                fun offset() = slot - position.value

                fun near() = (1f - abs(offset())).coerceAtLeast(0f)
                Column(
                    Modifier
                        .offset(x = ShellStart, y = NameHeight)
                        .layout { measurable, constraints ->
                            val column = measurable.measure(constraints)
                            layout(column.width, column.height) { column.place(0, 0, zIndex = near()) }
                        }.width(rail.cardWidth)
                        .graphicsLayer {
                            val d = offset()
                            translationX = d * pitch.toPx()
                            // A card leaving to the left fades rather than sliding off the screen.
                            alpha = (1f + d).coerceIn(0f, 1f)
                        },
                ) {
                    Box(
                        Modifier
                            .size(rail.cardWidth, rail.cardHeight)
                            .graphicsLayer {
                                val s = 1f + (ThemeSpec.Focus.liftPoster - 1f) * near() * lift
                                scaleX = s
                                scaleY = s
                            }.cardDepth(CardShape)
                            .clip(CardShape)
                            .background(ThemeSemantics.surface2)
                            .border(ThemeSpec.Glass.rimWidth, glassRimBrush(), CardShape)
                            .glassLight(),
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
                    if (shape.captioned) {
                        Caption(card, Modifier.graphicsLayer { translationY = 6.dp.toPx() * near() * lift })
                    }
                }
            }
        }
    }
}

@Composable
private fun Caption(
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
            val subSize = ThemeSpec.Type.between(11f)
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

@Composable
private fun BoxScope.Progress(progress: Float) {
    Box(
        Modifier
            .align(
                Alignment.BottomStart,
            ).padding(
                horizontal = 10.dp,
                vertical = 8.dp,
            ).fillMaxWidth()
            .height(3.dp)
            .clip(CircleShape)
            .background(ThemeSemantics.onMedia.copy(alpha = 0.3f)),
    ) {
        Box(Modifier.fillMaxWidth(progress.coerceAtMost(1f)).fillMaxHeight().background(ThemeSemantics.accent))
    }
}

@Composable
private fun BoxScope.ArtFace(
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
    CardArtwork(card.art, card.title, pushed, onFailed = { missing = true })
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
            .padding(start = 10.dp, end = 10.dp, top = 30.dp, bottom = 11.dp),
    ) {
        val titleSize = ThemeSpec.Type.micro
        Text(
            title,
            fontSize = titleSize,
            lineHeight = ThemeSpec.Type.leading(titleSize, 1.25f),
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.onMedia,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            val subSize = ThemeSpec.Type.between(9.5f)
            Text(
                subtitle,
                fontSize = subSize,
                lineHeight = ThemeSpec.Type.leading(subSize, 1.26f),
                fontFamily = ThemeSpec.Font.broadcast,
                color = ThemeSemantics.onMediaMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BoxScope.Badge(text: String) {
    Text(
        text,
        fontSize = ThemeSpec.Type.between(9f),
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = FontWeight.Black,
        color = ThemeSemantics.onMedia,
        maxLines = 1,
        modifier =
            Modifier
                .align(
                    Alignment.TopStart,
                ).padding(
                    8.dp,
                ).clip(RoundedCornerShape(4.dp))
                .background(ThemeSemantics.mediaInk.copy(alpha = 0.72f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
