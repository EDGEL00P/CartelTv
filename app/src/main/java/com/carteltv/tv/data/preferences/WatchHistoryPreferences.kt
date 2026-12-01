package com.carteltv.tv.data.preferences

import android.content.Context
import android.content.SharedPreferences
import com.carteltv.tv.data.provider.StreamCredentials
import com.carteltv.tv.data.watch.WatchNextPublisher
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Continue-watching / recents preferences.
 *
 * Entry grammar: ref|title|url[|poster|positionMs|durationMs]. v1 entries (3 fields) stay legal.
 * Playback, up-next and dismissal also update the system Watch Next row through [WatchNextPublisher].
 */
class WatchHistoryPreferences(
    private val appContext: Context,
    private val sp: SharedPreferences,
    private val json: Json,
    private val providerPreferences: ProviderPreferences,
    private val profileId: () -> String,
) {

    @Serializable
    data class RecentEntry(
        val ref: String, val title: String, val url: String,
        val poster: String = "", val positionMs: Long = 0, val durationMs: Long = 0,
    )

    /** Recents are per profile: the history of the person watching is not the history of the house. */
    private fun recentsKey(): String = "recents_${profileId()}"

    fun recents(): List<String> {
        val key = recentsKey()
        if (!sp.contains(key)) {
            // First read after the update: the one global history becomes this profile's starting point.
            val legacy = sp.getString("recents", null)
            if (!legacy.isNullOrBlank()) sp.edit().putString(key, legacy).apply()
        }
        return sp.getString(key, null)?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
    }

    fun replaceRecents(entries: List<String>) {
        sp.edit().putString(recentsKey(), entries.joinToString("\n")).apply()
    }

    /** Drops a continue-watching card by ref, whatever entry grammar stored it, and its Watch Next row. */
    fun removeRecentByRef(ref: String) {
        replaceRecents(recents().filter { parseRecent(it).ref != ref })
        if (ref.isNotBlank()) WatchNextPublisher.recentRemoved(appContext, ref)
    }

    /** Continue-watching hides: entries the user dismissed from Home.
        Keys are `pkg:title` for system Watch Next rows. Bounded to 200. */
    fun hiddenWatchNext(): Set<String> =
        sp.getString("cw_hidden_wn_${profileId()}", null)?.split("\n")?.filter { it.isNotBlank() }?.toSet() ?: emptySet()

    fun hideWatchNext(key: String) {
        val cur = ((hiddenWatchNext() + key).toList().takeLast(200)).toSet()
        sp.edit().putString("cw_hidden_wn_${profileId()}", cur.joinToString("\n")).apply()
    }

    /**
     * Puts [ref] at the top of recents, replacing any entry it already had and keeping that entry's
     * resume position, and its picture when [poster] is blank. [poster] is the card's picture: a 16:9 frame
     * where the caller has one, since the Continue watching cards are wide. Encoded through [encodeRecent]:
     * provider titles carry `|` ("ASIA-AU| ESPN 2 HD"), which a hand-joined entry would turn into the url field.
     */
    fun addRecent(ref: String, title: String, url: String, poster: String = "") {
        val prior = recentEntries().firstOrNull { it.ref == ref }
        val entry = (prior ?: RecentEntry(ref, title, url)).let { it.copy(title = title, url = url, poster = poster.ifBlank { it.poster }) }
        val rest = recents().filter { parseRecent(it).ref != ref }
        replaceRecents((listOf(encodeRecent(entry)) + rest).take(30))
    }

    fun recentEntries(): List<RecentEntry> = recents().map(::parseRecent)

    fun parseRecent(raw: String): RecentEntry {
        val p = raw.split("|")
        // Entries written before addRecent encoded its title kept a raw `|` from it, splitting the title
        // across fields. Then field 2 is a title fragment rather than a link, and the url is the first link after it.
        val u = if (p.size <= 2 || p[2].isEmpty() || isLink(p[2])) 2 else (3 until p.size).firstOrNull { isLink(p[it]) } ?: 2
        return RecentEntry(
            ref = p.getOrElse(0) { "" },
            title = if (p.size > 1) p.subList(1, u.coerceAtMost(p.size)).joinToString("|") else "?",
            url = restoreStreamCredentials(p.getOrElse(u) { "" }),
            poster = p.getOrNull(u + 1) ?: "",
            positionMs = p.getOrNull(u + 2)?.toLongOrNull() ?: 0,
            durationMs = p.getOrNull(u + 3)?.toLongOrNull() ?: 0,
        )
    }

    /** A stored url: a path or `scheme:` with no spaces. Title fragments (" ESPN 2 HD") have spaces or no scheme. */
    private fun isLink(field: String): Boolean = ' ' !in field && (field.startsWith("/") || LINK_SCHEME.containsMatchIn(field))

    private fun encodeRecent(e: RecentEntry): String =
        listOf(e.ref, e.title.replace("|", " "), StreamCredentials.redact(e.url), e.poster,
            e.positionMs.toString(), e.durationMs.toString()).joinToString("|")

    /** Upsert by ref (any entry grammar), carrying forward poster when the writer omits it; publishes to Watch Next. */
    fun notePlayback(ref: String, title: String, url: String, poster: String,
                     positionMs: Long, durationMs: Long) {
        upsert(ref, title, url, poster, positionMs, durationMs)
        recentEntries().firstOrNull { it.ref == ref }?.let { WatchNextPublisher.notePlayback(appContext, it) }
    }

    /** Puts the episode after the finished [fromRef] into recents and the system Watch Next row. */
    fun queueUpNext(ref: String, title: String, url: String, fromRef: String) {
        val entries = recentEntries()
        if (entries.any { it.ref == ref && it.positionMs > 0 }) return
        val poster = entries.firstOrNull { it.ref == fromRef }?.poster.orEmpty()
        upsert(ref, title, url, poster, 0, 0)
        recentEntries().firstOrNull { it.ref == ref }?.let { WatchNextPublisher.upNext(appContext, it) }
    }

    private fun upsert(ref: String, title: String, url: String, poster: String,
                       positionMs: Long, durationMs: Long) {
        val prior = recentEntries().firstOrNull { it.ref == ref }
        val merged = RecentEntry(
            ref = ref, title = title, url = url,
            poster = poster.ifBlank { prior?.poster.orEmpty() },
            positionMs = positionMs.coerceAtLeast(0),
            durationMs = durationMs.coerceAtLeast(0),
        )
        val rest = recents().filter { parseRecent(it).ref != ref }
        replaceRecents((listOf(encodeRecent(merged)) + rest).take(30))
    }

    /** countdown widget target (epoch ms); 0 = unset */
    var countdownTargetMs: Long
        get() = sp.getLong("countdown_ts", 0)
        set(v) = sp.edit().putLong("countdown_ts", v).apply()

    private companion object {
        val LINK_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")
    }

    private fun restoreStreamCredentials(url: String): String {
        if (StreamCredentials.USER !in url) return url
        val c = providerPreferences.credentials ?: return ""
        return StreamCredentials.restore(url, c.user, c.pass)
    }
}
