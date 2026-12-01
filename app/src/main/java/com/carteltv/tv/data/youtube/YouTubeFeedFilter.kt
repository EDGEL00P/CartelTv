package com.carteltv.tv.data.youtube

import com.carteltv.tv.data.preferences.AppPreferences

/**
 * Feed clean-up for every YouTube listing: clips under the minimum length (Shorts with them), watched and "Not
 * interested" videos, blocked words and channels, and duplicates.
 */
object YouTubeFeedFilter {
    data class Rules(
        val minSeconds: Int = 0,
        val hideWatched: Boolean = false,
        val watchedIds: Set<String> = emptySet(),
        val notInterestedIds: Set<String> = emptySet(),
        val blockedWords: List<String> = emptyList(),
        val blockedChannels: List<String> = emptyList(),
    )

    /** "1:02:03" / "12:34" / "0:45" to seconds, or null for live badges and unparseable text. */
    internal fun seconds(duration: String?): Int? {
        val parts = duration?.trim()?.split(':') ?: return null
        if (parts.isEmpty() || parts.size > 3) return null
        return parts.fold(0) { acc, p -> acc * 60 + (p.toIntOrNull()?.takeIf { it >= 0 } ?: return null) }
    }

    internal fun parseList(raw: String): List<String> = raw.split('\n', ',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    fun current(): Rules {
        val prefs = AppPreferences.youtubeMods
        return Rules(
            minSeconds = prefs.youTubeMinSeconds,
            hideWatched = prefs.youTubeHideWatched,
            watchedIds = if (prefs.youTubeHideWatched) YouTubeLibrary.history().mapTo(HashSet()) { it.videoId } else emptySet(),
            notInterestedIds = YouTubeLibrary.notInterested(),
            blockedWords = parseList(prefs.youTubeBlockWords),
            blockedChannels = parseList(prefs.youTubeBlockChannels),
        )
    }

    fun keep(
        item: YouTubeItem,
        r: Rules,
    ): Boolean =
        when (item) {
            is YouTubeVideo -> {
                val secs = seconds(item.duration)
                (secs == null || secs >= r.minSeconds) && keepVideo(item.videoId, item.title, item.channel, r)
            }

            // A minimum length is there to keep clips out, and every Short is one.
            is YouTubeShort -> {
                r.minSeconds == 0 && keepVideo(item.videoId, item.title, item.channel, r)
            }

            is YouTubePlaylist -> {
                keepText(item.title, item.owner, r)
            }

            is YouTubeChannel -> {
                keepText(null, item.name, r)
            }
        }

    fun <T : YouTubeItem> items(
        list: List<T>,
        r: Rules = current(),
    ): List<T> = list.filter { keep(it, r) }.distinctBy { it.key }

    /** Filters each shelf, drops emptied shelves, and keeps an item only in the first shelf that shows it. */
    fun shelves(
        list: List<YouTubeShelf>,
        r: Rules = current(),
    ): List<YouTubeShelf> {
        val seen = HashSet<String>()
        return list.mapNotNull { s ->
            val kept = s.items.filter { keep(it, r) && seen.add(it.key) }
            if (kept.isEmpty()) null else s.copy(items = kept)
        }
    }

    private fun keepVideo(
        videoId: String,
        title: String?,
        channel: String?,
        r: Rules,
    ): Boolean = videoId !in r.notInterestedIds && !(r.hideWatched && videoId in r.watchedIds) && keepText(title, channel, r)

    private fun keepText(
        title: String?,
        channel: String?,
        r: Rules,
    ): Boolean {
        val words = title?.lowercase()
        if (words != null && r.blockedWords.any { words.contains(it) }) return false
        val name = channel?.lowercase()
        return name == null || r.blockedChannels.none { name == it }
    }
}
