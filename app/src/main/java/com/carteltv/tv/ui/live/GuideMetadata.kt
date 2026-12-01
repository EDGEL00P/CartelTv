package com.carteltv.tv.ui.live

import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.DiscoveryFeeds
import com.carteltv.tv.data.discovery.Rating
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.arr
import com.carteltv.tv.data.network.str
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.stremio.AddonLibrary
import com.carteltv.tv.data.watch.MediaTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Rich metadata for a guide programme, matched by title.
 * The user's installed addons answer first, through their searchable catalogs in priority order;
 * the vaulted TMDB key covers what they miss. Row law: silent on a miss — the
 * panel keeps its plain EPG text, so the guide ships invisible until fed.
 */
object GuideMetadata {

    /**
     * What a title search adds on top of the EPG line. [backdrop] is a landscape frame where the source has one;
     * [poster] a portrait. [title] is the name the source gave its hit, which may not be the programme searched for.
     */
    data class Rich(
        val title: String = "",
        val poster: String? = null,
        val backdrop: String? = null,
        val year: String? = null,
        val rating: Rating? = null,
        val genres: String = "",
        val overview: String? = null,
    )

    private const val FRESH_MS = 24 * 60 * 60_000L
    private val cache = ConcurrentHashMap<String, Pair<Long, Rich?>>()
    private val gate = Semaphore(2)
    private val json get() = HttpSupport.lenientJson

    private val YEAR_SUFFIX = Regex("\\s*\\((?:19|20)\\d{2}\\)\\s*$")
    private val SEPARATOR_TAIL = Regex("\\s*[|\u2022\u2013]\\s.*$")
    private val QUALITY_SUFFIX = Regex("\\s*\\b(?:HD|SD|4K|UHD|FHD|HQ)\\b\\s*$")

    /** Strips EPG noise: a parenthesised year, separator tails and quality tags. */
    internal fun cleanTitle(raw: String): String =
        raw.replace(YEAR_SUFFIX, "")
            .replace(SEPARATOR_TAIL, "")
            .replace(QUALITY_SUFFIX, "")
            .trim()

    /** The query title for continue-watching art: the name [MediaTitle] reads out of a stored title, so
        "EN My Name Is Earl S1 E2" and "Madden - 2026 [MULTI-SUB]" search as "My Name Is Earl" and "Madden". */
    internal fun cwLookupTitle(raw: String): String = cleanTitle(MediaTitle.parse(raw).name)

    /** Lookup key for continue-watching art: [cwLookupTitle] reduced to letters and digits. */
    internal fun cwArtKey(raw: String): String =
        cwLookupTitle(raw).lowercase().filter { it.isLetterOrDigit() }

    suspend fun lookup(rawTitle: String): Rich? {
        val q = cleanTitle(rawTitle)
        if (q.length < 2) return null
        cache[q]?.let { (at, v) -> if (System.currentTimeMillis() - at < FRESH_MS) return v }
        val v = gate.withPermit { withContext(Dispatchers.IO) { addonSearch(q) ?: tmdb(q) } }
        cache[q] = System.currentTimeMillis() to v
        return v
    }

    /**
     * [lookup] for a listing, kept only when the hit carries the listing's own name: a guide is full of titles
     * ("News", "Live Football") whose nearest search result is some other programme.
     */
    suspend fun forListing(rawTitle: String): Rich? =
        lookup(cwLookupTitle(rawTitle))?.takeIf { cwArtKey(it.title) == cwArtKey(rawTitle) }

    private fun get(url: String, headers: Map<String, String> = mapOf("Accept" to "application/json")): JsonObject? =
        suspendRunCatching {
            json.parseToJsonElement(HttpSupport.getBlocking(url, headers)) as? JsonObject
        }.getOrNull()

    /** The first hit from an installed addon's search catalog, movies before series; hits carry everything we show. */
    private suspend fun addonSearch(q: String): Rich? {
        val addons = AddonLibrary.refresh()
        for (type in listOf("movie", "series")) {
            for (addon in addons) {
                val catalog = addon.manifest.catalogs.firstOrNull { c -> c.type == type && c.isSearchable }
                    ?: continue
                val hit = suspendRunCatching { addon.client.catalog(type, catalog.id, search = q) }
                    .getOrNull()?.firstOrNull { it.name.isNotBlank() } ?: continue
                return Rich(
                    title = hit.name,
                    poster = hit.poster,
                    backdrop = hit.background,
                    year = hit.releaseInfo?.take(4)?.takeIf { it.isNotBlank() },
                    rating = hit.score,
                    genres = hit.genres.joinToString(" · "),
                    overview = hit.description?.takeIf { it.isNotBlank() },
                )
            }
        }
        return null
    }

    /** TMDB multi-search, the fallback when no addon matches and a key is vaulted. */
    private fun tmdb(q: String): Rich? {
        val key = AppPreferences.debrid.tmdbKey.trim()
        if (key.isBlank()) return null
        val enc = URLEncoder.encode(q, "UTF-8")
        val (url, headers) = DiscoveryFeeds.tmdbRequest(
            key, "search/multi?query=$enc&include_adult=false",
        )
        val results = get(url, headers)?.arr("results")?.mapNotNull { it as? JsonObject } ?: return null
        val content = results.filter { it.str("media_type") == "movie" || it.str("media_type") == "tv" }
        val hit = content.firstOrNull { (it.str("title") ?: it.str("name"))?.equals(q, ignoreCase = true) == true }
            ?: content.firstOrNull()
            ?: return null
        val isTv = hit.str("media_type") == "tv"
        return Rich(
            title = (hit.str("title") ?: hit.str("name")).orEmpty(),
            poster = DiscoveryFeeds.posterUrl(hit.str("poster_path")),
            backdrop = DiscoveryFeeds.backdropUrl(hit.str("backdrop_path")),
            year = (hit.str("release_date") ?: hit.str("first_air_date"))?.take(4),
            rating = Rating.parse(hit.str("vote_average")),
            genres = hit.arr("genre_ids").mapNotNull { it.jsonPrimitive.content.toIntOrNull() }
                .mapNotNull { (if (isTv) TV_GENRES else MOVIE_GENRES)[it] }.joinToString(" \u00b7 "),
            overview = hit.str("overview"),
        )
    }

    /** TMDB genre ids → names (movie / tv maps differ; the search response only carries ids). */
    private val MOVIE_GENRES = mapOf(
        28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime",
        99 to "Documentary", 18 to "Drama", 10751 to "Family", 14 to "Fantasy", 36 to "History",
        27 to "Horror", 10402 to "Music", 9648 to "Mystery", 10749 to "Romance", 878 to "Science Fiction",
        10770 to "TV Movie", 53 to "Thriller", 10752 to "War", 37 to "Western",
    )
    private val TV_GENRES = mapOf(
        10759 to "Action & Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime",
        99 to "Documentary", 18 to "Drama", 10762 to "Kids", 10763 to "News", 10764 to "Reality",
        10765 to "Sci-Fi & Fantasy", 10766 to "Soap", 10767 to "Talk", 10768 to "War & Politics",
        37 to "Western", 9648 to "Mystery", 10751 to "Family",
    )
}
