package com.carteltv.tv.ui.live

import android.content.Context
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.ui.components.FocusMemoryStore
import com.carteltv.tv.ui.components.RailFocusLine
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.components.arriving
import com.carteltv.tv.ui.components.combinedClickableNoIndication
import com.carteltv.tv.ui.components.entryFocus
import com.carteltv.tv.ui.components.keyFocusTarget
import com.carteltv.tv.ui.components.rememberArrival
import com.carteltv.tv.ui.components.rememberKeyFocusRegistry
import com.carteltv.tv.ui.components.restoreKeyFocus
import com.carteltv.tv.ui.player.endsInLabel
import com.carteltv.tv.ui.player.startsInLabel
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.controlSurface
import com.carteltv.tv.ui.theme.focusSurface
import kotlinx.coroutines.delay

private val NUMBER_WIDTH = ThemeSpec.Layout.boardNumber
private val LANE_LOGO = ThemeSpec.Layout.boardLogo
private val PANEL_LOGO = ThemeSpec.Layout.boardChannel

/** How long a programme is held before its details are looked for, so surfing does not search every title it passes. */
private const val SETTLE_MS = 350L

/** Catch-up programmes kept above the live one, and the programmes listed forward from it. */
private const val CATCHUP_ROWS = 2
private const val AHEAD_ROWS = 24

/** The page entrance rise, once per screen. */
private val RISE = 12.dp

internal val PLATE: Shape = RoundedCornerShape(ThemeSpec.Card.cornerLg)

/** Clocks and channel numbers: the broadcast face with tabular figures, so columns of times line up. */
internal val Tabular: TextStyle get() = TextStyle(fontFamily = ThemeSpec.Font.broadcast, fontFeatureSettings = TABULAR)

/**
 * The live guide as a broadcast board rather than a grid: channels down the left, the one in focus held in a plate
 * beside them with its programme, its progress and what it is playing next. Up and down surf channels, right walks
 * into the schedule; OK watches, hold OK fixes the guide.
 *
 * The board sits on the floor: the host paints whatever is behind it (the page's stage, the player's picture), and
 * every surface here is an opaque plate, so one set of theme inks reads over both.
 */
@Composable
internal fun LiveHorizon(
    channels: List<XtreamClient.LiveStream>,
    selectedId: Long?,
    zone: String,
    now: Long,
    client: XtreamClient,
    ctx: Context,
    modifier: Modifier,
    onSelect: (XtreamClient.LiveStream) -> Unit,
    onWatch: (XtreamClient.LiveStream) -> Unit,
    onTune: (XtreamClient.LiveStream, GuideModel.Slot) -> Unit,
    onDetails: (XtreamClient.LiveStream, GuideModel.Slot) -> Unit,
    /** What the keys do, where the host's OK differs from the page's. */
    hint: String? = null,
    /** Hold OK on a channel; only for hosts that show [com.carteltv.tv.ui.components.TvDialogs]. */
    onFixGuide: ((XtreamClient.LiveStream) -> Unit)? = null,
) {
    val railState = rememberLazyListState()
    val firstFocus = remember { FocusRequester() }
    val nextEntry = remember { FocusRequester() }
    val nextPresent = remember { FocusRequester() }
    val focusRegistry = rememberKeyFocusRegistry()
    val channelKeys = remember(channels) { channels.map { it.streamId.toString() } }
    val hasRestorableFocus = FocusMemoryStore.peek(zone) in channelKeys
    // Once per list the viewer picks: a background channel refresh must not pull focus off the schedule.
    LaunchedEffect(zone) {
        restoreKeyFocus(zone, channelKeys, focusRegistry) { railState.scrollToItem(it) }
    }
    val selectedIndex = channels.indexOfFirst { it.streamId == selectedId }.coerceAtLeast(0)
    val selected = channels[selectedIndex]
    val slots = GuideData.slots[selected.streamId].orEmpty()
    val loaded = GuideData.slots.containsKey(selected.streamId)
    var focusedProgram by remember { mutableStateOf<Pair<Long, GuideModel.Slot>?>(null) }
    val inSchedule = focusedProgram?.first == selected.streamId
    val onNow = slots.firstOrNull { GuideModel.phase(it, now) == GuideModel.Phase.LIVE }
    val headline =
        focusedProgram?.takeIf { inSchedule }?.second
            ?: onNow
            ?: slots.firstOrNull { it.stopMs > now }

    // Details go with the programme they describe, so the plate never names one title over another's copy.
    var rich by remember { mutableStateOf<GuideMetadata.Rich?>(null) }
    LaunchedEffect(selected.icon, headline?.title) {
        rich = null
        val found =
            headline?.title?.let { title ->
                delay(SETTLE_MS)
                suspendRunCatching { GuideMetadata.forListing(title) }.getOrNull()
            }
        rich = found
    }
    val arrival = rememberArrival()

    // Catch-up stays reachable from the channel plate, then the schedule runs forward from what is next.
    val rows =
        remember(slots, now, selected.catchupDays) {
            val past = if (selected.catchupDays > 0) slots.filter { it.stopMs <= now }.takeLast(CATCHUP_ROWS) else emptyList()
            past + slots.filter { it.startMs > now }.take(AHEAD_ROWS)
        }
    val opening = rows.indexOfFirst { it.startMs > now }.takeIf { it >= 0 } ?: 0
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = opening)

    Row(modifier) {
        Box(Modifier.width(ThemeSpec.Layout.boardRail).fillMaxHeight().arriving(arrival, RISE)) {
            RailFocusLine(parentFraction = 0.5f, childFraction = 0.5f) {
                LazyColumn(
                    state = railState,
                    contentPadding = PaddingValues(ThemeSpec.Space.sm),
                    verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .focusRestorer(firstFocus)
                            .focusGroup(),
                ) {
                    itemsIndexed(channels, key = { _, stream -> stream.streamId }) { index, stream ->
                        GuideData.loadDetached(ctx, client, stream.streamId)
                        RailChannel(
                            stream = stream,
                            number = stream.num.takeIf { it > 0 } ?: (index + 1),
                            selected = stream.streamId == selected.streamId,
                            now = now,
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
                                        if (stream.streamId == selected.streamId && rows.isNotEmpty()) {
                                            Modifier.focusProperties { right = nextEntry }
                                        } else {
                                            Modifier
                                        },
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
        Column(Modifier.weight(1f).fillMaxHeight().arriving(arrival, RISE)) {
            NowPanel(
                stream = selected,
                number = selected.num.takeIf { it > 0 } ?: (selectedIndex + 1),
                slot = headline,
                rich = rich,
                guideLoaded = loaded,
                now = now,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            Spacer(Modifier.height(ThemeSpec.Space.lg))
            Column(Modifier.weight(0.7f).fillMaxWidth()) {
                Text(
                    stringResource(R.string.player_up_next),
                    fontSize = ThemeSpec.Type.micro,
                    fontWeight = FontWeight.SemiBold,
                    color = ThemeSemantics.textTertiary,
                    maxLines = 1,
                )
                Spacer(Modifier.height(ThemeSpec.Space.sm))
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .focusRequester(nextEntry)
                            .focusRestorer(nextPresent)
                            .focusGroup(),
                ) {
                    itemsIndexed(rows, key = { _, slot -> slot.startMs }) { index, slot ->
                        NextRow(
                            slot = slot,
                            now = now,
                            catchup = selected.catchupDays > 0,
                            focus =
                                Modifier
                                    .then(if (index == opening) Modifier.focusRequester(nextPresent) else Modifier),
                            onFocused = {
                                focusedProgram = selected.streamId to slot
                                onSelect(selected)
                            },
                            onDetails = { onDetails(selected, slot) },
                            onTune = { onTune(selected, slot) },
                        )
                    }
                }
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
                color = ThemeSemantics.textTertiary,
                style = Tabular,
                maxLines = 1,
            )
        }
    }
}

/** A run of progress in the reader's fill, which is read as the bar is drawn. */
internal fun Modifier.progress(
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
internal fun ChannelMark(
    stream: XtreamClient.LiveStream,
    size: Dp,
) {
    Box(Modifier.clip(RoundedCornerShape(ThemeSpec.Card.cornerSm)).background(ThemeSemantics.mediaInk)) {
        NameLogo(stream.name, DpSize(size, size), stream.icon, plain = true)
    }
}

/** One channel on the rail: its number, its mark and what it is playing, with its live progress along the foot. */
@Composable
private fun RailChannel(
    stream: XtreamClient.LiveStream,
    number: Int,
    selected: Boolean,
    now: Long,
    focus: Modifier,
    onFocused: () -> Unit,
    onWatch: () -> Unit,
    onFixGuide: (() -> Unit)?,
) {
    var focused by remember { mutableStateOf(false) }
    val live = GuideData.slots[stream.streamId]?.firstOrNull { GuideModel.phase(it, now) == GuideModel.Phase.LIVE }
    val name = GuideModel.displayName(stream.name)
    val ink = ThemeSemantics.controlInk(focused)
    val sub = if (focused) ink.copy(alpha = 0.7f) else ThemeSemantics.textSecondary
    val accent = ThemeSemantics.accent
    Box(
        focus
            .fillMaxWidth()
            .height(ThemeSpec.Layout.boardLane)
            .controlSurface(focused = focused)
            // A channel that is not the one under the plate still keeps a mark of its own, so the rail never loses the way back.
            .drawBehind {
                if (selected && !focused) drawRect(accent, size = Size(2.dp.toPx(), size.height))
            }.onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }.combinedClickableNoIndication(onClick = onWatch, onLongClick = onFixGuide),
    ) {
        // Number, mark, then what is on: the order a remote's digits follow down the page.
        Row(
            Modifier.fillMaxSize().padding(horizontal = ThemeSpec.Space.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
        ) {
            Text(
                "$number",
                modifier = Modifier.width(ThemeSpec.Layout.boardNumber),
                fontSize = ThemeSpec.Type.micro,
                fontWeight = FontWeight.SemiBold,
                color = sub,
                style = Tabular,
                textAlign = TextAlign.End,
                maxLines = 1,
            )
            ChannelMark(stream, ThemeSpec.Layout.boardLogo)
            Column(Modifier.weight(1f)) {
                Text(
                    live?.title ?: name,
                    fontSize = ThemeSpec.Type.cell,
                    fontFamily = ThemeSpec.Font.broadcast,
                    fontWeight = FontWeight.Bold,
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    name,
                    fontSize = ThemeSpec.Type.micro,
                    color = sub,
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
                    .height(2.dp)
                    .progress(GuideModel.progress(live, now), track = ThemeSemantics.hairline) {
                        if (focused) ThemeSemantics.stage else accent
                    },
            )
        }
    }
}

/**
 * The channel plate: its ident, the programme in hand and how long it has to run, with what it is playing next
 * listed below. It is the board's one readout — the focused programme, never a floating strip.
 */
@Composable
private fun NowPanel(
    stream: XtreamClient.LiveStream,
    number: Int,
    slot: GuideModel.Slot?,
    rich: GuideMetadata.Rich?,
    guideLoaded: Boolean,
    now: Long,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier) {
        val compact = maxHeight < 252.dp
        val phase = slot?.let { GuideModel.phase(it, now) }
        val name = GuideModel.displayName(stream.name)
        val quality = GuideModel.quality(stream.name)
        Column(
            Modifier
                .fillMaxSize()
                .focusSurface(focused = false, shape = PLATE)
                .padding(ThemeSpec.Space.xl),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                ChannelMark(stream, ThemeSpec.Layout.boardChannel)
                Column(Modifier.weight(1f)) {
                    Text(
                        name,
                        fontSize = ThemeSpec.Type.cardTitle,
                        fontFamily = ThemeSpec.Font.broadcast,
                        fontWeight = FontWeight.Bold,
                        color = ThemeSemantics.textEmphatic,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull("$number", quality).joinToString("  \u00b7  "),
                        fontSize = ThemeSpec.Type.micro,
                        color = ThemeSemantics.textTertiary,
                        style = Tabular,
                        maxLines = 1,
                    )
                }
                if (phase != null) {
                    val onNow = phase == GuideModel.Phase.LIVE
                    Text(
                        stringResource(
                            when (phase) {
                                GuideModel.Phase.LIVE -> R.string.player_on_now
                                GuideModel.Phase.FUTURE -> R.string.player_up_next
                                GuideModel.Phase.PAST -> R.string.live_aired
                            },
                        ),
                        modifier =
                            Modifier
                                .clip(ThemeSpec.Card.tagShape)
                                .background(if (onNow) ThemeSemantics.accent else ThemeSemantics.surfaceRaised)
                                .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.xs),
                        fontSize = ThemeSpec.Type.micro,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (onNow) ThemeSemantics.textInverse else ThemeSemantics.textSecondary,
                        maxLines = 1,
                    )
                }
            }
            if (slot == null) {
                Text(
                    if (guideLoaded) stringResource(R.string.live_no_guide_information) else stringResource(R.string.guide_loading),
                    fontSize = ThemeSpec.Type.label,
                    color = ThemeSemantics.textSecondary,
                    maxLines = 1,
                )
                return@Column
            }
            Text(
                slot.title,
                fontSize = if (compact) ThemeSpec.Type.titleL else ThemeSpec.Type.display,
                lineHeight =
                    ThemeSpec.Type.leading(
                        if (compact) ThemeSpec.Type.titleL else ThemeSpec.Type.display,
                        1.15f,
                    ),
                fontFamily = ThemeSpec.Font.display,
                fontWeight = FontWeight.Bold,
                letterSpacing = ThemeSpec.Type.trackHeadline,
                color = ThemeSemantics.textEmphatic,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val facts =
                listOfNotNull(
                    rich?.year,
                    rich?.rating?.label,
                    rich?.genres?.takeIf { it.isNotBlank() && !AppPreferences.general.hideGenres },
                ).joinToString("  \u00b7  ")
            if (facts.isNotEmpty()) {
                Text(
                    facts,
                    fontSize = ThemeSpec.Type.micro,
                    fontWeight = FontWeight.SemiBold,
                    color = ThemeSemantics.textSecondary,
                    style = Tabular,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            (slot.description?.takeIf { it.isNotBlank() } ?: rich?.overview)?.let {
                Text(
                    it,
                    fontSize = ThemeSpec.Type.micro,
                    lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.micro, 1.36f),
                    color = ThemeSemantics.textSecondary,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg),
            ) {
                Text(
                    if (phase == GuideModel.Phase.LIVE) hhmm(slot.startMs) else "${hhmm(slot.startMs)} \u2013 ${hhmm(slot.stopMs)}",
                    fontSize = ThemeSpec.Type.micro,
                    color = ThemeSemantics.textTertiary,
                    style = Tabular,
                    maxLines = 1,
                )
                if (phase == GuideModel.Phase.LIVE) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(4.dp)
                            .progress(GuideModel.progress(slot, now), track = ThemeSemantics.hairline) {
                                ThemeSemantics.accent
                            },
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Text(
                    when (phase) {
                        GuideModel.Phase.LIVE -> endsInLabel(slot, now)
                        GuideModel.Phase.FUTURE -> startsInLabel(slot.startMs - now)
                        else -> stringResource(R.string.live_aired)
                    },
                    fontSize = ThemeSpec.Type.micro,
                    fontWeight = FontWeight.ExtraBold,
                    color = ThemeSemantics.textEmphatic,
                    style = Tabular,
                    maxLines = 1,
                )
            }
        }
    }
}

/** One programme in the forward list: its start, its name and how long it runs. */
@Composable
private fun NextRow(
    slot: GuideModel.Slot,
    now: Long,
    catchup: Boolean,
    focus: Modifier,
    onFocused: () -> Unit,
    onDetails: () -> Unit,
    onTune: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val phase = GuideModel.phase(slot, now)
    val ink = ThemeSemantics.controlInk(focused)
    val sub = if (focused) ink.copy(alpha = 0.7f) else ThemeSemantics.textTertiary
    Row(
        focus
            .fillMaxWidth()
            .height(44.dp)
            .controlSurface(focused = focused)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }.combinedClickableNoIndication(onClick = onDetails, onLongClick = onTune)
            .padding(horizontal = ThemeSpec.Space.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        Text(
            hhmm(slot.startMs),
            modifier = Modifier.width(64.dp),
            fontSize = ThemeSpec.Type.micro,
            color = sub,
            style = Tabular,
            maxLines = 1,
        )
        Text(
            slot.title,
            modifier = Modifier.weight(1f),
            fontSize = ThemeSpec.Type.cell,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.SemiBold,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            when {
                phase == GuideModel.Phase.LIVE -> stringResource(R.string.live_now)
                phase == GuideModel.Phase.PAST && catchup -> stringResource(R.string.live_aired)
                else -> stringResource(R.string.live_duration_min, (slot.stopMs - slot.startMs) / 60_000L)
            },
            fontSize = ThemeSpec.Type.micro,
            color = sub,
            style = Tabular,
            maxLines = 1,
        )
    }
}
