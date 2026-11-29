package com.carteltv.tv.ui.live

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.ui.components.DeckBackdrop
import com.carteltv.tv.ui.components.FocusMemoryStore
import com.carteltv.tv.ui.components.RailFocusLine
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.components.arriving
import com.carteltv.tv.ui.components.combinedClickableNoIndication
import com.carteltv.tv.ui.components.entryFocus
import com.carteltv.tv.ui.components.keyFocusTarget
import com.carteltv.tv.ui.components.landing
import com.carteltv.tv.ui.components.rememberArrival
import com.carteltv.tv.ui.components.rememberDeckTint
import com.carteltv.tv.ui.components.rememberKeyFocusRegistry
import com.carteltv.tv.ui.components.restoreKeyFocus
import com.carteltv.tv.ui.components.shimmer
import com.carteltv.tv.ui.nav.LocalScreenIdle
import com.carteltv.tv.ui.player.startsInLabel
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.cardDepth
import com.carteltv.tv.ui.theme.cornerOf
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusScaleState
import com.carteltv.tv.ui.theme.focusSheen
import com.carteltv.tv.ui.theme.glassPanel
import com.carteltv.tv.ui.theme.glassRimBrush
import com.carteltv.tv.ui.theme.halo
import kotlinx.coroutines.delay

private val RAIL_WIDTH = 288.dp
private val LANE_HEIGHT = 56.dp
private val LANE_LOGO = 36.dp
private val IDENT_LOGO = 48.dp
private val CARD_HEIGHT = 88.dp
private val SHELF_PAD = 10.dp
private val HERO_WIDTH = 540.dp
private val COMPACT_HERO = 260.dp

// The opening, in the measures the deck's own stage uses.
private val STAGE_RISE = 18.dp
private val SHELF_RISE = 36.dp
private const val SHELF_LATE = 0.2f

/** How long a programme is held before its picture is looked for, so surfing does not search every title it passes. */
private const val SETTLE_MS = 350L

private const val CARDS_ACROSS = 3
private const val SCHEDULE_AHEAD = 14
private const val SCHEDULE_CATCHUP = 3

private val SLAB = RoundedCornerShape(ThemeSpec.Card.corner)

/** A slab at rest on a glass shelf, and the one the viewer last chose. */
private val SlabRest: Color get() = ThemeSemantics.signature.copy(alpha = 0.10f)
private val SlabChosen: Color get() = ThemeSemantics.accent.copy(alpha = 0.18f)

/** Clocks and channel numbers: the broadcast face with tabular figures, so columns of times line up. */
private val Tabular: TextStyle get() = TextStyle(fontFamily = ThemeSpec.Font.broadcast, fontFeatureSettings = TABULAR)

/** Lifts copy that stands on the picture with no panel behind it. */
private val OnPicture = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), blurRadius = 10f)

/** What the guide has in hand, left by [LiveHorizon] for the page that paints the stage behind it. */
@Stable
internal class HorizonStage {
    /** The programme's own frame, where a title search finds one. */
    var art by mutableStateOf<String?>(null)

    /** The channel's logo, which lends the stage its colour when the programme has no picture. */
    var logo by mutableStateOf<String?>(null)

    /** Where the stage takes its colour from. */
    val glow: String? get() = art ?: logo
}

/** The stage behind a guide page: the programme's picture full-bleed and its colour along the floor, as on the deck. */
@Composable
internal fun HorizonBackdrop(stage: HorizonStage) {
    val tint by rememberDeckTint(own = null, art = stage.glow)
    DeckBackdrop(art = stage.art, wash = null, tint = tint, drifting = LocalScreenIdle.current)
}

/**
 * The live guide as a broadcast package rather than a grid: channels down the left, the one in focus set large
 * beside them, and its schedule running forward as cards underneath. Up and down surf channels, right walks
 * forward in time, left comes back.
 *
 * It is built like the deck: glass shelves over a picture, lit white where the focus is, in the colour of the
 * programme in hand. The picture is the host's: a page paints [stage] behind the guide, the player has its own.
 */
@Composable
internal fun LiveHorizon(
    channels: List<XtreamClient.LiveStream>,
    selectedId: Long?,
    zone: String,
    now: Long,
    client: XtreamClient,
    ctx: android.content.Context,
    modifier: Modifier,
    onSelect: (XtreamClient.LiveStream) -> Unit,
    onWatch: (XtreamClient.LiveStream) -> Unit,
    onTune: (XtreamClient.LiveStream, GuideModel.Slot) -> Unit,
    onDetails: (XtreamClient.LiveStream, GuideModel.Slot) -> Unit,
    /** What the keys do, where the host's OK differs from the page's. */
    hint: String? = null,
    /** Hold OK on a channel; only for hosts that show [com.carteltv.tv.ui.components.TvDialogs]. */
    onFixGuide: ((XtreamClient.LiveStream) -> Unit)? = null,
    stage: HorizonStage = remember { HorizonStage() },
) {
    val listState = rememberLazyListState()
    val firstFocus = remember { FocusRequester() }
    val schedule = remember { FocusRequester() }
    val focusRegistry = rememberKeyFocusRegistry()
    val channelKeys = remember(channels) { channels.map { it.streamId.toString() } }
    val hasRestorableFocus = FocusMemoryStore.peek(zone) in channelKeys
    // Once per list the viewer picks: a background channel refresh must not pull focus off the schedule.
    LaunchedEffect(zone) {
        restoreKeyFocus(zone, channelKeys, focusRegistry) { listState.scrollToItem(it) }
    }
    var focusedProgram by remember { mutableStateOf<Pair<Long, GuideModel.Slot>?>(null) }
    val selectedIndex = channels.indexOfFirst { it.streamId == selectedId }.coerceAtLeast(0)
    val selected = channels[selectedIndex]
    val slots = GuideData.slots[selected.streamId].orEmpty()
    val loaded = GuideData.slots.containsKey(selected.streamId)
    val hasSchedule = slots.any { it.stopMs > now || selected.catchupDays > 0 }
    val inSchedule = focusedProgram?.first == selected.streamId
    val headline =
        focusedProgram?.takeIf { inSchedule }?.second
            ?: slots.firstOrNull { GuideModel.phase(it, now) == GuideModel.Phase.LIVE }
            ?: slots.firstOrNull { it.stopMs > now }

    // The facts go with the programme they describe; the picture stays until the next one is found, as the deck's does.
    var rich by remember { mutableStateOf<GuideMetadata.Rich?>(null) }
    LaunchedEffect(stage, selected.icon, headline?.title) {
        stage.logo = selected.icon
        rich = null
        val found =
            headline?.title?.let { title ->
                delay(SETTLE_MS)
                suspendRunCatching { GuideMetadata.forListing(title) }.getOrNull()
            }
        rich = found
        stage.art = found?.backdrop
    }
    val glow = rememberDeckTint(own = null, art = stage.glow)
    val arrival = rememberArrival()

    Row(modifier) {
        Box(Modifier.width(RAIL_WIDTH).fillMaxHeight().arriving(arrival, STAGE_RISE)) {
            // The glass stands behind the lanes instead of clipping them, so a lit lane's glow runs past its edge.
            Box(Modifier.matchParentSize().glassPanel())
            RailFocusLine(parentFraction = 0.5f, childFraction = 0.5f) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(ThemeSpec.Space.md),
                    verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .focusRestorer(firstFocus)
                            .focusGroup(),
                ) {
                    itemsIndexed(channels, key = { _, stream -> stream.streamId }) { index, stream ->
                        GuideData.loadDetached(ctx, client, stream.streamId)
                        val isSelected = stream.streamId == selected.streamId
                        ChannelLane(
                            stream = stream,
                            number = stream.num.takeIf { it > 0 } ?: (index + 1),
                            selected = isSelected,
                            now = now,
                            glow = glow,
                            focus =
                                Modifier
                                    .keyFocusTarget(focusRegistry, zone, stream.streamId.toString())
                                    .then(
                                        if (index == 0) {
                                            Modifier.entryFocus(key = zone, enabled = !hasRestorableFocus, requester = firstFocus)
                                        } else {
                                            Modifier
                                        },
                                    ).then(
                                        // Right goes to the schedule, even from a row far above it.
                                        if (isSelected && hasSchedule) Modifier.focusProperties { right = schedule } else Modifier,
                                    ),
                            onFocused = {
                                focusedProgram = null
                                onSelect(stream)
                            },
                            onWatch = { onWatch(stream) },
                            onFixGuide = onFixGuide?.let { fix -> { fix(stream) } },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(ThemeSpec.Space.xl))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Hero(
                stream = selected,
                number = selected.num.takeIf { it > 0 } ?: (selectedIndex + 1),
                slot = headline,
                rich = rich,
                guideLoaded = loaded,
                now = now,
                glow = glow,
                modifier = Modifier.weight(1f).fillMaxWidth().arriving(arrival, STAGE_RISE),
            )
            Spacer(Modifier.height(ThemeSpec.Space.lg))
            Column(Modifier.arriving(arrival, SHELF_RISE, SHELF_LATE)) {
                key(selected.streamId) {
                    Schedule(
                        slots = slots,
                        loaded = loaded,
                        catchup = selected.catchupDays > 0,
                        now = now,
                        glow = glow,
                        entry = schedule,
                        modifier = Modifier.fillMaxWidth().height(CARD_HEIGHT + SHELF_PAD * 2),
                        onFocused = { slot ->
                            focusedProgram = selected.streamId to slot
                            onSelect(selected)
                        },
                        onTune = { onTune(selected, it) },
                        onDetails = { onDetails(selected, it) },
                    )
                }
                Text(
                    stringResource(R.string.live_position, selectedIndex + 1, channels.size) +
                        (
                            hint
                                ?: if (inSchedule) {
                                    stringResource(R.string.live_hint_schedule)
                                } else {
                                    stringResource(if (onFixGuide != null) R.string.live_hint_watch_fix else R.string.live_hint_watch)
                                }
                        ),
                    modifier = Modifier.align(Alignment.End).padding(top = ThemeSpec.Space.sm),
                    fontSize = ThemeSpec.Type.micro,
                    color = ThemeSemantics.onMediaMuted,
                    style = Tabular,
                    maxLines = 1,
                )
            }
        }
    }
}

/** A run of progress in the stage's colour, which is read as the bar is drawn. */
private fun Modifier.progress(
    fraction: Float,
    track: Color,
    fill: () -> Color,
): Modifier =
    drawBehind {
        drawRect(track)
        drawRect(fill(), size = Size(size.width * fraction.coerceIn(0f, 1f), size.height))
    }

/** A channel's logo on a dark chip of its own, so a white mark still reads on a lit lane. */
@Composable
private fun ChannelMark(
    stream: XtreamClient.LiveStream,
    size: Dp,
) {
    Box(Modifier.clip(RoundedCornerShape(ThemeSpec.Card.cornerSm)).background(ThemeSemantics.mediaInk)) {
        NameLogo(stream.name, size, stream.icon, plain = true)
    }
}

/** One channel: its logo, what it is playing, and how far through that is. */
@Composable
private fun ChannelLane(
    stream: XtreamClient.LiveStream,
    number: Int,
    selected: Boolean,
    now: Long,
    glow: State<Color>,
    focus: Modifier,
    onFocused: () -> Unit,
    onWatch: () -> Unit,
    onFixGuide: (() -> Unit)?,
) {
    var focused by remember { mutableStateOf(false) }
    val live = GuideData.slots[stream.streamId]?.firstOrNull { GuideModel.phase(it, now) == GuideModel.Phase.LIVE }
    val name = GuideModel.displayName(stream.name)
    val fill =
        animateColorAsState(
            when {
                focused -> ThemeSemantics.textEmphatic
                selected -> SlabChosen
                else -> Color.Transparent
            },
            ThemeSpec.Motion.tweenFast(),
            label = "channelLane",
        )
    val ink = if (focused) ThemeSemantics.onMediaInk else ThemeSemantics.onMedia
    val sub = if (focused) ink.copy(alpha = 0.7f) else ThemeSemantics.onMediaMuted
    Box(
        focus
            .fillMaxWidth()
            .height(LANE_HEIGHT)
            .drawBehind { if (focused) halo(glow.value, cornerOf(SLAB)) }
            .clip(SLAB)
            .drawBehind { drawRect(fill.value) }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }.combinedClickableNoIndication(onClick = onWatch, onLongClick = onFixGuide),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = ThemeSpec.Space.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg),
        ) {
            ChannelMark(stream, LANE_LOGO)
            Column(Modifier.weight(1f)) {
                Text(
                    live?.title ?: name,
                    fontSize = ThemeSpec.Type.meta,
                    fontFamily = ThemeSpec.Font.broadcast,
                    fontWeight = FontWeight.Bold,
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (live != null) "$number  ·  $name" else "$number",
                    fontSize = ThemeSpec.Type.micro,
                    color = sub,
                    style = Tabular,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (live != null) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .progress(GuideModel.progress(live, now), track = ink.copy(alpha = 0.14f)) { if (focused) ink else glow.value },
            )
        }
    }
}

/** The programme in hand in a glass panel low on the stage, its channel's mark above; the picture keeps the rest. */
@Composable
private fun Hero(
    stream: XtreamClient.LiveStream,
    number: Int,
    slot: GuideModel.Slot?,
    rich: GuideMetadata.Rich?,
    guideLoaded: Boolean,
    now: Long,
    glow: State<Color>,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier) {
        val compact = maxHeight < COMPACT_HERO
        if (!compact) {
            Row(
                Modifier.align(Alignment.TopEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg),
            ) {
                Text(
                    "$number",
                    fontSize = ThemeSpec.Type.display,
                    fontWeight = FontWeight.Black,
                    color = ThemeSemantics.onMedia,
                    style = Tabular.copy(shadow = OnPicture),
                    maxLines = 1,
                )
                ChannelMark(stream, IDENT_LOGO)
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .widthIn(max = HERO_WIDTH)
                .fillMaxWidth()
                .glassPanel()
                .padding(horizontal = ThemeSpec.Space.xl, vertical = ThemeSpec.Space.lg),
        ) {
            HeroCopy(stream, slot, rich, guideLoaded, now, compact, glow, Modifier.landing(stream.streamId to slot?.startMs))
        }
    }
}

@Composable
private fun HeroCopy(
    stream: XtreamClient.LiveStream,
    slot: GuideModel.Slot?,
    rich: GuideMetadata.Rich?,
    guideLoaded: Boolean,
    now: Long,
    compact: Boolean,
    glow: State<Color>,
    modifier: Modifier,
) {
    val name = GuideModel.displayName(stream.name)
    val phase = slot?.let { GuideModel.phase(it, now) }
    val times = slot?.let { "${hhmm(it.startMs)} – ${hhmm(it.stopMs)}" }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg)) {
            if (phase == GuideModel.Phase.LIVE || phase == GuideModel.Phase.FUTURE) {
                val onNow = phase == GuideModel.Phase.LIVE
                Text(
                    stringResource(if (onNow) R.string.player_on_now else R.string.player_up_next).uppercase(),
                    modifier =
                        Modifier
                            .clip(CircleShape)
                            .drawBehind { drawRect(glow.value) }
                            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.xs),
                    fontSize = ThemeSpec.Type.micro,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = ThemeSpec.Type.trackCaps,
                    color = ThemeSemantics.onMediaInk,
                    maxLines = 1,
                )
            }
            Text(
                when {
                    times == null -> name
                    phase == GuideModel.Phase.PAST -> "${stringResource(R.string.player_aired, times)}  ·  $name"
                    else -> "$times  ·  $name"
                },
                modifier = Modifier.weight(1f, fill = false),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.onMediaMuted,
                style = Tabular,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            QualityBadge(stream.name)
        }
        Text(
            // With no programme to name, the channel itself is the headline.
            slot?.title ?: name,
            fontSize = if (compact) ThemeSpec.Type.titleL else ThemeSpec.Type.display,
            lineHeight = ThemeSpec.Type.leading(if (compact) ThemeSpec.Type.titleL else ThemeSpec.Type.display, 1.15f),
            fontFamily = ThemeSpec.Font.display,
            fontWeight = FontWeight.Bold,
            letterSpacing = ThemeSpec.Type.trackHeadline,
            color = ThemeSemantics.onMedia,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (slot == null) {
            Text(
                if (guideLoaded) stringResource(R.string.live_no_guide_information) else stringResource(R.string.guide_loading),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.onMediaMuted,
                maxLines = 1,
            )
            return@Column
        }
        val facts = listOfNotNull(rich?.year, rich?.rating?.let { "★ $it" }, rich?.genres?.takeIf { it.isNotBlank() }).joinToString("  ·  ")
        if (facts.isNotEmpty()) {
            Text(
                facts,
                fontSize = ThemeSpec.Type.label,
                fontWeight = FontWeight.SemiBold,
                color = ThemeSemantics.onMedia,
                style = Tabular,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        (slot.description?.takeIf { it.isNotBlank() } ?: rich?.overview)?.let {
            val size = ThemeSpec.Type.label
            Text(
                it,
                fontSize = size,
                lineHeight = ThemeSpec.Type.leading(size, 1.36f),
                color = ThemeSemantics.onMediaMuted,
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (phase == GuideModel.Phase.PAST) return@Column
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xl)) {
            if (phase == GuideModel.Phase.LIVE) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(CircleShape)
                        .progress(GuideModel.progress(slot, now), track = ThemeSemantics.onMedia.copy(alpha = 0.22f)) { glow.value },
                )
            }
            Text(
                if (phase == GuideModel.Phase.LIVE) GuideModel.leftLabel(slot, now) else startsInLabel(slot.startMs - now),
                fontSize = ThemeSpec.Type.label,
                fontWeight = FontWeight.ExtraBold,
                color = ThemeSemantics.onMedia,
                style = Tabular,
                maxLines = 1,
            )
        }
    }
}

/** The channel's schedule as cards on a glass shelf, running forward from what is next; now (and catch-up) sit to their left. */
@Composable
private fun Schedule(
    slots: List<GuideModel.Slot>,
    loaded: Boolean,
    catchup: Boolean,
    now: Long,
    glow: State<Color>,
    entry: FocusRequester,
    modifier: Modifier,
    onFocused: (GuideModel.Slot) -> Unit,
    onTune: (GuideModel.Slot) -> Unit,
    onDetails: (GuideModel.Slot) -> Unit,
) {
    val gap = ThemeSpec.Space.lg
    if (!loaded) {
        Row(modifier.glassPanel().padding(SHELF_PAD), horizontalArrangement = Arrangement.spacedBy(gap)) {
            repeat(CARDS_ACROSS) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(SLAB)
                        .background(SlabRest)
                        .shimmer(),
                )
            }
        }
        return
    }
    // A programme that ends under the focus keeps its card, or the focus would leave with it.
    var heldStart by remember { mutableStateOf<Long?>(null) }
    val past = if (catchup) slots.filter { it.stopMs <= now }.takeLast(SCHEDULE_CATCHUP) else emptyList()
    val cards = past + slots.filter { it.stopMs > now || (!catchup && it.startMs == heldStart) }.take(SCHEDULE_AHEAD)
    // The row opens on what is next; a stale guide can be all past, and the restorer still needs a card to land on.
    val opening =
        cards.indexOfFirst { it.startMs > now }.takeIf { it >= 0 }
            ?: cards.indexOfFirst { it.stopMs > now }.takeIf { it >= 0 }
            ?: cards.lastIndex.coerceAtLeast(0)
    val openingStart = cards.getOrNull(opening)?.startMs
    val present = remember { FocusRequester() }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = opening)
    var holdsFocus by remember { mutableStateOf(false) }
    LaunchedEffect(openingStart) {
        if (!holdsFocus) listState.scrollToItem(opening)
    }
    BoxWithConstraints(modifier) {
        Box(Modifier.matchParentSize().glassPanel())
        val cardWidth = (maxWidth - SHELF_PAD * 2 - gap * (CARDS_ACROSS - 1)) / CARDS_ACROSS
        RailFocusLine(parentFraction = 0f) {
            LazyRow(
                state = listState,
                // Inside the row, so a card at rest sits clear of the shelf's edge.
                contentPadding = PaddingValues(SHELF_PAD),
                horizontalArrangement = Arrangement.spacedBy(gap),
                modifier =
                    Modifier
                        .fillMaxSize()
                        .onFocusChanged { holdsFocus = it.hasFocus }
                        .focusRequester(entry)
                        .focusRestorer(present)
                        .focusGroup(),
            ) {
                items(cards, key = { it.startMs }) { slot ->
                    ScheduleCard(
                        slot = slot,
                        now = now,
                        next = slot.startMs == openingStart,
                        glow = glow,
                        focus =
                            Modifier
                                .width(cardWidth)
                                .then(if (slot.startMs == openingStart) Modifier.focusRequester(present) else Modifier),
                        onFocused = {
                            heldStart = slot.startMs
                            onFocused(slot)
                        },
                        onTune = { onTune(slot) },
                        onDetails = { onDetails(slot) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ScheduleCard(
    slot: GuideModel.Slot,
    now: Long,
    next: Boolean,
    glow: State<Color>,
    focus: Modifier,
    onFocused: () -> Unit,
    onTune: () -> Unit,
    onDetails: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val phase = GuideModel.phase(slot, now)
    val ink = if (focused) ThemeSemantics.onMediaInk else ThemeSemantics.onMedia
    val sub = if (focused) ink.copy(alpha = 0.7f) else ThemeSemantics.onMediaMuted
    Column(
        focus
            .fillMaxHeight()
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact))
            .cardDepth(SLAB)
            .drawBehind { if (focused) halo(glow.value, cornerOf(SLAB)) }
            .clip(SLAB)
            .background(if (focused) ThemeSemantics.textEmphatic else SlabRest)
            .border(ThemeSpec.Glass.rimWidth, glassRimBrush(), SLAB)
            .focusSheen(focused)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }.combinedClickableNoIndication(onClick = onDetails, onLongClick = onTune),
    ) {
        // The card the row opens on carries the stage's colour along its top edge.
        Box(Modifier.fillMaxWidth().height(3.dp).drawBehind { if (next) drawRect(glow.value) })
        Column(
            Modifier.padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.md),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        ) {
            Text(
                if (phase == GuideModel.Phase.LIVE) stringResource(R.string.live_now) else hhmm(slot.startMs),
                fontSize = ThemeSpec.Type.label,
                fontWeight = FontWeight.ExtraBold,
                color = ink,
                style = Tabular,
                maxLines = 1,
            )
            Text(
                slot.title,
                fontSize = ThemeSpec.Type.cardTitle,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = FontWeight.Bold,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                when (phase) {
                    GuideModel.Phase.LIVE -> GuideModel.leftLabel(slot, now)
                    GuideModel.Phase.PAST -> stringResource(R.string.live_aired)
                    GuideModel.Phase.FUTURE -> stringResource(R.string.live_duration_min, (slot.stopMs - slot.startMs) / 60_000L)
                },
                fontSize = ThemeSpec.Type.micro,
                color = sub,
                style = Tabular,
                maxLines = 1,
            )
        }
    }
}
