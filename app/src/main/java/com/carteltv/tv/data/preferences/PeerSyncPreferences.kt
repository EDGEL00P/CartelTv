package com.carteltv.tv.data.preferences

import android.content.SharedPreferences
import com.carteltv.tv.engine.stability.SecretVault

/**
 * Multi-TV LAN PeerSync preferences (opt-in; secrets never synced).
 */
class PeerSyncPreferences(private val sp: SharedPreferences) {

    var peerSyncRole: String
        get() = sp.getString("peer_role", "off") ?: "off"
        set(v) = sp.edit().putString("peer_role", v).apply()

    var peerSyncKey: String
        get() = SecretVault.decrypt(sp.getString("peer_key", null), "peer_key") ?: ""
        set(v) = sp.edit().putString("peer_key", SecretVault.encrypt(v.trim(), "peer_key")).apply()
}
