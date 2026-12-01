package com.carteltv.tv.data.preferences

import android.content.SharedPreferences
import com.carteltv.tv.data.stremio.StremioClient

/** The add-ons this install uses, in priority order, and whether playback events are sent to them. */
class AddonPreferences(
    private val sp: SharedPreferences,
) {
    /**
     * The installed add-ons in priority order. Cinemeta is seeded once as an ordinary first entry, so a fresh install
     * has metadata and the user can then reorder or remove it like any other.
     */
    fun urls(): MutableList<String> {
        val saved =
            sp
                .getString("addons", null)
                ?.split("\n")
                ?.filter { it.isNotBlank() }
                ?.toMutableList() ?: mutableListOf()
        if (sp.getBoolean(SEEDED, false)) return saved
        synchronized(lock) {
            if (StremioClient.CINEMETA !in saved) saved.add(0, StremioClient.CINEMETA)
            sp
                .edit()
                .putString("addons", saved.joinToString("\n"))
                .putBoolean(SEEDED, true)
                .apply()
        }
        return saved
    }

    private fun save(list: List<String>) {
        sp.edit().putString("addons", list.joinToString("\n")).apply()
    }

    /** Serializes the read-modify-write cycle: the phone companion (IO) and the Settings UI (main) both mutate this list. */
    private val lock = Any()

    fun add(url: String): Boolean =
        synchronized(lock) {
            val cur = urls()
            val norm = StremioClient.normalizeBaseUrl(url)
            if (norm.isBlank() || norm in cur) return false
            cur.add(norm)
            save(cur)
            return true
        }

    fun remove(url: String) =
        synchronized(lock) {
            val cur = urls()
            cur.remove(url)
            save(cur)
        }

    /**
     * Opt-in only: `player` and `library` events carry the viewer's watch activity to add-ons
     * that declare those resources. Default off, as the protocol itself warns.
     */
    var sendEvents: Boolean
        get() = sp.getBoolean("send_stremio_events", false)
        set(v) = sp.edit().putBoolean("send_stremio_events", v).apply()

    private companion object {
        const val SEEDED = "addons_cinemeta_seeded"
    }
}
