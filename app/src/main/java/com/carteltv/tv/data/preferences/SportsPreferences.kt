package com.carteltv.tv.data.preferences

import android.content.SharedPreferences

private const val MAX_SCORE_DELAY_SEC = 300

/**
 * Sports preferences: card size, layout, odds, zones, alerts, league picks.
 */
class SportsPreferences(private val sp: SharedPreferences) {

    /** Auto-play reminded game on its channel when it starts. */
    var sportsAutoPlay: Boolean
        get() = sp.getBoolean("sports_auto_play", false)
        set(v) = sp.edit().putBoolean("sports_auto_play", v).apply()

    fun sportsPreferredCountries(): List<String> =
        sp.getString("sports_countries", null)?.split(",")?.filter { it.isNotBlank() } ?: emptyList()

    fun setSportsPreferredCountries(countries: List<String>) {
        sp.edit().putString("sports_countries", countries.joinToString(",")).apply()
    }

    /** Hide leagues with no games in Sports. */
    var sportsHideEmptyLeagues: Boolean
        get() = sp.getBoolean("sports_hide_empty", true)
        set(v) = sp.edit().putBoolean("sports_hide_empty", v).apply()

    /** Favourite league ID in Sports. */
    var sportsFavoriteLeague: String
        get() = sp.getString("sports_fav_league", "") ?: ""
        set(v) = sp.edit().putString("sports_fav_league", v.trim()).apply()

    /** Which zone the sports screens use: "auto" (from the viewer's IP) or "device". */
    var sportsZoneMode: String
        get() = sp.getString("sports_zone_mode", "auto") ?: "auto"
        set(v) = sp.edit().putString("sports_zone_mode", v).apply()

    /** The zone the viewer picked from the world list; used when [sportsZoneMode] is "manual". */
    var sportsZoneManual: String
        get() = sp.getString("sports_zone_manual", "") ?: ""
        set(v) = sp.edit().putString("sports_zone_manual", v).apply()

    /** The zone the IP lookup last returned, and when; used when [sportsZoneMode] is "auto". */
    var ipZoneId: String
        get() = sp.getString("ip_zone_id", "") ?: ""
        set(v) = sp.edit().putString("ip_zone_id", v).apply()
    var ipZoneAtMs: Long
        get() = sp.getLong("ip_zone_at", 0L)
        set(v) = sp.edit().putLong("ip_zone_at", v).apply()

    /** Prefer quality over speed in sports channel matching. */
    var sportsPreferQuality: Boolean
        get() = sp.getBoolean("sports_prefer_quality", true)
        set(v) = sp.edit().putBoolean("sports_prefer_quality", v).apply()

    /** The score of the game on screen, over live TV. */
    var sportsScoreBar: Boolean
        get() = sp.getBoolean("sports_score_bar", true)
        set(v) = sp.edit().putBoolean("sports_score_bar", v).apply()

    /** How far behind live the app shows scores and sends score alerts, in seconds, to match a lagging stream. 0 is off. */
    var scoreDelaySec: Int
        get() = sp.getInt("score_delay", 0).coerceIn(0, MAX_SCORE_DELAY_SEC)
        set(v) = sp.edit().putInt("score_delay", v.coerceIn(0, MAX_SCORE_DELAY_SEC)).apply()

    /** User's game/team → channel picks as JSON. */
    var sportsChannelPicks: String
        get() = sp.getString("sports_channel_picks", "") ?: ""
        set(v) = sp.edit().putString("sports_channel_picks", v).apply()
}
