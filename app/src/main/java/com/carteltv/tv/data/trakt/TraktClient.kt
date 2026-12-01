package com.carteltv.tv.data.trakt

import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException

class TraktHttpException(
    val code: Int,
) : IllegalStateException("Trakt HTTP $code")

/**
 * trakt.tv over the OAuth 2.0 device flow: the TV shows a code and the viewer approves it on a phone.
 *
 * App-private storage supplies the client ID of the app's Trakt API application. OAuth calls go to
 * auth.trakt.tv and carry no client secret, which Trakt has retired for apps; the rest is api.trakt.tv.
 */
class TraktClient(
    private val accessToken: String? = null,
) {
    @Serializable data class DeviceCode(
        @SerialName("device_code") val deviceCode: String,
        @SerialName("user_code") val userCode: String,
        @SerialName("verification_url") val verificationUrl: String,
        @SerialName("expires_in") val expiresIn: Int = 600,
        @SerialName("interval") val intervalSec: Int = 5,
    )

    @Serializable data class Tokens(
        @SerialName("access_token") val access: String,
        @SerialName("refresh_token") val refresh: String,
        @SerialName("expires_in") val expiresIn: Long,
    )

    private val json get() = HttpSupport.json

    private fun headers(auth: Boolean): Map<String, String> =
        buildMap {
            put("trakt-api-version", "2")
            put("trakt-api-key", CLIENT_ID)
            if (auth) accessToken?.let { put("Authorization", "Bearer $it") }
        }

    private suspend fun post(
        url: String,
        body: String,
        auth: Boolean,
    ): String =
        withContext(Dispatchers.IO) {
            val (code, text) =
                HttpSupport.request(
                    url = url,
                    method = "POST",
                    headers = headers(auth),
                    body = body,
                    contentType = "application/json",
                    connectMs = 10_000,
                    readMs = 20_000,
                )
            if (code in 200..299) text else throw TraktHttpException(code)
        }

    private suspend fun get(path: String): String = HttpSupport.get("$API$path", headers(auth = true), connectMs = 10_000, readMs = 20_000)

    /**
     * Fetches every page of a Trakt list endpoint. Trakt paginates sync lists (page/limit, default
     * limit 100) and caps limit at 1000; without this a user with more than one page of watchlist
     * or watched items only ever saw page 1. Stops when a page returns fewer than [limit] items.
     * Each page is decoded once and reduced to its items before the next is fetched, so the raw
     * pages never sit in memory together.
     */
    private suspend fun <T> getPaged(
        path: String,
        parse: (List<JsonElement>) -> List<T>,
        limit: Int = 1000,
    ): List<T> {
        val sep = if ('?' in path) '&' else '?'
        val items = ArrayList<T>()
        var page = 1
        while (true) {
            val elements = json.decodeFromString<List<JsonElement>>(get("$path${sep}limit=$limit&page=$page"))
            items += parse(elements)
            if (elements.size < limit) break
            page++
        }
        return items
    }

    suspend fun beginPairing(): DeviceCode {
        val body = buildJsonObject { put("client_id", CLIENT_ID) }.toString()
        return json.decodeFromString<DeviceCode>(post("$AUTH/oauth/device/code", body, auth = false))
    }

    /**
     * One poll attempt; returns tokens once approved, null while pending (400) or on a transient failure.
     * Throws [TraktHttpException] for 404 (bad code), 409 (already used), 410 (expired), 418 (denied) and 429 (slow down).
     */
    suspend fun pollToken(device: DeviceCode): Tokens? =
        try {
            val body =
                buildJsonObject {
                    put("code", device.deviceCode)
                    put("client_id", CLIENT_ID)
                }.toString()
            json.decodeFromString<Tokens>(post("$AUTH/oauth/device/token", body, auth = false))
        } catch (
            e: CancellationException,
        ) {
            throw e
        } catch (e: TraktHttpException) {
            if (e.code in POLL_STOP_CODES) throw e else null
        } catch (_: Exception) {
            null
        }

    /** Swaps a refresh token for a new pair. Throws on any HTTP error so the caller can tell a dead token from a network failure. */
    suspend fun refresh(refreshToken: String): Tokens {
        val body =
            buildJsonObject {
                put("refresh_token", refreshToken)
                put("client_id", CLIENT_ID)
                put("redirect_uri", "urn:ietf:wg:oauth:2.0:oob")
                put("grant_type", "refresh_token")
            }.toString()
        return json.decodeFromString<Tokens>(post("$AUTH/oauth/token", body, auth = false))
    }

    /** Ends the grant behind an access token on Trakt's side. Throws when Trakt refuses or is unreachable. */
    suspend fun revoke(token: String) {
        val body =
            buildJsonObject {
                put("token", token)
                put("client_id", CLIENT_ID)
            }.toString()
        post("$AUTH/oauth/revoke", body, auth = false)
    }

    @Serializable data class Me(
        val username: String? = null,
        val name: String? = null,
    )

    suspend fun me(): Me = json.decodeFromString<Me>(get("/users/me"))

    companion object {
        private val CLIENT_ID: String get() = AppPreferences.trakt.traktClientId
        private const val API = "https://api.trakt.tv"
        private const val AUTH = "https://auth.trakt.tv"

        /** False without a Trakt client ID: nothing can be linked from it. */
        val isConfigured: Boolean get() = CLIENT_ID.isNotBlank()

        internal val POLL_STOP_CODES = setOf(404, 409, 410, 418, 429)
    }

    // Watched surfaces: caches keyed by lowercase title.
    @Serializable data class WatchedMovie(
        val title: String = "",
        val year: Int? = null,
        val plays: Int = 0,
    )

    @Serializable data class WatchedShow(
        val title: String = "",
        val seasons: List<SeasonW> = emptyList(),
    )

    @Serializable data class SeasonW(
        val number: Int = 0,
        val episodes: List<EpW> = emptyList(),
    )

    @Serializable data class EpW(
        val number: Int = 0,
        val plays: Int = 0,
    )

    @Serializable private data class WatchedMovieEnvelope(
        val plays: Int = 0,
        val movie: MediaStub? = null,
    )

    @Serializable private data class WatchedShowEnvelope(
        val show: MediaStub? = null,
        val seasons: List<SeasonW> = emptyList(),
    )

    @Serializable private data class MediaStub(
        val title: String = "",
        val year: Int? = null,
        val ids: MediaIds? = null,
    )

    @Serializable private data class MediaIds(
        val imdb: String? = null,
        val tmdb: Int? = null,
        val slug: String? = null,
    )

    @Serializable private data class WatchlistEnvelope(
        val movie: MediaStub? = null,
        val show: MediaStub? = null,
    )

    /** One watchlist entry with whatever id Trakt still holds. */
    data class WatchlistItem(
        val title: String,
        val year: Int?,
        val imdb: String?,
        val tmdb: Int?,
        val series: Boolean,
    )

    @Serializable private data class CalendarEnvelope(
        @SerialName("first_aired") val firstAired: String? = null,
        val episode: EpisodeStub? = null,
        val show: MediaStub? = null,
    )

    @Serializable private data class EpisodeStub(
        val season: Int? = null,
        val number: Int? = null,
        val title: String? = null,
    )

    /** One episode on the "my shows" calendar. */
    data class CalendarEpisode(
        val show: String,
        val season: Int,
        val episode: Int,
        val title: String,
        val airedMs: Long?,
        val imdb: String?,
        val tmdb: Int?,
    )

    internal fun parseCalendar(raw: String): List<CalendarEpisode> =
        json.decodeFromString<List<CalendarEnvelope>>(raw).mapNotNull { env ->
            val show = env.show?.takeIf { it.title.isNotBlank() } ?: return@mapNotNull null
            val episode = env.episode ?: return@mapNotNull null
            CalendarEpisode(
                show = show.title,
                season = episode.season ?: return@mapNotNull null,
                episode = episode.number ?: return@mapNotNull null,
                title = episode.title.orEmpty(),
                airedMs = env.firstAired?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
                imdb = show.ids?.imdb,
                tmdb = show.ids?.tmdb,
            )
        }

    /** The account's shows airing in the [days] from [from]. Throws when Trakt cannot be reached. */
    suspend fun myEpisodes(
        from: LocalDate,
        days: Int,
    ): List<CalendarEpisode> = parseCalendar(get("/calendars/my/shows/$from/$days"))

    internal fun parseWatchlist(page: List<JsonElement>): List<WatchlistItem> =
        page.mapNotNull { json.decodeFromJsonElement(WatchlistEnvelope.serializer(), it) }.mapNotNull { env ->
            val stub = env.movie ?: env.show ?: return@mapNotNull null
            val title = stub.title.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            WatchlistItem(title, stub.year, stub.ids?.imdb, stub.ids?.tmdb, series = env.show != null)
        }

    /** Throws when Trakt cannot be reached or answers with something other than the list. */
    suspend fun watchlist(): List<WatchlistItem> =
        getPaged("/sync/watchlist/movies", ::parseWatchlist) + getPaged("/sync/watchlist/shows", ::parseWatchlist)

    internal fun parseWatchedMovies(page: List<JsonElement>): List<WatchedMovie> =
        page.mapNotNull { json.decodeFromJsonElement(WatchedMovieEnvelope.serializer(), it) }.mapNotNull { env ->
            val t = env.movie?.title?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            WatchedMovie(title = t, year = env.movie.year, plays = env.plays)
        }

    internal fun parseWatchedShows(page: List<JsonElement>): List<WatchedShow> =
        page.mapNotNull { json.decodeFromJsonElement(WatchedShowEnvelope.serializer(), it) }.mapNotNull { env ->
            val t = env.show?.title?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            WatchedShow(title = t, seasons = env.seasons)
        }

    suspend fun watchedMovies(): List<WatchedMovie> = getPaged("/sync/watched/movies", ::parseWatchedMovies)

    suspend fun watchedShows(): List<WatchedShow> = getPaged("/sync/watched/shows", ::parseWatchedShows)

    /** Mark a movie as watched (fuzzy-matched by title/year on Trakt's side). Throws when Trakt refuses or is unreachable. */
    suspend fun markMovieWatched(
        title: String,
        year: Int?,
    ) {
        val yr = year?.let { "\"year\":$it," } ?: ""
        val body = """{"movies":[{$yr"title":"${title.replace("\"", "'")}","watched_at":"${Instant.now()}"}]}"""
        post("$API/sync/history", body, auth = true)
    }

    /** Mark an episode watched. Throws when Trakt refuses or is unreachable. */
    suspend fun markEpisodeWatched(
        showTitle: String,
        season: Int,
        episode: Int,
    ) {
        val show = showTitle.replace("\"", "'")
        post(
            "$API/sync/history",
            """{"shows":[{"title":"$show","seasons":[{"number":$season,"episodes":[{"number":$episode,"watched_at":"${Instant.now()}"}]}]}]}""",
            auth = true,
        )
    }
}
