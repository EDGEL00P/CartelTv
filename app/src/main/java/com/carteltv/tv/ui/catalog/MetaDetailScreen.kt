package com.carteltv.tv.ui.catalog

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.MetaCast
import com.carteltv.tv.data.discovery.MetaDetails
import com.carteltv.tv.data.discovery.MetaEpisode
import com.carteltv.tv.data.discovery.MetaRepository
import com.carteltv.tv.data.discovery.MetaSummary
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.trakt.TraktAuth
import com.carteltv.tv.nav.MetaResume
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.DeckCard
import com.carteltv.tv.ui.components.DeckRail
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.DeckStage
import com.carteltv.tv.ui.components.PageError
import com.carteltv.tv.ui.components.PageLoading
import com.carteltv.tv.ui.components.StagedScreen
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.nav.ShellTop
import com.carteltv.tv.ui.settings.StreamPickerHost
import kotlinx.coroutines.launch
import java.util.Locale

/** The title page for add-on and TMDB refs, on the shared deck stage. */
@Composable
fun MetaDetailScreen(
    type: String,
    id: String,
    title: String,
    poster: String?,
    resume: MetaResume? = null,
) {
    val context = LocalContext.current
    val refId = remember(id) { MetaRepository.refOf(id) }
    val scope = rememberCoroutineScope()
    var details by remember(refId) { mutableStateOf<MetaDetails?>(null) }
    var failed by remember(refId) { mutableStateOf(false) }
    var saved by remember(refId) { mutableStateOf(AppPreferences.inLibrary(refId)) }
    var watchedTick by remember(refId) { mutableIntStateOf(0) }
    var season by rememberSaveable(refId) { mutableIntStateOf(1) }
    var episodes by remember(refId, season) { mutableStateOf<List<MetaEpisode>?>(null) }
    var parts by remember(refId) { mutableStateOf<List<MetaSummary>>(emptyList()) }
    var detailRetryTick by remember(refId) { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    // Watched marks come from the Trakt cache; refresh them when the account comes back to the page.
    DisposableEffect(owner) {
        val observer =
            LifecycleEventObserver { _, e ->
                if (e == Lifecycle.Event.ON_RESUME) watchedTick++
            }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    // Season and episode the picker opens on; the page's own season by default.
    var picker by remember { mutableStateOf<Pair<Int, Int?>?>(null) }
    // A resume from history opens the picker once, on the saved episode, as soon as the page has loaded.
    var resumeShown by rememberSaveable(refId) { mutableStateOf(resume == null) }

    LaunchedEffect(refId, detailRetryTick) {
        failed = false
        // A lookup that finds nothing is a failure too: it must not read as still loading.
        val loaded = suspendRunCatching { MetaRepository.load(type, id, title, poster) }.getOrNull()
        details = loaded
        failed = loaded == null
        if (loaded != null) {
            // A show whose numbering does not include the held season opens on its first real one.
            if (loaded.seasons.isNotEmpty() && loaded.seasons.none { it.number == season }) {
                season = loaded.seasons.firstOrNull { it.number > 0 }?.number ?: loaded.seasons.first().number
            }
            if (!resumeShown) {
                resumeShown = true
                resume?.season?.let { season = it }
                picker = season to resume?.episode
            }
        }
    }
    LaunchedEffect(details) {
        val c = details?.collection ?: return@LaunchedEffect
        parts = suspendRunCatching { MetaRepository.collectionParts(c.id) }.getOrDefault(emptyList())
    }
    LaunchedEffect(details, season) {
        val shown = details ?: return@LaunchedEffect
        if (!shown.isSeries) return@LaunchedEffect
        episodes = suspendRunCatching { MetaRepository.season(shown, season) }.getOrDefault(emptyList())
    }

    val entry = remember { FocusRequester() }
    val shown = details

    ScreenPage(bleedTop = true, bleedStart = true) {
        StagedScreen {
            when {
                shown == null && !failed -> {
                    PageLoading()
                }

                shown == null -> {
                    PageError(
                        stringResource(R.string.detail_title_failed),
                        modifier = Modifier.fillMaxSize().padding(top = ShellTop),
                        retryLabel = stringResource(R.string.catalog_retry),
                        onRetry = { detailRetryTick++ },
                    )
                }

                else -> {
                    val seasonNames =
                        shown.seasons.map { s -> s.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.detail_season, s.number) }
                    val seasonName =
                        seasonNames.getOrNull(shown.seasons.indexOfFirst { it.number == season })
                            ?: stringResource(R.string.detail_season, season)
                    val pickSeason = stringResource(R.string.detail_pick_season)
                    val play = LeadAction(stringResource(R.string.catalog_play)) { picker = season to nextEpisode(shown, episodes)?.episode }
                    val trailer =
                        shown.trailerKey?.takeIf { it.isNotBlank() }?.let { key ->
                            LeadAction(stringResource(R.string.detail_trailer)) {
                                com.carteltv.tv.ui.youtube.YouTubeDeepLink.post(
                                    com.carteltv.tv.ui.youtube.YouTubeDeepLink
                                        .Request(key, shown.name),
                                )
                                if (Nav.current != Route.YouTube) Nav.push(Route.YouTube)
                            }
                        }
                    val save =
                        LeadAction(stringResource(if (saved) R.string.detail_saved else R.string.detail_save)) {
                            saved = AppPreferences.toggleLibrary(libraryEntry(refId, shown))
                        }
                    val seasons =
                        if (shown.isSeries && shown.seasons.size > 1) {
                            LeadAction(seasonName) {
                                TvDialogs.menu(pickSeason, seasonNames) { i -> season = shown.seasons[i].number }
                            }
                        } else {
                            null
                        }
                    val movieWatched = remember(watchedTick, shown.name) { !shown.isSeries && TraktAuth.isMovieWatched(shown.name) }
                    val watchedLabel =
                        stringResource(
                            when {
                                movieWatched -> R.string.detail_watched_check
                                shown.isSeries -> R.string.detail_mark_next_watched
                                else -> R.string.detail_mark_watched
                            },
                        )
                    // Marking watched writes to Trakt, so it is offered only with an account connected.
                    val watched =
                        if (TraktAuth.client != null) {
                            LeadAction(watchedLabel) {
                                scope.launch {
                                    markWatched(shown, episodes.orEmpty())
                                    watchedTick++
                                }
                            }
                        } else {
                            null
                        }

                    val starringNames = shown.cast.take(3).joinToString(", ") { it.name }
                    val starring = if (starringNames.isEmpty()) null else stringResource(R.string.detail_starring, starringNames)
                    val directors = shown.directors.take(2).joinToString(", ")
                    val directedBy = if (directors.isEmpty()) null else stringResource(R.string.detail_directed_by, directors)
                    val seasonCount =
                        if (shown.isSeries && shown.seasons.isNotEmpty()) {
                            pluralStringResource(R.plurals.detail_seasons, shown.seasons.size, shown.seasons.size)
                        } else {
                            null
                        }
                    val note =
                        when {
                            shown.playableId.isNullOrBlank() -> stringResource(R.string.detail_no_imdb)
                            shown.isSeries && episodes == null -> stringResource(R.string.addon_loading_episodes)
                            shown.isSeries && episodes?.isEmpty() == true -> stringResource(R.string.detail_no_episodes)
                            else -> null
                        }

                    val lead =
                        titleLead(
                            backdrop = shown.backdrop?.takeIf { it.isNotBlank() } ?: shown.poster,
                            eyebrow = stringResource(if (shown.isSeries) R.string.detail_series_kind else R.string.detail_movie_kind),
                            title = shown.name,
                            facts =
                                listOf(
                                    shown.originalName?.takeIf { it != shown.name },
                                    shown.yearLabel,
                                    seasonCount ?: shown.runtimeLabel,
                                    shown.rating?.let { "★ ${"%.1f".format(Locale.US, it)}" },
                                    shown.certification,
                                    shown.genres.take(3).joinToString(", "),
                                ),
                            synopsis = shown.overview.orEmpty(),
                            credits = listOfNotNull(starring, directedBy).joinToString("  ·  "),
                            note = note,
                            actions = listOfNotNull(play, trailer, save, seasons, watched),
                        )

                    val collectionTitle = shown.collection?.name ?: stringResource(R.string.detail_collection)
                    val moreTitle = stringResource(R.string.detail_more_like_this)
                    val castTitle = stringResource(R.string.detail_cast_title)
                    val episodeCards =
                        remember(shown, episodes, watchedTick) {
                            episodes.orEmpty().map { e -> episodeCard(context, shown, e) { picker = e.season to e.episode } }
                        }
                    val rails =
                        listOf(
                            DeckRail("episodes", seasonName, DeckShape.WIDE, episodeCards.distinctBy { it.key }),
                            DeckRail("collection", collectionTitle, DeckShape.POSTER, parts.distinctBy { it.refId }.map(::titleCard)),
                            DeckRail("more", moreTitle, DeckShape.POSTER, shown.recommendations.distinctBy { it.refId }.map(::titleCard)),
                            DeckRail("cast", castTitle, DeckShape.TILE, shown.cast.distinctBy { it.name }.take(24).map(::castCard)),
                        )
                    DeckStage(rails, "meta:$refId", entry, lead = lead)
                }
            }
        }
    }

    val target = details
    val at = picker
    if (target != null && at != null) {
        StreamPickerHost(
            met = target.toMetum(),
            onDismiss = { picker = null },
            initialSeason = at.first,
            initialEpisode = at.second,
        )
    }
}

private fun libraryEntry(
    refId: String,
    details: MetaDetails,
) = AppPreferences.LibraryEntry(
    id = refId,
    type = details.type,
    name = details.name,
    poster = details.poster.orEmpty(),
    backdrop = details.backdrop.orEmpty(),
    year = details.year.orEmpty(),
    rating = details.rating?.let { "%.1f".format(Locale.US, it) }.orEmpty(),
)

/** The episode Play starts on: the first one not marked watched. */
private fun nextEpisode(
    details: MetaDetails,
    episodes: List<MetaEpisode>?,
): MetaEpisode? =
    episodes?.firstOrNull { !TraktAuth.isEpisodeWatched(details.name, it.season, it.episode) }
        ?: episodes?.firstOrNull()

private fun episodeCard(
    context: android.content.Context,
    details: MetaDetails,
    e: MetaEpisode,
    onPlay: () -> Unit,
): DeckCard {
    val ref = details.playableId?.let { "series:$it/${e.season}:${e.episode}" }
    val resume = ref?.let { r -> AppPreferences.recentEntries().firstOrNull { it.ref == r } }
    return DeckCard(
        key = e.id,
        title = e.name?.takeIf { it.isNotBlank() } ?: context.getString(R.string.detail_episode, e.episode),
        onClick = onPlay,
        subtitle = e.runtimeMinutes?.let { context.getString(R.string.detail_minutes, it) },
        art = e.still ?: details.poster,
        progress = resume?.takeIf { it.durationMs > 0 }?.let { it.positionMs.toFloat() / it.durationMs } ?: 0f,
        badge =
            if (TraktAuth.isEpisodeWatched(details.name, e.season, e.episode)) {
                context.getString(R.string.detail_watched)
            } else {
                "S${e.season}E${e.episode}"
            },
        primaryLabel = context.getString(R.string.catalog_play),
    )
}

private fun titleCard(summary: MetaSummary) =
    DeckCard(
        key = summary.refId,
        title = summary.name,
        onClick = {
            Nav.push(Route.Meta(summary.type, summary.refId.removePrefix("stremio:"), summary.name, summary.poster))
        },
        subtitle = summary.year,
        art = summary.poster,
        primaryLabel = "",
    )

/** A cast member is information only. A portrait is cropped high so the face stays in a landscape tile. */
private fun castCard(person: MetaCast) =
    DeckCard(
        key = person.name,
        title = person.name,
        onClick = {},
        subtitle = person.character,
        primaryLabel = "",
        face = { CardArtwork(person.photo, person.name, Modifier.fillMaxSize(), alignment = BiasAlignment(0f, -0.6f)) },
    )

/** Marks the title, or the next unwatched episode of a show, watched on Trakt. */
private suspend fun markWatched(
    details: MetaDetails,
    episodes: List<MetaEpisode>,
) {
    if (!details.isSeries) {
        TraktAuth.scrobbleMovie(details.name, details.year?.toIntOrNull())
        return
    }
    val next =
        episodes.firstOrNull { !TraktAuth.isEpisodeWatched(details.name, it.season, it.episode) }
            ?: episodes.lastOrNull() ?: return
    TraktAuth.scrobbleEpisode(details.name, next.season, next.episode)
}
