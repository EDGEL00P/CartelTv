package com.carteltv.tv.engine.stability

import com.carteltv.tv.data.preferences.PlaybackPreferences

/**
 * Buffer sizes for the player LoadControl, as one pure spec: change them here, not in PlayerScreen.
 *
 * [targetBytes] is the media buffer byte cap. Media3's default sits far above the
 * 40-60 MB media buffer budget Android gives 1 GB TVs, so low-RAM boxes get an explicit cap.
 */
object PlaybackBufferPolicy {
    data class Spec(
        val minMs: Int,
        val maxMs: Int,
        val startMs: Int,
        val rebufferStartMs: Int,
        val targetBytes: Int?,
    )

    const val LOW_RAM_TARGET_BYTES = 48 * 1024 * 1024

    /**
     * Live edge: a server only sends in real time, so deep VOD buffers never fill and only delay zapping.
     * The 1 s start keeps zapping quick.
     *
     * On a real-time stream the reserve grows only while the player waits, so a stall resumes at 5 s
     * buffered (Akamai's ExoPlayer-team live recipe). A smaller resume banks less per stall, so a bursty
     * server stalls again at its next silence: one 5 s wait banks what several short stalls would.
     *
     * [deepBuffer] is the per-provider flag for a server whose silences outlast that: the same recipe's
     * 15 s min / 60 s max time cushion, so the player can bank more behind the edge.
     */
    fun live(
        preset: PlaybackPreferences.BufferPreset,
        lowRam: Boolean,
        deepBuffer: Boolean = false,
    ): Spec {
        val (min, max) =
            if (deepBuffer) {
                15_000 to 60_000
            } else {
                when (preset) {
                    PlaybackPreferences.BufferPreset.LOW -> 5_000 to 15_000
                    PlaybackPreferences.BufferPreset.STD -> 8_000 to 30_000
                    PlaybackPreferences.BufferPreset.XL -> 15_000 to 60_000
                }
            }
        return Spec(
            min,
            max,
            startMs = 1_000,
            rebufferStartMs = 5_000,
            targetBytes = LOW_RAM_TARGET_BYTES.takeIf { lowRam },
        )
    }

    fun vod(
        preset: PlaybackPreferences.BufferPreset,
        lowRam: Boolean,
    ): Spec =
        Spec(
            preset.minMs,
            preset.maxMs,
            startMs = 3_000,
            rebufferStartMs = 8_000,
            targetBytes = LOW_RAM_TARGET_BYTES.takeIf { lowRam },
        )

    /**
     * How far behind the live edge playback starts and returns to after a stall, in milliseconds:
     * riding the back of the window is the cushion itself, banked at once instead of built up
     * through LiveBufferCushion's slow 0.96x phase. About a third of each preset's buffer depth —
     * deeper presets sit further from the edge because their streams survive longer silences.
     */
    fun liveTargetOffsetMs(preset: PlaybackPreferences.BufferPreset): Long =
        when (preset) {
            PlaybackPreferences.BufferPreset.LOW -> 6_000L
            PlaybackPreferences.BufferPreset.STD -> 10_000L
            PlaybackPreferences.BufferPreset.XL -> 18_000L
        }
}
