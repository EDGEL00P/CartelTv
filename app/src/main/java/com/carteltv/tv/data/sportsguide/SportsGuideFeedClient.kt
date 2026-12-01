package com.carteltv.tv.data.sportsguide

import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.network.HttpSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Consumer for the static CartelTV sports-guide JSON (`sports-guide.json`).
 *
 * This is a schedule/rights feed, not a live scoreboard: the app fetches one small JSON file
 * over HTTP and caches it in memory.
 */
object SportsGuideFeedClient {
    /** Primary feed URL; override via settings or environment if the published location changes. */
    const val DEFAULT_URL = "https://edgel00p.github.io/CartelTv/sports-guide.json"

    /** Fallback URLs tried in order when the primary returns 404 or fails. */
    val FALLBACK_URLS =
        listOf(
            "https://raw.githubusercontent.com/EDGEL00P/CartelTv/main/sports-guide.json",
            "https://edgel00p.github.io/CartelTv/data/sports-guide.json",
        )

    private const val TTL_MS = 5 * 60_000L

    @Volatile private var cache: CacheEntry? = null

    private data class CacheEntry(
        val url: String,
        val fetchedAtMs: Long,
        val feed: Feed,
    )

    @Serializable
    data class Feed(
        val schema: String = "",
        val days: Int = 0,
        val leagues: List<League> = emptyList(),
        val games: List<Game> = emptyList(),
        val source: Source = Source(),
    )

    @Serializable
    data class Source(
        val provider: String = "",
    )

    @Serializable
    data class League(
        val path: String = "",
        val slug: String = "",
        val name: String = "",
        val regions: List<String> = emptyList(),
        val events: Int = 0,
        @SerialName("rights_curated") val rightsCurated: List<String> = emptyList(),
    )

    @Serializable
    data class Game(
        val id: String = "",
        @SerialName("league_path") val leaguePath: String = "",
        @SerialName("league_slug") val leagueSlug: String = "",
        @SerialName("channel_id") val channelId: String = "",
        val title: String = "",
        @SerialName("start_utc") val startUtc: String = "",
        val status: String? = null,
        val venue: String? = null,
        @SerialName("rights_curated") val rightsCurated: List<String> = emptyList(),
        val regions: List<String> = emptyList(),
        val source: String = "",
    )

    /** Fetch and parse the feed. Throws on transport/parse errors. Returns null on 404 (feed not published). */
    suspend fun fetch(url: String = DEFAULT_URL): Feed? =
        withContext(Dispatchers.IO) {
            try {
                val body = HttpSupport.get(url, connectMs = 10_000, readMs = 20_000)
                HttpSupport.json.decodeFromString(Feed.serializer(), body)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

    /**
     * Cached feed. Returns stale cache on fetch failure when available, so a transient network
     * error does not blank guide data.
     */
    suspend fun cached(
        url: String = DEFAULT_URL,
        force: Boolean = false,
        maxAgeMs: Long = TTL_MS,
    ): Feed? {
        val now = System.currentTimeMillis()
        val cached = cache
        if (!force && cached != null && cached.url == url && now - cached.fetchedAtMs < maxAgeMs) return cached.feed
        val fetched = fetchWithFallback(url)
        return if (fetched != null) {
            cache = CacheEntry(url, now, fetched)
            fetched
        } else {
            cached?.feed?.takeIf { cached.url == url }
        }
    }

    /** Try the primary URL then fallbacks; returns the first non-null feed. */
    private suspend fun fetchWithFallback(url: String = DEFAULT_URL): Feed? {
        val urls = listOf(url) + FALLBACK_URLS.filter { it != url }
        for (u in urls) {
            val result = fetch(u)
            if (result != null) return result
        }
        return null
    }

    fun gamesForLeague(
        feed: Feed,
        leagueSlug: String,
    ): List<Game> = feed.games.filter { it.leagueSlug.equals(leagueSlug, ignoreCase = true) }
}
