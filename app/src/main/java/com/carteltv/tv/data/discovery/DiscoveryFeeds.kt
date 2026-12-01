package com.carteltv.tv.data.discovery

import androidx.annotation.StringRes
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.network.HttpSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URL

/**
 * DISCOVERY FEEDS (row taxonomy — TRENDING /
 * POPULAR / TOP RATED / UPCOMING — fed by TMDB public endpoints, the
 * key CartelTV already vaults for ForYou).
 *
 * Row law: enhancement-gated (silent when no key — ships
 * invisible until fed"), each row independently droppable when a feed
 * fails; nothing promises a liveliness it can't keep.
 */
object DiscoveryFeeds {
    data class Card(
        val id: Int,
        val title: String,
        val poster: String?,
        val rating: Rating?,
        val year: String?,
        val media: String, // "movie" | "tv"
        val backdrop: String? = null,
        val overview: String? = null,
    )

    private val json get() = HttpSupport.lenientJson

    enum class Feed(
        val path: String,
        val tvPath: String? = null,
        @StringRes val label: Int,
    ) {
        TRENDING("trending/movie/week", "trending/tv/week", R.string.catalog_feed_trending),
        NOW_PLAYING("movie/now_playing", null, R.string.catalog_feed_in_cinemas),
        POPULAR("movie/popular", "tv/popular", R.string.catalog_feed_popular),
        TOP_RATED("movie/top_rated", "tv/top_rated", R.string.catalog_feed_top_rated),
        UPCOMING("movie/upcoming", null, R.string.catalog_feed_coming_soon),
    }

    /** hold-OK cycle order */
    val FEEDS_ORDER = listOf(Feed.TRENDING, Feed.POPULAR, Feed.TOP_RATED, Feed.UPCOMING)

    /** The first-party content feeds the On Demand sections ship: trending, popular, top rated, coming soon, in cinemas. */
    private val CONTENT_FEEDS = listOf(Feed.TRENDING, Feed.POPULAR, Feed.TOP_RATED, Feed.UPCOMING, Feed.NOW_PLAYING)

    /** A TMDB request: a v4 read token (a JWT) goes in the Authorization header, a v3 key can only be a query parameter. */
    internal fun tmdbRequest(
        apiKey: String,
        path: String,
    ): Pair<String, Map<String, String>> {
        val key = apiKey.trim().removePrefix("Bearer ").trim()
        val base = "https://api.themoviedb.org/3/$path"
        return if (key.startsWith("eyJ") && key.count { it == '.' } == 2) {
            base to mapOf("Authorization" to "Bearer $key")
        } else {
            val sep = if (base.contains('?')) "&" else "?"
            "$base${sep}api_key=$key" to emptyMap()
        }
    }

    private fun fetch(
        apiKey: String,
        path: String,
    ): List<Card> {
        val safePath = if ("include_adult" in path) path else path + (if ('?' in path) "&" else "?") + "include_adult=false"
        val (url, headers) = tmdbRequest(apiKey, safePath)
        val txt = HttpSupport.getBlocking(url, headers)
        val arr = json.parseToJsonElement(txt).jsonObject["results"]?.jsonArray ?: return emptyList()
        return arr.take(18).mapNotNull { el ->
            val o = el.jsonObject
            val isTv = path.startsWith("tv/") || path.startsWith("trending/tv") || path.startsWith("discover/tv")

            fun text(key: String) = (o[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            Card(
                id = o["id"]?.jsonPrimitive?.content?.toIntOrNull() ?: return@mapNotNull null,
                title = (o["title"] ?: o["name"])?.jsonPrimitive?.content ?: return@mapNotNull null,
                poster = text("poster_path"),
                backdrop = text("backdrop_path"),
                overview = text("overview"),
                rating = Rating.parse(o["vote_average"]?.jsonPrimitive?.content),
                year =
                    ((o["release_date"] ?: o["first_air_date"])?.jsonPrimitive?.content)
                        ?.take(4)
                        ?.takeIf { it.isNotBlank() },
                media = if (isTv) "tv" else "movie",
            )
        }
    }

    /**
     * One row's content; a media flip interleaves tv into movie-dominated feeds. [path] overrides the feed's movie
     * path. Throws when that path cannot be fetched; the interleaved tv leg is optional.
     */
    suspend fun row(
        apiKey: String,
        feed: Feed,
        mixTv: Boolean = false,
        path: String = feed.path,
    ): List<Card> =
        withContext(Dispatchers.IO) {
            coroutineScope {
                val primary = async { fetch(apiKey, path) }
                val secondary: List<Card>? =
                    if (mixTv && feed.tvPath != null) {
                        suspendRunCatching { fetch(apiKey, feed.tvPath) }.getOrDefault(emptyList())
                    } else {
                        null
                    }
                val p = primary.await()
                if (secondary == null) return@coroutineScope p
                // weave: 2 movie : 1 tv
                val s = secondary
                val out = mutableListOf<Card>()
                var pi = 0
                var si = 0
                while (pi < p.size || si < s.size) {
                    repeat(2) { if (pi < p.size) out += p[pi++] }
                    if (si < s.size) out += s[si++]
                }
                out
            }
        }

    /** One row by raw TMDB path, for the TV leg of a feed. */
    suspend fun path(
        apiKey: String,
        path: String,
    ): List<Card> =
        withContext(Dispatchers.IO) {
            suspendRunCatching { fetch(apiKey, path) }.getOrDefault(emptyList())
        }

    data class ContentRow(
        @StringRes val titleRes: Int,
        val cards: List<Card>,
    )

    /**
     * The first-party content rows — trending, popular, top rated, coming soon and in cinemas — for one media
     * kind, from real TMDB metadata. One rail per feed; the media kind picks the movie or series leg of it.
     */
    suspend fun content(
        apiKey: String,
        media: String,
    ): List<ContentRow> =
        withContext(Dispatchers.IO) {
            coroutineScope {
                CONTENT_FEEDS
                    .map { feed ->
                        async {
                            val path = if (media == "tv") feed.tvPath ?: return@async null else feed.path
                            val cards = suspendRunCatching { row(apiKey, feed, path = path) }.getOrDefault(emptyList())
                            if (cards.isEmpty()) null else ContentRow(feed.label, cards)
                        }
                    }.awaitAll()
                    .filterNotNull()
            }
        }

    /** Discover by genre: the same row shape, one media kind, TMDB's popularity order. Throws when it cannot be fetched. */
    suspend fun discover(
        apiKey: String,
        media: String,
        genreId: Int?,
    ): List<Card> =
        withContext(Dispatchers.IO) {
            val kind = if (media == "tv") "tv" else "movie"
            val genre = genreId?.let { "&with_genres=$it" } ?: ""
            fetch(apiKey, "discover/$kind?sort_by=popularity.desc$genre")
        }

    data class Genre(
        val id: Int,
        val name: String,
    )

    private val genreCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Genre>>>()
    private const val GENRE_TTL_MS = 6 * 60 * 60_000L

    /** TMDB's full genre list for one media kind ("movie"/"tv"); every-genre coverage renders from this, nothing hardcoded. */
    suspend fun genres(
        apiKey: String,
        kind: String,
    ): List<Genre> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            genreCache[kind]?.takeIf { now - it.first < GENRE_TTL_MS }?.let { return@withContext it.second }
            val (url, headers) = tmdbRequest(apiKey, "genre/$kind/list")
            val txt =
                suspendRunCatching {
                    HttpSupport.getBlocking(url, headers)
                }.getOrNull() ?: return@withContext emptyList()
            val arr =
                suspendRunCatching { json.parseToJsonElement(txt).jsonObject["genres"]?.jsonArray }
                    .getOrNull()
                    .orEmpty()
            val list =
                arr.mapNotNull { el ->
                    val o = el.jsonObject
                    Genre(
                        id = o["id"]?.jsonPrimitive?.content?.toIntOrNull() ?: return@mapNotNull null,
                        name = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null,
                    )
                }
            if (list.isNotEmpty()) genreCache[kind] = System.currentTimeMillis() to list
            list
        }

    /** The chips both Discover and shelf editing offer: a short, popular set, not a taxonomy. */
    val GENRES =
        listOf(
            R.string.genre_action to 28,
            R.string.genre_adventure to 12,
            R.string.genre_animation to 16,
            R.string.genre_comedy to 35,
            R.string.genre_crime to 80,
            R.string.genre_documentary to 99,
            R.string.genre_drama to 18,
            R.string.genre_family to 10751,
            R.string.genre_fantasy to 14,
            R.string.genre_horror to 27,
            R.string.genre_mystery to 9648,
            R.string.genre_romance to 10749,
            R.string.genre_sci_fi to 878,
            R.string.genre_thriller to 53,
            R.string.genre_war to 10752,
        )

    /** poster → absolute URL (TMDB 342w) */
    fun posterUrl(path: String?): String? = path?.let { "https://image.tmdb.org/t/p/w342$it" }

    /** backdrop → absolute URL (TMDB 780w: banner-wide without weighing on a TV's decoder) */
    internal fun backdropUrl(path: String?): String? = path?.let { "https://image.tmdb.org/t/p/w780$it" }

    /** backdrop → absolute URL at the uploaded size, for a picture that fills the screen and is zoomed into */
    internal fun fullScreenBackdropUrl(path: String?): String? = path?.let { "https://image.tmdb.org/t/p/original$it" }
}
