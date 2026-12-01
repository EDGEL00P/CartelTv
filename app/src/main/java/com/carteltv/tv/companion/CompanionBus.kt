package com.carteltv.tv.companion

/**
 * A version counter the SSE stream watches: every live change (typing mirror, sign-in state) bumps it,
 * and the event stream wakes only when something actually changed instead of re-sending on a timer.
 */
object CompanionBus {
    private val lock = Any()
    private var version = 0L

    fun bump() {
        synchronized(lock) {
            version++
            @Suppress("PlatformScriptDialect")
            (lock as Object).notifyAll()
        }
    }

    /** The current version. */
    fun current(): Long = synchronized(lock) { version }

    /**
     * Blocks until the version passes [seen] or [timeoutMs] passes (the heartbeat), returning the
     * version now current. Called from the SSE send loop only.
     */
    fun waitAfter(
        seen: Long,
        timeoutMs: Long,
    ): Long =
        synchronized(lock) {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (version <= seen) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) break
                (lock as Object).wait(left)
            }
            version
        }
}
