package com.carteltv.tv.ui.player

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusScaleState

/** The countdown bar drains in real time, so its tween is the wall clock rather than a UI transition. */
private const val COUNTDOWN_DRAIN_MS = 1_000

/**
 * The countdown for what plays next, shown in a title's last seconds. One card on every player:
 * bottom-right, "Play now" focused when it appears, Back on the remote cancels it. The host decides
 * when it shows and how long it counts: [countdownSeconds] is the length the bar drains over.
 */
@Composable
fun UpNextCard(
    title: String,
    secondsLeft: Int,
    countdownSeconds: Int,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    thumbUrl: String? = null,
    startMs: Long = 0L,
    durationMs: Long = 0L,
    onSetReminder: (() -> Unit)? = null,
    overview: String? = null,
    subtitle: String? = null,
) {
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { suspendRunCatching { playFocus.awaitFocus() } }
    // Seconds tick in whole steps; the bar drains through each one so it never jumps.
    val left by animateFloatAsState(
        targetValue = (secondsLeft - 1).coerceAtLeast(0) / countdownSeconds.coerceAtLeast(1).toFloat(),
        animationSpec = tween(durationMillis = COUNTDOWN_DRAIN_MS, easing = LinearEasing),
        label = "upNextLeft",
    )
    val detail =
        buildList {
            if (!subtitle.isNullOrBlank()) add(subtitle)
            if (startMs > 0L) {
                add(
                    com.carteltv.tv.ui.live
                        .hhmm(startMs),
                )
            }
            if (durationMs > 0L) add(deckClock(durationMs))
        }.joinToString(" \u00b7 ")
    Column(
        modifier
            .width(UpNextWidth)
            .background(PlayerChrome.sheet, RoundedCornerShape(ThemeSpec.Card.corner))
            .padding(ThemeSpec.Space.md),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
            if (!thumbUrl.isNullOrBlank()) {
                Box(
                    Modifier
                        .width(UpNextThumbWidth)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                        .background(PlayerChrome.well),
                ) {
                    coil3.compose.AsyncImage(
                        model = thumbUrl,
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    UpNextBar(left, Modifier.align(Alignment.BottomStart))
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.player_up_next_in, secondsLeft),
                    fontSize = ThemeSpec.Type.label,
                    color = PlayerChrome.inkMuted,
                    maxLines = 1,
                )
                Text(
                    title,
                    fontSize = ThemeSpec.Type.meta,
                    color = PlayerChrome.ink,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = ThemeSpec.Space.xs),
                )
                if (detail.isNotBlank()) {
                    Text(
                        detail,
                        fontSize = ThemeSpec.Type.label,
                        color = PlayerChrome.inkDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = ThemeSpec.Space.xs),
                    )
                }
            }
        }
        if (thumbUrl.isNullOrBlank()) {
            UpNextBar(left, Modifier.padding(top = ThemeSpec.Space.md))
        }
        if (!overview.isNullOrBlank()) {
            Text(
                overview,
                fontSize = ThemeSpec.Type.label,
                color = PlayerChrome.inkMuted,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = ThemeSpec.Space.md),
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
            modifier = Modifier.fillMaxWidth().padding(top = ThemeSpec.Space.md),
        ) {
            ActionButton(
                stringResource(R.string.player_play_now),
                filled = true,
                modifier = Modifier.focusRequester(playFocus),
            ) { onPlayNow() }
            onSetReminder?.let { set ->
                ActionButton(stringResource(R.string.player_set_reminder), filled = false) { set() }
            }
            ActionButton(stringResource(R.string.common_cancel), filled = false) { onCancel() }
        }
    }
}

/** What is left of the countdown, as a thin line along the bottom edge of whatever it sits in. */
@Composable
private fun UpNextBar(
    left: Float,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().height(UpNextBarHeight).background(PlayerChrome.track)) {
        Box(Modifier.fillMaxWidth(left.coerceIn(0f, 1f)).fillMaxHeight().background(PlayerChrome.ink))
    }
}

private val UpNextWidth = 440.dp
private val UpNextThumbWidth = 160.dp
private val UpNextBarHeight = 3.dp
private val InfoPanelMaxWidth = 680.dp
private val InfoPanelMaxHeight = 480.dp
private val InfoGlyphSize = 22.dp
private val DangerGlyphSize = 26.dp
private val ActionMinWidth = 150.dp
private val EpisodeThumbWidth = 248.dp
private val EpisodeThumbHeight = 140.dp
private val ProgressBarHeight = 5.dp
private val ProgressKnob = 10.dp
private val StatusDot = 6.dp
private val BufferingStroke = 2.5.dp

/**
 * What to say when a stream could not be played, the same on every player. [message] is for the
 * viewer; [detail] is the raw error code and stays out of sight until focus moves onto "Details".
 * Back closes the player from here, so the remote is not routed while this card is up.
 */
@Composable
fun PlayerErrorCard(
    message: String,
    detail: String?,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    retryLabel: String = stringResource(R.string.catalog_retry),
    /** Set when another app can play what this player cannot: the filled action leaves for it instead of retrying. */
    onOpenExternal: (() -> Unit)? = null,
    /** Set when a queue has a video behind this one: skipping the dead one keeps the list going. */
    onNext: (() -> Unit)? = null,
    /** A line under the message, such as the seconds before the card moves on by itself. */
    note: String? = null,
) {
    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(message) { suspendRunCatching { retryFocus.awaitFocus() } }
    Box(
        modifier.fillMaxSize().background(ThemeSemantics.scrimModal),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .trapFocus()
                .widthIn(max = InfoPanelMaxWidth)
                // On the 540dp stage a long message plus the revealed detail can overrun: cap and scroll inside.
                .heightIn(max = InfoPanelMaxHeight)
                .verticalScroll(rememberScrollState())
                .playerPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                .padding(ThemeSpec.Space.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PlayerGlyphIcon(PlayerGlyph.INFO, ThemeSemantics.danger, DangerGlyphSize)
            Spacer(Modifier.height(ThemeSpec.Space.md))
            Text(
                stringResource(R.string.player_unable_to_play_this_video),
                fontSize = ThemeSpec.Type.titleL,
                fontWeight = FontWeight.Bold,
                fontFamily = ThemeSpec.Font.broadcast,
                color = PlayerChrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(ThemeSpec.Space.sm))
            Text(
                message,
                fontSize = ThemeSpec.Type.meta,
                color = PlayerChrome.inkMuted,
                maxLines = 3,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
            )
            if (note != null) {
                Spacer(Modifier.height(ThemeSpec.Space.sm))
                Text(
                    note,
                    fontSize = ThemeSpec.Type.meta,
                    color = PlayerChrome.inkMuted,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(ThemeSpec.Space.lg))
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
                // One filled action, and it is the one that keeps watching: the next video, else the app that can
                // play this one, else a retry. The first focus follows it.
                val leadFocus =
                    if (onNext == null) {
                        Modifier.widthIn(min = ActionMinWidth).focusRequester(retryFocus)
                    } else {
                        Modifier.widthIn(min = ActionMinWidth)
                    }
                if (onNext != null) {
                    ActionButton(
                        stringResource(R.string.youtube_next),
                        filled = true,
                        modifier = Modifier.widthIn(min = ActionMinWidth).focusRequester(retryFocus),
                    ) { onNext() }
                }
                when {
                    onOpenExternal != null ->
                        ActionButton(
                            stringResource(R.string.youtube_open_in),
                            filled = onNext == null,
                            modifier = leadFocus,
                        ) { onOpenExternal() }
                    onNext == null -> ActionButton(retryLabel, filled = true, modifier = leadFocus) { onRetry() }
                }
                ActionButton(
                    stringResource(R.string.settings_close_2),
                    filled = false,
                    modifier = Modifier.widthIn(min = ActionMinWidth),
                ) { onClose() }
            }
            if (detail != null) {
                var onDetails by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(ThemeSpec.Card.corner)
                Spacer(Modifier.height(ThemeSpec.Space.lg))
                // The deck's one focus treatment: clear at rest, lit and lifted on focus. The detail text below is the focus reveal.
                Row(
                    Modifier
                        .focusLift(focusScaleState(onDetails, ThemeSpec.Focus.liftCompact))
                        .playerKey(onDetails, active = false, shape)
                        .onFocusChanged { onDetails = it.isFocused }
                        .focusable()
                        .padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
                ) {
                    PlayerGlyphIcon(PlayerGlyph.INFO, if (onDetails) PlayerChrome.onFocusFill else PlayerChrome.ink, InfoGlyphSize)
                    Text(
                        stringResource(R.string.player_details),
                        fontSize = ThemeSpec.Type.meta,
                        fontWeight = FontWeight.Medium,
                        color = if (onDetails) PlayerChrome.onFocusFill else PlayerChrome.ink,
                    )
                }
                if (onDetails) {
                    Text(
                        detail,
                        fontSize = ThemeSpec.Type.label,
                        color = PlayerChrome.inkDim,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = ThemeSpec.Space.xs),
                    )
                }
            }
            Text(
                stringResource(R.string.player_press_back_to_close),
                fontSize = ThemeSpec.Type.label,
                color = PlayerChrome.inkDim,
                maxLines = 1,
                modifier = Modifier.padding(top = ThemeSpec.Space.lg),
            )
        }
    }
}

/** Where the pending seek will land: its frame when the provider has one, the time, and a thin progress line. */
@Composable
internal fun SeekHud(
    targetMs: Long,
    durationMs: Long,
    thumb: Bitmap?,
    modifier: Modifier = Modifier,
) {
    val frac = if (durationMs > 0) (targetMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Column(modifier.fillMaxWidth()) {
        thumb?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier =
                    Modifier
                        .padding(start = ThemeSpec.Safe.horizontal, bottom = ThemeSpec.Space.sm)
                        .width(EpisodeThumbWidth)
                        .height(EpisodeThumbHeight)
                        .clip(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                        .border(ThemeSpec.Space.hair, PlayerChrome.hairline, RoundedCornerShape(ThemeSpec.Card.cornerLg)),
            )
        }
        Text(
            deckClock(targetMs) + if (durationMs > 0) " / " + deckClock(durationMs) else "",
            fontSize = ThemeSpec.Type.title,
            fontWeight = FontWeight.Bold,
            color = PlayerChrome.ink,
            fontFamily = ThemeSpec.Font.mono,
            // The deck is hidden while the HUD shows, so the time sits on bare video: it carries its own sheet.
            modifier =
                Modifier
                    .padding(start = ThemeSpec.Safe.horizontal, bottom = ThemeSpec.Safe.vertical + ThemeSpec.Space.xs)
                    .playerPane(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                    .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.sm),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            Modifier
                .fillMaxWidth()
                .padding(bottom = ThemeSpec.Safe.vertical)
                .height(ProgressBarHeight)
                .background(PlayerChrome.track),
        ) {
            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().playerLit())
            BoxWithConstraints(Modifier.fillMaxWidth().height(ProgressBarHeight)) {
                Box(
                    Modifier
                        .offset(x = (maxWidth - ProgressKnob) * frac)
                        .size(ProgressKnob)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(PlayerChrome.ink),
                )
            }
        }
    }
}

/** Live only: where the viewer stands against the live edge after a left/right press. */
@Composable
internal fun LiveOffsetPill(
    behindMs: Long,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .playerPane(RoundedCornerShape(ThemeSpec.Card.cornerSm))
            .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        if (behindMs < 0) {
            LiveDot(color = ThemeSemantics.live)
        } else {
            Box(Modifier.size(StatusDot).clip(androidx.compose.foundation.shape.CircleShape).background(PlayerChrome.inkDim))
        }
        Text(
            if (behindMs <
                0
            ) {
                stringResource(R.string.player_watching_live)
            } else {
                stringResource(R.string.player_s_behind_live).format(deckClock(behindMs))
            },
            fontSize = ThemeSpec.Type.meta,
            fontWeight = FontWeight.Bold,
            color = PlayerChrome.ink,
            style = PlayerTabular,
            maxLines = 1,
        )
    }
}

/**
 * A thin ring turning in the picture's ink, on a faint disc so it still reads over a white frame. No label:
 * the ring is the universal sign, and words over the picture would be one more thing to read.
 */
@Composable
internal fun BufferingIndicator(modifier: Modifier = Modifier) {
    val label = stringResource(R.string.player_buffering)
    Box(
        modifier
            .size(BufferingDisc)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(PlayerChrome.floor.copy(alpha = 0.35f))
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        // tv-material ships no progress indicator, so this is the Compose Material one the app already depends on.
        androidx.compose.material3.CircularProgressIndicator(
            modifier = Modifier.size(BufferingRing),
            color = PlayerChrome.ink,
            trackColor = Color.Transparent,
            strokeWidth = BufferingStroke,
            strokeCap = StrokeCap.Round,
        )
    }
}

private val BufferingDisc = 64.dp
private val BufferingRing = 40.dp

/** m:ss, or h:mm:ss from an hour up; never negative. */
internal fun deckClock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
