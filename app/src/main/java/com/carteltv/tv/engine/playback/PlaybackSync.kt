package com.carteltv.tv.engine.playback

/**
 * Timing corrections the viewer dials in while watching. One instance belongs to one player: the UI
 * writes it, the player's sample streams and audio sink read it as they run.
 *
 * Subtitles: a positive value shows the text later. Audio: a positive value plays the sound later
 * against the picture, which is what a TV that is slow to show the frame needs; a negative value
 * suits a receiver or headphones that are slow to play the sound.
 */
class PlaybackSync(
    subtitleMs: Int = 0,
    audioMs: Int = 0,
) {
    @Volatile var subtitleMs: Int = subtitleMs.coerceIn(-SUBTITLE_LIMIT_MS, SUBTITLE_LIMIT_MS)
        set(value) {
            field = value.coerceIn(-SUBTITLE_LIMIT_MS, SUBTITLE_LIMIT_MS)
        }

    @Volatile var audioMs: Int = audioMs.coerceIn(-AUDIO_LIMIT_MS, AUDIO_LIMIT_MS)
        set(value) {
            field = value.coerceIn(-AUDIO_LIMIT_MS, AUDIO_LIMIT_MS)
        }

    val subtitleUs: Long get() = subtitleMs * 1_000L
    val audioUs: Long get() = audioMs * 1_000L

    companion object {
        const val SUBTITLE_STEP_MS = 100
        const val SUBTITLE_LIMIT_MS = 60_000
        const val AUDIO_STEP_MS = 25
        const val AUDIO_LIMIT_MS = 1_000
    }
}
