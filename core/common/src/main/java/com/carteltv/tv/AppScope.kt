package com.carteltv.tv

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * AppScope is the ONLY fire-and-forget IO scope: post-dispose work (scrobble-on-close) launches
 * here, never in ad-hoc anonymous scopes.
 */
object AppScope {
    val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}
