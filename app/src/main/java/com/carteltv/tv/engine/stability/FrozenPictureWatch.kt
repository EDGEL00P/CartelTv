package com.carteltv.tv.engine.stability

/**
 * Spots a hung video decoder on a live stream, pure. Audio keeps playing and the state stays READY while the
 * picture freezes, so the only sign is a rendered-frame count that stops moving: [frozenTicks] ticks in a row
 * without a new frame ask for one reload.
 *
 * Reloads are bounded. A stream whose picture really is still (a slate, a radio channel's card), or whose video
 * has gone for good, would otherwise be reloaded for ever with its audio cut each time. After [maxReloads] the
 * stream is left alone until frames have advanced for [healthyTicks] ticks in a row, which proves the decoder
 * works and hands the reloads back.
 */
class FrozenPictureWatch(
    private val frozenTicks: Int = 2,
    private val maxReloads: Int = 2,
    private val healthyTicks: Int = 20,
) {
    private var last = -1
    private var frozen = 0
    private var moving = 0
    private var reloads = 0

    /**
     * [rendered] is the decoder's rendered-frame count, or null while no picture is expected (paused, buffering,
     * audio only). True asks the player to reload the stream.
     */
    fun tick(rendered: Int?): Boolean {
        if (rendered == null) {
            last = -1
            frozen = 0
            return false
        }
        if (rendered != last) {
            // The first count after a gap is a starting point, not proof of motion.
            if (last >= 0 && ++moving >= healthyTicks) reloads = 0
            last = rendered
            frozen = 0
            return false
        }
        moving = 0
        if (++frozen < frozenTicks || reloads >= maxReloads) return false
        reloads++
        frozen = 0
        last = -1
        return true
    }

    /** A fresh tune: the reloads come back. */
    fun reset() {
        last = -1
        frozen = 0
        moving = 0
        reloads = 0
    }
}
