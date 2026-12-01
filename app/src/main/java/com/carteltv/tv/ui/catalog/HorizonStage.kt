package com.carteltv.tv.ui.catalog

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.carteltv.tv.ui.components.ArtFace
import com.carteltv.tv.ui.components.Caption
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.DeckButton
import com.carteltv.tv.ui.components.DeckCard
import com.carteltv.tv.ui.components.DeckRail
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.FocusMemoryStore
import com.carteltv.tv.ui.components.RailFocusLine
import com.carteltv.tv.ui.components.SectionTitle
import com.carteltv.tv.ui.components.TileBadge
import com.carteltv.tv.ui.components.TileProgress
import com.carteltv.tv.ui.components.combinedClickableNoIndication
import com.carteltv.tv.ui.components.entryFocus
import com.carteltv.tv.ui.components.focusZLift
import com.carteltv.tv.ui.components.keyFocusTarget
import com.carteltv.tv.ui.components.railWrapItem
import com.carteltv.tv.ui.components.railWrapToStart
import com.carteltv.tv.ui.components.rememberKeyFocusRegistry
import com.carteltv.tv.ui.components.rememberRailWrapState
import com.carteltv.tv.ui.components.restoreKeyFocus
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.components.scrollEdgeFade
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.nav.ShellChrome
import com.carteltv.tv.ui.nav.barShown
import com.carteltv.tv.ui.nav.cardSurface
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.launch

/*
 * The horizon title page, composition 2 of docs/design/premium-reference-canvases.md.
 *
 * The head is the composition: a 3:1 banner under the bar, a hard seam on the canvas' shelf line, the poster hanging
 * across the seam, the controls on the artwork's eye line, and the copy on flat floor beneath. That head fills the
 * page — its foot is the poster's at y = 506 — so the shelves cannot also start on it. They follow it, in the page's
 * own scroll, which is what the reference does and the only arrangement where the composition and the episodes both
 * exist. Pressing Down from the controls brings the first shelf up; Up off the first shelf returns to them.
 *
 * Focus is the shell's contract, not a new one: the primary control takes the entry focus, every card is registered
 * under the same `${rail}/${card}` key the deck used, and Back from the player reopens the shelf and the card the
 * viewer left on.
 */

/** The banner's foot: the composition's horizon seam, on the canvas' shelf line. */
private val Seam = ThemeSpec.Layout.rowsTop

/** The plate at 2x the shelf poster, so the seam cuts it in half — the composition's one break of the grid. */
private val PosterWidth = (DeckShape.POSTER.width * 2).dp
private val PosterHeight = (DeckShape.POSTER.height * 2).dp

/** The plate's top: the seam minus half its height, which is 134 on the 960 x 540 canvas. */
private val PosterY = Seam - PosterHeight / 2

/** The action bar's left edge: the plate's right plus one gutter, 312 on the canvas. */
private val ActionsX = ThemeSpec.Safe.horizontal + PosterWidth + ThemeSpec.Space.xl

/** The action bar's top: one 48 dp row whose foot lands 14 dp under the seam, so it sits at the artwork's eye line. */
private val ActionsY = 286.dp

/** Where the copy column starts: under the seam, one gutter below it. */
private val BodyTop = Seam + ThemeSpec.Space.xl

/** The head's foot: the plate's. The copy band reserves the same height, so the shelves start on one line. */
private val HeadFoot = PosterY + PosterHeight
private val BodyMin = HeadFoot - BodyTop

/** Vertical headroom a poster shelf reserves: focus lifts the tile from its middle and the ring has to stay inside. */
private val PosterLoom = 36.dp

/** Frames a card may take to compose after the page has scrolled to its shelf. */
private const val ATTACH_FRAMES = 8

/** Frames before a memory nothing matches gives the page back to its entry control: 90 is about 1.5 s at 60 Hz. */
private const val WAIT_FRAMES = 90

/**
 * The horizon title page: [head] on top, [rails] below it in the page's scroll. [zone] is the screen's focus zone,
 * so a returning page reopens the card the viewer left on.
 */
@Composable
internal fun HorizonStage(
    head: TitleHead,
    rails: List<DeckRail>,
    zone: String,
    entry: FocusRequester,
) {
    val live = remember(rails) { rails.filter { it.cards.isNotEmpty() } }
    val column = rememberLazyListState()
    val registry = rememberKeyFocusRegistry()
    val scope = rememberCoroutineScope()
    val remembered = remember(zone) { FocusMemoryStore.peek(zone) }
    // True once the page has settled on a focus: the entry control, or the card the viewer left on.
    var restored by remember(zone) { mutableStateOf(remembered == null) }
    val firstKey = live.firstOrNull()?.let { rail -> "${rail.key}/${rail.cards.first().key}" }

    DisposableEffect(Unit) {
        ShellChrome.lastContentFocus = entry
        onDispose { if (ShellChrome.lastContentFocus === entry) ShellChrome.lastContentFocus = null }
    }

    // Back from the player: bring the shelf that holds the remembered card into view first. The shelf's own restore
    // takes the card from there, so the page opens where it was left rather than at its head.
    LaunchedEffect(zone, live.size) {
        if (restored) return@LaunchedEffect
        val at = live.indexOfFirst { rail -> rail.cards.any { "${rail.key}/${it.key}" == remembered } }
        if (at < 0) {
            restored = true
            return@LaunchedEffect
        }
        column.scrollToItem(at + 1)
    }
    // A remembered card that has left the data must not leave the page without focus.
    LaunchedEffect(zone) {
        if (restored) return@LaunchedEffect
        withFrameNanos { }
        repeat(WAIT_FRAMES) {
            withFrameNanos { }
            if (restored) return@LaunchedEffect
        }
        restored = true
        if (!ShellChrome.barFocused) entry.tryFocus()
    }

    // Down off the controls: the head scrolls away and the first shelf takes focus. Explicit rather than geometric:
    // the first shelf's cards are composed but below the fold, and a page whose only way on is a press that may find
    // nothing is a dead page.
    val intoRails: () -> Unit = {
        val key = firstKey
        if (key != null) {
            scope.launch {
                if (column.firstVisibleItemIndex == 0) column.animateScrollToItem(1)
                withFrameNanos { }
                repeat(ATTACH_FRAMES) {
                    if (registry[key]?.tryFocus() == true) return@launch
                    withFrameNanos { }
                }
            }
        }
    }
    // Up off the first shelf: the head comes back and its primary control takes the ring, the way the deck returns
    // from its first rail to the hero.
    val intoHead: () -> Unit = {
        scope.launch {
            column.animateScrollToItem(0)
            withFrameNanos { }
            entry.tryFocus()
        }
    }

    RailFocusLine(parentFraction = 0.42f) {
        LazyColumn(
            state = column,
            modifier = Modifier.fillMaxSize().restoreRowFocus().focusGroup(),
            contentPadding = PaddingValues(bottom = ThemeSpec.Safe.vertical),
        ) {
            item(key = "horizon:head") {
                HorizonHeader(
                    head = head,
                    entry =
                        Modifier.entryFocus(
                            enabled = remembered == null,
                            requester = entry,
                        ),
                    canEnter = firstKey != null,
                    onDown = intoRails,
                )
            }
            itemsIndexed(live, key = { _, rail -> "horizon:${rail.key}" }) { index, rail ->
                HorizonRail(
                    rail = rail,
                    zone = zone,
                    registry = registry,
                    canRestore = !restored,
                    onRestored = { restored = true },
                    onUp = if (index == 0) intoHead else null,
                )
            }
        }
    }
}

/**
 * The composition itself: banner, seam, plate, controls and copy, at the geometry the canvas doc fixes for them. The
 * copy band reserves the plate's foot, so the shelves that follow start on one line whether or not the title has a
 * poster.
 */
@Composable
private fun HorizonHeader(
    head: TitleHead,
    entry: Modifier,
    canEnter: Boolean,
    onDown: () -> Unit,
) {
    val poster = head.poster
    // Without a plate the copy runs from the safe margin; the composition's 312 column exists to clear the poster.
    val columnX = if (poster != null) ActionsX else ThemeSpec.Safe.horizontal
    Box(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            HorizonBand(head.backdrop)
            Spacer(Modifier.height(ThemeSpec.Space.xl))
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = BodyMin)) {
                Spacer(Modifier.width(columnX))
                HorizonCopy(head, Modifier.width(ThemeSpec.Layout.heroWidth))
            }
        }
        if (poster != null) HorizonPoster(poster, head.title)
        Row(
            Modifier
                .offset(x = columnX, y = ActionsY)
                .height(ThemeSpec.Layout.target)
                .focusProperties { up = if (barShown) ShellChrome.barFocus else FocusRequester.Cancel }
                .onPreviewKeyEvent { ev ->
                    val down = ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown
                    if (down && canEnter) {
                        onDown()
                        true
                    } else {
                        false
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            head.actions.forEachIndexed { index, action ->
                DeckButton(
                    label = action.label,
                    primary = index == 0,
                    modifier = if (index == 0) entry else Modifier,
                    onClick = action.onClick,
                )
            }
        }
    }
}

/**
 * The banner: the backdrop cropped to 3:1, top-aligned, from the screen's top edge and under the bar, with the one
 * scrim — art into floor at the seam — and the seam as a 1 dp hairline. A title with no backdrop draws none of it and
 * the shell's wallpaper stands, which is the Stage's own fallback rather than a black band.
 */
@Composable
private fun HorizonBand(art: String?) {
    Box(Modifier.fillMaxWidth().height(Seam)) {
        if (art != null) {
            CardArtwork(
                art,
                title = "",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                contentDescription = null,
            )
            Box(
                Modifier.matchParentSize().drawBehind {
                    drawRect(Brush.verticalGradient(0.52f to Color.Transparent, 1f to ThemeSemantics.stage))
                },
            )
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(ThemeSpec.Space.hair)
                .background(ThemeSemantics.hairline),
        )
    }
}

/** The plate: 2:3 art hanging across the seam, clipped to the card radius, edged with the resting hairline. */
@Composable
private fun BoxScope.HorizonPoster(
    poster: String,
    title: String,
) {
    val shape = RoundedCornerShape(ThemeSpec.Card.corner)
    Box(
        Modifier
            .offset(x = ThemeSpec.Safe.horizontal, y = PosterY)
            .size(PosterWidth, PosterHeight)
            .clip(shape)
            .background(ThemeSemantics.mediaInk),
    ) {
        CardArtwork(poster, title, Modifier.fillMaxSize())
        Box(Modifier.matchParentSize().border(ThemeSpec.Focus.idleWidth, ThemeSemantics.hairline, shape))
    }
}

/**
 * One shelf: its heading, then its cards. The cards are the deck's own faces ([ArtFace], [Caption]) and focus
 * treatment, so a title page's shelf and a browse screen's are one card, not two that drift.
 *
 * [canRestore] is the page's one-shot latch: a shelf that re-enters composition while the viewer scrolls must not pull
 * focus back to the remembered card. [onUp], on the first shelf only, returns to the head.
 */
@Composable
private fun HorizonRail(
    rail: DeckRail,
    zone: String,
    registry: MutableMap<String, FocusRequester>,
    canRestore: Boolean,
    onRestored: () -> Unit,
    onUp: (() -> Unit)?,
) {
    val row = rememberLazyListState()
    val wrap = rememberRailWrapState()
    val wrapFirst = remember { FocusRequester() }
    val keys = remember(rail) { rail.cards.map { "${rail.key}/${it.key}" } }
    LaunchedEffect(rail.key) {
        if (!canRestore) return@LaunchedEffect
        if (restoreKeyFocus(zone, keys, registry) { row.scrollToItem(it) }) onRestored()
    }
    Column(Modifier.fillMaxWidth()) {
        SectionTitle(
            rail.title,
            Modifier.padding(
                start = ThemeSpec.Safe.horizontal,
                end = ThemeSpec.Safe.horizontal,
                top = ThemeSpec.Space.xl,
                bottom = ThemeSpec.Space.sm,
            ),
        )
        LazyRow(
            state = row,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .restoreRowFocus()
                    .scrollEdgeFade(row)
                    .railWrapToStart(wrap, row, rail.cards.size, wrapFirst)
                    .then(
                        if (onUp == null) {
                            Modifier
                        } else {
                            Modifier.onPreviewKeyEvent { ev ->
                                val up = ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp
                                if (up) {
                                    onUp()
                                    true
                                } else {
                                    false
                                }
                            }
                        },
                    ),
            // The side inset is the rail's own, so a focused end card keeps its ring and shadow.
            contentPadding =
                PaddingValues(
                    horizontal = ThemeSpec.Safe.horizontal,
                    vertical = if (rail.shape == DeckShape.POSTER) PosterLoom else ThemeSpec.Space.lg,
                ),
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.gutter),
        ) {
            itemsIndexed(rail.cards, key = { _, card -> card.key }) { index, card ->
                HorizonCard(
                    card = card,
                    shape = rail.shape,
                    width = rail.cardWidth,
                    height = rail.cardHeight,
                    modifier =
                        Modifier
                            .keyFocusTarget(registry, zone, keys[index])
                            .railWrapItem(wrap, index)
                            .then(if (index == 0) Modifier.focusRequester(wrapFirst) else Modifier),
                )
            }
        }
    }
}

/** A shelf card: the deck's face, badge, resume bar and caption, on the house card surface. */
@Composable
private fun HorizonCard(
    card: DeckCard,
    shape: DeckShape,
    width: Dp,
    height: Dp,
    modifier: Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    // Read only by the art's draw layer, so the push never recomposes the card.
    val push by animateFloatAsState(if (focused) 1f else 0f, ThemeSpec.Motion.tweenMid(), label = "horizonPush")
    Column(modifier.width(width)) {
        Box(
            Modifier
                .size(width, height)
                .focusZLift(focused)
                .cardSurface(focused, lift = ThemeSpec.Focus.liftPoster, pressed = pressed)
                .then(
                    if (card.actionable) {
                        Modifier.combinedClickableNoIndication(
                            interactionSource = interaction,
                            onLongClick = card.menu,
                            onClick = card.onClick,
                        )
                    } else {
                        // Focusable, so the shelf still browses, but Select does not read as broken.
                        Modifier.focusable(interactionSource = interaction)
                    },
                ),
        ) {
            val face = card.face
            if (face != null) {
                face(focused)
            } else {
                ArtFace(card, poster = shape == DeckShape.POSTER) { push }
            }
            card.badge?.takeIf { it.isNotBlank() }?.let { TileBadge(it, Modifier.align(Alignment.TopStart)) }
            if (card.progress > 0f) TileProgress(card.progress, Modifier.align(Alignment.BottomStart))
        }
        if (shape.captioned) Caption(card, Modifier.padding(top = ThemeSpec.Space.cozy))
    }
}
