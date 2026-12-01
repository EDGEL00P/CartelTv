package com.carteltv.tv.engine.stability

import android.content.Context

/**
 * The reduced launch: when [CrashWatchdog] has seen repeated crashes, the next start keeps off everything a
 * broken start can hide in — the provider session and the keystore read behind it, Trakt's tokens, provider
 * failover and the LAN server — and Home comes up on installed apps alone.
 *
 * Nothing is deleted. Settings, providers, schedules and history stay exactly as they are, and the reduction
 * ends on the first launch the watchdog's window no longer calls unhealthy. Read once, from
 * [com.carteltv.tv.CartelApp.onCreate], before anything that could throw or that reads the vault.
 */
object SafeMode {
    var active: Boolean = false
        private set

    fun adopt(context: Context) {
        active = CrashWatchdog.tooMany(context)
    }
}
