@file:UnstableApi

package com.carteltv.tv.ui.sports

import android.util.Log
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.espn.GameChannelResolver
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.ScoreboardModel
import com.carteltv.tv.data.espn.SportsTimeZone
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.engine.playback.LenientMediaSourceFactory
import com.carteltv.tv.engine.playback.LiveRetryDataSource
import com.carteltv.tv.engine.stability.ChannelTuneRecoveryPolicy
import com.carteltv.tv.engine.stability.LiveLoadErrorPolicy
import com.carteltv.tv.engine.stability.PlaybackFailure
import com.carteltv.tv.ui.components.FilterChip
import com.carteltv.tv.ui.components.rememberAppStarted
import com.carteltv.tv.ui.components.rememberClock
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.player.buildCartelPlayer
import com.carteltv.tv.ui.player.cartelExtractors
import com.carteltv.tv.ui.player.cartelHttpFactory
import com.carteltv.tv.ui.player.cartelLiveMediaItem
import com.carteltv.tv.ui.player.providerDataSource
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The previewed game: its channels, the one player behind both pictures, and the game view.

/**
 * The channels that carry one game, best first, and the one playing. A channel that stops is marked and the
 * next in the list takes over.
 */
@Stable
internal class LiveFeed(
    val gameKey: String,
    val channels: List<GameChannelResolver.Match>,
) {
    var index by mutableIntStateOf(0)
        private set
    var dropped by mutableStateOf(emptySet<Int>())
        private set

    /** The channel that stopped last, until the viewer picks one. */
    var stopped by mutableStateOf<GameChannelResolver.Match?>(null)
        private set

    /** Counts the viewer's picks, so choosing the same channel again tunes it afresh. */
    var attempt by mutableIntStateOf(0)
        private set

    val current: GameChannelResolver.Match? get() = channels.getOrNull(index)
    val exhausted: Boolean get() = index in dropped

    fun pick(at: Int) {
        dropped = dropped - at
        stopped = null
        index = at
        attempt++
    }

    fun drop() {
        stopped = current
        dropped = dropped + index
        channels.indices.firstOrNull { it !in dropped }?.let { index = it }
    }
}

/** Bounded transient-error retries for the embedded feed before it is dropped. */
private const val FEED_RETRIES = 3

/** One player for the feed's current channel, released whenever the app is not on screen. */
@Composable
internal fun rememberFeedPlayer(feed: LiveFeed?): ExoPlayer? {
    val context = LocalContext.current
    val started = rememberAppStarted()
    val client = ProviderSession.current
    val url = feed?.current?.let { client?.liveUrl(it.stream.streamId) }
    val player =
        remember(url, feed?.attempt, started) {
            if (url == null || !started) {
                null
            } else {
                val meta = ProviderSession.current?.streamMeta(url)
                buildCartelPlayer(
                    context,
                    live = true,
                    sourceFactory =
                        LenientMediaSourceFactory(
                            providerDataSource(context, LiveRetryDataSource.Factory(cartelHttpFactory(meta?.headers.orEmpty()))),
                            cartelExtractors(context),
                            loadErrorPolicy = LiveLoadErrorPolicy(),
                        ),
                ).build().apply {
                    setMediaItem(cartelLiveMediaItem(url, meta))
                    prepare()
                    playWhenReady = true
                }
            }
        }
    val scope = rememberCoroutineScope()
    DisposableEffect(player) {
        if (player == null) return@DisposableEffect onDispose {}
        var transientRetries = 0
        var retryJob: Job? = null
        val listener =
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) transientRetries = 0
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                        player.seekToDefaultPosition()
                        player.prepare()
                        return
                    }
                    // A transient feed drop reloads at the live edge a bounded number of times before it is dropped.
                    val sessionLimit = PlaybackFailure.of(error) == PlaybackFailure.SessionLimit
                    val transient = ChannelTuneRecoveryPolicy.classify(error) == ChannelTuneRecoveryPolicy.Failure.TRANSIENT
                    if (!sessionLimit && transient && transientRetries < FEED_RETRIES) {
                        transientRetries++
                        retryJob =
                            scope.launch {
                                delay(1_000L shl (transientRetries - 1))
                                player.seekToDefaultPosition()
                                player.prepare()
                            }
                        return
                    }
                    // The message can carry the stream URL, and provider URLs carry the account's sign-in.
                    Log.w("CartelSports", "Feed error [${error.errorCodeName}]")
                    feed?.drop()
                }
            }
        player.addListener(listener)
        onDispose {
            retryJob?.cancel()
            player.removeListener(listener)
            player.release()
        }
    }
    return player
}

@Composable
internal fun FeedPicture(
    player: ExoPlayer,
    modifier: Modifier,
) {
    AndroidView(
        factory = { view ->
            PlayerView(view).apply {
                useController = false
                isFocusable = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                keepScreenOn = true
            }
        },
        update = { view -> if (view.player !== player) view.player = player },
        onRelease = { view -> view.player = null },
        modifier = modifier,
    )
}

// 16:9, sized so the picture, its caption and the other games' row fit inside the safe area.
private val PictureWidth = 560.dp
private val PictureHeight = 315.dp
private val PictureShape = RoundedCornerShape(ThemeSpec.Card.cornerLg)

/**
 * The game view: the picture with its score bug, what is on air, the game's channels down the side and the other
 * live games underneath. OK on the picture opens the full player.
 */
@Composable
internal fun GameView(
    game: Game,
    feed: LiveFeed,
    player: ExoPlayer?,
    others: List<Game>,
    shielded: Boolean,
    onShield: () -> Unit,
    onSwitch: (Game) -> Unit,
    onPick: (Int) -> Unit,
    onFullScreen: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val (league, g) = game
        val zone = SportsTimeZone.live
        val now = rememberClock(1_000L).time
        val bug = ScoreboardModel.build(g, now, zone, shielded)
        val colors = teamColors(g)
        Row(
            Modifier
                .fillMaxSize()
                .background(ThemeSemantics.stage)
                .background(teamWash(colors))
                .padding(horizontal = ThemeSpec.Safe.horizontal, vertical = ThemeSpec.Safe.vertical),
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.gutter),
        ) {
            Column(Modifier.width(PictureWidth), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                Box(Modifier.size(PictureWidth, PictureHeight)) {
                    BoardCard(Modifier.fillMaxSize(), onClick = onFullScreen) {}
                    // Inset by the ring's width, so the focus ring draws around the picture rather than over it.
                    Box(Modifier.fillMaxSize().padding(ThemeSpec.Focus.ringWidth).clip(PictureShape)) {
                        if (player != null) FeedPicture(player, Modifier.fillMaxSize())
                    }
                    val stopped = feed.stopped
                    if (stopped != null) {
                        Banner(
                            if (feed.exhausted) {
                                stringResource(R.string.sports_no_channel_switch, channelName(stopped))
                            } else {
                                stringResource(
                                    R.string.sports_switched_channel,
                                    channelName(stopped),
                                    feed.current?.let(::channelName).orEmpty(),
                                )
                            },
                            Modifier.align(Alignment.TopStart).padding(ThemeSpec.Space.lg),
                        )
                    }
                    Banner(
                        listOfNotNull(
                            "${bug.away.name} ${bug.away.score.orEmpty()}".trim(),
                            "${bug.home.name} ${bug.home.score.orEmpty()}".trim(),
                            bug.status,
                        ).joinToString("   "),
                        Modifier.align(Alignment.BottomCenter).padding(bottom = ThemeSpec.Space.lg),
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.sports_matchup_at, bug.away.name, bug.home.name),
                            fontSize = ThemeSpec.Type.body,
                            fontFamily = ThemeSpec.Font.display,
                            fontWeight = FontWeight.Bold,
                            color = ThemeSemantics.onMedia,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Muted(
                            listOfNotNull(LeagueCatalog.displayName(league), bug.place ?: bug.networks.firstOrNull()).joinToString(" · "),
                            ThemeSpec.Type.micro,
                        )
                    }
                    Muted(
                        stringResource(
                            R.string.sports_watching_on,
                            feed.current?.let(::channelName).orEmpty(),
                            feed.index + 1,
                            feed.channels.size,
                        ),
                        ThemeSpec.Type.micro,
                        Modifier.padding(start = ThemeSpec.Space.md),
                    )
                }
                // Wider than the column by its focus room on each side, so the cards line up with the picture's edges.
                LazyRow(
                    Modifier.requiredWidth(PictureWidth + ThemeSpec.Space.cozy * 2).restoreRowFocus(),
                    contentPadding = PaddingValues(ThemeSpec.Space.cozy),
                    horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
                ) {
                    items(others, key = ::gameKey) { other ->
                        OtherGame(other, shielded) { onSwitch(other) }
                    }
                }
            }
            ChannelList(feed, shielded, onShield, onPick, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

private fun channelName(match: GameChannelResolver.Match): String = GuideModel.displayName(match.stream.name)

@Composable
private fun Banner(
    text: String,
    modifier: Modifier,
) {
    Text(
        text,
        fontSize = ThemeSpec.Type.meta,
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = FontWeight.Bold,
        color = ThemeSemantics.onMedia,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier =
            modifier
                .clip(ThemeSpec.Card.tagShape)
                .background(ThemeSemantics.mediaInk.copy(alpha = 0.90f))
                .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.cozy),
    )
}

@Composable
private fun ChannelList(
    feed: LiveFeed,
    shielded: Boolean,
    onShield: () -> Unit,
    onPick: (Int) -> Unit,
    modifier: Modifier,
) {
    // The list opens on the channel playing now, so it is the first composed card and takes entry focus. A
    // fallback requester cannot do this safely: the card is disposed when the list is scrolled away from it.
    val state = rememberLazyListState(initialFirstVisibleItemIndex = feed.index)
    Column(modifier.padding(ThemeSpec.Space.lg)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.sports_channels_tab),
                fontSize = ThemeSpec.Type.body,
                fontFamily = ThemeSpec.Font.display,
                fontWeight = FontWeight.Bold,
                color = ThemeSemantics.textEmphatic,
                modifier = Modifier.weight(1f),
            )
            FilterChip(spoilerLabel(shielded), shielded, compact = true, onClick = onShield)
        }
        Spacer(Modifier.height(ThemeSpec.Space.sm))
        LazyColumn(
            Modifier.restoreRowFocus(),
            state = state,
            contentPadding = PaddingValues(ThemeSpec.Space.cozy),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        ) {
            itemsIndexed(feed.channels, key = { _, it -> it.stream.streamId }) { i, match ->
                val on = i == feed.index
                val dead = i in feed.dropped
                val fill = if (on) ThemeSemantics.accent.copy(alpha = 0.3f) else ThemeSemantics.signature.copy(alpha = 0.07f)
                BoardCard(
                    Modifier.fillMaxWidth(),
                    onClick = { onPick(i) },
                    fill = SolidColor(fill),
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                channelName(match),
                                fontSize = ThemeSpec.Type.label,
                                fontWeight = FontWeight.SemiBold,
                                color = ThemeSemantics.onMedia,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            val state =
                                if (dead) {
                                    stringResource(R.string.sports_dropped)
                                } else if (on) {
                                    stringResource(R.string.sports_playing)
                                } else {
                                    null
                                }
                            state?.let { Text(it, fontSize = ThemeSpec.Type.micro, color = ThemeSemantics.accentBright, maxLines = 1) }
                        }
                        Muted(matchReasonLabel(match.reason), ThemeSpec.Type.micro)
                    }
                }
            }
            if (feed.channels.size > 1) {
                item(key = "note") { Muted(stringResource(R.string.sports_next_failover), ThemeSpec.Type.micro) }
            }
        }
    }
}

@Composable
private fun OtherGame(
    game: Game,
    shielded: Boolean,
    onClick: () -> Unit,
) {
    val (league, g) = game
    val now = rememberClock(60_000L).time
    val bug = ScoreboardModel.build(g, now, SportsTimeZone.live, shielded)
    BoardCard(Modifier.size(146.dp, 100.dp), onClick = onClick, fill = teamWash(teamColors(g))) {
        Column(Modifier.fillMaxSize()) {
            Muted("${LeagueCatalog.displayName(league)} · ${bug.status}", ThemeSpec.Type.micro)
            Spacer(Modifier.weight(1f))
            CardSide(bug.away, bug, away = true, record = false)
            CardSide(bug.home, bug, away = false, record = false)
        }
    }
}

@Composable internal fun spoilerLabel(shielded: Boolean): String =
    stringResource(if (shielded) R.string.sports_spoiler_on else R.string.sports_spoiler_off)
