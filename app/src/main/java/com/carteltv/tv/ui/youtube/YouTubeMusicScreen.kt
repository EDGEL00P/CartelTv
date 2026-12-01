package com.carteltv.tv.ui.youtube

import android.app.Activity
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.youtube.YouTubeApiClient
import com.carteltv.tv.data.youtube.YouTubeLibrary
import com.carteltv.tv.data.youtube.YouTubeMusicClient
import com.carteltv.tv.data.youtube.YouTubeVideo
import com.carteltv.tv.ui.components.MusicArtCard
import com.carteltv.tv.ui.components.MusicShelfHeader
import com.carteltv.tv.ui.components.PageError
import com.carteltv.tv.ui.components.RailFocusLine
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.entryFocus
import com.carteltv.tv.ui.components.railWrapItem
import com.carteltv.tv.ui.components.railWrapToStart
import com.carteltv.tv.ui.components.rememberRailWrapState
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.components.scrollEdgeFade
import com.carteltv.tv.ui.components.shimmer
import com.carteltv.tv.ui.nav.HideBarWhile
import com.carteltv.tv.ui.nav.PagePadding
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.player.BufferingIndicator
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private fun listenAgainShelf(context: Context): YouTubeMusicClient.Shelf? {
    val entries =
        YouTubeLibrary.history().take(12).map {
            YouTubeMusicClient.Entry(it.title, it.channel, it.thumb, it.videoId, playlistId = null)
        }
    return entries.takeIf { it.isNotEmpty() }?.let {
        YouTubeMusicClient.Shelf(
            context.getString(R.string.youtube_music_history),
            context.getString(R.string.youtube_music_listen_again),
            it,
        )
    }
}

/** The Music version of the YouTube section: shelves of playlists and tracks, played through the same player as the video screen. */
@Composable
fun YouTubeMusicScreen() {
    var shelves by remember { mutableStateOf<List<YouTubeMusicClient.Shelf>>(emptyList()) }
    var busy by remember { mutableStateOf(true) }
    var resolving by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf<YouTubeVideo?>(null) }
    var streams by remember { mutableStateOf<YouTubeApiClient.YouTubeStreams?>(null) }
    var queue by remember { mutableStateOf<List<YouTubeVideo>>(emptyList()) }
    var restoreVideoId by rememberSaveable { mutableStateOf<String?>(null) }
    var restoreQueueIds by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var playRequest by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    // The shelves leave composition while a track plays, so their place and the card to come back to live here.
    val columnState = rememberLazyListState()
    val rowStates = remember { mutableStateMapOf<Int, LazyListState>() }
    var lastOpened by rememberSaveable { mutableStateOf("c:0:0") }

    // Fullscreen immersion while a track plays, as on the video screen: hide the system bars so the
    // app owns the whole display. The screen-on flag is deliberately NOT set: playback here is
    // audio-only, so the display must follow the system's inactivity timeout and sleep.
    val context = LocalContext.current
    val resources = LocalResources.current
    DisposableEffect(playing != null) {
        val activity = context as? Activity
        val window = activity?.window
        val active = playing != null
        if (active) {
            val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (active) {
                val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
                controller?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    fun load() {
        busy = true
        scope.launch {
            val remote = withTimeoutOrNull(15_000L) { YouTubeMusicClient.home() }.orEmpty()
            val listenAgain = listenAgainShelf(context)
            shelves = if (listenAgain != null) listOf(listenAgain) + remote else remote
            busy = false
            // Listen again still fills the page when YouTube does not answer, so the missing shelves are said once.
            if (remote.isEmpty() && shelves.isNotEmpty()) TransientStatus.show(resources.getString(R.string.youtube_music_load_failed))
        }
    }
    LaunchedEffect(Unit) { load() }

    fun close() {
        playRequest++
        resolving = false
        playing = null
        streams = null
        restoreVideoId = null
        restoreQueueIds = emptyList()
    }

    fun play(
        track: YouTubeVideo,
        list: List<YouTubeVideo>,
    ) {
        val request = ++playRequest
        resolving = true
        queue = list.ifEmpty { listOf(track) }
        restoreVideoId = track.videoId
        restoreQueueIds = queue.map { it.videoId }
        scope.launch {
            val s = suspendRunCatching { YouTubeApiClient.resolve(track.videoId) }.getOrNull()
            if (playRequest != request) return@launch
            resolving = false
            if (s == null || (s.videoUrl == null && s.muxedUrl == null && s.hlsUrl == null && s.audioUrl == null)) {
                TransientStatus.show(resources.getString(R.string.youtube_music_track_unavailable))
                close()
            } else {
                streams = s.copy(title = track.title)
                playing = track
                YouTubeLibrary.noteWatched(track)
            }
        }
    }

    LaunchedEffect(Unit) {
        val id = restoreVideoId ?: return@LaunchedEffect
        val history = YouTubeLibrary.history()
        val restoredQueue = restoreQueueIds.mapNotNull { videoId -> history.firstOrNull { it.videoId == videoId } }
        val video =
            history.firstOrNull { it.videoId == id }
                ?: YouTubeVideo(
                    id,
                    resources.getString(R.string.youtube_music_title),
                    channel = null,
                    duration = null,
                    thumb = null,
                )
        play(video, restoredQueue.ifEmpty { listOf(video) })
    }

    fun playNextOrClose() {
        val at = queue.indexOfFirst { it.videoId == playing?.videoId }
        val next = if (at >= 0) queue.getOrNull(at + 1) else null
        if (next != null) play(next, queue) else close()
    }

    fun open(entry: YouTubeMusicClient.Entry) {
        val request = ++playRequest
        resolving = true
        scope.launch {
            val list = entry.playlistId?.let { YouTubeMusicClient.queue(it, entry.videoId) }.orEmpty()
            if (playRequest != request) return@launch
            val first = list.firstOrNull { it.videoId == entry.videoId } ?: list.firstOrNull()
            when {
                first != null -> {
                    play(first, list)
                }

                entry.videoId != null -> {
                    play(YouTubeVideo(entry.videoId, entry.title, entry.subtitle, null, entry.art), emptyList())
                }

                else -> {
                    resolving = false
                    TransientStatus.show(resources.getString(R.string.youtube_music_playlist_failed))
                }
            }
        }
    }

    BackHandler(enabled = playing != null) { close() }

    val current = playing
    val live = streams
    // YouTube Music is a full-surface app: the global rail steps aside while it is open.
    HideBarWhile()
    Box(Modifier.fillMaxSize().background(YouTubeBg)) {
        if (current != null && live != null) {
            YouTubeEmbeddedPlayer(
                video = current,
                streams = live,
                next = queue.indexOfFirst { it.videoId == current.videoId }.let { at -> if (at >= 0) queue.getOrNull(at + 1) else null },
                queue = queue,
                watch = null,
                onClosed = ::close,
                onEnded = ::playNextOrClose,
                onPlayNext = ::playNextOrClose,
                onPick = { play(it, queue) },
            )
        } else {
            ScreenPage {
                Column(Modifier.fillMaxSize()) {
                    when {
                        busy -> {
                            MusicSkeleton()
                        }

                        shelves.isEmpty() -> {
                            PageError(stringResource(R.string.youtube_music_load_failed), onRetry = ::load)
                        }

                        else -> {
                            val returnTo = remember { FocusRequester() }
                            var entered by remember { mutableStateOf(false) }
                            // Every rail parks its focused card on the same line, the way a streaming catalog
                            // keeps its sliders aligned while you browse down the page.
                            RailFocusLine {
                                LazyColumn(
                                    Modifier.fillMaxSize().onFocusChanged { if (it.hasFocus) entered = true },
                                    state = columnState,
                                    contentPadding = PagePadding,
                                    verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.gutter),
                                ) {
                                    shelves.forEachIndexed { si, shelf ->
                                        item(key = "h:$si:${shelf.title}", contentType = "header") {
                                            MusicShelfHeader(
                                                shelf.title,
                                                Modifier.padding(
                                                    top =
                                                        if (si ==
                                                            0
                                                        ) {
                                                            0.dp
                                                        } else {
                                                            ThemeSpec.Space.xl
                                                        },
                                                ),
                                                shelf.eyebrow,
                                            )
                                        }
                                        // One shelf, one slider: the tiles run off the edge and feather away.
                                        item(key = "r:$si:${shelf.title}", contentType = "rail") {
                                            val rowState = rowStates.getOrPut(si) { LazyListState() }
                                            val wrapState = rememberRailWrapState()
                                            val wrapFirst = remember { FocusRequester() }
                                            LazyRow(
                                                state = rowState,
                                                // The peek of the next tile dissolves into the page instead of being sliced at the viewport.
                                                modifier =
                                                    Modifier
                                                        .restoreRowFocus()
                                                        .scrollEdgeFade(rowState)
                                                        .railWrapToStart(wrapState, rowState, shelf.entries.size, wrapFirst),
                                                // Vertical room so a lifted tile is not clipped by the row.
                                                contentPadding = PaddingValues(vertical = ThemeSpec.Space.sm),
                                                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
                                            ) {
                                                itemsIndexed(shelf.entries, key = {
                                                    ei,
                                                    _,
                                                    ->
                                                    "c:$si:$ei"
                                                }, contentType = { _, _ -> "card" }) { index, entry ->
                                                    val cardKey = "c:$si:$index"
                                                    MusicArtCard(
                                                        entry.title,
                                                        entry.subtitle,
                                                        entry.art,
                                                        width = 220.dp,
                                                        modifier =
                                                            Modifier
                                                                .railWrapItem(wrapState, index)
                                                                .then(if (index == 0) Modifier.focusRequester(wrapFirst) else Modifier)
                                                                .then(
                                                                    if (cardKey == lastOpened) {
                                                                        Modifier.entryFocus(enabled = !entered, requester = returnTo)
                                                                    } else {
                                                                        Modifier
                                                                    },
                                                                ),
                                                    ) {
                                                        lastOpened = cardKey
                                                        open(entry)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (resolving) {
            Box(
                Modifier.fillMaxSize().background(ThemeSemantics.scrimBase.copy(alpha = 0.55f)),
                Alignment.Center,
            ) { BufferingIndicator() }
        }
    }
}

/** The shelves while they load, in the shape they arrive in: a heading over a rail of square art tiles running off the edge. */
@Composable
private fun MusicSkeleton() {
    Column(
        Modifier.fillMaxSize().padding(PagePadding).shimmer(),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xl),
    ) {
        repeat(2) { shelf ->
            Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                Box(
                    Modifier
                        .fillMaxWidth(
                            if (shelf ==
                                0
                            ) {
                                0.2f
                            } else {
                                0.28f
                            },
                        ).height(18.dp)
                        .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                        .background(ThemeSemantics.surfaceRaised),
                )
                Box(
                    Modifier
                        .fillMaxWidth(
                            if (shelf ==
                                0
                            ) {
                                0.34f
                            } else {
                                0.26f
                            },
                        ).height(24.dp)
                        .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                        .background(ThemeSemantics.surfaceRest),
                )
            }
            // A rail, not a grid row: fixed-width tiles that run past the edge the way the loaded shelves do.
            LazyRow(userScrollEnabled = false, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                items(6) {
                    Column(Modifier.width(220.dp), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                                .background(ThemeSemantics.surfaceRest),
                        )
                        Box(
                            Modifier
                                .fillMaxWidth(
                                    0.8f,
                                ).height(12.dp)
                                .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                                .background(ThemeSemantics.surfaceRaised),
                        )
                        Box(
                            Modifier
                                .fillMaxWidth(
                                    0.55f,
                                ).height(10.dp)
                                .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                                .background(ThemeSemantics.surfaceRaised),
                        )
                    }
                }
            }
        }
    }
}
