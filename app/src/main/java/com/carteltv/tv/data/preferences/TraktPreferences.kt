package com.carteltv.tv.data.preferences

import android.content.SharedPreferences
import com.carteltv.tv.engine.stability.SecretVault

/**
 * Trakt.tv credentials (SecretVault-backed).
 */
class TraktPreferences(private val sp: SharedPreferences) {

    var traktClientId: String
        get() = sp.getString("tk_cid", "") ?: ""
        set(v) = sp.edit().putString("tk_cid", v.trim()).apply()

    var traktClientSecret: String
        get() = SecretVault.decrypt(sp.getString("tk_csec", null), "tk_csec") ?: ""
        set(v) = sp.edit().putString("tk_csec", SecretVault.encrypt(v.trim(), "tk_csec")).apply()

    var traktToken: String
        get() = SecretVault.decrypt(sp.getString("tk_tok", null), "tk_tok") ?: ""
        set(v) = sp.edit().putString("tk_tok", SecretVault.encrypt(v, "tk_tok")).apply()

    var traktRefresh: String
        get() = SecretVault.decrypt(sp.getString("tk_rfr", null), "tk_rfr") ?: ""
        set(v) = sp.edit().putString("tk_rfr", SecretVault.encrypt(v, "tk_rfr")).apply()

    /** When the stored Trakt access token stops working; 0 means unknown, treated as due for a refresh. */
    var traktExpiresAtMs: Long
        get() = sp.getLong("tk_exp", 0L)
        set(v) = sp.edit().putLong("tk_exp", v).apply()
}
