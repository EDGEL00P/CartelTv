package com.carteltv.tv.data.trakt
import com.carteltv.tv.AppScope
import com.carteltv.tv.core.suspendRunCatching

import com.carteltv.tv.data.preferences.AppPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/** Process-wide Trakt state + in-memory watched caches keyed by lowercase title. */
object TraktAuth {
    var client: TraktClient? = null
        private set

    var watchedMovies: Set<String> = emptySet(); private set
    var watchedEpisodes: Set<String> = emptySet(); private set   // "title:s:e"
    var userName: String? = null; private set

    fun bootstrap() {
        val tok = AppPreferences.trakt.traktToken
        client = if (TraktClient.isConfigured && tok.isNotBlank()) TraktClient(tok) else null
    }

    private val refreshLock = Mutex()

    /**
     * Renew this long before expiry: enough for clock drift and a slow request, and short even against a 24-hour token.
     * Every call renews an expired token first, so a longer margin buys nothing.
     */
    private const val REFRESH_MARGIN_MS = 60 * 60 * 1000L

    /** True once Trakt has rejected the refresh token, so the user has to pair again. An offline refresh never sets it. */
    var needsReconnect: Boolean = false; private set

    internal fun needsRefresh(expiresAtMs: Long, nowMs: Long): Boolean =
        expiresAtMs == 0L || nowMs >= expiresAtMs - REFRESH_MARGIN_MS

    private fun store(tokens: TraktClient.Tokens) {
        AppPreferences.trakt.traktToken = tokens.access
        AppPreferences.trakt.traktRefresh = tokens.refresh
        AppPreferences.trakt.traktExpiresAtMs = System.currentTimeMillis() + tokens.expiresIn * 1000
        client = TraktClient(tokens.access)
    }

    fun completePairing(tokens: TraktClient.Tokens) {
        store(tokens)
        needsReconnect = false
    }

    /**
     * Forgets the account on this device, then ends the grant on Trakt's side. Trakt calls that step optional:
     * when it cannot be reached, the access token still dies with its 7-day life and nothing here can renew it.
     */
    fun unpair() {
        val token = AppPreferences.trakt.traktToken
        AppPreferences.trakt.traktToken = ""
        AppPreferences.trakt.traktRefresh = ""
        AppPreferences.trakt.traktExpiresAtMs = 0L
        needsReconnect = false
        userName = null
        watchedMovies = emptySet()
        watchedEpisodes = emptySet()
        client = null
        if (token.isNotBlank()) AppScope.io.launch { suspendRunCatching { TraktClient().revoke(token) } }
    }

    /**
     * Trakt access tokens last 7 days and refresh tokens are single-use, so refreshes run one at a time
     * and the new pair is stored together.
     */
    suspend fun ensureFresh() {
        if (!TraktClient.isConfigured || AppPreferences.trakt.traktToken.isBlank() || AppPreferences.trakt.traktRefresh.isBlank()) return
        if (!needsRefresh(AppPreferences.trakt.traktExpiresAtMs, System.currentTimeMillis())) return
        refreshLock.withLock {
            // A caller that waited on the lock finds the tokens already renewed.
            if (!needsRefresh(AppPreferences.trakt.traktExpiresAtMs, System.currentTimeMillis())) return
            try {
                store(TraktClient().refresh(AppPreferences.trakt.traktRefresh))
                needsReconnect = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: TraktHttpException) {
                // 400 or 401 means the refresh token is dead; a 5xx is retried on the next call.
                if (e.code == 400 || e.code == 401) needsReconnect = true
            } catch (_: Exception) {
                // Offline or an unreadable reply: the old tokens stay and the next call retries.
            }
        }
    }

    /** The accounts' watchlist, or empty when Trakt is not linked. */
    suspend fun watchlist(): List<TraktClient.WatchlistItem> {
        ensureFresh()
        return client?.watchlist().orEmpty()
    }

    /** The past week's episodes of the account's shows, today included; empty when Trakt is not linked. */
    suspend fun recentEpisodes(): List<TraktClient.CalendarEpisode> {
        ensureFresh()
        return client?.myEpisodes(LocalDate.now().minusDays(6), 7).orEmpty()
    }

    /** A failed read keeps what is already cached, so an offline moment never marks everything unwatched. */
    suspend fun refreshAccount() {
        ensureFresh()
        val c = client ?: return
        suspendRunCatching { c.me().username }.onSuccess { userName = it }
        suspendRunCatching { c.watchedMovies() }.onSuccess { movies ->
            watchedMovies = movies.map { it.title.lowercase() }.toSet()
        }
        suspendRunCatching { c.watchedShows() }.onSuccess { shows ->
            watchedEpisodes = shows
                .flatMap { ws -> ws.seasons.flatMap { s -> s.episodes.map { e -> "${ws.title.lowercase()}:${s.number}:${e.number}" } } }
                .toSet()
        }
    }

    fun isMovieWatched(title: String) = title.lowercase() in watchedMovies
    fun isEpisodeWatched(show: String, season: Int, episode: Int) =
        "$show:$season:$episode".lowercase() in watchedEpisodes
    suspend fun scrobbleMovie(title: String, year: Int?) {
        ensureFresh()
        client?.markMovieWatched(title, year)
        refreshAccount()
    }
    suspend fun scrobbleEpisode(showTitle: String, season: Int, episode: Int) {
        ensureFresh()
        client?.markEpisodeWatched(showTitle, season, episode)
        refreshAccount()
    }
}
