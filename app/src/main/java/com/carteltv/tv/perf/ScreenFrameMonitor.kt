package com.carteltv.tv.perf

import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import com.carteltv.tv.BuildConfig

/**
 * Lightweight, debug-only per-screen frame sampler. Logs one line to logcat under
 * `SCREEN_FRAME` whenever the route changes, carrying the previous screen's frame
 * intervals and two load proxies: time to the first drawn frame and time to a
 * short run of steady frames. It is a measurement aid, not app behaviour.
 */
object ScreenFrameMonitor {
    private const val TAG = "SCREEN_FRAME"
    private const val MAX_INTERVALS = 900
    private const val STEADY_MS = 20
    private const val STEADY_RUN = 12

    private val intervals = ArrayList<Int>(MAX_INTERVALS)
    private var label = "home"
    private var startedMs = 0L
    private var firstFrameMs = -1L
    private var settledMs = -1L
    private var steadyRun = 0
    private var lastFrameMs = 0L
    private var active = false
    private var posted = false

    private val frameCallback =
        object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val ms = frameTimeNanos / 1_000_000L
                if (lastFrameMs != 0L) {
                    val delta = (ms - lastFrameMs).toInt()
                    if (delta in 1..500 && intervals.size < MAX_INTERVALS) {
                        intervals.add(delta)
                        if (delta <= STEADY_MS) {
                            steadyRun++
                            if (steadyRun == STEADY_RUN && settledMs < 0) {
                                settledMs = SystemClock.elapsedRealtime() - startedMs
                            }
                        } else {
                            steadyRun = 0
                        }
                    }
                } else if (startedMs != 0L) {
                    firstFrameMs = SystemClock.elapsedRealtime() - startedMs
                }
                lastFrameMs = ms
                if (active) {
                    Choreographer.getInstance().postFrameCallback(this)
                } else {
                    posted = false
                }
            }
        }

    /** Call on every route change; finalizes the outgoing screen and starts sampling the incoming one. */
    fun onRoute(key: String) {
        if (!BuildConfig.DEBUG) return
        finalize()
        label = key
        startedMs = SystemClock.elapsedRealtime()
        firstFrameMs = -1L
        settledMs = -1L
        steadyRun = 0
        lastFrameMs = 0L
        intervals.clear()
        active = true
        if (!posted) {
            posted = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    /** Flush the current screen (e.g. when the app is backgrounded). */
    fun finalize() {
        if (!BuildConfig.DEBUG || !active) return
        active = false
        if (startedMs == 0L) return
        val elapsed = SystemClock.elapsedRealtime() - startedMs
        val sorted = intervals.sorted()

        fun percentile(p: Int): Int = if (sorted.isEmpty()) -1 else sorted[(sorted.size * p / 100).coerceAtMost(sorted.lastIndex)]
        val avg = if (intervals.isEmpty()) -1.0 else intervals.sum().toDouble() / intervals.size
        Log.i(
            TAG,
            "screen=$label elapsedMs=$elapsed firstFrameMs=$firstFrameMs settledMs=$settledMs " +
                "frames=${intervals.size} avgMs=${"%.1f".format(avg)} " +
                "p50=${percentile(50)} p95=${percentile(95)} p99=${percentile(99)} " +
                "max=${sorted.lastOrNull() ?: -1} " +
                "jank24=${intervals.count { it > 24 }} jank50=${intervals.count { it > 50 }}",
        )
    }
}
