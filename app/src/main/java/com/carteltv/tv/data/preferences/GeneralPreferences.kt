package com.carteltv.tv.data.preferences

import android.content.SharedPreferences
import com.carteltv.tv.data.remap.KeyRemap
import com.carteltv.tv.engine.stability.SecretVault

private const val DEFAULT_UPDATE_FEED = "https://github.com/EDGEL00P/CartelTv/releases/latest/download/update.json"
private val ALLOWED_UPDATE_HOSTS = setOf("github.com", "raw.githubusercontent.com", "objects.githubusercontent.com")

/**
 * General / miscellaneous preferences: clock, updater feed, sleep timer, key remap,
 * profiles, status bar, launcher authority, stream badges, history.
 */
class GeneralPreferences(
    private val sp: SharedPreferences,
    /** Called once the active profile has actually changed, so what is scoped to a person can be re-scoped. */
    private val onProfileChanged: () -> Unit = {},
) {
    /** Epoch-ms of the last completed search query (online results cache / invalidation). */
    var lastQuery: Long
        get() = sp.getLong("last_query_ms", 0L)
        set(v) = sp.edit().putLong("last_query_ms", v).apply()

    /** Newline-separated recent search queries, newest first; the Search page caps the list. */
    var recentSearchesRaw: String
        get() = sp.getString("search_recent_raw", "").orEmpty()
        set(v) = sp.edit().putString("search_recent_raw", v).apply()

    var clock24: Boolean
        get() = sp.getBoolean("clock24", false)
        set(v) = sp.edit().putBoolean("clock24", v).apply()

    // epg-latest is published with --latest=false, so "latest" always resolves to the newest app release.
    var updaterFeedUrl: String
        get() = sanitizeUpdaterFeed(sp.getString("updater_feed", "").orEmpty())
        set(v) = sp.edit().putString("updater_feed", sanitizeUpdaterFeed(v)).apply()

    private fun sanitizeUpdaterFeed(raw: String): String {
        val value = raw.trim()
        if (value.isBlank()) return DEFAULT_UPDATE_FEED
        val uri = runCatching { java.net.URI(value) }.getOrNull() ?: return DEFAULT_UPDATE_FEED
        val host = uri.host?.lowercase() ?: return DEFAULT_UPDATE_FEED
        return if (uri.scheme == "https" && host in ALLOWED_UPDATE_HOSTS) value else DEFAULT_UPDATE_FEED
    }

    var focusSounds: Boolean
        get() = sp.getBoolean("focus_sounds", true)
        set(v) = sp.edit().putBoolean("focus_sounds", v).apply()

    /** last-chosen sleep minutes for one-press re-arm */
    var sleepMinutes: Int
        get() = sp.getInt("sleep_min", 45)
        set(v) = sp.edit().putInt("sleep_min", v.coerceIn(5, 240)).apply()

    /** notification popup overlay on Home */
    var noticePopups: Boolean
        get() = sp.getBoolean("notice_pop", true)
        set(v) = sp.edit().putBoolean("notice_pop", v).apply()

    /** score-change alerts from the followed-game monitor */
    var gameAlerts: Boolean
        get() = sp.getBoolean("game_alerts", true)
        set(v) = sp.edit().putBoolean("game_alerts", v).apply()

    /** severe-weather alerts for the device's own place */
    var weatherAlerts: Boolean
        get() = sp.getBoolean("weather_alerts", true)
        set(v) = sp.edit().putBoolean("weather_alerts", v).apply()

    /** Key remaps as "flavor:keycode=action" lines. */
    private fun remapRaw(): String = sp.getString("remap_map", "") ?: ""

    private fun setRemapRaw(v: String) = sp.edit().putString("remap_map", v).apply()

    fun remapBindings(): List<KeyRemap.Bind> = KeyRemap.parse(remapRaw())

    fun addRemapBinding(b: KeyRemap.Bind) {
        val cur = remapBindings().filterNot { it.flavor == b.flavor && it.keyCode == b.keyCode }
        setRemapRaw(KeyRemap.serialize(cur + b))
    }

    fun clearRemapBinding(b: KeyRemap.Bind) =
        setRemapRaw(
            KeyRemap.serialize(remapBindings().filterNot { it == b }),
        )

    var profilesJson: String
        get() = sp.getString("prof_json", "") ?: ""
        set(v) = sp.edit().putString("prof_json", v).apply()
    var activeProfileId: String
        get() = sp.getString("prof_active", "") ?: ""
        set(v) {
            val was = sp.getString("prof_active", "") ?: ""
            sp.edit().putString("prof_active", v).apply()
            if (v != was) onProfileChanged()
        }
    var usageJson: String
        get() = sp.getString("prof_usage", "") ?: ""
        set(v) = sp.edit().putString("prof_usage", v).apply()
    var askProfileOnBoot: Boolean
        get() = sp.getBoolean("prof_boot", true)
        set(v) = sp.edit().putBoolean("prof_boot", v).apply()

    /** Redirect stock TV launcher windows back to CartelTV via KeyRemapService. */
    var overrideHomeButton: Boolean
        get() = sp.getBoolean("override_home_button", true)
        set(v) = sp.edit().putBoolean("override_home_button", v).apply()

    /** Direct KEYCODE_HOME interception via FLAG_REQUEST_FILTER_KEY_EVENTS (zero flash). */
    var enhancedHomeDetection: Boolean
        get() = sp.getBoolean("better_home_detection", false)
        set(v) = sp.edit().putBoolean("better_home_detection", v).apply()

    /** Keep Back from exiting CartelTV at the root home surface. */
    var overrideBackButton: Boolean
        get() = sp.getBoolean("override_back_button", true)
        set(v) = sp.edit().putBoolean("override_back_button", v).apply()

    /** Relaunch CartelTV automatically on BOOT_COMPLETED / QUICKBOOT_POWERON. */
    var startOnBoot: Boolean
        get() = sp.getBoolean("start_on_boot", true)
        set(v) = sp.edit().putBoolean("start_on_boot", v).apply()

    /** Show Android TV system Watch Next rail on Home when programs exist. */
    var showWatchNext: Boolean
        get() = sp.getBoolean("show_watch_next", true)
        set(v) = sp.edit().putBoolean("show_watch_next", v).apply()

    /** Tracks whether initial Accessibility-enabled defaults were applied once. */
    var accessibilityDefaultsConfigured: Boolean
        get() = sp.getBoolean("accessibility_defaults_configured", false)
        set(v) = sp.edit().putBoolean("accessibility_defaults_configured", v).apply()

    /** Tracks whether the Android 13+ runtime POST_NOTIFICATIONS prompt was shown once. */
    var notifPromptDone: Boolean
        get() = sp.getBoolean("notif_prompt_done", false)
        set(v) = sp.edit().putBoolean("notif_prompt_done", v).apply()

    /** The home-screen channel whose browsable ask has already gone out; the ask is not repeated for it. */
    var homeChannelAskedId: Long
        get() = sp.getLong("home_channel_asked_id", 0L)
        set(v) = sp.edit().putLong("home_channel_asked_id", v).apply()
    var historyOn: Boolean
        get() = sp.getBoolean("history_on", true)
        set(v) = sp.edit().putBoolean("history_on", v).apply()

    /** Google AI Studio key for the assistant's answers; blank falls back to the keyless providers. */
    var aiKey: String
        get() = SecretVault.decrypt(sp.getString("ai_key", null), "ai_key") ?: ""
        set(v) = sp.edit().putString("ai_key", SecretVault.encrypt(v.trim(), "ai_key")).apply()

    /** scheduled DVR jobs, SecretVault-encrypted JSON list */
    var scheduledJobsRaw: String
        get() = sp.getString("sched_jobs", "") ?: ""
        set(v) = sp.edit().putString("sched_jobs", v).apply()

    /** DVR padding: minutes pulled in front of / added after every scheduled capture. */
    var recPadBeforeMin: Int
        get() = sp.getInt("rec_pad_before", 0).coerceIn(0, 30)
        set(v) = sp.edit().putInt("rec_pad_before", v.coerceIn(0, 30)).apply()

    var recPadAfterMin: Int
        get() = sp.getInt("rec_pad_after", 0).coerceIn(0, 30)
        set(v) = sp.edit().putInt("rec_pad_after", v.coerceIn(0, 30)).apply()

    /** Search torrent indexes from inside the app, alongside any Stremio addons. */
    var builtInSources: Boolean
        get() = sp.getBoolean("builtin_sources", true)
        set(v) = sp.edit().putBoolean("builtin_sources", v).apply()

    /** Hide hardcoded + provider genre chips and TMDB genre rails. The data stays; only the UI is hidden. */
    var hideGenres: Boolean
        get() = sp.getBoolean("hide_genres", false)
        set(v) = sp.edit().putBoolean("hide_genres", v).apply()
}
