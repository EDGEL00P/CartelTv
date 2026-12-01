@file:androidx.media3.common.util.UnstableApi

package com.carteltv.tv.ui.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.youtube.YouTubeApiClient
import com.carteltv.tv.data.youtube.YouTubeCatalog
import com.carteltv.tv.data.youtube.YouTubeFeedFilter
import com.carteltv.tv.data.youtube.YouTubeShort
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.player.BufferingIndicator
import com.carteltv.tv.ui.player.PlayerChrome
import com.carteltv.tv.ui.player.PlayerGlyph
import com.carteltv.tv.ui.player.PlayerGlyphIcon
import com.carteltv.tv.ui.player.PlayerVideoView
import com.carteltv.tv.ui.player.cartelExtractors
import com.carteltv.tv.ui.player.rememberVideoGeometry
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* CARTEL · YOUTUBE Shorts: one portrait video at a time, Up and Down through YouTube's own run of them. */

private const val TAG = "CartelTube"

/** Portrait Shorts keep their own aspect and subtitle size, apart from the landscape videos'. */
private const val SHORTS_GEOMETRY_KEY = "yt-shorts"
private const val SHORT_ASPECT = 9f / 16f

/** The next page of the run is asked for once the viewer is this close to its end. */
private const val PAGE_AHEAD = 3

/** A Short passed over in a held run of key presses is not worth resolving; one the viewer stops on is. */
private const val SETTLE_MS = 250L

private val PausedDisc = 72.dp
private val PausedGlyph = 40.dp

/** Where a Short's links are: on the way, ready to play, or not to be had. */
private sealed interface ShortStream {
    data object Resolving : ShortStream

    data class Ready(
        val streams: YouTubeApiClient.YouTubeStreams,
    ) : ShortStream

    data object Unavailable : ShortStream
}

/**
 * Plays [run], which starts at the Short the viewer chose, and goes on through YouTube's sequence after it. Up and Down
 * change Short, OK pauses; Back belongs to the screen.
 */
@Composable
internal fun YouTubeShortsPlayer(run: List<YouTubeShort>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extractors = remember { cartelExtractors(context) }
    val player = remember { buildYouTubePlayer(context, live = false).apply { repeatMode = Player.REPEAT_MODE_ONE } }
    val geometry = rememberVideoGeometry(SHORTS_GEOMETRY_KEY)

    val sequence = remember(run) { YouTubeFeed<YouTubeShort>(scope) { YouTubeFeedFilter.items(it) } }
    LaunchedEffect(sequence) {
        val params = run.firstOrNull()?.sequenceParams ?: return@LaunchedEffect
        sequence.show(params, { YouTubeCatalog.shorts(params) }, YouTubeCatalog::shorts)
    }
    val shorts = remember(run, sequence.items) { (run + sequence.items).distinctBy { it.videoId } }
    var index by remember(run) { mutableIntStateOf(0) }
    LaunchedEffect(index, shorts.size) { if (index >= shorts.size - PAGE_AHEAD) sequence.loadMore() }

    val resolved = remember(run) { mutableStateMapOf<String, ShortStream>() }

    fun resolve(id: String) {
        if (id in resolved) return
        resolved[id] = ShortStream.Resolving
        scope.launch {
            val s = suspendRunCatching { YouTubeApiClient.resolve(id) }.getOrNull()
            val playable = s != null && (s.hlsUrl != null || s.videoUrl != null || s.muxedUrl != null)
            resolved[id] = if (playable && s != null) ShortStream.Ready(s) else ShortStream.Unavailable
        }
    }

    val current = shorts.getOrNull(index)
    val currentId = current?.videoId
    val followingId = shorts.getOrNull(index + 1)?.videoId
    LaunchedEffect(currentId, followingId) {
        val id = currentId ?: return@LaunchedEffect
        if (id !in resolved) delay(SETTLE_MS)
        resolve(id)
        followingId?.let(::resolve)
    }

    var firstFrame by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    val playingId by rememberUpdatedState(currentId)
    val stream = currentId?.let { resolved[it] }
    LaunchedEffect(currentId, stream) {
        firstFrame = false
        val ready = stream as? ShortStream.Ready
        if (ready == null) {
            player.stop()
            player.clearMediaItems()
            return@LaunchedEffect
        }
        player.setMediaSource(youTubeMediaSource(ready.streams, youTubeSources(ready.streams, extractors)))
        player.prepare()
        player.playWhenReady = true
    }

    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    firstFrame = true
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    buffering = playbackState == Player.STATE_BUFFERING
                }

                override fun onPlayWhenReadyChanged(
                    playWhenReady: Boolean,
                    reason: Int,
                ) {
                    paused = !playWhenReady
                }

                override fun onPlayerError(error: PlaybackException) {
                    android.util.Log.w(TAG, "Short failed [${error.errorCodeName}]: $playingId")
                    playingId?.let { resolved[it] = ShortStream.Unavailable }
                }
            }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(player, lifecycleOwner) {
        var pausedByStop = false
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        pausedByStop = player.playWhenReady
                        player.pause()
                    }

                    Lifecycle.Event.ON_START -> {
                        if (pausedByStop) {
                            pausedByStop = false
                            player.play()
                        }
                    }

                    else -> {
                        Unit
                    }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { suspendRunCatching { focus.awaitFocus() } }

    val ready = stream as? ShortStream.Ready
    val title = current?.title ?: ready?.streams?.title?.takeIf { it.isNotBlank() }
    val views = current?.viewsText ?: ready?.streams?.viewCount?.toLongOrNull()?.let { stringResource(R.string.youtube_views, it) }

    Row(
        Modifier
            .fillMaxSize()
            .background(PlayerChrome.floor)
            .focusRequester(focus)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> {
                        if (index > 0) index--
                        true
                    }

                    Key.DirectionDown -> {
                        if (index < shorts.lastIndex) index++
                        true
                    }

                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause -> {
                        player.playWhenReady = !player.playWhenReady
                        true
                    }

                    Key.MediaPlay -> {
                        player.play()
                        true
                    }

                    Key.MediaPause -> {
                        player.pause()
                        true
                    }

                    else -> {
                        false
                    }
                }
            }.focusable(),
    ) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = ThemeSpec.Safe.horizontal, end = ThemeSpec.Space.xl, bottom = ThemeSpec.Safe.vertical),
            contentAlignment = Alignment.BottomEnd,
        ) {
            Text(stringResource(R.string.youtube_shorts_hint), fontSize = ThemeSpec.Type.meta, color = PlayerChrome.inkMuted, maxLines = 2)
        }

        Box(
            Modifier
                .fillMaxHeight()
                .aspectRatio(SHORT_ASPECT, matchHeightConstraintsFirst = true)
                .background(PlayerChrome.well),
        ) {
            PlayerVideoView(player, geometry, Modifier.fillMaxSize())
            if (!firstFrame && current != null) CardArtwork(current.thumb, title.orEmpty(), Modifier.fillMaxSize())
            when {
                stream == ShortStream.Unavailable -> {
                    YouTubeNote(stringResource(R.string.youtube_short_unavailable), Modifier.align(Alignment.Center).padding(ThemeSpec.Space.lg))
                }

                stream == null || stream == ShortStream.Resolving || buffering -> {
                    BufferingIndicator(Modifier.align(Alignment.Center))
                }

                paused -> {
                    Box(
                        Modifier.align(Alignment.Center).size(PausedDisc).clip(CircleShape).background(PlayerChrome.sheet),
                        contentAlignment = Alignment.Center,
                    ) { PlayerGlyphIcon(PlayerGlyph.PLAY, PlayerChrome.ink, PausedGlyph) }
                }
            }
        }

        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = ThemeSpec.Space.xl, end = ThemeSpec.Safe.horizontal, bottom = ThemeSpec.Safe.vertical),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm, Alignment.Bottom),
        ) {
            title?.let {
                Text(
                    it,
                    fontSize = ThemeSpec.Type.title,
                    fontWeight = FontWeight.SemiBold,
                    color = PlayerChrome.ink,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            current?.channel?.let { Text(it, fontSize = ThemeSpec.Type.meta, color = PlayerChrome.ink, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            views?.let { Text(it, fontSize = ThemeSpec.Type.label, color = PlayerChrome.inkMuted, maxLines = 1) }
        }
    }
}
