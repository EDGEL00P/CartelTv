@file:UnstableApi

package com.carteltv.tv.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.scrape.ReleaseQuality
import com.carteltv.tv.engine.playback.PlaybackSync
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlin.math.abs

/**
 * The viewer's timing corrections for one player: subtitles against the picture, kept per title, and
 * sound against the picture, kept once for the whole setup. The host builds its player on [sync];
 * the track pickers show the values and change them through [set].
 */
@Stable
class PlayerTiming internal constructor(
    private val refId: String,
    private val live: Boolean,
    streamUrl: String = "",
) {
    /** The release group of the playing file, when its name carries one; rips of a title sync differently. */
    private val releaseGroup: String? =
        streamUrl
            .substringAfterLast('/')
            .takeIf { it.isNotBlank() }
            ?.let {
                com.carteltv.tv.data.scrape.ReleaseQuality
                    .group(it)
            }

    /** What the player's sample streams and audio sink read while they run. */
    val sync =
        PlaybackSync(
            subtitleMs = subtitleStart(),
            audioMs = AppPreferences.playback.audioSyncMs,
        )

    private fun subtitleStart(): Int {
        if (live) return 0
        val groupOffset = releaseGroup?.let { AppPreferences.playback.titleGroupSubtitleOffsetMs(refId, it) }
        return groupOffset ?: AppPreferences.playback.titleSubtitleOffsetMs(refId)
    }

    private var subtitleMs by mutableIntStateOf(sync.subtitleMs)
    private var audioMs by mutableIntStateOf(sync.audioMs)

    /** Subtitle timing is a title's; a live channel's player is built without it. */
    internal fun offers(type: TrackType): Boolean = type == TrackType.AUDIO || !live

    internal fun ms(type: TrackType): Int = if (type == TrackType.AUDIO) audioMs else subtitleMs

    internal fun set(
        type: TrackType,
        ms: Int,
        player: ExoPlayer,
    ) {
        if (type == TrackType.AUDIO) {
            sync.audioMs = ms
            audioMs = sync.audioMs
            AppPreferences.playback.audioSyncMs = audioMs
            if (audioMs != 0) endTunneling(player)
        } else {
            sync.subtitleMs = ms
            subtitleMs = sync.subtitleMs
            if (refId.isNotBlank()) {
                AppPreferences.playback.setTitleSubtitleOffsetMs(refId, subtitleMs)
                releaseGroup?.let { AppPreferences.playback.setTitleGroupSubtitleOffsetMs(refId, it, subtitleMs) }
            }
        }
    }

    /** A tunneled decoder takes its timing from the audio track itself, so the delay needs it off. */
    private fun endTunneling(player: ExoPlayer) {
        val selector = player.trackSelector as? DefaultTrackSelector ?: return
        if (selector.parameters.tunnelingEnabled) selector.setParameters(selector.buildUponParameters().setTunnelingEnabled(false))
    }
}

internal fun timingStepMs(type: TrackType): Int = if (type == TrackType.AUDIO) PlaybackSync.AUDIO_STEP_MS else PlaybackSync.SUBTITLE_STEP_MS

/** "+1.2 s" for subtitles, "+75 ms" for audio; zero carries no sign. */
internal fun timingLabel(
    type: TrackType,
    ms: Int,
): String {
    val sign =
        when {
            ms > 0 -> "+"
            ms < 0 -> "−"
            else -> ""
        }
    val size = abs(ms)
    return if (type == TrackType.AUDIO) "$sign$size ms" else "$sign${size / 1000}.${size % 1000 / 100} s"
}

@Composable
private fun timingTitle(type: TrackType): String =
    stringResource(if (type == TrackType.AUDIO) R.string.player_audio_delay else R.string.player_subtitle_timing)

/** Which way the correction moves things, in words. */
@Composable
private fun timingEffect(
    type: TrackType,
    ms: Int,
): String =
    stringResource(
        when {
            type == TrackType.AUDIO && ms > 0 -> R.string.player_sound_plays_later
            type == TrackType.AUDIO && ms < 0 -> R.string.player_sound_plays_earlier
            type == TrackType.AUDIO -> R.string.player_sound_in_step
            ms > 0 -> R.string.player_subtitles_appear_later
            ms < 0 -> R.string.player_subtitles_appear_earlier
            else -> R.string.player_subtitles_in_step
        },
    )

/** The picker's way in to the correction: shows the value now, OK opens [TimingBar] over the clear picture. */
@Composable
internal fun TimingRow(
    type: TrackType,
    ms: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) = PickerActionRow(PlayerGlyph.SYNC, timingTitle(type), timingEffect(type, ms), timingLabel(type, ms), modifier, onClick)

/**
 * The correction itself, as a strip along the top so the picture and the subtitles stay in view while
 * the viewer judges them. Left and Right step the value, OK returns it to zero; the host closes it on Back.
 */
@Composable
internal fun TimingBar(
    type: TrackType,
    ms: Int,
    onSet: (Int) -> Unit,
) {
    val focus = remember { FocusRequester() }
    val step = timingStepMs(type)
    LaunchedEffect(Unit) { suspendRunCatching { focus.awaitFocus() } }
    Box(Modifier.fillMaxSize().padding(top = ThemeSpec.Safe.vertical), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier
                .trapFocus()
                .widthIn(max = 620.dp)
                .playerPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                .focusRequester(focus)
                .onPreviewKeyEvent { ev ->
                    val nudge =
                        when (ev.key) {
                            Key.DirectionLeft -> -step

                            Key.DirectionRight -> step

                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> 0

                            // Up and Down have nowhere to go; swallowing them keeps focus on the strip.
                            Key.DirectionUp, Key.DirectionDown -> return@onPreviewKeyEvent true

                            else -> return@onPreviewKeyEvent false
                        }
                    if (ev.type == KeyEventType.KeyDown) onSet(if (nudge == 0) 0 else ms + nudge)
                    true
                }.focusable()
                .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
        ) {
            PlayerGlyphIcon(PlayerGlyph.SYNC, ThemeSemantics.accentBright, 22.dp)
            Column(Modifier.weight(1f, fill = false)) {
                Text(
                    timingTitle(type),
                    fontSize = ThemeSpec.Type.meta,
                    fontWeight = FontWeight.Bold,
                    fontFamily = ThemeSpec.Font.broadcast,
                    color = PlayerChrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.player_timing_keys),
                    fontSize = ThemeSpec.Type.label,
                    color = PlayerChrome.inkDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    timingLabel(type, ms),
                    fontSize = ThemeSpec.Type.title,
                    fontWeight = FontWeight.Bold,
                    style = PlayerTabular,
                    color = PlayerChrome.onFocusFill,
                    maxLines = 1,
                    modifier =
                        Modifier
                            .clip(
                                ThemeSpec.Card.tagShape,
                            ).background(PlayerChrome.focusFill)
                            .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.xs),
                )
                Text(
                    timingEffect(type, ms),
                    fontSize = ThemeSpec.Type.label,
                    color = PlayerChrome.inkMuted,
                    maxLines = 1,
                )
            }
        }
    }
}
