package com.carteltv.tv.ui.catalog

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.MetaRepository
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.trakt.TraktAuth
import com.carteltv.tv.data.trakt.TraktClient
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.nav.AppSection
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.nav.SectionNav
import com.carteltv.tv.ui.components.DeckCard
import com.carteltv.tv.ui.components.DeckRail
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.DeckStage
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.StagedScreen
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.home.resumeLine
import com.carteltv.tv.ui.home.resumeRecents
import com.carteltv.tv.ui.home.splitTitle
import com.carteltv.tv.ui.live.GuideMetadata
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.nav.ShellTop

private const val ZONE = "library"

/** Everything kept, on the shared deck stage: what is mid-way through, saved titles, the Trakt list, favourites. */
@Composable
fun LibraryScreen() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val recents = remember(tick) { resumeRecents(AppPreferences.recentEntries(), Int.MAX_VALUE) }
    val saved = remember(tick) { AppPreferences.libraryEntries() }
    // Saving mirrors into the favourites set, which also holds live channels. Only a titled favourite that is not
    // already saved has anything to show here.
    val favourites =
        remember(tick) {
            val savedIds = saved.mapTo(HashSet()) { it.id }
            AppPreferences.favIds().filter { raw ->
                val parts = raw.split('|')
                !parts[0].startsWith("live:") && parts[0] !in savedIds && !parts.getOrNull(1).isNullOrBlank()
            }
        }
    var trakt by remember { mutableStateOf<List<TraktClient.WatchlistItem>>(emptyList()) }
    LaunchedEffect(tick) {
        if (TraktAuth.client != null) trakt = suspendRunCatching { TraktAuth.watchlist() }.getOrDefault(emptyList())
    }

    // The player writes resume points while it is away; refresh when the page comes back.
    LaunchedEffect(Unit) { tick++ }

    val cwArt = rememberCwArt(recents)
    val cwTitle = stringResource(R.string.catalog_continue_watching)
    val savedTitle = stringResource(R.string.library_saved)
    val traktTitle = stringResource(R.string.library_trakt)
    val favouritesTitle = stringResource(R.string.library_favourites)

    val rails =
        remember(recents, saved, trakt, favourites, cwArt) {
            listOf(
                DeckRail("cw", cwTitle, DeckShape.POSTER, recents.map { recentCard(context, it, cwArt) }),
                DeckRail("saved", savedTitle, DeckShape.POSTER, saved.map { savedCard(context, it) { tick++ } }),
                DeckRail("trakt", traktTitle, DeckShape.POSTER, trakt.map { traktCard(context, it) }.distinctBy { it.key }),
                DeckRail("fav", favouritesTitle, DeckShape.POSTER, favourites.map { favouriteCard(context, it) { tick++ } }),
            ).filter { it.cards.isNotEmpty() }
        }
    val entry = remember { FocusRequester() }

    ScreenPage(bleedTop = true, bleedStart = true) {
        StagedScreen {
            if (rails.isEmpty()) {
                EmptyState(
                    stringResource(R.string.library_empty),
                    modifier = Modifier.padding(top = ShellTop),
                    hint = stringResource(R.string.library_empty_hint),
                    actionLabel = stringResource(R.string.library_browse),
                    onAction = { SectionNav.go(AppSection.MOVIES) },
                )
            } else {
                DeckStage(rails, ZONE, entry)
            }
        }
    }
}

private fun recentCard(
    context: Context,
    e: AppPreferences.RecentEntry,
    cwArt: Map<String, String>,
): DeckCard {
    val parts = splitTitle(e.title)
    return DeckCard(
        key = e.ref,
        title = parts.name,
        onClick = { AppLauncher.resume(context, e.url, e.title, e.ref) },
        subtitle = resumeLine(context::getString, parts, e.positionMs, e.durationMs),
        // The player saves history without art; the same lookup Home and On Demand use fills the poster.
        art = e.poster.ifBlank { null } ?: cwArt[GuideMetadata.cwArtKey(e.title)],
        progress = if (e.durationMs > 0) (e.positionMs.toFloat() / e.durationMs).coerceIn(0f, 1f) else 0f,
        primaryLabel = context.getString(R.string.catalog_resume),
    )
}

private fun savedCard(
    context: Context,
    entry: AppPreferences.LibraryEntry,
    onRemoved: () -> Unit,
): DeckCard {
    val target = routeFor(entry.type, entry.id, entry.name, entry.poster)
    val rating = entry.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
    return DeckCard(
        key = entry.id,
        title = entry.name,
        onClick = { target?.let { Nav.push(it) } },
        subtitle = listOfNotNull(entry.year.takeIf { it.isNotBlank() }, rating).joinToString(" · ").ifBlank { null },
        art = entry.poster.ifBlank { null },
        backdrop = entry.backdrop.ifBlank { entry.poster }.ifBlank { null },
        menu = {
            TvDialogs.confirm(context.getString(R.string.library_remove_question), entry.name, destructive = true) {
                AppPreferences.removeFromLibrary(entry.id)
                onRemoved()
            }
        },
        loadDescription = (target as? Route.Meta)?.let { meta -> { overviewOf(meta) } },
        primaryLabel = context.getString(R.string.catalog_more_info),
    )
}

private fun traktCard(
    context: Context,
    item: TraktClient.WatchlistItem,
): DeckCard {
    val type = if (item.series) "series" else "movie"
    val ref = traktRef(type, item.imdb, item.tmdb)
    val target = ref?.let { routeFor(type, it, item.title, null) }
    return DeckCard(
        key = ref ?: "$type:${item.title}:${item.year}",
        title = item.title,
        onClick = { target?.let { Nav.push(it) } },
        subtitle = item.year?.toString(),
        badge = context.getString(R.string.library_badge_trakt),
        loadDescription = (target as? Route.Meta)?.let { meta -> { overviewOf(meta) } },
        primaryLabel = context.getString(R.string.catalog_more_info),
    )
}

/** A favourite is stored as "ref|title|url". One with no title page plays its stored address. */
private fun favouriteCard(
    context: Context,
    raw: String,
    onRemoved: () -> Unit,
): DeckCard {
    val parts = raw.split('|')
    val ref = parts[0]
    val title = parts[1]
    val url = parts.getOrNull(2).orEmpty()
    val target = routeFor(if (ref.startsWith("series:")) "series" else "movie", ref, title, null)
    return DeckCard(
        key = raw,
        title = title,
        onClick = {
            if (target != null) {
                Nav.push(target)
            } else if (url.isNotBlank()) {
                AppLauncher.player(context, url, title, ref)
            }
        },
        badge = if (ref.startsWith("movie:")) context.getString(R.string.library_badge_movie) else null,
        menu = {
            AppPreferences.toggleFav(raw)
            onRemoved()
        },
        primaryLabel = context.getString(if (target != null) R.string.catalog_more_info else R.string.catalog_play),
    )
}

/** The synopsis from the title page's cached lookup. */
private suspend fun overviewOf(meta: Route.Meta): String? =
    suspendRunCatching { MetaRepository.load(meta.type, meta.id, meta.title, meta.poster) }.getOrNull()?.overview

/** A saved ref opens its title page: add-on and TMDB refs by id, provider refs by their own page. */
/** The library's id for a title Trakt names, or null when Trakt holds no usable id for it. */
internal fun traktRef(
    type: String,
    imdb: String?,
    tmdb: Int?,
): String? = imdb?.let { "stremio:$it" } ?: tmdb?.let { "tmdb:$type:$it" }

internal fun routeFor(
    type: String,
    id: String,
    name: String,
    poster: String?,
): Route? =
    when {
        id.startsWith("stremio:") -> {
            Route.Meta(type, id.removePrefix("stremio:"), name, poster)
        }

        id.startsWith("tmdb:") -> {
            Route.Meta(type, id, name, poster)
        }

        id.startsWith("movie:") -> {
            id.removePrefix("movie:").toLongOrNull()?.let { Route.Movie(it, name, null, poster, null) }
        }

        id.startsWith("series:") -> {
            id
                .removePrefix("series:")
                .substringBefore('/')
                .toLongOrNull()
                ?.let { Route.Series(it, name, poster, null) }
        }

        else -> {
            null
        }
    }
