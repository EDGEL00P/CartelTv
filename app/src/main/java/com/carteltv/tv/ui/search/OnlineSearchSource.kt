package com.carteltv.tv.ui.search

import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.DiscoveryFeeds
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.stremio.AddonLibrary
import com.carteltv.tv.data.stremio.StremioClient
import com.carteltv.tv.data.youtube.YouTubeCatalog
import com.carteltv.tv.data.youtube.YouTubeSearchFilters
import com.carteltv.tv.data.youtube.YouTubeSearchType
import com.carteltv.tv.data.youtube.YouTubeVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.net.URLEncoder
import java.util.Locale

/** What the online sources found; [complete] is false when any of them failed or ran out of time. */
data class OnlineResults(val rows: List<SearchResult>, val complete: Boolean) {
    companion object {
        val NONE = OnlineResults(emptyList(), complete = true)
    }
}

/** Each request gets this long, so a slow one costs only its own rows. */
private const val REQUEST_TIMEOUT_MS = 1_500L

/** A request's answer, or null when it failed or ran out of time. */
private suspend fun <T : Any> answer(request: suspend () -> T): T? =
    withTimeoutOrNull(REQUEST_TIMEOUT_MS) { suspendRunCatching { request() }.getOrNull() }

/**
 * Pulls online rows (TMDB / YouTube / Stremio) as unified [SearchResult] rows; SearchScreen merges them with
 * local catalog hits. A source without its key has nothing to add; one that cannot be asked leaves the answer
 * incomplete, which the page says.
 */
object OnlineSearchSource {
    suspend fun search(query: String): OnlineResults {
        val q = query.trim()
        if (q.length < 2) return OnlineResults.NONE
        val answers =
            coroutineScope {
                val tmdb = async { answer { TmdbOnline.search(q) } }
                val youtube = async { answer { YouTubeOnline.search(q) } }
                val stremio = async { StremioOnline.search(q) }
                listOf(tmdb.await(), youtube.await()) + stremio.await()
            }
        return OnlineResults(
            rows = answers.flatMap { it.orEmpty() }.distinctBy { it.dedupeKey() },
            complete = answers.none { it == null },
        )
    }
}

private object TmdbOnline {
    /** Search TMDB titles (movies and shows) for a text query; returns a list of [SearchResult] or empty. */
    suspend fun search(query: String): List<SearchResult> = withContext(Dispatchers.IO) {
        val key = AppPreferences.debrid.tmdbKey.trim()
        if (key.isBlank()) return@withContext emptyList()
        // search/multi is the text endpoint; find/ expects an external id (tt…), not free text.
        val (url, headers) = DiscoveryFeeds.tmdbRequest(key, "search/multi")
        val joiner = if ('?' in url) '&' else '?'
        val language = Locale.getDefault().toLanguageTag()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val body = HttpSupport.get("$url${joiner}include_adult=false&language=$language&query=$encoded", headers)
        parseSearch(body)
    }

    /** Parse a TMDB search/multi payload; people and rows without an id are left out. */
    private fun parseSearch(body: String): List<SearchResult> {
        val root = HttpSupport.lenientJson.parseToJsonElement(body).jsonObject
        val out = mutableListOf<SearchResult>()
        fun text(obj: JsonObject, key: String): String? = (obj[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        fun poster(obj: JsonObject): String? = text(obj, "poster_path")?.let { "https://image.tmdb.org/t/p/w342$it" }

        (root["results"] as? JsonArray)?.forEach { el ->
            val hit = el as? JsonObject ?: return@forEach
            val type = text(hit, "media_type")?.takeIf { it == "movie" || it == "tv" } ?: return@forEach
            val id = text(hit, "id") ?: return@forEach
            val name = if (type == "tv") text(hit, "name") ?: text(hit, "original_name") else text(hit, "title") ?: text(hit, "original_title")
            name ?: return@forEach
            val year = (if (type == "tv") text(hit, "first_air_date") else text(hit, "release_date"))?.take(4) ?: ""
            out += SearchResult(
                id = id, title = name,
                subtitle = year.takeIf { it.isNotBlank() },
                thumbnailUrl = poster(hit),
                source = "tmdb", url = "tmdb:$type:$id",
            )
        }
        return out
    }
}

private object YouTubeOnline {
    /** Search YouTube for a query and return [SearchResult] rows. */
    suspend fun search(query: String): List<SearchResult> = withContext(Dispatchers.IO) {
        val key = AppPreferences.debrid.youtubeKey.trim()
        if (key.isBlank()) return@withContext emptyList()
        val page = YouTubeCatalog.search(query, YouTubeSearchFilters(type = YouTubeSearchType.VIDEOS))
        checkNotNull(page) { "YouTube search failed" }.items.filterIsInstance<YouTubeVideo>().map { v ->
            SearchResult(
                id = v.videoId,
                title = v.title,
                subtitle = null,
                thumbnailUrl = v.thumb,
                source = "youtube",
                url = v.videoId,
            )
        }
    }
}

private object StremioOnline {
    /** Asks every searchable add-on catalog at once; one answer for each, null where it could not be asked. */
    suspend fun search(query: String): List<List<SearchResult>?> {
        val addons = answer { withContext(Dispatchers.IO) { AddonLibrary.refresh() } } ?: return listOf(null)
        return coroutineScope {
            addons
                .flatMap { loaded -> loaded.manifest.catalogs.filter { it.isSearchable }.map { loaded to it } }
                .map { (loaded, cat) -> async { answer { hits(loaded, cat, query) } } }
                .awaitAll()
        }
    }

    private suspend fun hits(
        loaded: AddonLibrary.Loaded,
        cat: StremioClient.Manifest.CatalogDecl,
        query: String,
    ): List<SearchResult> {
        val catalogType = cat.type.takeIf { it.isNotBlank() } ?: "movie"
        return loaded.client.catalog(catalogType, cat.id, search = query).map { m ->
            // An anime catalog holds movies and series; each hit opens as its own type.
            val type = m.type?.takeIf { it.isNotBlank() } ?: catalogType
            SearchResult(
                id = m.id,
                title = m.name,
                subtitle = m.releaseInfo,
                thumbnailUrl = m.poster,
                source = "stremio",
                url = "stremio:${type}:${m.id}",
            )
        }
    }
}