@file:UnstableApi

package com.carteltv.tv.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.carteltv.tv.data.badges.BadgePacks
import com.carteltv.tv.data.badges.StreamBadge
import com.carteltv.tv.engine.playback.SourceDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The active badge pack's artwork for what is playing, as Nuvio's player shows it: matched against the formats the
 * decoders are fed, which change with an audio track or a variant switch, then the source's own texts. Badges
 * without artwork stay on the source list.
 */
@Composable
internal fun rememberPlayerPackBadges(
    player: ExoPlayer,
    details: SourceDetails,
): List<StreamBadge> {
    var video by remember(player) { mutableStateOf(player.videoFormat) }
    var audio by remember(player) { mutableStateOf(player.audioFormat) }
    DisposableEffect(player) {
        val listener =
            object : AnalyticsListener {
                override fun onVideoInputFormatChanged(
                    eventTime: AnalyticsListener.EventTime,
                    format: Format,
                    decoderReuseEvaluation: DecoderReuseEvaluation?,
                ) {
                    video = format
                }

                override fun onAudioInputFormatChanged(
                    eventTime: AnalyticsListener.EventTime,
                    format: Format,
                    decoderReuseEvaluation: DecoderReuseEvaluation?,
                ) {
                    audio = format
                }
            }
        player.addAnalyticsListener(listener)
        onDispose { player.removeAnalyticsListener(listener) }
    }
    val badges by produceState(emptyList<StreamBadge>(), video, audio, details) {
        val shelf = BadgePacks.current()
        value =
            withContext(Dispatchers.Default) {
                val matcher = shelf.matcher
                if (matcher.isEmpty) {
                    emptyList()
                } else {
                    matcher
                        .forPlayback(playbackMatchText(video, audio, details.texts), details.texts)
                        .filter { it.imageUrl != null }
                }
            }
    }
    return badges
}
