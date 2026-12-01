// Derived from OwnTV_Core core/src/main/java/tv/own/owntv/core/live/ConnectionBudget.kt
// (https://github.com/ahXN00/OwnTV_Core), GPL-3.0. See NOTICE.
package com.carteltv.tv.engine.stability

import android.content.res.Resources
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.recording.RecordingService

/** CartelTV's own streams on one account. A recording holds a connection as a picture does. */
data class OpenStreams(val watching: Int, val recording: Int) {
    val total: Int get() = watching + recording
}

/** Why one more picture cannot start. Each is one sentence for the viewer. */
enum class StreamRefusal {
    /** The account allows one stream, and something already has it. */
    SINGLE_CONNECTION,

    /** Every connection the account allows is in use. */
    ALL_IN_USE,
}

sealed interface StreamGrant {
    data object Allowed : StreamGrant

    data class Refused(val reason: StreamRefusal, val maxConnections: Int, val open: OpenStreams) : StreamGrant {
        fun message(res: Resources): String = when (reason) {
            StreamRefusal.SINGLE_CONNECTION ->
                res.getString(if (open.recording > 0) R.string.stream_refused_single_recording else R.string.stream_refused_single)
            // The app records one capture at a time, so a recording is never more than one of them.
            StreamRefusal.ALL_IN_USE ->
                res.getQuantityString(
                    if (open.recording > 0) R.plurals.stream_refused_all_in_use_recording else R.plurals.stream_refused_all_in_use,
                    maxConnections, maxConnections,
                )
        }
    }
}

/**
 * Checked before a picture tunes, so a stream with no connection to spare says why in a sentence instead of
 * failing into a spinner. Only the account playing now is counted, against the limit its server stated. A limit
 * it never stated allows everything; the provider's own refusal (HTTP 458) stays the backstop for a stale number
 * and for other devices on the account, which the app cannot see.
 *
 * A recording is never refused: a live programme is gone once missed and a picture is not.
 */
object ConnectionBudget {

    /** May one more picture start beside [open]? */
    fun grant(maxConnections: Int?, open: OpenStreams): StreamGrant {
        val max = maxConnections ?: 0
        return when {
            max <= 0 || open.total < max -> StreamGrant.Allowed
            max == 1 -> StreamGrant.Refused(StreamRefusal.SINGLE_CONNECTION, max, open)
            else -> StreamGrant.Refused(StreamRefusal.ALL_IN_USE, max, open)
        }
    }

    /** May one more picture start on the active account, beside the [watching] streams the caller already holds? */
    fun forActiveAccount(watching: Int): StreamGrant = grant(activeLimit(), openOnActiveAccount(watching))

    /**
     * A stream nobody asked for yet, such as the next episode's opening, takes a connection only when the account is
     * known to have one spare beside the [watching] streams the caller holds.
     */
    fun spareOnActiveAccount(watching: Int): Boolean = (activeLimit() ?: 0) > openOnActiveAccount(watching).total

    /** True while a recording of the active account runs, holding one of its connections. */
    fun recordingOnActiveAccount(): Boolean =
        RecordingService.capturingUrl?.let { ProviderSession.current?.ownsStream(it) } == true

    private fun activeLimit(): Int? = AppPreferences.provider.activeProvider()?.health?.maxCons

    private fun openOnActiveAccount(watching: Int) = OpenStreams(watching, if (recordingOnActiveAccount()) 1 else 0)
}
