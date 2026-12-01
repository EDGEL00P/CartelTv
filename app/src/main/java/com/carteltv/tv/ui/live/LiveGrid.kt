package com.carteltv.tv.ui.live

import android.content.Context
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.ui.components.BoardReadout
import com.carteltv.tv.ui.components.BoardRule
import com.carteltv.tv.ui.components.FocusMemoryStore
import com.carteltv.tv.ui.components.combinedClickableNoIndication
import com.carteltv.tv.ui.components.entryFocus
import com.carteltv.tv.ui.components.keyFocusTarget
import com.carteltv.tv.ui.components.rememberKeyFocusRegistry
import com.carteltv.tv.ui.components.restoreKeyFocus
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.components.scrollEdgeFade
import com.carteltv.tv.ui.components.shimmer
import com.carteltv.tv.ui.player.endsInLabel
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.ThemeTypography
import com.carteltv.tv.ui.theme.boardRow
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusScaleState
import com.carteltv.tv.ui.theme.focusSurface
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

/** Minutes visible without scrolling: the viewport spans about two and a half hours, as the broadcast grids do. */
private const val VIEW_MINUTES = 150f

/** How far ahead the grid reaches; the guide data is loaded per channel within it. */
private const val AHEAD_MS = 6L * 60 * 60_000L

private const val HOUR_MS = 60 * 60_000L

/** The seam between neighbouring blocks, cut from each block's width. */
private const val SEAM_DP = 2f

/** A block whose body is narrower than this carries the title alone. */
private val TIME_FROM = 96.dp

/** A block this wide also says how long the programme on now has left. */
private val PROGRESS_FROM = 216.dp

/** How much of the viewport the opening position keeps behind "now", so a little of what just started is visible. */
private const val OPEN_BEHIND = 0.10f

private val BLOCK: Shape = RoundedCornerShape(ThemeSpec.Card.cornerSm)
private val HEAD: Shape = RoundedCornerShape(ThemeSpec.Card.cornerSm)

/** What the board says about the thing in focus: the one readout above the ruler. */
private data class Reading(
    val label: String,
    val facts: String?,
    val action: String,
    val state: String? = null,
)

/**
 * The live guide as a grid, the shape the broadcast guides use: channels down the left, time running forward
 * along one shared axis, a continuous now-line across it, and every programme a plate on the floor. Up and down
 * move between channels, right and left through time; OK plays a live programme and opens the details sheet for
 * the rest.
 *
 * The board's header is one readout line — the focused programme, its channel and time, and what OK does — so the
 * viewer never has to open a sheet to find out what a block is. A [recenter] change returns the axis to now.
 */
@Composable
internal fun LiveGrid(
    channels: List<XtreamClient.LiveStream>,
    selectedId: Long?,
    zone: String,
    now: Long,
    client: XtreamClient,
    ctx: Context,
    modifier: Modifier,
    onSelect: (XtreamClient.LiveStream) -> Unit,
    onWatch: (XtreamClient.LiveStream) -> Unit,
    onSheet: (XtreamClient.LiveStream, GuideModel.Slot) -> Unit,
    /** Hold OK on a channel; only for hosts that show [com.carteltv.tv.ui.components.TvDialogs]. */
    onFixGuide: ((XtreamClient.LiveStream) -> Unit)? = null,
    /** Bumped by the host's Now control; returns the time axis to the current minute. */
    recenter: Int = 0,
) {
    val listState = rememberLazyListState()
    val timeScroll = rememberScrollState()
    val firstFocus = remember { FocusRequester() }
    val focusRegistry = rememberKeyFocusRegistry()
    val channelKeys = remember(channels) { channels.map { it.streamId.toString() } }
    val hasRestorableFocus = FocusMemoryStore.peek(zone) in channelKeys
    LaunchedEffect(zone) {
        restoreKeyFocus(zone, channelKeys, focusRegistry) { listState.scrollToItem(it) }
    }
    val selectedIndex = channels.indexOfFirst { it.streamId == selectedId }
    val selectedKey = channels.getOrNull(selectedIndex)?.streamId

    val watch = stringResource(R.string.live_action_watch)
    val details = stringResource(R.string.live_action_details)
    val scope = stringResource(R.string.live_board_channels, channels.size)
    val liveLabel = stringResource(R.string.common_live)
    var reading by remember { mutableStateOf<Reading?>(null) }

    val windowStart = now - now % GuideModel.SLOT_MS
    val windowEnd = windowStart + AHEAD_MS

    Column(modifier) {
        BoardReadout(
            label = reading?.label ?: scope,
            facts = reading?.facts ?: "${hhmm(windowStart)}  \u2013  ${hhmm(windowEnd)}",
            action = reading?.action ?: "",
            state = reading?.state,
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val density = LocalDensity.current
            // The channel column widens with the text setting, so a name is not cut down to an initial at 140%.
            val head = if (ThemeTypography.scale > 1.15f) ThemeSpec.Layout.boardGridHeadLarge else ThemeSpec.Layout.boardGridHead
            val pxPerMin = (maxWidth - head).value / VIEW_MINUTES
            val windowWidth = ((AHEAD_MS / 60_000f) * pxPerMin).dp
            val nowX = (((now - windowStart) / 60_000f) * pxPerMin).dp
            // Hour boundaries hand the eye a fixed ruler to read the blocks against.
            val hourRules =
                remember(windowStart, pxPerMin) {
                    buildList {
                        var t = windowStart - windowStart % HOUR_MS
                        if (t < windowStart) t += HOUR_MS
                        while (t < windowEnd) {
                            add((t - windowStart) / 60_000f * pxPerMin)
                            t += HOUR_MS
                        }
                    }
                }
            val headPx = with(density) { head.toPx() }
            val nowPx = with(density) { nowX.toPx() }
            val rule = ThemeSemantics.hairline

            // The guide opens with now just inside the left edge; a host's Now control reopens it there.
            LaunchedEffect(zone, recenter) {
                snapshotFlow { timeScroll.maxValue }.first { it > 0 }
                val behind = with(density) { (maxWidth * OPEN_BEHIND).toPx() }
                timeScroll.scrollTo((nowPx - behind).roundToInt().coerceAtLeast(0))
            }

            Column {
                TimeRuler(windowStart, windowEnd, pxPerMin, windowWidth, nowX, head, timeScroll)
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(vertical = ThemeSpec.Space.sm),
                        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(channels, key = { _, stream -> stream.streamId }) { index, stream ->
                            GuideData.loadDetached(ctx, client, stream.streamId)
                            val isSelected = stream.streamId == selectedKey
                            GridRow(
                                stream = stream,
                                number = stream.num.takeIf { it > 0 } ?: (index + 1),
                                selected = isSelected,
                                now = now,
                                pxPerMin = pxPerMin,
                                windowStart = windowStart,
                                windowEnd = windowEnd,
                                windowWidth = windowWidth,
                                hourRules = hourRules,
                                rule = rule,
                                timeScroll = timeScroll,
                                headFocus =
                                    Modifier
                                        .keyFocusTarget(focusRegistry, zone, stream.streamId.toString())
                                        .then(
                                            if (index == 0) {
                                                Modifier.entryFocus(key = zone, enabled = !hasRestorableFocus, requester = firstFocus)
                                            } else {
                                                Modifier
                                            },
                                        ),
                                onHeadFocused = {
                                    val slots = GuideData.slots[stream.streamId].orEmpty()
                                    val onNow =
                                        slots.firstOrNull { GuideModel.phase(it, now) == GuideModel.Phase.LIVE }
                                            ?: slots.firstOrNull { it.stopMs > now }
                                    val onLive = onNow != null && GuideModel.phase(onNow, now) == GuideModel.Phase.LIVE
                                    reading =
                                        Reading(
                                            label = GuideModel.displayName(stream.name),
                                            facts =
                                                onNow?.let {
                                                    "${it.title}  \u00b7  ${hhmm(it.startMs)}  \u2013  ${hhmm(it.stopMs)}"
                                                },
                                            action = watch,
                                            state = liveLabel.takeIf { onLive },
                                        )
                                    onSelect(stream)
                                },
                                onCellFocused = { slot ->
                                    reading =
                                        Reading(
                                            label = slot.title,
                                            facts = "${hhmm(slot.startMs)}  \u2013  ${hhmm(slot.stopMs)}  \u00b7  " +
                                                GuideModel.displayName(stream.name),
                                            action = if (GuideModel.phase(slot, now) == GuideModel.Phase.LIVE) watch else details,
                                            state = liveLabel.takeIf { GuideModel.phase(slot, now) == GuideModel.Phase.LIVE },
                                        )
                                    onSelect(stream)
                                },
                                onWatch = { onWatch(stream) },
                                onSheet = { onSheet(stream, it) },
                                onFixGuide = onFixGuide?.let { fix -> { fix(stream) } },
                            )
                        }
                    }
                    // One line across every lane, so "now" reads as a single clock face, not a mark per row.
                    Box(
                        Modifier
                            .offset { IntOffset((headPx + nowPx - timeScroll.value).roundToInt(), 0) }
                            .width(2.dp)
                            .fillMaxHeight()
                            .graphicsLayer { alpha = if (headPx + nowPx - timeScroll.value >= headPx) 1f else 0f }
                            .background(ThemeSemantics.accent),
                    )
                }
            }
        }
    }
}

/**
 * Half-hour marks over the same window the lanes draw, under one foot rule: an hour carries a heavier label
 * and a full tick, a half a hairline tick, and the now-line's head stands in the ruler so the axis reads as a
 * clock rather than a ruler.
 */
@Composable
private fun TimeRuler(
    windowStart: Long,
    windowEnd: Long,
    pxPerMin: Float,
    windowWidth: Dp,
    nowX: Dp,
    head: Dp,
    timeScroll: ScrollState,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.height(ThemeSpec.Layout.boardGridHeader)) {
            Spacer(Modifier.width(head))
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                // The label the window's edge would cut in half is dropped, and the edge itself is feathered, so
                // the ruler never shows half an hour or half a word at 140%.
                val shift = with(LocalDensity.current) { timeScroll.value.toDp() }
                Box(
                    Modifier
                        .fillMaxSize()
                        .horizontalScroll(timeScroll)
                        .scrollEdgeFade(timeScroll),
                ) {
                Box(
                    Modifier
                        .width(windowWidth)
                        .fillMaxHeight()
                        // A tick per half hour, a longer one per hour: the field's own scale, read before any label.
                        .drawBehind {
                            var t = windowStart
                            while (t < windowEnd) {
                                val hour = t % HOUR_MS == 0L
                                val x = ((t - windowStart) / 60_000f * pxPerMin).dp.toPx()
                                val tall = if (hour) 8.dp.toPx() else 4.dp.toPx()
                                drawLine(
                                    if (hour) ThemeSemantics.textTertiary else ThemeSemantics.hairline,
                                    Offset(x, size.height - tall),
                                    Offset(x, size.height),
                                    1.dp.toPx(),
                                )
                                t += GuideModel.SLOT_MS
                            }
                        },
                ) {
                    var t = windowStart
                    while (t < windowEnd) {
                        val hour = t % HOUR_MS == 0L
                        val x = (((t - windowStart) / 60_000f) * pxPerMin).dp
                        if (x >= shift) {
                            Row(
                                Modifier
                                    .offset(x = x)
                                    .fillMaxHeight()
                                    .padding(start = ThemeSpec.Space.cozy, bottom = ThemeSpec.Space.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    hhmm(t),
                                    fontSize = ThemeSpec.Type.micro,
                                    fontWeight = if (hour) FontWeight.ExtraBold else FontWeight.Normal,
                                    color = if (hour) ThemeSemantics.textEmphatic else ThemeSemantics.textTertiary,
                                    style = Tabular,
                                    maxLines = 1,
                                )
                            }
                        }
                        t += GuideModel.SLOT_MS
                    }
                    // The now-line's head: a tick under the labels, so the clock never cuts through an hour's type.
                    Box(
                        Modifier
                            .offset(x = nowX)
                            .align(Alignment.BottomStart)
                            .width(2.dp)
                            .height(12.dp)
                            .background(ThemeSemantics.accent),
                    )
                }
                }
            }
        }
        BoardRule()
    }
}

/** One channel: its head (number, mark, name) and the lane of programme plates. */
@Composable
private fun GridRow(
    stream: XtreamClient.LiveStream,
    number: Int,
    selected: Boolean,
    now: Long,
    pxPerMin: Float,
    windowStart: Long,
    windowEnd: Long,
    windowWidth: Dp,
    hourRules: List<Float>,
    rule: androidx.compose.ui.graphics.Color,
    timeScroll: ScrollState,
    headFocus: Modifier,
    onHeadFocused: () -> Unit,
    onCellFocused: (GuideModel.Slot) -> Unit,
    onWatch: () -> Unit,
    onSheet: (GuideModel.Slot) -> Unit,
    onFixGuide: (() -> Unit)?,
) {
    var headFocused by remember { mutableStateOf(false) }
    val name = GuideModel.displayName(stream.name)
    val slots = GuideData.slots[stream.streamId].orEmpty()
    val loaded = GuideData.slots.containsKey(stream.streamId)
    val live = slots.firstOrNull { GuideModel.phase(it, now) == GuideModel.Phase.LIVE }
    Column(Modifier.fillMaxWidth().height(ThemeSpec.Layout.boardGridRow)) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
        Box(
            headFocus
                .width(ThemeSpec.Layout.boardGridHead)
                .fillMaxHeight()
                // A row, not a card: the channel column sits on the floor under one foot rule, and only focus raises it.
                .boardRow(headFocused, HEAD, live = live != null, foot = false)
                .onFocusChanged {
                    headFocused = it.isFocused
                    if (it.isFocused) onHeadFocused()
                }.combinedClickableNoIndication(onClick = onWatch, onLongClick = onFixGuide),
        ) {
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
                    color = if (selected) ThemeSemantics.accent else ThemeSemantics.textTertiary,
                    style = Tabular,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                )
                ChannelMark(stream, ThemeSpec.Layout.boardLogo)
                Text(
                    name,
                    modifier = Modifier.weight(1f),
                    fontSize = ThemeSpec.Type.meta,
                    fontFamily = ThemeSpec.Font.broadcast,
                    fontWeight = FontWeight.Bold,
                    color = ThemeSemantics.textEmphatic,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // How far through its programme the channel is, read along the head's own foot.
            if (live != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(2.dp)
                        .progress(GuideModel.progress(live, now), track = ThemeSemantics.hairline) {
                            if (headFocused) ThemeSemantics.stage else ThemeSemantics.accent
                        },
                )
            }
        }
        // The lane scrolls on the shared time axis; the head stays put beside it. Re-entering the row from
        // above or below lands on the programme the viewer left.
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .restoreRowFocus()
                .focusGroup()
                .horizontalScroll(timeScroll)
                .scrollEdgeFade(timeScroll),
        ) {
            Box(
                Modifier
                    .width(windowWidth)
                    .fillMaxHeight()
                    .drawBehind {
                        for (x in hourRules) {
                            drawLine(rule, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                        }
                    },
            ) {
                when {
                    !loaded -> {
                        Box(
                            Modifier
                                .offset(x = ThemeSpec.Space.md)
                                .width((60 * pxPerMin).dp)
                                .fillMaxHeight()
                                .padding(vertical = ThemeSpec.Space.sm)
                                .clip(BLOCK)
                                .background(ThemeSemantics.surfaceRest)
                                .shimmer(),
                        )
                    }

                    slots.isEmpty() -> {
                        Text(
                            stringResource(R.string.live_no_guide_information),
                            modifier = Modifier.align(Alignment.CenterStart).padding(start = ThemeSpec.Space.lg),
                            fontSize = ThemeSpec.Type.micro,
                            color = ThemeSemantics.textTertiary,
                            maxLines = 1,
                        )
                    }

                    else -> {
                        for (cell in GuideModel.cells(slots, windowStart, windowEnd, now)) {
                            ProgrammeBlock(
                                cell = cell,
                                now = now,
                                pxPerMin = pxPerMin,
                                onFocused = { onCellFocused(cell.slot) },
                                onWatch = onWatch,
                                onSheet = { onSheet(cell.slot) },
                            )
                        }
                    }
                }
            }
        }
            BoardRule()
        }
    }
}

/** One programme on one channel: a plate sized by its duration, live ones edged and barred in the accent. */
@Composable
private fun ProgrammeBlock(
    cell: GuideModel.Cell,
    now: Long,
    pxPerMin: Float,
    onFocused: () -> Unit,
    onWatch: () -> Unit,
    onSheet: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val live = cell.phase == GuideModel.Phase.LIVE
    val past = cell.phase == GuideModel.Phase.PAST
    val width = ((cell.widthMin * pxPerMin) - SEAM_DP).dp
    val times = "${hhmm(cell.slot.startMs)} \u2013 ${hhmm(cell.slot.stopMs)}"
    Box(
        Modifier
            .offset(x = (cell.offsetMin * pxPerMin).dp)
            .width(width)
            .fillMaxHeight()
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact))
            .focusSurface(focused, BLOCK, idle = if (live) ThemeSemantics.accent else ThemeSemantics.hairline)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }.combinedClickableNoIndication(onClick = if (live) onWatch else onSheet),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
        ) {
            Text(
                cell.slot.title,
                fontSize = ThemeSpec.Type.cell,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = FontWeight.Bold,
                color = if (past) ThemeSemantics.textSecondary else ThemeSemantics.textEmphatic,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (width >= TIME_FROM) {
                Text(
                    if (live && width >= PROGRESS_FROM) "$times  \u00b7  ${endsInLabel(cell.slot, now)}" else times,
                    fontSize = ThemeSpec.Type.micro,
                    color = if (past) ThemeSemantics.textTertiary else ThemeSemantics.textSecondary,
                    style = Tabular,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (live) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .progress(GuideModel.progress(cell.slot, now), track = ThemeSemantics.hairline) {
                        ThemeSemantics.accent
                    },
            )
        }
    }
}
