package com.carteltv.tv.ui.player
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.carteltv.tv.R
import com.carteltv.tv.alert.KickoffAlertScheduler
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.Classifications
import com.carteltv.tv.data.stremio.OnlineTitleInfo
import com.carteltv.tv.data.stremio.OnlineTitleInfoLoader
import com.carteltv.tv.engine.chapters.ChapterSkip
import com.carteltv.tv.ui.components.StreamBadgeRow
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.live.NameLogo
import com.carteltv.tv.ui.live.hhmm
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusElevation
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusScaleState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** How far one scrubber press moves the picture. */
private const val SCRUB_STEP_MS = 10_000L

/** The transport keys and the play button; every key keeps this footprint whether or not it has focus. */
private val KeySize = ThemeSpec.Layout.control
private val PlaySize = 56.dp
private val PlayGlyphSize = 26.dp
private val ControlRowHeight = 40.dp
private val ControlGlyphSize = 18.dp
private val TrackGlyphSize = 22.dp
private val TrackBadgeOffset = 22.dp
private val InfoTileWidth = 280.dp
private val InfoTileHeight = 72.dp
private val ChannelLogoSize = 72.dp
private val ScrubRowHeight = 52.dp
private val ScrubTrackFocused = 8.dp
private val ScrubTrackIdle = 4.dp
private val ScrubNeedleFocused = 26.dp
private val ScrubNeedleIdle = 14.dp
private val ChapterStripHeight = 26.dp
private val ChapterMarkerFocused = 4.dp
private val ChapterMarkerIdle = 3.dp

/**
 * The deck: an editorial title block, a full-width timeline and a transport row, eased in from the
 * picture on a scrim rather than boxed in a card. The scrubber is its own focus target; while it has
 * focus left/right scrub and OK toggles playback. The settings tiles open a second, taller state.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun PlayerControlBar(
    player: ExoPlayer,
    meta: PlayerMeta,
    onPlayPause: () -> Unit,
    onSettings: () -> Unit,
    onInfo: () -> Unit,
    onShowTracks: (TrackType) -> Unit,
    onShowDataPool: () -> Unit,
    onCycleAspect: () -> Unit,
    onCycleSpeed: () -> Unit,
    onCycleBoost: () -> Unit,
    onToggleNightMode: () -> Unit,
    onCycleSubScale: () -> Unit,
    onPlayNext: (() -> Unit)?,
    onOpenSidePanel: (() -> Unit)? = null,
    onOpenGuide: (() -> Unit)? = null,
    onSourceSwitch: (() -> Unit)? = null,
    onMultiview: (() -> Unit)? = null,
    onOpenPictureInPicture: (() -> Unit)? = null,
    onSearch: (() -> Unit)? = null,
    hostPanels: List<PlayerHostPanel> = emptyList(),
    loop: PlayerSwitch? = null,
    onLastChannel: (() -> Unit)? = null,
    onResetHide: () -> Unit,
    refocus: Int,
    /** The opening deck is only looked at, so it takes no focus. */
    passive: Boolean = false,
    expanded: Boolean,
    /** No volume keys on a Shield remote: the transport's Volume key cycles these steps. */
    volume: Float = 1f,
    onCycleVolume: () -> Unit = {},
    aspectName: String,
    currentSpeed: Float,
    boostLevel: Int,
    nightMode: Boolean,
    subScale: Int,
    /** Minutes until playback pauses itself, 0 when off; null hides the timer. */
    sleepMinutes: Int? = null,
    onCycleSleep: () -> Unit = {},
    /** File chapters: breaks in the scrubber, and with two or more, the chapter row. */
    chapters: List<ChapterSkip.Chapter> = emptyList(),
    /** The expanded deck shows the chapter row in place of the settings tiles. */
    chapterRow: Boolean = false,
    chapterFrame: (suspend (Long) -> Bitmap?)? = null,
    onChapters: () -> Unit = {},
) {
    val orderedChapters = remember(chapters) { chapters.sortedBy { it.startMs } }
    val chaptersOpen = expanded && chapterRow
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(refocus) { if (!passive) suspendRunCatching { playFocus.awaitFocus() } }
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var position by remember { mutableLongStateOf(player.currentPosition.coerceAtLeast(0L)) }
    var duration by remember { mutableLongStateOf(player.duration.coerceAtLeast(0L)) }
    var buffered by remember { mutableLongStateOf(player.bufferedPosition.coerceAtLeast(0L)) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    DisposableEffect(player) {
        val l =
            object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    // Scrubbing holds playback back for a moment; the play key must not flip for it.
                    isPlaying = playing || player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_SCRUBBING
                }
            }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    LaunchedEffect(player) {
        while (true) {
            position = suspendRunCatching { player.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
            duration = suspendRunCatching { player.duration }.getOrDefault(0L).coerceAtLeast(0L)
            buffered = suspendRunCatching { player.bufferedPosition }.getOrDefault(0L).coerceAtLeast(0L)
            nowMs = System.currentTimeMillis()
            delay(500)
        }
    }

    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Bottom,
    ) {
        // The settings tiles take the room the strip has.
        if (!expanded && (meta.nextEpisodeLabel.isNotBlank() || meta.nextTitle.isNotBlank())) {
            val nextOnline by produceState<OnlineTitleInfo?>(null, meta.nextRefId) {
                value =
                    if (meta.nextRefId.isBlank()) {
                        null
                    } else {
                        suspendRunCatching {
                            OnlineTitleInfoLoader.load(meta.nextRefId)
                        }.getOrNull()
                    }
            }
            val ctx = LocalContext.current
            val resources = LocalResources.current
            val alertTitle = "${meta.channelName} · ${meta.nextTitle}"
            var alerted by remember(
                alertTitle,
            ) {
                mutableStateOf(
                    KickoffAlertScheduler.hasAlert(ctx, "guide", alertTitle),
                )
            }
            val canRemind =
                meta.isLive && meta.nextTitle.isNotBlank() && meta.nextStartMs > System.currentTimeMillis() && meta.streamUrl.isNotBlank()
            NextUpStrip(
                reminderSet = alerted,
                onSetReminder =
                    if (!canRemind) {
                        null
                    } else {
                        {
                            val scheduler = KickoffAlertScheduler
                            if (alerted) {
                                scheduler.cancelAlert(ctx, "guide", alertTitle)
                                alerted = false
                                TransientStatus.show(resources.getString(R.string.player_reminder_cancelled))
                            } else if (scheduler.armAlert(
                                    ctx,
                                    "guide",
                                    alertTitle,
                                    meta.nextStartMs,
                                    null,
                                    meta.streamUrl,
                                    meta.channelName,
                                )
                            ) {
                                alerted = true
                                TransientStatus.show(
                                    resources.getString(R.string.player_reminder_set_for, hhmm(meta.nextStartMs)),
                                )
                            } else {
                                TransientStatus.show(resources.getString(R.string.player_too_close_to_the_start_to))
                            }
                        }
                    },
                thumbUrl = nextOnline?.episodeThumb,
                title = meta.nextEpisodeLabel.ifBlank { meta.nextTitle },
                startMs = meta.nextStartMs,
                durationMs = null,
                onResetHide = onResetHide,
            )
        }

        Column(
            Modifier
                .fillMaxWidth()
                .playerDeck()
                .padding(
                    start = ThemeSpec.Safe.horizontal,
                    end = ThemeSpec.Safe.horizontal,
                    top = ThemeSpec.Space.xl,
                    bottom = ThemeSpec.Safe.vertical + if (expanded) ThemeSpec.Space.sm else 0.dp,
                ),
        ) {
            if (meta.isLive) {
                // The settings tiles take the room the synopsis has. One line over the picture: two ran a paragraph of
                // programme blurb across live video, and the full text is in the info pane.
                Box(Modifier.deckRise(0)) { PlayerLiveHeading(meta, nowMs, descriptionLines = if (expanded) 0 else 1) }
            } else {
                Box(Modifier.deckRise(0)) { PlayerVodHeading(meta, position, duration, currentSpeed, compact = expanded) }
                if (duration > 0L) {
                    Box(Modifier.deckRise(1)) {
                        PlayerScrubber(
                            position = position,
                            duration = duration,
                            buffered = buffered,
                            chapters = orderedChapters.map { it.startMs },
                            onSeek = { target ->
                                player.seekTo(target.coerceIn(0L, duration))
                                onResetHide()
                            },
                            onScrubbing = { player.setScrubbingModeEnabled(it) },
                            onTogglePlay = onPlayPause,
                        )
                    }
                }
            }

            PlayerTransport(
                modifier = Modifier.deckRise(2),
                isLive = meta.isLive,
                playing = isPlaying,
                playModifier = Modifier.focusRequester(playFocus),
                onPlayPause = onPlayPause,
                onLastChannel =
                    onLastChannel?.let { last ->
                        {
                            last()
                            onResetHide()
                        }
                    },
                onBack = {
                    player.seekBack()
                    onResetHide()
                },
                onForward = {
                    player.seekForward()
                    onResetHide()
                },
                onPlayNext = onPlayNext,
                onShowTracks = onShowTracks,
                onSettings = onSettings,
                settingsOpen = expanded && !chapterRow,
                onChapters = onChapters.takeIf { !meta.isLive && duration > 0L && orderedChapters.size > 1 },
                chaptersOpen = chaptersOpen,
                volume = volume,
                onCycleVolume = {
                    onCycleVolume()
                    onResetHide()
                },
                hostPanels =
                    hostPanels.map { panel ->
                        panel.copy(
                            onToggle = {
                                panel.onToggle()
                                onResetHide()
                            },
                        )
                    },
                onOpenGuide = onOpenGuide,
            )

            if (chaptersOpen) {
                Box(Modifier.deckRise(0)) {
                    PlayerChapterRow(
                        chapters = orderedChapters,
                        positionMs = position,
                        frame = chapterFrame,
                        onSeek = { target ->
                            player.seekTo(target)
                            position = target
                            onResetHide()
                        },
                    )
                }
            } else if (expanded) {
                Box(Modifier.deckRise(0)) {
                    PlayerSettingsTiles(
                        onShowTracks = onShowTracks,
                        onShowDataPool = onShowDataPool,
                        onCycleAspect = onCycleAspect,
                        onCycleSpeed = onCycleSpeed,
                        onCycleBoost = onCycleBoost,
                        onToggleNightMode = onToggleNightMode,
                        onCycleSubScale = onCycleSubScale,
                        onOpenSidePanel = onOpenSidePanel,
                        onOpenGuide = onOpenGuide,
                        onSourceSwitch = onSourceSwitch,
                        onMultiview = onMultiview,
                        onOpenPictureInPicture = onOpenPictureInPicture,
                        onSearch = onSearch,
                        aspectName = aspectName,
                        currentSpeed = currentSpeed,
                        boostLevel = boostLevel,
                        nightMode = nightMode,
                        subScale = subScale,
                        sleepMinutes = sleepMinutes,
                        onCycleSleep = onCycleSleep,
                        onInfo = onInfo,
                        loop =
                            loop?.let { switch ->
                                switch.copy(
                                    onToggle = {
                                        switch.onToggle()
                                        onResetHide()
                                    },
                                )
                            },
                        isLive = meta.isLive,
                    )
                }
            }
        }
    }
}

/** A small line above a title: the series, the channel, the section. */
@Composable
internal fun PlayerEyebrow(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = PlayerChrome.inkMuted,
) {
    Text(
        text,
        fontSize = ThemeSpec.Type.micro,
        fontWeight = FontWeight.SemiBold,
        color = color,
        style = PlayerTabular,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** The deck's headline: set large in the display face, tight-tracked. */
@Composable
private fun DeckTitle(text: String) {
    Text(
        text,
        fontSize = ThemeSpec.Type.display,
        fontWeight = FontWeight.Bold,
        fontFamily = ThemeSpec.Font.display,
        letterSpacing = ThemeSpec.Type.trackHeadline,
        color = PlayerChrome.ink,
        style = TextStyle(shadow = PlayerChrome.textLift),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The title's age rating in a hairline box: its code, then the board that gave it. */
@Composable
private fun RatingBadge(cert: Classifications.Rating) {
    val shape = ThemeSpec.Card.tagShape
    Row(
        Modifier
            .border(ThemeSpec.Focus.idleWidth, PlayerChrome.inkMuted, shape)
            .padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        Text(
            cert.code,
            fontSize = ThemeSpec.Type.label,
            fontWeight = FontWeight.Bold,
            color = PlayerChrome.ink,
            style = TextStyle(fontFamily = ThemeSpec.Font.broadcast, shadow = PlayerChrome.textLift),
            maxLines = 1,
        )
        Text(
            cert.board,
            fontSize = ThemeSpec.Type.label,
            color = PlayerChrome.inkMuted,
            style = TextStyle(fontFamily = ThemeSpec.Font.broadcast, shadow = PlayerChrome.textLift),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * On demand: episode line, the title as its own logo artwork where there is one, rating and facts, and when
 * it will finish at the current speed. [compact] keeps to the typed title, leaving the room to the tiles.
 */
@Composable
internal fun PlayerVodHeading(
    meta: PlayerMeta,
    position: Long,
    duration: Long,
    currentSpeed: Float,
    compact: Boolean = false,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
            if (meta.subtitle.isNotBlank()) PlayerEyebrow(meta.subtitle)
            val name = meta.title.ifBlank { meta.channelName }
            var logoFailed by remember(meta.logoArtUrl) { mutableStateOf(false) }
            if (!compact && meta.logoArtUrl != null && !logoFailed) {
                AsyncImage(
                    model = meta.logoArtUrl,
                    contentDescription = name,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart,
                    onError = { logoFailed = true },
                    modifier = Modifier.width(InfoTileWidth).height(InfoTileHeight),
                )
            } else {
                DeckTitle(name)
            }
            if (!compact && (meta.cert != null || meta.facts.isNotBlank())) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                    meta.cert?.let { RatingBadge(it) }
                    Text(
                        meta.facts,
                        fontSize = ThemeSpec.Type.label,
                        color = PlayerChrome.inkMuted,
                        style = TextStyle(fontFamily = ThemeSpec.Font.broadcast, shadow = PlayerChrome.textLift),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!compact && meta.badges.isNotEmpty()) StreamBadgeRow(meta.badges)
        }
        if (duration > 0L) {
            val leftMs = ((duration - position) / currentSpeed.coerceAtLeast(0.25f)).toLong()
            Column(Modifier.padding(start = ThemeSpec.Space.xl, bottom = ThemeSpec.Space.xs), horizontalAlignment = Alignment.End) {
                Text(
                    stringResource(R.string.player_ends, hhmm(System.currentTimeMillis() + leftMs)),
                    fontSize = ThemeSpec.Type.meta,
                    fontWeight = FontWeight.SemiBold,
                    color = PlayerChrome.ink,
                    style = PlayerTabular,
                    maxLines = 1,
                )
                Text(
                    timeLeftLabel(leftMs),
                    fontSize = ThemeSpec.Type.label,
                    color = PlayerChrome.inkDim,
                    style = PlayerTabular,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Live: the channel's logo and remote number beside the programme on air, set like every other live stage.
 * The next programme has its own strip above the deck.
 */
@Composable
internal fun PlayerLiveHeading(
    meta: PlayerMeta,
    nowMs: Long,
    descriptionLines: Int,
) {
    val channel = meta.channelName.ifBlank { meta.title }
    Row(
        Modifier.fillMaxWidth().padding(bottom = ThemeSpec.Space.md),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xl),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
            NameLogo(channel, DpSize(ChannelLogoSize, ChannelLogoSize), meta.logoUrl)
            if (meta.channelNumber > 0) {
                Text(
                    meta.channelNumber.toString(),
                    fontSize = ThemeSpec.Type.titleL,
                    fontWeight = FontWeight.Bold,
                    color = PlayerChrome.ink,
                    style = PlayerTabular,
                    maxLines = 1,
                )
            }
        }
        StageCopy(
            title = meta.nowTitle.ifBlank { channel },
            slot = meta.nowSlot,
            now = nowMs,
            inks = StageInks.picture,
            modifier = Modifier.weight(1f),
            caption = channel.takeIf { meta.nowTitle.isNotBlank() },
            titleSize = ThemeSpec.Type.display,
            descriptionLines = descriptionLines,
        )
    }
}

/**
 * The scrubber: a hairline timeline broken at chapter starts, with a buffered lane, the played run in the
 * accent and a needle for the playhead. Focus thickens the line, lights the needle and floats the target
 * time above it; left/right move by ten seconds and OK toggles playback. A held key reports [onScrubbing]
 * so the player can follow the run of seeks.
 */
/** A held scrub key reaches the player at most this often; the release commits the rest. */
private const val SCRUB_SEEK_GAP_MS = 300L

@Composable
internal fun PlayerScrubber(
    position: Long,
    duration: Long,
    buffered: Long,
    chapters: List<Long>,
    onSeek: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    onScrubbing: (Boolean) -> Unit = {},
    /** Previews and screenshots render the focus look without a real focus owner. */
    focusedOverride: Boolean? = null,
) {
    val resources = LocalResources.current
    val interaction = remember { MutableInteractionSource() }
    val focusState by interaction.collectIsFocusedAsState()
    val focused = focusedOverride ?: focusState
    val trackHeight by animateDpAsState(if (focused) ScrubTrackFocused else ScrubTrackIdle, label = "scrubTrack")
    val needleHeight by animateDpAsState(if (focused) ScrubNeedleFocused else ScrubNeedleIdle, label = "scrubNeedle")

    // A run of presses adds up from the point the scrubber was focused at, so held right is not stuck
    // re-seeking the same second while the player clock catches up.
    var target by remember { mutableLongStateOf(position.coerceAtLeast(0L)) }
    LaunchedEffect(focused) { if (focused) target = position }
    LaunchedEffect(position, focused) { if (!focused) target = position }

    // The release never arrives when focus or the whole deck goes away under a held key.
    val scrubbing by rememberUpdatedState(onScrubbing)
    DisposableEffect(focused) { onDispose { scrubbing(false) } }

    // A held key repeats faster than a decoder can follow: the target moves on every press, the seek lands at most
    // once per [SCRUB_SEEK_GAP_MS], and the release lands on the target the run ended on.
    var lastSent by remember { mutableLongStateOf(-1L) }
    var sentAt by remember { mutableLongStateOf(0L) }

    fun step(direction: Int) {
        if (duration <= 0L) return
        target = (target + direction * SCRUB_STEP_MS).coerceIn(0L, duration)
        val now = SystemClock.elapsedRealtime()
        if (now - sentAt < SCRUB_SEEK_GAP_MS) return
        sentAt = now
        lastSent = target
        onSeek(target)
    }

    fun fraction(ms: Long) = if (duration > 0L) (ms.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val headFrac = fraction(if (focused) target else position)
    val playedFrac = fraction(position)
    val bufferedFrac = fraction(buffered)
    val cuts = remember(chapters, duration) { chapters.map(::fraction).filter { it > 0.004f && it < 0.996f }.sorted() }
    val light = playerLight()

    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(ScrubRowHeight)
                .onKeyEvent { ev ->
                    val direction =
                        when (ev.key) {
                            Key.DirectionLeft -> -1
                            Key.DirectionRight -> 1
                            else -> 0
                        }
                    if (ev.type == KeyEventType.KeyUp && direction != 0) {
                        // The last presses of the run may not have reached the player yet.
                        if (target != lastSent) {
                            lastSent = target
                            onSeek(target)
                        }
                        onScrubbing(false)
                        return@onKeyEvent true
                    }
                    if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                    if (direction != 0) {
                        if (ev.nativeKeyEvent.repeatCount > 0) onScrubbing(true)
                        step(direction)
                        return@onKeyEvent true
                    }
                    when (ev.key) {
                        Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> {
                            onTogglePlay()
                            true
                        }

                        else -> {
                            false
                        }
                    }
                }.semantics {
                    contentDescription =
                        resources.getString(R.string.player_timeline_of, deckClock(position), deckClock(duration))
                }.clickableTv(interaction) { onTogglePlay() },
        ) {
            if (focused) {
                Text(
                    deckClock(target),
                    fontSize = ThemeSpec.Type.label,
                    fontWeight = FontWeight.Bold,
                    color = PlayerChrome.onFocusFill,
                    style = PlayerTabular,
                    maxLines = 1,
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .atFraction(headFrac)
                            .clip(ThemeSpec.Card.tagShape)
                            .background(PlayerChrome.focusFill)
                            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.xs),
                )
            }
            Canvas(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(ChapterStripHeight)) {
                val w = size.width
                val cy = size.height / 2f
                val h = trackHeight.toPx()
                val gap = ThemeSpec.Space.sm.toPx()
                val bounds = listOf(0f) + cuts + listOf(1f)
                for (i in 0 until bounds.size - 1) {
                    val start = bounds[i] * w + if (i > 0) gap / 2f else 0f
                    val end = bounds[i + 1] * w - if (i < bounds.size - 2) gap / 2f else 0f
                    if (end <= start) continue

                    fun run(
                        until: Float,
                        color: Color,
                    ) {
                        val e = until.coerceIn(start, end)
                        if (e > start) drawRect(color, Offset(start, cy - h / 2f), Size(e - start, h))
                    }
                    run(end, PlayerChrome.track)
                    run(bufferedFrac * w, PlayerChrome.buffered)
                    run(playedFrac * w, light())
                }
                val nw = (if (focused) ChapterMarkerFocused else ChapterMarkerIdle).toPx()
                val nh = needleHeight.toPx()
                val x = (headFrac * w).coerceIn(nw / 2f, w - nw / 2f)
                drawRoundRect(PlayerChrome.ink, Offset(x - nw / 2f, cy - nh / 2f), Size(nw, nh), CornerRadius(nw / 2f))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(deckClock(position), fontSize = ThemeSpec.Type.label, color = PlayerChrome.inkMuted, style = PlayerTabular, maxLines = 1)
            Spacer(Modifier.weight(1f))
            if (focused) {
                Text(
                    stringResource(R.string.player_seek_ok_play_pause),
                    fontSize = ThemeSpec.Type.micro,
                    color = PlayerChrome.inkDim,
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
            }
            Text(deckClock(duration), fontSize = ThemeSpec.Type.label, color = PlayerChrome.inkMuted, style = PlayerTabular, maxLines = 1)
        }
    }
}

/** Places a child centred on [fraction] of the parent's width, held inside its edges. */
private fun Modifier.atFraction(fraction: Float): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0))
        val width = constraints.maxWidth
        layout(width, placeable.height) {
            val x = (width * fraction - placeable.width / 2f).roundToInt().coerceIn(0, (width - placeable.width).coerceAtLeast(0))
            placeable.place(x, 0)
        }
    }

/**
 * The transport: the play keys together on the left as one cluster, everything that opens or changes
 * something named in a pill on the right. Keys keep their footprint, so focus never shifts the layout.
 */
@Composable
internal fun PlayerTransport(
    modifier: Modifier = Modifier,
    isLive: Boolean,
    playing: Boolean,
    playModifier: Modifier,
    onPlayPause: () -> Unit,
    onLastChannel: (() -> Unit)?,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onPlayNext: (() -> Unit)?,
    onShowTracks: (TrackType) -> Unit,
    onSettings: () -> Unit,
    settingsOpen: Boolean,
    /** Opens the chapter row; null where there are no chapters to browse. */
    onChapters: (() -> Unit)? = null,
    chaptersOpen: Boolean = false,
    /** Shield-style remotes have no volume keys; this visible key is the reachable volume control. */
    volume: Float,
    onCycleVolume: () -> Unit,
    hostPanels: List<PlayerHostPanel>,
    /** Live: opens the TV guide; null where the channel has none. */
    onOpenGuide: (() -> Unit)? = null,
) {
    // One light travels the play cluster, so moving between keys reads as motion, not a blink.
    val glide = remember { FocusGlide() }

    @Composable
    fun Key(
        glyph: PlayerGlyph,
        label: String,
        onClick: () -> Unit,
    ) = PlayerBarIconButton(glyph, label, glide = glide, onClick = onClick)

    @Composable
    fun Pill(
        glyph: PlayerGlyph,
        label: String,
        active: Boolean = false,
        onClick: () -> Unit,
    ) = PlayerBarIconButton(glyph, label, active = active, alwaysLabel = true, onClick = onClick)

    Row(modifier.fillMaxWidth().height(PlaySize), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.glideHost(glide)) {
            GlideLight(glide)
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md), verticalAlignment = Alignment.CenterVertically) {
                if (!isLive) Key(PlayerGlyph.BACK, stringResource(R.string.player_back_10s), onClick = onBack)
                PlayerPrimaryButton(playing = playing, modifier = playModifier, glide = glide, onClick = onPlayPause)
                if (!isLive) Key(PlayerGlyph.FORWARD, stringResource(R.string.player_forward_10s), onClick = onForward)
                onPlayNext?.let { Key(PlayerGlyph.SKIP_NEXT, stringResource(R.string.player_next_2), onClick = it) }
            }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm), verticalAlignment = Alignment.CenterVertically) {
            if (isLive) {
                onOpenGuide?.let { Pill(PlayerGlyph.SCHEDULE, stringResource(R.string.nav_guide), onClick = it) }
                onLastChannel?.let { Pill(PlayerGlyph.HISTORY, stringResource(R.string.player_last_channel), onClick = it) }
            } else {
                onChapters?.let {
                    Pill(
                        PlayerGlyph.CHAPTERS,
                        stringResource(R.string.player_chapters),
                        active = chaptersOpen,
                        onClick = it,
                    )
                }
                Pill(PlayerGlyph.SUBS, stringResource(R.string.player_subtitles)) { onShowTracks(TrackType.SUBTITLE) }
                Pill(PlayerGlyph.TRACKS, stringResource(R.string.player_audio)) { onShowTracks(TrackType.AUDIO) }
            }
            Pill(
                PlayerGlyph.AUDIO,
                stringResource(R.string.player_volume, (volume * 100).roundToInt()),
                active = volume <= 0f,
                onClick = onCycleVolume,
            )
            hostPanels.forEach { panel ->
                when (panel.kind) {
                    PlayerHostPanelKind.COMMENTS -> {
                        Pill(
                            PlayerGlyph.COMMENTS,
                            stringResource(R.string.player_comments),
                            panel.open,
                            panel.onToggle,
                        )
                    }

                    PlayerHostPanelKind.LIVE_CHAT -> {
                        Pill(
                            PlayerGlyph.LIVE_CHAT,
                            stringResource(R.string.player_live_chat),
                            panel.open,
                            panel.onToggle,
                        )
                    }

                    PlayerHostPanelKind.QUEUE -> {
                        Pill(
                            PlayerGlyph.QUEUE,
                            stringResource(R.string.player_up_next),
                            panel.open,
                            panel.onToggle,
                        )
                    }

                    PlayerHostPanelKind.GAMES -> {
                        Pill(
                            PlayerGlyph.GAMES,
                            stringResource(R.string.player_games_on_now),
                            panel.open,
                            panel.onToggle,
                        )
                    }

                    PlayerHostPanelKind.RED_ZONE -> {
                        Pill(
                            PlayerGlyph.RED_ZONE,
                            stringResource(R.string.player_red_zone),
                            panel.open,
                            panel.onToggle,
                        )
                    }
                }
            }
            Pill(PlayerGlyph.SETTINGS, stringResource(R.string.nav_settings), active = settingsOpen, onClick = onSettings)
        }
    }
}

/** The transport's one large target: play/pause, clear at rest like the other keys and lit on focus. */
@Composable
private fun PlayerPrimaryButton(
    playing: Boolean,
    modifier: Modifier = Modifier,
    focusedOverride: Boolean? = null,
    /** The transport's travelling light; with it the button lends its focus look to the light. */
    glide: FocusGlide? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focusState by interaction.collectIsFocusedAsState()
    val focused = focusedOverride ?: focusState
    val pressed by interaction.collectIsPressedAsState()
    val selfLit = focused && glide == null
    val ink by animateColorAsState(
        if (focused) PlayerChrome.onFocusFill else PlayerChrome.ink,
        ThemeSpec.Motion.tweenMid(),
        label = "playInk",
    )
    val playDesc = stringResource(if (playing) R.string.player_pause else R.string.catalog_play)
    Box(
        modifier
            .size(PlaySize)
            .glideTarget(glide, focused)
            .focusLift(focusScaleState(selfLit, ThemeSpec.Focus.liftIcon, pressed))
            .playerKey(selfLit, active = false, PlayerKeyShape)
            .semantics { contentDescription = playDesc }
            .clickableTv(interaction) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        PlayerGlyphIcon(if (playing) PlayerGlyph.PAUSE else PlayerGlyph.PLAY, ink, PlayGlyphSize)
    }
}

/**
 * A transport key. At rest it is a bare glyph; focus lights it with the focus shadow and floats its label beneath,
 * outside its footprint, so the row never reflows. [alwaysLabel] makes it a labelled key instead, for places with
 * room to name every action.
 */
@Composable
internal fun PlayerBarIconButton(
    glyph: PlayerGlyph,
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    alwaysLabel: Boolean = false,
    /** Previews and screenshots render the focus look without a real focus owner. */
    focusedOverride: Boolean? = null,
    /** A row's travelling light: the key then leaves its focus fill to the light. */
    glide: FocusGlide? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focusState by interaction.collectIsFocusedAsState()
    val focused = focusedOverride ?: focusState
    val pressed by interaction.collectIsPressedAsState()
    val content by animateColorAsState(
        if (focused) PlayerChrome.onFocusFill else PlayerChrome.ink,
        ThemeSpec.Motion.tweenMid(),
        label = "keyInk",
    )
    if (alwaysLabel) {
        Row(
            modifier
                .height(ControlRowHeight)
                .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed))
                .playerKey(focused, active, PlayerKeyShape)
                .semantics { contentDescription = label }
                .clickableTv(interaction) { onClick() }
                .padding(horizontal = ThemeSpec.Space.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy),
        ) {
            PlayerGlyphIcon(glyph, content, ControlGlyphSize)
            Text(label, fontSize = ThemeSpec.Type.label, fontWeight = FontWeight.SemiBold, color = content, maxLines = 1)
        }
        return
    }
    val selfLit = focused && glide == null
    Box(modifier.size(KeySize).glideTarget(glide, focused)) {
        Box(
            Modifier
                .matchParentSize()
                .focusLift(focusScaleState(selfLit, ThemeSpec.Focus.liftIcon, pressed))
                .playerKey(selfLit, active && !focused, PlayerKeyShape)
                .semantics { contentDescription = label }
                .clickableTv(interaction) { onClick() },
            contentAlignment = Alignment.Center,
        ) {
            PlayerGlyphIcon(glyph, content, TrackGlyphSize)
        }
        if (focused) {
            Text(
                label,
                fontSize = ThemeSpec.Type.micro,
                fontWeight = FontWeight.SemiBold,
                color = PlayerChrome.ink,
                style = TextStyle(fontFamily = ThemeSpec.Font.broadcast, shadow = PlayerChrome.textLift),
                maxLines = 1,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .wrapContentWidth(unbounded = true)
                        .offset(y = TrackBadgeOffset),
            )
        }
    }
}

private data class QuickControl(
    val glyph: PlayerGlyph,
    val title: String,
    /** The setting's current value; blank for actions that open something rather than cycle a value. */
    val value: String,
    val onClick: () -> Unit,
)

/** The control centre: one tile per setting, its current value under its name. */
@Composable
internal fun PlayerSettingsTiles(
    onShowTracks: (TrackType) -> Unit,
    onShowDataPool: () -> Unit,
    onCycleAspect: () -> Unit,
    onCycleSpeed: () -> Unit,
    onCycleBoost: () -> Unit,
    onToggleNightMode: () -> Unit,
    onCycleSubScale: () -> Unit,
    onOpenSidePanel: (() -> Unit)?,
    onOpenGuide: (() -> Unit)?,
    onSourceSwitch: (() -> Unit)?,
    onMultiview: (() -> Unit)?,
    onOpenPictureInPicture: (() -> Unit)?,
    onSearch: (() -> Unit)?,
    aspectName: String,
    currentSpeed: Float,
    boostLevel: Int,
    nightMode: Boolean,
    subScale: Int,
    sleepMinutes: Int?,
    onCycleSleep: () -> Unit,
    onInfo: () -> Unit,
    loop: PlayerSwitch?,
    isLive: Boolean,
) {
    val controls =
        buildList {
            // Live: the channel list leads; the guide has its own key on the transport. That transport has no audio or
            // subtitle pills, so they sit here.
            if (isLive) {
                onOpenSidePanel?.let { add(QuickControl(PlayerGlyph.PANEL, stringResource(R.string.player_channels), "", it)) }
                add(QuickControl(PlayerGlyph.TRACKS, stringResource(R.string.player_audio), "") { onShowTracks(TrackType.AUDIO) })
                add(QuickControl(PlayerGlyph.SUBS, stringResource(R.string.player_subtitles), "") { onShowTracks(TrackType.SUBTITLE) })
            }
            add(QuickControl(PlayerGlyph.ASPECT, stringResource(R.string.settings_section_display), aspectName, onCycleAspect))
            if (!isLive) {
                val speed = "%.2f".format(currentSpeed).trimEnd('0').trimEnd('.') + "×"
                add(QuickControl(PlayerGlyph.SPEED, stringResource(R.string.player_speed), speed, onCycleSpeed))
                loop?.let {
                    val state = stringResource(if (it.on) R.string.settings_on else R.string.settings_off_2)
                    add(QuickControl(PlayerGlyph.REPEAT, stringResource(R.string.player_loop), state, it.onToggle))
                }
            }
            add(
                QuickControl(
                    PlayerGlyph.VOICE,
                    stringResource(R.string.player_dialogue),
                    stringResource(DialogueBoost.levelName(boostLevel)),
                    onCycleBoost,
                ),
            )
            val night = stringResource(if (nightMode) R.string.settings_on else R.string.settings_off_2)
            add(QuickControl(PlayerGlyph.AUDIO, stringResource(R.string.player_night_mode), night, onToggleNightMode))
            add(QuickControl(PlayerGlyph.SUBS_SIZE, stringResource(R.string.player_subs_size), "$subScale%", onCycleSubScale))
            sleepMinutes?.let {
                val left = if (it > 0) stringResource(R.string.player_sleep_minutes, it) else stringResource(R.string.player_sleep_off)
                add(QuickControl(PlayerGlyph.SLEEP, stringResource(R.string.player_sleep), left, onCycleSleep))
            }
            add(QuickControl(PlayerGlyph.INFO, stringResource(R.string.settings_info), "", onInfo))
            add(QuickControl(PlayerGlyph.STATS, stringResource(R.string.player_stats), "", onShowDataPool))
            onSourceSwitch?.let { add(QuickControl(PlayerGlyph.SOURCES, stringResource(R.string.settings_sources_2), "", it)) }
            onMultiview?.let { add(QuickControl(PlayerGlyph.MULTI, stringResource(R.string.player_multiview), "", it)) }
            onOpenPictureInPicture?.let { add(QuickControl(PlayerGlyph.PIP, stringResource(R.string.player_picture_in_picture), "", it)) }
            onSearch?.let { add(QuickControl(PlayerGlyph.SEARCH, stringResource(R.string.nav_search), "", it)) }
            if (!isLive) onOpenSidePanel?.let { add(QuickControl(PlayerGlyph.PANEL, stringResource(R.string.player_queue), "", it)) }
        }
    val columns = 5
    val tileHeight = 60.dp
    val rows = (controls.size + columns - 1) / columns
    Column(
        Modifier.fillMaxWidth().padding(top = ThemeSpec.Space.xl + ThemeSpec.Space.md),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            PlayerEyebrow(stringResource(R.string.nav_settings), color = PlayerChrome.inkDim)
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.player_ok_changes_back_closes),
                fontSize = ThemeSpec.Type.micro,
                color = PlayerChrome.inkDim,
                maxLines = 1,
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxWidth().height(tileHeight * rows + ThemeSpec.Space.md * (rows - 1)),
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
            userScrollEnabled = false,
        ) {
            items(controls, contentType = { it.glyph.name }) { control -> QuickControlTile(control, tileHeight) }
        }
    }
}

@Composable
private fun QuickControlTile(
    control: QuickControl,
    height: Dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(ThemeSpec.Card.corner)
    val content = if (focused) PlayerChrome.onFocusFill else PlayerChrome.ink
    Row(
        Modifier
            .fillMaxWidth()
            .height(height)
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed))
            .playerKey(focused, active = false, shape)
            .semantics { contentDescription = listOf(control.title, control.value).filter { it.isNotBlank() }.joinToString(", ") }
            .clickableTv(interaction) { control.onClick() }
            .padding(horizontal = ThemeSpec.Space.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        PlayerGlyphIcon(control.glyph, content, TrackGlyphSize)
        Column(Modifier.weight(1f)) {
            Text(
                control.title,
                fontSize = ThemeSpec.Type.label,
                fontWeight = FontWeight.SemiBold,
                color = content,
                // A tile with no value under its name has the room to wrap a long one.
                maxLines = if (control.value.isBlank()) 2 else 1,
                lineHeight = ThemeSpec.Type.label * 1.2f,
                overflow = TextOverflow.Ellipsis,
            )
            if (control.value.isNotBlank()) {
                Text(
                    control.value,
                    fontSize = ThemeSpec.Type.micro,
                    color = if (focused) content.copy(alpha = 0.66f) else PlayerChrome.inkDim,
                    style = PlayerTabular,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
