package com.carteltv.tv.data.preferences

import android.content.SharedPreferences
import com.carteltv.tv.engine.stability.SecretVault

/**
 * Simkl tracker credentials (SecretVault-backed).
 */
class SimklPreferences(private val sp: SharedPreferences) {

    var simklClientId: String
        get() = SecretVault.decrypt(sp.getString("simkl_cid", null), "simkl_cid") ?: ""
        set(v) = sp.edit().putString("simkl_cid", SecretVault.encrypt(v.trim(), "simkl_cid")).apply()

    var simklToken: String
        get() = SecretVault.decrypt(sp.getString("simkl_tok", null), "simkl_tok") ?: ""
        set(v) = sp.edit().putString("simkl_tok", SecretVault.encrypt(v.trim(), "simkl_tok")).apply()

    var simklRefresh: String
        get() = SecretVault.decrypt(sp.getString("simkl_rfr", null), "simkl_rfr") ?: ""
        set(v) = sp.edit().putString("simkl_rfr", SecretVault.encrypt(v.trim(), "simkl_rfr")).apply()

    var simklUser: String
        get() = sp.getString("simkl_user", "") ?: ""
        set(v) = sp.edit().putString("simkl_user", v).apply()

    var simklExpiresAt: Long
        get() = sp.getLong("simkl_exp", 0L)
        set(v) = sp.edit().putLong("simkl_exp", v).apply()

    var simklBlockedUntil: Long
        get() = sp.getLong("simkl_blocked", 0L)
        set(v) = sp.edit().putLong("simkl_blocked", v).apply()
}
