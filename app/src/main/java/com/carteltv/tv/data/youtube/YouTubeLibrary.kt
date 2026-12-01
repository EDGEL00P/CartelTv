package com.carteltv.tv.data.youtube

import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** The viewer's own YouTube history, saved list, recent searches and "Not interested" videos, kept on the box. */
object YouTubeLibrary {

    @Serializable
    data class Entry(
        val id: String,
        val title: String,
        val channel: String? = null,
        val duration: String? = null,
        val thumb: String? = null,
        val channelId: String? = null,
        val publishedMs: Long = 0L,
        val publishedText: String? = null,
        val viewsText: String? = null,
    )

    const val HISTORY_CAP = 80
    const val SAVED_CAP = 300
    const val SEARCH_CAP = 12
    const val NOT_INTERESTED_CAP = 500

    /** [item] first, any earlier copy removed, trimmed to [cap]. */
    internal fun <T> front(list: List<T>, item: T, cap: Int, same: (T, T) -> Boolean): List<T> =
        (listOf(item) + list.filterNot { same(it, item) }).take(cap)

    internal fun frontSearch(list: List<String>, query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return list
        return front(list, q, SEARCH_CAP) { a, b -> a.equals(b, ignoreCase = true) }
    }

    private fun toEntry(v: YouTubeVideo) =
        Entry(v.videoId, v.title, v.channel, v.duration, v.thumb, v.channelId, v.publishedMs, v.publishedText, v.viewsText)
    // Every video has a still at a fixed address, so an entry saved without one (opened from a Watch Next card, which
    // carries only the id and title) still shows its frame instead of a monogram.
    private fun toVideo(e: Entry) =
        YouTubeVideo(
            e.id, e.title, e.channel, e.duration, e.thumb ?: "https://i.ytimg.com/vi/${e.id}/hqdefault.jpg",
            e.channelId, e.publishedMs, e.publishedText, e.viewsText,
        )

    /** [fresh] with whatever it lacks taken from [known]: a bare re-watch must not wipe what an earlier one learned. */
    internal fun merged(fresh: Entry, known: Entry?): Entry =
        if (known == null) {
            fresh
        } else {
            fresh.copy(
                channel = fresh.channel ?: known.channel,
                duration = fresh.duration ?: known.duration,
                thumb = fresh.thumb ?: known.thumb,
                channelId = fresh.channelId ?: known.channelId,
                publishedMs = if (fresh.publishedMs != 0L) fresh.publishedMs else known.publishedMs,
                publishedText = fresh.publishedText ?: known.publishedText,
                viewsText = fresh.viewsText ?: known.viewsText,
            )
        }

    private fun read(raw: String): List<Entry> =
        if (raw.isBlank()) emptyList() else runCatching { HttpSupport.json.decodeFromString<List<Entry>>(raw) }.getOrDefault(emptyList())

    private data class EntryCache(val raw: String?, val entries: List<Entry>)
    @Volatile private var historyCache = EntryCache(null, emptyList())
    @Volatile private var savedCache = EntryCache(null, emptyList())

    private fun historyEntries(): List<Entry> {
        val raw = AppPreferences.youtubeMods.youTubeHistoryRaw
        val cur = historyCache
        if (cur.raw == raw) return cur.entries
        val parsed = read(raw)
        historyCache = EntryCache(raw, parsed)
        return parsed
    }

    private fun savedEntries(): List<Entry> {
        val raw = AppPreferences.youtubeMods.youTubeSavedRaw
        val cur = savedCache
        if (cur.raw == raw) return cur.entries
        val parsed = read(raw)
        savedCache = EntryCache(raw, parsed)
        return parsed
    }

    fun history(): List<YouTubeVideo> = historyEntries().map(::toVideo)

    fun noteWatched(v: YouTubeVideo) {
        val known = historyEntries()
        val entry = merged(toEntry(v), known.firstOrNull { it.id == v.videoId })
        AppPreferences.youtubeMods.youTubeHistoryRaw = HttpSupport.json.encodeToString(front(known, entry, HISTORY_CAP) { a, b -> a.id == b.id })
    }

    /** Also drops the video from continue watching, here and in the system Watch Next row. */
    fun removeFromHistory(id: String) {
        AppPreferences.youtubeMods.youTubeHistoryRaw = HttpSupport.json.encodeToString(historyEntries().filterNot { it.id == id })
        AppPreferences.watchHistory.removeRecentByRef("yt:$id")
    }

    fun clearHistory() {
        AppPreferences.youtubeMods.youTubeHistoryRaw = ""
        // From recents rather than history, which is capped and may have dropped older ids.
        AppPreferences.watchHistory.recentEntries().filter { it.ref.startsWith("yt:") }.forEach { AppPreferences.watchHistory.removeRecentByRef(it.ref) }
    }

    fun saved(): List<YouTubeVideo> = savedEntries().map(::toVideo)

    fun isSaved(id: String): Boolean = savedEntries().any { it.id == id }

    /** Adds the video to the top of the saved list, or removes it if already there. Returns true when now saved. */
    fun toggleSaved(v: YouTubeVideo): Boolean {
        val cur = savedEntries()
        return if (cur.any { it.id == v.videoId }) {
            AppPreferences.youtubeMods.youTubeSavedRaw = HttpSupport.json.encodeToString(cur.filterNot { it.id == v.videoId })
            false
        } else {
            AppPreferences.youtubeMods.youTubeSavedRaw = HttpSupport.json.encodeToString(front(cur, toEntry(v), SAVED_CAP) { a, b -> a.id == b.id })
            true
        }
    }

    fun searches(): List<String> = AppPreferences.youtubeMods.youTubeSearchesRaw.split('\n').filter { it.isNotBlank() }

    fun noteSearch(q: String) { AppPreferences.youtubeMods.youTubeSearchesRaw = frontSearch(searches(), q).joinToString("\n") }

    fun notInterested(): Set<String> = notInterestedIds().toSet()

    /** Keeps the video out of every feed from now on; the newest marks are kept when the list is full. */
    fun markNotInterested(videoId: String) {
        AppPreferences.youtubeMods.youTubeNotInterestedRaw =
            front(notInterestedIds(), videoId, NOT_INTERESTED_CAP) { a, b -> a == b }.joinToString("\n")
    }

    private fun notInterestedIds(): List<String> = AppPreferences.youtubeMods.youTubeNotInterestedRaw.split('\n').filter { it.isNotBlank() }

}
