@file:androidx.media3.common.util.UnstableApi

package com.carteltv.tv.ui.player

import android.net.Uri
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.chapters.IntroSkipDatabase
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.stremio.OnlineSubtitles
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/**
 * Subtitles from outside the stream for the title one player is showing. The subtitle picker lists
 * what [search] finds and [attach] puts one into the playing item; a title keeps the subtitle it
 * was given, so the host starts its item with [remembered] and turns it on with [select].
 *
 * Offered where the title is known by an IMDb id and the stream is a file: Media3 merges a
 * side-loaded subtitle into file and DASH streams, and the app's own HLS path has no place for one.
 */
@Stable
class PlayerOnlineSubtitles internal constructor(
    private val refId: String,
    streamUrl: String,
    live: Boolean,
    private val dir: File,
    /** What the track list calls the subtitle that came from here; also how [select] knows it. */
    private val label: String,
) {
    private val ref =
        IntroSkipDatabase.parseRefId(refId).takeUnless {
            live || Util.inferContentTypeForUriAndMimeType(Uri.parse(streamUrl), null) == C.CONTENT_TYPE_HLS
        }

    /** Cache file name of the subtitle in the playing item. */
    private var attached: String? = null

    internal val offered: Boolean get() = ref != null

    /** Null until [search] has answered; a search that could not be made answers with nothing. */
    internal var results by mutableStateOf<List<OnlineSubtitles.Entry>?>(null)
        private set

    internal suspend fun search() {
        val ref = ref ?: return
        if (results != null) return
        val wanted =
            AppPreferences.subtitleLangs() +
                listOfNotNull(subtitlePrefLanguage(AppPreferences.preferredSubtitleLanguage), Locale.getDefault().language, "en")
        results = orderSubtitles(suspendRunCatching { OnlineSubtitles.find(ref) }.getOrDefault(emptyList()), wanted)
    }

    /** The subtitle this title was last shown with, for the item its player starts on. */
    internal fun remembered(): MediaItem.SubtitleConfiguration? {
        if (ref == null) return null
        val file = AppPreferences.titleOnlineSubtitle(refId)?.let { File(dir, it) }?.takeIf { it.isFile } ?: return null
        attached = file.name
        return configuration(file)
    }

    /**
     * Fetches [entry] and restarts the playing item with it, at the same place, then shows it.
     * False when the subtitle could not be had; playback is then left as it was.
     */
    internal suspend fun attach(
        player: ExoPlayer,
        entry: OnlineSubtitles.Entry,
    ): Boolean {
        val file = OnlineSubtitles.download(entry, dir) ?: return false
        val item = player.currentMediaItem ?: return false
        attached = file.name
        AppPreferences.setTitleOnlineSubtitle(refId, file.name)
        AppPreferences.addSubtitleLang(entry.language)
        // The merged item names its track groups anew, which drops the audio the viewer was on.
        val audio = playingAudio(player.currentTracks)
        player.addListener(
            object : Player.Listener {
                override fun onTracksChanged(tracks: Tracks) {
                    if (select(player, tracks, audio)) player.removeListener(this)
                }
            },
        )
        player.setMediaItem(item.buildUpon().setSubtitleConfigurations(listOf(configuration(file))).build(), player.currentPosition)
        player.prepare()
        return true
    }

    /**
     * Shows the subtitle from here, and puts the audio back on [audio] (which audio group, which
     * track in it) when given. False when [tracks] do not hold the subtitle.
     */
    internal fun select(
        player: ExoPlayer,
        tracks: Tracks,
        audio: Pair<Int, Int>? = null,
    ): Boolean {
        val group = tracks.groups.firstOrNull { it.isFromHere() } ?: return false
        val parameters =
            player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
        audio?.let { (ordinal, track) ->
            tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.getOrNull(ordinal)?.takeIf { track < it.length }?.let {
                parameters.setOverrideForType(TrackSelectionOverride(it.mediaTrackGroup, track))
            }
        }
        player.trackSelectionParameters = parameters.build()
        return true
    }

    /** The viewer picked [row] of [tracks] by hand: the title keeps its subtitle only while that is the one showing. */
    internal fun chosen(
        tracks: Tracks,
        row: TrackRow,
    ) {
        val name = attached ?: return
        val mine = tracks.groups.getOrNull(row.groupIndex)?.isFromHere() == true
        AppPreferences.setTitleOnlineSubtitle(refId, if (mine) name else "")
    }

    private fun Tracks.Group.isFromHere() = type == C.TRACK_TYPE_TEXT && getTrackFormat(0).label == label

    private fun playingAudio(tracks: Tracks): Pair<Int, Int>? {
        tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.forEachIndexed { ordinal, group ->
            for (track in 0 until group.length) if (group.isTrackSelected(track)) return ordinal to track
        }
        return null
    }

    private fun configuration(file: File): MediaItem.SubtitleConfiguration =
        MediaItem.SubtitleConfiguration
            .Builder(Uri.fromFile(file))
            .setMimeType(
                when (file.extension) {
                    "vtt" -> MimeTypes.TEXT_VTT
                    "ass" -> MimeTypes.TEXT_SSA
                    else -> MimeTypes.APPLICATION_SUBRIP
                },
            ).setLanguage(OnlineSubtitles.language(file.name))
            .setLabel(label)
            .build()
}

/** [wanted] languages first, in their order, then the rest by name; a source's own order is kept inside a language. */
internal fun orderSubtitles(
    entries: List<OnlineSubtitles.Entry>,
    wanted: List<String>,
): List<OnlineSubtitles.Entry> {
    val first = wanted.mapNotNull(::trackLanguage).distinct()
    return entries.sortedWith(
        compareBy<OnlineSubtitles.Entry>(
            { entry -> first.indexOf(trackLanguage(entry.language)).let { if (it < 0) first.size else it } },
            { trackLanguage(it.language).orEmpty() },
        ),
    )
}

/** The subtitle picker's online page: what the search found, and OK on a row attaches it. */
@Composable
internal fun ColumnScope.OnlineSubtitleList(
    online: PlayerOnlineSubtitles,
    player: ExoPlayer,
    onAttached: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val results = online.results
    LaunchedEffect(online) { online.search() }
    // Focus sits on the status line until there are rows to hold it.
    LaunchedEffect(results.isNullOrEmpty()) { suspendRunCatching { focus.awaitFocus() } }

    PickerHeader(
        PlayerGlyph.SEARCH,
        stringResource(R.string.player_subtitles_online),
        results?.size?.takeIf { it > 0 }?.toString(),
        stringResource(
            when {
                loading -> R.string.player_subtitle_loading
                failed -> R.string.player_subtitle_load_failed
                else -> R.string.player_press_ok_to_select
            },
        ),
    )
    if (results.isNullOrEmpty()) {
        Box(Modifier.fillMaxWidth().weight(1f).focusRequester(focus).focusable()) {
            Text(
                stringResource(if (results == null) R.string.player_subtitles_searching else R.string.player_subtitles_none_online),
                fontSize = ThemeSpec.Type.meta,
                color = PlayerChrome.inkMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(1),
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
    ) {
        itemsIndexed(results, key = { _, entry -> entry.url }, contentType = { _, _ -> "subtitle" }) { index, entry ->
            TrackRowItem(
                track =
                    TrackRow(
                        title = trackLanguage(entry.language) ?: entry.source,
                        detail = listOfNotNull(entry.release, entry.source).joinToString(" · "),
                        badges = emptyList(),
                        isSelected = false,
                        groupIndex = -1,
                        trackIndex = -1,
                    ),
                focus = focus,
                focusHere = index == 0,
                onClick = {
                    if (!loading) {
                        loading = true
                        failed = false
                        scope.launch {
                            if (online.attach(player, entry)) {
                                onAttached()
                            } else {
                                failed = true
                                loading = false
                            }
                        }
                    }
                },
            )
        }
    }
}
