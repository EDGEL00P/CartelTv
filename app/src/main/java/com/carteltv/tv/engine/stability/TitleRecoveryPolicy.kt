package com.carteltv.tv.engine.stability

import androidx.media3.common.PlaybackException
import kotlin.math.abs

/**
 * Whether a film or episode that failed mid-play is worth preparing again, pure. The player keeps its position
 * across an error, so a prepare resumes where it dropped.
 *
 * It answers for failures that are the player's or the device's rather than the file's: a stuck player (Media3
 * reports it as a timeout), a decoder that died or was reclaimed by the system, an audio track that would not
 * open or take data, a read that failed for no stated reason and a server 5xx. Connection drops have their own
 * backoff and are not counted here.
 *
 * At most [maxRetries] in a row. A failure [progressMs] or more away from the last one is a different failure and
 * starts the count again, so a long film is not limited to two hiccups, while a file that is broken at one point
 * stops after [maxRetries] and falls through to the next source or the error card.
 */
class TitleRecoveryPolicy(
    private val maxRetries: Int = 2,
    private val progressMs: Long = 10_000L,
) {
    private var retries = 0
    private var lastFailedAtMs: Long? = null

    fun shouldRetry(errorCode: Int, httpCode: Int?, positionMs: Long): Boolean {
        if (!recoverable(errorCode, httpCode)) return false
        val last = lastFailedAtMs
        if (last != null && abs(positionMs - last) >= progressMs) retries = 0
        lastFailedAtMs = positionMs
        if (retries >= maxRetries) return false
        retries++
        return true
    }

    /** The viewer asked for another go: the retries come back. */
    fun reset() {
        retries = 0
        lastFailedAtMs = null
    }

    companion object {
        private val RECOVERABLE =
            setOf(
                PlaybackException.ERROR_CODE_TIMEOUT,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
            )

        /** An HTTP answer decides by its status alone: 5xx may clear, anything else is the link's final word. */
        fun recoverable(errorCode: Int, httpCode: Int?): Boolean =
            if (httpCode != null) httpCode in 500..599 else errorCode in RECOVERABLE
    }
}
