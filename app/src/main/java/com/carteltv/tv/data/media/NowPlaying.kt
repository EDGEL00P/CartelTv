package com.carteltv.tv.data.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.carteltv.tv.engine.stability.NotificationListenerGuard

/**
 * What another app on this TV is playing (Spotify behind the launcher, say), read from its media session, and the
 * remote for it. Runs while [NotificationListenerGuard] is connected: listener access is what lets one app see
 * another's sessions. This app's own players are full screen with their own controls, so their sessions are left out.
 */
object NowPlaying {
    @Immutable
    class Track(
        val packageName: String,
        val title: String,
        val subtitle: String?,
        val art: Bitmap?,
        val artUrl: String?,
        val playing: Boolean,
        val canPrevious: Boolean,
        val canNext: Boolean,
    )

    var track by mutableStateOf<Track?>(null)
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var manager: MediaSessionManager? = null
    private var ownPackage = ""

    /** Other apps' sessions in the system's priority order, each with the callback that keeps [track] current. */
    private var sessions: List<Pair<MediaController, MediaController.Callback>> = emptyList()
    private var shown: MediaController? = null
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { attach(it.orEmpty()) }

    fun start(context: Context) {
        stop()
        val msm = context.getSystemService(MediaSessionManager::class.java)
        val component = ComponentName(context, NotificationListenerGuard::class.java)
        ownPackage = context.packageName
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
            manager = msm
            attach(msm.getActiveSessions(component))
        } catch (_: SecurityException) {
            // Listener access was withdrawn as the service connected: there are no sessions to show.
        }
    }

    fun stop() {
        manager?.removeOnActiveSessionsChangedListener(sessionsListener)
        manager = null
        attach(emptyList())
    }

    fun togglePlay() {
        val controls = shown?.transportControls ?: return
        if (track?.playing == true) controls.pause() else controls.play()
    }

    fun next() {
        shown?.transportControls?.skipToNext()
    }

    fun previous() {
        shown?.transportControls?.skipToPrevious()
    }

    private fun attach(list: List<MediaController>) {
        sessions.forEach { (c, cb) -> c.unregisterCallback(cb) }
        sessions =
            list.filter { it.packageName != ownPackage }.map { c ->
                val cb =
                    object : MediaController.Callback() {
                        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()

                        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()

                        override fun onSessionDestroyed() {
                            c.unregisterCallback(this)
                            sessions = sessions.filter { it.first !== c }
                            publish()
                        }
                    }
                c.registerCallback(cb, handler)
                c to cb
            }
        publish()
    }

    /** The first session that is playing, else the first one paused on something: what a person last left running. */
    private fun publish() {
        val candidates =
            sessions.mapNotNull { (c, _) ->
                val state = c.playbackState?.takeIf { it.state !in IDLE_STATES } ?: return@mapNotNull null
                val md = c.metadata ?: return@mapNotNull null
                val title = md.sessionTitle ?: return@mapNotNull null
                c to
                    Track(
                        packageName = c.packageName,
                        title = title,
                        subtitle = md.sessionSubtitle(title),
                        art = md.sessionArt,
                        artUrl = md.sessionArtUrl,
                        playing = state.state in PLAYING_STATES,
                        canPrevious = state.actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
                        canNext = state.actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
                    )
            }
        val pick = candidates.firstOrNull { it.second.playing } ?: candidates.firstOrNull()
        shown = pick?.first
        track = pick?.second
    }

    /** A session in one of these has nothing to resume. */
    private val IDLE_STATES = setOf(PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_ERROR)

    /** What [PlaybackState.isActive] counts as playing; that method needs API 31 and this app runs from 30. */
    private val PLAYING_STATES =
        setOf(
            PlaybackState.STATE_PLAYING,
            PlaybackState.STATE_BUFFERING,
            PlaybackState.STATE_CONNECTING,
            PlaybackState.STATE_FAST_FORWARDING,
            PlaybackState.STATE_REWINDING,
            PlaybackState.STATE_SKIPPING_TO_NEXT,
            PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
            PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM,
        )
}
