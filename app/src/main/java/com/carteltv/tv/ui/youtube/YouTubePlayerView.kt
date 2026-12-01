@file:androidx.media3.common.util.UnstableApi

package com.carteltv.tv.ui.youtube

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.ui.PlayerView
import com.carteltv.tv.R
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.youtube.YouTubeApiClient
import com.carteltv.tv.data.youtube.YouTubeCatalog
import com.carteltv.tv.data.youtube.YouTubeCategoryPresets
import com.carteltv.tv.data.youtube.YouTubeChapters
import com.carteltv.tv.data.youtube.YouTubeComment
import com.carteltv.tv.data.youtube.YouTubeDislikes
import com.carteltv.tv.data.youtube.YouTubeFeedFilter
import com.carteltv.tv.data.youtube.YouTubeSeekFrames
import com.carteltv.tv.data.youtube.YouTubeSegmentPlan
import com.carteltv.tv.data.youtube.YouTubeVideo
import com.carteltv.tv.data.youtube.YouTubeWatchPage
import com.carteltv.tv.engine.chapters.ChapterSkip
import com.carteltv.tv.engine.playback.PlaybackSession
import com.carteltv.tv.engine.playback.RefreshRateSync
import com.carteltv.tv.engine.stability.ChannelTuneRecoveryPolicy
import com.carteltv.tv.engine.stability.PlaybackFailure
import com.carteltv.tv.engine.stability.TitleRecoveryPolicy
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.ui.player.PlaybackStallGuard
import com.carteltv.tv.ui.player.PlayerChrome
import com.carteltv.tv.ui.player.PlayerControlState
import com.carteltv.tv.ui.player.PlayerErrorCard
import com.carteltv.tv.ui.player.PlayerFloor
import com.carteltv.tv.ui.player.PlayerHandover
import com.carteltv.tv.ui.player.PlayerHostPanel
import com.carteltv.tv.ui.player.PlayerHostPanelKind
import com.carteltv.tv.ui.player.PlayerMeta
import com.carteltv.tv.ui.player.PlayerOverlay
import com.carteltv.tv.ui.player.PlayerRemote
import com.carteltv.tv.ui.player.PlayerSwitch
import com.carteltv.tv.ui.player.PlayerVideoView
import com.carteltv.tv.ui.player.ReportNowPlaying
import com.carteltv.tv.ui.player.UpNextCard
import com.carteltv.tv.ui.player.applyPreferredTracks
import com.carteltv.tv.ui.player.cartelExtractors
import com.carteltv.tv.ui.player.playerSurface
import com.carteltv.tv.ui.player.rememberPlayerRemote
import com.carteltv.tv.ui.player.rememberVideoGeometry
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// CARTEL · YOUTUBE player view: a video full screen under the shared deck, with what YouTube adds to it.

private const val TAG = "CartelTube"

/** Aspect and subtitle size are kept for the whole section: YouTube titles are short and unrelated. */
private const val VIDEO_GEOMETRY_KEY = "yt"

/** How often the player is asked whether it is getting anywhere. */
private const val WATCH_POLL_MS = 500L

/** A resume point this close to the start is not worth keeping. */
private const val RESUME_MIN_MS = 5_000L

/** This close to the end the video counts as watched, and the next play starts it over. */
private const val FINISHED_MARGIN_MS = 15_000L

/** A start point this early plays from the top instead of seeking. */
private const val SEEK_MIN_MS = 3_000L

/** Back within this much of a chapter's start goes to the chapter before it. */
private const val CHAPTER_RESTART_MS = 3_000L
private const val CHAPTER_POLL_MS = 1_000L
private const val UP_NEXT_POLL_MS = 500L
private const val SWEEP_NOTE_MS = 3_500L
private const val VOTES_NOTE_MS = 5_000L
private const val MS_PER_SECOND = 1_000L

/** Fresh links are asked for this many times after HTTP or network errors; the last ask skips the cache. */
private const val LINK_RETRIES = 2

/** Rejoins of the live edge before a stream that keeps falling behind counts as broken. */
private const val LIVE_EDGE_FIXES = 2

/** A scrub settles this long before its storyboard sheet is asked for, as the main player's previews do. */
private const val SEEK_FRAME_SETTLE_MS = 150L

/** The live chat clears the deck's top status row above it and its transport rows below. */
private val ChatInsetTop = 72.dp
private val ChatInsetBottom = 168.dp

/** The side panels a video keeps beside it; one at a time, and Back closes it. */
private enum class YouTubeSidePanel {
    COMMENTS,
    QUEUE,
}

@Composable
internal fun YouTubeEmbeddedPlayer(
    video: YouTubeVideo,
    streams: YouTubeApiClient.YouTubeStreams,
    next: YouTubeVideo?,
    queue: List<YouTubeVideo>,
    watch: YouTubeWatchPage?,
    onClosed: () -> Unit,
    onEnded: () -> Unit,
    onPlayNext: () -> Unit,
    onPick: (YouTubeVideo) -> Unit,
) {
    // Renderers are fixed when a player is built, so a Voice boost change swaps the player. What is playing, whether
    // the deck is up and whether the video loops outlive the swap.
    var handover by remember(video.videoId) { mutableStateOf<PlayerHandover?>(null) }
    key(video.videoId) {
        val deck = remember { PlayerControlState() }
        var looping by remember { mutableStateOf(false) }
        key(handover) {
            YouTubePlayer(
                video = video,
                streams = streams,
                next = next,
                queue = queue,
                watch = watch,
                handover = handover,
                deck = deck,
                loop = PlayerSwitch(looping) { looping = !looping },
                onClosed = onClosed,
                onEnded = onEnded,
                onPlayNext = onPlayNext,
                onPick = onPick,
                onRebuild = { handover = it },
            )
        }
    }
}

@Composable
private fun YouTubePlayer(
    video: YouTubeVideo,
    streams: YouTubeApiClient.YouTubeStreams,
    next: YouTubeVideo?,
    queue: List<YouTubeVideo>,
    watch: YouTubeWatchPage?,
    handover: PlayerHandover?,
    deck: PlayerControlState,
    loop: PlayerSwitch,
    onClosed: () -> Unit,
    onEnded: () -> Unit,
    onPlayNext: () -> Unit,
    onPick: (YouTubeVideo) -> Unit,
    onRebuild: (PlayerHandover) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val videoId = video.videoId
    // The remote's keys are set up once per player, and YouTube's next pick and chapters arrive after it starts.
    val nextVideo by rememberUpdatedState(next)
    val playNext by rememberUpdatedState(onPlayNext)

    var activeStreams by remember(videoId) { mutableStateOf(streams) }
    var playbackError by remember(videoId) { mutableStateOf<String?>(null) }
    var playbackDetail by remember(videoId) { mutableStateOf<String?>(null) }
    // A video YouTube itself refuses: the card says why and offers the YouTube app instead of another retry.
    var blocked by remember(videoId) { mutableStateOf<YouTubeApiClient.YouTubeBlock?>(null) }
    var recovering by remember(videoId) { mutableStateOf(false) }
    var autoRecoverCount by remember(videoId) { mutableStateOf(0) }
    var pendingSeekMs by remember(videoId) {
        mutableStateOf(if (streams.isLive) 0L else handover?.positionMs ?: AppPreferences.playback.titleResumeMs("yt:$videoId"))
    }
    var lastFailedUrl by remember(videoId) { mutableStateOf<String?>(null) }
    var autoCancelled by remember(videoId) { mutableStateOf(false) }

    val extractors = remember(videoId) { cartelExtractors(context) }
    val player = remember(videoId) { buildYouTubePlayer(context, streams.isLive) }
    val watchdog = remember(videoId) { PlaybackStallGuard() }
    val playerFaults = remember(videoId) { TitleRecoveryPolicy() }

    fun loadStreams(
        s: YouTubeApiClient.YouTubeStreams,
        seekMs: Long,
    ) {
        player.setMediaSource(youTubeMediaSource(s, youTubeSources(s, extractors) { lastFailedUrl = it }))
        watchdog.attemptStarted(SystemClock.elapsedRealtime())
        player.prepare()
        if (!s.isLive && seekMs > SEEK_MIN_MS) player.seekTo(seekMs)
        // A rebuilt player resumes only if the old one was running.
        player.playWhenReady = handover?.playing ?: true
    }

    fun reResolveAndResume(
        forceFresh: Boolean,
        fallbackErr: String? = null,
        fallbackDetail: String? = null,
    ) {
        if (recovering) return
        val resumeAt = runCatching { player.currentPosition }.getOrDefault(0L).coerceAtLeast(pendingSeekMs)
        recovering = true
        playbackError = null
        playbackDetail = null
        scope.launch {
            lastFailedUrl?.let { YouTubeApiClient.reportStreamDenied(it) }
            val resolution = YouTubeApiClient.resolveOrBlocked(videoId, forceFresh = forceFresh)
            recovering = false
            val fresh = (resolution as? YouTubeApiClient.YouTubeResolution.Playable)?.streams
            if (fresh != null && (fresh.videoUrl != null || fresh.muxedUrl != null || fresh.hlsUrl != null)) {
                blocked = null
                pendingSeekMs = resumeAt
                val renewed = fresh.copy(title = activeStreams.title.ifBlank { fresh.title })
                // The same links again change no state, so nothing would load them: load them here.
                if (renewed == activeStreams) loadStreams(renewed, resumeAt) else activeStreams = renewed
            } else if (resolution is YouTubeApiClient.YouTubeResolution.Blocked &&
                resolution.reason != YouTubeApiClient.YouTubeBlock.NOT_AVAILABLE
            ) {
                // YouTube refuses the video itself now, so a retry would ask the same question again: say why, and
                // offer the app that can play it. A plain miss is the network's answer, not a restriction, and keeps
                // the fallback message below.
                blocked = resolution.reason
                playbackError = resources.getString(youtubeBlockedText(resolution.reason))
                playbackDetail = null
            } else {
                playbackError = fallbackErr ?: resources.getString(R.string.youtube_no_stream)
                playbackDetail = fallbackDetail
            }
        }
    }

    LaunchedEffect(activeStreams) {
        loadStreams(activeStreams, pendingSeekMs)
    }

    val title = activeStreams.title.ifBlank { video.title }.ifBlank { stringResource(R.string.nav_youtube) }

    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                private var subtitlesChosen = false
                private var readySinceMs: Long? = null
                private var liveEdgeFixes = 0

                /** An HTTP refusal here is YouTube's, not a provider's: the links are spent or the video is gone. */
                private fun message(error: PlaybackException): String =
                    if (PlaybackFailure.httpCodeOf(error) != null) {
                        resources.getString(R.string.youtube_no_stream)
                    } else {
                        PlaybackFailure.userMessage(error, live = false)
                    }

                override fun onTracksChanged(tracks: Tracks) {
                    if (activeStreams.isLive || subtitlesChosen || tracks.groups.none { it.type == C.TRACK_TYPE_AUDIO }) return
                    subtitlesChosen = true
                    applyPreferredTracks(context, player, tracks, includeAudio = false)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        playbackError = null
                        pendingSeekMs = 0L
                        if (readySinceMs == null) readySinceMs = SystemClock.elapsedRealtime()
                    }
                    if (playbackState == Player.STATE_ENDED) videoEnded()
                }

                /** Auto-advance follows the Up Next setting, as the main player does. */
                private fun videoEnded() {
                    if (autoCancelled || AppPreferences.playback.upNextMode == "off") onClosed() else onEnded()
                }

                override fun onPlayerError(error: PlaybackException) {
                    android.util.Log.e(
                        TAG,
                        "Player error [${error.errorCodeName}]: ${HttpSupport.redact(error.message)}",
                        error,
                    )
                    if (PlaybackFailure.ranPastEnd(error)) {
                        // The video is over and only the player's clock ran on: finish it like any other ending.
                        videoEnded()
                        return
                    }
                    val now = SystemClock.elapsedRealtime()
                    val sustained = readySinceMs?.let { now - it >= ChannelTuneRecoveryPolicy.SUSTAINED_MS } ?: false
                    readySinceMs = null
                    if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                        // A live stream paused or held up for too long: rejoin at the live edge. Routine after a
                        // long spell of play; only a stream that keeps doing it is broken.
                        if (sustained) liveEdgeFixes = 0
                        if (liveEdgeFixes < LIVE_EDGE_FIXES) {
                            liveEdgeFixes++
                            watchdog.attemptStarted(now)
                            player.seekToDefaultPosition()
                            player.prepare()
                            return
                        }
                    }
                    val isHttpOrIo =
                        error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                            error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                            error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
                    if (isHttpOrIo && autoRecoverCount < LINK_RETRIES) {
                        autoRecoverCount++
                        val failedUrl = lastFailedUrl ?: activeStreams.videoUrl ?: activeStreams.audioUrl
                        if (failedUrl != null) YouTubeApiClient.reportStreamDenied(failedUrl)
                        android.util.Log.w(TAG, "Auto-recovering $videoId attempt $autoRecoverCount after ${error.errorCodeName}")
                        reResolveAndResume(
                            forceFresh = autoRecoverCount >= LINK_RETRIES,
                            fallbackErr = message(error),
                            fallbackDetail = error.errorCodeName,
                        )
                    } else if (!isHttpOrIo && playerFaults.shouldRetry(error.errorCode, null, player.currentPosition)) {
                        // A stuck player, a lost decoder or audio track: the links are fine, so prepare again in place.
                        android.util.Log.w(TAG, "Preparing $videoId again after ${error.errorCodeName}")
                        watchdog.attemptStarted(now)
                        player.prepare()
                    } else {
                        playbackError = message(error)
                        playbackDetail = error.errorCodeName
                    }
                }
            }
        player.addListener(listener)
        // System media keys and the launcher's media row follow YouTube playback as they do the main player's; a remote
        // stop closes the screen. Music playback runs through this same player, so it is covered too.
        val session = PlaybackSession(context, player, streams.isLive, onStop = onClosed)
        onDispose {
            val pos = runCatching { player.currentPosition }.getOrDefault(0L)
            val dur = runCatching { player.duration }.getOrDefault(0L)
            val recorded = !activeStreams.isLive && dur > 0L
            if (recorded && pos > RESUME_MIN_MS && pos < dur - FINISHED_MARGIN_MS) {
                AppPreferences.playback.setTitleResumeMs("yt:$videoId", pos)
            } else if (recorded && pos >= dur - FINISHED_MARGIN_MS) {
                AppPreferences.playback.setTitleResumeMs("yt:$videoId", 0L)
            }
            if (recorded && pos > RESUME_MIN_MS) {
                // Continue watching and the system Watch Next row. The poster is set so Home never looks up film art
                // for a video's title. "mqdefault" is the one size every video has in 16:9; "hqdefault" is 4:3 with
                // black bars that show in a cropped card.
                AppPreferences.watchHistory.notePlayback(
                    ref = "yt:$videoId",
                    title = title,
                    url = "https://www.youtube.com/watch?v=$videoId",
                    poster = "https://i.ytimg.com/vi/$videoId/mqdefault.jpg",
                    positionMs = pos,
                    durationMs = dur,
                )
            }
            player.removeListener(listener)
            session.release()
            player.release()
        }
    }

    // A stream that never starts, or stops feeding, ends at the error card instead of a spinner.
    LaunchedEffect(player, watchdog) {
        while (true) {
            delay(WATCH_POLL_MS)
            when (val outcome = watchdog.check(SystemClock.elapsedRealtime(), player.playbackState, player.playWhenReady)) {
                PlaybackStallGuard.Outcome.None -> {
                    Unit
                }

                PlaybackStallGuard.Outcome.Retry -> {
                    android.util.Log.w(TAG, "Reloading $videoId: the player stopped making progress")
                    player.stop()
                    player.prepare()
                }

                is PlaybackStallGuard.Outcome.GiveUp -> {
                    player.stop()
                    playbackError =
                        when (outcome.kind) {
                            PlaybackStallGuard.Kind.STARTUP -> resources.getString(R.string.youtube_start_failed)
                            PlaybackStallGuard.Kind.STALL -> resources.getString(R.string.youtube_stall_failed)
                        }
                    playbackDetail = null
                }
            }
        }
    }

    // A list does not dead-end on one refused video: the card says how long it holds, then the queue moves on by
    // itself — unless auto-advance is off or nothing follows this one.
    var nextIn by remember(videoId) { mutableStateOf(0) }
    LaunchedEffect(blocked, next) {
        nextIn = 0
        if (blocked == null || next == null || AppPreferences.playback.upNextMode == "off") return@LaunchedEffect
        var left = BLOCKED_HOLD_SECONDS
        while (left > 0) {
            nextIn = left
            delay(MS_PER_SECOND)
            left--
        }
        nextIn = 0
        playNext()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(player, lifecycleOwner) {
        var pausedByStop = false
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        pausedByStop = player.playWhenReady
                        runCatching { player.pause() }
                    }

                    Lifecycle.Event.ON_START -> {
                        if (pausedByStop) {
                            pausedByStop = false
                            runCatching { player.play() }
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

    // A looping video replays instead of ending, so it never reaches the up-next countdown.
    LaunchedEffect(player, loop.on) { player.repeatMode = if (loop.on) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }

    BackHandler { onClosed() }

    val channel = youTubeChannelName(video, watch)
    // Published for the sleep timer.
    ReportNowPlaying(player, title, channel)

    // Up-next countdown: shown for the last seconds of a video when another is queued behind it.
    var secsLeft by remember(videoId) { mutableStateOf(-1) }
    LaunchedEffect(player, next, loop.on) {
        while (true) {
            val dur = runCatching { player.duration }.getOrDefault(0L)
            val pos = runCatching { player.currentPosition }.getOrDefault(0L)
            secsLeft =
                if (next != null && !loop.on && !activeStreams.isLive && dur > 0L && dur - pos in 0L..UP_NEXT_MS) {
                    ((dur - pos) / MS_PER_SECOND).toInt() + 1
                } else {
                    -1
                }
            delay(UP_NEXT_POLL_MS)
        }
    }

    // SponsorBlock: segments skipped or muted as the playhead reaches them.
    var sweepNote by remember(videoId) { mutableStateOf<String?>(null) }
    var muteSeg by remember(videoId) { mutableStateOf<YouTubeApiClient.Segment?>(null) }
    LaunchedEffect(sweepNote) {
        if (sweepNote != null) {
            delay(SWEEP_NOTE_MS)
            sweepNote = null
        }
    }
    LaunchedEffect(videoId) {
        val segments =
            if (AppPreferences.youtubeMods.youTubeSponsorBlock && !activeStreams.isLive) {
                withContext(Dispatchers.IO) {
                    YouTubeApiClient.sponsorSegments(videoId, YouTubeCategoryPresets.cats(AppPreferences.youtubeMods.youTubeCategoryPreset))
                }
            } else {
                emptyList()
            }
        val plan = YouTubeSegmentPlan(segments)
        if (!plan.isEmpty) sweepNote = resources.getString(R.string.youtube_segments, plan.count)
        while (!plan.isEmpty) {
            val t = player.currentPosition / MS_PER_SECOND.toDouble()
            if (player.isPlaying) {
                plan.step(t).forEach { d ->
                    when (d) {
                        is YouTubeSegmentPlan.Decision.Seek -> {
                            player.seekTo((d.toSec * MS_PER_SECOND).toLong())
                            sweepNote =
                                resources.getString(
                                    R.string.youtube_segment_skipped,
                                    YouTubeApiClient.label(d.segment.category),
                                    (d.segment.endSec - d.segment.startSec).toInt(),
                                )
                        }

                        is YouTubeSegmentPlan.Decision.Mute -> {
                            muteSeg = d.segment
                            if (d.entered) {
                                sweepNote =
                                    resources.getString(
                                        R.string.youtube_segment_muted,
                                        d.segment?.let { YouTubeApiClient.label(it.category) }.orEmpty(),
                                    )
                            }
                        }

                        YouTubeSegmentPlan.Decision.None -> {
                            Unit
                        }
                    }
                }
            }
            delay(plan.nextDelayMs(t))
        }
    }
    LaunchedEffect(muteSeg) { player.volume = if (muteSeg != null) 0f else 1f }
    LaunchedEffect(videoId) { player.setPlaybackSpeed(if (activeStreams.isLive) 1f else AppPreferences.youtubeMods.youTubeSpeed) }

    var votesNote by remember(videoId) { mutableStateOf<String?>(null) }
    var votes by remember(videoId) { mutableStateOf<YouTubeDislikes.Votes?>(null) }
    LaunchedEffect(votesNote) {
        if (votesNote != null) {
            delay(VOTES_NOTE_MS)
            votesNote = null
        }
    }
    LaunchedEffect(videoId) {
        if (AppPreferences.youtubeMods.youTubeDislikes) {
            YouTubeDislikes.votes(videoId)?.let {
                votes = it
                votesNote = it.label
            }
        }
    }

    // ── chapters ──

    val chapters by rememberUpdatedState(if (activeStreams.isLive) emptyList() else watch?.chapters.orEmpty())
    val deckChapters = remember(chapters) { chapters.map { ChapterSkip.Chapter(it.startMs, it.title) } }
    LaunchedEffect(chapters) {
        var last = -1
        while (chapters.isNotEmpty()) {
            val i = YouTubeChapters.indexAt(chapters, player.currentPosition)
            if (i != last) {
                if (i >= 0 && last != -1) sweepNote = resources.getString(R.string.youtube_chapter, chapters[i].title)
                last = i
            }
            delay(CHAPTER_POLL_MS)
        }
    }

    /** Jumps one chapter in [direction]; false at the ends, so the caller may go to the next video instead. */
    fun jumpChapter(direction: Int): Boolean {
        if (chapters.isEmpty()) return false
        val i = YouTubeChapters.indexAt(chapters, player.currentPosition)
        val target =
            if (direction > 0) {
                chapters.getOrNull(i + 1)
            } else if (player.currentPosition - (chapters.getOrNull(i)?.startMs ?: 0L) > CHAPTER_RESTART_MS) {
                chapters.getOrNull(i)
            } else {
                chapters.getOrNull(i - 1) ?: chapters.first()
            }
        target?.let {
            player.seekTo(it.startMs)
            sweepNote = resources.getString(R.string.youtube_chapter, it.title)
        }
        return target != null
    }

    // ── seek previews, from the video's storyboard ──

    var frames by remember(videoId) { mutableStateOf<YouTubeSeekFrames?>(null) }
    LaunchedEffect(videoId) {
        if (activeStreams.isLive || !AppPreferences.playback.seekThumbs) return@LaunchedEffect
        frames = YouTubeCatalog.storyboard(videoId)?.let(::YouTubeSeekFrames)
    }
    DisposableEffect(frames) {
        val held = frames
        onDispose { held?.release() }
    }
    var thumbFrame by remember(videoId) { mutableStateOf<Bitmap?>(null) }

    // ── the remote: every key that no focused control uses ──
    lateinit var remote: PlayerRemote
    remote =
        rememberPlayerRemote(
            player = player,
            live = { activeStreams.isLive },
            deck = deck,
            onClose = onClosed,
        ) {
            // Next is the next chapter while there is one, then the next video of the queue.
            onNext = { if (!jumpChapter(1) && nextVideo != null) playNext() }
            upNextVisible =
                {
                    nextVideo != null && secsLeft > 0 && !autoCancelled && remote.seekTarget == null &&
                        deck.value == PlayerControlState.HIDDEN && playbackError == null
                }
            onCancelUpNext = { autoCancelled = true }
            errorUp = { playbackError != null }
            seekThumb = { thumbFrame }
        }
    // On screen only over bare video, and never when the viewer turned Up Next off.
    val cardUp = AppPreferences.playback.upNextMode != "off" && remote.host.upNextVisible()
    val geometry = rememberVideoGeometry(VIDEO_GEOMETRY_KEY)

    val seekFrame = remote.seekTarget?.let { target -> frames?.frameAt(target, player.duration) }
    LaunchedEffect(seekFrame) {
        val board = frames
        if (board == null || seekFrame == null) {
            thumbFrame = null
            return@LaunchedEffect
        }
        delay(SEEK_FRAME_SETTLE_MS)
        board.picture(seekFrame)?.let { thumbFrame = it }
    }
    val board = frames
    val chapterFrame: (suspend (Long) -> Bitmap?)? =
        if (board == null) null else { pos -> board.picture(board.frameAt(pos, player.duration)) }

    // Match the TV's refresh rate to the video's frame rate; 24p film on a 60 Hz panel judders (measured: presents
    // alternating 33/50 ms). The surface arrives via the view, the rate via the first size change, so both are read at
    // event time, not composition time.
    var videoHost by remember { mutableStateOf<PlayerView?>(null) }
    DisposableEffect(player) {
        val syncListener =
            object : Player.Listener {
                override fun onPlayWhenReadyChanged(
                    playWhenReady: Boolean,
                    reason: Int,
                ) {
                    if (RefreshRateSync.pausedBySwitch(reason)) player.play()
                }

                override fun onVideoSizeChanged(size: VideoSize) {
                    // VideoSize carries no rate in this media3 version; the track format does.
                    val fps = player.videoFormat?.frameRate?.takeIf { it > 0f } ?: return
                    val surface = (videoHost?.videoSurfaceView as? SurfaceView)?.holder?.surface
                    RefreshRateSync.apply(context, surface, fps)
                }
            }
        player.addListener(syncListener)
        onDispose {
            player.removeListener(syncListener)
            if (AppPreferences.player.refreshSync) RefreshRateSync.restore(context)
        }
    }

    // ── what YouTube adds beside the video ──

    val comments = remember(videoId) { YouTubeFeed<YouTubeComment>(scope) { it } }
    var side by remember(videoId) { mutableStateOf<YouTubeSidePanel?>(null) }
    var chatOpen by remember(videoId) { mutableStateOf(false) }
    val commentsToken = watch?.commentsToken?.takeUnless { activeStreams.isLive }
    val chatToken = watch?.liveChatToken

    fun toggle(panel: YouTubeSidePanel) {
        side = if (side == panel) null else panel
    }
    val hostPanels =
        buildList {
            if (commentsToken != null) {
                add(PlayerHostPanel(PlayerHostPanelKind.COMMENTS, side == YouTubeSidePanel.COMMENTS) { toggle(YouTubeSidePanel.COMMENTS) })
            }
            if (chatToken != null) add(PlayerHostPanel(PlayerHostPanelKind.LIVE_CHAT, chatOpen) { chatOpen = !chatOpen })
            if (queue.size >
                1
            ) {
                add(PlayerHostPanel(PlayerHostPanelKind.QUEUE, side == YouTubeSidePanel.QUEUE) { toggle(YouTubeSidePanel.QUEUE) })
            }
        }
    // What plays after this one: the rest of the queue, else YouTube's own pick.
    val upcoming = remember(queue, next, videoId) { queue.dropWhile { it.videoId != videoId }.drop(1).ifEmpty { listOfNotNull(next) } }
    val related =
        remember(next, watch, videoId) {
            val more =
                YouTubeFeedFilter.items(
                    watch
                        ?.related
                        ?.items
                        .orEmpty()
                        .filterIsInstance<YouTubeVideo>(),
                )
            (listOfNotNull(next) + more).filter { it.videoId != videoId }.distinctBy { it.videoId }
        }

    PlayerFloor(
        source = remember { { videoHost?.videoSurfaceView as? SurfaceView } },
        lit = deck.value != PlayerControlState.HIDDEN,
        modifier = Modifier.fillMaxSize().background(PlayerChrome.floor).playerSurface(remote),
    ) {
        PlayerVideoView(player, geometry, Modifier.fillMaxSize(), onView = { videoHost = it })

        if (chatOpen && chatToken != null) {
            YouTubeLiveChatPane(
                chatToken,
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = ChatInsetTop, end = ThemeSpec.Safe.horizontal, bottom = ChatInsetBottom)
                    .fillMaxHeight(),
            )
        }

        val note = sweepNote ?: votesNote
        // The info card's corner: up with the control deck unless a side panel has the screen.
        val cornerUp = deck.value != PlayerControlState.HIDDEN && side == null

        PlayerOverlay(
            player = player,
            meta =
                PlayerMeta(
                    title = title,
                    subtitle =
                        listOfNotNull(
                            channel,
                            stringResource(R.string.youtube_live).takeIf { activeStreams.isLive },
                        ).joinToString(META_SEPARATOR),
                    isLive = activeStreams.isLive,
                    refId = "yt:$videoId",
                    streamInfo = activeStreams.classifications,
                    queueTitles = upcoming.map { it.title },
                    description = watch?.description.orEmpty(),
                ),
            remote = remote,
            onPlayNext = onPlayNext.takeIf { next != null },
            geometry = geometry,
            onSpeedChange = { AppPreferences.youtubeMods.youTubeSpeed = it },
            onAudioChainChange = { onRebuild(PlayerHandover(player.currentPosition, player.playWhenReady)) },
            hostPanels = hostPanels,
            loop = loop.takeUnless { activeStreams.isLive },
            extraSidePanelOpen = side != null,
            onDismissExtraSidePanel = { side = null },
            extraSidePanel = { dismiss ->
                when (side) {
                    YouTubeSidePanel.COMMENTS -> commentsToken?.let { YouTubeCommentsPanel(comments, it, dismiss) }
                    YouTubeSidePanel.QUEUE -> YouTubeQueuePanel(queue, videoId, dismiss, onPick)
                    null -> Unit
                }
            },
            overlayContent = {
                YouTubeVideoInfo(
                    visible = cornerUp,
                    note = note,
                    video = video,
                    streams = activeStreams,
                    watch = watch,
                    votes = votes,
                    related = related,
                    onPick = onPick,
                )
            },
            chapters = deckChapters,
            chapterFrame = chapterFrame,
        )

        // Over bare video the note stands alone; with the info card up it is stacked under the card.
        if (note != null && !cornerUp) {
            YouTubeNote(note, Modifier.align(Alignment.TopStart).padding(start = ThemeSpec.Safe.horizontal, top = ThemeSpec.Safe.vertical))
        }
        if (cardUp) {
            UpNextCard(
                title = next?.title.orEmpty(),
                thumbUrl = next?.thumb,
                subtitle = next?.channel,
                secondsLeft = secsLeft,
                countdownSeconds = (UP_NEXT_MS / MS_PER_SECOND).toInt(),
                onPlayNow = onPlayNext,
                onCancel = {
                    remote.focusSurface()
                    autoCancelled = true
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(ThemeSpec.Space.xl),
            )
        }
        if (recovering && playbackError == null) {
            YouTubeNote(
                stringResource(R.string.youtube_switching_angle),
                Modifier.align(Alignment.BottomCenter).padding(bottom = RecoverNoticeInsetBottom),
            )
        }
        playbackError?.let { errText ->
            PlayerErrorCard(
                message = errText,
                detail = playbackDetail,
                onRetry = {
                    autoRecoverCount = 0
                    watchdog.reset()
                    playerFaults.reset()
                    remote.focusSurface()
                    reResolveAndResume(forceFresh = true, fallbackErr = errText, fallbackDetail = playbackDetail)
                },
                onClose = onClosed,
                onNext =
                    if (next == null) {
                        null
                    } else {
                        { playNext() }
                    },
                note = if (nextIn > 0) stringResource(R.string.youtube_next_in, nextIn) else null,
                onOpenExternal =
                    if (blocked == null) {
                        null
                    } else {
                        {
                            // Nothing that opens the link leaves the card where it was, so Close is still a way out.
                            if (AppLauncher.external(context, "https://www.youtube.com/watch?v=$videoId")) onClosed()
                        }
                    },
            )
        }
    }
}
