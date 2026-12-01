package com.carteltv.tv.data.preferences

import android.content.SharedPreferences
import com.carteltv.tv.data.debrid.DebridOauth
import com.carteltv.tv.engine.stability.SecretVault
import org.json.JSONObject

/**
 * Debrid credentials: Real-Debrid, Torbox, TMDB key.
 */
class DebridPreferences(
    private val sp: SharedPreferences,
) {
    var debridToken: String
        get() = SecretVault.decrypt(sp.getString("rd_tok", null), "rd_tok") ?: ""
        set(v) = sp.edit().putString("rd_tok", SecretVault.encrypt(v.trim(), "rd_tok")).apply()

    /** Real-Debrid device-flow grant (secret): client credentials and refresh token. Null for a hand-pasted key. */
    var debridOauth: DebridOauth?
        get() =
            SecretVault.decrypt(sp.getString("rd_oauth", null), "rd_oauth")?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching {
                    val j = JSONObject(raw)
                    DebridOauth(
                        j.getString("c"),
                        j.getString("s"),
                        j.getString("r"),
                        j.getString("a"),
                        j.getLong("e"),
                    )
                }.getOrNull()
            }
        set(v) {
            val raw =
                v?.let {
                    JSONObject()
                        .put("c", it.clientId)
                        .put("s", it.clientSecret)
                        .put("r", it.refreshToken)
                        .put("a", it.accessToken)
                        .put("e", it.expiresAtMs)
                        .toString()
                }
            sp.edit().apply { if (raw == null) remove("rd_oauth") else putString("rd_oauth", SecretVault.encrypt(raw, "rd_oauth")) }.apply()
        }

    var torboxToken: String
        get() = SecretVault.decrypt(sp.getString("tb_tok", null), "tb_tok") ?: ""
        set(v) = sp.edit().putString("tb_tok", SecretVault.encrypt(v.trim(), "tb_tok")).apply()

    /** Which cloudLocker the Debrid UI shows: "rd" | "tb" */
    var debridProvider: String
        get() = sp.getString("db_prov", "tb") ?: "tb"
        set(v) = sp.edit().putString("db_prov", v).apply()

    /** Search NZBIndex (free, keyless) and resolve Usenet through TorBox's Usenet cache. */
    var usenetEnabled: Boolean
        get() = sp.getBoolean("usenet_on", true)
        set(v) = sp.edit().putBoolean("usenet_on", v).apply()

    /** TMDB v3 API key (ForYou rail); free key at themoviedb.org */
    var tmdbKey: String
        get() = SecretVault.decrypt(sp.getString("tmdb_k", null), "tmdb_k") ?: ""
        set(v) = sp.edit().putString("tmdb_k", SecretVault.encrypt(v.trim(), "tmdb_k")).apply()

    /** YouTube Data v3 API key (optional for online search); free key at console.cloud.google.com */
    var youtubeKey: String
        get() = SecretVault.decrypt(sp.getString("yt_key", null), "yt_key") ?: ""
        set(v) = sp.edit().putString("yt_key", SecretVault.encrypt(v.trim(), "yt_key")).apply()
}
