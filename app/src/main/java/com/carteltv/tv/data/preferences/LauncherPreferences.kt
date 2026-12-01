package com.carteltv.tv.data.preferences

import android.content.SharedPreferences

/**
 * Launcher preferences: text size and face, holiday photos, icon pack, app channels,
 * watch country, streaming-app integration.
 */
class LauncherPreferences(private val sp: SharedPreferences) {

    /** How far the whole type hierarchy is scaled: 90, 100, 110 or 120 percent. */
    var textScalePercent: Int
        get() = sp.getInt("text_scale_percent", 100).coerceIn(TEXT_SCALE_MIN, TEXT_SCALE_MAX)
        set(v) = sp.edit().putInt("text_scale_percent", v.coerceIn(TEXT_SCALE_MIN, TEXT_SCALE_MAX)).apply()

    /** Which face carries the interface: "house" (CTV Sans), "mono" (CTV Mono) or "accessible" (Atkinson). */
    var textFace: String
        get() = sp.getString("text_face", TEXT_FACE_HOUSE)?.takeIf { it in TEXT_FACES } ?: TEXT_FACE_HOUSE
        set(v) = sp.edit().putString("text_face", v.trim()).apply()

    /** The text sizes the picker offers, in percent. */
    val textScaleChoices: List<Int> get() = TEXT_SCALE_CHOICES

    private companion object {
        const val TEXT_SCALE_MIN = 80
        const val TEXT_SCALE_MAX = 140
        const val TEXT_FACE_HOUSE = "house"
        const val TEXT_FACE_MONO = "mono"
        const val TEXT_FACE_ACCESSIBLE = "accessible"
        val TEXT_FACES = listOf(TEXT_FACE_HOUSE, TEXT_FACE_MONO, TEXT_FACE_ACCESSIBLE)
        val TEXT_SCALE_CHOICES = listOf(90, 100, 110, 120)
    }

    /** Swimwear and lingerie photos on the holiday countdown instead of the scenic ones. Off: the TV is shared. */
    var glamourHolidayPhotos: Boolean
        get() = sp.getBoolean("glamour_holiday_photos", false)
        set(v) = sp.edit().putBoolean("glamour_holiday_photos", v).apply()

    /** Active ADW/Nova/Go icon pack package name; empty = stock app icons. */
    var iconPack: String
        get() = sp.getString("icon_pack", "") ?: ""
        set(v) = sp.edit().putString("icon_pack", v.trim()).apply()

    /** Show Android TV system app preview channels on Home when READ_TV_LISTINGS is granted. */
    var showAppChannels: Boolean
        get() = sp.getBoolean("show_app_channels", true)
        set(v) = sp.edit().putBoolean("show_app_channels", v).apply()

    /** Two-letter ISO country code for streaming-app deep links & TMDB watch providers; empty = system locale. */
    var watchCountry: String
        get() = sp.getString("watch_country", "") ?: ""
        set(v) = sp.edit().putString("watch_country", v.trim().uppercase()).apply()

    /** When enabled, clicking a discovery/platform title opens its page directly in Netflix/Apple TV/Prime/Disney+. */
    var playInStreamingApp: Boolean
        get() = sp.getBoolean("play_in_streaming_app", false)
        set(v) = sp.edit().putBoolean("play_in_streaming_app", v).apply()
}
