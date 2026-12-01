package com.carteltv.tv.nav

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * A filter the Guide should open with, set by the bar's Sports channels action before it navigates and taken once
 * by [com.carteltv.tv.ui.live.GuideContent]. The Guide keeps the viewer's own filter everywhere else; this is only
 * a named way into a narrower guide. [tick] makes the request observable, so picking it while the guide is already
 * on screen still lands.
 */
object GuideRequest {
    /** A Guide pick such as "cat:sports"; null when nothing is pending. */
    var pick: String? = null
        private set

    /** Bumped by every [open]; the Guide answers the newest request. */
    var tick by mutableIntStateOf(0)
        private set

    fun open(pick: String) {
        this.pick = pick
        tick++
    }

    /** Reads and clears the pending pick, so a later visit opens on the viewer's own filter. */
    fun take(): String? {
        val pending = pick ?: return null
        pick = null
        return pending
    }
}
