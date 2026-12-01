package com.carteltv.tv.data.preferences

import android.content.SharedPreferences

/**
 * Playback preferences: title memory (speed/resume/subtitle scale), buffer preset, dialogue boost,
 * seek thumbs, pass-out hours, continue-watching columns, MAT TrueHD, ambience.
 */
class PlaybackPreferences(
    private val sp: SharedPreferences,
    /** The profile whose memory this is: one viewer's resume point is not another's. */
    private val profileId: () -> String = { "" },
) {
    // Per-title playback memory: speed, resume and subtitle styling keyed by stable ref.

    private val memoryLock = Any()

    @Volatile private var memoryRaw: String? = null

    @Volatile private var memoryMap: Map<String, String> = emptyMap()

    private fun titleMemoryRaw(): Map<String, String> {
        val raw = sp.getString("title_memory", null)
        if (raw == memoryRaw) return memoryMap
        synchronized(memoryLock) {
            if (raw == memoryRaw) return memoryMap
            val out = linkedMapOf<String, String>()
            raw?.split("\n")?.forEach { row ->
                val i = row.indexOf('=')
                if (i > 0) out[row.substring(0, i)] = row.substring(i + 1)
            }
            memoryMap = out
            memoryRaw = raw
            return out
        }
    }

    private fun putTitleMemory(map: Map<String, String>) {
        // LRU beyond 200 entries: drop oldest rows first (insertion order).
        val trimmed =
            map.entries.drop(maxOf(0, map.size - 200)).joinToString("\n") {
                "${it.key}=${it.value}"
            }
        sp.edit().putString("title_memory", trimmed).apply()
    }

    /** Memory is per profile; an entry written before profiles existed still answers until it is rewritten. */
    private fun memoryKey(
        ref: String,
        key: String,
    ): String {
        val profile = profileId().trim()
        return if (profile.isEmpty()) "$ref|$key" else "$profile|$ref|$key"
    }

    private fun titleMemoryGet(
        ref: String,
        key: String,
    ): String? = titleMemoryRaw()[memoryKey(ref, key)] ?: titleMemoryRaw()["$ref|$key"]

    private fun titleMemoryPut(
        ref: String,
        key: String,
        value: String,
    ) {
        val mine = memoryKey(ref, key)
        val m = titleMemoryRaw().toMutableMap()
        m.remove(mine)
        m[mine] = value // move-to-end = LRU touch
        // The pre-profile row is this profile's now, so the other profiles never inherit it.
        m.remove("$ref|$key")
        putTitleMemory(m)
        memoryRaw = null // next read rebuilds once from the new preference text
    }

    /** 0.25..4.0, 1f when unset (per-title speed). */
    fun titleSpeed(ref: String): Float = titleMemoryGet(ref, "speed")?.toFloatOrNull()?.coerceIn(0.25f, 4f) ?: 1f

    fun setTitleSpeed(
        ref: String,
        speed: Float,
    ) = titleMemoryPut(ref, "speed", speed.toString())

    /** Audio track the viewer picked by hand for this title or series; null while the language rule decides. */
    fun titleAudioTrack(ref: String): String? = titleMemoryGet(ref, "audiotrack")?.takeIf { it.isNotBlank() }

    fun setTitleAudioTrack(
        ref: String,
        track: String,
    ) = titleMemoryPut(ref, "audiotrack", track)

    /** Subtitle track picked by hand, or [com.carteltv.tv.ui.player.TRACK_OFF] when subtitles were turned off. */
    fun titleSubtitleTrack(ref: String): String? = titleMemoryGet(ref, "subtrack")?.takeIf { it.isNotBlank() }

    fun setTitleSubtitleTrack(
        ref: String,
        track: String,
    ) = titleMemoryPut(ref, "subtrack", track)

    /** Resume position override for this ref; 0 = follow the global RecentEntry. */
    fun titleResumeMs(ref: String): Long = titleMemoryGet(ref, "resume")?.toLongOrNull()?.coerceAtLeast(0) ?: 0

    fun setTitleResumeMs(
        ref: String,
        posMs: Long,
    ) = titleMemoryPut(ref, "resume", posMs.coerceAtLeast(0).toString())

    /** Per-title subtitle text scale (percent, 100 = default); 100 when unset. */
    fun titleSubtitleScale(ref: String): Int = titleMemoryGet(ref, "subscale")?.toIntOrNull()?.coerceIn(50, 300) ?: 100

    fun setTitleSubtitleScale(
        ref: String,
        pct: Int,
    ) = titleMemoryPut(ref, "subscale", pct.coerceIn(50, 300).toString())

    /** Per-title subtitle timing correction in milliseconds, positive is later; 0 when unset. */
    fun titleSubtitleOffsetMs(ref: String): Int = titleMemoryGet(ref, "suboffset")?.toIntOrNull() ?: 0

    fun setTitleSubtitleOffsetMs(
        ref: String,
        ms: Int,
    ) = titleMemoryPut(ref, "suboffset", ms.toString())

    /**
     * Subtitle offset remembered for this title when it came from [group]'s release. Different rips of the
     * same title go out of sync differently, so the group's correction wins over the title-wide one when
     * it exists; a title without a group in its name shares the title-wide value.
     */
    fun titleGroupSubtitleOffsetMs(
        ref: String,
        group: String,
    ): Int? = titleMemoryGet("$ref/$group", "suboffset")?.toIntOrNull()

    fun setTitleGroupSubtitleOffsetMs(
        ref: String,
        group: String,
        ms: Int,
    ) = titleMemoryPut("$ref/$group", "suboffset", ms.toString())

    /** Cache file name of the online subtitle this title was last shown with; null when it has none. */
    fun titleOnlineSubtitle(ref: String): String? = titleMemoryGet(ref, "onlinesub")?.takeIf { it.isNotBlank() }

    fun setTitleOnlineSubtitle(
        ref: String,
        fileName: String,
    ) = titleMemoryPut(ref, "onlinesub", fileName)

    /** Sound against picture in milliseconds, positive plays the sound later. One value for the whole setup. */
    var audioSyncMs: Int
        get() = sp.getInt("audio_sync_ms", 0)
        set(v) = sp.edit().putInt("audio_sync_ms", v).apply()

    var cwHideTitles: Boolean
        get() = sp.getBoolean("cw_hide_titles", false)
        set(v) = sp.edit().putBoolean("cw_hide_titles", v).apply()

    /** Send Dolby TrueHD (incl. Atmos) to the receiver as a MAT bitstream when the box has no native TrueHD passthrough. */
    var matTrueHd: Boolean
        get() = sp.getBoolean("mat_truehd", true)
        set(v) = sp.edit().putBoolean("mat_truehd", v).apply()

    /** Show preview frames on the seek bar. Opens a second connection to the stream, so it is off by default. */
    var seekThumbs: Boolean
        get() = sp.getBoolean("seek_thumbs", false)
        set(v) = sp.edit().putBoolean("seek_thumbs", v).apply()

    /** Hours of playback with no remote input before asking "Still watching?"; 0 is off. */
    var passOutHours: Int
        get() = sp.getInt("pass_out_hours", 0)
        set(v) = sp.edit().putInt("pass_out_hours", v.coerceIn(0, 12)).apply()

    /** Dialogue Boost: 0 off to 3 strong; applies on next playback. */
    var dialogueBoost: Int
        get() = sp.getInt("dialogue_boost", 0)
        set(v) = sp.edit().putInt("dialogue_boost", v.coerceIn(0, 3)).apply()

    /** Night mode: quiet scenes up, loud ones down, on decoded audio. */
    var nightMode: Boolean
        get() = sp.getBoolean("night_mode", false)
        set(v) = sp.edit().putBoolean("night_mode", v).apply()

    /** resume-card columns; continueWatchingCardColumns */
    var cwColumns: Int
        get() = sp.getInt("cw_columns", 4)
        set(v) = sp.edit().putInt("cw_columns", v.coerceIn(3, 6)).apply()

    enum class BufferPreset(
        val minMs: Int,
        val maxMs: Int,
        val label: String,
    ) {
        LOW(20_000, 60_000, "Low latency"),
        STD(60_000, 240_000, "Standard"),
        XL(120_000, 480_000, "Extended"),
    }

    var bufferPreset: BufferPreset
        get() = BufferPreset.entries.firstOrNull { it.name == sp.getString("buf", null) } ?: BufferPreset.STD
        set(v) = sp.edit().putString("buf", v.name).apply()

    var ambienceEnabled: Boolean
        get() = sp.getBoolean("amb", true)
        set(v) = sp.edit().putBoolean("amb", v).apply()

    /** Up-next behavior: "off" | "early" | "on". */
    var upNextMode: String
        get() = sp.getString("up_next_mode", "on") ?: "on"
        set(v) = sp.edit().putString("up_next_mode", v).apply()
}
