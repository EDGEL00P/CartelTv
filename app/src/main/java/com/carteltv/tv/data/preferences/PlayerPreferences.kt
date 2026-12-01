package com.carteltv.tv.data.preferences

import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Player / video surface preferences: trailers, refresh sync, tunneling, audio offload,
 * video enhance, low-latency live, DV native, bar autohide, player clock, recent live,
 * spoiler shield, active leagues, multi-view layouts.
 */
class PlayerPreferences(private val sp: SharedPreferences) {

    /** Auto-play trailers while browsing movie/show details. */
    var autoTrailers: Boolean
        get() = sp.getBoolean("auto_trailers", true)
        set(v) = sp.edit().putBoolean("auto_trailers", v).apply()

    /** YYYY-MM-DD of last "subscription ends soon" card display. */
    var providerExpiryNoticeDay: String
        get() = sp.getString("provider_expiry_day", "") ?: ""
        set(v) = sp.edit().putString("provider_expiry_day", v).apply()

    var playerClock: Boolean
        get() = sp.getBoolean("player_clock", false)
        set(v) = sp.edit().putBoolean("player_clock", v).apply()

    /** Most recently tuned live channels, newest first (stream ids). */
    fun recentLive(): List<Long> =
        sp.getString("recent_live", null)?.split(',')?.mapNotNull { it.toLongOrNull() } ?: emptyList()

    fun noteRecentLive(streamId: Long) {
        val next = (listOf(streamId) + recentLive().filter { it != streamId }).take(24)
        sp.edit().putString("recent_live", next.joinToString(",")).apply()
    }

    /** Leagues shown in Sports, as a CSV of labels. Blank = the built-in set. */
    var activeLeagues: String
        get() = sp.getString("active_leagues", "") ?: ""
        set(v) = sp.edit().putString("active_leagues", v).apply()

    /** Blur scores in Sports and hold score alerts. */
    var spoilerShield: Boolean
        get() = sp.getBoolean("spoiler_shield", false)
        set(v) = sp.edit().putBoolean("spoiler_shield", v).apply()

    /** Switch the TV's refresh rate to the video's frame rate during playback. */
    var refreshSync: Boolean
        get() = sp.getBoolean("refresh_sync", false)
        set(v) = sp.edit().putBoolean("refresh_sync", v).apply()

    /** Hand video decode and release timing to the TV's tunneled path. Conflicts with [videoEnhance], which wins when both are set. */
    var tunneling: Boolean
        get() = sp.getBoolean("tunneling", true)
        set(v) = sp.edit().putBoolean("tunneling", v).apply()

    /** Let compatible compressed audio decode on the DSP to save power. */
    var audioOffload: Boolean
        get() = sp.getBoolean("audio_offload", true)
        set(v) = sp.edit().putBoolean("audio_offload", v).apply()

    /** GL post-processing on every frame (deband + sharpen) to smooth over low-bitrate rips. */
    var videoEnhance: Boolean
        get() = sp.getBoolean("video_enhance", false)
        set(v) = sp.edit().putBoolean("video_enhance", v).apply()

    /** Ask live-TV video decoders for low-latency output (Android 11). */
    var lowLatencyLive: Boolean
        get() = sp.getBoolean("low_latency_live", true)
        set(v) = sp.edit().putBoolean("low_latency_live", v).apply()

    /** Let a box's own Dolby Vision Profile 7 decoder play DV7 instead of converting it. */
    var dvNativeProfile7: Boolean
        get() = sp.getBoolean("dv_native_p7", true)
        set(v) = sp.edit().putBoolean("dv_native_p7", v).apply()

    /** One tuning in a multi-view grid; null = empty cell. */
    @Serializable
    data class MultiViewSlot(val refId: String, val title: String, val url: String)

    /** A saved arrangement of up to four tunings, kept per provider like group configs. */
    @Serializable
    data class MultiViewLayout(val name: String, val slots: List<MultiViewSlot?>)

    private val multiViewLayoutsJson get() = Json { ignoreUnknownKeys = true }

    /** Saved layouts for the active provider, oldest first. */
    fun multiViewLayouts(providerId: String): List<MultiViewLayout> {
        val all = decodeMultiViewLayouts(sp.getString("multiview_layouts", "") ?: "")
        return all[providerId] ?: emptyList()
    }

    fun saveMultiViewLayout(providerId: String, layout: MultiViewLayout) {
        val all = decodeMultiViewLayouts(sp.getString("multiview_layouts", "") ?: "").toMutableMap()
        val cur = all[providerId]?.orEmpty()?.toMutableList() ?: mutableListOf()
        cur.removeAll { it.name == layout.name }
        cur.add(layout)
        all[providerId] = cur
        sp.edit().putString("multiview_layouts", multiViewLayoutsJson.encodeToString(all)).apply()
    }

    fun deleteMultiViewLayout(providerId: String, name: String) {
        val all = decodeMultiViewLayouts(sp.getString("multiview_layouts", "") ?: "").toMutableMap()
        val cur = all[providerId]?.filter { it.name != name } ?: return
        if (cur.isEmpty()) all.remove(providerId) else all[providerId] = cur
        sp.edit().putString("multiview_layouts", multiViewLayoutsJson.encodeToString(all)).apply()
    }

    private fun decodeMultiViewLayouts(raw: String): Map<String, List<MultiViewLayout>> =
        runCatching { multiViewLayoutsJson.decodeFromString<Map<String, List<MultiViewLayout>>>(raw) }
            .getOrDefault(emptyMap())
}
