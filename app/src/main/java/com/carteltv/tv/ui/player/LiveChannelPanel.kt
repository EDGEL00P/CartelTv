package com.carteltv.tv.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.LiveChannels
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.ui.components.FocusMemoryStore
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.combinedClickableNoIndication
import com.carteltv.tv.ui.live.ChannelLogo
import com.carteltv.tv.ui.live.GroupChips
import com.carteltv.tv.ui.live.GuideData
import com.carteltv.tv.ui.live.LiveHorizon
import com.carteltv.tv.ui.live.channelsFor
import com.carteltv.tv.ui.settings.PinLatch
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.delay

/** The live layer over the picture: the channel list (OK) or the full guide (Left). The video keeps playing under both. */
internal enum class LiveOverlay { CHANNELS, GUIDE }

/** The list the viewer browses live TV through; it outlives one channel so the panel reopens where it was. */
internal object LiveBrowse {
    @Volatile var pick: String = "all"
}

/** The channel list closes on its own once the viewer stops using it, so it never sits over the picture forgotten. */
private const val PANEL_IDLE_MS = 15_000L

/** Walking the group rail rebuilds the channel list only once the cursor rests on a group. */
private const val RAIL_SETTLE_MS = 150L

private val RAIL_OPEN_WIDTH = 176.dp
private val RAIL_FOLDED_WIDTH = 32.dp
private val LIST_WIDTH = 360.dp

/** The playing row may not be laid out on the first frame; the panel asks for it a few times before giving up. */
private const val FOCUS_ATTEMPTS = 10
private const val FOCUS_RETRY_MS = 48L

/** The provider's channels and groups as the browse layer needs them; the lists come from LiveChannels' cache when it is warm. */
@Composable
private fun rememberLiveLists(client: XtreamClient): Pair<List<XtreamClient.LiveStream>, List<XtreamClient.Category>> {
    val all by produceState(LiveChannels.cached(), client) {
        suspendRunCatching { LiveChannels.all(client) }.getOrNull()?.let { value = it }
    }
    val groups by produceState(emptyList<XtreamClient.Category>(), client) {
        suspendRunCatching { LiveChannels.groups(client) }.getOrNull()?.let { value = it }
    }
    return all to groups
}

@Composable
private fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000L)
            value = System.currentTimeMillis()
        }
    }
    return now
}

/**
 * The channel list over the playing picture, drawn straight onto a scrim: groups on the left, the group's
 * channels with what is on now beside them, and the one under the cursor set large across the picture. It opens on the channel playing; OK tunes, hold OK keeps it as a favourite, Right
 * opens the full guide and Back closes. Channel up/down then walks the list a channel was tuned from.
 */
@Composable
internal fun LiveChannelPanel(
    playingId: Long?,
    onTune: (XtreamClient.LiveStream) -> Unit,
    onGuide: () -> Unit,
    onDismiss: () -> Unit,
) {
    val client = ProviderSession.current ?: return onDismiss()
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val (all, groups) = rememberLiveLists(client)
    val unlocked = PinLatch.isOpen("groups")
    val locked = remember { AppPreferences.channelGroupConfig().locked }
    var pick by remember { mutableStateOf(LiveBrowse.pick) }
    var railCursor by remember { mutableStateOf(pick) }
    LaunchedEffect(railCursor) {
        delay(RAIL_SETTLE_MS)
        pick = railCursor
        LiveBrowse.pick = railCursor
    }
    val channels = remember(all, groups, pick, unlocked) { channelsFor(pick, all, groups, unlocked) }
    val rail =
        remember(groups, unlocked) {
            buildList {
                add("all" to resources.getString(R.string.player_all_channels))
                add("fav" to resources.getString(R.string.player_favourites))
                add("recent" to resources.getString(R.string.player_recent))
                groups
                    .filter { unlocked || it.category_id !in locked }
                    .forEach { add(it.category_id to it.category_name) }
            }
        }
    val now = rememberNow()
    var spotId by remember { mutableStateOf(playingId) }

    var touched by remember { mutableIntStateOf(0) }
    LaunchedEffect(touched) {
        delay(PANEL_IDLE_MS)
        onDismiss()
    }
    BackHandler { onDismiss() }

    val listState = rememberLazyListState()
    val entry = remember { FocusRequester() }
    val entryIndex = channels.indexOfFirst { it.streamId == playingId }.coerceAtLeast(0)
    var opened by remember { mutableStateOf(false) }
    // The rail folds to a column of marks while the list holds focus, and opens as the cursor enters it.
    var railOpen by remember { mutableStateOf(false) }
    val railWidth by animateDpAsState(
        if (railOpen) RAIL_OPEN_WIDTH else RAIL_FOLDED_WIDTH,
        ThemeSpec.Motion.tweenMid(),
        label = "railWidth",
    )
    // The rail cannot take focus until the list holds it, so the panel always opens on the channel playing.
    LaunchedEffect(channels.isNotEmpty()) {
        if (opened || channels.isEmpty()) return@LaunchedEffect
        listState.scrollToItem((entryIndex - 3).coerceAtLeast(0))
        repeat(FOCUS_ATTEMPTS) {
            if (suspendRunCatching { entry.awaitFocus() }.getOrDefault(false)) {
                opened = true
                return@LaunchedEffect
            }
            delay(FOCUS_RETRY_MS)
        }
        opened = true
    }
    LaunchedEffect(pick) { if (opened) listState.scrollToItem(0) }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    0f to PlayerChrome.floor.copy(alpha = 0.92f),
                    0.42f to PlayerChrome.floor.copy(alpha = 0.7f),
                    0.68f to Color.Transparent,
                ),
            ).background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to PlayerChrome.floor.copy(alpha = 0.82f)))
            .ambientGlow()
            .onPreviewKeyEvent {
                closeOnBack(it, onDismiss) ||
                    run {
                        if (it.type == KeyEventType.KeyDown) touched++
                        false
                    }
            },
    ) {
        Row(
            Modifier
                .fillMaxHeight()
                .padding(start = ThemeSpec.Safe.horizontal, top = ThemeSpec.Safe.vertical, bottom = ThemeSpec.Safe.vertical),
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg),
        ) {
            LazyColumn(
                Modifier
                    .width(railWidth)
                    .fillMaxHeight()
                    .onFocusChanged { railOpen = it.hasFocus }
                    .focusRestorer(),
                verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
            ) {
                item(key = "eyebrow") {
                    PlayerEyebrow(
                        if (railOpen) stringResource(R.string.player_groups) else "",
                        Modifier.padding(start = ThemeSpec.Space.cozy, top = ThemeSpec.Space.md, bottom = ThemeSpec.Space.sm),
                        PlayerChrome.inkDim,
                    )
                }
                itemsIndexed(rail, key = { _, g -> g.first }) { _, (id, label) ->
                    PanelRow(
                        selected = railOpen && id == pick,
                        modifier = Modifier.focusProperties { canFocus = opened },
                        onFocused = { if (opened) railCursor = id },
                        onClick = { railCursor = id },
                    ) { ink, focused ->
                        // Folded, the label keeps its line so the row's height, and the scroll position, hold.
                        Text(
                            label,
                            modifier = Modifier.alpha(if (railOpen) 1f else 0f),
                            fontSize = ThemeSpec.Type.label,
                            fontWeight = if (id == pick) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (focused || id == pick) ink else PlayerChrome.inkMuted,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!railOpen) {
                            Box(
                                Modifier
                                    .align(Alignment.CenterStart)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (id == pick) ThemeSemantics.accent else PlayerChrome.hairline),
                            )
                        }
                    }
                }
            }
            Column(Modifier.width(LIST_WIDTH).fillMaxHeight()) {
                PanelHeader(rail.firstOrNull { it.first == pick }?.second ?: stringResource(R.string.player_channels), channels.size)
                if (channels.isEmpty()) {
                    Text(
                        if (all.isEmpty()) {
                            stringResource(
                                R.string.player_loading_channels,
                            )
                        } else {
                            stringResource(R.string.player_nothing_in_this_group)
                        },
                        fontSize = ThemeSpec.Type.label,
                        color = PlayerChrome.inkDim,
                        modifier = Modifier.padding(ThemeSpec.Space.md),
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).fillMaxWidth().focusRestorer(entry),
                        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
                    ) {
                        itemsIndexed(channels, key = { _, s -> s.streamId }) { index, stream ->
                            GuideData.loadDetached(ctx, client, stream.streamId)
                            val slots = GuideData.slots[stream.streamId].orEmpty()
                            val slot = slots.firstOrNull { GuideModel.phase(it, now) == GuideModel.Phase.LIVE }
                            PanelRow(
                                selected = stream.streamId == playingId,
                                modifier =
                                    (if (index == entryIndex) Modifier.focusRequester(entry) else Modifier)
                                        .onPreviewKeyEvent {
                                            if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) {
                                                onGuide()
                                                true
                                            } else {
                                                false
                                            }
                                        },
                                onFocused = { spotId = stream.streamId },
                                onLongClick = {
                                    AppPreferences.toggleFav("live:${stream.streamId}")
                                    val name = GuideModel.displayName(stream.name)
                                    TransientStatus.show(
                                        if (AppPreferences.isFav(
                                                "live:${stream.streamId}",
                                            )
                                        ) {
                                            resources.getString(
                                                R.string.player_added_to_favourites,
                                                name,
                                            )
                                        } else {
                                            resources.getString(R.string.player_removed_from_favourites, name)
                                        },
                                    )
                                },
                                onClick = {
                                    // Channel up/down after this walks the list the channel came from.
                                    ChannelTuning.zapList = channels
                                    onTune(stream)
                                },
                            ) { ink, focused ->
                                ChannelRowContent(
                                    stream = stream,
                                    number = channelNumberOf(all, stream).takeIf { it > 0 } ?: (index + 1),
                                    slot = slot,
                                    now = now,
                                    playing = stream.streamId == playingId,
                                    focused = focused,
                                    ink = ink,
                                )
                            }
                        }
                    }
                }
                PanelHints()
            }
        }
        ChannelSpotlight(
            // A group change can leave the last focused channel off the list; the card then shows the entry row.
            channel = { channels.firstOrNull { it.streamId == spotId } ?: channels.getOrNull(entryIndex) },
            number = { s -> channelNumberOf(all, s).takeIf { it > 0 } ?: (channels.indexOf(s) + 1) },
            now = now,
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = ThemeSpec.Safe.horizontal, bottom = ThemeSpec.Safe.vertical),
        )
    }
}

/**
 * Back closes the layer. Compose turns an unclaimed Back press into a focus exit before BackHandler hears it,
 * which strands focus and leaves the layer up, so the layer claims the press itself: down is swallowed and up closes it.
 */
private fun closeOnBack(
    ev: androidx.compose.ui.input.key.KeyEvent,
    onDismiss: () -> Unit,
): Boolean {
    if (ev.key != Key.Back) return false
    if (ev.type == KeyEventType.KeyUp) onDismiss()
    return true
}

@Composable
private fun PanelHeader(
    label: String,
    count: Int,
) {
    Column(
        Modifier.fillMaxWidth().padding(
            start = ThemeSpec.Space.cozy,
            end = ThemeSpec.Space.cozy,
            top = ThemeSpec.Space.md,
            bottom = ThemeSpec.Space.md,
        ),
    ) {
        PlayerEyebrow(
            if (count >
                0
            ) {
                stringResource(R.string.player_channels_2, count)
            } else {
                stringResource(R.string.player_channels)
            },
            color = PlayerChrome.inkDim,
        )
        Text(
            label,
            fontSize = ThemeSpec.Type.titleL,
            fontFamily = ThemeSpec.Font.display,
            fontWeight = FontWeight.Bold,
            letterSpacing = ThemeSpec.Type.trackHeadline,
            color = PlayerChrome.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PanelHints() {
    Text(
        stringResource(R.string.player_ok_watch_hold_ok_favourite_guide),
        fontSize = ThemeSpec.Type.micro,
        color = PlayerChrome.inkDim,
        maxLines = 1,
        modifier = Modifier.fillMaxWidth().padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.md),
    )
}

/**
 * One focusable row of the panel. Focus lights it into the player's solid capsule with a halo; the
 * playing channel or chosen group carries an accent bar at its leading edge instead of a fill.
 */
@Composable
private fun PanelRow(
    selected: Boolean,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    content: @Composable BoxScope.(ink: Color, focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(ThemeSpec.Card.corner)
    val bar = ThemeSemantics.accent
    val fill by animateColorAsState(
        if (focused) PlayerChrome.focusFill else PlayerChrome.focusFill.copy(alpha = 0f),
        ThemeSpec.Motion.tweenMid(),
        label = "panelRow",
    )
    val ink by animateColorAsState(
        if (focused) PlayerChrome.onFocusFill else PlayerChrome.ink,
        ThemeSpec.Motion.tweenMid(),
        label = "panelInk",
    )
    Box(
        modifier
            .fillMaxWidth()
            .playerHalo(focused, shape)
            .clip(shape)
            .background(fill)
            .drawWithContent {
                drawContent()
                if (selected && !focused) {
                    val w = 3.dp.toPx()
                    val inset = size.height * 0.24f
                    drawRoundRect(bar, Offset(0f, inset), Size(w, size.height - inset * 2f), CornerRadius(w / 2f))
                }
            }.onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }.combinedClickableNoIndication(onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.md),
    ) {
        content(ink, focused)
    }
}

@Composable
private fun ChannelRowContent(
    stream: XtreamClient.LiveStream,
    number: Int,
    slot: GuideModel.Slot?,
    now: Long,
    playing: Boolean,
    focused: Boolean,
    ink: Color,
) {
    val muted = ink.copy(alpha = 0.66f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            number.toString(),
            modifier = Modifier.width(44.dp),
            fontSize = ThemeSpec.Type.meta,
            fontWeight = FontWeight.SemiBold,
            color = if (playing && !focused) ThemeSemantics.accentBright else muted,
            style = PlayerTabular,
            maxLines = 1,
        )
        ChannelLogo(stream, 36.dp)
        Spacer(Modifier.width(ThemeSpec.Space.lg))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    GuideModel.displayName(stream.name),
                    modifier = Modifier.weight(1f, fill = false),
                    fontSize = ThemeSpec.Type.meta,
                    fontFamily = ThemeSpec.Font.broadcast,
                    fontWeight = FontWeight.SemiBold,
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (playing) {
                    Spacer(Modifier.width(ThemeSpec.Space.md))
                    LiveDot(color = if (focused) ink else ThemeSemantics.live)
                }
            }
            // A channel without guide data is just its name: no placeholder line to read past.
            if (slot != null) {
                Text(
                    slot.title,
                    fontSize = ThemeSpec.Type.label,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    Modifier
                        .padding(top = ThemeSpec.Space.sm)
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(ink.copy(alpha = 0.14f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(programmeProgress(now, slot.startMs, slot.stopMs))
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(if (focused) ink else ThemeSemantics.accent),
                    )
                }
            }
        }
    }
}

/**
 * The full guide over the playing picture: the same horizon as the Live TV page, opened on the channel
 * playing and the list the panel last showed. OK on a programme tunes its channel; Back returns to the picture.
 */
@Composable
internal fun LiveGuideOverlay(
    playingId: Long?,
    onTune: (XtreamClient.LiveStream) -> Unit,
    onDismiss: () -> Unit,
) {
    val client = ProviderSession.current ?: return onDismiss()
    val ctx = LocalContext.current
    val (all, groups) = rememberLiveLists(client)
    val unlocked = PinLatch.isOpen("groups")
    var pick by remember { mutableStateOf(LiveBrowse.pick) }
    val channels = remember(all, groups, pick, unlocked) { channelsFor(pick, all, groups, unlocked) }
    var selectedId by remember { mutableStateOf(playingId) }
    val zone = "player-guide:$pick"
    // The guide restores focus from memory; seeding it opens it on the channel playing.
    remember(zone) {
        playingId?.let { FocusMemoryStore.remember(zone, it.toString()) }
        true
    }
    val now = rememberNow()
    BackHandler { onDismiss() }

    fun tune(stream: XtreamClient.LiveStream) {
        ChannelTuning.zapList = channels
        onTune(stream)
    }

    Column(
        Modifier
            .fillMaxSize()
            // The picture is the stage, shaded as the deck shades its artwork: the guide's glass carries the contrast.
            .drawBehind {
                drawRect(
                    Brush.horizontalGradient(
                        0f to PlayerChrome.floor.copy(alpha = 0.70f),
                        0.6f to PlayerChrome.floor.copy(alpha = 0.25f),
                    ),
                )
                drawRect(
                    Brush.verticalGradient(
                        0f to PlayerChrome.floor.copy(alpha = 0.45f),
                        0.2f to Color.Transparent,
                        0.45f to Color.Transparent,
                        1f to PlayerChrome.floor.copy(alpha = 0.75f),
                    ),
                )
            }.ambientGlow()
            .onPreviewKeyEvent { closeOnBack(it, onDismiss) }
            .padding(top = ThemeSpec.Safe.vertical, bottom = ThemeSpec.Space.sm),
    ) {
        GroupChips(groups, pick) { next ->
            pick = next
            LiveBrowse.pick = next
        }
        if (channels.isEmpty()) {
            Text(
                if (all.isEmpty()) {
                    stringResource(
                        R.string.player_loading_channels,
                    )
                } else {
                    stringResource(R.string.player_nothing_in_this_group)
                },
                fontSize = ThemeSpec.Type.label,
                color = PlayerChrome.inkDim,
                modifier = Modifier.padding(start = ThemeSpec.Space.margin, top = ThemeSpec.Space.md),
            )
        } else {
            LiveHorizon(
                channels = channels,
                selectedId = selectedId,
                zone = zone,
                now = now,
                client = client,
                ctx = ctx,
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(start = ThemeSpec.Space.margin, end = ThemeSpec.Safe.horizontal, top = ThemeSpec.Space.sm),
                onSelect = { selectedId = it.streamId },
                onWatch = ::tune,
                onTune = { s, _ -> tune(s) },
                onDetails = { s, _ -> tune(s) },
                hint = stringResource(R.string.player_ok_watch_back_to_picture),
            )
        }
    }
}
