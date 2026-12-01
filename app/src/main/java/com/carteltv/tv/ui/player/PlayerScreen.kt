@file:UnstableApi

package com.carteltv.tv.ui.player
import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import com.carteltv.tv.AppScope
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.chapters.ChapterScrobbleStore
import com.carteltv.tv.data.chapters.IntroSkipDatabase
import com.carteltv.tv.data.discovery.Classifications
import com.carteltv.tv.data.discovery.MetaSummary
import com.carteltv.tv.data.espn.LeagueChannels
import com.carteltv.tv.data.espn.LiveGames
import com.carteltv.tv.data.network.Connectivity
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.PlayerPreferences
import com.carteltv.tv.data.stremio.AddonLibrary
import com.carteltv.tv.data.stremio.OnlineSubtitles
import com.carteltv.tv.data.stremio.OnlineTitleInfo
import com.carteltv.tv.data.stremio.OnlineTitleInfoLoader
import com.carteltv.tv.data.trakt.TraktAuth
import com.carteltv.tv.data.watch.EPISODE_TITLE
import com.carteltv.tv.data.watch.MediaTitle
import com.carteltv.tv.data.watch.Scrobble
import com.carteltv.tv.data.watch.WatchNextPublisher
import com.carteltv.tv.data.watch.scrobbleFor
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.LiveChannels
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.StreamCopyFailover
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.engine.captions.LiveCaptions
import com.carteltv.tv.engine.chapters.ChapterSkip
import com.carteltv.tv.engine.chapters.ChapterTracker
import com.carteltv.tv.engine.matroska.ChaptersMetadata
import com.carteltv.tv.engine.playback.AlternateSource
import com.carteltv.tv.engine.playback.AlternateSourceSelector
import com.carteltv.tv.engine.playback.FrameRateProbe
import com.carteltv.tv.engine.playback.LenientMediaSourceFactory
import com.carteltv.tv.engine.playback.LivePause
import com.carteltv.tv.data.espn.ScoreDelay
import com.carteltv.tv.engine.playback.LivePauseWindow
import com.carteltv.tv.engine.playback.LivePrewarm
import com.carteltv.tv.engine.playback.LiveRetryDataSource
import com.carteltv.tv.engine.playback.LiveWindow
import com.carteltv.tv.engine.playback.PlayableSource
import com.carteltv.tv.engine.playback.PlaybackSession
import com.carteltv.tv.engine.playback.PlaybackStatistics
import com.carteltv.tv.engine.playback.RefreshRateSync
import com.carteltv.tv.engine.playback.SeekAccumulator
import com.carteltv.tv.engine.playback.SeekThumbnails
import com.carteltv.tv.engine.playback.SourceDetails
import com.carteltv.tv.engine.playback.StreamLinkCheck
import com.carteltv.tv.engine.playback.StreamLiveWindow
import com.carteltv.tv.engine.playback.VideoEnhancement
import com.carteltv.tv.engine.playback.asProgressiveTs
import com.carteltv.tv.engine.playback.servedTsForHls
import com.carteltv.tv.engine.stability.ChannelTuneRecoveryPolicy
import com.carteltv.tv.engine.stability.ConnectionBudget
import com.carteltv.tv.engine.stability.FrozenPictureWatch
import com.carteltv.tv.engine.stability.LiveBufferCushion
import com.carteltv.tv.engine.stability.LiveLoadErrorPolicy
import com.carteltv.tv.engine.stability.PlaybackFailure
import com.carteltv.tv.engine.stability.StreamGrant
import com.carteltv.tv.engine.stability.StreamReconnectPolicy
import com.carteltv.tv.engine.stability.TitleLoadErrorPolicy
import com.carteltv.tv.engine.stability.TitleRecoveryPolicy
import com.carteltv.tv.engine.stability.ViewerPresenceGuard
import com.carteltv.tv.recording.RecordingService
import com.carteltv.tv.system.SleepTimerState
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.live.ChannelLogo
import com.carteltv.tv.ui.live.GuideData
import com.carteltv.tv.ui.player.EndShelf
import com.carteltv.tv.ui.player.PlayerControlState
import com.carteltv.tv.ui.player.PlayerErrorCard
import com.carteltv.tv.ui.player.PlayerHandover
import com.carteltv.tv.ui.player.PlayerMeta
import com.carteltv.tv.ui.player.PlayerOverlay
import com.carteltv.tv.ui.player.PlayerRemote
import com.carteltv.tv.ui.player.PlayerVideoView
import com.carteltv.tv.ui.player.ReportNowPlaying
import com.carteltv.tv.ui.player.UpNextCard
import com.carteltv.tv.ui.player.atEndOfTitle
import com.carteltv.tv.ui.player.buildCartelPlayer
import com.carteltv.tv.ui.player.cartelExtractors
import com.carteltv.tv.ui.player.cartelHttpFactory
import com.carteltv.tv.ui.player.cartelMediaItem
import com.carteltv.tv.ui.player.endOfTitlePicks
import com.carteltv.tv.ui.player.neighbourChannel
import com.carteltv.tv.ui.player.playerSurface
import com.carteltv.tv.ui.player.providerDataSource
import com.carteltv.tv.ui.player.rememberPlayerRemote
import com.carteltv.tv.ui.player.rememberVideoGeometry
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/** Channel up/down tunes once the presses have rested this long. */
private const val ZAP_SETTLE_MS = 400L

/** What is playing: enough to start the same stream here again, or in a recreated Activity. */
private data class PlayerTune(
    val url: String,
    val title: String,
    val refId: String,
    /** The add-on source behind [url]; empty for provider streams. */
    val details: SourceDetails = SourceDetails(),
)

private val SERIES_REF = Regex("^series:(\\d+)/(.+)$")

/** `stremio:<id>` or `series:<id>/<s>:<e>` as a protocol (type, videoID); null for provider/live refs. */
private fun stremioVideoRef(refId: String): Pair<String, String>? =
    when {
        refId.startsWith("stremio:") -> {
            "movie" to refId.removePrefix("stremio:")
        }

        refId.startsWith("series:") -> {
            val body = refId.removePrefix("series:")
            val id = body.substringBefore('/')
            if (id.isBlank() || id.toLongOrNull() != null) null else "series" to body.replace('/', ':')
        }

        else -> {
            null
        }
    }

/** What outlives a rebuilt player (a Voice boost change) but not a change of tune. */
private class PlayerSurfaceMemory {
    val deck = PlayerControlState()
    val introShown =
        AtomicBoolean(false)
}

/** How long the similar-titles shelf waits after playback has run out. */
private const val END_SHELF_TIMEOUT_MS = 120_000L

/** How often a running session writes its place, so a process killed while stopped costs a minute at most. */
private const val PROGRESS_CHECKPOINT_MS = 60_000L

/** How long before the end the early Up Next card starts counting. */
private const val UP_NEXT_EARLY_MS = 30_000L

/** How long a cut by the auto switch shows the score of the game it landed on, with the score bar off. */
private const val CUT_NAMING_MS = 6_000L

/** The lower-third's extra headroom above the safe margin, so the channel slate clears the top of the picture. */
private val LowerThirdTop = 72.dp

/**
 * Media3 player host with overlay: state machine UI, track picker, data pool, audio sync, and
 * comprehensive controls.
 */
@Composable
fun PlayerScreenContent(
    streamUrl: String,
    title: String,
    refId: String,
    alternates: List<AlternateSource> = emptyList(),
    source: SourceDetails = SourceDetails(),
    onOpenPictureInPicture: (() -> Unit)? = null,
    onOpenTitle: (MetaSummary) -> Unit,
    onClosed: () -> Unit,
) {
    val context = LocalContext.current
    // Other ways to play this title, tried in order when the one on screen dies; each is used at most once.
    var remaining by remember { mutableStateOf(alternates) }
    // Zapping or the next episode swaps the tune in place. Everything below re-keys on it exactly as
    // a fresh screen would, so the old tune saves its progress on the way out and no Activity relaunches.
    var tune by remember { mutableStateOf(PlayerTune(streamUrl, title, refId, source)) }
    var handover by remember { mutableStateOf<PlayerHandover?>(null) }
    // The zap's neighbours, pre-pumped into their pause rings before anyone tunes to them.
    val prewarm =
        remember {
            LivePrewarm(context) { headers -> providerDataSource(context, cartelHttpFactory(headers)) }
        }
    DisposableEffect(Unit) { onDispose { prewarm.stopAll() } }

    fun retunePrewarm() {
        if (!tune.refId.startsWith("live:")) {
            prewarm.stopAll()
            return
        }
        val targets =
            listOf(1, -1)
                .mapNotNull { neighbourChannel(tune.refId, it) }
                .distinctBy { it.refId }
                .map {
                    LivePrewarm.Target(
                        it.refId,
                        it.url,
                        ProviderSession.current
                            ?.streamMeta(it.url)
                            ?.headers
                            .orEmpty(),
                    )
                }
        prewarm.keep(tune.refId, targets)
    }
    // Warmed once the tune has rested, so a run of presses does not churn rings on its way past.
    LaunchedEffect(tune) {
        delay(ZAP_SETTLE_MS)
        retunePrewarm()
    }
    // Out of sight, the prewarm holds provider connections nobody is watching, so they go with the player.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> prewarm.stopAll()
                    Lifecycle.Event.ON_START -> retunePrewarm()
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(Unit) {
        // Left for the last tune to undo, so a zap between same-rate channels never bounces the display mode.
        onDispose {
            if (AppPreferences.player.refreshSync) {
                RefreshRateSync.restore(context)
            }
        }
    }
    // Polled here, above the tune, so a zap keeps the games and the switch can change the channel it watches from.
    val sports = remember { LiveSports() }
    // Above the tune too: a binge's episodes answer to one inactivity clock instead of getting a fresh one each.
    val passOut = remember { ViewerPresenceGuard(AppPreferences.playback.passOutHours * ViewerPresenceGuard.HOUR_MS) }
    val onLive = tune.refId.startsWith("live:")
    LaunchedEffect(onLive && sports.needed) {
        if (!onLive || !sports.needed) return@LaunchedEffect
        while (true) {
            sports.poll(context)
            delay(LiveSports.POLL_MS)
        }
    }
    key(tune) {
        val surface = remember { PlayerSurfaceMemory() }
        key(handover) {
            PlayerSurface(
                tune = tune,
                handover = handover,
                memory = surface,
                sports = sports,
                prewarm = prewarm,
                passOut = passOut,
                onRemaining = { remaining = it },
                onTune = { next ->
                    // A recreated Activity (low memory, developer options) must land on what is on screen now.
                    (context as? Activity)
                        ?.intent
                        ?.putExtra(
                            "url",
                            next.url,
                        )?.putExtra("title", next.title)
                        ?.putExtra("refId", next.refId)
                        ?.putExtra("source", AlternateSourceSelector.encodeDetails(next.details))
                    // A channel change, by the viewer or by the switch, holds the switch while the new one plays out.
                    sports.zone.settle(System.currentTimeMillis())
                    handover = null
                    tune = next
                },
                onRebuild = { handover = it },
                hasAlternates = { remaining.isNotEmpty() },
                nextSource = {
                    val (playable, rest) =
                        AlternateSourceSelector.firstPlayable(remaining) { src ->
                            src.nzbUrl?.let { AddonLibrary.resolveNzb(it, src.filename) }
                                ?: src.torrent?.let { AddonLibrary.resolveTorrent(it) }
                        }
                    remaining = rest
                    playable
                },
                onSourceChange = { next, resumeAt ->
                    (context as? Activity)
                        ?.intent
                        ?.putExtra("url", next.url)
                        ?.putExtra("source", AlternateSourceSelector.encodeDetails(next.details))
                    handover = resumeAt
                    tune = next
                },
                onOpenPictureInPicture = onOpenPictureInPicture,
                onOpenTitle = onOpenTitle,
                onClosed = onClosed,
            )
        }
    }
}

@Composable
private fun PlayerSurface(
    tune: PlayerTune,
    handover: PlayerHandover?,
    memory: PlayerSurfaceMemory,
    sports: LiveSports,
    prewarm: LivePrewarm,
    passOut: ViewerPresenceGuard,
    /** The sources a tune just opened with, so a chained episode never falls back to the last one's. */
    onRemaining: (List<AlternateSource>) -> Unit,
    onTune: (PlayerTune) -> Unit,
    onRebuild: (PlayerHandover) -> Unit,
    hasAlternates: () -> Boolean,
    nextSource: suspend () -> PlayableSource?,
    onSourceChange: (PlayerTune, PlayerHandover) -> Unit,
    onOpenPictureInPicture: (() -> Unit)?,
    onOpenTitle: (MetaSummary) -> Unit,
    onClosed: () -> Unit,
) {
    val streamUrl = tune.url
    val title = tune.title
    val refId = tune.refId
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val isLive = refId.startsWith("live:")

    // Provider-declared headers/DRM (M3U only); null from other providers is a no-op.
    val streamMeta =
        remember(streamUrl) {
            ProviderSession.current
                ?.streamMeta(streamUrl)
        }

    val timing = remember(streamUrl) { PlayerTiming(refId, isLive, streamUrl) }
    val onlineSubtitles =
        remember(streamUrl) {
            PlayerOnlineSubtitles(
                refId,
                streamUrl,
                isLive,
                File(context.cacheDir, "subtitles"),
                resources.getString(R.string.player_subtitle_found_online),
            )
        }
    val http = remember(streamUrl) { cartelHttpFactory(tune.details.requestHeaders + streamMeta?.headers.orEmpty()) }
    // Pause and rewind on a live TS stream: the provider's stream runs into a cache buffer the player reads from.
    // The tune's ring: a neighbour the prewarm already pumped starts at the live edge from held bytes;
    // anything else opens a fresh ring that fills from the provider as before.
    val pause =
        remember(streamUrl) {
            if (isLive) prewarm.claim(streamUrl) ?: LivePause.create(context, providerDataSource(context, http)) else null
        }
    val player =
        remember(streamUrl) {
            if (isLive) {
                LiveCaptions.reset()
            }
            // Live progressive retries must not honour the reached byte position (see LiveRetryDataSource).
            val extractors = cartelExtractors(context)
            buildCartelPlayer(
                context,
                live = isLive,
                deepBuffer = AppPreferences.provider.deepBufferActive,
                sync = timing.sync,
                sourceFactory =
                    LenientMediaSourceFactory(
                        NextEpisodeHead.sourceFor(
                            context,
                            streamUrl,
                            providerDataSource(
                                context,
                                if (isLive) {
                                    LiveRetryDataSource.Factory(http)
                                } else {
                                    http
                                },
                            ),
                        ),
                        if (isLive) {
                            LiveCaptions.Extractors(extractors)
                        } else {
                            extractors
                        },
                        captions = isLive,
                        // Segment failures surface quickly to the recovery ladder below instead of burning
                        // Media3's stock in-URL retries; a title must not retry a request from the wrong byte.
                        loadErrorPolicy =
                            if (isLive) {
                                LiveLoadErrorPolicy()
                            } else {
                                TitleLoadErrorPolicy()
                            },
                        pause = pause,
                    ),
            ).build().also { p ->
                // GL post-processing (deband + sharpen) for low-bitrate rips. Must land
                // before the first prepare(), which happens further down this effect.
                if (AppPreferences.player.videoEnhance) {
                    // The GL graph renders black frames on GLES stacks without EXT_YUV_target (SHIELD among
                    // them), so those devices watch the stream direct from the decoder instead.
                    if (VideoEnhancement
                            .deviceSupportsGlPostProcessing()
                    ) {
                        p.setVideoEffects(
                            listOf(
                                VideoEnhancement(),
                            ),
                        )
                    }
                }
            }
        }
    val timeshift: LiveWindow = remember(player) { pause?.let { LivePauseWindow(it, player) } ?: StreamLiveWindow(player) }
    // The score bar follows the picture, not the feed: whatever the stream lags live by is what the bug holds back.
    LaunchedEffect(timeshift) {
        while (true) {
            sports.behindMs = (timeshift.behindMs() ?: 0L).coerceIn(0L, ScoreDelay.HORIZON_MS)
            delay(1_000L)
        }
    }

    var playbackError by remember(streamUrl) { mutableStateOf<String?>(null) }
    var playbackDetail by remember(streamUrl) { mutableStateOf<String?>(null) }
    var sessionConflict by remember(streamUrl) { mutableStateOf(false) }
    var stremioSent by remember(streamUrl) { mutableStateOf<String?>(null) }
    val videoViews = remember { mutableListOf<PlayerView>() }
    var passOutLeft by remember(streamUrl) { mutableStateOf<Int?>(null) }
    val thumbs =
        remember(streamUrl) {
            val base =
                ProviderSession.current
                    ?.baseUrl
            // A playlist cannot be cut into frames, and a signed link reads nothing without its headers.
            if (AppPreferences.playback.seekThumbs &&
                StreamLinkCheck.shouldProbe(streamUrl, refId, base) &&
                SeekThumbnails.extractable(streamUrl)
            ) {
                SeekThumbnails(streamUrl, tune.details.requestHeaders + streamMeta?.headers.orEmpty())
            } else {
                null
            }
        }
    DisposableEffect(thumbs) { onDispose { thumbs?.release() } }
    var thumbFrame by remember(streamUrl) { mutableStateOf<Bitmap?>(null) }
    var skipSegments by remember(streamUrl) { mutableStateOf(emptyList<ChapterSkip.Segment>()) }
    var fileChapters by remember(streamUrl) { mutableStateOf(emptyList<ChapterSkip.Chapter>()) }
    var communitySkips by remember(streamUrl) { mutableStateOf(emptyList<ChapterSkip.Segment>()) }
    LaunchedEffect(streamUrl) {
        IntroSkipDatabase.parseRefId(refId)?.let {
            communitySkips = IntroSkipDatabase.fetch(it)
        }
    }
    var activeSkip by remember(streamUrl) { mutableStateOf<ChapterSkip.Segment?>(null) }

    val introShown = memory.introShown
    val resumeMs = remember(streamUrl) { if (refId.startsWith("live:")) 0L else AppPreferences.playback.titleResumeMs(refId) }
    var introCert by remember(streamUrl) { mutableStateOf<Classifications.Rating?>(null) }
    val parsedTitle = remember(title) { MediaTitle.parse(title) }
    var online by remember(refId) { mutableStateOf<OnlineTitleInfo?>(null) }
    LaunchedEffect(refId) {
        online =
            suspendRunCatching {
                OnlineTitleInfoLoader.load(refId)
            }.getOrNull()
    }
    LaunchedEffect(streamUrl) {
        if (!refId.startsWith("live:") && !refId.startsWith("recording:")) {
            introCert =
                Classifications.forTitle(
                    if (refId.startsWith("series:")) "tv" else "movie",
                    parsedTitle.name,
                )
        }
    }
    // The end of a title with nothing queued after it offers similar ones.
    var endPicks by remember(refId) { mutableStateOf(emptyList<MetaSummary>()) }
    LaunchedEffect(refId) {
        endPicks = suspendRunCatching { endOfTitlePicks(refId, parsedTitle.name, parsedTitle.year) }.getOrNull().orEmpty()
    }
    var endReached by remember(streamUrl) { mutableStateOf(false) }
    var ended by remember(streamUrl) { mutableStateOf(false) }
    var endDismissed by remember(streamUrl) { mutableStateOf(false) }

    data class NextEpisode(
        val url: String,
        val refId: String,
        val title: String,
        /** The next episode's own copies, so a failure there is never retried against this episode's sources. */
        val alternates: List<AlternateSource> = emptyList(),
    )
    var nextEp by remember(refId) { mutableStateOf<NextEpisode?>(null) }
    val nextEpisodeFormat = stringResource(R.string.player_episode_title)
    // The show's name as the episode's title spells it; both episode paths label the next one from it.
    val showName =
        EPISODE_TITLE
            .find(title)
            ?.groupValues
            ?.get(1)
            ?.trim()
            ?.takeUnless { it.isBlank() } ?: title
    LaunchedEffect(refId) {
        val m = SERIES_REF.find(refId)
        if (m == null) {
            // An add-on episode: the add-on's own numbering says what follows, not a provider panel.
            nextEp =
                suspendRunCatching { AddonEpisodes.nextEpisode(refId, showName, nextEpisodeFormat) }
                    .getOrNull()
                    ?.let { NextEpisode(it.url, it.refId, it.title, it.alternates) }
            return@LaunchedEffect
        }
        val seriesId = m.groupValues[1].toLongOrNull() ?: return@LaunchedEffect
        val curId = m.groupValues[2]
        val client = ProviderSession.current ?: return@LaunchedEffect
        val seasons =
            withContext(Dispatchers.IO) {
                suspendRunCatching { client.seriesEpisodes(seriesId) }.getOrNull().orEmpty()
            }
        val flat = seasons.keys.sorted().flatMap { s -> seasons[s].orEmpty().map { s to it } }
        val idx = flat.indexOfFirst { it.second.id == curId }
        val (season, ep) = flat.getOrNull(idx + 1) ?: return@LaunchedEffect
        nextEp =
            NextEpisode(
                url = client.episodeUrl(ep.id, ep.ext),
                refId = "series:$seriesId/${ep.id}",
                title = nextEpisodeFormat.format(showName, season, ep.episodeNum, ep.title),
            )
    }

    /** Swap to the next episode in place; the old episode's progress saves in dispose. */
    fun playNext(ne: NextEpisode) {
        onRemaining(ne.alternates)
        onTune(PlayerTune(ne.url, ne.title, ne.refId))
    }

    // Channel up/down names the target at once and tunes once the presses stop, so a run of presses
    // walks the list without opening every stream on the way.
    var zapTo by remember(refId) { mutableStateOf<PlayerPreferences.MultiViewSlot?>(null) }
    LaunchedEffect(zapTo) {
        val target = zapTo ?: return@LaunchedEffect
        delay(ZAP_SETTLE_MS)
        onTune(PlayerTune(target.url, target.title, target.refId))
    }

    fun zap(direction: Int) {
        neighbourChannel(zapTo?.refId ?: refId, direction)?.let { zapTo = it }
    }

    /** Which live layer is over the picture: the channel list, the guide, or none. */
    var liveOverlay by remember(refId) { mutableStateOf<LiveOverlay?>(null) }

    val numberEntry = remember(refId) { NumberEntry() }
    var typedNumber by remember(refId) { mutableStateOf("") }
    var numberNotice by remember(refId) { mutableStateOf<String?>(null) }
    LaunchedEffect(typedNumber) {
        if (typedNumber.isEmpty()) return@LaunchedEffect
        if (!numberEntry.full) delay(1_500L)
        val wanted = numberEntry.take()
        typedNumber = ""
        val slot = wanted?.let { channelSlotByNumber(it) }
        if (slot != null) {
            onTune(PlayerTune(slot.url, slot.title, slot.refId))
        } else if (wanted != null) {
            numberNotice = resources.getString(R.string.player_no_channel, wanted)
        }
    }
    // Its own timer: clearing typedNumber above restarts the entry effect, which would cancel a wait made there.
    LaunchedEffect(numberNotice) {
        if (numberNotice == null) return@LaunchedEffect
        delay(1_800L)
        numberNotice = null
    }

    fun goToLastChannel(): Boolean =
        lastChannelSlot(refId)?.let {
            onTune(PlayerTune(it.url, it.title, it.refId))
            true
        } ?: false

    fun tuneChannel(stream: XtreamClient.LiveStream) {
        val client = ProviderSession.current ?: return
        onTune(PlayerTune(client.liveUrl(stream.streamId), stream.name, "live:${stream.streamId}"))
    }

    var upNextCancelled by remember(streamUrl) { mutableStateOf(false) }
    // An ending reached while the inactivity question was up: it plays once the viewer answers.
    var heldNext by remember { mutableStateOf<NextEpisode?>(null) }

    // The next episode's opening is saved near the end of this one, for a shorter gap at the swap.
    LaunchedEffect(nextEp, upNextCancelled) {
        val next = nextEp ?: return@LaunchedEffect
        if (upNextCancelled || AppPreferences.playback.upNextMode == "off") return@LaunchedEffect
        while (
            !NextEpisodeHead.due(
                ConnectionBudget.spareOnActiveAccount(watching = 1),
                player.currentPosition,
                player.duration,
            )
        ) {
            delay(2_000L)
        }
        val headers =
            ProviderSession.current
                ?.streamMeta(next.url)
                ?.headers
                .orEmpty()
        NextEpisodeHead.fetch(
            context,
            next.url,
            providerDataSource(context, cartelHttpFactory(headers)),
            // The episode playing now reads its own saved head; fetching must not delete it under the player.
            keepUrl = streamUrl,
        )
    }

    var upNextCountdownMs by remember(streamUrl) { mutableStateOf<Long?>(null) }

    BackHandler { onClosed() }

    val backgrounded =
        remember(player) {
            AtomicBoolean(false)
        }
    // Filled by the playback effect below: restarts the current stream as a new tune, with every retry budget back.
    val relaunch =
        remember(player) {
            AtomicReference<() -> Unit>({})
        }

    /**
     * Writes where playback stands, for a session that ends without this composition being torn down: the platform
     * may kill the process while the app is stopped, and nothing else would record the hour just watched.
     */
    fun flushProgress() {
        val dur = suspendRunCatching { player.duration }.getOrDefault(0L)
        val pos = suspendRunCatching { player.currentPosition }.getOrDefault(0L)
        val spd = suspendRunCatching { player.playbackParameters.speed }.getOrDefault(1f)
        savePlaybackProgress(refId, title, streamUrl, pos, dur, spd)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    // Leaving the screen must not leave a decoder and a provider connection slot running unseen.
    DisposableEffect(player, lifecycleOwner) {
        val live = refId.startsWith("live:")
        var wasPlaying = false
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        backgrounded.set(true)
                        wasPlaying = live || player.playWhenReady
                        // Out of sight, the place has to be on disk before the system may end this process.
                        flushProgress()
                        suspendRunCatching { if (live) player.stop() else player.pause() }
                        pause?.drop()
                    }

                    Lifecycle.Event.ON_START -> {
                        if (backgrounded.getAndSet(false)) {
                            suspendRunCatching { if (live) relaunch.get().invoke() }
                            suspendRunCatching { if (wasPlaying) player.play() }
                            wasPlaying = false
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

    // A title left running leaves a resume point even if this composition is never disposed.
    LaunchedEffect(player) {
        while (true) {
            delay(PROGRESS_CHECKPOINT_MS)
            if (!backgrounded.get() && player.playWhenReady && player.playbackState == Player.STATE_READY) {
                flushProgress()
            }
        }
    }

    DisposableEffect(streamUrl, player) {
        val syncRate = AppPreferences.player.refreshSync
        // Our matcher owns the refresh rate while the setting is on; the player's own seamless-only switching would fight it.
        if (syncRate) player.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
        val isLive = refId.startsWith("live:")
        val policy = StreamReconnectPolicy(jitter = 0.25)
        val ladder =
            ChannelTuneRecoveryPolicy(policy).also {
                it.attemptStarted(SystemClock.elapsedRealtime(), newTune = true)
            }
        val handler = Handler(Looper.getMainLooper())
        // A retry with no network only burns an attempt, so it waits for the network (at most 30 s) before preparing.
        val retry =
            object : Runnable {
                var waitedMs = 0L

                override fun run() {
                    // A retry owed while backgrounded is re-posted, not dropped; ON_START clears it for a live relaunch.
                    if (backgrounded.get()) {
                        handler.postDelayed(this, 1_000L)
                        return
                    }
                    if (!Connectivity.isOnline && waitedMs < 30_000L) {
                        waitedMs += 1_000L
                        handler.postDelayed(this, 1_000L)
                        return
                    }
                    waitedMs = 0L
                    ladder.attemptStarted(SystemClock.elapsedRealtime())
                    player.prepare()
                }
            }
        // A hung hardware decoder keeps audio playing and state READY while the picture freezes: reload, a bounded number of times.
        val freeze =
            FrozenPictureWatch()
        val freezeCheck =
            object : Runnable {
                override fun run() {
                    val playing =
                        !backgrounded.get() && player.playbackState == Player.STATE_READY &&
                            player.isPlaying && player.videoFormat != null
                    val counters = if (playing) player.videoDecoderCounters else null
                    counters?.ensureUpdated()
                    if (freeze.tick(counters?.renderedOutputBufferCount)) {
                        ladder.attemptStarted(SystemClock.elapsedRealtime())
                        player.stop()
                        player.prepare()
                    }
                    handler.postDelayed(this, 1500L)
                }
            }
        if (isLive) handler.postDelayed(freezeCheck, 3000L)
        // Gradual live cushion: bursty IPTV servers bank reserve via 0.96x speed instead of a deep start buffer.
        // MAT/TrueHD passthrough receivers cannot change playback speed, so skip the cushion only when that route is active.
        if (isLive) {
            val cushion =
                LiveBufferCushion()
            val cushionTick =
                object : Runnable {
                    override fun run() {
                        if (!backgrounded.get() && player.isPlaying && player.playbackState == Player.STATE_READY) {
                            val matTrueHdActive =
                                AppPreferences.playback.matTrueHd &&
                                    player.audioFormat?.sampleMimeType == MimeTypes.AUDIO_TRUEHD
                            val want =
                                if (matTrueHdActive) {
                                    1f
                                } else {
                                    cushion.onBufferedMs(
                                        suspendRunCatching { player.totalBufferedDuration }.getOrDefault(0L),
                                    )
                                }
                            // Ride on top of the per-title speed, re-read each tick so overlay changes are not stomped.
                            val target = AppPreferences.playback.titleSpeed(refId) * want
                            val cur =
                                suspendRunCatching { player.playbackParameters }.getOrDefault(
                                    PlaybackParameters(1f, 1f),
                                )
                            if (abs(cur.speed - target) > 0.001f) {
                                suspendRunCatching { player.playbackParameters = cur.withSpeed(target) }
                            }
                        }
                        handler.postDelayed(this, 1_000L)
                    }
                }
            handler.postDelayed(cushionTick, 3_000L)
        }
        val failover =
            StreamCopyFailover()
        var activeId = refId.removePrefix("live:").toLongOrNull() ?: 0L
        // Reconnects have run out: try the channel's other quality copies. Only the URL changes,
        // so favourites, recents and the guide keep the channel the viewer picked.
        var blwFixes = 0
        var tsRetried = false
        val titleRecovery =
            TitleRecoveryPolicy()
        var autoTracksDone = false
        var switchingSource = false
        // Set when the player stopped on a title that had already played to its end (see ranPastEnd).
        var pastEnd = false

        fun selectedStream(pool: List<XtreamClient.LiveStream>): XtreamClient.LiveStream? =
            pool.firstOrNull { it.streamId == refId.removePrefix("live:").toLongOrNull() }

        fun playCopy(
            client: XtreamClient,
            copy: XtreamClient.LiveStream,
        ) {
            activeId = copy.streamId
            blwFixes = 0
            tsRetried = false
            LiveCaptions.reset()
            val url = client.liveUrl(copy.streamId)
            player.setMediaItem(cartelLiveMediaItem(url, client.streamMeta(url)))
            player.prepare()
        }

        fun switchToCopy(): Boolean {
            if (!isLive || activeId == 0L) return false
            val client = ProviderSession.current ?: return false
            val pool = LiveChannels.cached()
            val selected = selectedStream(pool) ?: return false
            val next = failover.next(selected, activeId, pool, System.currentTimeMillis()) ?: return false
            ladder.attemptStarted(SystemClock.elapsedRealtime(), newTune = true)
            playCopy(client, next)
            return true
        }

        // A fallback copy that fails first gives the viewer's own copy one more go, in case it has recovered.
        fun backToSelected(): Boolean {
            if (!isLive || activeId == 0L) return false
            val client = ProviderSession.current ?: return false
            val selected = selectedStream(LiveChannels.cached()) ?: return false
            if (!failover.backToSelected(selected, activeId, System.currentTimeMillis())) return false
            ladder.trialStarted(SystemClock.elapsedRealtime())
            playCopy(client, selected)
            return true
        }

        fun scheduleRetry(): Boolean {
            val d = policy.nextDelayMs() ?: return false
            handler.removeCallbacks(retry)
            handler.postDelayed(retry, d)
            return true
        }

        // Down the ladder: a failure that cannot heal goes to the next copy at once, others reload with backoff.
        fun recover(failure: ChannelTuneRecoveryPolicy.Failure): Boolean {
            if (backToSelected()) return true
            val now = SystemClock.elapsedRealtime()
            return when (val step = ladder.onFailure(failure, now)) {
                is ChannelTuneRecoveryPolicy.Step.Reload -> {
                    // The next attempt starts after the backoff; the startup timer must not run during it.
                    ladder.attemptStarted(now + step.delayMs)
                    handler.removeCallbacks(retry)
                    handler.postDelayed(retry, step.delayMs)
                    true
                }

                ChannelTuneRecoveryPolicy.Step.NextCopy -> {
                    switchToCopy()
                }
            }
        }
        // A rebuffer that outlasts its allowance is a failure like any other, so it takes the ladder too.
        val stall =
            Runnable {
                if (backgrounded.get()) return@Runnable
                player.stop()
                if (!recover(ChannelTuneRecoveryPolicy.Failure.TRANSIENT)) {
                    playbackError = resources.getString(R.string.player_the_stream_stopped_wait_a_moment)
                    playbackDetail = null
                }
            }

        // A tune with no connection to spare says why before it opens, instead of failing into a spinner.
        fun tune() {
            val grant = ConnectionBudget.forActiveAccount(watching = 0)
            if (grant is StreamGrant.Refused) {
                sessionConflict = grant.open.recording > 0
                playbackError = grant.message(resources)
                playbackDetail = null
            } else {
                player.prepare()
            }
        }
        // The viewer's Retry and a return from the background are a new tune: every budget back, and a
        // channel joins at the live edge instead of where it stopped.
        relaunch.set {
            handler.removeCallbacks(retry)
            ladder.attemptStarted(SystemClock.elapsedRealtime(), newTune = true)
            blwFixes = 0
            titleRecovery.reset()
            freeze.reset()
            if (isLive) timeshift.toLive()
            tune()
        }
        val startupWatch =
            object : Runnable {
                override fun run() {
                    val now = SystemClock.elapsedRealtime()
                    if (!backgrounded.get() && playbackError == null && player.playbackState != Player.STATE_READY &&
                        ladder.startupTimedOut(now)
                    ) {
                        player.stop()
                        if (!recover(ChannelTuneRecoveryPolicy.Failure.TRANSIENT)) {
                            playbackError =
                                resources.getString(R.string.player_the_stream_did_not_start_wait)
                        }
                    }
                    handler.postDelayed(this, 2_000L)
                }
            }
        if (isLive) handler.postDelayed(startupWatch, 4_000L)
        val rateProbe =
            FrameRateProbe()

        fun syncRefresh(fps: Float) {
            handler.post {
                val surface = (videoViews.firstOrNull()?.videoSurfaceView as? SurfaceView)?.holder?.surface
                RefreshRateSync.apply(context, surface, fps)
            }
        }
        val probeDone =
            AtomicBoolean(false)
        val frameListener =
            VideoFrameMetadataListener { presentationTimeUs, _, format, _ ->
                if (format.frameRate <= 0f && !probeDone.get()) {
                    rateProbe.add(presentationTimeUs)
                    // 16-frame filtered estimate switches the display mode early; the full probe is fallback.
                    (rateProbe.earlyEstimate() ?: rateProbe.estimate())?.let {
                        if (probeDone.compareAndSet(false, true)) syncRefresh(it)
                    }
                }
            }
        if (syncRate) player.setVideoFrameMetadataListener(frameListener)

        // The screen-on flag follows real playback: set while the stream is ready and playing, cleared
        // when it pauses, ends or errors, so the system's inactivity timeout can sleep the Shield.
        fun screenAwake() {
            val window = (context as? Activity)?.window ?: return
            val playing = player.playWhenReady && player.playbackState == Player.STATE_READY
            if (playing) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        val listener =
            object : Player.Listener {
                override fun onPlayWhenReadyChanged(
                    playWhenReady: Boolean,
                    reason: Int,
                ) {
                    if (RefreshRateSync.pausedBySwitch(reason)) player.play()
                    screenAwake()
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    // Opt-in protocol event: start or pause, once per change, not per tick.
                    val ref = stremioVideoRef(refId) ?: return
                    val action = if (isPlaying) "start" else "pause"
                    if (stremioSent == action) return
                    stremioSent = action
                    AddonLibrary.playerEvent(
                        ref.first,
                        ref.second,
                        action,
                        player.currentPosition.coerceAtLeast(0L),
                        player.duration.coerceAtLeast(0L),
                    )
                }

                override fun onRenderedFirstFrame() {
                    if (!syncRate) return
                    val reported = player.videoFormat?.frameRate?.takeIf { it > 0f }
                    if (reported != null) {
                        syncRefresh(
                            FrameRateProbe.snapToStandardRate(reported),
                        )
                    } else {
                        rateProbe.reset()
                    }
                }

                override fun onTracksChanged(tracks: Tracks) {
                    if (isLive || autoTracksDone || tracks.groups.none { it.type == C.TRACK_TYPE_AUDIO }) return
                    autoTracksDone = true
                    applyPreferredTracks(context, player, tracks, ref = trackKeyRef(refId))
                    // A title that was given a subtitle from online starts with it showing.
                    onlineSubtitles.select(player, tracks)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        playbackError = null
                        policy.reset()
                        ladder.onReady(SystemClock.elapsedRealtime())
                        // First ready of the stream raises the deck to introduce the title, once.
                        if (introShown.compareAndSet(false, true) && memory.deck.value == PlayerControlState.HIDDEN &&
                            liveOverlay == null
                        ) {
                            memory.deck.value = PlayerControlState.PEEK
                        }
                    }
                    if (playbackState != Player.STATE_IDLE) pastEnd = false
                    ended = playbackState == Player.STATE_ENDED || pastEnd
                    screenAwake()
                    handler.removeCallbacks(stall)
                    if (isLive && playbackState == Player.STATE_BUFFERING &&
                        player.playWhenReady
                    ) {
                        handler.postDelayed(stall, PlaybackStallGuard.STALL_MS)
                    }
                    if (playbackState == Player.STATE_ENDED) titleEnded()
                }

                /**
                 * Episodic VOD auto-advances (unless Up Next is Off). Otherwise the player stays for the
                 * similar-titles shelf where there is one to show, and leaves where there is not.
                 */
                private fun titleEnded() {
                    val ne = nextEp
                    // The inactivity question owns the ending: the next episode waits for an answer instead of
                    // starting behind a prompt the viewer may never see answered.
                    if (passOut.asking) {
                        heldNext = ne
                        return
                    }
                    when {
                        ne != null && !upNextCancelled && AppPreferences.playback.upNextMode != "off" -> playNext(ne)
                        ne != null || endPicks.isEmpty() || endDismissed -> onClosed()
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    Log.e(
                        "CartelPlayer",
                        "Playback error [${error.errorCodeName}]: ${HttpSupport.redact(error.message)}",
                        error,
                    )
                    if (memory.deck.value == PlayerControlState.PEEK) memory.deck.value = PlayerControlState.HIDDEN
                    if (!isLive && PlaybackFailure.ranPastEnd(error)) {
                        // The title is over and only the player's clock ran on: finish it like any other ending.
                        pastEnd = true
                        ended = true
                        titleEnded()
                        return
                    }
                    val limit = PlaybackFailure.of(error) == PlaybackFailure.SessionLimit
                    if (limit) {
                        // Retrying a refused slot only deepens the provider's lockout.
                        sessionConflict = ConnectionBudget.recordingOnActiveAccount()
                        playbackError = resources.getString(R.string.player_your_providers_connection_limit_has_been) +
                            if (sessionConflict) {
                                resources.getString(
                                    R.string.player_a_recording_is_using_your_only,
                                )
                            } else {
                                resources.getString(R.string.player_wait_a_minute_then_retry)
                            }
                        return
                    }
                    if (isLive && !tsRetried && error.servedTsForHls()) {
                        // The link is typed HLS but sends plain MPEG-TS: read it as progressive, once.
                        tsRetried = true
                        player.currentMediaItem?.let { player.setMediaItem(it.asProgressiveTs()) }
                        player.prepare()
                        return
                    }
                    if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                        val now = SystemClock.elapsedRealtime()
                        // Falling behind after a long spell of play (a pause, a slow patch) is routine; only a
                        // stream that keeps doing it is broken.
                        if (ladder.sustained(now)) blwFixes = 0
                        if (blwFixes < 2) {
                            blwFixes++
                            ladder.attemptStarted(now)
                            player.seekToDefaultPosition()
                            player.prepare()
                            return
                        }
                    }
                    // After an error ExoPlayer keeps its position, so prepare() resumes a VOD where it dropped.
                    if (isLive) {
                        if (recover(
                                ChannelTuneRecoveryPolicy.classify(error),
                            )
                        ) {
                            return
                        }
                    } else if (PlaybackFailure.isTransientNetwork(error.errorCode) && scheduleRetry()) {
                        return
                    } else if (titleRecovery.shouldRetry(
                            error.errorCode,
                            PlaybackFailure.httpCodeOf(error),
                            player.currentPosition,
                        )
                    ) {
                        // The player's or the device's fault, not the file's: resume where it dropped.
                        handler.removeCallbacks(retry)
                        handler.postDelayed(retry, 1_000L)
                        return
                    }
                    if (!isLive && !switchingSource) {
                        // A link that ran out heals with a freshly resolved one for the same title; a dead source
                        // heals only with the next one. Both resume at the frame the viewer was on.
                        val refresh =
                            AddonEpisodes
                                .targetOf(refId)
                                ?.takeIf { PlaybackFailure.needsFreshLink(error.errorCode, PlaybackFailure.httpCodeOf(error)) }
                        if (refresh != null || hasAlternates()) {
                            switchingSource = true
                            playbackError = resources.getString(R.string.player_this_source_failed_trying_another)
                            scope.launch {
                                val resumeAt = player.currentPosition.coerceAtLeast(0L)
                                val fresh =
                                    refresh?.let { suspendRunCatching { AddonEpisodes.resolve(it) }.getOrNull() }
                                val next =
                                    fresh?.takeIf { it.url != streamUrl }?.let { PlayableSource(it.url, it.details) }
                                        ?: nextSource()
                                if (next != null) {
                                    onSourceChange(
                                        tune.copy(url = next.url, details = next.details),
                                        PlayerHandover(resumeAt, true),
                                    )
                                } else {
                                    playbackError = PlaybackFailure.userMessage(error, isLive)
                                    playbackDetail = error.errorCodeName
                                }
                                switchingSource = false
                            }
                            return
                        }
                    }
                    playbackError = PlaybackFailure.userMessage(error, isLive)
                    playbackDetail = error.errorCodeName
                }
            }
        player.addListener(listener)
        val stats =
            PlaybackStatistics(if (isLive) "live:$title" else "vod:$title")
        player.addAnalyticsListener(stats)
        val session =
            PlaybackSession(
                context,
                player,
                isLive,
                onStop = onClosed,
            )

        if (refId.startsWith("live:")) refId.removePrefix("live:").toLongOrNull()?.let { AppPreferences.player.noteRecentLive(it) }
        // The Media3 session's launcher card reads the item's metadata, as the platform session
        // it replaces read its title/subtitle pair.
        player.setMediaItem(
            (if (isLive) cartelLiveMediaItem(streamUrl, streamMeta) else cartelMediaItem(streamUrl, streamMeta))
                .buildUpon()
                .setMediaMetadata(
                    MediaMetadata
                        .Builder()
                        .setTitle(title)
                        .apply { if (isLive) setArtist(resources.getString(R.string.player_live)) }
                        .build(),
                ).apply { onlineSubtitles.remembered()?.let { setSubtitleConfigurations(listOf(it)) } }
                .build(),
        )
        player.setPlaybackSpeed(AppPreferences.playback.titleSpeed(refId))
        tune()
        // A rebuilt player picks up where the old one stood; a new tune resumes where the viewer left it.
        val swapAt = if (isLive) null else handover?.positionMs
        if (swapAt != null) {
            if (swapAt > 0) player.seekTo(swapAt)
        } else if (resumeMs > 0) {
            player.seekTo(
                SeekAccumulator.resumeFrom(resumeMs),
            )
        }
        player.playWhenReady = handover?.playing ?: true
        screenAwake()
        // A stream that shipped its own subtitles puts the viewer's language on, unless a remembered
        // online subtitle already rides this title.
        if (tune.details.subtitles.isNotEmpty() && onlineSubtitles.remembered() == null) {
            scope.launch {
                onlineSubtitles.attachEmbedded(
                    player,
                    tune.details.subtitles.map { OnlineSubtitles.Entry(it.url, it.lang, it.name, "stream") },
                )
            }
        }

        onDispose {
            val dur = suspendRunCatching { player.duration }.getOrDefault(0L)
            val pos = suspendRunCatching { player.currentPosition }.getOrDefault(0L)
            val spd = suspendRunCatching { player.playbackParameters.speed }.getOrDefault(1f)
            handler.removeCallbacksAndMessages(null)
            player.removeListener(listener)
            // Whatever the last tune left, the window must not hold the screen awake once no player runs.
            (context as? Activity)?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            player.removeAnalyticsListener(stats)
            stats.logSummary()
            player.clearVideoFrameMetadataListener(frameListener)
            session.release()
            player.release()
            pause?.drop()

            scrobbleFor(refId, title, pos, dur)?.let { s ->
                val markFailed = resources.getString(R.string.detail_mark_failed)
                AppScope.io.launch {
                    suspendRunCatching {
                        when (s) {
                            is Scrobble.Episode -> TraktAuth.scrobbleEpisode(s.show, s.season, s.episode)
                            is Scrobble.Movie -> TraktAuth.scrobbleMovie(s.title, null)
                        }
                    }.onFailure { TransientStatus.show(markFailed) }
                }
            }
            savePlaybackProgress(refId, title, streamUrl, pos, dur, spd)
            stremioVideoRef(refId)?.let { (type, vid) ->
                AddonLibrary.playerEvent(type, vid, "stop", pos.coerceAtLeast(0L), dur.coerceAtLeast(0L))
            }
            nextEp
                ?.takeIf {
                    WatchNextPublisher.isComplete(pos, dur)
                }?.let { AppPreferences.watchHistory.queueUpNext(it.refId, it.title, it.url, fromRef = refId) }
        }
    }

    ReportNowPlaying(player, title, if (refId.startsWith("live:")) stringResource(R.string.player_live) else null)
    ChapterProgress(player, refId, fileChapters)

    LaunchedEffect(streamUrl) {
        var scans = 0
        while (true) {
            val tickNow = SystemClock.elapsedRealtime()
            when (passOut.check(tickNow, player.playWhenReady && player.playbackState == Player.STATE_READY)) {
                ViewerPresenceGuard.State.ASK -> {
                    if (passOutLeft == null) player.pause()
                    passOutLeft = passOut.secondsLeft(tickNow)
                }

                ViewerPresenceGuard.State.STOP -> {
                    passOutLeft = null
                    onClosed()
                }

                ViewerPresenceGuard.State.OK -> {
                    passOutLeft = null
                }
            }
            val pos = suspendRunCatching { player.currentPosition }.getOrDefault(0L)
            if (fileChapters.isEmpty() && scans < 40 && player.duration > 0) {
                scans++
                val found = chaptersOf(player)
                if (found.isNotEmpty()) fileChapters = found
                skipSegments = ChapterSkip.segments(found, player.duration)
            }
            activeSkip = ChapterSkip.active(ChapterSkip.merge(skipSegments, communitySkips), pos)
            endReached =
                atEndOfTitle(
                    positionMs = pos,
                    durationMs = player.duration,
                    inCredits = activeSkip?.kind == ChapterSkip.Kind.CREDITS,
                    ended = ended,
                )
            upNextCountdownMs =
                if (nextEp != null && !upNextCancelled && AppPreferences.playback.upNextMode == "early" &&
                    player.playbackState == Player.STATE_READY
                ) {
                    val dur = suspendRunCatching { player.duration }.getOrDefault(0L)
                    val remaining = dur - pos
                    if (dur > 0 && remaining in 1..UP_NEXT_EARLY_MS) remaining else null
                } else {
                    null
                }
            delay(250L)
        }
    }

    val liveId = remember(refId) { if (refId.startsWith("live:")) refId.removePrefix("live:").toLongOrNull() else null }
    val liveStream =
        remember(liveId) {
            liveId?.let { id ->
                LiveChannels.cached().firstOrNull { it.streamId == id }
            }
        }
    // The switch looks again on each poll, and only over bare video, so it never cuts under a press.
    LaunchedEffect(sports.games) {
        if (liveId == null || !sports.autoSwitch) return@LaunchedEffect
        if (liveOverlay != null || zapTo != null || typedNumber.isNotEmpty() ||
            memory.deck.value != PlayerControlState.HIDDEN
        ) {
            return@LaunchedEffect
        }
        sports.cut(liveId)?.let(::tuneChannel)
    }
    // A cut names the game it landed on for a moment, with the score bar off too.
    var namingCut by remember { mutableStateOf(liveId != null && System.currentTimeMillis() - sports.cutAtMs < CUT_NAMING_MS) }
    LaunchedEffect(Unit) {
        if (!namingCut) return@LaunchedEffect
        delay(CUT_NAMING_MS)
        namingCut = false
    }
    val gameOnScreen = remember(sports.games, liveId) { liveId?.let { sports.zone.onChannel(sports.games, it) } }
    val redZone by produceState<XtreamClient.LiveStream?>(null, isLive) {
        if (!isLive) return@produceState
        val client = ProviderSession.current ?: return@produceState
        val all = suspendRunCatching { LiveChannels.all(client) }.getOrNull() ?: return@produceState
        value =
            withContext(
                Dispatchers.Default,
            ) { LeagueChannels.find(all).firstOrNull { it.channel == LeagueChannels.Channel.RED_ZONE }?.stream }
    }
    // Zapping and the channel list read the provider's list; a player opened from outside Live TV warms it.
    LaunchedEffect(liveId != null) {
        if (liveId == null) return@LaunchedEffect
        val client = ProviderSession.current ?: return@LaunchedEffect
        suspendRunCatching {
            LiveChannels.all(client)
        }
    }
    var guideSlots by remember(liveId) { mutableStateOf(emptyList<GuideModel.Slot>()) }
    LaunchedEffect(liveId) {
        val id = liveId ?: return@LaunchedEffect
        val client = ProviderSession.current ?: return@LaunchedEffect
        suspendRunCatching { GuideData.load(context, client, id) }
        guideSlots =
            GuideData.slots[id]
                .orEmpty()
    }
    // What is on air changes by the clock, not only when the channel does.
    val guideMinute by produceState(0L, liveId) {
        while (liveId != null) {
            value = System.currentTimeMillis() / 60_000L
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    val packBadges = if (isLive) emptyList() else rememberPlayerPackBadges(player, tune.details)
    val meta =
        remember(streamUrl, title, refId, guideSlots, liveStream, nextEp, guideMinute, online, introCert, packBadges) {
            val now = System.currentTimeMillis()
            val current =
                guideSlots.firstOrNull {
                    GuideModel.phase(it, now) ==
                        GuideModel.Phase.LIVE
                }
            val upcoming = guideSlots.filter { it.startMs > now }.take(3)
            val next = upcoming.firstOrNull()
            PlayerMeta(
                title = if (refId.startsWith("live:")) title else online?.name ?: parsedTitle.name,
                subtitle =
                    if (refId.startsWith("live:")) {
                        resources.getString(R.string.player_live)
                    } else if (refId.startsWith("recording:")) {
                        resources.getString(R.string.player_recording)
                    } else {
                        parsedTitle.episodeLine(online?.episodeTitle).orEmpty()
                    },
                isLive = refId.startsWith("live:"),
                refId = refId,
                nextTitle = next?.title.orEmpty(),
                nextEpisodeLabel = nextEp?.title?.let { MediaTitle.parse(it).episodeLine() ?: it }.orEmpty(),
                nextRefId = nextEp?.refId.orEmpty(),
                streamUrl = if (refId.startsWith("live:")) streamUrl else "",
                channelName = GuideModel.displayName(liveStream?.name ?: title),
                logoUrl = liveStream?.icon,
                channelNumber =
                    liveStream?.let {
                        channelNumberOf(
                            LiveChannels.cached(),
                            it,
                        )
                    } ?: 0,
                nowTitle = current?.title.orEmpty(),
                nowSlot = current,
                nextStartMs = next?.startMs ?: 0L,
                queueTitles = upcoming.map { it.title }.filter { it.isNotBlank() },
                logoArtUrl = online?.logo,
                facts =
                    if (refId.startsWith("live:")) {
                        ""
                    } else {
                        listOfNotNull(
                            online?.year ?: parsedTitle.year,
                            online?.runtime,
                            online?.genres?.joinToString(", ")?.takeIf { it.isNotBlank() },
                        ).joinToString(" \u00b7 ")
                    },
                cert = introCert,
                badges = packBadges,
            )
        }

    val geometry = rememberVideoGeometry(refId)

    LaunchedEffect(player) {
        snapshotFlow { SleepTimerState.mediaStopAtMs }.collectLatest { at ->
            if (at > 0) {
                delay((at - System.currentTimeMillis()).coerceAtLeast(0))
                if (SleepTimerState.mediaStopAtMs == at) {
                    player.pause()
                    SleepTimerState.clearMedia()
                }
            }
        }
    }

    // Only over bare video, and never in place of a next episode, a question or an error.
    fun endShelfUp() =
        endReached && !endDismissed && endPicks.isNotEmpty() && nextEp == null && playbackError == null &&
            passOutLeft == null &&
            (memory.deck.value == PlayerControlState.HIDDEN || memory.deck.value == PlayerControlState.PEEK)

    // The card's own rule reads the remote, so the remote is named before it is built.
    lateinit var remote: PlayerRemote
    remote =
        rememberPlayerRemote(
            player = player,
            live = { isLive },
            deck = memory.deck,
            onClose = onClosed,
        ) {
            intercept = { key ->
                // "Are you still watching?" owns the screen: any key but Back keeps playing.
                val wasAsking = passOut.asking
                passOut.input(SystemClock.elapsedRealtime())
                if (wasAsking && key != Key.Back) {
                    passOutLeft = null
                    player.play()
                    // An episode that ended behind the question starts now that someone answered it.
                    heldNext?.let { next ->
                        heldNext = null
                        playNext(next)
                    }
                    true
                } else {
                    false
                }
            }
            onNext = if (isLive) ({ zap(1) }) else ({ nextEp?.let(::playNext) })
            onPrevious = if (isLive) ({ zap(-1) }) else null
            // A lone 0 goes back to the last channel, as on a TV remote; other digits build a channel number.
            onDigit =
                if (isLive) {
                    (
                        { digit ->
                            if (digit == 0 && !numberEntry.active) {
                                goToLastChannel()
                            } else {
                                numberEntry.press(digit)
                                typedNumber = numberEntry.text
                                true
                            }
                        }
                    )
                } else {
                    null
                }
            onLast = if (isLive) ({ goToLastChannel() }) else null
            if (isLive) {
                liveWindow = timeshift
                onChannels = {
                    liveOverlay = LiveOverlay.CHANNELS
                    true
                }
                onGuide = {
                    liveOverlay = LiveOverlay.GUIDE
                    true
                }
            }
            sheetUp = { liveOverlay != null || endShelfUp() }
            // OK jumps past an intro or recap that is on; otherwise it shows the deck.
            onOk = {
                activeSkip?.let {
                    player.seekTo(it.endMs)
                    true
                } ?: false
            }
            upNextVisible =
                {
                    upNextCountdownMs != null && nextEp != null && remote.seekTarget == null &&
                        memory.deck.value == PlayerControlState.HIDDEN &&
                        playbackError == null
                }
            onCancelUpNext = { upNextCancelled = true }
            errorUp = { playbackError != null }
            seekThumb = { thumbFrame }
        }

    LaunchedEffect(
        remote.seekTarget?.let {
            SeekThumbnails.bucket(it)
        },
    ) {
        val target = remote.seekTarget
        if (thumbs == null || target == null) {
            thumbFrame = null
            return@LaunchedEffect
        }
        delay(150L)
        thumbs.frameAt(target)?.let { thumbFrame = it }
    }
    // A skip prompt matters more than the opening deck, which would sit over it.
    LaunchedEffect(activeSkip != null) {
        if (activeSkip != null && memory.deck.value == PlayerControlState.PEEK) memory.deck.value = PlayerControlState.HIDDEN
    }
    val endUp = endShelfUp() && remote.seekTarget == null
    // The shelf takes the opening deck's place, and does not wait for an answer forever.
    LaunchedEffect(endUp) {
        if (endUp && memory.deck.value == PlayerControlState.PEEK) memory.deck.value = PlayerControlState.HIDDEN
    }
    LaunchedEffect(endUp && ended) {
        if (endUp && ended) {
            delay(END_SHELF_TIMEOUT_MS)
            onClosed()
        }
    }
    // On screen only over bare video: not while a seek is pending, the deck is up, or playback has failed.
    val cardUp =
        upNextCountdownMs != null && nextEp != null &&
            remote.seekTarget == null && remote.deck.value == PlayerControlState.HIDDEN && playbackError == null

    fun retryPlayback() {
        if (!sessionConflict) {
            playbackError = null
            playbackDetail = null
            relaunch.get().invoke()
            player.playWhenReady = true
            return
        }
        // The provider will keep refusing while the recording holds the connection, so that stops first.
        RecordingService.stopCapture(context)
        sessionConflict = false
        scope.launch {
            delay(2_000L)
            playbackError = null
            playbackDetail = null
            relaunch.get().invoke()
            player.playWhenReady = true
        }
    }

    PlayerFloor(
        source = remember(videoViews) { { videoViews.firstOrNull()?.videoSurfaceView as? SurfaceView } },
        lit = memory.deck.value != PlayerControlState.HIDDEN || liveOverlay != null,
        modifier = Modifier.fillMaxSize().background(PlayerChrome.floor).playerSurface(remote),
    ) {
        PlayerVideoView(player, geometry, Modifier.fillMaxSize()) { view ->
            videoViews.clear()
            videoViews.add(view)
        }

        PlayerOverlay(
            player = player,
            meta = meta,
            remote = remote,
            onPlayNext = nextEp?.let { ne -> { playNext(ne) } },
            geometry = geometry,
            onAudioChainChange = {
                // Renderers are fixed when a player is built, so the player is swapped for one with the new chain.
                onRebuild(PlayerHandover(player.currentPosition, player.playWhenReady))
            },
            onOpenPictureInPicture = onOpenPictureInPicture,
            onOpenSidePanel =
                if (isLive) {
                    {
                        memory.deck.value = PlayerControlState.HIDDEN
                        liveOverlay = LiveOverlay.CHANNELS
                    }
                } else {
                    null
                },
            onOpenGuide =
                if (isLive) {
                    {
                        memory.deck.value = PlayerControlState.HIDDEN
                        liveOverlay = LiveOverlay.GUIDE
                    }
                } else {
                    null
                },
            hostPanels =
                if (isLive) {
                    buildList {
                        add(
                            PlayerHostPanel(PlayerHostPanelKind.GAMES, open = false) {
                                memory.deck.value = PlayerControlState.HIDDEN
                                liveOverlay = LiveOverlay.GAMES
                            },
                        )
                        // Lit while it plays, when the same press goes back to the channel it was opened from.
                        redZone?.let { channel ->
                            val playing = channel.streamId == liveId
                            add(
                                PlayerHostPanel(PlayerHostPanelKind.RED_ZONE, open = playing) {
                                    if (playing) goToLastChannel() else tuneChannel(channel)
                                },
                            )
                        }
                    }
                } else {
                    emptyList()
                },
            sleepTimer = true,
            chapters = fileChapters,
            chapterFrame = thumbs?.let { it::frameAt },
            timing = timing,
            onlineSubtitles = onlineSubtitles,
        )

        if (isLive) {
            val closeLive = {
                liveOverlay = null
                remote.focusSurface()
            }
            val tuneLive: (XtreamClient.LiveStream) -> Unit = { s ->
                liveOverlay = null
                if (s.streamId == liveId) remote.focusSurface() else tuneChannel(s)
            }
            // The panel slides in from the edge it lives on; the guide opens as a zoom out of the picture.
            AnimatedContent(
                targetState = liveOverlay,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = { liveOverlayTransition(targetState) },
                label = "liveOverlay",
            ) { overlay ->
                when (overlay) {
                    LiveOverlay.CHANNELS -> {
                        LiveChannelPanel(
                            playingId = liveId,
                            sports = sports,
                            onTune = tuneLive,
                            onGuide = { liveOverlay = LiveOverlay.GUIDE },
                            onDismiss = closeLive,
                        )
                    }

                    LiveOverlay.GAMES -> {
                        LiveChannelPanel(
                            playingId = liveId,
                            sports = sports,
                            onTune = tuneLive,
                            onGuide = { liveOverlay = LiveOverlay.GUIDE },
                            onDismiss = closeLive,
                            opensOn = GAMES_PICK,
                        )
                    }

                    LiveOverlay.GUIDE -> {
                        LiveGuideOverlay(playingId = liveId, onTune = tuneLive, onDismiss = closeLive)
                    }

                    null -> {
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
        }

        val slate =
            zapTo?.let { target ->
                val stream =
                    target.refId
                        .removePrefix(
                            "live:",
                        ).toLongOrNull()
                        ?.let {
                            LiveChannels.byId(it)
                        }
                val number =
                    stream?.let {
                        channelNumberOf(
                            LiveChannels.cached(),
                            it,
                        )
                    } ?: 0
                // What the viewer is landing on, before the stream has loaded.
                val at = System.currentTimeMillis()
                val slots = stream?.let { GuideData.slots[it.streamId] }.orEmpty()
                // A live fixture on the channel is what tells an overrun from an ordinary handover: the guide's
                // end time is wrong for exactly those programmes, and nothing else in the EPG can say so.
                val overrunning =
                    stream?.streamId?.let { id -> sports.zone.onChannel(sports.games, id) } != null
                val onNow =
                    slots.firstOrNull {
                        GuideModel.phase(it, at, overrunning) == GuideModel.Phase.LIVE
                    }
                SlateContent(
                    number = number.takeIf { it > 0 }?.toString(),
                    name = GuideModel.displayName(target.title),
                    stream = stream,
                    slot = onNow,
                    upcoming = upcomingAfter(slots, onNow, at),
                    overrunning = overrunning,
                )
            } ?: if (typedNumber.isNotEmpty() || numberNotice != null) {
                SlateContent(
                    number = typedNumber.ifEmpty { null },
                    name =
                        if (typedNumber.isNotEmpty()) {
                            typedNumber
                                .toIntOrNull()
                                ?.let {
                                    channelSlotByNumber(
                                        it,
                                    )
                                }?.title
                        } else {
                            numberNotice
                        },
                    entering = typedNumber.isNotEmpty(),
                )
            } else {
                null
            }
        // The slate keeps its last words while it leaves, so it slides out whole rather than emptying first.
        val lastSlate = remember { mutableStateOf<SlateContent?>(null) }
        if (slate != null) lastSlate.value = slate
        // A lower third over a clean picture; with the deck up it moves to the top corner, clear of the controls.
        val lowerThird = remote.deck.value == PlayerControlState.HIDDEN
        AnimatedVisibility(
            visible = slate != null,
            modifier =
                Modifier
                    .align(if (lowerThird) Alignment.BottomCenter else Alignment.TopEnd),
            enter = fadeIn(ThemeSpec.Motion.tweenSlow()) + slideInVertically(ThemeSpec.Motion.tweenSlow()) { it / 4 },
            exit = fadeOut(ThemeSpec.Motion.tweenMid()) + slideOutVertically(ThemeSpec.Motion.tweenMid()) { it / 8 },
            label = "channelSlate",
        ) {
            lastSlate.value?.let { ChannelSlate(it, lowerThird) }
        }

        // The game on screen, top left over bare video only; like the slate it keeps its last score while it leaves.
        val barGame = gameOnScreen?.takeIf { (sports.scoreBar || namingCut) && lowerThird && liveOverlay == null && slate == null }
        val lastBarGame = remember { mutableStateOf<LiveGames.Game?>(null) }
        if (barGame != null) lastBarGame.value = barGame
        AnimatedVisibility(
            visible = barGame != null,
            modifier = Modifier.align(Alignment.TopStart).padding(top = ThemeSpec.Safe.vertical, start = ThemeSpec.Safe.horizontal),
            enter = fadeIn(ThemeSpec.Motion.tweenMid()),
            exit = fadeOut(ThemeSpec.Motion.tweenFast()),
            label = "scoreBar",
        ) {
            lastBarGame.value?.let { LiveScoreBar(it, rememberNow()) }
        }

        passOutLeft?.let { left ->
            Box(Modifier.fillMaxSize().background(ThemeSemantics.scrimModal), contentAlignment = Alignment.Center) {
                Column(
                    Modifier
                        .widthIn(max = 560.dp)
                        .playerPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                        .padding(ThemeSpec.Space.xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PlayerGlyphIcon(PlayerGlyph.HISTORY, ThemeSemantics.accentBright, 26.dp)
                    Spacer(Modifier.height(ThemeSpec.Space.md))
                    Text(
                        stringResource(R.string.player_are_you_still_watching),
                        fontSize = ThemeSpec.Type.titleL,
                        fontWeight = FontWeight.Bold,
                        fontFamily = ThemeSpec.Font.broadcast,
                        color = PlayerChrome.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(ThemeSpec.Space.sm))
                    Text(
                        stringResource(R.string.player_press_any_button_to_keep_playing, left),
                        fontSize = ThemeSpec.Type.meta,
                        color = PlayerChrome.inkMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        if (cardUp) {
            upNextCountdownMs?.let { remaining ->
                val ne = nextEp ?: return@let
                val nextOnline by produceState<OnlineTitleInfo?>(null, ne.refId) {
                    value =
                        suspendRunCatching {
                            OnlineTitleInfoLoader.load(ne.refId)
                        }.getOrNull()
                }
                UpNextCard(
                    title = nextOnline?.episodeTitle ?: MediaTitle.parse(ne.title).let { it.episodeLine() ?: it.name },
                    thumbUrl = nextOnline?.episodeThumb,
                    overview = nextOnline?.episodeOverview,
                    secondsLeft = (remaining / 1000 + 1).toInt(),
                    countdownSeconds = (UP_NEXT_EARLY_MS / 1000).toInt(),
                    onPlayNow = { playNext(ne) },
                    onCancel = {
                        remote.focusSurface()
                        upNextCancelled = true
                    },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(ThemeSpec.Space.xl).deckRise(0),
                )
            }
        }

        // OK belongs to the Up Next card, the still-watching question and the error card while one is up.
        val skipShown =
            remote.seekTarget == null && remote.deck.value == PlayerControlState.HIDDEN &&
                !cardUp && !endUp && passOutLeft == null && playbackError == null
        val skip = activeSkip?.takeIf { skipShown }
        // The pill keeps its label while it leaves.
        val lastSkip = remember { mutableStateOf(skip) }
        if (skip != null) lastSkip.value = skip
        AnimatedVisibility(
            visible = skip != null,
            modifier = Modifier.align(Alignment.BottomEnd).padding(ThemeSpec.Space.xl),
            enter = fadeIn(ThemeSpec.Motion.tweenSlow()) + slideInVertically(ThemeSpec.Motion.tweenSlow()) { it / 4 },
            exit = fadeOut(ThemeSpec.Motion.tweenMid()),
            label = "skipPill",
        ) {
            lastSkip.value?.let { seg ->
                Row(
                    Modifier
                        .playerPane(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                        .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
                ) {
                    PlayerGlyphIcon(PlayerGlyph.PLAY, ThemeSemantics.accentBright, 18.dp)
                    Text(
                        seg.kind.label,
                        fontSize = ThemeSpec.Type.meta,
                        fontWeight = FontWeight.SemiBold,
                        color = PlayerChrome.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "OK",
                        fontSize = ThemeSpec.Type.micro,
                        color = PlayerChrome.inkDim,
                        fontFamily = ThemeSpec.Font.mono,
                        maxLines = 1,
                    )
                }
            }
        }

        // Entrance only: an exit would keep the shelf's focus and Back handler alive after it is dismissed.
        if (endUp) {
            EndShelf(
                picks = endPicks,
                onPick = onOpenTitle,
                // Put away during the credits, they play on; after the end there is nothing left to watch.
                onDismiss = { if (ended) onClosed() else endDismissed = true },
                onGone = { remote.focusSurface() },
                modifier = Modifier.align(Alignment.BottomStart).deckRise(0),
            )
        }

        playbackError?.let { errText ->
            PlayerErrorCard(
                message = errText,
                detail = playbackDetail,
                onRetry = {
                    remote.focusSurface()
                    retryPlayback()
                },
                onClose = onClosed,
                retryLabel =
                    if (sessionConflict) {
                        stringResource(
                            R.string.player_stop_recording_and_play,
                        )
                    } else {
                        stringResource(R.string.catalog_retry)
                    },
            )
        }
    }
}

private fun savePlaybackProgress(
    refId: String,
    title: String,
    url: String,
    pos: Long,
    dur: Long,
    speed: Float,
) {
    if (refId.startsWith("live:") || refId.isBlank()) return
    // An open that never played says nothing about where this title stands; writing 0/0 here would wipe the
    // position the viewer had, and the Continue watching card with it.
    if (pos <= 0 && dur <= 0) return
    AppPreferences.watchHistory.notePlayback(
        ref = refId,
        title = title,
        url = url,
        poster = "",
        positionMs = pos,
        durationMs =
            if (dur >
                0
            ) {
                dur
            } else {
                0L
            },
    )
    if (dur > 0 && WatchNextPublisher.isComplete(pos, dur)) {
        // Finished: one rule for the rails and the resume mark, so a title cannot sit at the credits forever.
        AppPreferences.playback.setTitleResumeMs(refId, 0)
    } else if (pos > 5_000 && dur > 0) {
        AppPreferences.playback.setTitleResumeMs(refId, pos)
    }
    AppPreferences.playback.setTitleSpeed(refId, speed)
}

/** Tracks chapter completion and persists partial watch time without writing on every tick. */
@Composable
private fun ChapterProgress(
    player: Player,
    refId: String,
    chapters: List<ChapterSkip.Chapter>,
) {
    val context = LocalContext.current

    LaunchedEffect(player, refId, chapters) {
        if (chapters.isEmpty()) return@LaunchedEffect
        val duration = suspendRunCatching { player.duration }.getOrDefault(0L)
        if (duration <= 0L) return@LaunchedEffect
        val tracker = ChapterTracker(chapters, duration)
        val session =
            withContext(Dispatchers.IO) {
                ChapterScrobbleStore.beginSession(context, refId, duration, chapters.size)
            }
        session.chapters.forEach { (index, state) -> tracker.restoreCredit(index, state.partialMs) }

        var lastIndex = tracker.indexAt(suspendRunCatching { player.currentPosition }.getOrDefault(0L))
        var lastPosition = suspendRunCatching { player.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
        var pendingMs = 0L
        try {
            while (true) {
                val position = suspendRunCatching { player.currentPosition }.getOrDefault(lastPosition).coerceAtLeast(0L)
                val playing = suspendRunCatching { player.playWhenReady && player.playbackState == Player.STATE_READY }.getOrDefault(false)
                val delta = if (playing && position >= lastPosition && position - lastPosition <= 5_000L) position - lastPosition else 0L
                val completed = tracker.onTick(position, playing, delta)
                val index = tracker.indexAt(position)
                if (index != lastIndex) {
                    if (lastIndex >= 0 && pendingMs > 0) {
                        withContext(Dispatchers.IO) { ChapterScrobbleStore.accumulate(context, refId, lastIndex, pendingMs) }
                    }
                    pendingMs = 0L
                    lastIndex = index
                }
                if (completed != null) {
                    pendingMs = 0L
                    withContext(Dispatchers.IO) { ChapterScrobbleStore.complete(context, refId, completed) }
                } else if (index >= 0) {
                    pendingMs += delta
                }
                lastPosition = position
                // Paused, a chapter is still crossed by a seek; a slower tick covers that without waking the main thread four times a second all night.
                delay(if (playing) 250L else 1_000L)
            }
        } finally {
            if (lastIndex >= 0 && pendingMs > 0) {
                withContext(NonCancellable + Dispatchers.IO) {
                    ChapterScrobbleStore.accumulate(context, refId, lastIndex, pendingMs)
                }
            }
        }
    }
}

/** Chapters the file's tracks carry, in file order. */
@androidx.annotation.OptIn(UnstableApi::class)
private fun chaptersOf(player: Player): List<ChapterSkip.Chapter> {
    for (group in player.currentTracks.groups) {
        for (i in 0 until group.length) {
            val meta = group.getTrackFormat(i).metadata ?: continue
            for (e in 0 until meta.length()) {
                val entry = meta[e] as? ChaptersMetadata ?: continue
                return entry.chapters.map {
                    ChapterSkip.Chapter(
                        it.startUs / 1000,
                        it.names.firstOrNull()?.text,
                    )
                }
            }
        }
    }
    return emptyList()
}

/** What the channel slate says: a zap target or the digits being typed. */
private data class SlateContent(
    val number: String?,
    val name: String?,
    /** The viewer is still typing digits: the number carries a caret and the accent. */
    val entering: Boolean = false,
    val stream: XtreamClient.LiveStream? = null,
    val slot: GuideModel.Slot? = null,
    val upcoming: List<GuideModel.Slot> = emptyList(),
    /** A live fixture is on the channel, so [slot] running past its end is still on air. */
    val overrunning: Boolean = false,
)

/**
 * How the live overlays come and go: the channel panel slides in from its own edge, the guide settles out
 * of a slight zoom as if pulled from the picture, and either leaves with a quick fade.
 */
private fun liveOverlayTransition(target: LiveOverlay?): ContentTransform {
    val enter =
        when (target) {
            LiveOverlay.CHANNELS, LiveOverlay.GAMES -> {
                fadeIn(ThemeSpec.Motion.tweenSlow()) +
                    slideInHorizontally(ThemeSpec.Motion.tweenSlow()) { -it / 10 }
            }

            LiveOverlay.GUIDE -> {
                fadeIn(ThemeSpec.Motion.tweenSlow()) + scaleIn(ThemeSpec.Motion.tweenSlow(), initialScale = 1.06f)
            }

            null -> {
                EnterTransition.None
            }
        }
    // Both overlays fill the screen, so there is no size to animate between them.
    return ContentTransform(enter, fadeOut(ThemeSpec.Motion.tweenFast()), sizeTransform = null)
}

/**
 * The channel slate for a zap or a typed number: the channel number set large beside its logo, then the
 * same stage the guide uses. Over a clean picture it is a lower third running into the foot of the screen;
 * with the deck up ([lowerThird] false) it folds to a card in the top corner, clear of the controls.
 * A new number rolls up into place, the way a mechanical counter turns.
 */
@Composable
private fun ChannelSlate(
    content: SlateContent,
    lowerThird: Boolean,
) {
    val (number, name, entering, stream, slot, upcoming, overrunning) = content
    val now = remember(content.stream, slot) { System.currentTimeMillis() }
    val frame =
        if (lowerThird) {
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.45f to PlayerChrome.floor.copy(alpha = 0.72f),
                        1f to PlayerChrome.floor.copy(alpha = 0.94f),
                    ),
                ).padding(
                    start = ThemeSpec.Safe.horizontal,
                    end = ThemeSpec.Safe.horizontal,
                    top = LowerThirdTop,
                    bottom = ThemeSpec.Safe.vertical,
                )
        } else {
            Modifier
                .padding(horizontal = ThemeSpec.Safe.horizontal, vertical = ThemeSpec.Safe.vertical)
                .widthIn(min = 280.dp, max = 520.dp)
                .playerPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                .padding(horizontal = ThemeSpec.Space.xl, vertical = ThemeSpec.Space.lg)
        }
    Row(
        frame,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xl),
    ) {
        stream?.let {
            ChannelLogo(it, if (lowerThird) 80.dp else 56.dp)
        }
        if (number != null) {
            AnimatedContent(
                targetState = number,
                transitionSpec = {
                    (slideInVertically(ThemeSpec.Motion.tweenMid()) { it / 2 } + fadeIn(ThemeSpec.Motion.tweenMid())) togetherWith
                        (slideOutVertically(ThemeSpec.Motion.tweenFast()) { -it / 2 } + fadeOut(ThemeSpec.Motion.tweenFast())) using
                        SizeTransform(clip = true)
                },
                label = "slateNumber",
            ) { shown ->
                Text(
                    if (entering) "$shown▍" else shown,
                    fontSize = ThemeSpec.Type.display * 1.5f,
                    fontWeight = FontWeight.Bold,
                    color = if (entering) ThemeSemantics.accentBright else PlayerChrome.ink,
                    style = PlayerTabular,
                    maxLines = 1,
                )
            }
        }
        if (name != null) {
            StageCopy(
                title = slot?.title ?: name,
                slot = slot,
                now = now,
                inks = StageInks.picture,
                modifier = Modifier.weight(1f, fill = lowerThird),
                caption = name.takeIf { slot != null },
                channelName = stream?.name,
                live = overrunning,
            )
        }
        if (lowerThird) UpNext(upcoming, StageInks.picture, Modifier.width(230.dp))
    }
}
