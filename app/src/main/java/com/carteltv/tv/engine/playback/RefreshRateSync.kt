package com.carteltv.tv.engine.playback

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.media3.common.Player
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Matches the TV's refresh rate to the video's frame rate so 24 fps film does not judder on a 60 Hz panel.
 * Android 12+ asks the surface to change rate; Android 11 and earlier switch the display mode directly.
 */
object RefreshRateSync {
    data class Mode(
        val id: Int,
        val width: Int,
        val height: Int,
        val rate: Float,
    )

    /**
     * Picks the same-resolution mode whose refresh rate is a whole multiple of [fps].
     * Film rates keep the lowest multiple (24 fps prefers 24 Hz over 48 or 120), but 25 and 30 prefer
     * the double (50/60 Hz, the TV convention): a 25 Hz mode is smooth only for true 25 fps, and picking
     * it halves a 50 fps feed when the frame-rate estimate is low. Falls back to a 1x match when no
     * double exists. Returns null when the panel offers no whole multiple, leaving the mode alone.
     */
    fun pickModeId(
        modes: List<Mode>,
        curWidth: Int,
        curHeight: Int,
        fps: Float,
    ): Int? {
        if (fps < 10f || fps > 120f) return null
        val minWhole = if (near(fps, 25f) || near(fps, 30f)) 2 else 1
        val candidates =
            modes
                .filter { it.width == curWidth && it.height == curHeight && it.rate > 0f }
                .mapNotNull { m ->
                    val ratio = m.rate / fps
                    val whole = ratio.roundToInt()
                    if (whole >= 1 && abs(ratio - whole) <= 0.005f * whole) Triple(m, whole, abs(m.rate - fps * whole)) else null
                }
        val preferred = candidates.filter { it.second >= minWhole }
        return (preferred.ifEmpty { candidates })
            .minWithOrNull(compareBy<Triple<Mode, Int, Float>>({ it.second }, { it.third }))
            ?.first
            ?.id
    }

    private fun near(
        a: Float,
        b: Float,
    ): Boolean = abs(a - b) <= b * 0.005f

    private fun Context.activity(): Activity? {
        var c: Context? = this
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }

    private var switchedAt: Long? = null

    /**
     * A mode switch re-plugs HDMI on some boxes, which Android reports as "audio becoming noisy" and the
     * player answers by pausing. True when [reason] is that pause arriving just after our own switch.
     */
    fun pausedBySwitch(reason: Int): Boolean {
        val at = switchedAt ?: return false
        return reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY &&
            SystemClock.elapsedRealtime() - at < SWITCH_SETTLE_MS
    }

    /** Requests [fps] for the playing video. Safe to call repeatedly; failures leave playback untouched. */
    fun apply(
        context: Context,
        surface: Surface?,
        fps: Float,
    ) {
        if (fps <= 0f) return
        val activity = context.activity() ?: return
        runCatching {
            if (surface != null && surface.isValid) {
                if (Build.VERSION.SDK_INT >= 31) {
                    switchedAt = SystemClock.elapsedRealtime()
                    surface.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, Surface.CHANGE_FRAME_RATE_ALWAYS)
                    Log.i(TAG, "surface vote fps=$fps")
                    return
                }
                // Android 11 honours the vote only for seamless switches, which TV panels are not:
                // verified on SHIELD that 24p/50p kept running at 60 Hz on this vote alone. Fall through
                // to the window's preferredDisplayModeId, the switch that actually retunes the TV.
                surface.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
            }
            val display = activity.display ?: return
            val cur = display.mode
            val id =
                pickModeId(
                    display.supportedModes.map { Mode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) },
                    cur.physicalWidth,
                    cur.physicalHeight,
                    fps,
                ) ?: return
            if (id == cur.modeId) return
            val lp = activity.window.attributes
            lp.preferredDisplayModeId = id
            switchedAt = SystemClock.elapsedRealtime()
            activity.window.attributes = lp
            Log.i(TAG, "fps=$fps mode ${cur.modeId}@${cur.refreshRate}Hz -> $id")
            activity.window.decorView.postDelayed({
                val now = activity.display?.mode
                Log.i(TAG, "display now ${now?.modeId}@${now?.refreshRate}Hz")
            }, 1_500L)
        }
    }

    /** Hands the display back to the system default once playback ends. */
    fun restore(context: Context) {
        val activity = context.activity() ?: return
        runCatching {
            val lp = activity.window.attributes
            if (lp.preferredDisplayModeId != 0) {
                lp.preferredDisplayModeId = 0
                switchedAt = SystemClock.elapsedRealtime()
                activity.window.attributes = lp
            }
        }
    }

    private const val TAG = "RefreshRateSync"
    private const val SWITCH_SETTLE_MS = 5_000L
}
