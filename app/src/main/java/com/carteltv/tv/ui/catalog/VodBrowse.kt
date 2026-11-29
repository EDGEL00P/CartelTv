package com.carteltv.tv.ui.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.DiscoveryFeeds
import com.carteltv.tv.data.discovery.MetaRepository
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.stremio.StremioClient
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.nav.AppSection
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.nav.SectionNav
import com.carteltv.tv.ui.components.DeckCard
import com.carteltv.tv.ui.components.DeckRail
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.DeckStage
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.FocusMemoryStore
import com.carteltv.tv.ui.components.PageStateContent
import com.carteltv.tv.ui.components.StagedScreen
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.shimmer
import com.carteltv.tv.ui.components.tidyRailTitle
import com.carteltv.tv.ui.home.resumeLine
import com.carteltv.tv.ui.home.splitTitle
import com.carteltv.tv.ui.live.GuideMetadata
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.nav.ShellInsetStart
import com.carteltv.tv.ui.nav.ShellStart
import com.carteltv.tv.ui.nav.ShellTop
import com.carteltv.tv.ui.theme.*
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

@Composable
fun NeedProviderNotice() {
    PageStateContent(
        title = stringResource(com.carteltv.tv.R.string.state_off_air),
        hint = stringResource(com.carteltv.tv.R.string.state_off_air_hint),
        retryLabel = stringResource(R.string.catalog_open_settings),
        onRetry = { SectionNav.go(AppSection.SETUP) },
    )
}

internal fun catalogGridLoading(
    hasProviderItems: Boolean,
    hasStremioItems: Boolean,
    providerLoadComplete: Boolean,
    stremioLoaded: Boolean,
): Boolean =
    !hasProviderItems && !hasStremioItems &&
        (!providerLoadComplete || !stremioLoaded)

/** The stage's silhouette while catalogs load: the hero's lines, then a row of posters where the rail will sit. */
@Composable
internal fun CatalogGridLoading() {
    val block = Modifier.clip(RoundedCornerShape(ThemeSpec.Card.cornerSm)).background(ThemeSemantics.surfaceRaised)
    Column(
        Modifier.fillMaxSize().shimmer().padding(start = ShellStart, top = ShellTop + ThemeSpec.Space.sm),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        Box(Modifier.width(140.dp).height(12.dp).then(block))
        Box(Modifier.width(360.dp).height(40.dp).then(block))
        Box(Modifier.width(520.dp).height(14.dp).then(block))
        Box(Modifier.width(180.dp).height(34.dp).then(block))
        Spacer(Modifier.height(ThemeSpec.Space.xl))
        Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.gutter)) {
            repeat(7) { Box(Modifier.width(DeckShape.POSTER.width.dp).height(DeckShape.POSTER.height.dp).then(block)) }
        }
    }
}

/**
 * One On Demand page: the shared deck stage fed by every configured source. Provider categories (Xtream, M3U,
 * Stalker) load one at a time and Stremio add-on catalogs sit beside them, so whatever the user configured
 * surfaces here. The genre and sort picks come from the top bar; the player's history for this kind of title
 * leads the page as a Continue watching rail.
 */
@Composable
private fun <T> CombinedGrid(
    provider: XtreamClient?,
    providerCats: List<XtreamClient.Category>?,
    loadProvider: suspend (String) -> List<T>,
    providerKey: (T) -> Any,
    providerSortKey: (T) -> CatalogSortKey,
    providerMeta: (T) -> String?,
    /** The title's identity, name and poster, as the library would keep it. */
    providerEntry: (T) -> AppPreferences.LibraryEntry,
    providerBackdrop: (T) -> String?,
    providerOpen: (T) -> Unit,
    providerPlay: ((T) -> Unit)?,
    providerDescription: suspend (T) -> String?,
    stremioType: String,
    focusZone: String,
) {
    val continueWatching = rememberContinueWatching(movieCatalog = stremioType == "movie")
    val cwArt = rememberCwArt(continueWatching.entries)
    val cwHeading = stringResource(R.string.catalog_continue_watching)
    val cwRemoveLabel = stringResource(R.string.catalog_remove_continue)
    val newestHeading = stringResource(R.string.catalog_newly_added)
    val libraryAdd = stringResource(R.string.catalog_library_add)
    val libraryRemove = stringResource(R.string.catalog_library_remove)
    val playLabel = stringResource(R.string.catalog_play)
    val resumeLabel = stringResource(R.string.catalog_resume)
    val infoLabel = stringResource(R.string.catalog_more_info)
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    // The picks made from the top bar's On Demand row: a genre (null = All), a sort order.
    val filter = CatalogNav.filterFor(stremioType)
    val genre = filter.genre
    val sort = filter.sort
    val genres = remember(providerCats) { genreChips(providerCats.orEmpty()) }
    LaunchedEffect(stremioType, genres) { CatalogNav.genres = genres }
    DisposableEffect(stremioType) {
        CatalogNav.active = stremioType
        onDispose { if (CatalogNav.active == stremioType) CatalogNav.active = null }
    }

    val stremioRows = remember(stremioType) { mutableStateOf<List<CatalogRow>?>(null) }

    LaunchedEffect(stremioType) {
        stremioRows.value = null
        stremioRows.value = loadCatalogRows(stremioType)
    }

    // First-party content Sections: the house's own real-metadata rails (trending, popular, top rated, coming
    // soon, in cinemas) for this media kind, ahead of the add-on rows below.
    var contentRows by remember(stremioType) { mutableStateOf<List<CatalogRow>>(emptyList()) }
    LaunchedEffect(stremioType, AppPreferences.tmdbKey) {
        val key = AppPreferences.tmdbKey
        contentRows = if (key.isBlank()) emptyList() else loadContentRows(key, if (stremioType == "movie") "movie" else "tv")
    }

    // First-party genre + theme Sections: every TMDB genre for this kind, then CartelTV's own curated vibes,
    // real metadata, no add-on needed. One genre list shared by both.
    var rawGenreRows by remember(stremioType) { mutableStateOf<List<CatalogRow>>(emptyList()) }
    var rawThemeRows by remember(stremioType) { mutableStateOf<List<CatalogRow>>(emptyList()) }
    LaunchedEffect(stremioType, AppPreferences.tmdbKey) {
        val key = AppPreferences.tmdbKey
        if (key.isBlank()) {
            rawGenreRows = emptyList()
            rawThemeRows = emptyList()
            return@LaunchedEffect
        }
        val kind = if (stremioType == "movie") "movie" else "tv"
        val genres = DiscoveryFeeds.genres(key, kind)
        rawGenreRows = loadGenreRows(key, kind, genres)
        rawThemeRows = loadThemeRows(key, kind, genres)
    }
    val genreRows = remember(rawGenreRows, sort) { rawGenreRows.map { it.copy(items = sortedForBrowse(it.items, sort, ::metumSortKey)) } }
    val themeRows = remember(rawThemeRows, sort) { rawThemeRows.map { it.copy(items = sortedForBrowse(it.items, sort, ::metumSortKey)) } }

    // Provider categories load one at a time: loading them together fired every request at once.
    val rows = remember(provider, providerCats) { androidx.compose.runtime.mutableStateMapOf<String, List<T>>() }
    var providerLoadComplete by remember(provider, providerCats) { mutableStateOf(false) }
    // Categories arrive before their rows; keep the skeleton until the sequential requests finish.
    LaunchedEffect(provider, providerCats) {
        if (provider != null && providerCats == null) return@LaunchedEffect
        providerLoadComplete = false
        for (c in providerCats.orEmpty()) {
            val fresh = suspendRunCatching { loadProvider(c.category_id) }.getOrDefault(emptyList())
            if (ProviderSession.current !== provider) return@LaunchedEffect
            rows[c.category_id] = fresh
        }
        providerLoadComplete = true
    }

    val providerFilled = providerCats.orEmpty().filter { !rows[it.category_id].isNullOrEmpty() }
    // A genre pick keeps the provider rails it names. Stremio add-on catalogs are not genre shelves — their
    // row titles ("Top", "Popular") name catalogs, not genres — so they stay on All (documented choice).
    val visibleCats =
        remember(providerFilled, genre) {
            visibleCategoriesFor(providerFilled, genre).sortedBy { genreOf(it).lowercase() }
        }
    // The newest releases across every provider category, so a fresh film leads the page whatever shelf holds it.
    val newest =
        remember(rows, rows.values.sumOf { it.size }) {
            sortedForBrowse(rows.values.flatten().distinctBy(providerKey), CatalogSort.NEWEST, providerSortKey).take(NEWEST_CAP)
        }
    val sortedProviderRows =
        remember(visibleCats, rows, sort) {
            visibleCats.associate { c -> c.category_id to sortedForBrowse(rows[c.category_id].orEmpty(), sort, providerSortKey) }
        }
    val stremioFilled = stremioRows.value.orEmpty().filter { it.items.isNotEmpty() }
    val stremio =
        remember(stremioFilled, genre, sort) {
            if (genre == null) {
                stremioFilled.map { row -> row.copy(items = sortedForBrowse(row.items, sort, ::metumSortKey)) }
            } else {
                emptyList()
            }
        }
    val cw = continueWatching.entries
    val loading =
        catalogGridLoading(
            hasProviderItems = providerFilled.isNotEmpty(),
            hasStremioItems = stremioFilled.isNotEmpty(),
            providerLoadComplete = providerLoadComplete,
            stremioLoaded = stremioRows.value != null,
        )

    val toggleSaved = { entry: AppPreferences.LibraryEntry ->
        TvDialogs.menu(entry.name, listOf(if (AppPreferences.inLibrary(entry.id)) libraryRemove else libraryAdd)) {
            if (AppPreferences.inLibrary(entry.id)) {
                AppPreferences.removeFromLibrary(entry.id)
            } else {
                AppPreferences.addToLibrary(entry)
            }
        }
    }

    fun providerCard(
        rail: String,
        t: T,
    ): DeckCard {
        val entry = providerEntry(t)
        return DeckCard(
            key = "$rail:${providerKey(t)}",
            title = entry.name,
            onClick = { providerOpen(t) },
            subtitle = providerMeta(t),
            art = entry.poster.ifBlank { null },
            backdrop = providerBackdrop(t),
            menu = { toggleSaved(entry) },
            loadDescription = { providerDescription(t) },
            primaryLabel = if (providerPlay != null) playLabel else infoLabel,
            onPrimary = providerPlay?.let { play -> { play(t) } },
            secondaryLabel = if (providerPlay != null) infoLabel else null,
            onSecondary = if (providerPlay != null) ({ providerOpen(t) }) else null,
        )
    }

    // [savedId] keeps each source's own library identity: add-on titles are filed under "stremio:".
    fun metumCards(
        items: List<StremioClient.Metum>,
        savedId: (StremioClient.Metum) -> String = { it.id },
        ranked: Boolean = false,
    ): List<DeckCard> =
        items.distinctBy { it.id }.let { if (ranked) it.take(TOP_RANKED) else it }.mapIndexed { i, m ->
            val year = m.releaseInfo?.take(4)?.takeIf { it.isNotBlank() }
            val rating = m.imdbRating?.takeIf { it.isNotBlank() }
            DeckCard(
                key = m.id,
                title = m.name,
                onClick = { Nav.push(Route.Meta(m.type ?: stremioType, m.id, m.name, m.poster)) },
                subtitle =
                    listOfNotNull(year, rating?.let { "★ $it" }, m.genres.firstOrNull()?.takeIf { it.isNotBlank() })
                        .joinToString(" · ")
                        .ifBlank { null },
                art = m.poster ?: m.background,
                backdrop = m.background ?: m.poster,
                badge = if (ranked) resources.getString(R.string.catalog_rank, i + 1) else null,
                menu = {
                    toggleSaved(
                        AppPreferences.LibraryEntry(
                            id = savedId(m),
                            type = (m.type ?: stremioType).let { if (it == "tv") "series" else it },
                            name = m.name,
                            poster = (m.poster ?: m.background).orEmpty(),
                            backdrop = m.background.orEmpty(),
                            year = year.orEmpty(),
                            rating = rating.orEmpty(),
                        ),
                    )
                },
                description = m.description?.takeIf { it.isNotBlank() },
                // Catalog listings often omit the synopsis; the details page's cached lookup has it.
                loadDescription = {
                    suspendRunCatching { MetaRepository.load(m.type ?: stremioType, m.id, m.name, m.poster) }.getOrNull()?.overview
                },
                primaryLabel = infoLabel,
            )
        }

    // One rail per source section, in display order. A genre pick leaves only the provider shelves it names.
    val rails =
        remember(sortedProviderRows, newest, stremio, cw, cwArt, genre, contentRows, genreRows, themeRows) {
            buildList {
                fun rail(
                    key: String,
                    title: String,
                    cards: List<DeckCard>,
                ) = add(DeckRail(key, tidyRailTitle(title), DeckShape.POSTER, cards))

                fun titleOf(row: CatalogRow) = row.titleRes?.let(context::getString) ?: row.title

                if (genre == null) {
                    rail(
                        "cw",
                        cwHeading,
                        cw.map { e ->
                            val parts = splitTitle(e.title)
                            // The player saves history without art; the lookup Home's row uses fills the poster.
                            val art = e.poster.ifBlank { null } ?: cwArt[GuideMetadata.cwArtKey(e.title)]
                            DeckCard(
                                key = e.ref,
                                title = parts.name,
                                onClick = { if (e.url.isNotBlank()) Nav.push(Route.Player(e.url, e.title, e.ref)) },
                                subtitle = resumeLine(context::getString, parts, e.positionMs, e.durationMs),
                                art = art,
                                progress = if (e.durationMs > 0) (e.positionMs.toFloat() / e.durationMs).coerceIn(0f, 1f) else 0f,
                                menu = {
                                    TvDialogs.menu(parts.name, listOf(cwRemoveLabel), onPick = { i ->
                                        if (i == 0) continueWatching.onRemoved(e.ref)
                                    })
                                },
                                primaryLabel = resumeLabel,
                            )
                        },
                    )
                    rail("new", newestHeading, newest.map { providerCard("new", it) })
                    // Trending is an actual chart (TMDB's weekly popularity order), so it alone is ranked.
                    contentRows.forEachIndexed { r, row ->
                        rail("content:$r", titleOf(row), metumCards(row.items, ranked = row.titleRes == DiscoveryFeeds.Feed.TRENDING.label))
                    }
                    themeRows.forEachIndexed { r, row -> rail("theme:$r", titleOf(row), metumCards(row.items)) }
                }
                visibleCats.forEach { c ->
                    val items = sortedProviderRows[c.category_id].orEmpty().distinctBy(providerKey)
                    rail("cat:${c.category_id}", genreOf(c), items.map { providerCard(c.category_id, it) })
                }
                stremio.forEachIndexed { r, row ->
                    rail("stremio:$r", row.title, metumCards(row.items, savedId = { "stremio:${it.id}" }))
                }
                if (genre == null) {
                    genreRows.forEachIndexed { r, row -> rail("genre:$r", row.title, metumCards(row.items)) }
                }
            }.filter { it.cards.isNotEmpty() }
        }

    // Surprise me: a random title from the rails on screen. Continue watching stays out (it resumes rather than
    // opens) and a name is one choice however many shelves carry it. The bar shows the row while this is set.
    val surpriseTargets =
        remember(rails) {
            rails
                .asSequence()
                .filter { it.key != "cw" }
                .flatMap { it.cards.asSequence() }
                .distinctBy { it.title.lowercase() }
                .toList()
        }
    var lastSurprise by remember(stremioType) { mutableStateOf<DeckCard?>(null) }
    DisposableEffect(stremioType, surpriseTargets) {
        val publish: (() -> Unit)? =
            if (surpriseTargets.isEmpty()) {
                null
            } else {
                {
                    surprisePick(surpriseTargets, lastSurprise)?.let { card ->
                        lastSurprise = card
                        card.onClick()
                    }
                }
            }
        CatalogNav.surprise = publish
        onDispose { if (CatalogNav.surprise === publish) CatalogNav.surprise = null }
    }

    val entry = remember { FocusRequester() }
    // A pick from the top bar reshapes the rails beneath it, so the page starts again and the remote follows
    // the pick down to the first title.
    var shownFilter by remember(stremioType) { mutableStateOf(filter) }
    var resetTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(filter) {
        if (filter == shownFilter) return@LaunchedEffect
        shownFilter = filter
        FocusMemoryStore.clear(focusZone)
        resetTick++
        entry.awaitFocus()
    }

    Box(Modifier.fillMaxSize()) {
        when {
            loading -> {
                CatalogGridLoading()
            }

            rails.isEmpty() -> {
                // The page bleeds past the shell's start inset; the empty states pay the safe margin themselves.
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(
                            top = ShellTop,
                            start = ShellInsetStart,
                            end = ThemeSpec.Safe.horizontal - ThemeSpec.Space.margin,
                        ),
                ) {
                    // A delegated property can't smart-cast, so the pick is read once into a local.
                    val pickedGenre = genre
                    when {
                        provider == null -> NeedProviderNotice()
                        pickedGenre != null -> EmptyState(pickedGenre, hint = stringResource(R.string.catalog_genre_empty))
                        else -> EmptyState(stringResource(R.string.vod_empty), hint = stringResource(R.string.vod_empty_hint))
                    }
                }
            }

            else -> {
                DeckStage(rails, focusZone, entry, resetTick = resetTick)
            }
        }
    }
}

private const val NEWEST_CAP = 30
private const val TOP_RANKED = 10

@Composable
internal fun MoviesContent() {
    val client by ProviderSession.currentFlow.collectAsStateWithLifecycle()
    var cats by remember { mutableStateOf<List<XtreamClient.Category>?>(null) }
    LaunchedEffect(client) {
        cats = null
        val activeClient = client
        val fresh = activeClient?.let { suspendRunCatching { it.movieCategories() }.getOrDefault(emptyList()) }
        if (ProviderSession.current === activeClient) cats = fresh
    }
    ScreenPage(bleedTop = true, bleedStart = true) {
        // The frame owns the backdrop; the staged section only tints it, so Movies and TV Shows read apart.
        StagedScreen {
            CombinedGrid(
                provider = client,
                providerCats = cats,
                loadProvider = { client?.vodStreams(it) ?: emptyList() },
                providerKey = { it.streamId },
                providerSortKey = {
                    CatalogSortKey(
                        it.name,
                        ratingValue(it.rating),
                        titleYear(it.name)?.toIntOrNull(),
                        it.added?.toLongOrNull(),
                    )
                },
                // IPTV film names carry the year in brackets ("The Matrix (1999)"): the card's year source.
                providerMeta = { m -> posterMeta(titleYear(m.name), ratingLabel(m.rating)) },
                providerEntry = { m ->
                    AppPreferences.LibraryEntry(
                        id = "movie:${m.streamId}",
                        type = "movie",
                        name = m.name,
                        poster = m.icon.orEmpty(),
                        year = titleYear(m.name).orEmpty(),
                        rating = ratingLabel(m.rating).orEmpty(),
                    )
                },
                providerBackdrop = { it.icon },
                providerOpen = { m -> Nav.push(Route.Movie(m.streamId, m.name, m.ext, m.icon, m.rating)) },
                providerPlay = { m ->
                    client?.let { c ->
                        // The hero's Play is the detail page's Play: the provider's own movie URL, saved to history.
                        // A portal that resolves the link only from the detail page has no URL yet, so OK opens
                        // that page instead of a dead player.
                        val url = c.movieUrl(m.streamId, m.ext)
                        if (url.isBlank()) {
                            Nav.push(Route.Movie(m.streamId, m.name, m.ext, m.icon, m.rating))
                        } else {
                            AppPreferences.addRecent("movie:${m.streamId}", m.name, url)
                            Nav.push(Route.Player(url, m.name, "movie:${m.streamId}"))
                        }
                    }
                },
                providerDescription = { m -> suspendRunCatching { client?.vodInfo(m.streamId)?.plot }.getOrNull() },
                stremioType = "movie",
                focusZone = "movies",
            )
        }
    }
}

@Composable
internal fun SeriesContent() {
    val client by ProviderSession.currentFlow.collectAsStateWithLifecycle()
    var cats by remember { mutableStateOf<List<XtreamClient.Category>?>(null) }
    LaunchedEffect(client) {
        cats = null
        val activeClient = client
        val fresh = activeClient?.let { suspendRunCatching { it.seriesCategories() }.getOrDefault(emptyList()) }
        if (ProviderSession.current === activeClient) cats = fresh
    }
    ScreenPage(bleedTop = true, bleedStart = true) {
        StagedScreen {
            CombinedGrid(
                provider = client,
                providerCats = cats,
                loadProvider = { client?.series(it) ?: emptyList() },
                providerKey = { it.seriesId },
                providerSortKey = {
                    CatalogSortKey(it.name, ratingValue(it.rating), it.releaseDate?.take(4)?.toIntOrNull(), it.lastModified?.toLongOrNull())
                },
                providerMeta = { sv -> posterMeta(sv.releaseDate?.take(4)?.takeIf { it.isNotBlank() }, ratingLabel(sv.rating)) },
                providerEntry = { sv ->
                    AppPreferences.LibraryEntry(
                        id = "series:${sv.seriesId}",
                        type = "series",
                        name = sv.name,
                        poster = (sv.cover ?: sv.backdrop?.firstOrNull()).orEmpty(),
                        year = sv.releaseDate?.take(4).orEmpty(),
                        rating = ratingLabel(sv.rating).orEmpty(),
                    )
                },
                providerBackdrop = { sv -> sv.backdrop?.firstOrNull() ?: sv.cover },
                providerOpen = { sv -> Nav.push(Route.Series(sv.seriesId, sv.name, sv.cover, sv.plot)) },
                providerPlay = null,
                providerDescription = { sv -> sv.plot },
                stremioType = "series",
                focusZone = "series",
            )
        }
    }
}
