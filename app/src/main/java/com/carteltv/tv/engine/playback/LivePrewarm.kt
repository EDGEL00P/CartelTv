package com.carteltv.tv.engine.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import com.carteltv.tv.engine.stability.ConnectionBudget

/**
 * The channels beside the one playing, pre-pumped into their pause rings before anyone tunes to them, so
 * channel-up starts from bytes that are already on disk and flowing: the decoder has to start, not the
 * network. Only streams the ring can serve warm (a progressive TS tune reads through its ring; HLS loads
 * its own segments and gains nothing), only while the account has a connection to spare for a stream
 * nobody is watching, and a ring the player has claimed is no longer the prewarm's: it plays.
 */
@UnstableApi
class LivePrewarm(
    private val context: Context,
    /** The data source the pumps read through: the same chain a tune opens, Stalker resolve included. */
    private val upstream: (headers: Map<String, String>) -> DataSource.Factory,
) {
    /** One channel to hold ready: the zap's neighbour, in engine terms. */
    data class Target(
        val refId: String,
        val url: String,
        val headers: Map<String, String> = emptyMap(),
    )

    private class Ring(
        val pause: LivePause,
    )

    private val rings = LinkedHashMap<String, Ring>()

    /**
     * Keeps [targets] pre-pumped beside the tune in hand ([playingRefId]); any ring not among them stops.
     * Each ring takes one provider connection, so the budget that guards a picture guards these too: the
     * first target that does not fit ends the pass, and what is already flowing stays.
     */
    @Synchronized
    fun keep(
        playingRefId: String?,
        targets: List<Target>,
    ) {
        val wanted =
            targets
                .filter { it.refId != playingRefId && !isHls(it.url) }
                .distinctBy { it.refId }
        val keepUrls = wanted.map { it.url }.toSet()
        for (url in rings.keys.toList()) {
            if (url !in keepUrls) rings.remove(url)?.pause?.drop()
        }
        for (target in wanted) {
            if (target.url in rings) continue
            // One picture playing, plus every ring already flowing, is what the account holds so far.
            if (!ConnectionBudget.spareOnActiveAccount(watching = 1 + rings.size)) break
            val pause = LivePause.create(context, upstream(target.headers)) ?: break
            rings[target.url] = Ring(pause)
            pause.warm(Uri.parse(target.url))
        }
    }

    /**
     * The ring pre-pumped for [url], handed over to the player: its first open reads the newest bytes
     * held, which is the live edge, not wherever the pump began. Null when that channel was not warmed.
     */
    @Synchronized
    fun claim(url: String): LivePause? {
        val ring = rings.remove(url) ?: return null
        ring.pause.startAt(Uri.parse(url), System.currentTimeMillis())
        return ring.pause
    }

    /** Stops every prewarmed pump; claimed rings are the player's to drop. */
    @Synchronized
    fun stopAll() {
        rings.values.forEach { it.pause.drop() }
        rings.clear()
    }

    /** HLS tunes load their own segments, so a ring would be bytes nobody reads. */
    private fun isHls(url: String): Boolean = url.substringBefore('?').endsWith(".m3u8")
}
