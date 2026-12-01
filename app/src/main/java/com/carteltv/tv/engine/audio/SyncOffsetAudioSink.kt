@file:UnstableApi

package com.carteltv.tv.engine.audio

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

/**
 * Moves the sound against the picture by [offsetUs], read on every position query so a change lands
 * at once.
 *
 * The audio renderer is the player's clock and takes its time from the sink, and video is released
 * against that clock. Reporting the position [offsetUs] ahead of what is being heard makes the
 * picture run ahead by the same amount, so the sound arrives that much later; a negative value does
 * the reverse. The sound itself is untouched, so this holds for PCM and for passthrough bitstreams.
 *
 * It does nothing while video is tunneled: the decoder then times frames from the audio track's own
 * timestamps. The player is built without tunneling whenever an offset is set.
 */
class SyncOffsetAudioSink(
    sink: AudioSink,
    private val offsetUs: () -> Long,
) : ForwardingAudioSink(sink) {
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val position = super.getCurrentPositionUs(sourceEnded)
        return if (position == AudioSink.CURRENT_POSITION_NOT_SET) position else position + offsetUs()
    }
}
