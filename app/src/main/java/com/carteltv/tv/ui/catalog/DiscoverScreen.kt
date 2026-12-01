package com.carteltv.tv.ui.catalog

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.DiscoveryFeeds
import com.carteltv.tv.data.network.HttpFailure
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.nav.AppSection
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.nav.SectionNav
import com.carteltv.tv.ui.components.DeckCard
import com.carteltv.tv.ui.components.DeckRail
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.DeckStage
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.PageError
import com.carteltv.tv.ui.components.PageLoading
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.nav.ShellTop

private data class DiscoverRow(
    val key: String,
    val title: String,
    val cards: List<DiscoveryFeeds.Card>,
)

/**
 * TMDB discovery rails on the shared deck stage: trending, popular, top rated and coming, or one genre. The media
 * and genre picks come from the top bar; every card opens the shared title page.
 */
@Composable
fun DiscoverScreen() {
    val key = AppPreferences.debrid.tmdbKey
    val filter = CatalogNav.filterFor(CatalogNav.DISCOVER)
    val media = filter.media
    val genre = filter.genre
    var rows by remember { mutableStateOf<List<DiscoverRow>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    // TMDB answered 401/403: a key is stored but rejected, and Retry can never clear that.
    var keyRejected by remember { mutableStateOf(false) }
    var retryTick by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val resources = LocalResources.current

    val genreNames = remember(resources) { DiscoveryFeeds.GENRES.map { resources.getString(it.first) } }
    LaunchedEffect(genreNames, AppPreferences.general.hideGenres) {
        CatalogNav.genres = if (AppPreferences.general.hideGenres) emptyList() else genreNames
    }
    DisposableEffect(Unit) {
        CatalogNav.active = CatalogNav.DISCOVER
        onDispose { if (CatalogNav.active == CatalogNav.DISCOVER) CatalogNav.active = null }
    }

    LaunchedEffect(key, media, genre, retryTick) {
        rows = null
        loadFailed = false
        keyRejected = false
        if (key.isBlank()) return@LaunchedEffect
        val genreId = genre?.let { DiscoveryFeeds.GENRES.getOrNull(genreNames.indexOf(it))?.second }
        rows =
            loadDiscoverRows(context, key, media, genre, genreId) { failure ->
                loadFailed = true
                if (failure is HttpFailure && (failure.code == 401 || failure.code == 403)) keyRejected = true
            }
    }

    // Each pick keeps its own place, so a new one starts at the top and an old one returns to the card left.
    val zone = "discover:${media.name}:${genre.orEmpty()}"
    val entry = remember { FocusRequester() }
    val moreInfo = stringResource(R.string.catalog_more_info)
    val rails =
        remember(rows) {
            rows.orEmpty().map { row ->
                DeckRail(row.key, row.title, DeckShape.POSTER, row.cards.map { discoverCard(it, row.title, moreInfo) })
            }
        }

    ScreenPage(bleedTop = true, bleedStart = true) {
        val shown = rows
        val message = Modifier.fillMaxSize().padding(top = ShellTop)
        when {
            key.isBlank() -> {
                EmptyState(
                    stringResource(R.string.discover_need_key),
                    modifier = message,
                    hint = stringResource(R.string.discover_need_key_hint),
                    actionLabel = stringResource(R.string.catalog_open_settings),
                    onAction = { SectionNav.go(AppSection.SETUP) },
                )
            }

            shown == null -> {
                PageLoading(message)
            }

            shown.isEmpty() && keyRejected -> {
                EmptyState(
                    stringResource(R.string.discover_key_rejected),
                    modifier = message,
                    hint = stringResource(R.string.discover_key_rejected_hint),
                    actionLabel = stringResource(R.string.catalog_open_settings),
                    onAction = { SectionNav.go(AppSection.SETUP) },
                )
            }

            shown.isEmpty() && loadFailed -> {
                PageError(
                    stringResource(R.string.discover_load_failed),
                    modifier = message,
                    retryLabel = stringResource(R.string.catalog_retry),
                    onRetry = { retryTick++ },
                )
            }

            shown.isEmpty() -> {
                EmptyState(
                    stringResource(R.string.discover_empty),
                    modifier = message,
                    actionLabel = stringResource(R.string.catalog_retry),
                    onAction = { retryTick++ },
                )
            }

            else -> {
                DeckStage(rails, zone, entry)
            }
        }
    }
}

private suspend fun loadDiscoverRows(
    context: Context,
    key: String,
    media: CatalogMedia,
    genre: String?,
    genreId: Int?,
    onFailure: (Throwable) -> Unit,
): List<DiscoverRow> {
    suspend fun fetched(block: suspend () -> List<DiscoveryFeeds.Card>): List<DiscoveryFeeds.Card> =
        suspendRunCatching { block() }
            .getOrElse { failure ->
                onFailure(failure)
                emptyList()
            }.distinctBy { "${it.media}:${it.id}" }

    if (genre != null) {
        val movies = "movie" to R.string.catalog_rail_movies
        val shows = "tv" to R.string.catalog_rail_shows
        val kinds =
            when (media) {
                CatalogMedia.MOVIES -> listOf(movies)
                CatalogMedia.SHOWS -> listOf(shows)
                CatalogMedia.MIXED -> listOf(movies, shows)
            }
        return kinds.mapNotNull { (kind, label) ->
            val cards = fetched { DiscoveryFeeds.discover(key, kind, genreId) }
            DiscoverRow("genre:$kind", context.getString(label, genre), cards).takeIf { cards.isNotEmpty() }
        }
    }
    return DiscoveryFeeds.FEEDS_ORDER.mapNotNull { feed ->
        // A feed TMDB has no series leg for is left out of Shows rather than filled with something else.
        if (media == CatalogMedia.SHOWS && feed.tvPath == null) return@mapNotNull null
        val cards =
            fetched {
                when (media) {
                    CatalogMedia.MIXED -> DiscoveryFeeds.row(key, feed, mixTv = feed.tvPath != null)
                    CatalogMedia.SHOWS -> DiscoveryFeeds.row(key, feed, path = feed.tvPath ?: feed.path)
                    CatalogMedia.MOVIES -> DiscoveryFeeds.row(key, feed)
                }
            }
        DiscoverRow("${feed.name}:${media.name}", context.getString(feed.label), cards).takeIf { cards.isNotEmpty() }
    }
}

private fun discoverCard(
    card: DiscoveryFeeds.Card,
    railTitle: String,
    moreInfo: String,
): DeckCard {
    val type = if (card.media == "tv") "series" else "movie"
    val art = DiscoveryFeeds.posterUrl(card.poster)
    return DeckCard(
        key = "$type:${card.id}",
        title = card.title,
        onClick = { Nav.push(Route.Meta(type, "tmdb:$type:${card.id}", card.title, art)) },
        subtitle = listOfNotNull(card.year, card.rating?.label).joinToString(" · ").ifBlank { null },
        art = art,
        backdrop = DiscoveryFeeds.backdropUrl(card.backdrop) ?: art,
        description = card.overview,
        primaryLabel = moreInfo,
        eyebrow = railTitle,
        score = card.rating?.label,
        facts = listOfNotNull(card.year?.takeIf { it.isNotBlank() }),
    )
}
