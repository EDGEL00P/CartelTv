package com.carteltv.tv.data.preferences

import android.content.SharedPreferences
import com.carteltv.tv.engine.stability.SecretVault

/**
 * Private DNS / ad-blocking preferences.
 */
class DnsPreferences(private val sp: SharedPreferences) {

    var nextDnsProfileTyped: String
        get() = SecretVault.decrypt(sp.getString("dns_nd_profile", null), "dns_nd_profile") ?: ""
        set(v) = sp.edit().putString("dns_nd_profile", SecretVault.encrypt(v.trim(), "dns_nd_profile")).apply()

    var nextDnsProfileBuiltIn: String
        get() = sp.getString("dns_nd_builtin", "") ?: ""
        set(v) = sp.edit().putString("dns_nd_builtin", v.trim()).apply()

}
