package com.carteltv.tv.ui.search
import android.app.Activity
import androidx.annotation.StringRes
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.apps.LauncherApp
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.EpgIndexDatabase
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.LiveChannels
import com.carteltv.tv.data.xtream.NoticeChannels
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.SeriesCatalogCache
import com.carteltv.tv.data.xtream.VodCatalogCache
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.engine.stability.BackgroundWorkScheduler
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.ui.components.AppFace
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.FilterChip
import com.carteltv.tv.ui.components.FocusMemoryStore
import com.carteltv.tv.ui.components.GridPoster
import com.carteltv.tv.ui.components.PageError
import com.carteltv.tv.ui.components.PageLoading
import com.carteltv.tv.ui.components.PosterTile
import com.carteltv.tv.ui.components.RailFocusLine
import com.carteltv.tv.ui.components.SectionTitle
import com.carteltv.tv.ui.components.SubNavTab
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.TvTextField
import com.carteltv.tv.ui.components.entryFocus
import com.carteltv.tv.ui.components.keyFocusTarget
import com.carteltv.tv.ui.components.railWrapItem
import com.carteltv.tv.ui.components.railWrapToStart
import com.carteltv.tv.ui.components.rememberKeyFocusRegistry
import com.carteltv.tv.ui.components.rememberRailWrapState
import com.carteltv.tv.ui.components.restoreKeyFocus
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.components.scrollEdgeFade
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.live.NameLogo
import com.carteltv.tv.ui.nav.PageChipRow
import com.carteltv.tv.ui.nav.PagePadding
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.nav.ShellChrome
import com.carteltv.tv.ui.theme.*
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.youtube.YouTubeDeepLink
import com.carteltv.tv.voice.SearchPrefill
import com.carteltv.tv.voice.VoiceEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class SearchFilter(
    @param:StringRes val label: Int,
) {
    ALL(R.string.search_all),
    LIVE(R.string.nav_live),
    MOVIES(R.string.nav_on_demand),
    SERIES(R.string.home_row_series),
    APPS(R.string.nav_apps),
}

/** What the page says in place of results. */
private enum class SearchNotice { CATALOG_FAILED, NO_RESULTS, START }

/** Results of filtering the loaded local catalog off the main thread, for the [query] they answer. */
private data class LocalSearchResults(
    val query: String,
    val channels: List<XtreamClient.LiveStream>,
    val programmes: List<EpgIndexDatabase.ProgramHit>,
    val movies: List<XtreamClient.VodStream>,
    val series: List<XtreamClient.Series>,
    val apps: List<LauncherApp>,
    val suggestions: List<String>,
)

/** What the online sources returned for [query]. */
private data class OnlineAnswer(
    val query: String,
    val found: OnlineResults,
)

/** Focus memory zone of the result cards. Each card's key starts with its section's, so one zone covers the page. */
private const val SEARCH_ZONE = "search"

@Composable
fun SearchScreen(apps: List<LauncherApp>) {
    val appCtx = LocalContext.current
    val resources = LocalResources.current
    val provider by ProviderSession.currentFlow.collectAsStateWithLifecycle()
    // Saved with the route, so Back from a title page comes back to the same query and kind.
    val query = rememberTextFieldState()
    // Committed searches, newest first; a pause in typing never lands here.
    var recents by remember { mutableStateOf(recentSearches()) }
    var filter by rememberSaveable { mutableStateOf(SearchFilter.ALL) }
    var channels by remember { mutableStateOf(listOf<XtreamClient.LiveStream>()) }
    var movies by remember { mutableStateOf(listOf<XtreamClient.VodStream>()) }
    var series by remember { mutableStateOf(listOf<XtreamClient.Series>()) }
    var catalogLoaded by remember { mutableStateOf(false) }
    // A catalog request failed, so the TV side of a search is missing because it never loaded. That is said plainly;
    // it must never surface as a query with no results.
    var catalogFailed by remember { mutableStateOf(false) }
    var online by remember { mutableStateOf(OnlineAnswer("", OnlineResults.NONE)) }
    var catalogRetryTick by remember { mutableIntStateOf(0) }
    // The card the viewer left this page from. It takes focus back once; after that the field and rails keep
    // whatever the viewer does, so results changing under the typing never pull focus off the field.
    var returnTo by remember { mutableStateOf(FocusMemoryStore.peek(SEARCH_ZONE)) }
    // Bumped whenever the field takes focus: entering with no card to return to, or a card that is gone.
    var fieldEntry by remember { mutableIntStateOf(if (returnTo == null) 1 else 0) }
    val fieldFocus = remember { FocusRequester() }
    val focusRegistry = rememberKeyFocusRegistry()
    val columnState = rememberLazyListState()
    val onReturned: (Boolean) -> Unit = { restored ->
        returnTo = null
        if (!restored && !ShellChrome.barFocused) fieldEntry++
    }

    LaunchedEffect(SearchPrefill.pending) {
        SearchPrefill.pending?.let {
            query.setTextAndPlaceCursorAtEnd(it)
            SearchPrefill.pending = null
        }
    }

    LaunchedEffect(provider, catalogRetryTick) {
        channels = emptyList()
        movies = emptyList()
        series = emptyList()
        catalogLoaded = false
        catalogFailed = false
        val c = provider
        if (c == null) {
            catalogLoaded = true
            return@LaunchedEffect
        }
        val (liveResult, movieResult, seriesResult) =
            withContext(Dispatchers.IO) {
                coroutineScope {
                    val live = async { suspendRunCatching { LiveChannels.all(c) } }
                    val movies = async { suspendRunCatching { VodCatalogCache.all(c) } }
                    val series = async { suspendRunCatching { SeriesCatalogCache.all(c) } }
                    Triple(live.await(), movies.await(), series.await())
                }
            }
        if (ProviderSession.current !== c) return@LaunchedEffect
        // Notice channels ("Account Information", …) are not watchable; search never lists them.
        channels = liveResult.getOrDefault(emptyList()).filterNot { NoticeChannels.isNotice(it.name) }
        movies = movieResult.getOrDefault(emptyList())
        series = seriesResult.getOrDefault(emptyList())
        catalogFailed = listOf(liveResult, movieResult, seriesResult).any { it.isFailure }
        catalogLoaded = true
    }

    val typed = query.text.toString().trim()
    val q = typed.lowercase()
    // Online lookups: <2 chars stays local-only; otherwise debounce ~300ms, then fetch
    // TMDB/YouTube/Stremio rows. LaunchedEffect cancels the previous query on each keystroke,
    // which is the debounce. Sources get the typed words, not the folded ones used for local matching.
    LaunchedEffect(typed) {
        if (typed.length < 2) {
            online = OnlineAnswer(typed, OnlineResults.NONE)
            return@LaunchedEffect
        }
        delay(300)
        online = OnlineAnswer(typed, OnlineSearchSource.search(typed))
        AppPreferences.general.lastQuery = System.currentTimeMillis()
    }
    // The previous answer stays up while the next one is fetched, so the online rails do not blink on every keystroke.
    val onlineResults = if (typed.length >= 2) online.found.rows else emptyList()
    val onlineBusy = typed.length >= 2 && online.query != typed
    val guideFailed = stringResource(R.string.search_guide_failed)
    // Local catalog and guide filtering runs off the main thread and is debounced so a large provider's
    // channels/movies list can't make each keystroke block input. Null until the loaded catalog has answered once.
    val localResults by produceState<LocalSearchResults?>(null, q, catalogLoaded, channels, movies, series, apps) {
        if (!catalogLoaded) {
            value = null
            return@produceState
        }
        // Before anything is typed the page is a place to start from: channels and the viewer's apps, not a bare field.
        if (q.isBlank()) {
            value = LocalSearchResults(q, channels.take(30), emptyList(), emptyList(), emptyList(), apps.take(BLANK_APPS), emptyList())
            return@produceState
        }
        delay(100)
        val programmes =
            if (q.length < 2) {
                emptyList()
            } else {
                suspendRunCatching {
                    withContext(BackgroundWorkScheduler.reads) { EpgIndexDatabase.get(appCtx).searchPrograms(q, 25) }
                }.onFailure { TransientStatus.show(guideFailed) }
                    .getOrDefault(emptyList())
            }
        value =
            withContext(Dispatchers.Default) {
                val channelHits = channels.filter { it.name.lowercase().contains(q) }.take(40)
                val movieHits =
                    movies
                        .filter {
                            it.title.name
                                .lowercase()
                                .contains(q)
                        }.take(40)
                val seriesHits =
                    series
                        .filter {
                            it.title.name
                                .lowercase()
                                .contains(q)
                        }.take(40)
                val appHits = apps.filter { it.label.lowercase().contains(q) }.take(24)
                LocalSearchResults(
                    query = q,
                    channels = channelHits,
                    programmes = programmes,
                    movies = movieHits,
                    series = seriesHits,
                    apps = appHits,
                    // Completions come off the hits already found: a title beginning with the query, never the query itself.
                    suggestions =
                        (
                            channelHits.map { it.name } + movieHits.map { it.title.name } + seriesHits.map { it.title.name } +
                                appHits.map { it.label }
                        ).filter { it.length > q.length && it.lowercase().startsWith(q) }
                            .distinct()
                            .take(SUGGESTION_CAP),
                )
            }
    }
    val local = localResults
    val fc = local?.channels.orEmpty()
    val fp = local?.programmes.orEmpty()
    val fm = local?.movies.orEmpty()
    val fs = local?.series.orEmpty()
    val fa = local?.apps.orEmpty()
    // Completions and recent searches: the same chip row the YouTube page uses, under the field.
    val chips =
        when {
            q.isBlank() -> recents
            q.length >= 2 -> local?.takeIf { it.query == q }?.suggestions.orEmpty()
            else -> emptyList()
        }.distinct()
    val hasChips = chips.isNotEmpty()
    // Every source has answered the current query, so a remembered card missing from the page is gone, not late.
    val resultsSettled = local?.query == q && !onlineBusy

    val sections =
        buildList<ResultSection<*>> {
            if (filter == SearchFilter.ALL || filter == SearchFilter.LIVE) {
                add(
                    ResultSection("live", resources.getString(R.string.nav_live), fc) { s ->
                        GridPoster(
                            imageUrl = null,
                            title = GuideModel.displayName(s.name),
                            face = { ChannelFace(s.name, s.icon) },
                            onClick = {
                                val c = ProviderSession.current ?: return@GridPoster
                                Nav.push(Route.Player(c.liveUrl(s.streamId), s.name, "live:${s.streamId}"))
                            },
                        )
                    },
                )
                add(
                    ResultSection("epg", resources.getString(R.string.search_programmes), fp) { hit ->
                        // Already ended → open the provider's archive window (catch-up) rather than the live edge,
                        // but only when the channel actually has one; otherwise the timeshift URL just stalls.
                        val nowMs = System.currentTimeMillis()
                        val ended = hit.stopMs > 0L && hit.stopMs <= nowMs
                        // The index keeps the channel even when its group is hidden; its logo is the tile's face.
                        val ch = LiveChannels.byId(hit.streamId)
                        val canReplay = ended && (ch?.catchupDays ?: 0) > 0
                        GridPoster(
                            imageUrl = null,
                            title = hit.title,
                            subtitle = GuideModel.displayName(hit.channelName),
                            face = { ChannelFace(hit.channelName, ch?.icon) },
                            badge = stringResource(if (canReplay) R.string.search_badge_replay else R.string.search_badge_guide),
                            onClick = {
                                val c = ProviderSession.current ?: return@GridPoster
                                val url =
                                    if (canReplay) {
                                        c.timeshiftUrl(hit.streamId, hit.startMs, hit.stopMs)
                                    } else {
                                        c.liveUrl(hit.streamId)
                                    }
                                Nav.push(Route.Player(url, hit.channelName, "live:${hit.streamId}"))
                            },
                        )
                    },
                )
            }
            // Mixed rows, the Netflix convention: Movies and Series art is a real poster, so
            // those two rows loom as 2:3 tiles; rows whose tiles have no poster art of their
            // own — live, guide, apps, online — keep the boxed landscape card.
            if (filter == SearchFilter.ALL ||
                filter == SearchFilter.MOVIES
            ) {
                add(
                    ResultSection("movies", resources.getString(R.string.nav_on_demand), fm, poster = true) { m ->
                        // A poster tile has a reveal caption of its own, so the rating moves there from the badge.
                        PosterTile(
                            imageUrl = m.icon,
                            title = m.title.name,
                            meta = m.rating?.takeIf { it.isNotBlank() },
                            width = RAIL_POSTER_WIDTH,
                            onClick = { Nav.push(Route.Movie(m.streamId, m.name, m.ext, m.icon, m.rating)) },
                        )
                    },
                )
            }
            if (filter == SearchFilter.ALL ||
                filter == SearchFilter.SERIES
            ) {
                add(
                    ResultSection("series", resources.getString(R.string.home_row_series), fs, poster = true) { sv ->
                        PosterTile(
                            imageUrl = sv.cover,
                            title = sv.title.name,
                            meta = seriesMeta(sv.releaseDate, sv.rating),
                            width = RAIL_POSTER_WIDTH,
                            onClick = { Nav.push(Route.Series(sv.seriesId, sv.name, sv.cover, sv.plot)) },
                        )
                    },
                )
            }
            if (filter == SearchFilter.ALL ||
                filter == SearchFilter.APPS
            ) {
                add(
                    ResultSection("apps", resources.getString(R.string.nav_apps), fa) { a ->
                        // A launcher icon is a decoded bitmap, not a link, so the tile draws it as its face.
                        GridPoster(
                            imageUrl = null,
                            title = a.label,
                            badge =
                                if (a.packageName in
                                    AppPreferences.pin.appPins()
                                ) {
                                    stringResource(R.string.search_badge_locked)
                                } else {
                                    null
                                },
                            face = { AppFace(a) },
                            onClick = { AppLauncher.openApp(appCtx, a.packageName) },
                        )
                    },
                )
            }
            // Online rows, split by their art's own shape: TMDB and Stremio titles carry poster art,
            // so they join the poster rails; YouTube results only have landscape video thumbs, so they
            // run their own boxed landscape rail where those thumbs read uncut. The heading reads
            // "Discover": what streaming apps call results from beyond the provider.
            add(
                ResultSection(
                    "online",
                    resources.getString(R.string.nav_discover),
                    onlineResults.filter { it.source != "youtube" },
                    poster = true,
                ) { r ->
                    PosterTile(
                        imageUrl = r.thumbnailUrl,
                        title = r.title,
                        meta = r.subtitle,
                        width = RAIL_POSTER_WIDTH,
                        onClick = { onOnlineResultClick(r) },
                    )
                },
            )
            add(
                ResultSection(
                    "online:youtube",
                    resources.getString(R.string.nav_youtube),
                    onlineResults.filter { it.source == "youtube" },
                ) { r ->
                    GridPoster(
                        imageUrl = r.thumbnailUrl,
                        title = r.title,
                        subtitle = r.subtitle,
                        onClick = { onOnlineResultClick(r) },
                    )
                },
            )
        }.filter { it.items.isNotEmpty() }

    // The TV side of the index came up with nothing: either its catalog never loaded, or nothing matched.
    val tvEmpty = fc.isEmpty() && fp.isEmpty() && fm.isEmpty() && fs.isEmpty()
    val notice =
        when {
            // An apps-only search does not depend on the catalog, so a catalog failure is not announced there.
            catalogFailed && tvEmpty && filter != SearchFilter.APPS -> SearchNotice.CATALOG_FAILED

            sections.isNotEmpty() || !resultsSettled -> null

            // A kind with nothing to start from says what a search reaches, rather than standing empty.
            q.isBlank() -> SearchNotice.START

            else -> SearchNotice.NO_RESULTS
        }
    val onlineIncomplete = typed.length >= 2 && resultsSettled && !online.found.complete
    // With nothing on the page the notice says it; over results it is a passing status.
    val onlineFailed = stringResource(R.string.search_online_failed)
    val rowsMissing = onlineIncomplete && sections.isNotEmpty()
    LaunchedEffect(rowsMissing) {
        if (rowsMissing) TransientStatus.show(onlineFailed)
    }

    // The remembered card's section can sit below the fold, where its rail is not composed and cannot restore it.
    val target = returnTo
    val targetRow =
        target
            ?.let { key -> sections.indexOfFirst { key in it.itemKeys } }
            ?.takeIf { it >= 0 }
            ?.plus(if (notice != null) 1 else 0)
    LaunchedEffect(target, targetRow, resultsSettled) {
        if (target == null) return@LaunchedEffect
        when {
            targetRow != null -> {
                if (columnState.layoutInfo.visibleItemsInfo.none { it.index == targetRow }) columnState.scrollToItem(targetRow)
            }

            resultsSettled -> {
                onReturned(false)
            }
        }
    }

    ScreenPage {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(ThemeSpec.Space.md))

            val keyboard = LocalSoftwareKeyboardController.current
            val focus = LocalFocusManager.current
            val selectedChip = remember { FocusRequester() }
            TvTextField(
                phoneLabel = null,
                state = query,
                clearable = true,
                onVoice = { (appCtx as? Activity)?.let { VoiceEngine.toggle(it) } },
                modifier =
                    Modifier
                        .padding(start = ThemeSpec.Space.margin, end = ThemeSpec.Safe.horizontal)
                        .entryFocus(key = fieldEntry, enabled = fieldEntry > 0, requester = fieldFocus)
                        // Standing on the field is where the viewer left the page, not on the last card they passed.
                        .onFocusChanged { if (it.hasFocus) FocusMemoryStore.clear(SEARCH_ZONE) }
                        // The field is as wide as the page, so Down's nearest target is a results rail under its
                        // middle and the kinds were stepped over. They are the next row, so Down names them —
                        // unless the chip row stands between, which the ordinary nearest-target search reaches.
                        .focusProperties { if (!hasChips) down = selectedChip },
                hint = stringResource(R.string.search_hint),
                label = stringResource(R.string.nav_search),
                // Results already follow the typing, so the keyboard's Done only hands the remote to them.
                onKeyboardAction = {
                    keyboard?.hide()
                    recents = rememberSearch(typed)
                    focus.moveFocus(FocusDirection.Down)
                },
            )

            if (hasChips) {
                Spacer(Modifier.height(ThemeSpec.Space.md))
                Column(Modifier.padding(start = ThemeSpec.Space.margin)) {
                    if (q.isBlank()) {
                        Text(
                            stringResource(R.string.search_recent),
                            fontSize = ThemeSpec.Type.meta,
                            color = ThemeSemantics.textTertiary,
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = ThemeSpec.Space.xs),
                        )
                    }
                    PageChipRow(gutter = 0.dp) {
                        items(chips, key = { it }) { suggestion ->
                            // Down steps to the kind row: the ordinary nearest-target search jumps from a chip
                            // straight into the results, which leaves the filters unreachable once a query has
                            // suggestions.
                            FilterChip(
                                suggestion,
                                selected = false,
                                modifier = Modifier.focusProperties { down = selectedChip },
                            ) {
                                query.setTextAndPlaceCursorAtEnd(suggestion)
                                recents = rememberSearch(suggestion)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(ThemeSpec.Space.lg))
            // The kinds sit on one panel, the same as the Sports day strip.
            Row(
                Modifier
                    .padding(start = ThemeSpec.Space.margin)
                    .onFocusChanged { if (it.hasFocus) FocusMemoryStore.clear(SEARCH_ZONE) }
                    .restoreRowFocus(selectedChip)
                    .focusGroup()
                    .padding(horizontal = ThemeSpec.Space.sm),
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SearchFilter.entries.forEach { sf ->
                    SubNavTab(
                        stringResource(sf.label),
                        selected = filter == sf,
                        modifier = if (filter == sf) Modifier.focusRequester(selectedChip) else Modifier,
                    ) { filter = sf }
                }
            }
            Spacer(Modifier.height(ThemeSpec.Space.md))

            // PageLoading brings its own gutter, so it sits beside the results column rather than inside its padding.
            // With neither a row nor a notice to show, an answer is still on its way.
            if (local == null || (notice == null && sections.isEmpty())) {
                PageLoading()
                return@Column
            }
            // Every rail parks its focused card on the same viewport line, the way a streaming catalog keeps its
            // sliders aligned while you browse down the results.
            RailFocusLine {
                LazyColumn(
                    state = columnState,
                    modifier = Modifier.restoreRowFocus().focusGroup(),
                    contentPadding = PagePadding,
                    verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
                ) {
                    if (notice != null) {
                        item(key = "notice:${notice.name}") {
                            when (notice) {
                                SearchNotice.CATALOG_FAILED -> {
                                    PageError(
                                        stringResource(R.string.search_catalog_failed),
                                        // Retry takes its own button off the page, so focus moves to the field first.
                                        onRetry = {
                                            fieldFocus.tryFocus()
                                            catalogRetryTick++
                                        },
                                    )
                                }

                                SearchNotice.NO_RESULTS -> {
                                    // No button here: it would take focus off the field while the viewer types.
                                    EmptyState(
                                        stringResource(R.string.search_no_results, query.text.toString()),
                                        hint =
                                            stringResource(
                                                if (onlineIncomplete) R.string.search_online_failed_hint else R.string.search_no_results_hint,
                                            ),
                                    )
                                }

                                SearchNotice.START -> {
                                    EmptyState(stringResource(R.string.search_start), hint = stringResource(R.string.search_start_hint))
                                }
                            }
                        }
                    }
                    items(sections, key = { it.key }) { section ->
                        ResultGroup(section, focusRegistry, returnTo, onReturned)
                    }
                }
            }
        }
    }
}

/** How many of the viewer's apps stand on the page before anything is typed. */
private const val BLANK_APPS = 12

/** How many committed searches the chip row keeps. */
private const val RECENT_SEARCH_CAP = 8

/** How many completions the chip row holds. */
private const val SUGGESTION_CAP = 6

private fun recentSearches(): List<String> =
    AppPreferences.general.recentSearchesRaw
        .split('\n')
        .filter { it.isNotBlank() }

/** A search the viewer committed to (Done, or a picked chip), newest first; a pause in typing is not one. */
private fun rememberSearch(query: String): List<String> {
    val text = query.trim()
    if (text.isEmpty()) return recentSearches()
    val next = (listOf(text) + recentSearches().filterNot { it.equals(text, ignoreCase = true) }).take(RECENT_SEARCH_CAP)
    AppPreferences.general.recentSearchesRaw = next.joinToString("\n")
    return next
}

/** Search rail slot width for the boxed landscape cards: a peek of the next, matching the On Demand rails. */
private val RAIL_CARD_WIDTH = 200.dp

/** A channel card's face: the logo fitted inside the 16:9 frame with room around it, as Home's channel cards hold it. */
private val CHANNEL_LOGO_BOX = DpSize(RAIL_CARD_WIDTH - ThemeSpec.Space.xl * 2, RAIL_CARD_WIDTH * 9 / 16 - ThemeSpec.Space.xl * 2)

@Composable
private fun BoxScope.ChannelFace(
    name: String,
    icon: String?,
) {
    Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
        NameLogo(name, CHANNEL_LOGO_BOX, icon, plain = true)
    }
}

/** The decks' poster width, shared by the slot and its [PosterTile], so a title is one size on every screen. */
private val RAIL_POSTER_WIDTH = DeckShape.POSTER.width.dp

/**
 * Vertical headroom a poster rail reserves: focus scales the 2:3 tile by [ThemeSpec.Focus.liftPoster]
 * from its middle, and the focused tile's caption hangs under it —
 * 36 dp keeps the whole loom inside the row instead of clipping the gesture the tile exists for.
 */
private val POSTER_RAIL_LOOM_ROOM = 36.dp

/**
 * One results section: its heading and its cards, each under a focus key that starts with the section's own, so the
 * page knows which section holds a remembered card before that section is composed. `poster` marks a rail of looming
 * 2:3 poster tiles; the boxed landscape card stays the default for the rows whose tiles have no poster art of their own.
 */
private class ResultSection<T>(
    val key: String,
    val title: String,
    results: List<T>,
    val poster: Boolean = false,
    private val card: @Composable (T) -> Unit,
) {
    // A provider can list one title twice, and a lazy row cannot hold two cards under one key.
    val items: List<T> = results.distinctBy(::searchItemKey)
    val itemKeys: List<String> = items.map { "$key:${searchItemKey(it)}" }

    @Composable
    fun Card(index: Int) = card(items[index])
}

/** A section's heading, then its rail. Empty sections stay out of the page, so no heading ever stands over nothing. */
@Composable
private fun ResultGroup(
    section: ResultSection<*>,
    registry: MutableMap<String, FocusRequester>,
    returnTo: String?,
    onReturned: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        SectionTitle(
            section.title,
            Modifier.fillMaxWidth().padding(start = ThemeSpec.Space.xl, end = ThemeSpec.Space.xl, top = ThemeSpec.Space.md),
            note = section.items.size.toString(),
        )
        ResultRail(section, registry, returnTo, onReturned)
    }
}

/**
 * A section's horizontal run of cards: focus comes back to the card that had it, and the row's
 * edges feather into the stage instead of slicing the next card's peek. Poster rails run at the
 * tile's own width with loom headroom; boxed rails keep the quiet [ThemeSpec.Space.sm].
 */
@Composable
private fun ResultRail(
    section: ResultSection<*>,
    registry: MutableMap<String, FocusRequester>,
    returnTo: String?,
    onReturned: (Boolean) -> Unit,
) {
    val rowState = rememberLazyListState()
    val wrapState = rememberRailWrapState()
    val wrapFirst = remember { FocusRequester() }
    val target = returnTo?.takeIf { it in section.itemKeys }
    LaunchedEffect(target, section.itemKeys) {
        if (target == null) return@LaunchedEffect
        // A viewer who went up to the bar in the meantime keeps it.
        onReturned(ShellChrome.barFocused || restoreKeyFocus(SEARCH_ZONE, section.itemKeys, registry) { rowState.scrollToItem(it) })
    }
    LazyRow(
        state = rowState,
        modifier =
            Modifier
                .fillMaxWidth()
                // The first visit starts on the first result, not on whichever card sits under the remote. No
                // fallback requester: this row is lazy, and requesting a disposed card's requester throws.
                .restoreRowFocus()
                .scrollEdgeFade(rowState)
                .railWrapToStart(wrapState, rowState, section.items.size, wrapFirst),
        // The side inset is the rail's own, so a focused end card keeps its ring and shadow.
        contentPadding =
            PaddingValues(horizontal = ThemeSpec.Space.xl, vertical = if (section.poster) POSTER_RAIL_LOOM_ROOM else ThemeSpec.Space.lg),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.gutter),
    ) {
        items(section.items.size, key = { section.itemKeys[it] }) { index ->
            Box(
                Modifier
                    .width(if (section.poster) RAIL_POSTER_WIDTH else RAIL_CARD_WIDTH)
                    .keyFocusTarget(registry, SEARCH_ZONE, section.itemKeys[index])
                    .railWrapItem(wrapState, index)
                    .then(if (index == 0) Modifier.focusRequester(wrapFirst) else Modifier),
            ) { section.Card(index) }
        }
    }
}

private fun searchItemKey(item: Any?): String =
    when (item) {
        is XtreamClient.LiveStream -> "live:${item.streamId}"
        is EpgIndexDatabase.ProgramHit -> "epg:${item.streamId}:${item.startMs}"
        is XtreamClient.VodStream -> "movie:${item.streamId}"
        is XtreamClient.Series -> "series:${item.seriesId}"
        is LauncherApp -> "app:${item.packageName}"
        is SearchResult -> "online:${item.source}:${item.url}"
        else -> item.toString()
    }

/**
 * The focused-poster caption for a series: "year · rating" out of the listing fields the panel
 * actually fills. Panels disagree — release dates arrive in no single format and often as the
 * "0000-00-00" placeholder, and many listings carry no rating at all — so each part stands alone
 * and whatever the panel omits simply drops out of the line.
 */
private fun seriesMeta(
    releaseDate: String?,
    rating: String?,
): String? =
    listOfNotNull(
        releaseDate?.trim()?.take(4)?.takeIf { it.length == 4 && it.all { c -> c.isDigit() } && it != "0000" },
        rating?.takeIf { it.isNotBlank() },
    ).joinToString(" · ").ifEmpty { null }

/** Navigates from an online result card. YouTube opens playback; TMDB and Stremio open the title page. */
private fun onOnlineResultClick(result: SearchResult) {
    when {
        result.source == "youtube" && result.url.isNotBlank() -> {
            YouTubeDeepLink.post(
                YouTubeDeepLink.Request(result.url, result.title),
            )
            if (Nav.current != Route.YouTube) Nav.push(Route.YouTube)
        }

        result.source == "stremio" -> {
            result.url.removePrefix("stremio:").split(':', limit = 2).takeIf { it.size == 2 }?.let { (type, id) ->
                Nav.push(Route.Meta(type, id, result.title, result.thumbnailUrl))
            }
        }

        result.source == "tmdb" && result.url.startsWith("tmdb:") -> {
            result.url.split(':').takeIf { it.size == 3 }?.let { (_, type, id) ->
                Nav.push(Route.Meta(type, "tmdb:$type:$id", result.title, result.thumbnailUrl))
            }
        }
    }
}
