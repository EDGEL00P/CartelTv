package com.carteltv.tv.ui.player
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusScaleState
import java.util.Locale

/**
 * The audio or subtitle tracks of what is playing. With [timing], the panel offers a row that swaps
 * it for the timing strip, so the correction is made with the picture in view. With [online], the
 * subtitle panel offers a search for subtitles the stream does not carry.
 */
@Composable
internal fun TrackPickerOverlay(
    player: ExoPlayer,
    trackType: TrackType,
    onDismiss: () -> Unit,
    timing: PlayerTiming? = null,
    online: PlayerOnlineSubtitles? = null,
    onUserSelection: () -> Unit = {},
    /** Told what the viewer picked, for a host that keeps the choice for the rest of the series. */
    onRemember: (TrackRow) -> Unit = {},
) {
    var adjusting by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    BackHandler { if (finding) finding = false else onDismiss() }
    if (adjusting && timing != null) {
        TimingBar(trackType, timing.ms(trackType)) { timing.set(trackType, it, player) }
        return
    }
    val focus = remember { FocusRequester() }
    val listState = rememberLazyGridState()

    // ExoPlayer can discover HLS subtitle tracks after playback starts, so follow the live list
    // instead of freezing it when the picker opens.
    var currentTracks by remember(player) { mutableStateOf(player.currentTracks) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onTracksChanged(updated: Tracks) {
                    currentTracks = updated
                }
            }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val pickerCtx = LocalContext.current
    val options = remember(currentTracks, trackType) { getTrackList(pickerCtx, currentTracks, trackType, pickerCtx::getString) }
    val focusIdx = options.indexOfFirst { it.isSelected }.coerceAtLeast(0)
    val available = options.count { !it.isOff }
    val recommended =
        remember(options, trackType) {
            recommendedRow(
                options,
                trackType,
                Locale.getDefault().language,
            )
        }
    val search = online?.takeIf { trackType == TrackType.SUBTITLE && it.offered }
    val timed = timing?.takeIf { available > 0 && it.offers(trackType) }

    // Also when the online page hands the panel back.
    LaunchedEffect(finding) {
        if (finding) return@LaunchedEffect
        if (focusIdx > 0 && focusIdx < options.size) listState.scrollToItem(focusIdx)
        suspendRunCatching { focus.awaitFocus() }
    }

    Box(
        Modifier.fillMaxSize().background(ThemeSemantics.scrimModal).dismissScrim { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .trapFocus()
                .widthIn(max = 620.dp)
                .fillMaxHeight(0.8f)
                .playerPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                .padding(ThemeSpec.Space.lg),
        ) {
            if (finding && search != null) {
                OnlineSubtitleList(search, player) {
                    onUserSelection()
                    onDismiss()
                }
            } else {
                TrackList(
                    trackType = trackType,
                    options = options,
                    listState = listState,
                    focus = focus,
                    recommended = recommended,
                    onPicked = { track ->
                        if (trackType == TrackType.SUBTITLE) online?.chosen(currentTracks, track)
                        selectTrack(player, trackType, track)
                        onRemember(track)
                        onUserSelection()
                        onDismiss()
                    },
                )
                if (search != null || timed != null) {
                    Spacer(Modifier.height(ThemeSpec.Space.sm))
                    Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                        if (search != null) {
                            PickerActionRow(
                                PlayerGlyph.SEARCH,
                                stringResource(R.string.player_find_subtitles_online),
                                stringResource(R.string.player_find_subtitles_online_detail),
                                // With no tracks to list, this row is where the panel's focus starts.
                                modifier = Modifier.weight(1f).then(if (available == 0) Modifier.focusRequester(focus) else Modifier),
                            ) { finding = true }
                        }
                        if (timed != null) TimingRow(trackType, timed.ms(trackType), Modifier.weight(1f)) { adjusting = true }
                    }
                }
            }
            Spacer(Modifier.height(ThemeSpec.Space.cozy))
            Text(
                stringResource(if (finding) R.string.player_press_back_for_tracks else R.string.player_press_back_to_close),
                fontSize = ThemeSpec.Type.label,
                color = PlayerChrome.inkDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The panel's own page: its header, then the tracks or the line that says there are none. */
@Composable
private fun ColumnScope.TrackList(
    trackType: TrackType,
    options: List<TrackRow>,
    listState: LazyGridState,
    focus: FocusRequester,
    recommended: TrackRow?,
    onPicked: (TrackRow) -> Unit,
) {
    val focusIdx = options.indexOfFirst { it.isSelected }.coerceAtLeast(0)
    val available = options.count { !it.isOff }
    PickerHeader(
        if (trackType == TrackType.AUDIO) PlayerGlyph.VOICE else PlayerGlyph.SUBS,
        if (trackType == TrackType.AUDIO) stringResource(R.string.player_audio_tracks) else stringResource(R.string.player_subtitles),
        if (available == 0) stringResource(R.string.player_none) else "$available",
        if (available ==
            0
        ) {
            stringResource(R.string.player_no_options_in_this_stream)
        } else {
            stringResource(R.string.player_press_ok_to_select)
        },
    )
    if (available == 0) {
        Text(
            if (trackType == TrackType.SUBTITLE) {
                stringResource(R.string.player_no_subtitle_tracks_were_found_in)
            } else {
                stringResource(R.string.player_no_audio_tracks_were_found_in)
            },
            fontSize = ThemeSpec.Type.meta,
            color = PlayerChrome.inkMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(1),
        state = listState,
        // Only the list flexes, so the header and footer stay on-screen and the grid scrolls within.
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
    ) {
        itemsIndexed(
            options,
            key = { _, track -> "${track.groupIndex}_${track.trackIndex}_${track.isOff}" },
            contentType = { _, _ -> "track" },
        ) { idx, track ->
            TrackRowItem(
                track = track,
                focus = focus,
                focusHere = idx == focusIdx,
                recommended = track == recommended,
                onClick = { onPicked(track) },
            )
        }
    }
}

/** A picker panel's top: its mark and name, a count where there is one, and a line of guidance. */
@Composable
internal fun PickerHeader(
    glyph: PlayerGlyph,
    title: String,
    count: String?,
    hint: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
        PlayerGlyphIcon(glyph, ThemeSemantics.accentBright, 22.dp)
        Text(
            title,
            fontSize = ThemeSpec.Type.title,
            fontWeight = FontWeight.Bold,
            fontFamily = ThemeSpec.Font.broadcast,
            color = PlayerChrome.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (count != null) {
            Text(
                count,
                fontSize = ThemeSpec.Type.micro,
                fontWeight = FontWeight.Bold,
                fontFamily = ThemeSpec.Font.mono,
                color = PlayerChrome.inkDim,
                maxLines = 1,
            )
        }
    }
    Text(
        hint,
        fontSize = ThemeSpec.Type.label,
        color = PlayerChrome.inkDim,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(ThemeSpec.Space.cozy))
    Box(Modifier.fillMaxWidth().height(1.dp).background(PlayerChrome.hairline))
    Spacer(Modifier.height(ThemeSpec.Space.sm))
}

/** A row under a picker's list that opens something of its own; [value] is what that thing is set to now. */
@Composable
internal fun PickerActionRow(
    glyph: PlayerGlyph,
    title: String,
    detail: String,
    value: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(ThemeSpec.Card.corner)
    val content = if (focused) PlayerChrome.onFocusFill else PlayerChrome.ink
    Row(
        modifier
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed))
            .clip(shape)
            .background(if (focused) PlayerChrome.focusFill else PlayerChrome.well)
            .border(
                if (focused) ThemeSpec.Focus.ringWidth else ThemeSpec.Focus.idleWidth,
                if (focused) PlayerChrome.focusFill else PlayerChrome.hairline,
                shape,
            ).clickableTv(interaction) { onClick() }
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        PlayerGlyphIcon(glyph, if (focused) content else ThemeSemantics.accentBright, 20.dp)
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = ThemeSpec.Type.meta,
                fontWeight = FontWeight.Medium,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                detail,
                fontSize = ThemeSpec.Type.label,
                color = if (focused) content.copy(alpha = 0.72f) else PlayerChrome.inkDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (value != null) {
            Text(
                value,
                fontSize = ThemeSpec.Type.meta,
                fontWeight = FontWeight.Bold,
                style = PlayerTabular,
                color = if (focused) content else ThemeSemantics.accentBright,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun TrackRowItem(
    track: TrackRow,
    focus: FocusRequester,
    focusHere: Boolean,
    recommended: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(ThemeSpec.Card.corner)
    val content = if (focused) PlayerChrome.onFocusFill else PlayerChrome.ink
    Row(
        Modifier
            .fillMaxWidth()
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed))
            .clip(shape)
            .background(
                if (focused) {
                    PlayerChrome.focusFill
                } else if (track.isSelected) {
                    ThemeSemantics.accent.copy(alpha = 0.16f)
                } else {
                    PlayerChrome.well
                },
            ).border(
                if (focused) ThemeSpec.Focus.ringWidth else ThemeSpec.Focus.idleWidth,
                if (focused) {
                    PlayerChrome.focusFill
                } else if (track.isSelected) {
                    ThemeSemantics.accent.copy(alpha = 0.55f)
                } else {
                    PlayerChrome.hairline
                },
                shape,
            ).then(if (focusHere) Modifier.focusRequester(focus) else Modifier)
            .clickableTv(interaction) { onClick() }
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            if (track.isSelected) {
                // Radio selection: a filled dot in the ring instead of a glyph.
                Box(Modifier.size(12.dp).clip(CircleShape).background(if (focused) content else ThemeSemantics.accent))
            } else {
                Box(
                    Modifier
                        .size(
                            12.dp,
                        ).border(ThemeSpec.Focus.ringWidth, if (focused) content.copy(alpha = 0.6f) else PlayerChrome.inkDim, CircleShape),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                fontSize = ThemeSpec.Type.meta,
                fontWeight = if (track.isSelected) FontWeight.Bold else FontWeight.Medium,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                track.detail,
                fontSize = ThemeSpec.Type.label,
                color = if (focused) content.copy(alpha = 0.72f) else PlayerChrome.inkDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        (
            if (recommended &&
                !track.isSelected
            ) {
                listOf(stringResource(R.string.player_best_match))
            } else {
                emptyList()
            }
        ).plus(track.badges).forEach { badge ->
            Text(
                badge,
                fontSize = ThemeSpec.Type.micro,
                fontWeight = FontWeight.Bold,
                color = if (focused) content else ThemeSemantics.accentBright,
                modifier =
                    Modifier
                        .border(
                            1.dp,
                            (if (focused) content else ThemeSemantics.accent).copy(alpha = 0.5f),
                            RoundedCornerShape(ThemeSpec.Card.cornerSm),
                        ).padding(horizontal = ThemeSpec.Space.sm, vertical = ThemeSpec.Space.xs),
                maxLines = 1,
            )
        }
    }
}

internal fun getTrackList(
    context: Context,
    tracks: Tracks,
    type: TrackType,
    text: (Int) -> String,
): List<TrackRow> {
    val mediaType = if (type == TrackType.AUDIO) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
    val found = mutableListOf<TrackRow>()
    tracks.groups.forEachIndexed { groupIdx, group ->
        if (group.type != mediaType) return@forEachIndexed
        for (trackIdx in 0 until group.length) {
            val info = describeTrack(context, group.getTrackFormat(trackIdx), type)
            found +=
                TrackRow(
                    title = info.title,
                    detail = info.detail,
                    badges = info.badges,
                    isSelected = group.isTrackSelected(trackIdx),
                    groupIndex = groupIdx,
                    trackIndex = trackIdx,
                    language = group.getTrackFormat(trackIdx).language,
                    channels = group.getTrackFormat(trackIdx).channelCount.coerceAtLeast(0),
                )
        }
    }
    val rows = sortRows(found).toMutableList()
    if (type == TrackType.SUBTITLE) {
        val isDisabled =
            tracks.groups.none { g ->
                g.type == mediaType && (0 until g.length).any { g.isTrackSelected(it) }
            }
        rows.add(
            0,
            TrackRow(
                text(R.string.settings_off_2),
                text(R.string.player_turn_subtitles_off),
                emptyList(),
                isDisabled,
                -1,
                -1,
                isOff = true,
            ),
        )
    }
    return rows
}

internal fun selectTrack(
    player: ExoPlayer,
    type: TrackType,
    track: TrackRow,
) {
    val mediaType = if (type == TrackType.AUDIO) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
    if (track.groupIndex < 0) {
        // "Off" selection
        if (type == TrackType.SUBTITLE) {
            player.trackSelectionParameters =
                player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(mediaType, true)
                    .build()
        }
        return
    }
    if (type == TrackType.SUBTITLE) {
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(mediaType, false)
                .build()
    }
    val group = player.currentTracks.groups.getOrNull(track.groupIndex) ?: return
    val override = TrackSelectionOverride(group.mediaTrackGroup, track.trackIndex)
    player.trackSelectionParameters =
        player.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(override)
            .build()
}
