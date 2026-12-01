package com.carteltv.tv.data.espn

import android.os.SystemClock
import android.util.Log
import com.carteltv.tv.data.network.HttpFailure
import com.carteltv.tv.data.network.HttpSupport
import java.io.IOException

/**
 * Every request to ESPN's hosts goes through here. ESPN publishes no limit for its open API; a client that asks too
 * often is answered 429, or 403 once the address is blocked (an unknown league or event answers 400 or 404, never 403).
 * A refusal is about this address, not the endpoint, so it pauses every ESPN call: while paused, [get] fails at once
 * without a request and callers keep their last good data. A refusal soon after a pause ends doubles the next one.
 */
object EspnApi {
    private const val FIRST_PAUSE_MS = 60_000L
    private const val MAX_PAUSE_MS = 16 * 60_000L
    private const val TOO_MANY_REQUESTS = 429
    private const val FORBIDDEN = 403

    private val lock = Any()
    private var pausedUntilMs = 0L
    private var pauseMs = 0L

    suspend fun get(url: String): String {
        synchronized(lock) {
            val left = pausedUntilMs - SystemClock.elapsedRealtime()
            if (left > 0) throw IOException("ESPN calls paused for ${left / 1_000} s")
        }
        return try {
            HttpSupport.get(url)
        } catch (e: HttpFailure) {
            if (e.code == TOO_MANY_REQUESTS || e.code == FORBIDDEN) pause(e.code)
            throw e
        }
    }

    private fun pause(code: Int) {
        val paused = synchronized(lock) {
            val now = SystemClock.elapsedRealtime()
            // Requests already in flight when the first refusal lands are refused too; they are that same refusal.
            if (now < pausedUntilMs) return
            pauseMs = if (pauseMs > 0 && now - pausedUntilMs < pauseMs) minOf(pauseMs * 2, MAX_PAUSE_MS) else FIRST_PAUSE_MS
            pausedUntilMs = now + pauseMs
            pauseMs
        }
        Log.w("Espn", "HTTP $code: ESPN calls paused for ${paused / 1_000} s")
    }
}
