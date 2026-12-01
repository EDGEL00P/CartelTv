@file:UnstableApi

package com.carteltv.tv.ui.player
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.badges.StreamBadge
import com.carteltv.tv.data.discovery.Classifications
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.remap.KeyRemapService
import com.carteltv.tv.data.stremio.OnlineTitleInfo
import com.carteltv.tv.data.stremio.OnlineTitleInfoLoader
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.engine.chapters.ChapterSkip
import com.carteltv.tv.system.SleepTimerState
import com.carteltv.tv.ui.components.ClockFormat
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.rememberClock
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.live.hhmm
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

/** The deck leaves itself on screen for this long after the last key. */
private const val AUTO_HIDE_MS = 5_000L
private const val ADVANCED_HIDE_MS = 12_000L
private const val TEMP_SUBS_AFTER_SEEK_BACK_MS = 4_000L

private fun Player.hasSelectedTextTrack(): Boolean =
    currentTracks.groups.any { g -> g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { g.isTrackSelected(it) } }

private fun pickTemporarySubtitle(
    context: Context,
    player: ExoPlayer,
): TrackRow? {
    val rows = getTrackList(context, player.currentTracks, TrackType.SUBTITLE) { context.getString(it) }
    val candidates = rows.filter { !it.isOff }
    if (candidates.isEmpty()) return null
    val preferred =
        sequenceOf(
            subtitlePrefLanguage(AppPreferences.language.preferredSubtitleLanguage),
            Locale
                .getDefault()
                .language,
            "en",
        ).mapNotNull { trackLanguage(it) }.distinct().toList()
    return candidates.minByOrNull { row ->
        val lang = trackLanguage(row.language)
        val langRank = preferred.indexOf(lang).let { if (it < 0) preferred.size else it }
        val forced = "FORCED" in row.badges
        val extra = "COMMENTARY" in row.badges || "AD" in row.badges
        val sdh = row.detail.contains("sign", ignoreCase = true) || row.detail.contains("song", ignoreCase = true)
        langRank * 100 + (if (forced) 10 else 0) + (if (extra) 20 else 0) + (if (sdh) 20 else 0) + row.badges.size
    }
}

private fun enableTemporarySubtitles(
    context: Context,
    player: ExoPlayer,
): Boolean {
    if (player.hasSelectedTextTrack()) return false
    val pick = pickTemporarySubtitle(context, player) ?: return false
    selectTrack(player, TrackType.SUBTITLE, pick)
    return true
}

private fun restoreTemporarySubtitles(player: ExoPlayer) {
    player.trackSelectionParameters =
        player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .build()
}

/** The opening deck stays long enough to read the title. */
private const val PEEK_HIDE_MS = 7_000L

/** Clearance kept top-right so the status badges never run under the clock chip. */
private val TopStatusClockClearance = 96.dp

/** The live-offset pill sits this far up so it clears the control deck. */
private val LivePillAboveDeck = 96.dp

/** The deck rises by this fraction of the screen height as it fades in. */
private const val DECK_RISE_FRACTION = 12

/** Metadata the overlay needs about what's playing. */
data class PlayerMeta(
    val title: String = "",
    val subtitle: String = "", // channel name / episode info
    val isLive: Boolean = false,
    val posterUrl: String = "",
    val refId: String = "",
    /** Optional: next programme title for live EPG. */
    val nextTitle: String = "",
    /** VOD series only: label of the next episode, empty when unknown or last. */
    val nextEpisodeLabel: String = "",
    /** VOD series only: playback refId of the next episode, used to look up its art online. */
    val nextRefId: String = "",
    /** Live only: the stream being watched, so a reminder can tune back in to it. */
    val streamUrl: String = "",
    /** Optional: stream info for data pool. */
    val streamInfo: Map<String, String> = emptyMap(),
    /** Live only: the channel as the viewer knows it, and what is on it now and next. */
    val channelName: String = "",
    val logoUrl: String? = null,
    /** Live only: the number the channel goes by on the remote, 0 when unknown. */
    val channelNumber: Int = 0,
    val nowTitle: String = "",
    val nowSlot: GuideModel.Slot? = null,
    val nextStartMs: Long = 0L,
    /** Upcoming queue/programme titles (up to 3 shown in info panel). */
    val queueTitles: List<String> = emptyList(),
    /** VOD only: the title's own logo artwork, its year, runtime and genres, and its age rating. */
    val logoArtUrl: String? = null,
    val facts: String = "",
    val cert: Classifications.Rating? = null,
    /** VOD only: the imported badge pack's artwork for what is playing. */
    val badges: List<StreamBadge> = emptyList(),
    /** The uploader's or publisher's own words about what is playing, shown in the Info panel. */
    val description: String = "",
)

/**
 * What a host keeps one press away on the transport row, named by what it holds: a side panel beside the video, or
 * for live TV the games on now and the RedZone channel, which is lit while it plays.
 */
enum class PlayerHostPanelKind {
    COMMENTS,
    LIVE_CHAT,
    QUEUE,
    GAMES,
    RED_ZONE,
}

/** The host's side panel as the transport row offers it: lit while [open]. */
data class PlayerHostPanel(
    val kind: PlayerHostPanelKind,
    val open: Boolean,
    val onToggle: () -> Unit,
)

/** A setting the host owns and the deck switches: lit while [on]. */
data class PlayerSwitch(
    val on: Boolean,
    val onToggle: () -> Unit,
)

@Composable
internal fun PlayerTopStatus(
    meta: PlayerMeta,
    info: Map<String, String>,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg),
    ) {
        if (meta.isLive) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy),
            ) {
                LiveDot(color = ThemeSemantics.live)
                Text(
                    stringResource(R.string.common_live),
                    fontSize = ThemeSpec.Type.micro,
                    fontWeight = FontWeight.Bold,
                    color = PlayerChrome.ink,
                    style = TextStyle(fontFamily = ThemeSpec.Font.broadcast, shadow = PlayerChrome.textLift),
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        val quality =
            listOfNotNull(
                info["Video class"],
                info["HDR class"]?.takeUnless { it.equals("SDR", ignoreCase = true) },
                info["Audio layout"],
            ).take(3)
        if (quality.isNotEmpty()) PlayerQualityStrip(quality)
    }
}

/** The stream's format in one quiet line on the picture: "4K · Dolby Vision · 5.1". */
@Composable
private fun PlayerQualityStrip(labels: List<String>) {
    Text(
        labels.joinToString("  ·  "),
        fontSize = ThemeSpec.Type.micro,
        fontWeight = FontWeight.SemiBold,
        color = PlayerChrome.inkMuted,
        style = PlayerTabular.copy(shadow = PlayerChrome.textLift),
        maxLines = 1,
    )
}

@Composable
fun PlayerOverlay(
    player: ExoPlayer,
    meta: PlayerMeta,
    remote: PlayerRemote,
    modifier: Modifier = Modifier,
    /** With a next item: swap to it from the deck's EP button. Null when there is none. */
    onPlayNext: (() -> Unit)? = null,
    /** Aspect and subtitle size, owned by the host because both change what it renders. */
    geometry: VideoGeometry,
    /** Where a new speed is kept. Per title by default, as the main player always has. */
    onSpeedChange: (Float) -> Unit = { speed -> if (meta.refId.isNotBlank()) AppPreferences.playback.setTitleSpeed(meta.refId, speed) },
    /** Dialogue boost or night mode changed and is already saved. Renderers are fixed when a player is built, so the host rebuilds it. */
    onAudioChainChange: () -> Unit = {},
    onOpenSidePanel: (() -> Unit)? = null,
    onOpenGuide: (() -> Unit)? = null,
    onSourceSwitch: (() -> Unit)? = null,
    onMultiview: (() -> Unit)? = null,
    onOpenPictureInPicture: (() -> Unit)? = null,
    onSearch: (() -> Unit)? = null,
    /** Offers the pause-after timer. Only for hosts that act on [SleepTimerState.mediaStopAtMs]. */
    sleepTimer: Boolean = false,
    /** The host's own side panels, opened from the transport row. */
    hostPanels: List<PlayerHostPanel> = emptyList(),
    /** Replays the item when it ends, for a host that offers it. Null: no Loop tile. */
    loop: PlayerSwitch? = null,
    /** Optional external right-side panel owned by the host (e.g. comments). */
    extraSidePanelOpen: Boolean = false,
    onDismissExtraSidePanel: () -> Unit = {},
    extraSidePanel: (@Composable BoxScope.(dismiss: () -> Unit) -> Unit)? = null,
    /** Non-modal overlay content drawn above video and below modal panels. */
    overlayContent: (@Composable BoxScope.() -> Unit)? = null,
    /** File chapters: breaks on the deck's scrubber and the cards of its chapter row. */
    chapters: List<ChapterSkip.Chapter> = emptyList(),
    /** A still for a position, for the chapter cards. Null: no stills. */
    chapterFrame: (suspend (Long) -> Bitmap?)? = null,
    /** The surface the picture renders into, read for the deck's ambient light. Null: no ambient. */
    /** Subtitle timing and audio delay, for a host whose player was built on them. Null: the track pickers offer neither. */
    timing: PlayerTiming? = null,
    /** Subtitles from outside the stream, for a host that can put one into its playing item. */
    onlineSubtitles: PlayerOnlineSubtitles? = null,
) {
    val deck = remote.deck
    val state = deck.value

    var hideTick by remember { mutableIntStateOf(0) }
    var showTrackPicker by remember { mutableStateOf<TrackType?>(null) }
    var showDataPool by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    // What the expanded deck holds: the chapter row, or else the settings tiles.
    var chapterRow by remember { mutableStateOf(false) }
    var deckFocusTick by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    var volume by remember { mutableFloatStateOf(player.volume.coerceIn(0f, 1f)) }
    var lastVolume by remember { mutableFloatStateOf(if (player.volume > 0f) player.volume else 1f) }
    var tempSubsForced by remember { mutableStateOf(false) }
    var tempSubsSeekUntil by remember { mutableLongStateOf(0L) }
    var tempSubsUserOverride by remember { mutableStateOf(false) }
    val modalOpen = showTrackPicker != null || showDataPool || showInfo || extraSidePanelOpen
    LaunchedEffect(state, hideTick, modalOpen) {
        if (state != PlayerControlState.HIDDEN && !modalOpen) {
            delay(
                when (state) {
                    PlayerControlState.TILES -> ADVANCED_HIDE_MS
                    PlayerControlState.PEEK -> PEEK_HIDE_MS
                    else -> AUTO_HIDE_MS
                },
            )
            if (deck.value != PlayerControlState.HIDDEN) deck.value = PlayerControlState.HIDDEN
        }
    }

    fun resetHide() {
        hideTick++
    }

    val syncTemporarySubtitlesRef =
        remember {
            object {
                var run: (allowEnable: Boolean) -> Unit = {}
            }
        }
    syncTemporarySubtitlesRef.run = { allowEnable ->
        val muted = player.volume <= 0f
        val seekActive = SystemClock.elapsedRealtime() < tempSubsSeekUntil
        val shouldShow = muted || seekActive
        if (!shouldShow) {
            tempSubsUserOverride = false
            if (tempSubsForced) {
                restoreTemporarySubtitles(player)
                tempSubsForced = false
            }
        } else if (!tempSubsUserOverride && !tempSubsForced && allowEnable && !player.hasSelectedTextTrack()) {
            if (enableTemporarySubtitles(context, player)) tempSubsForced = true
        }
    }

    fun setVolume(next: Float) {
        val v = next.coerceIn(0f, 1f)
        volume = v
        if (v > 0f) lastVolume = v
        player.volume = v
        resetHide()
        syncTemporarySubtitlesRef.run(true)
    }

    fun showBar() {
        deck.value = PlayerControlState.BAR
        resetHide()
    }

    // Listen for player controls request from the accessibility remap service (e.g., Shield Home button).
    DisposableEffect(context) {
        val receiver =
            object : android.content.BroadcastReceiver() {
                override fun onReceive(
                    ctx: android.content.Context?,
                    intent: android.content.Intent?,
                ) {
                    if (intent?.action == KeyRemapService.ACTION_PLAYER_CONTROLS) {
                        showBar()
                    }
                }
            }
        val filter = android.content.IntentFilter(KeyRemapService.ACTION_PLAYER_CONTROLS)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { suspendRunCatching { context.unregisterReceiver(receiver) } }
    }

    fun showOptions() {
        chapterRow = false
        deck.value = PlayerControlState.TILES
        resetHide()
    }

    fun hideAll() {
        showInfo = false
        deck.value = PlayerControlState.HIDDEN
    }

    fun onBack() {
        when {
            showInfo -> {
                showInfo = false
                resetHide()
            }

            extraSidePanelOpen -> {
                onDismissExtraSidePanel()
                resetHide()
            }

            deck.value == PlayerControlState.TILES -> {
                showBar()
                // The chapter row holds the focus it is about to take away with it.
                if (chapterRow) deckFocusTick++
            }

            deck.value == PlayerControlState.BAR -> {
                hideAll()
            }

            else -> {
                remote.onClose()
            }
        }
    }

    /** MENU: a dialog of the deck closes, a shown deck hides, a hidden deck shows. */
    fun onMenu() {
        when {
            showTrackPicker != null -> showTrackPicker = null
            showDataPool -> showDataPool = false
            showInfo -> showInfo = false
            extraSidePanelOpen -> onDismissExtraSidePanel()
            deck.value == PlayerControlState.BAR || deck.value == PlayerControlState.TILES -> hideAll()
            else -> showOptions()
        }
    }

    // Every closure here reads live state through remembered holders, so one object serves the overlay's life.
    val control =
        remember(remote) {
            object : PlayerControl {
                override val modal: Boolean get() = showTrackPicker != null || showDataPool || showInfo || extraSidePanelOpen

                override fun show() = showBar()

                override fun back() = onBack()

                override fun toggle() = onMenu()

                override fun touch() {
                    hideTick++
                }

                override fun refocus() {
                    deckFocusTick++
                }
            }
        }
    // The deck's buttons are composed after the surface has focus. Without a hand-off on the first
    // BAR/TILES transition, D-pad and OK have no focused control and the UI looks unreachable on a
    // minimal remote. refocus() points the first deck button at exactly that moment.
    val deckWasHidden = remember { mutableStateOf(true) }
    LaunchedEffect(state) {
        when {
            state == PlayerControlState.HIDDEN || state == PlayerControlState.PEEK -> {
                deckWasHidden.value = true
            }

            deckWasHidden.value -> {
                deckWasHidden.value = false
                control.refocus()
            }
        }
    }
    SideEffect {
        remote.control = control
        remote.host.onVolume = { dir ->
            setVolume(player.volume + dir * 0.05f)
            if (deck.value == PlayerControlState.HIDDEN) showBar()
            true
        }
        remote.host.onMute = {
            val current = player.volume
            if (current > 0f) {
                lastVolume = current
                setVolume(0f)
            } else {
                setVolume(lastVolume.coerceAtLeast(0.1f))
            }
            if (deck.value == PlayerControlState.HIDDEN) showBar()
            true
        }
        remote.host.onSettings = {
            showInfo = false
            chapterRow = false
            deck.value = PlayerControlState.TILES
            control.refocus()
            resetHide()
            true
        }
        remote.host.onInfo = {
            if (deck.value == PlayerControlState.HIDDEN) showBar()
            showInfo = !showInfo
            resetHide()
            true
        }
    }
    DisposableEffect(Unit) {
        onDispose { if (remote.control === control) remote.control = null }
    }

    var buffering by remember { mutableStateOf(player.playbackState == Player.STATE_BUFFERING) }
    DisposableEffect(player) {
        val l =
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    buffering = playbackState == Player.STATE_BUFFERING
                }
            }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }

    DisposableEffect(player) {
        val l =
            object : Player.Listener {
                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    val seek =
                        reason == Player.DISCONTINUITY_REASON_SEEK ||
                            reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
                    if (seek && newPosition.positionMs < oldPosition.positionMs - 1_000L) {
                        tempSubsSeekUntil = SystemClock.elapsedRealtime() + TEMP_SUBS_AFTER_SEEK_BACK_MS
                        tempSubsUserOverride = false
                        syncTemporarySubtitlesRef.run(true)
                    }
                }

                override fun onTracksChanged(tracks: Tracks) {
                    syncTemporarySubtitlesRef.run(true)
                }
            }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }

    LaunchedEffect(tempSubsSeekUntil) {
        val remaining = tempSubsSeekUntil - SystemClock.elapsedRealtime()
        if (remaining > 0) {
            delay(remaining)
            syncTemporarySubtitlesRef.run(true)
        }
    }

    /** Aspect is owned by the host (it changes what the surface renders), so this overlay only labels it. */
    @Composable
    fun aspectName(m: Int) =
        when (m) {
            0 -> stringResource(R.string.player_fit)
            1 -> stringResource(R.string.player_cinema)
            2 -> stringResource(R.string.player_zoom)
            else -> stringResource(R.string.player_stretch)
        }

    var speedTick by remember { mutableIntStateOf(0) }
    val speeds = remember { floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f) }
    val currentSpeed = remember(speedTick) { player.playbackParameters.speed }

    fun cycleSpeed() {
        val idx = speeds.indexOfFirst { abs(it - currentSpeed) < 0.01f }
        val next = speeds[(idx + 1) % speeds.size]
        player.setPlaybackSpeed(next)
        onSpeedChange(next)
        speedTick++
    }

    var boostTick by remember { mutableIntStateOf(0) }
    val boostLevel = remember(boostTick) { AppPreferences.playback.dialogueBoost }

    fun cycleBoost() {
        AppPreferences.playback.dialogueBoost = (AppPreferences.playback.dialogueBoost + 1) % DialogueBoost.LEVELS
        boostTick++
        onAudioChainChange()
    }

    var nightMode by remember { mutableStateOf(AppPreferences.playback.nightMode) }

    fun toggleNightMode() {
        nightMode = !nightMode
        AppPreferences.playback.nightMode = nightMode
        onAudioChainChange()
    }

    var dataPoolTick by remember { mutableIntStateOf(0) }
    val dataCtx = LocalContext.current
    val dataPoolInfo = remember(dataPoolTick) { buildDataPoolInfo(player, meta, dataCtx::getString) }

    val now = rememberClock()
    // Read in composition so the tile follows the timer being set, firing or being cleared elsewhere.
    val sleepMinutes = SleepPresets.minutesLeft(SleepTimerState.mediaStopAtMs, System.currentTimeMillis())

    Box(modifier.fillMaxSize()) {
        // buffering shares the stage with transient seek/live HUDs: one status pill at a time
        val transientHud = remote.seekTarget != null || remote.liveOffset != null
        if (buffering && !transientHud) BufferingIndicator(Modifier.align(Alignment.Center))

        // the seek HUD sits under the deck, so a deck opened mid-seek covers it
        remote.seekTarget?.let { target ->
            SeekHud(
                target,
                suspendRunCatching { player.duration }.getOrDefault(0L),
                remote.host.seekThumb(),
                Modifier.align(Alignment.BottomStart),
            )
        }
        if (remote.live()) {
            remote.liveOffset?.let { behind ->
                LiveOffsetPill(behind, Modifier.align(Alignment.BottomCenter).padding(bottom = LivePillAboveDeck))
            }
        }

        // The control deck fades in with a small rise and sinks away.
        val deckShown = state != PlayerControlState.HIDDEN
        val ambient = LocalPlayerLight.current?.value ?: Color.Transparent
        AnimatedVisibility(
            visible = deckShown,
            enter = fadeIn(ThemeSpec.Motion.tweenSlow()) + slideInVertically(ThemeSpec.Motion.tweenSlow()) { it / DECK_RISE_FRACTION },
            exit = fadeOut(ThemeSpec.Motion.tweenMid()) + slideOutVertically(ThemeSpec.Motion.tweenMid()) { it / DECK_RISE_FRACTION },
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Eased scrims: a linear ramp shows a visible edge on a bright frame, so the shadow
                // falls off like light does, steep near the edge and long toward the picture.
                Canvas(Modifier.fillMaxWidth().height(180.dp).align(Alignment.TopCenter)) {
                    drawRect(
                        Brush.verticalGradient(
                            0f to PlayerChrome.scrimTop,
                            0.35f to PlayerChrome.scrimTop.copy(alpha = PlayerChrome.scrimTop.alpha * 0.55f),
                            0.7f to PlayerChrome.scrimTop.copy(alpha = PlayerChrome.scrimTop.alpha * 0.18f),
                            1f to Color.Transparent,
                        ),
                    )
                }

                Canvas(Modifier.fillMaxWidth().height(420.dp).align(Alignment.BottomCenter)) {
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.3f to PlayerChrome.scrimBottom.copy(alpha = PlayerChrome.scrimBottom.alpha * 0.18f),
                            0.65f to PlayerChrome.scrimBottom.copy(alpha = PlayerChrome.scrimBottom.alpha * 0.6f),
                            1f to PlayerChrome.scrimBottom,
                        ),
                    )
                    // The scene's light spilling onto the deck: its lead colour, rising from the floor.
                    drawRect(
                        Brush.verticalGradient(
                            0.25f to Color.Transparent,
                            0.7f to ambient.copy(alpha = ambient.alpha * 0.10f),
                            1f to ambient.copy(alpha = ambient.alpha * 0.24f),
                        ),
                    )
                }

                PlayerTopStatus(
                    meta = meta,
                    info = dataPoolInfo,
                    modifier =
                        Modifier.align(Alignment.TopStart).padding(
                            top = ThemeSpec.Safe.vertical,
                            start = ThemeSpec.Safe.horizontal,
                            end = ThemeSpec.Safe.horizontal + TopStatusClockClearance,
                        ),
                )

                if (AppPreferences.player.playerClock) {
                    Text(
                        ClockFormat.time(now.time, AppPreferences.general.clock24),
                        fontSize = ThemeSpec.Type.cardTitle,
                        fontWeight = FontWeight.SemiBold,
                        color = PlayerChrome.ink,
                        style = PlayerTabular.copy(shadow = PlayerChrome.textLift),
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = ThemeSpec.Safe.vertical, end = ThemeSpec.Safe.horizontal),
                        maxLines = 1,
                    )
                }

                PlayerControlBar(
                    player = player,
                    meta = meta,
                    onPlayPause = {
                        if (player.isPlaying) player.pause() else player.play()
                        resetHide()
                    },
                    onSettings = {
                        showInfo = false
                        showTrackPicker = null
                        showDataPool = false
                        val open = deck.value == PlayerControlState.TILES && !chapterRow
                        chapterRow = false
                        deck.value = if (open) PlayerControlState.BAR else PlayerControlState.TILES
                        resetHide()
                    },
                    onChapters = {
                        showInfo = false
                        showTrackPicker = null
                        showDataPool = false
                        val open = deck.value == PlayerControlState.TILES && chapterRow
                        chapterRow = !open
                        deck.value = if (open) PlayerControlState.BAR else PlayerControlState.TILES
                        resetHide()
                    },
                    onInfo = {
                        showInfo = !showInfo
                        resetHide()
                    },
                    onShowTracks = {
                        showTrackPicker = it
                        resetHide()
                    },
                    onShowDataPool = {
                        showDataPool = true
                        dataPoolTick++
                        resetHide()
                    },
                    onCycleAspect = {
                        geometry.cycleAspect()
                        resetHide()
                    },
                    onCycleSpeed = {
                        cycleSpeed()
                        resetHide()
                    },
                    onCycleBoost = {
                        cycleBoost()
                        resetHide()
                    },
                    onToggleNightMode = {
                        toggleNightMode()
                        resetHide()
                    },
                    onCycleSubScale = {
                        geometry.cycleSubtitleScale()
                        resetHide()
                    },
                    onPlayNext = onPlayNext,
                    onOpenSidePanel = onOpenSidePanel,
                    onOpenGuide = onOpenGuide,
                    onSourceSwitch = onSourceSwitch,
                    onMultiview = onMultiview,
                    onOpenPictureInPicture = onOpenPictureInPicture,
                    onSearch = onSearch,
                    hostPanels = hostPanels,
                    loop = loop,
                    onLastChannel = remote.host.onLast?.let { last -> { last() } },
                    onResetHide = { resetHide() },
                    refocus = deckFocusTick,
                    passive = state == PlayerControlState.PEEK,
                    // Shield's volume strip and Menu key are absent at the app level; the visible
                    // transport key cycles player volume in steps, including 0% for mute.
                    volume = volume,
                    onCycleVolume = {
                        setVolume(if (volume >= 0.99f) 0f else (volume + 0.25f).coerceAtMost(1f))
                    },
                    expanded = state == PlayerControlState.TILES,
                    chapterRow = chapterRow,
                    chapterFrame = chapterFrame,
                    aspectName = aspectName(geometry.aspectMode),
                    currentSpeed = currentSpeed,
                    boostLevel = boostLevel,
                    nightMode = nightMode,
                    subScale = geometry.subtitleScale,
                    sleepMinutes = sleepMinutes.takeIf { sleepTimer },
                    onCycleSleep = {
                        val next = SleepPresets.next(sleepMinutes)
                        if (next == 0) SleepTimerState.clearMedia() else SleepTimerState.armMediaStop(next)
                        resetHide()
                    },
                    chapters = chapters,
                )
            }
        }

        if (overlayContent != null && state != PlayerControlState.HIDDEN) {
            overlayContent()
        }

        if (showInfo && state != PlayerControlState.HIDDEN) {
            PlayerInfoPanel(
                meta = meta,
                onDismiss = {
                    showInfo = false
                    control.refocus()
                },
            )
        }

        if (extraSidePanelOpen && state != PlayerControlState.HIDDEN && extraSidePanel != null) {
            BackHandler {
                onDismissExtraSidePanel()
                control.refocus()
            }
            extraSidePanel {
                onDismissExtraSidePanel()
                control.refocus()
            }
        }

        if (showDataPool && state != PlayerControlState.HIDDEN) {
            BackHandler {
                showDataPool = false
                control.refocus()
            }
            Box(
                Modifier.fillMaxSize().background(ThemeSemantics.scrimModal).dismissScrim {
                    showDataPool = false
                    control.refocus()
                },
                contentAlignment = Alignment.Center,
            ) {
                val poolFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) { suspendRunCatching { poolFocus.awaitFocus() } }
                Box(
                    Modifier
                        .trapFocus()
                        .focusRequester(poolFocus)
                        .clickableTv(hoverEffect = false, showHand = false) {
                            showDataPool = false
                            control.refocus()
                        },
                ) { DataPoolCard(info = dataPoolInfo) }
            }
        }

        showTrackPicker?.let { type ->
            TrackPickerOverlay(
                player = player,
                trackType = type,
                onDismiss = {
                    showTrackPicker = null
                    control.refocus()
                },
                timing = timing,
                online = onlineSubtitles,
                onUserSelection = {
                    if (type == TrackType.SUBTITLE) {
                        tempSubsForced = false
                        tempSubsSeekUntil = 0L
                        tempSubsUserOverride = true
                    }
                },
                // Kept against the series, so the next episode opens on the same track instead of the rule's pick.
                onRemember = { row ->
                    val key = trackKeyRef(meta.refId)
                    if (key.isNotBlank()) {
                        val signature = if (row.groupIndex < 0) TRACK_OFF else row.trackSignature()
                        if (type == TrackType.AUDIO) {
                            AppPreferences.playback.setTitleAudioTrack(key, signature)
                        } else {
                            AppPreferences.playback.setTitleSubtitleTrack(key, signature)
                        }
                    }
                },
            )
        }
    }
}

/** Display name for a stat this card measured; provider-supplied keys have none. */
@StringRes
private fun dataPoolLabel(key: String): Int? =
    when (key) {
        "Video class" -> R.string.player_stat_video_class
        "Video codec" -> R.string.player_stat_video_codec
        "Frame rate" -> R.string.player_stat_frame_rate
        "Resolution" -> R.string.player_stat_resolution
        "Video bitrate" -> R.string.player_stat_video_bitrate
        "HDR class" -> R.string.player_stat_hdr_class
        "Color" -> R.string.player_stat_color
        "Audio codec" -> R.string.player_stat_audio_codec
        "Audio layout" -> R.string.player_stat_audio_layout
        "Audio bitrate" -> R.string.player_stat_audio_bitrate
        "Sample rate" -> R.string.player_stat_sample_rate
        "Language" -> R.string.player_stat_language
        "Buffered" -> R.string.player_stat_buffered
        "Speed" -> R.string.player_stat_speed
        "Dialogue boost" -> R.string.player_stat_dialogue_boost
        "Night mode" -> R.string.player_night_mode
        else -> null
    }

@Composable
private fun DataPoolCard(info: Map<String, String>) {
    Column(
        Modifier
            .widthIn(max = 520.dp)
            .playerPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
            // Dense streams push dozens of rows past the screen; cap the plate and scroll inside it.
            .heightIn(max = 560.dp)
            .verticalScroll(rememberScrollState())
            .padding(ThemeSpec.Space.lg),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
            PlayerGlyphIcon(PlayerGlyph.INFO, ThemeSemantics.accentBright, 20.dp)
            Text(
                stringResource(R.string.player_stream_info),
                fontSize = ThemeSpec.Type.title,
                fontWeight = FontWeight.Bold,
                fontFamily = ThemeSpec.Font.broadcast,
                color = PlayerChrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(stringResource(R.string.player_back_closes), fontSize = ThemeSpec.Type.micro, color = PlayerChrome.inkDim, maxLines = 1)
        Spacer(Modifier.height(ThemeSpec.Space.md))
        info.forEach { (key, value) ->
            Row(Modifier.fillMaxWidth().padding(vertical = ThemeSpec.Space.xs), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    dataPoolLabel(key)?.let { stringResource(it) } ?: key,
                    fontSize = ThemeSpec.Type.label,
                    color = PlayerChrome.inkDim,
                    modifier = Modifier.width(130.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    value,
                    fontSize = ThemeSpec.Type.label,
                    color = PlayerChrome.ink,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (info.isEmpty()) {
            Text(
                stringResource(R.string.player_no_stats),
                fontSize = ThemeSpec.Type.label,
                color = PlayerChrome.inkDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Resolution tier: SD < HD 720 < FHD 1080 < UHD 4K < 8K. Empty when the format has no geometry yet. */
internal fun resolutionClass(
    width: Int,
    height: Int,
): String =
    when {
        height >= 4320 || width >= 7680 -> "8K UHD"
        height >= 2160 || width >= 3840 -> "UHD 4K"
        height >= 1080 || width >= 1920 -> "FHD 1080p"
        height >= 720 || width >= 1280 -> "HD 720p"
        height > 0 -> "SD"
        else -> ""
    }

/** Speaker layout: mono / stereo / 5.1 / 7.1 by channel count. */
internal fun channelLayout(channels: Int): String =
    when (channels) {
        1 -> "Mono"
        2 -> "Stereo"
        6 -> "5.1"
        8 -> "7.1"
        in 3..5 -> "Multichannel"
        else -> if (channels > 0) "${channels}ch" else ""
    }

/** Dynamic range family: Dolby Vision (dvhe/dvh1/dvav/dva1/dav1 codec tag) over HDR10 (PQ) over HLG, else SDR. */
internal fun hdrClass(
    colorInfo: ColorInfo?,
    codecs: String? = null,
): String {
    val c = colorInfo
    return when {
        isDolbyVision(codecs) -> "Dolby Vision"
        c?.hdrStaticInfo != null && c.colorTransfer == C.COLOR_TRANSFER_ST2084 -> "HDR10 (PQ)"
        c?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> "HDR10 (PQ)"
        c?.colorTransfer == C.COLOR_TRANSFER_HLG -> "HLG"
        else -> "SDR"
    }
}

internal fun colorimetry(colorInfo: ColorInfo?): String {
    val c = colorInfo ?: return ""
    val space =
        when (c.colorSpace) {
            C.COLOR_SPACE_BT2020 -> "BT.2020"
            C.COLOR_SPACE_BT709 -> "BT.709"
            C.COLOR_SPACE_BT601 -> "BT.601"
            else -> return ""
        }
    val transfer =
        when (c.colorTransfer) {
            C.COLOR_TRANSFER_ST2084 -> "PQ"
            C.COLOR_TRANSFER_HLG -> "HLG"
            C.COLOR_TRANSFER_SDR -> "SDR gamma"
            else -> return space
        }
    val range =
        when (c.colorRange) {
            C.COLOR_RANGE_FULL -> "Full"
            C.COLOR_RANGE_LIMITED -> "Limited"
            else -> return "$space · $transfer"
        }
    return "$space · $transfer · $range"
}

internal fun buildDataPoolInfo(
    player: ExoPlayer,
    meta: PlayerMeta,
    text: (Int) -> String,
): Map<String, String> {
    val info = mutableMapOf<String, String>()
    // Provider-classified details first (delivery mode, itag…), then probe the actual tracks.
    info.putAll(meta.streamInfo)

    player.currentTracks.groups.forEach { group ->
        if (group.type == C.TRACK_TYPE_VIDEO) {
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) {
                    val f = group.getTrackFormat(i)
                    resolutionClass(f.width, f.height).takeIf { it.isNotBlank() }?.let { info["Video class"] = it }
                    videoCodecClass(f.codecs, f.sampleMimeType).takeIf { it.isNotBlank() }?.let { info["Video codec"] = it }
                    if (f.frameRate > 0) info["Frame rate"] = "${f.frameRate} fps"
                    if (f.width > 0 && f.height > 0) info["Resolution"] = "${f.width}×${f.height}"
                    if (f.bitrate > 0) info["Video bitrate"] = "${f.bitrate / 1000} kbps"
                    info["HDR class"] = hdrClass(f.colorInfo, f.codecs)
                    colorimetry(f.colorInfo).takeIf { it.isNotBlank() }?.let { info["Color"] = it }
                }
            }
        }
        if (group.type == C.TRACK_TYPE_AUDIO) {
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) {
                    val f = group.getTrackFormat(i)
                    audioCodecClass(f.codecs, f.sampleMimeType).takeIf { it.isNotBlank() }?.let { info["Audio codec"] = it }
                    channelLayout(f.channelCount).takeIf { it.isNotBlank() }?.let { info["Audio layout"] = it }
                    if (f.bitrate > 0) info["Audio bitrate"] = "${f.bitrate / 1000} kbps"
                    if (f.sampleRate > 0) info["Sample rate"] = "${f.sampleRate} Hz"
                    f.language?.takeIf { it.isNotBlank() }?.let { info["Language"] = it.uppercase() }
                }
            }
        }
    }

    info["Buffered"] = deckClock(player.bufferedPosition)
    info["Speed"] = "%.2f×".format(player.playbackParameters.speed)

    val boost = AppPreferences.playback.dialogueBoost
    if (boost > 0) info["Dialogue boost"] = text(DialogueBoost.levelName(boost))
    if (AppPreferences.playback.nightMode) info["Night mode"] = text(R.string.settings_on)

    return info
}

/**
 * What follows on the picture above the deck: its art, start and title, read and not focused. The one key is the
 * reminder, while the next show is still to come; playing the next item is the transport's.
 */
@Composable
internal fun NextUpStrip(
    title: String,
    startMs: Long,
    durationMs: Long?,
    onResetHide: () -> Unit,
    thumbUrl: String? = null,
    onSetReminder: (() -> Unit)? = null,
    reminderSet: Boolean = false,
) {
    Row(
        Modifier
            .padding(horizontal = ThemeSpec.Safe.horizontal, vertical = ThemeSpec.Space.sm)
            .widthIn(max = ThemeSpec.Layout.pageWidth)
            .background(PlayerChrome.sheet.copy(alpha = 0.72f), RoundedCornerShape(ThemeSpec.Card.corner))
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg),
    ) {
        // No art, no frame: an empty box on the picture would read as a key.
        if (!thumbUrl.isNullOrBlank()) {
            AsyncImage(
                model = thumbUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .size(width = 96.dp, height = 54.dp)
                        .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                        .background(PlayerChrome.well),
            )
        }
        Column(Modifier.weight(1f, fill = false)) {
            val eyebrow =
                buildList {
                    add(stringResource(R.string.player_up_next))
                    if (startMs > 0L) add(hhmm(startMs))
                    durationMs?.takeIf { it > 0L }?.let { add(deckClock(it)) }
                }.joinToString("  ·  ")
            Text(
                eyebrow,
                fontSize = ThemeSpec.Type.micro,
                fontWeight = FontWeight.SemiBold,
                color = PlayerChrome.inkMuted,
                style = PlayerTabular.copy(shadow = PlayerChrome.textLift),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                title,
                fontSize = ThemeSpec.Type.title,
                fontWeight = FontWeight.SemiBold,
                color = PlayerChrome.ink,
                style = TextStyle(fontFamily = ThemeSpec.Font.broadcast, shadow = PlayerChrome.textLift),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        onSetReminder?.let {
            PlayerBarIconButton(
                if (reminderSet) PlayerGlyph.BOOKMARK_ON else PlayerGlyph.SCHEDULE,
                if (reminderSet) stringResource(R.string.player_cancel_reminder) else stringResource(R.string.player_remind_me),
                alwaysLabel = true,
                active = reminderSet,
                onClick = {
                    it()
                    onResetHide()
                },
            )
        }
    }
}

/** Enough of a description to tell what the video is, short of a page of reading. */
private const val DESCRIPTION_LINES = 8

@Composable
private fun PlayerInfoPanel(
    meta: PlayerMeta,
    onDismiss: () -> Unit,
) {
    val online by produceState<OnlineTitleInfo?>(null, meta.refId) {
        value =
            if (meta.isLive) {
                null
            } else {
                suspendRunCatching {
                    OnlineTitleInfoLoader.load(
                        meta.refId,
                    )
                }.getOrNull()
            }
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().dismissScrim { onDismiss() })
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(vertical = ThemeSpec.Safe.vertical)
                .padding(end = ThemeSpec.Safe.horizontal)
                .fillMaxHeight()
                .width(340.dp)
                .playerPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                .verticalScroll(rememberScrollState())
                .padding(ThemeSpec.Space.lg),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                PlayerGlyphIcon(PlayerGlyph.INFO, ThemeSemantics.accentBright, 18.dp)
                Text(
                    stringResource(R.string.player_info),
                    fontSize = ThemeSpec.Type.label,
                    color = ThemeSemantics.accentBright,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                meta.channelName.ifBlank {
                    meta.title
                },
                fontSize = ThemeSpec.Type.meta,
                color = PlayerChrome.ink,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            online?.let { OnlineInfoBlock(it) }
            if (meta.description.isNotBlank()) {
                Text(
                    meta.description,
                    fontSize = ThemeSpec.Type.label,
                    color = PlayerChrome.inkMuted,
                    maxLines = DESCRIPTION_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (meta.nowTitle.isNotBlank()) {
                Text(
                    stringResource(R.string.player_now),
                    fontSize = ThemeSpec.Type.micro,
                    color = PlayerChrome.inkDim,
                )
                Text(
                    meta.nowTitle,
                    fontSize = ThemeSpec.Type.label,
                    color = PlayerChrome.inkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val queue =
                meta.queueTitles
                    .ifEmpty { listOf(meta.nextTitle, meta.nextEpisodeLabel).filter { it.isNotBlank() }.distinct() }
                    .take(3)
            if (queue.isNotEmpty()) {
                Text(
                    stringResource(R.string.player_up_next),
                    fontSize = ThemeSpec.Type.micro,
                    color = PlayerChrome.inkDim,
                )
            }
            queue.forEach { item ->
                Text(
                    "\u2022 $item",
                    fontSize = ThemeSpec.Type.label,
                    color = PlayerChrome.inkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.weight(1f))
            Text(stringResource(R.string.player_back_closes), fontSize = ThemeSpec.Type.micro, color = PlayerChrome.inkDim)
        }
    }
}

@Composable
private fun OnlineInfoBlock(info: OnlineTitleInfo) {
    (info.episodeThumb ?: info.poster)?.let { art ->
        AsyncImage(
            model = art,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier =
                (if (info.episodeThumb != null) Modifier.fillMaxWidth() else Modifier.width(110.dp))
                    .aspectRatio(if (info.episodeThumb != null) 16f / 9f else 2f / 3f)
                    .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm)),
        )
    }
    val facts = listOfNotNull(info.year, info.rating?.label, info.runtime).joinToString("  \u00b7  ")
    if (facts.isNotBlank()) Text(facts, fontSize = ThemeSpec.Type.label, color = ThemeSemantics.accentBright, maxLines = 1)
    if (info.genres.isNotEmpty()) {
        Text(
            info.genres.joinToString(" / "),
            fontSize = ThemeSpec.Type.label,
            color = PlayerChrome.inkDim,
            maxLines = 1,
        )
    }
    info.episodeTitle?.let {
        Text(
            it,
            fontSize = ThemeSpec.Type.label,
            color = PlayerChrome.ink,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    (info.episodeOverview ?: info.overview)?.let {
        Text(it, fontSize = ThemeSpec.Type.label, color = PlayerChrome.inkMuted, maxLines = 8, overflow = TextOverflow.Ellipsis)
    }
    if (info.director.isNotEmpty()) {
        Text(
            stringResource(R.string.player_directed_by) + info.director.joinToString(", "),
            fontSize = ThemeSpec.Type.label,
            color = PlayerChrome.inkDim,
            maxLines = 2,
        )
    }
    if (info.cast.isNotEmpty()) {
        Text(
            stringResource(R.string.player_cast) + info.cast.joinToString(", "),
            fontSize = ThemeSpec.Type.label,
            color = ThemeSemantics.textTertiary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
