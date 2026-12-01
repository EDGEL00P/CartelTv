package com.carteltv.tv.engine.stability

import android.os.Process
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Background work that yields to the viewer: to D-pad navigation, and to playback.
 *
 * Uses `THREAD_PRIORITY_BACKGROUND - 1` (nice 9) for `quiet` work so imports yield to UI
 * rendering and video decode without falling into Android's harsh background cgroup (nice 10),
 * which stretches large EPG/catalog jobs up to 10x on constrained TV boxes.
 */
object BackgroundWorkScheduler {
    private const val NAV_YIELD_WINDOW_NS = 250_000_000L

    @Volatile private var lastNavigationNanos = Long.MIN_VALUE / 2

    private val startedPlayers = MutableStateFlow(0)

    /**
     * True while a player Activity is on screen. Thread priority cannot protect a stream from a download:
     * a full XMLTV guide or channel list is megabytes from the same provider, and pulled mid-stream it takes
     * the stream's bandwidth, so scheduled downloads wait for this to clear.
     */
    val playbackActive: Boolean get() = startedPlayers.value > 0

    /** Returns once no player Activity is on screen: at once when none is. */
    suspend fun awaitNoPlayback() {
        startedPlayers.first { it == 0 }
    }

    /** Added to the lifecycle of each Activity that shows a player; playback counts from its start to its stop. */
    val playerLifecycle: DefaultLifecycleObserver =
        object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                startedPlayers.update { it + 1 }
            }

            override fun onStop(owner: LifecycleOwner) {
                startedPlayers.update { it - 1 }
            }
        }

    /** Two low-priority daemon threads for EPG/catalog/alert work nobody is blocking on. */
    val quiet: CoroutineDispatcher by lazy {
        val count = AtomicInteger()
        Executors.newFixedThreadPool(2) { r ->
            Thread({
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND - 1) }
                r.run()
            }, "cartel-quiet-${count.incrementAndGet()}").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }

    /** Two background-priority daemon threads for large EPG/index reads. */
    val reads: CoroutineDispatcher by lazy {
        val count = AtomicInteger()
        Executors.newFixedThreadPool(2) { r ->
            Thread({
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
                r.run()
            }, "cartel-reads-${count.incrementAndGet()}").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }

    fun onNavigation(nowNanos: Long = System.nanoTime()) {
        lastNavigationNanos = nowNanos
    }

    /** Call between batches on a worker thread (never Main) to yield during active D-pad scroll. */
    fun yieldToNavigation(nowNanos: Long = System.nanoTime()): Boolean {
        val elapsed = nowNanos - lastNavigationNanos
        if (elapsed in 0..NAV_YIELD_WINDOW_NS) {
            Thread.yield()
            return true
        }
        return false
    }
}
