@file:UnstableApi

package com.carteltv.tv.engine.captions

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.StreamKey
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Subtitle timing correction: every text sample of the sources [delegate] builds is moved by
 * [offsetUs] (positive is later) as the text renderer reads it. Audio and video are not touched.
 *
 * The shift sits on the sample stream rather than around the text renderer, because the player
 * treats Media3's own TextRenderer specially when a stream ends and a wrapped renderer loses that.
 *
 * [offsetUs] is read per sample. The text renderer reads no more than a second ahead of the
 * picture, so a new value shows from the next line or two without a seek. Straight after a seek, a
 * line that began before the seek point and is moved past it is not shown.
 */
class SubtitleTimeShift(
    private val delegate: MediaSource.Factory,
    private val offsetUs: () -> Long,
) : MediaSource.Factory {
    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory =
        apply { delegate.setDrmSessionManagerProvider(provider) }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory =
        apply { delegate.setLoadErrorHandlingPolicy(policy) }

    override fun getSupportedTypes(): IntArray = delegate.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource = Source(delegate.createMediaSource(mediaItem), offsetUs)

    private class Source(
        source: MediaSource,
        private val offsetUs: () -> Long,
    ) : WrappingMediaSource(source) {
        override fun createPeriod(
            id: MediaSource.MediaPeriodId,
            allocator: Allocator,
            startPositionUs: Long,
        ): MediaPeriod = Period(super.createPeriod(id, allocator, startPositionUs), offsetUs)

        override fun releasePeriod(mediaPeriod: MediaPeriod) = super.releasePeriod((mediaPeriod as Period).inner)
    }

    /** [inner] with its text sample streams wrapped; everything else passes straight through. */
    private class Period(
        val inner: MediaPeriod,
        private val offsetUs: () -> Long,
    ) : MediaPeriod,
        MediaPeriod.Callback {
        private var callback: MediaPeriod.Callback? = null

        override fun prepare(
            callback: MediaPeriod.Callback,
            positionUs: Long,
        ) {
            this.callback = callback
            inner.prepare(this, positionUs)
        }

        override fun onPrepared(mediaPeriod: MediaPeriod) {
            callback?.onPrepared(this)
        }

        override fun onContinueLoadingRequested(source: MediaPeriod) {
            callback?.onContinueLoadingRequested(this)
        }

        override fun selectTracks(
            selections: Array<out ExoTrackSelection?>,
            mayRetainStreamFlags: BooleanArray,
            streams: Array<SampleStream?>,
            streamResetFlags: BooleanArray,
            positionUs: Long,
        ): Long {
            // The player hands back the streams it was given, so unwrap ours before the period sees them.
            val shifted = arrayOfNulls<ShiftedStream>(streams.size)
            for (i in streams.indices) {
                val ours = streams[i] as? ShiftedStream ?: continue
                shifted[i] = ours
                streams[i] = ours.inner
            }
            val startUs = inner.selectTracks(selections, mayRetainStreamFlags, streams, streamResetFlags, positionUs)
            for (i in streams.indices) {
                val stream = streams[i] ?: continue
                if (selections[i]?.trackGroup?.type != C.TRACK_TYPE_TEXT) continue
                // A stream the period kept stays inside the wrapper the renderer already holds.
                streams[i] = shifted[i]?.takeIf { it.inner === stream } ?: ShiftedStream(stream, offsetUs)
            }
            return startUs
        }

        override fun maybeThrowPrepareError() = inner.maybeThrowPrepareError()

        override fun getTrackGroups(): TrackGroupArray = inner.trackGroups

        override fun getStreamKeys(trackSelections: List<ExoTrackSelection>): List<StreamKey> = inner.getStreamKeys(trackSelections)

        override fun discardBuffer(
            positionUs: Long,
            toKeyframe: Boolean,
        ) = inner.discardBuffer(positionUs, toKeyframe)

        override fun readDiscontinuity(): Long = inner.readDiscontinuity()

        @androidx.annotation.OptIn(ExperimentalApi::class)
        override fun setUsesStreamPrerollFlags() = inner.setUsesStreamPrerollFlags()

        override fun seekToUs(positionUs: Long): Long = inner.seekToUs(positionUs)

        override fun getAdjustedSeekPositionUs(
            positionUs: Long,
            seekParameters: SeekParameters,
        ): Long = inner.getAdjustedSeekPositionUs(positionUs, seekParameters)

        override fun getBufferedPositionUs(): Long = inner.bufferedPositionUs

        override fun getNextLoadPositionUs(): Long = inner.nextLoadPositionUs

        override fun continueLoading(loadingInfo: LoadingInfo): Boolean = inner.continueLoading(loadingInfo)

        override fun isLoading(): Boolean = inner.isLoading

        override fun reevaluateBuffer(positionUs: Long) = inner.reevaluateBuffer(positionUs)

        override fun setEndPositionUs(endPositionUs: Long): Long = inner.setEndPositionUs(endPositionUs)
    }

    private class ShiftedStream(
        val inner: SampleStream,
        private val offsetUs: () -> Long,
    ) : SampleStream {
        override fun isReady(): Boolean = inner.isReady

        override fun maybeThrowError() = inner.maybeThrowError()

        override fun readData(
            formatHolder: FormatHolder,
            buffer: DecoderInputBuffer,
            readFlags: Int,
        ): Int {
            val result = inner.readData(formatHolder, buffer, readFlags)
            if (result == C.RESULT_BUFFER_READ && !buffer.isEndOfStream) buffer.timeUs += offsetUs()
            return result
        }

        override fun skipData(positionUs: Long): Int = inner.skipData(positionUs - offsetUs())

        override fun getFlags(): Int = inner.flags
    }
}
