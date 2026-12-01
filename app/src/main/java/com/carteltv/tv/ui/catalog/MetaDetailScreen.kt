package com.carteltv.tv.ui.catalog

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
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
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.MetaCast
import com.carteltv.tv.data.discovery.MetaDetails
import com.carteltv.tv.data.discovery.MetaEpisode
import com.carteltv.tv.data.discovery.MetaRepository
import com.carteltv.tv.data.discovery.MetaSummary
import com.carteltv.tv.data.network.HttpFailure
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.LibraryPreferences
import com.carteltv.tv.data.preferences.WatchHistoryPreferences
import com.carteltv.tv.data.stremio.AddonLibrary
import com.carteltv.tv.data.trakt.TraktAuth
import com.carteltv.tv.nav.AppSection
import com.carteltv.tv.nav.MetaResume
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.nav.SectionNav
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.DeckCard
import com.carteltv.tv.ui.components.DeckRail
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.PageError
import com.carteltv.tv.ui.components.PageLoading
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.nav.ShellTop
import com.carteltv.tv.ui.settings.StreamPickerHost
import kotlinx.coroutines.launch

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
    // TMDB answered 401/403: a key is stored but rejected, and Retry can never clear that.
    var keyRejected by remember(refId) { mutableStateOf(false) }
    // A tmdb: ref has no source but TMDB, so a blank key leaves the page nothing to load and no retry to offer.
    var keyMissing by remember(refId) { mutableStateOf(false) }
    var saved by remember(refId) { mutableStateOf(AppPreferences.library.has(refId)) }
    var watchedTick by remember(refId) { mutableIntStateOf(0) }
    var season by rememberSaveable(refId) { mutableIntStateOf(1) }
    // Null while the season loads; a failed request keeps its failure so it never reads as a season with no episodes.
    var episodes by remember(refId, season) { mutableStateOf<Result<List<MetaEpisode>>?>(null) }
    var episodesRetryTick by remember(refId) { mutableIntStateOf(0) }
    // The season's own TMDB answer was a rejected key, so the list can never load until the key is replaced.
    var episodesRejected by remember(refId, season) { mutableStateOf(false) }
    var parts by remember(refId) { mutableStateOf<List<MetaSummary>>(emptyList()) }
    var detailRetryTick by remember(refId) { mutableIntStateOf(0) }
    // Trakt's watched cache and the player's resume points both change while the page is away; re-read them on return.
    val resumed = rememberResumeTick()
    // Season and episode the picker opens on; the page's own season by default.
    var picker by remember { mutableStateOf<Pair<Int, Int?>?>(null) }
    // A resume from history opens the picker once, on the saved episode, as soon as the page has loaded.
    var resumeShown by rememberSaveable(refId) { mutableStateOf(resume == null) }

    LaunchedEffect(refId, detailRetryTick) {
        failed = false
        keyRejected = false
        keyMissing = false
        // A lookup that finds nothing is a failure too: it must not read as still loading.
        val read = suspendRunCatching { MetaRepository.load(type, id, title, poster) }
        val loaded = read.getOrNull()
        details = loaded
        failed = loaded == null
        if (failed) {
            // Only a tmdb: ref blames TMDB: an add-on's own 401 must not be answered with the key setting.
            val tmdbOnly = refId.startsWith(MetaRepository.TMDB_PREFIX)
            keyRejected = tmdbOnly && read.exceptionOrNull().isKeyRejected()
            keyMissing = tmdbOnly && !keyRejected && AppPreferences.debrid.tmdbKey.isBlank()
        }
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
    LaunchedEffect(details, season, episodesRetryTick) {
        val shown = details ?: return@LaunchedEffect
        if (!shown.isSeries) return@LaunchedEffect
        episodes = null
        episodesRejected = false
        val read = suspendRunCatching { MetaRepository.season(shown, season) }
        episodes = read
        episodesRejected = read.exceptionOrNull().isKeyRejected()
    }

    val entry = remember { FocusRequester() }
    val shown = details

    ScreenPage(bleedTop = true, bleedStart = true) {
        when {
            shown == null && !failed -> {
                PageLoading()
            }

            // No key at all: the page's only source is TMDB, so the fix is a setting, not a retry.
            shown == null && keyMissing -> {
                EmptyState(
                    stringResource(R.string.detail_need_key),
                    modifier = Modifier.fillMaxSize().padding(top = ShellTop),
                    hint = stringResource(R.string.detail_need_key_hint),
                    actionLabel = stringResource(R.string.catalog_open_settings),
                    onAction = { SectionNav.go(AppSection.SETUP) },
                )
            }

            // A key TMDB rejects cannot be retried away, so the page points at the setting that fixes it.
            shown == null && keyRejected -> {
                EmptyState(
                    stringResource(R.string.detail_key_rejected),
                    modifier = Modifier.fillMaxSize().padding(top = ShellTop),
                    hint = stringResource(R.string.detail_key_rejected_hint),
                    actionLabel = stringResource(R.string.catalog_open_settings),
                    onAction = { SectionNav.go(AppSection.SETUP) },
                )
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
                val seasonLoad = episodes
                val listed = seasonLoad?.getOrNull().orEmpty()
                val play = LeadAction(stringResource(R.string.catalog_play)) { picker = season to nextEpisode(shown, listed)?.episode }
                val trailer =
                    shown.trailerKey?.takeIf { it.isNotBlank() }?.let { key ->
                        LeadAction(stringResource(R.string.detail_trailer)) { openTrailer(key, shown.name) }
                    }
                val save =
                    LeadAction(stringResource(if (saved) R.string.detail_saved else R.string.detail_save)) {
                        saved = AppPreferences.library.toggle(libraryEntry(refId, shown))
                        shown.playableId?.takeIf { it.startsWith("tt") || refId.startsWith("stremio:") }?.let { pid ->
                            AddonLibrary.libraryEvent(shown.type, pid, if (saved) "libraryAdd" else "libraryRemove")
                        }
                    }
                val seasons =
                    if (shown.isSeries && shown.seasons.size > 1) {
                        LeadAction(seasonName) {
                            TvDialogs.menu(pickSeason, seasonNames) { i -> season = shown.seasons[i].number }
                        }
                    } else {
                        null
                    }
                val movieWatched = remember(resumed, watchedTick, shown.name) { !shown.isSeries && TraktAuth.isMovieWatched(shown.name) }
                val watchedLabel =
                    stringResource(
                        when {
                            movieWatched -> R.string.detail_watched
                            shown.isSeries -> R.string.detail_mark_next_watched
                            else -> R.string.detail_mark_watched
                        },
                    )
                val markFailed = stringResource(R.string.detail_mark_failed)
                // Marking watched writes to Trakt, so it is offered only with an account connected.
                val watched =
                    if (TraktAuth.client != null) {
                        LeadAction(watchedLabel) {
                            scope.launch {
                                suspendRunCatching { markWatched(shown, listed) }
                                    .onSuccess { watchedTick++ }
                                    .onFailure { TransientStatus.show(markFailed) }
                            }
                        }
                    } else {
                        null
                    }

                val seasonCount =
                    if (shown.isSeries && shown.seasons.isNotEmpty()) {
                        pluralStringResource(R.plurals.detail_seasons, shown.seasons.size, shown.seasons.size)
                    } else {
                        null
                    }
                val episodesFailed = shown.isSeries && seasonLoad?.isFailure == true
                val note =
                    when {
                        shown.playableId.isNullOrBlank() -> stringResource(R.string.detail_no_imdb)
                        !shown.isSeries -> null
                        seasonLoad == null -> stringResource(R.string.addon_loading_episodes)
                        episodesRejected -> stringResource(R.string.detail_episodes_key_rejected)
                        episodesFailed -> stringResource(R.string.detail_episodes_failed)
                        listed.isEmpty() -> stringResource(R.string.detail_no_episodes)
                        else -> null
                    }
                // Retry leaves the page while the season loads again, so focus moves to Play before it goes.
                val retry =
                    when {
                        episodesRejected ->
                            LeadAction(stringResource(R.string.catalog_open_settings)) {
                                SectionNav.go(AppSection.SETUP)
                            }

                        episodesFailed ->
                            LeadAction(stringResource(R.string.catalog_retry)) {
                                entry.tryFocus()
                                episodesRetryTick++
                            }

                        else -> null
                    }

                val head =
                    titleHead(
                        backdrop = shown.backdrop?.takeIf { it.isNotBlank() } ?: shown.poster,
                        poster = shown.poster,
                        title = shown.name,
                        facts =
                            listOf(
                                shown.originalName?.takeIf { it != shown.name },
                                shown.yearLabel,
                                seasonCount ?: shown.runtimeLabel,
                                shown.rating?.label,
                                shown.genres
                                    .take(3)
                                    .joinToString(", ")
                                    .takeIf { it.isNotBlank() && !AppPreferences.general.hideGenres },
                            ),
                        tags = listOf(shown.certification),
                        synopsis = shown.overview.orEmpty(),
                        credits =
                            creditLine(
                                director = shown.directors.take(2).joinToString(", "),
                                cast = shown.cast.take(3).joinToString(", ") { it.name },
                            ),
                        note = note,
                        actions = listOfNotNull(play, trailer, save, seasons, watched, retry),
                    )

                val collectionTitle = shown.collection?.name ?: stringResource(R.string.detail_collection)
                val moreTitle = stringResource(R.string.detail_more_like_this)
                val castTitle = stringResource(R.string.detail_cast_title)
                val episodeCards =
                    remember(shown, seasonLoad, resumed, watchedTick) {
                        val history = AppPreferences.watchHistory.recentEntries().associateBy { it.ref }
                        listed.map { e -> episodeCard(context, shown, e, history) { picker = e.season to e.episode } }
                    }
                val rails =
                    listOf(
                        DeckRail("episodes", seasonName, DeckShape.WIDE, episodeCards.distinctBy { it.key }),
                        DeckRail("collection", collectionTitle, DeckShape.POSTER, parts.distinctBy { it.refId }.map(::titleCard)),
                        DeckRail("more", moreTitle, DeckShape.POSTER, shown.recommendations.distinctBy { it.refId }.map(::titleCard)),
                        DeckRail(
                            "cast",
                            castTitle,
                            DeckShape.TILE,
                            shown.cast
                                .filter { !it.photo.isNullOrBlank() }
                                .distinctBy { it.name }
                                .map(::castCard),
                        ),
                    )
                HorizonStage(head, rails, "meta:$refId", entry)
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
) = LibraryPreferences.Entry(
    id = refId,
    type = details.type,
    name = details.name,
    poster = details.poster.orEmpty(),
    backdrop = details.backdrop.orEmpty(),
    year = details.year.orEmpty(),
    rating = details.rating?.figure.orEmpty(),
)

/** The episode Play starts on: the first one not marked watched. */
private fun nextEpisode(
    details: MetaDetails,
    episodes: List<MetaEpisode>,
): MetaEpisode? =
    episodes.firstOrNull { !TraktAuth.isEpisodeWatched(details.name, it.season, it.episode) }
        ?: episodes.firstOrNull()

private fun episodeCard(
    context: Context,
    details: MetaDetails,
    e: MetaEpisode,
    history: Map<String, WatchHistoryPreferences.RecentEntry>,
    onPlay: () -> Unit,
): DeckCard {
    val resume = details.playableId?.let { history["series:$it/${e.season}:${e.episode}"] }
    return DeckCard(
        key = e.id,
        title = e.name?.takeIf { it.isNotBlank() } ?: context.getString(R.string.detail_episode, e.episode),
        onClick = onPlay,
        subtitle =
            e.runtimeMinutes?.let { context.getString(R.string.detail_episode_line, e.episode, it) }
                ?: context.getString(R.string.detail_episode_number, e.episode),
        art = e.still ?: details.poster,
        progress = resume?.takeIf { it.durationMs > 0 }?.let { it.positionMs.toFloat() / it.durationMs } ?: 0f,
        badge =
            if (TraktAuth.isEpisodeWatched(details.name, e.season, e.episode)) {
                context.getString(R.string.detail_watched)
            } else {
                null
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

/**
 * A cast member is information only, so the rail shows the people it has a portrait for: a nameless tile adds nothing
 * the credit line does not already say. The portrait is cropped high so the face stays in a landscape tile.
 */
private fun castCard(person: MetaCast) =
    DeckCard(
        key = person.name,
        title = person.name,
        onClick = {},
        // A portrait is information, not a destination: the deck can browse the rail, Select does nothing.
        actionable = false,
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

/** TMDB answered 401/403 for this lookup: a key is stored but rejected, which no retry can clear. */
private fun Throwable?.isKeyRejected(): Boolean = this is HttpFailure && (code == 401 || code == 403)
