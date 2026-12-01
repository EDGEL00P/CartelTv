package com.carteltv.tv.data.scrape

import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.arr
import com.carteltv.tv.data.network.obj
import com.carteltv.tv.data.network.str
import com.carteltv.tv.data.stremio.matchesSeries
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder

/** A body the mirror could not serve as the API's JSON is a failure, not an empty result. */
private fun parseRoot(body: String): JsonElement = HttpSupport.lenientJson.parseToJsonElement(body)

private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")

private fun episodeTag(
    season: Int,
    episode: Int,
) = "S%02dE%02d".format(season, episode)

object YtsSource : ScrapeSource {
    override val id = "YTS"
    internal val MIRRORS = listOf("https://yts.mx", "https://yts.lt", "https://yts.am")

    override fun applies(request: ScrapeRequest) = !request.isSeries

    override suspend fun search(request: ScrapeRequest): List<Release> =
        parse(MirrorHttp.get(id, MIRRORS, "/api/v2/list_movies.json?query_term=${encode(request.imdbId)}&limit=5"))

    internal fun parse(body: String): List<Release> {
        val movies = (parseRoot(body) as? JsonObject).obj("data").arr("movies")
        return movies.filterIsInstance<JsonObject>().flatMap { movie ->
            val title = movie.str("title").orEmpty()
            val year = movie.str("year").orEmpty()
            movie.arr("torrents").filterIsInstance<JsonObject>().mapNotNull { t ->
                val hash = cleanHash(t.str("hash")) ?: return@mapNotNull null
                val name =
                    listOf(title, year, t.str("quality"), t.str("type"), t.str("video_codec"))
                        .filterNot { it.isNullOrBlank() }
                        .joinToString(" ")
                Release(hash, name, t.str("seeds")?.toIntOrNull() ?: 0, t.str("size_bytes")?.toLongOrNull() ?: 0L, id)
            }
        }
    }
}

object EztvSource : ScrapeSource {
    override val id = "EZTV"
    internal val MIRRORS = listOf("https://eztvx.to", "https://eztv.re", "https://eztv.wf", "https://eztv.tf", "https://eztv.yt")
    private const val PAGE_SIZE = 100
    private const val MAX_PAGES = 3

    override fun applies(request: ScrapeRequest) = request.isSeries

    override suspend fun search(request: ScrapeRequest): List<Release> {
        val imdb = request.imdbId.removePrefix("tt")
        val out = mutableListOf<Release>()
        for (page in 1..MAX_PAGES) {
            val batch = parse(MirrorHttp.get(id, MIRRORS, "/api/get-torrents?imdb_id=$imdb&limit=$PAGE_SIZE&page=$page"))
            out += batch
            val found = batch.any { matchesSeries(request.title, it.name, request.season, request.episode, request.aliases) }
            if (found || batch.size < PAGE_SIZE) break
        }
        return out
    }

    internal fun parse(body: String): List<Release> {
        val torrents = (parseRoot(body) as? JsonObject).arr("torrents")
        return torrents.filterIsInstance<JsonObject>().mapNotNull { t ->
            val hash = cleanHash(t.str("hash")) ?: return@mapNotNull null
            val name = (t.str("title") ?: t.str("filename")).orEmpty()
            Release(hash, name, t.str("seeds")?.toIntOrNull() ?: 0, t.str("size_bytes")?.toLongOrNull() ?: 0L, id)
        }
    }
}

object PirateBaySource : ScrapeSource {
    override val id = "TPB"
    internal val MIRRORS = listOf("https://apibay.org")

    override fun applies(request: ScrapeRequest) = true

    override suspend fun search(request: ScrapeRequest): List<Release> {
        val query =
            if (request.isSeries && request.season != null && request.episode != null) {
                "${request.title} ${episodeTag(request.season, request.episode)}"
            } else {
                listOfNotNull(request.title, request.year).joinToString(" ")
            }
        return parse(MirrorHttp.get(id, MIRRORS, "/q.php?q=${encode(query)}&cat=200"))
    }

    internal fun parse(body: String): List<Release> {
        val rows = parseRoot(body) as? JsonArray ?: return emptyList()
        return rows.filterIsInstance<JsonObject>().mapNotNull { r ->
            val hash = cleanHash(r.str("info_hash")) ?: return@mapNotNull null
            Release(hash, r.str("name").orEmpty(), r.str("seeders")?.toIntOrNull() ?: 0, r.str("size")?.toLongOrNull() ?: 0L, id)
        }
    }
}
