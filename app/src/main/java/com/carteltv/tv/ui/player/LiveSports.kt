package com.carteltv.tv.ui.player

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.carteltv.tv.data.espn.GameZone
import com.carteltv.tv.data.espn.LiveGames
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.XtreamClient

/**
 * The games under way while live TV plays: what the score bar shows, the list the channel panel offers and the auto
 * switch that cuts to where the action is. It outlives a channel change, so a zap keeps the list and the switch; the
 * switch lasts only as long as the player, so a later evening of films is never cut into.
 */
@Stable
internal class LiveSports {
    var games by mutableStateOf<List<LiveGames.Game>>(emptyList())
        private set

    /** False until the first poll answers, so the list can tell loading from no games. */
    var loaded by mutableStateOf(false)
        private set

    var autoSwitch by mutableStateOf(false)

    var scoreBar by mutableStateOf(AppPreferences.sports.sportsScoreBar)
        private set

    /** Game lists on screen; while one is up the poll runs with the bar and the switch both off. */
    var viewers by mutableIntStateOf(0)

    /** When the switch last cut, so the channel it lands on names the game for a moment even with the bar off. */
    var cutAtMs by mutableLongStateOf(0L)
        private set

    val zone = GameZone()

    val needed: Boolean get() = autoSwitch || scoreBar || viewers > 0

    fun toggleScoreBar() {
        scoreBar = !scoreBar
        AppPreferences.sports.sportsScoreBar = scoreBar
    }

    /**
     * How far the picture on screen runs behind live, when the player can measure it. The score bar and the score
     * alerts are held back by this much, so a goal never lands before the stream shows it.
     */
    var behindMs by mutableLongStateOf(0L)

    suspend fun poll(ctx: Context) {
        val fresh = LiveGames.now(ctx, POLL_MS, behindMs.takeIf { it > 0L })
        zone.update(fresh, System.currentTimeMillis())
        games = fresh
        loaded = true
    }

    /** The channel the switch cuts to from [playingId], or null to stay. */
    fun cut(playingId: Long?): XtreamClient.LiveStream? {
        val now = System.currentTimeMillis()
        val (_, stream) = zone.next(games, playingId, now) ?: return null
        cutAtMs = now
        return stream
    }

    companion object {
        /** Scores move on a drive's pace, not a clock's: a poll every half minute catches a red-zone trip. */
        const val POLL_MS = 30_000L
    }
}
