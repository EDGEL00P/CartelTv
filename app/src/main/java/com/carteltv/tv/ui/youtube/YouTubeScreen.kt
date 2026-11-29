package com.carteltv.tv.ui.youtube
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.youtube.YouTubeApiClient
import com.carteltv.tv.data.youtube.YouTubeFeedFilter
import com.carteltv.tv.data.youtube.YouTubeLibrary
import com.carteltv.tv.data.youtube.YouTubeSubscriptions
import com.carteltv.tv.ui.catalog.ActionButton
import com.carteltv.tv.ui.components.FocusMemoryStore
import com.carteltv.tv.ui.components.StagedScreen
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.settings.QrCode
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * CARTEL · YOUTUBE, laid out like the other catalog pages: the top bar (whose YouTube title drops the sections)
 * over the shared deck stage.
 *
 * Innertube spoken directly as ANDROID_VR (browse FEwhat_to_watch → YouTube's
 * own "Recommended"/topic shelves; search → results; player → see [YouTubeApiClient]'s ladder),
 * our ExoPlayer with A/V-merged adaptive tracks, SponsorBlock swept by our
 * own player clock. Zero YouTube web UI; zero ad structures ever requested.
 */

internal val YouTubeBg: Color get() = ThemeSemantics.stage

/** The house accent, so the mirror reads in the same accent as every other screen. */
internal val YouTubeAccent: Color get() = ThemeSemantics.accent
internal val YouTubeDim: Color get() = ThemeSemantics.textSecondary
internal val YouTubeCardIdle: Color get() = ThemeSemantics.surfaceRest

// cartel materials riding inside the mirror
internal val YouTubeBrass: Color get() = ThemeSemantics.accent

internal const val UP_NEXT_MS = 12_000L

/** The recovering notice rests just above the deck's bottom-padding line (Space.xl, 32dp). */
internal val RecoverNoticeInsetBottom = 34.dp

/** Shelves built from the viewer's own activity, shown above YouTube's. */
private fun localShelves(
    context: Context,
    subFeed: List<YouTubeApiClient.YouTubeVideo>,
): List<YouTubeApiClient.YouTubeShelf> =
    buildList {
        val resumable = YouTubeLibrary.history().filter { AppPreferences.titleResumeMs("yt:${it.videoId}") > 5_000L }.take(12)
        if (resumable.isNotEmpty()) {
            add(
                YouTubeApiClient.YouTubeShelf(com.carteltv.tv.data.provider.ChannelRepository.WATCH_NEXT_TITLE, resumable),
            )
        }
        if (subFeed.isNotEmpty()) {
            add(YouTubeApiClient.YouTubeShelf(context.getString(R.string.youtube_from_subs), subFeed.take(16)))
        }
        val saved = YouTubeLibrary.saved().take(12)
        if (saved.isNotEmpty()) add(YouTubeApiClient.YouTubeShelf(context.getString(R.string.youtube_saved_for_later), saved))
    }

/** Which bar row a view belongs to: a channel page is part of Subscriptions. */
private fun sectionOf(view: String): YouTubeSection =
    if (view == "CHANNEL") YouTubeSection.SUBS else YouTubeSection.entries.firstOrNull { it.name == view } ?: YouTubeSection.HOME

@Composable
fun YouTubeScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    var view by androidx.compose.runtime.saveable
        .rememberSaveable { mutableStateOf("HOME") }
    var query by androidx.compose.runtime.saveable
        .rememberSaveable { mutableStateOf("") }
    var shelves by remember { mutableStateOf<List<YouTubeApiClient.YouTubeShelf>>(emptyList()) }
    var results by remember { mutableStateOf<List<YouTubeApiClient.YouTubeVideo>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var resolving by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<YouTubeApiClient.YouTubeVideo?>(null) }
    var playingStreams by remember { mutableStateOf<YouTubeApiClient.YouTubeStreams?>(null) }
    var queue by remember { mutableStateOf<List<YouTubeApiClient.YouTubeVideo>>(emptyList()) }
    var restoreVideoId by androidx.compose.runtime.saveable
        .rememberSaveable { mutableStateOf<String?>(null) }
    var restoreQueueIds by androidx.compose.runtime.saveable
        .rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var libTick by remember { mutableStateOf(0) }
    var playRequest by remember { mutableIntStateOf(0) }
    var menuFor by remember { mutableStateOf<YouTubeApiClient.YouTubeVideo?>(null) }
    var prevView by remember { mutableStateOf("HOME") }
    var subs by remember { mutableStateOf(YouTubeSubscriptions.all()) }
    var subFeed by remember { mutableStateOf<List<YouTubeApiClient.YouTubeVideo>>(emptyList()) }
    val unseenSubCount =
        remember(subFeed, libTick) {
            subFeed.count {
                it.publishedMs > AppPreferences.youTubeSubSeenMs &&
                    it.publishedMs > 0L
            }
        }
    LaunchedEffect(view, subFeed) {
        if (view == "SUBS") {
            val newest = subFeed.maxOfOrNull { it.publishedMs } ?: 0L
            if (newest > AppPreferences.youTubeSubSeenMs) AppPreferences.youTubeSubSeenMs = newest
        }
    }
    var subBusy by remember { mutableStateOf(false) }
    var feedRequest by remember { mutableIntStateOf(0) }
    var subRequest by remember { mutableIntStateOf(0) }
    var channel by remember { mutableStateOf<YouTubeApiClient.YouTubeChannel?>(null) }
    var channelBusy by remember { mutableStateOf(false) }
    var channelNotice by remember { mutableStateOf<String?>(null) }
    var channelRequest by remember { mutableIntStateOf(0) }
    // Account playlists (Liked videos, Watch later) — loaded only while signed in.
    var accountShelves by remember { mutableStateOf<List<YouTubeApiClient.YouTubeShelf>>(emptyList()) }
    // device-flow login state: START → code handed out → polling → signed in
    var login by remember { mutableStateOf<String?>(null) }
    // Signing in or out re-keys the account feeds.
    var sessionTick by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    // Fullscreen immersion while a YouTube video is playing: keep the screen on
    // and hide the system bars so the player owns the whole display.
    DisposableEffect(playing) {
        val activity = context as? android.app.Activity
        val window = activity?.window
        if (playing != null) {
            window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (playing != null) {
                window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
                controller?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    fun loadFeed() {
        busy = true
        notice = null
        val request = ++feedRequest
        scope.launch {
            val loaded = suspendRunCatching { YouTubeFeedFilter.shelves(YouTubeApiClient.homeFeed()) }
            if (feedRequest != request) return@launch
            busy = false
            shelves = loaded.getOrDefault(emptyList())
            if (loaded.isFailure || shelves.isEmpty()) notice = resources.getString(R.string.youtube_feed_failed)
        }
    }

    LaunchedEffect(Unit) {
        loadFeed()
        scope.launch(Dispatchers.IO) { YouTubeApiClient.preWarmPipePipe() }
    }

    fun doSearch(q: String) {
        if (q.isBlank()) return
        query = q
        busy = true
        notice = null
        view = "SEARCH"
        YouTubeLibrary.noteSearch(q)
        libTick++
        scope.launch {
            val found = suspendRunCatching { YouTubeFeedFilter.videos(YouTubeApiClient.search(q.trim())) }
            // A faster later search may already have answered; only the current term may show.
            if (query.trim() != q.trim()) return@launch
            busy = false
            results = found.getOrDefault(emptyList())
            if (found.isFailure) {
                notice = resources.getString(R.string.youtube_search_failed)
            } else if (results.isEmpty()) {
                notice = resources.getString(R.string.youtube_no_results, q)
            }
        }
    }

    fun openSearch() {
        if (view != "SEARCH") prevView = view
        view = "SEARCH"
        notice = null
    }

    fun play(
        v: YouTubeApiClient.YouTubeVideo,
        list: List<YouTubeApiClient.YouTubeVideo>,
    ) {
        resolving = true
        notice = null
        val request = ++playRequest
        queue = list.ifEmpty { listOf(v) }
        restoreVideoId = v.videoId
        restoreQueueIds = queue.map { it.videoId }
        scope.launch {
            // Resolve streams first; the better title/thumbnail arrives afterwards and never delays playback.
            val resolved = suspendRunCatching { YouTubeApiClient.resolve(v.videoId) }
            if (playRequest != request) return@launch
            resolving = false
            val s = resolved.getOrNull()
            if (s == null || (s.videoUrl == null && s.muxedUrl == null && s.hlsUrl == null)) {
                notice = resources.getString(R.string.youtube_video_unavailable)
                playing = null
                playingStreams = null
            } else {
                playingStreams = s.copy(title = v.title)
                playing = v
                YouTubeLibrary.noteWatched(v)
                libTick++
                scope.launch {
                    val de = withTimeoutOrNull(1_500L) { YouTubeApiClient.deArrow(v.videoId) }
                    if (de != null && playing?.videoId == v.videoId) {
                        playing =
                            v.copy(
                                title = de.first.ifBlank { v.title },
                                thumb = de.second.ifBlank { v.thumb ?: "" }.ifBlank { null },
                            )
                        playingStreams = playingStreams?.copy(title = de.first.ifBlank { v.title })
                    }
                }
            }
        }
    }

    fun closePlayer() {
        playRequest++
        resolving = false
        playing = null
        playingStreams = null
        restoreVideoId = null
        restoreQueueIds = emptyList()
    }

    fun playNextOrClose() {
        val idx = queue.indexOfFirst { it.videoId == playing?.videoId }
        val next = if (idx >= 0) queue.getOrNull(idx + 1) else null
        if (next != null) play(next, queue) else closePlayer()
    }

    fun toggleSaved(v: YouTubeApiClient.YouTubeVideo) {
        YouTubeLibrary.toggleSaved(v)
        libTick++
    }

    fun refreshSubs(force: Boolean) {
        subs = YouTubeSubscriptions.all()
        subBusy = true
        val request = ++subRequest
        scope.launch {
            val loaded = suspendRunCatching { YouTubeSubscriptions.feed(force) }
            if (subRequest != request) return@launch
            subFeed = loaded.getOrDefault(emptyList())
            subBusy = false
        }
    }

    /** The bar's account row: signed out it opens the device sign-in, signed in it signs straight out. */
    fun accountAction() {
        if (com.carteltv.tv.data.youtube.YouTubeSession
                .signedIn()
        ) {
            com.carteltv.tv.data.youtube.YouTubeSession
                .signOut()
            accountShelves = emptyList()
            results = emptyList()
            sessionTick++
            com.carteltv.tv.ui.components.TransientStatus
                .show(resources.getString(R.string.youtube_signed_out))
            refreshSubs(true)
        } else {
            login = "START"
        }
    }
    LaunchedEffect(Unit) { refreshSubs(false) }
    LaunchedEffect(Unit) {
        val request = YouTubeDeepLink.take()
        if (request != null) {
            val video = YouTubeApiClient.YouTubeVideo(request.videoId, request.title, channel = null, duration = null, thumb = null)
            play(video, listOf(video))
            return@LaunchedEffect
        }
        val id = restoreVideoId ?: return@LaunchedEffect
        val history = YouTubeLibrary.history()
        val restoredQueue = restoreQueueIds.mapNotNull { videoId -> history.firstOrNull { it.videoId == videoId } }
        val video =
            history.firstOrNull { it.videoId == id }
                ?: YouTubeApiClient.YouTubeVideo(
                    id,
                    resources.getString(R.string.youtube_video_placeholder),
                    channel = null,
                    duration = null,
                    thumb = null,
                )
        play(video, restoredQueue.ifEmpty { listOf(video) })
    }
    LaunchedEffect(login, sessionTick) {
        if (!com.carteltv.tv.data.youtube.YouTubeSession
                .signedIn()
        ) {
            accountShelves = emptyList()
            return@LaunchedEffect
        }
        accountShelves =
            buildList {
                com.carteltv.tv.core
                    .suspendRunCatching { YouTubeApiClient.likedVideos() }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { add(YouTubeApiClient.YouTubeShelf(resources.getString(R.string.youtube_liked_videos), it.take(24))) }
                com.carteltv.tv.core
                    .suspendRunCatching { YouTubeApiClient.watchLater() }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { add(YouTubeApiClient.YouTubeShelf(resources.getString(R.string.youtube_watch_later_rail), it.take(24))) }
            }
    }

    fun openChannel(
        id: String,
        name: String,
    ) {
        if (view != "CHANNEL") prevView = view
        view = "CHANNEL"
        channel = null
        channelNotice = null
        channelBusy = true
        val request = ++channelRequest
        scope.launch {
            val loaded = suspendRunCatching { YouTubeApiClient.channel(id) }
            if (channelRequest != request) return@launch
            channelBusy = false
            val c = loaded.getOrNull()
            if (loaded.isFailure || c == null) {
                channelNotice = resources.getString(R.string.youtube_channel_failed, name)
            } else {
                channel = c
                channelNotice = null
            }
        }
    }

    fun toggleSub(sub: YouTubeSubscriptions.Sub) {
        YouTubeSubscriptions.toggle(sub)
        libTick++
        refreshSubs(false)
    }

    BackHandler(enabled = playing != null || view != "HOME") {
        when {
            playing != null -> closePlayer()
            else -> view = if (view == "CHANNEL" || view == "SEARCH") prevView else "HOME"
        }
    }

    val entry = remember { FocusRequester() }
    var pickTick by remember { mutableIntStateOf(0) }
    val picked = YouTubeNav.request
    LaunchedEffect(picked) {
        if (picked == null) return@LaunchedEffect
        YouTubeNav.request = null
        when (picked) {
            YouTubeSection.ACCOUNT -> {
                accountAction()
                return@LaunchedEffect
            }

            YouTubeSection.SEARCH -> {
                openSearch()
            }

            else -> {
                view = picked.name
                if (picked == YouTubeSection.SUBS) refreshSubs(false)
                if (shelves.isEmpty() && !busy) loadFeed()
            }
        }
        // A pick from the bar starts its page afresh and takes the remote down to it.
        FocusMemoryStore.clear(youTubeZone(view))
        pickTick++
    }
    LaunchedEffect(pickTick) { if (pickTick > 0) entry.awaitFocus() }
    SideEffect {
        YouTubeNav.current = sectionOf(view)
        YouTubeNav.unseenSubs = unseenSubCount
    }

    val streams = playingStreams
    val current = playing
    Box(Modifier.fillMaxSize()) {
        if (streams != null && current != null) {
            // Full-screen playback owns the whole display, bar included.
            com.carteltv.tv.ui.nav
                .HideBarWhile()
            Box(Modifier.fillMaxSize().background(YouTubeBg)) {
                YouTubeEmbeddedPlayer(
                    videoId = current.videoId,
                    streams = streams,
                    next =
                        run {
                            val at = queue.indexOfFirst { it.videoId == current.videoId }
                            if (at >= 0) queue.getOrNull(at + 1) else null
                        },
                    channel = current.channel,
                    channelId = current.channelId,
                    publishedMs = current.publishedMs,
                    queue = queue,
                    onOpenQueue = if (queue.isNotEmpty()) ({}) else null,
                    onClosed = ::closePlayer,
                    onEnded = ::playNextOrClose,
                    onPlayNext = ::playNextOrClose,
                    onPlayQueued = { play(it, queue) },
                )
            }
        } else {
            ScreenPage(bleedTop = true, bleedStart = true) {
                StagedScreen {
                    YouTubeStage(
                        view = view,
                        entry = entry,
                        resetTick = pickTick,
                        shelves = shelves,
                        extraShelves =
                            remember(libTick, subFeed, accountShelves) {
                                accountShelves + localShelves(context, subFeed)
                            },
                        results = results,
                        query = query,
                        busy = busy,
                        notice = notice,
                        libTick = libTick,
                        subs = subs,
                        subFeed = subFeed,
                        subBusy = subBusy,
                        channel = channel,
                        channelBusy = channelBusy,
                        channelNotice = channelNotice,
                        onQuery = {
                            query = it
                            if (it.isBlank()) {
                                results = emptyList()
                                busy = false
                            }
                        },
                        onSearch = { doSearch(query) },
                        onRecentSearch = ::doSearch,
                        onRetryFeed = ::loadFeed,
                        onClearHistory = {
                            YouTubeLibrary.clearHistory()
                            libTick++
                        },
                        onPlay = ::play,
                        onMenu = { menuFor = it },
                        onToggleSaved = ::toggleSaved,
                        onOpenChannel = ::openChannel,
                        onToggleSub = ::toggleSub,
                        onRefreshSubs = { refreshSubs(true) },
                    )
                }
            }
        }

        if (resolving) {
            Box(
                Modifier.fillMaxSize().background(ThemeSemantics.scrimBase.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) { LoadingSpinner() }
        }

        menuFor?.let { v ->
            YouTubeMenu(
                v,
                view,
                subscribed = YouTubeSubscriptions.isSubscribed(v.channelId),
                onDismiss = { menuFor = null },
                onPlay = {
                    menuFor = null
                    play(v, listOf(v))
                },
                onToggleSaved = {
                    toggleSaved(v)
                    menuFor = null
                },
                onRemoveHistory = {
                    YouTubeLibrary.removeFromHistory(v.videoId)
                    libTick++
                    menuFor = null
                },
                onChannel =
                    v.channelId?.let { id ->
                        {
                            menuFor = null
                            openChannel(id, v.channel ?: resources.getString(R.string.youtube_channel))
                        }
                    },
                onToggleSub =
                    v.channelId?.let { id ->
                        {
                            toggleSub(
                                YouTubeSubscriptions.Sub(
                                    id,
                                    v.channel ?: resources.getString(R.string.youtube_channel),
                                ),
                            )
                            menuFor = null
                        }
                    },
            )
        }
        if (login != null) {
            val alreadySignedIn =
                remember(login, sessionTick) {
                    com.carteltv.tv.data.youtube.YouTubeSession
                        .signedIn()
                }
            var code by remember { mutableStateOf<YouTubeApiClient.DeviceCode?>(null) }
            var status by remember {
                mutableStateOf(
                    if (alreadySignedIn) {
                        resources.getString(R.string.youtube_signed_in)
                    } else {
                        resources.getString(R.string.youtube_requesting_code)
                    },
                )
            }
            val actionFocus =
                remember {
                    androidx.compose.ui.focus
                        .FocusRequester()
                }
            LaunchedEffect(alreadySignedIn) {
                if (alreadySignedIn) {
                    suspendRunCatching { actionFocus.awaitFocus() }
                    return@LaunchedEffect
                }
                if (login == "START") {
                    login = "POLL"
                    val started = YouTubeApiClient.beginLogin()
                    code = started
                    if (started == null) {
                        status = resources.getString(R.string.youtube_connect_failed)
                        return@LaunchedEffect
                    }
                    status = ""
                    // Poll for the code's whole life (Google keeps it ~30 min): bailing at
                    // 3 minutes killed codes while the viewer was still typing them.
                    val deadline = System.currentTimeMillis() + started.expiresInSec * 1000
                    while (System.currentTimeMillis() < deadline) {
                        when (val r = YouTubeApiClient.pollLogin(started.deviceCode)) {
                            "PENDING" -> {
                                kotlinx.coroutines.delay(started.intervalSec.coerceAtLeast(5) * 1000)
                            }

                            else -> {
                                if (r.startsWith("GRANTED:")) {
                                    com.carteltv.tv.data.youtube.YouTubeSession
                                        .granted(r.removePrefix("GRANTED:"))
                                    sessionTick++
                                    status = resources.getString(R.string.youtube_signed_in)
                                    com.carteltv.tv.ui.components.TransientStatus
                                        .show(resources.getString(R.string.youtube_signed_in_toast))
                                    refreshSubs(true)
                                    return@LaunchedEffect
                                }
                                if (r == "DENIED") {
                                    status = resources.getString(R.string.youtube_sign_in_incomplete)
                                    return@LaunchedEffect
                                }
                                // Transient poll failures (network, slow_down races) must not
                                // kill a code the viewer may already have approved on the phone;
                                // only Google's terminal errors end the wait early.
                                val err = r.removePrefix("ERROR:")
                                if (err in
                                    setOf("invalid_client", "invalid_grant", "expired_token", "invalid_request", "client")
                                ) {
                                    status =
                                        if (err == "client") {
                                            resources.getString(R.string.youtube_credentials_failed)
                                        } else {
                                            resources.getString(R.string.youtube_verify_failed)
                                        }
                                    return@LaunchedEffect
                                }
                                kotlinx.coroutines.delay(started.intervalSec.coerceAtLeast(5) * 1000)
                            }
                        }
                    }
                    status = resources.getString(R.string.youtube_request_expired)
                }
            }
            Box(
                Modifier.fillMaxSize().background(ThemeSemantics.scrimModal).dismissScrim { login = null },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier
                        .trapFocus()
                        .width(560.dp)
                        .clip(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                        .background(ThemeSemantics.surfaceRest)
                        .border(1.dp, YouTubeAccent.copy(alpha = 0.45f), RoundedCornerShape(ThemeSpec.Card.cornerLg))
                        .padding(ThemeSpec.Space.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // The accent stays as the tag dot; the head itself reads in the house title voice.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(YouTubeAccent))
                        Spacer(Modifier.width(ThemeSpec.Space.sm))
                        Text(
                            if (alreadySignedIn) {
                                stringResource(R.string.youtube_account)
                            } else {
                                stringResource(R.string.youtube_sign_in)
                            },
                            fontSize = ThemeSpec.Type.title,
                            color = ThemeSemantics.textEmphatic,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(ThemeSpec.Space.md))
                    val c = code
                    when {
                        alreadySignedIn -> {
                            Text(
                                status,
                                fontSize = ThemeSpec.Type.body,
                                color = ThemeSemantics.textEmphatic,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(ThemeSpec.Space.md))
                            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
                                ActionButton(
                                    stringResource(R.string.youtube_sign_out),
                                    filled = false,
                                    modifier = Modifier.focusRequester(actionFocus),
                                ) {
                                    com.carteltv.tv.data.youtube.YouTubeSession
                                        .signOut()
                                    accountShelves = emptyList()
                                    sessionTick++
                                    com.carteltv.tv.ui.components.TransientStatus
                                        .show(resources.getString(R.string.youtube_signed_out))
                                    refreshSubs(true)
                                    login = null
                                }
                                ActionButton(stringResource(R.string.youtube_close), filled = true) { login = null }
                            }
                        }

                        c == null -> {
                            Text(
                                status,
                                fontSize = ThemeSpec.Type.meta,
                                color = YouTubeDim,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }

                        else -> {
                            Text(
                                androidx.compose.ui.res
                                    .stringResource(com.carteltv.tv.R.string.youtube_open_other_device),
                                fontSize = ThemeSpec.Type.meta,
                                color = YouTubeDim,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                                    Text(
                                        androidx.compose.ui.res
                                            .stringResource(com.carteltv.tv.R.string.youtube_scan_or_enter),
                                        fontSize = ThemeSpec.Type.meta,
                                        color = YouTubeDim,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        c.verifyUrl,
                                        fontSize = ThemeSpec.Type.body,
                                        color = ThemeSemantics.textEmphatic,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(vertical = ThemeSpec.Space.sm),
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        androidx.compose.ui.res
                                            .stringResource(com.carteltv.tv.R.string.youtube_enter_auth_code),
                                        fontSize = ThemeSpec.Type.meta,
                                        color = YouTubeDim,
                                        modifier = Modifier.padding(bottom = ThemeSpec.Space.sm),
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        c.userCode,
                                        fontSize = ThemeSpec.Type.display,
                                        color = ThemeSemantics.textEmphatic,
                                        fontWeight = FontWeight.Black,
                                        modifier =
                                            Modifier
                                                .background(
                                                    ThemeSemantics.textEmphatic.copy(alpha = 0.08f),
                                                    RoundedCornerShape(ThemeSpec.Card.corner),
                                                ).padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.sm),
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    )
                                }
                                QrCode(text = c.scanUrl, cellSize = 5.dp)
                            }
                            Text(
                                androidx.compose.ui.res
                                    .stringResource(com.carteltv.tv.R.string.youtube_device_hint),
                                fontSize = ThemeSpec.Type.label,
                                color = YouTubeDim,
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = ThemeSpec.Space.sm),
                            )
                            com.carteltv.tv.data.youtube.YouTubeApiClient.publicClientNotice?.let { notice ->
                                Text(
                                    notice,
                                    fontSize = ThemeSpec.Type.label,
                                    color = YouTubeDim,
                                    maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = ThemeSpec.Space.xs),
                                )
                            }
                            Spacer(Modifier.height(ThemeSpec.Space.cozy))
                            if (status.isNotBlank()) {
                                Text(
                                    status,
                                    fontSize = ThemeSpec.Type.meta,
                                    color = YouTubeDim,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(ThemeSpec.Space.md))
                    Text(
                        androidx.compose.ui.res
                            .stringResource(com.carteltv.tv.R.string.youtube_back_close),
                        fontSize = ThemeSpec.Type.label,
                        color = YouTubeDim.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
            BackHandler(enabled = true) { login = null }
        }
    }
}

@Composable
internal fun LoadingSpinner() {
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            tick = (tick + 1) % 3
            delay(320)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
        repeat(3) { i ->
            Box(
                Modifier
                    .size(if (i == tick) 14.dp else 10.dp)
                    .background(YouTubeAccent.copy(alpha = if (i == tick) 1f else 0.35f), androidx.compose.foundation.shape.CircleShape),
            )
        }
    }
}
