package com.carteltv.tv.ui.catalog

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.Classifications
import com.carteltv.tv.data.discovery.Rating
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.LibraryPreferences
import com.carteltv.tv.data.preferences.WatchHistoryPreferences
import com.carteltv.tv.data.trakt.TraktAuth
import com.carteltv.tv.data.watch.MediaTitle
import com.carteltv.tv.data.watch.WatchNextPublisher
import com.carteltv.tv.data.xtream.ProviderCatalogCache
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.SeriesCatalogCache
import com.carteltv.tv.data.xtream.VodCatalogCache
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.ui.components.DeckCard
import com.carteltv.tv.ui.components.DeckRail
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.nav.ScreenPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The provider movie page, on the shared deck stage. */
@Composable
fun MovieDetailScreen(
    streamId: Long,
    title: String,
    ext: String?,
    icon: String?,
    rating: String?,
) {
    val client = ProviderSession.current
    var info by remember(streamId) { mutableStateOf<XtreamClient.VodInfo?>(null) }
    // Null while the description loads, then whether its request failed: a failure must not read as still loading.
    var infoFailed by remember(streamId) { mutableStateOf<Boolean?>(null) }
    var infoRetryTick by remember(streamId) { mutableIntStateOf(0) }
    val ref = "movie:$streamId"
    var saved by remember(ref) { mutableStateOf(AppPreferences.library.has(ref)) }
    var cert by remember(title) { mutableStateOf<Classifications.Rating?>(null) }
    LaunchedEffect(title, info?.releasedate) {
        cert = Classifications.forTitle("movie", title, info?.releasedate?.take(4))
    }
    LaunchedEffect(streamId, infoRetryTick) {
        infoFailed = null
        val result = suspendRunCatching { client?.vodInfo(streamId) }
        info = result.getOrNull()
        infoFailed = result.isFailure
    }
    // Read again on the way back from the player, so the page offers what the viewer left.
    val resumes = rememberResumeTick()
    val played = remember(ref, resumes) { AppPreferences.watchHistory.recentEntries().firstOrNull { it.ref == ref } }
    val finished = playedThrough(played)
    val resumable = remember(ref, resumes) { AppPreferences.playback.titleResumeMs(ref) > 0 } && !finished
    val more =
        rememberMoreFrom(
            VodCatalogCache,
            client,
            streamId,
            shown = { it.streamId == streamId },
            categoryOf = { it.categoryId },
            ::movieSortKey,
        )

    val play = {
        client?.let { c ->
            // A page opened from the library has no listing row, so the file type comes from the title's own details.
            val url = c.movieUrl(streamId, ext ?: info?.containerExtension)
            AppPreferences.watchHistory.addRecent(ref, title, url, info?.backdrop ?: icon.orEmpty())
            Nav.push(Route.Player(url, title, ref))
        }
    }
    // The player resumes from the place it kept, finished or not: playing from the top drops that place first.
    val fromStart = {
        AppPreferences.playback.setTitleResumeMs(ref, 0)
        play()
    }
    val playActions =
        if (client == null) {
            emptyList()
        } else if (resumable) {
            listOf(
                LeadAction(stringResource(R.string.catalog_resume)) { play() },
                LeadAction(stringResource(R.string.detail_start_over)) { fromStart() },
            )
        } else {
            listOf(LeadAction(stringResource(R.string.catalog_play)) { fromStart() })
        }
    val trailer =
        info?.trailerKey?.let { key -> LeadAction(stringResource(R.string.detail_trailer)) { openTrailer(key, title) } }
    // The route carries the provider's raw name for matching and history; the page and the library show it cleaned.
    val shownTitle = remember(title) { MediaTitle.parse(title).name }
    val save =
        LeadAction(stringResource(if (saved) R.string.detail_saved else R.string.detail_save)) {
            saved =
                AppPreferences.library.toggle(
                    LibraryPreferences.Entry(
                        id = ref,
                        type = "movie",
                        name = shownTitle,
                        poster = icon.orEmpty(),
                        year = info?.releasedate?.take(4).orEmpty(),
                        rating = Rating.parse(rating)?.figure.orEmpty(),
                    ),
                )
        }
    val entry = remember { FocusRequester() }
    // Retry leaves the page while it loads again, so focus moves to the first button before it goes.
    val retry =
        if (infoFailed == true) {
            LeadAction(stringResource(R.string.catalog_retry)) {
                entry.tryFocus()
                infoRetryTick++
            }
        } else {
            null
        }
    val watched = if (finished || TraktAuth.isMovieWatched(title)) stringResource(R.string.detail_watched) else null
    val moreTitle = more?.let { stringResource(R.string.detail_more_from, it.genre) }
    val infoLabel = stringResource(R.string.catalog_more_info)

    TitleStage(
        zone = ref,
        entry = entry,
        head =
            titleHead(
                backdrop = info?.backdrop ?: icon,
                poster = icon,
                title = shownTitle,
                facts =
                    listOf(
                        info?.releasedate?.take(4),
                        info?.runtimeMinutes?.let { stringResource(R.string.detail_minutes, it) },
                        Rating.parse(rating)?.label,
                        info?.genre?.takeIf { !AppPreferences.general.hideGenres },
                        watched,
                    ),
                tags =
                    listOf(
                        cert?.code,
                        pictureTag(info?.video)?.let { stringResource(it) },
                        surroundChannels(info?.audio)?.let { stringResource(R.string.detail_audio_surround, it - 1) },
                    ),
                synopsis =
                    info?.plot ?: when {
                        client == null -> stringResource(R.string.state_off_air)
                        infoFailed == null -> stringResource(R.string.detail_loading_description)
                        infoFailed == true -> stringResource(R.string.detail_description_failed)
                        else -> ""
                    },
                credits = creditLine(info?.director, info?.cast),
                actions = playActions + listOfNotNull(trailer, save, retry),
            ),
        rails =
            listOfNotNull(
                more?.let { found ->
                    DeckRail(
                        "more",
                        moreTitle.orEmpty(),
                        DeckShape.POSTER,
                        found.titles.distinctBy { it.streamId }.map { m ->
                            DeckCard(
                                key = "more:${m.streamId}",
                                title = m.title.name,
                                onClick = { Nav.push(Route.Movie(m.streamId, m.name, m.ext, m.icon, m.rating)) },
                                art = m.icon,
                                primaryLabel = infoLabel,
                            )
                        },
                    )
                },
            ),
    )
}

/** The provider series page: the same head, with the chosen season's episodes as its rail. */
@Composable
fun SeriesDetailScreen(
    seriesId: Long,
    name: String,
    cover: String?,
    plot: String?,
) {
    val resources = LocalResources.current
    val client = ProviderSession.current
    var details by remember(seriesId) { mutableStateOf<XtreamClient.SeriesDetails?>(null) }
    // Null while the page's data loads, then whether its request failed: a failure must not read as a series with no seasons.
    var detailsFailed by remember(seriesId) { mutableStateOf<Boolean?>(null) }
    var detailsRetryTick by remember(seriesId) { mutableIntStateOf(0) }
    var season by rememberSaveable(seriesId) { mutableIntStateOf(1) }
    val ref = "series:$seriesId"
    var saved by remember(ref) { mutableStateOf(AppPreferences.library.has(ref)) }
    // The route carries the provider's raw name for matching and history; the page and the library show it cleaned.
    val shownName = remember(name) { MediaTitle.parse(name).name }
    var cert by remember(name) { mutableStateOf<Classifications.Rating?>(null) }
    LaunchedEffect(name) { cert = Classifications.forTitle("tv", name) }

    LaunchedEffect(seriesId, detailsRetryTick) {
        detailsFailed = null
        val result = suspendRunCatching { client?.seriesDetails(seriesId) }
        details = result.getOrNull()
        detailsFailed = result.isFailure
        val seasons = details?.seasons.orEmpty()
        if (seasons.isNotEmpty() && season !in seasons) season = seasons.keys.min()
    }

    val info = details?.info
    val seasons = details?.seasons.orEmpty()
    val episodes = seasons[season].orEmpty()
    val resumes = rememberResumeTick()
    // Every episode this viewer played, by its own ref, read again on the way back from the player.
    val history =
        remember(ref, resumes) {
            AppPreferences.watchHistory
                .recentEntries()
                .filter { it.ref.startsWith("$ref/") }
                .associateBy { it.ref }
        }
    val upNext = remember(seasons, history) { upNext(ref, seasons, history) }
    // Played through here or marked on Trakt: the badge and the first-unwatched pick ask the same question.
    val watched: (Int, XtreamClient.Episode) -> Boolean = { inSeason, ep ->
        playedThrough(history[episodeRef(ref, ep)]) || TraktAuth.isEpisodeWatched(name, inSeason, ep.episodeNum)
    }
    val more =
        rememberMoreFrom(
            SeriesCatalogCache,
            client,
            seriesId,
            shown = { it.seriesId == seriesId },
            categoryOf = { it.categoryId },
            ::seriesSortKey,
        )

    val playEpisode: (Int, XtreamClient.Episode) -> Unit = { inSeason, ep ->
        client?.let { c ->
            val url = c.episodeUrl(ep.id, ep.ext)
            // One ref and one title for the history and the player: the player's progress lands on this same entry.
            val episodeTitle = "$name S$inSeason E${ep.episodeNum}"
            AppPreferences.watchHistory.addRecent(episodeRef(ref, ep), episodeTitle, url, ep.art ?: info?.backdrop ?: cover.orEmpty())
            Nav.push(Route.Player(url, episodeTitle, episodeRef(ref, ep)))
        }
    }

    val play =
        upNext?.let { pick ->
            val label =
                if (pick.resume) {
                    stringResource(R.string.detail_resume_episode, pick.season, pick.episode.episodeNum)
                } else {
                    stringResource(R.string.detail_play_episode, pick.season, pick.episode.episodeNum)
                }
            LeadAction(label) { playEpisode(pick.season, pick.episode) }
        } ?: episodes.takeIf { it.isNotEmpty() }?.let { list ->
            LeadAction(stringResource(R.string.catalog_play)) {
                playEpisode(season, list.firstOrNull { !watched(season, it) } ?: list.first())
            }
        }
    val trailer =
        info?.trailerKey?.let { key -> LeadAction(stringResource(R.string.detail_trailer)) { openTrailer(key, name) } }
    val entry = remember { FocusRequester() }
    val retry =
        if (detailsFailed == true) {
            LeadAction(stringResource(R.string.catalog_retry)) {
                entry.tryFocus()
                detailsRetryTick++
            }
        } else {
            null
        }
    val save =
        LeadAction(stringResource(if (saved) R.string.detail_saved else R.string.detail_save)) {
            saved =
                AppPreferences.library.toggle(
                    LibraryPreferences.Entry(id = ref, type = "series", name = shownName, poster = cover.orEmpty()),
                )
        }
    val seasonNumbers = seasons.keys.sorted()
    val seasonNames = seasonNumbers.map { stringResource(R.string.detail_season, it) }
    val seasonName = stringResource(R.string.detail_season, season)
    val pickSeason = stringResource(R.string.detail_pick_season)
    val chooseSeason =
        if (seasonNumbers.size > 1) {
            LeadAction(seasonName) { TvDialogs.menu(pickSeason, seasonNames) { i -> season = seasonNumbers[i] } }
        } else {
            null
        }
    val moreTitle = more?.let { stringResource(R.string.detail_more_from, it.genre) }
    val infoLabel = stringResource(R.string.catalog_more_info)

    TitleStage(
        zone = ref,
        entry = entry,
        head =
            titleHead(
                backdrop = info?.backdrop ?: cover,
                poster = cover,
                title = shownName,
                facts =
                    listOf(
                        info?.releaseDate?.take(4),
                        if (seasons.isNotEmpty()) {
                            pluralStringResource(
                                R.plurals.detail_series_seasons,
                                seasons.size,
                                seasons.size,
                            )
                        } else {
                            null
                        },
                        info
                            ?.episodeRunTime
                            ?.trim()
                            ?.toIntOrNull()
                            ?.takeIf { it > 0 }
                            ?.let { stringResource(R.string.detail_minutes, it) },
                        Rating.parse(info?.rating)?.label,
                        info?.genre?.takeIf { !AppPreferences.general.hideGenres },
                    ),
                tags = listOf(cert?.code),
                synopsis = info?.plot?.takeIf { it.isNotBlank() } ?: plot.orEmpty(),
                credits = creditLine(info?.director, info?.cast),
                // A list that failed to load says so; only a request still in flight reads as loading.
                note =
                    when {
                        client == null -> stringResource(R.string.state_off_air)
                        detailsFailed == null -> stringResource(R.string.addon_loading_episodes)
                        detailsFailed == true -> stringResource(R.string.detail_episodes_failed)
                        seasons.isEmpty() -> stringResource(R.string.detail_no_episodes)
                        else -> null
                    },
                actions = listOfNotNull(play, trailer, retry, save, chooseSeason),
            ),
        rails =
            listOfNotNull(
                DeckRail(
                    "episodes",
                    seasonName,
                    DeckShape.WIDE,
                    episodes.sortedBy { it.episodeNum }.distinctBy { it.id }.map { ep ->
                        val played = history[episodeRef(ref, ep)]
                        DeckCard(
                            key = ep.id,
                            title = ep.title,
                            onClick = { playEpisode(season, ep) },
                            subtitle =
                                ep.info?.runtimeMinutes?.let { resources.getString(R.string.detail_episode_line, ep.episodeNum, it) }
                                    ?: resources.getString(R.string.detail_episode_number, ep.episodeNum),
                            // The episode's own still when the panel sends one; the series cover stands in when it doesn't.
                            art = ep.art ?: cover,
                            progress =
                                if (played != null && played.durationMs > 0 && !playedThrough(played)) {
                                    (played.positionMs.toFloat() / played.durationMs).coerceIn(0f, 1f)
                                } else {
                                    0f
                                },
                            badge =
                                if (watched(season, ep)) {
                                    resources.getString(R.string.detail_watched)
                                } else {
                                    null
                                },
                            primaryLabel = resources.getString(R.string.catalog_play),
                        )
                    },
                ),
                more?.let { found ->
                    DeckRail(
                        "more",
                        moreTitle.orEmpty(),
                        DeckShape.POSTER,
                        found.titles.distinctBy { it.seriesId }.map { sv ->
                            DeckCard(
                                key = "more:${sv.seriesId}",
                                title = sv.title.name,
                                onClick = { Nav.push(Route.Series(sv.seriesId, sv.name, sv.cover, sv.plot)) },
                                art = sv.cover ?: sv.backdrop,
                                primaryLabel = infoLabel,
                            )
                        },
                    )
                },
            ),
    )
}

/** Whether the history's [entry] for a title ran to the end, by the threshold the launcher's Watch Next row uses. */
private fun playedThrough(entry: WatchHistoryPreferences.RecentEntry?): Boolean =
    entry != null && WatchNextPublisher.isComplete(entry.positionMs, entry.durationMs)

private fun episodeRef(
    seriesRef: String,
    episode: XtreamClient.Episode,
) = "$seriesRef/${episode.id}"

/** The episode the page offers first, and whether playing it picks up a place the player kept. */
private class EpisodePick(
    val season: Int,
    val episode: XtreamClient.Episode,
    val resume: Boolean,
)

/**
 * Where the viewer left the series: the episode last played if it was left part-way, else the one after it in
 * season order. Null with no history here, or when the last one played was the final episode, played through.
 */
private fun upNext(
    seriesRef: String,
    seasons: Map<Int, List<XtreamClient.Episode>>,
    history: Map<String, WatchHistoryPreferences.RecentEntry>,
): EpisodePick? {
    // The history keeps its newest entry first, and the map keeps that order.
    val last = history.values.firstOrNull() ?: return null
    val order = seasons.toSortedMap().flatMap { (number, list) -> list.sortedBy { it.episodeNum }.map { number to it } }
    val at = order.indexOfFirst { (_, ep) -> episodeRef(seriesRef, ep) == last.ref }
    if (at < 0) return null
    if (!playedThrough(last)) {
        val (number, ep) = order[at]
        return EpisodePick(number, ep, resume = AppPreferences.playback.titleResumeMs(last.ref) > 0)
    }
    return order.getOrNull(at + 1)?.let { (number, ep) -> EpisodePick(number, ep, resume = false) }
}

private const val UHD_WIDTH = 3840
private const val UHD_HEIGHT = 2160
private const val HD_WIDTH = 1280
private const val HD_HEIGHT = 720
private const val SURROUND_CHANNELS = 6

/** The picture class the panel's probe of the file reports: a frame either way wide or tall enough counts. */
@StringRes
private fun pictureTag(video: XtreamClient.VideoFacts?): Int? {
    val width = video?.width?.trim()?.toIntOrNull() ?: 0
    val height = video?.height?.trim()?.toIntOrNull() ?: 0
    return when {
        width >= UHD_WIDTH || height >= UHD_HEIGHT -> R.string.detail_quality_uhd
        width >= HD_WIDTH || height >= HD_HEIGHT -> R.string.detail_quality_hd
        else -> null
    }
}

/** The file's channel count when it carries surround sound (6 is 5.1, 8 is 7.1); null for stereo or no probe. */
private fun surroundChannels(audio: XtreamClient.AudioFacts?): Int? =
    audio
        ?.channels
        ?.trim()
        ?.toIntOrNull()
        ?.takeIf { it >= SURROUND_CHANNELS }

/** The rest of the shown title's provider category, newest first, under the category's name. */
private class MoreFrom<T>(
    val genre: String,
    val titles: List<T>,
)

private const val MORE_FROM_CAP = 30

/**
 * The titles [catalog] files beside the one [shown] picks out. The rail is extra to the page: a catalogue that will
 * not load, or a title it does not list, leaves the page without it rather than with an error.
 */
@Composable
private fun <T> rememberMoreFrom(
    catalog: ProviderCatalogCache<T>,
    client: XtreamClient?,
    titleKey: Any,
    shown: (T) -> Boolean,
    categoryOf: (T) -> String?,
    sortKey: (T) -> CatalogSortKey,
): MoreFrom<T>? =
    produceState<MoreFrom<T>?>(null, catalog, client, titleKey) {
        val c = client ?: return@produceState
        val titles = suspendRunCatching { catalog.all(c) }.getOrNull() ?: return@produceState
        val categories = suspendRunCatching { catalog.categories(c) }.getOrNull() ?: return@produceState
        value =
            withContext(Dispatchers.Default) {
                val category = titles.firstOrNull(shown)?.let(categoryOf) ?: return@withContext null
                val genre = categories.firstOrNull { it.category_id == category }?.let(::genreOf) ?: return@withContext null
                val others = titles.filter { categoryOf(it) == category && !shown(it) }
                sortedForBrowse(others, CatalogSort.NEWEST, sortKey)
                    .take(MORE_FROM_CAP)
                    .takeIf { it.isNotEmpty() }
                    ?.let { MoreFrom(genre, it) }
            }
    }.value

/** A provider title page: the horizon head, then its shelves, on the page's own scroll. */
@Composable
private fun TitleStage(
    zone: String,
    entry: FocusRequester,
    head: TitleHead,
    rails: List<DeckRail> = emptyList(),
) {
    ScreenPage(bleedTop = true, bleedStart = true) {
        HorizonStage(head, rails, zone, entry)
    }
}
