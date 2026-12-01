package com.carteltv.tv.engine.stability

import androidx.media3.common.PlaybackException
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource

/** Why a stream failed to open, as far as the response lets us tell. */
enum class PlaybackFailure {
    /** Provider refused because the account has no free connection slot. */
    SessionLimit,
    Other;

    companion object {
        /** 458 is the Xtream "account in use" lockout; 429 is the portal's rate limit. */
        fun fromHttpCode(code: Int?): PlaybackFailure =
            if (code == 458 || code == 429) SessionLimit else Other

        /**
         * The link itself ran out: its signature expired, or the licence for it did. Preparing the same address
         * again cannot help, but a freshly resolved link for the same title can.
         */
        fun needsFreshLink(errorCode: Int, httpCode: Int?): Boolean =
            httpCode == 401 || httpCode == 403 ||
                errorCode == PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED ||
                errorCode == PlaybackException.ERROR_CODE_DRM_DEVICE_REVOKED ||
                errorCode == PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED

        /** Connection-level drops worth retrying; HTTP and decode errors are not. */
        fun isTransientNetwork(errorCode: Int): Boolean =
            errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT

        /** The HTTP status the server answered with, when the failure carries one. */
        fun httpCodeOf(error: Throwable): Int? {
            var t: Throwable? = error
            while (t != null) {
                if (t is HttpDataSource.InvalidResponseCodeException) return t.responseCode
                t = t.cause
            }
            return null
        }

        /**
         * The title played on past its stated length and Media3 gave up waiting for it to end (seen with
         * tunneled playback, where the last frame is never reported). It finished; it did not fail.
         */
        @androidx.annotation.OptIn(UnstableApi::class)
        fun ranPastEnd(error: Throwable): Boolean {
            var t: Throwable? = error
            while (t != null) {
                if (t is StuckPlayerException && t.stuckType == StuckPlayerException.STUCK_PLAYING_NOT_ENDING) return true
                t = t.cause
            }
            return false
        }

        /**
         * What to tell the viewer. The raw error name stays available as a small detail line. [live] is a
         * provider's channel; a film or episode comes from a source that need not be the provider.
         */
        fun userMessage(errorCode: Int, httpCode: Int?, live: Boolean): String = when {
            httpCode == 404 || errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                if (live) {
                    "This channel is not available from your provider right now."
                } else {
                    "This title is not available from this source right now."
                }
            httpCode == 401 || httpCode == 403 ->
                if (live) {
                    "Your provider refused the sign-in. Check your account in Settings."
                } else {
                    "This source refused the request. Check your account in Settings."
                }
            isTransientNetwork(errorCode) ->
                "Could not reach the stream. Check your network connection."
            errorCode in 3000..4999 ->
                "This video format could not be played on this device."
            else -> "The stream could not be played."
        }

        fun userMessage(error: PlaybackException, live: Boolean): String = userMessage(error.errorCode, httpCodeOf(error), live)

        fun of(error: Throwable): PlaybackFailure {
            var t: Throwable? = error
            while (t != null) {
                if (t is HttpDataSource.InvalidResponseCodeException) return fromHttpCode(t.responseCode)
                t = t.cause
            }
            return Other
        }
    }
}
