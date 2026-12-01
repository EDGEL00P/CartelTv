package com.carteltv.tv.data.preferences

import android.content.SharedPreferences

/** The Stremio account used to import its add-on collection; not the add-ons themselves. */
class StremioAccountPreferences(
    private val sp: SharedPreferences,
) {
    var authKey: String
        get() = sp.getString("stremio_auth", "") ?: ""
        set(v) = sp.edit().putString("stremio_auth", v.trim()).apply()

    var email: String
        get() = sp.getString("stremio_email", "") ?: ""
        set(v) = sp.edit().putString("stremio_email", v.trim()).apply()
}
