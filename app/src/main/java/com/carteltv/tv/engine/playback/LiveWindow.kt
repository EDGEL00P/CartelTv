package com.carteltv.tv.engine.playback

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/** Where live playback stands against the live edge, and the moves left and right make within it. */
interface LiveWindow {
    /** How far the picture is behind live, or null when the stream cannot say. */
    fun behindMs(): Long?

    /** Moves the picture [ms] further back. */
    fun back(ms: Long)

    /** Back to the live edge. */
    fun toLive()
}

/** The window the stream itself publishes, as HLS and DASH do. A plain TS stream has none. */
class StreamLiveWindow(private val player: Player) : LiveWindow {
    override fun behindMs(): Long? = player.currentLiveOffset.takeIf { it != C.TIME_UNSET }

    override fun back(ms: Long) = player.seekTo((player.currentPosition - ms).coerceAtLeast(0L))

    override fun toLive() = player.seekToDefaultPosition()
}

/**
 * The [LivePause] buffer's window while it serves the item playing; the stream's own otherwise, as for an HLS
 * copy. Times come from when the bytes arrived, so they are close rather than exact. The item's live target
 * offset counts as live: it is the cushion the player keeps at the edge. A move restarts the player's load at
 * 0, where a live TS stream always reloads, and [LivePause.startAt] decides which bytes that load reads.
 */
@UnstableApi
class LivePauseWindow(private val pause: LivePause, private val player: Player) : LiveWindow {
    private val stream = StreamLiveWindow(player)

    private fun bufferedUri(): Uri? = player.currentMediaItem?.localConfiguration?.uri?.takeIf(pause::serves)

    private fun targetOffsetMs(): Long =
        player.currentMediaItem?.liveConfiguration?.targetOffsetMs?.takeIf { it != C.TIME_UNSET } ?: 0L

    /** When the bytes on screen arrived: those the player reads next, less what it already holds. */
    private fun shownArrivalMs(uri: Uri): Long? = pause.readArrivalMs(uri)?.let { it - player.totalBufferedDuration }

    override fun behindMs(): Long? {
        val uri = bufferedUri() ?: return stream.behindMs()
        val shown = shownArrivalMs(uri) ?: return null
        return (SystemClock.elapsedRealtime() - shown - targetOffsetMs()).coerceAtLeast(0L)
    }

    override fun back(ms: Long) {
        val uri = bufferedUri() ?: return stream.back(ms)
        val shown = shownArrivalMs(uri) ?: return
        jump(uri, shown - ms)
    }

    override fun toLive() {
        val uri = bufferedUri() ?: return stream.toLive()
        jump(uri, SystemClock.elapsedRealtime() - targetOffsetMs())
    }

    private fun jump(uri: Uri, atMs: Long) {
        pause.startAt(uri, atMs)
        player.seekTo(0L)
    }
}
