package com.carteltv.tv.ui.youtube

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.youtube.YouTubeAccount
import com.carteltv.tv.data.youtube.YouTubeApiClient
import com.carteltv.tv.data.youtube.YouTubeCatalog
import com.carteltv.tv.data.youtube.YouTubeFeedFilter
import com.carteltv.tv.data.youtube.YouTubeLibrary
import com.carteltv.tv.data.youtube.YouTubeRating
import com.carteltv.tv.data.youtube.YouTubeSession
import com.carteltv.tv.data.youtube.YouTubeShort
import com.carteltv.tv.data.youtube.YouTubeSubscriptions
import com.carteltv.tv.data.youtube.YouTubeVideo
import com.carteltv.tv.data.youtube.YouTubeWatchPage
import com.carteltv.tv.nav.AppSection
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.FocusMemoryStore
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.nav.HideBarWhile
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.player.BufferingIndicator
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.voice.SearchPrefill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * CARTEL · YOUTUBE, laid out like the other catalog pages: the top bar (whose YouTube title drops the sections)
 * over the shared deck stage.
 *
 * Innertube spoken directly (see [YouTubeCatalog] for the pages and [YouTubeApiClient] for the player's ladder), our
 * ExoPlayer with A/V-merged adaptive tracks, SponsorBlock swept by our own player clock. Zero YouTube web UI; zero ad
 * structures ever requested.
 */

internal val YouTubeBg: Color get() = ThemeSemantics.stage

internal val YouTubeDim: Color get() = ThemeSemantics.textSecondary

// cartel materials riding inside the mirror
internal val YouTubeBrass: Color get() = ThemeSemantics.accent

internal const val UP_NEXT_MS = 12_000L

/** Seconds a refused video's reason stays up before the queue moves on by itself. */
internal const val BLOCKED_HOLD_SECONDS = 6

/** The recovering notice rests just above the deck's bottom-padding line (Space.xl, 32dp). */
internal val RecoverNoticeInsetBottom = 34.dp

private const val TAG = "CartelTube"

/** DeArrow's crowd-sourced title only replaces YouTube's when it answers this fast; playback never waits on it. */
private const val DEARROW_WAIT_MS = 1_500L

@Composable
fun YouTubeScreen() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val stack = rememberYouTubeViewStack()
    val browse = remember { YouTubeBrowseState(scope) }
    // The video whose streams are being fetched; its frame holds the screen until the player takes over.
    var opening by remember { mutableStateOf<YouTubeVideo?>(null) }
    // A video YouTube refused, and why: the sheet stands in for a player that would only show a black box.
    var blocked by remember { mutableStateOf<BlockedVideo?>(null) }
    var blockedIn by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf<YouTubeVideo?>(null) }
    var playingStreams by remember { mutableStateOf<YouTubeApiClient.YouTubeStreams?>(null) }
    var watch by remember { mutableStateOf<YouTubeWatchPage?>(null) }
    var queue by remember { mutableStateOf<List<YouTubeVideo>>(emptyList()) }
    var shorts by remember { mutableStateOf<List<YouTubeShort>?>(null) }
    var restoreVideoId by rememberSaveable { mutableStateOf<String?>(null) }
    var restoreQueueIds by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var libTick by remember { mutableIntStateOf(0) }
    var playRequest by remember { mutableIntStateOf(0) }
    var menuFor by remember { mutableStateOf<YouTubeVideo?>(null) }
    var signInOpen by remember { mutableStateOf(false) }
    var subSeenMs by remember { mutableLongStateOf(AppPreferences.youtubeMods.youTubeSubSeenMs) }

    val subFeed = browse.subFeed.items
    val unseenSubCount = remember(subFeed, subSeenMs) { subFeed.count { it.publishedMs > subSeenMs && it.publishedMs > 0L } }
    LaunchedEffect(stack.top, subFeed) {
        if (stack.top != YouTubeView.Subscriptions) return@LaunchedEffect
        val newest = subFeed.maxOfOrNull { it.publishedMs } ?: 0L
        if (newest > subSeenMs) {
            AppPreferences.youtubeMods.youTubeSubSeenMs = newest
            subSeenMs = newest
        }
    }

    // Fullscreen immersion while a video or a Short plays: keep the screen on and hide the system bars so the player
    // owns the whole display.
    val watching = playing != null || shorts != null
    DisposableEffect(watching) {
        val window = (context as? Activity)?.window
        if (watching && window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            WindowInsetsControllerCompat(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (watching && window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { YouTubeApiClient.preWarmPipePipe() } }
    LaunchedEffect(Unit) { browse.showSubs() }
    LaunchedEffect(stack.top) { browse.show(stack.top) }

    // A spoken query fills the search page's own field only while the viewer is looking at that page. With a
    // player, a Short, a watch page or a sub-page open, voice search belongs on the main Search page.
    val searchVisible = stack.top == YouTubeView.Search && playing == null && opening == null && shorts == null && watch == null
    LaunchedEffect(searchVisible) { SearchPrefill.destination = if (searchVisible) AppSection.YOUTUBE else null }
    DisposableEffect(Unit) {
        onDispose { if (SearchPrefill.destination == AppSection.YOUTUBE) SearchPrefill.destination = null }
    }

    fun play(
        v: YouTubeVideo,
        list: List<YouTubeVideo>,
    ) {
        opening = v
        blocked = null
        watch = null
        val request = ++playRequest
        queue = list.ifEmpty { listOf(v) }
        restoreVideoId = v.videoId
        restoreQueueIds = queue.map { it.videoId }
        // What plays next and the description come from the watch page, asked alongside the streams.
        scope.launch {
            val page = suspendRunCatching { YouTubeCatalog.watchPage(v.videoId) }.getOrNull()
            if (playRequest == request) watch = page
        }
        scope.launch {
            val resolution = suspendRunCatching { YouTubeApiClient.resolveOrBlocked(v.videoId) }.getOrNull()
            if (playRequest != request) return@launch
            opening = null
            val resolved = (resolution as? YouTubeApiClient.YouTubeResolution.Playable)?.streams
            if (resolved == null || (resolved.videoUrl == null && resolved.muxedUrl == null && resolved.hlsUrl == null)) {
                // YouTube said why it will not play; the sheet says it too, with the way out to the YouTube app.
                blocked =
                    BlockedVideo(
                        video = v,
                        reason =
                            (resolution as? YouTubeApiClient.YouTubeResolution.Blocked)?.reason
                                ?: YouTubeApiClient.YouTubeBlock.NOT_AVAILABLE,
                    )
                playing = null
                playingStreams = null
                return@launch
            }
            playingStreams = resolved.copy(title = v.title)
            playing = v
            YouTubeLibrary.noteWatched(v)
            libTick++
            if (YouTubeSession.signedIn()) {
                launch { if (!YouTubeAccount.markWatched(v.videoId)) android.util.Log.w(TAG, "account history ping failed: ${v.videoId}") }
            }
            launch {
                val de = withTimeoutOrNull(DEARROW_WAIT_MS) { YouTubeApiClient.deArrow(v.videoId) } ?: return@launch
                if (playing?.videoId != v.videoId) return@launch
                playing = v.copy(title = de.first.ifBlank { v.title }, thumb = de.second.ifBlank { v.thumb.orEmpty() }.ifBlank { null })
                playingStreams = playingStreams?.copy(title = de.first.ifBlank { v.title })
            }
        }
    }

    fun closePlayer() {
        playRequest++
        opening = null
        blocked = null
        playing = null
        playingStreams = null
        watch = null
        restoreVideoId = null
        restoreQueueIds = emptyList()
    }

    // The queue plays through; past its end, YouTube's own pick for after this video does, unless the viewer's
    // filters would have hidden it.
    val current = playing
    val queued = current?.let { v -> queue.indexOfFirst { it.videoId == v.videoId }.takeIf { it >= 0 }?.let { queue.getOrNull(it + 1) } }
    val autoplay = remember(watch) { watch?.autoplay?.let { YouTubeFeedFilter.items(listOf(it)).firstOrNull() } }
    val next = queued ?: autoplay

    /** A pick from the player: one from the queue plays on in it, YouTube's next joins it, anything else plays alone. */
    fun playPicked(v: YouTubeVideo) {
        when {
            queue.any { it.videoId == v.videoId } -> play(v, queue)
            v.videoId == autoplay?.videoId -> play(v, queue + v)
            else -> play(v, listOf(v))
        }
    }

    fun playNextOrClose() {
        val n = next
        if (n != null) playPicked(n) else closePlayer()
    }

    /** The queue item after [id]; null when the refused video was the last one. */
    fun followingAfter(id: String): YouTubeVideo? {
        val at = queue.indexOfFirst { it.videoId == id }
        return if (at >= 0) queue.getOrNull(at + 1) else null
    }

    /** Moves past a refused video: the queue's next item, or the browse stage when it was the last one. */
    fun skipBlocked() {
        val refused = blocked?.video ?: return
        val following = followingAfter(refused.videoId)
        if (following != null) play(following, queue) else closePlayer()
    }

    fun toggleSaved(v: YouTubeVideo) {
        YouTubeLibrary.toggleSaved(v)
        libTick++
    }

    fun toggleSub(sub: YouTubeSubscriptions.Sub) {
        val subscribed = YouTubeSubscriptions.toggle(sub)
        libTick++
        browse.showSubs()
        if (!YouTubeSession.signedIn()) return
        scope.launch {
            val done = if (subscribed) YouTubeAccount.subscribe(sub.id) else YouTubeAccount.unsubscribe(sub.id)
            if (!done) TransientStatus.show(resources.getString(R.string.youtube_subscribe_failed))
        }
    }

    fun rate(
        v: YouTubeVideo,
        rating: YouTubeRating,
    ) {
        scope.launch {
            val done = YouTubeAccount.rate(v.videoId, rating)
            val message =
                when {
                    !done -> R.string.youtube_rate_failed
                    rating == YouTubeRating.DISLIKE -> R.string.youtube_disliked_toast
                    else -> R.string.youtube_liked_toast
                }
            TransientStatus.show(resources.getString(message))
        }
    }

    fun notInterested(v: YouTubeVideo) {
        YouTubeLibrary.markNotInterested(v.videoId)
        browse.retidy()
        libTick++
        TransientStatus.show(resources.getString(R.string.youtube_not_interested_toast))
        // The video is gone from this TV either way; the account's recommendations learn it only when signed in.
        val token = v.notInterestedToken ?: return
        if (!YouTubeSession.signedIn()) return
        scope.launch { if (!YouTubeAccount.notInterested(token)) android.util.Log.w(TAG, "account not-interested failed: ${v.videoId}") }
    }

    fun open(view: YouTubeView) {
        stack.push(view)
    }

    fun accountChanged() {
        browse.accountChanged()
        browse.show(stack.top)
    }

    /** The bar's account row: signed out it opens the device sign-in, signed in it signs straight out. */
    fun accountAction() {
        if (YouTubeSession.signedIn()) {
            YouTubeSession.signOut()
            accountChanged()
            TransientStatus.show(resources.getString(R.string.youtube_signed_out))
        } else {
            signInOpen = true
        }
    }

    LaunchedEffect(Unit) {
        val request = YouTubeDeepLink.take()
        if (request != null) {
            val video = YouTubeVideo(request.videoId, request.title, channel = null, duration = null, thumb = null)
            play(video, listOf(video))
            return@LaunchedEffect
        }
        // A video the viewer left by switching sections does not start itself again: the dock press was not a play
        // command. Only a rebuilt process reopens it, and the player resumes from the position it saved on the way out.
        if (!YouTubeResume.consumeAfterRebuild()) return@LaunchedEffect
        val id = restoreVideoId ?: return@LaunchedEffect
        val history = YouTubeLibrary.history()
        val restoredQueue = restoreQueueIds.mapNotNull { videoId -> history.firstOrNull { it.videoId == videoId } }
        val video =
            history.firstOrNull { it.videoId == id }
                ?: YouTubeVideo(id, resources.getString(R.string.youtube_video_placeholder), channel = null, duration = null, thumb = null)
        play(video, restoredQueue.ifEmpty { listOf(video) })
    }

    BackHandler(enabled = playing != null || opening != null || shorts != null || stack.canGoBack) {
        when {
            shorts != null -> shorts = null
            playing != null || opening != null -> closePlayer()
            else -> stack.back()
        }
    }

    val entry = remember { FocusRequester() }
    var pickTick by remember { mutableIntStateOf(0) }
    val picked = YouTubeNav.request
    LaunchedEffect(picked) {
        if (picked == null) return@LaunchedEffect
        YouTubeNav.request = null
        val root = picked.root()
        if (root == null) {
            accountAction()
            return@LaunchedEffect
        }
        // A pick from the bar starts its page afresh and takes the remote down to it.
        stack.reset(root)
        browse.show(root)
        FocusMemoryStore.clear(root.zone)
        pickTick++
    }
    LaunchedEffect(pickTick) { if (pickTick > 0) entry.awaitFocus() }
    SideEffect {
        YouTubeNav.current = stack.top.section
        YouTubeNav.unseenSubs = unseenSubCount
    }

    // A queue keeps walking through refused videos: the sheet says why and for how long, then the next one is asked
    // for. Auto-advance off means the sheet waits for the viewer instead.
    val blockedFollowing = blocked?.let { followingAfter(it.video.videoId) }
    LaunchedEffect(blocked, blockedFollowing) {
        blockedIn = 0
        if (blockedFollowing == null || AppPreferences.playback.upNextMode == "off") return@LaunchedEffect
        var left = BLOCKED_HOLD_SECONDS
        while (left > 0) {
            blockedIn = left
            delay(1_000L)
            left--
        }
        blockedIn = 0
        skipBlocked()
    }

    val actions =
        remember {
            YouTubeActions(
                play = ::play,
                playShorts = { shorts = it },
                open = ::open,
                swap = stack::replaceTop,
                menu = { menuFor = it },
                toggleSaved = ::toggleSaved,
                toggleSub = ::toggleSub,
                reloadSubs = browse::reloadSubs,
                clearHistory = {
                    YouTubeLibrary.clearHistory()
                    libTick++
                },
            )
        }

    val streams = playingStreams
    val shortsRun = shorts
    // While a video opens the remote belongs to it: only Back (which cancels) gets through to the page behind.
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { opening != null && it.key != Key.Back }) {
        when {
            shortsRun != null -> {
                HideBarWhile()
                YouTubeShortsPlayer(shortsRun)
            }

            streams != null && current != null -> {
                // Full-screen playback owns the whole display, bar included.
                HideBarWhile()
                Box(Modifier.fillMaxSize().background(YouTubeBg)) {
                    YouTubeEmbeddedPlayer(
                        video = current,
                        streams = streams,
                        next = next,
                        queue = queue,
                        watch = watch,
                        onClosed = ::closePlayer,
                        onEnded = ::playNextOrClose,
                        onPlayNext = ::playNextOrClose,
                        onPick = ::playPicked,
                    )
                }
            }

            else -> {
                ScreenPage(bleedTop = true, bleedStart = true) {
                    YouTubeStage(
                        view = stack.top,
                        browse = browse,
                        libTick = libTick,
                        entry = entry,
                        resetTick = pickTick,
                        actions = actions,
                    )
                }
            }
        }

        opening?.let { OpeningVideo(it) }

        blocked?.let { YouTubeBlockedSheet(it, onDismiss = { blocked = null }, nextIn = blockedIn) }

        menuFor?.let { v ->
            val signedIn = YouTubeSession.signedIn()
            val channelName = v.channel ?: resources.getString(R.string.youtube_channel)
            YouTubeVideoSheet(
                video = v,
                meta = byline(v),
                saved = remember(v.videoId, libTick) { YouTubeLibrary.isSaved(v.videoId) },
                subscribed = remember(v.channelId, libTick) { YouTubeSubscriptions.isSubscribed(v.channelId) },
                onDismiss = { menuFor = null },
                onPlay = {
                    menuFor = null
                    play(v, listOf(v))
                },
                onToggleSaved = {
                    toggleSaved(v)
                    menuFor = null
                },
                onLike =
                    if (signedIn) {
                        {
                            menuFor = null
                            rate(v, YouTubeRating.LIKE)
                        }
                    } else {
                        null
                    },
                onDislike =
                    if (signedIn) {
                        {
                            menuFor = null
                            rate(v, YouTubeRating.DISLIKE)
                        }
                    } else {
                        null
                    },
                onNotInterested = {
                    menuFor = null
                    notInterested(v)
                },
                onChannel =
                    v.channelId?.let { id ->
                        {
                            menuFor = null
                            open(YouTubeView.Channel(id, channelName))
                        }
                    },
                onToggleSub =
                    v.channelId?.let { id ->
                        {
                            toggleSub(YouTubeSubscriptions.Sub(id, channelName, v.channelAvatar))
                            menuFor = null
                        }
                    },
                onRemoveHistory =
                    if (stack.top == YouTubeView.History) {
                        {
                            YouTubeLibrary.removeFromHistory(v.videoId)
                            libTick++
                            menuFor = null
                        }
                    } else {
                        null
                    },
            )
        }
        if (signInOpen) {
            YouTubeSignInDialog(
                onDismiss = { signInOpen = false },
                onSignedIn = {
                    signInOpen = false
                    accountChanged()
                    TransientStatus.show(resources.getString(R.string.youtube_signed_in_toast))
                },
            )
        }
    }
}

/**
 * A video on its way in: its frame fills the screen under a scrim, with the title where the player's own
 * deck will put it, so the jump into playback keeps the picture the viewer chose.
 */
@Composable
private fun OpeningVideo(video: YouTubeVideo) {
    HideBarWhile()
    Box(Modifier.fillMaxSize().background(YouTubeBg)) {
        video.thumb?.let { CardArtwork(it, video.title, Modifier.fillMaxSize()) }
        Box(Modifier.fillMaxSize().background(ThemeSemantics.scrimModal))
        BufferingIndicator(Modifier.align(Alignment.Center))
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = ThemeSpec.Safe.horizontal, vertical = ThemeSpec.Safe.vertical)
                .widthIn(max = OpeningTitleWidth),
        ) {
            Text(
                video.title,
                fontSize = ThemeSpec.Type.titleL,
                fontWeight = FontWeight.Bold,
                color = ThemeSemantics.onMedia,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            video.channel?.let {
                Text(
                    it,
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.onMediaMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = ThemeSpec.Space.sm),
                )
            }
        }
    }
}

private val OpeningTitleWidth = 640.dp
