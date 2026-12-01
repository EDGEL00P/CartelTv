package com.carteltv.tv.ui.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.DiscoveryFeeds
import com.carteltv.tv.data.discovery.MetaRepository
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.LibraryPreferences
import com.carteltv.tv.data.preferences.WatchHistoryPreferences
import com.carteltv.tv.data.stremio.AddonLibrary
import com.carteltv.tv.data.stremio.StremioClient
import com.carteltv.tv.data.xtream.ProviderCatalogCache
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.SeriesCatalogCache
import com.carteltv.tv.data.xtream.VodCatalogCache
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
import com.carteltv.tv.ui.components.SubNavTab
import com.carteltv.tv.ui.components.TransientStatus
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
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

@Composable
fun NeedProviderNotice() {
    PageStateContent(
        title = stringResource(R.string.state_off_air),
        hint = stringResource(R.string.state_off_air_hint),
        retryLabel = stringResource(R.string.catalog_open_settings),
        onRetry = { SectionNav.go(AppSection.SETUP) },
    )
}

internal fun catalogGridLoading(
    hasProviderItems: Boolean,
    hasStremioItems: Boolean,
    hasContentItems: Boolean,
    providerLoadComplete: Boolean,
    stremioLoaded: Boolean,
    wantProvider: Boolean = true,
    wantDebrid: Boolean = true,
): Boolean {
    val waitProvider = wantProvider && !hasProviderItems && !providerLoadComplete
    val waitDebrid = wantDebrid && !hasStremioItems && !hasContentItems && !stremioLoaded
    return waitProvider || waitDebrid
}

/** What a CombinedGrid page draws from. Provider VOD lives under Live TV; Movies and Shows are debrid. */
internal enum class VodMix { DEBRID, PROVIDER }

/** The stage's silhouette while catalogs load, drawn as the billboard it becomes: the eyebrow, the title, the
 *  score tag and facts line, the synopsis, the two buttons, then a row of posters where the first rail will sit. */
@Composable
internal fun CatalogGridLoading(top: Dp = ShellTop) {
    val block = Modifier.clip(RoundedCornerShape(ThemeSpec.Card.cornerSm)).background(ThemeSemantics.surfaceRaised)
    Column(
        Modifier.fillMaxSize().shimmer().padding(start = ShellStart, top = top + ThemeSpec.Space.sm),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        Box(Modifier.width(160.dp).height(12.dp).then(block))
        Box(Modifier.width(380.dp).height(40.dp).then(block))
        Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
            Box(Modifier.width(58.dp).height(22.dp).then(block))
            Box(Modifier.width(320.dp).height(16.dp).then(block))
        }
        Spacer(Modifier.height(ThemeSpec.Space.xs))
        Box(Modifier.width(520.dp).height(13.dp).then(block))
        Box(Modifier.width(430.dp).height(13.dp).then(block))
        Spacer(Modifier.height(ThemeSpec.Space.xs))
        Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
            Box(Modifier.width(132.dp).height(ThemeSpec.Layout.target).then(block))
            Box(Modifier.width(150.dp).height(ThemeSpec.Layout.target).then(block))
        }
        Spacer(Modifier.height(ThemeSpec.Space.xl))
        Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.gutter)) {
            repeat(7) { Box(Modifier.width(DeckShape.POSTER.width.dp).height(DeckShape.POSTER.height.dp).then(block)) }
        }
    }
}

/**
 * One On Demand page: the shared deck stage fed by every configured source. The provider's catalogue (Xtream, M3U,
 * Stalker) comes whole from its shared [catalog] and Stremio add-on catalogs sit beside it, so whatever the user
 * configured surfaces here. The genre and sort picks come from the top bar; the player's history for this kind of
 * title leads the page as a Continue watching rail.
 */
@Composable
private fun <T> CombinedGrid(
    provider: XtreamClient?,
    catalog: ProviderCatalogCache<T>,
    providerCategory: (T) -> String?,
    providerKey: (T) -> Any,
    providerSortKey: (T) -> CatalogSortKey,
    providerMeta: (T) -> String?,
    /** The title's identity, name and poster, as the library would keep it. */
    providerEntry: (T) -> LibraryPreferences.Entry,
    providerBackdrop: (T) -> String?,
    providerOpen: (T) -> Unit,
    providerPlay: ((T) -> Unit)?,
    providerDescription: suspend (T) -> String?,
    stremioType: String,
    focusZone: String,
    mix: VodMix = VodMix.DEBRID,
    topInset: Dp = ShellTop,
) {
    val wantProvider = mix == VodMix.PROVIDER
    val wantDebrid = mix == VodMix.DEBRID
    val effectiveProvider = if (wantProvider) provider else null
    val isMovie = stremioType == "movie" || stremioType == "vodMovie"
    val continueWatching = rememberContinueWatching(movieCatalog = isMovie)
    val cwArt = rememberCwArt(continueWatching.entries)
    val cwHeading = stringResource(R.string.catalog_continue_watching)
    val cwRemoveLabel = stringResource(R.string.catalog_remove_continue)
    val newestHeading = stringResource(R.string.catalog_newly_added)
    val addedHeading = stringResource(R.string.catalog_recently_added)
    val libraryAdd = stringResource(R.string.catalog_library_add)
    val libraryRemove = stringResource(R.string.catalog_library_remove)
    val playLabel = stringResource(R.string.catalog_play)
    val resumeLabel = stringResource(R.string.catalog_resume)
    val infoLabel = stringResource(R.string.catalog_more_info)
    val context = LocalContext.current
    val resources = LocalResources.current
    // The picks made from the top bar's On Demand row: a genre (null = All), a sort order.
    val filter = CatalogNav.filterFor(stremioType)
    val genre = filter.genre
    val sort = filter.sort

    // The provider's whole catalogue from its shared copy, grouped into categories off the main thread: coming back
    // from a title page rebuilds the page from memory instead of downloading every category again.
    var providerRetry by remember { mutableIntStateOf(0) }
    // Moves when the shared copy's background refresh installs a newer catalogue. The page then regroups from the copy
    // it already holds, so new titles appear here rather than on the next visit — no skeleton, no second download.
    val catalogRevision by catalog.revision.collectAsStateWithLifecycle()
    // The page's own last load, held for Back: composing from memory costs no skeleton and no re-sort.
    val providerLoad by produceState<ProviderLoad<T>>(
        if (!wantProvider) {
            ProviderLoad.Loaded.empty()
        } else {
            PageMemory.load(stremioType, effectiveProvider) ?: ProviderLoad.Loading
        },
        effectiveProvider,
        providerRetry,
        catalogRevision,
    ) {
        if (!wantProvider) {
            value = ProviderLoad.Loaded.empty()
            return@produceState
        }
        value = PageMemory.load(stremioType, effectiveProvider) ?: ProviderLoad.Loading
        val client = effectiveProvider
        if (client == null) {
            value = ProviderLoad.Loaded.empty()
            return@produceState
        }
        val loaded =
            suspendRunCatching {
                coroutineScope {
                    val categories = async { catalog.categories(client) }
                    val titles = catalog.all(client)
                    categories.await() to titles
                }
            }
        if (ProviderSession.current !== client) return@produceState
        value =
            loaded.fold(
                onSuccess = { (categories, titles) ->
                    withContext(Dispatchers.Default) {
                        groupCatalog(categories, titles, providerCategory, providerKey, providerSortKey)
                            .also { grouped -> PageMemory.rememberLoad(stremioType, client, grouped, null) }
                    }
                },
                onFailure = { ProviderLoad.Failed },
            )
    }
    val providerCats = (providerLoad as? ProviderLoad.Loaded<T>)?.categories
    val genres = remember(providerCats) { genreChips(providerCats.orEmpty()) }
    LaunchedEffect(stremioType, genres) {
        CatalogNav.genres =
            if (AppPreferences.general.hideGenres || !wantProvider) emptyList() else genres
    }
    DisposableEffect(stremioType) {
        CatalogNav.active = stremioType
        onDispose { if (CatalogNav.active == stremioType) CatalogNav.active = null }
    }

    val stremioRows = remember(stremioType) { mutableStateOf<List<CatalogRow>?>(null) }
    val shelfVisible = remember(stremioType) { mutableStateMapOf<String, Int>() }
    var stremioRetry by remember { mutableIntStateOf(0) }
    var stremioFailed by remember(stremioType) { mutableStateOf(false) }
    // The first ON_RESUME of a fresh composition is the load that already started; later ones refresh.
    var resumedOnce by remember { mutableStateOf(false) }

    LaunchedEffect(stremioType, stremioRetry) {
        if (!wantDebrid) {
            stremioRows.value = emptyList()
            return@LaunchedEffect
        }
        val hadRows = stremioRows.value?.isNotEmpty() == true
        val loaded =
            suspendRunCatching {
                loadCatalogRows(resources, stremioType) { rows ->
                    // A background revalidate replaces the rails in place; the page does not flash loading.
                    stremioFailed = false
                    stremioRows.value = rows
                }
            }
        stremioFailed = loaded.isFailure
        val rows = loaded.getOrDefault(emptyList())
        if (rows.isNotEmpty() || !hadRows) stremioRows.value = rows
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(stremioType, lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME && resumedOnce) stremioRetry++
                if (event == Lifecycle.Event.ON_RESUME) resumedOnce = true
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // First-party content Sections: the house's own real-metadata rails (trending, popular, top rated, coming
    // soon, in cinemas) for this media kind, ahead of the add-on rows below.
    var contentRows by remember(stremioType) { mutableStateOf<List<CatalogRow>>(emptyList()) }
    LaunchedEffect(stremioType, AppPreferences.debrid.tmdbKey) {
        val key = AppPreferences.debrid.tmdbKey
        contentRows =
            if (!wantDebrid || key.isBlank()) {
                emptyList()
            } else {
                loadContentRows(key, if (stremioType == "movie") "movie" else "tv")
            }
    }

    // First-party genre + theme Sections: every TMDB genre for this kind, then CartelTV's own curated vibes,
    // real metadata, no add-on needed. One genre list shared by both; genre and theme rails load in parallel.
    var rawGenreRows by remember(stremioType) { mutableStateOf<List<CatalogRow>>(emptyList()) }
    var rawThemeRows by remember(stremioType) { mutableStateOf<List<CatalogRow>>(emptyList()) }
    LaunchedEffect(stremioType, AppPreferences.debrid.tmdbKey, AppPreferences.general.hideGenres) {
        val key = AppPreferences.debrid.tmdbKey
        if (key.isBlank() || !wantDebrid || AppPreferences.general.hideGenres) {
            rawGenreRows = emptyList()
            rawThemeRows = emptyList()
            return@LaunchedEffect
        }
        val kind = if (stremioType == "movie") "movie" else "tv"
        val genres = DiscoveryFeeds.genres(key, kind)
        coroutineScope {
            val genreRows = async { loadGenreRows(key, kind, genres) }
            val themeRows = async { loadThemeRows(key, kind, genres) }
            rawGenreRows = genreRows.await()
            rawThemeRows = themeRows.await()
        }
    }

    val cw = continueWatching.entries
    val hasContentItems = contentRows.isNotEmpty() || rawGenreRows.isNotEmpty() || rawThemeRows.isNotEmpty()
    val loading =
        catalogGridLoading(
            hasProviderItems = (providerLoad as? ProviderLoad.Loaded<T>)?.byCategory?.isNotEmpty() == true,
            hasStremioItems = stremioRows.value.orEmpty().any { it.items.isNotEmpty() },
            hasContentItems = hasContentItems,
            providerLoadComplete = providerLoad !is ProviderLoad.Loading,
            stremioLoaded = !wantDebrid || stremioRows.value != null,
            wantProvider = wantProvider,
            wantDebrid = wantDebrid,
        )
    // What a build reads of this composition: it outlives the pass that started it.
    val shownContinue by rememberUpdatedState(cw)
    val shownContinueArt by rememberUpdatedState(cwArt)
    val removeContinue by rememberUpdatedState(continueWatching.onRemoved)

    val toggleSaved = { entry: LibraryPreferences.Entry ->
        TvDialogs.menu(entry.name, listOf(if (AppPreferences.library.has(entry.id)) libraryRemove else libraryAdd)) {
            val adding = !AppPreferences.library.has(entry.id)
            if (adding) {
                AppPreferences.library.add(entry)
            } else {
                AppPreferences.library.remove(entry.id)
            }
            // Opt-in library event, for the add-on ids this page files under "stremio:".
            val addonId = entry.id.removePrefix("stremio:")
            if (addonId != entry.id || addonId.startsWith("tt")) {
                AddonLibrary.libraryEvent(entry.type, addonId, if (adding) "libraryAdd" else "libraryRemove")
            }
        }
    }

    // [railTitle] is the shelf the card sits on, said as the hero's eyebrow: the billboard names where the
    // title came from the way a streaming catalogue does, and the eyebrow follows the theme's accent.
    fun providerCard(
        rail: String,
        railTitle: String,
        t: T,
    ): DeckCard {
        val entry = providerEntry(t)
        val score = entry.rating.takeIf { it.isNotBlank() }?.let { "$it/10" }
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
            eyebrow = railTitle,
            score = score,
            facts = listOfNotNull(entry.year.takeIf { it.isNotBlank() }),
            // A provider poster is 2:3; the stage wants a landscape frame, so it asks the shared lookup for
            // one rather than stretching the poster across the whole screen.
            loadBackdrop = { suspendRunCatching { GuideMetadata.lookup(entry.name)?.backdrop }.getOrNull() },
        )
    }

    // [savedId] keeps each source's own library identity: add-on titles are filed under "stremio:".
    fun metumCards(
        railTitle: String,
        items: List<StremioClient.Metum>,
        savedId: (StremioClient.Metum) -> String = { it.id },
        ranked: Boolean = false,
    ): List<DeckCard> =
        items.distinctBy { it.id }.let { if (ranked) it.take(TOP_RANKED) else it }.map { m ->
            val year = m.releaseInfo?.take(4)?.takeIf { it.isNotBlank() }
            val rating = m.score
            val genres = m.genres.filter { it.isNotBlank() }.take(2)
            DeckCard(
                key = m.id,
                title = m.name,
                onClick = { Nav.push(Route.Meta(m.type ?: stremioType, m.id, m.name, m.poster)) },
                subtitle =
                    listOfNotNull(year, rating?.label, genres.firstOrNull())
                        .joinToString(" · ")
                        .ifBlank { null },
                art = m.poster ?: m.background,
                backdrop = m.background ?: m.poster,
                menu = {
                    toggleSaved(
                        LibraryPreferences.Entry(
                            id = savedId(m),
                            type = (m.type ?: stremioType).let { if (it == "tv") "series" else it },
                            name = m.name,
                            poster = (m.poster ?: m.background).orEmpty(),
                            backdrop = m.background.orEmpty(),
                            year = year.orEmpty(),
                            rating = rating?.figure.orEmpty(),
                        ),
                    )
                },
                description = m.description?.takeIf { it.isNotBlank() },
                // Catalog listings often omit the synopsis; the details page's cached lookup has it.
                loadDescription = {
                    suspendRunCatching { MetaRepository.load(m.type ?: stremioType, m.id, m.name, m.poster) }.getOrNull()?.overview
                },
                primaryLabel = infoLabel,
                eyebrow = railTitle,
                score = rating?.label,
                facts = listOfNotNull(year, m.runtime?.takeIf { it.isNotBlank() }),
                genres = genres,
            )
        }

    // One provider category as its rail shows it. A shelf already built from the same titles in the same order and
    // with at least as many visible cards is reused, so a new source row or a near-end extension costs no full resort.
    fun shelfOf(
        category: XtreamClient.Category,
        railTitle: String,
        titles: List<T>,
        sort: CatalogSort,
        visibleCount: Int,
        kept: MutableMap<String, ProviderShelf<T>>,
    ): ProviderShelf<T> {
        val cached = kept[category.category_id]
        if (cached != null && cached.titles === titles && cached.sort == sort) {
            if (cached.visibleCount >= visibleCount) return cached
            val count = minOf(visibleCount, cached.sorted.size)
            return ProviderShelf(
                titles = titles,
                sort = sort,
                sorted = cached.sorted,
                cards = cached.sorted.take(count).map { providerCard(category.category_id, railTitle, it) },
                visibleCount = count,
                total = cached.total,
            ).also { kept[category.category_id] = it }
        }
        val sorted = sortedForBrowse(titles.distinctBy(providerKey), sort, providerSortKey)
        val count = minOf(visibleCount, sorted.size)
        return ProviderShelf(
            titles = titles,
            sort = sort,
            sorted = sorted,
            cards = sorted.take(count).map { providerCard(category.category_id, railTitle, it) },
            visibleCount = count,
            total = sorted.size,
        ).also { kept[category.category_id] = it }
    }

    // One rail per source section, in display order. A genre pick leaves only the provider shelves it names;
    // add-on catalogs stay on All, because their titles ("Top", "Popular") name lists, not genres.
    suspend fun buildRails(
        sources: RailSources<T>,
        kept: MutableMap<String, ProviderShelf<T>>,
        onPartial: (List<DeckRail>) -> Unit = {},
    ): List<DeckRail> {
        val out = ArrayList<DeckRail>()

        fun snapshot() = out.filter { it.cards.isNotEmpty() }

        fun rail(
            key: String,
            title: String,
            cards: List<DeckCard>,
            onNearEnd: (() -> Unit)? = null,
            shape: DeckShape = DeckShape.POSTER,
            ranked: Boolean = false,
        ) {
            out.add(DeckRail(key, tidyRailTitle(title), shape, cards, onNearEnd = onNearEnd, ranked = ranked))
        }

        fun titleOf(row: CatalogRow) = row.titleRes?.let(context::getString) ?: row.title

        fun sorted(row: CatalogRow) = sortedForBrowse(row.items, sources.sort, ::metumSortKey)

        val provider = sources.provider
        val titlesOf = { c: XtreamClient.Category -> provider?.byCategory?.get(c.category_id).orEmpty() }
        val filled = provider?.categories.orEmpty().filter { titlesOf(it).isNotEmpty() }
        val visibleCats =
            visibleCategoriesFor(filled, sources.genre)
                .sortedBy { genreOf(it).lowercase() }

        if (sources.genre == null) {
            // History saved without a picture takes the provider's own art for the title (an episode's series), then
            // the lookup Home's row uses.
            val artless =
                sources.continueWatching
                    .filter { it.poster.isBlank() }
                    .map { titleRef(it.ref) }
                    .toSet()
            val providerArt =
                if (artless.isEmpty()) {
                    emptyMap()
                } else {
                    provider
                        ?.byCategory
                        ?.values
                        ?.asSequence()
                        .orEmpty()
                        .flatten()
                        .mapNotNull { t ->
                            val entry = providerEntry(t)
                            if (entry.id !in artless) return@mapNotNull null
                            (providerBackdrop(t) ?: entry.poster.ifBlank { null })?.let { entry.id to it }
                        }.toMap()
                }
            rail(
                CONTINUE_RAIL,
                cwHeading,
                sources.continueWatching.map { e ->
                    val parts = splitTitle(e.title)
                    val art =
                        e.poster.ifBlank { null }
                            ?: providerArt[titleRef(e.ref)]
                            ?: sources.continueArt[GuideMetadata.cwArtKey(e.title)]
                    DeckCard(
                        key = e.ref,
                        title = parts.name,
                        onClick = { if (e.url.isNotBlank()) Nav.push(Route.Player(e.url, e.title, e.ref)) },
                        subtitle = resumeLine(context::getString, parts, e.positionMs, e.durationMs),
                        art = art,
                        progress = if (e.durationMs > 0) (e.positionMs.toFloat() / e.durationMs).coerceIn(0f, 1f) else 0f,
                        menu = {
                            TvDialogs.menu(parts.name, listOf(cwRemoveLabel), onPick = { i ->
                                if (i == 0) removeContinue(e.ref)
                            })
                        },
                        primaryLabel = resumeLabel,
                    )
                },
                shape = DeckShape.WIDE,
            )
            if (wantProvider) {
                // What the provider added last and the newest releases, across every category, so a fresh title
                // leads the page whatever shelf holds it.
                rail("added", addedHeading, provider?.recentlyAdded.orEmpty().map { providerCard("added", addedHeading, it) })
                rail("new", newestHeading, provider?.newest.orEmpty().map { providerCard("new", newestHeading, it) })
            }
            if (wantDebrid) {
                // Trending is an actual chart (TMDB's weekly popularity order), so it alone is ranked.
                sources.content.forEachIndexed { r, row ->
                    // Trending is an actual chart (TMDB's weekly popularity order), so it alone is ranked; the
                    // rail names what it is rather than keeping the feed's "Trending now" label over a Top 10.
                    val ranked = row.titleRes == DiscoveryFeeds.Feed.TRENDING.label
                    val heading = if (ranked) context.getString(R.string.catalog_top_ten) else titleOf(row)
                    rail("content:$r", heading, metumCards(heading, row.items, ranked = ranked), ranked = ranked)
                }
                sources.themes.forEachIndexed { r, row ->
                    rail("theme:$r", titleOf(row), metumCards(titleOf(row), sorted(row)))
                }
            }
        }

        val initialShelves = if (sources.genre == null) 4 else 6
        if (wantProvider) {
            visibleCats.forEachIndexed { i, c ->
                val visibleCount = sources.shelfVisible[c.category_id] ?: CATEGORY_RAIL_CAP
                val shelf = shelfOf(c, genreOf(c), titlesOf(c), sources.sort, visibleCount, kept)
                val more =
                    if (shelf.total > shelf.visibleCount) {
                        {
                            shelfVisible[c.category_id] = minOf(shelf.visibleCount + CATEGORY_RAIL_CAP, shelf.total)
                        }
                    } else {
                        null
                    }
                rail("cat:${c.category_id}", genreOf(c), shelf.cards, onNearEnd = more)
                if (i + 1 == initialShelves || (i + 1 > initialShelves && (i + 1 - initialShelves) % 8 == 0)) {
                    onPartial(snapshot())
                    yield()
                }
            }
        }

        if (sources.genre == null && wantDebrid) {
            sources.addons.forEachIndexed { r, row ->
                // A catalog of landscape key art is a wide rail; portrait posters stay the default.
                val landscape = row.items.count { it.posterShape.equals("landscape", ignoreCase = true) }
                val shape = if (landscape * 2 > row.items.size) DeckShape.WIDE else DeckShape.POSTER
                rail(
                    "stremio:$r",
                    row.title,
                    metumCards(row.title, sorted(row), savedId = { "stremio:${it.id}" }),
                    shape = shape,
                )
            }
            sources.genres.forEachIndexed { r, row ->
                rail("genre:$r", row.title, metumCards(row.title, sorted(row)))
            }
        }
        return snapshot()
    }

    // Rails are built off the main thread, one build at a time: a provider's thousands of titles, sorted and
    // carded in composition, stalled the page once for every category that arrived. Back into the page seeds
    // the last built list, so the stage opens on it and the fresh build swaps in place.
    val railsState =
        produceState<List<DeckRail>?>(null, effectiveProvider, stremioType) {
            val seeded = PageMemory.rails<T>(stremioType, effectiveProvider)
            if (seeded == null) {
                value = null
            } else if (value == null) {
                value = seeded
            }
            var kept = PageMemory.kept<T>(stremioType, effectiveProvider) ?: HashMap()
            snapshotFlow {
                val picks = CatalogNav.filterFor(stremioType)
                RailSources(
                    genre = picks.genre,
                    sort = picks.sort,
                    continueWatching = shownContinue,
                    continueArt = shownContinueArt,
                    provider = providerLoad as? ProviderLoad.Loaded<T>,
                    content = contentRows,
                    themes = rawThemeRows,
                    addons = stremioRows.value.orEmpty(),
                    genres = rawGenreRows,
                    shelfVisible = shelfVisible.toMap(),
                )
            }.conflate().collect { sources ->
                // The seeded page is already on stage; while the provider load is recomputing the sources carry
                // no provider rails. Rebuilding on that emission would blank them for the length of a group pass.
                if (sources.provider == null && value?.isNotEmpty() == true && PageMemory.load<T>(stremioType, effectiveProvider) != null) {
                    return@collect
                }
                val built =
                    withContext(Dispatchers.Default) { buildRails(sources, kept) { partial -> value = partial } }
                kept = HashMap(kept)
                PageMemory.rememberRails(stremioType, effectiveProvider, built, kept)
                value = built
            }
        }
    val rails = railsState.value

    // Other sources still fill the page when the provider fails, so the missing titles are said once.
    val providerMissing = wantProvider && providerLoad == ProviderLoad.Failed && !rails.isNullOrEmpty()
    val providerFailedMessage = stringResource(R.string.vod_load_failed)
    LaunchedEffect(providerMissing) {
        if (providerMissing) TransientStatus.show(providerFailedMessage)
    }
    // The same honesty for the add-on half: provider shelves can fill the page while every add-on
    // manifest is unreachable, and the missing rails are then said once instead of never.
    val addonsMissing = wantDebrid && stremioFailed && !rails.isNullOrEmpty()
    val addonsFailedMessage = stringResource(R.string.vod_addons_failed)
    LaunchedEffect(addonsMissing) {
        if (addonsMissing) TransientStatus.show(addonsFailedMessage)
    }

    // Surprise me: a random title from the rails on screen, gathered when it is asked for. The bar shows the row
    // while this is set.
    val canSurprise = rails.orEmpty().any { it.key != CONTINUE_RAIL }
    var lastSurprise by remember(stremioType) { mutableStateOf<DeckCard?>(null) }
    DisposableEffect(stremioType, canSurprise) {
        val publish: (() -> Unit)? =
            if (!canSurprise) {
                null
            } else {
                {
                    surprisePick(surpriseTargets(railsState.value.orEmpty()), lastSurprise)?.let { card ->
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
            loading || rails == null -> {
                CatalogGridLoading(topInset)
            }

            rails.isEmpty() -> {
                // The page bleeds past the shell's start inset; the empty states pay the safe margin themselves.
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(
                            top = topInset,
                            start = ShellInsetStart,
                            end = ThemeSpec.Safe.horizontal - ThemeSpec.Space.margin,
                        ),
                ) {
                    // A delegated property can't smart-cast, so the pick is read once into a local.
                    val pickedGenre = genre
                    when {
                        wantDebrid && stremioFailed -> {
                            PageStateContent(
                                title = stringResource(R.string.vod_addons_failed),
                                hint = stringResource(R.string.vod_load_failed_hint),
                                retryLabel = stringResource(R.string.catalog_retry),
                                onRetry = { stremioRetry++ },
                            )
                        }

                        wantProvider && effectiveProvider == null -> {
                            NeedProviderNotice()
                        }

                        wantProvider && providerLoad == ProviderLoad.Failed -> {
                            PageStateContent(
                                title = stringResource(R.string.vod_load_failed),
                                hint = stringResource(R.string.vod_load_failed_hint),
                                retryLabel = stringResource(R.string.catalog_retry),
                                onRetry = { providerRetry++ },
                            )
                        }

                        pickedGenre != null -> {
                            EmptyState(pickedGenre, hint = stringResource(R.string.catalog_genre_empty))
                        }

                        wantDebrid -> {
                            EmptyState(stringResource(R.string.vod_debrid_empty), hint = stringResource(R.string.vod_debrid_empty_hint))
                        }

                        else -> {
                            EmptyState(stringResource(R.string.vod_empty), hint = stringResource(R.string.vod_empty_hint))
                        }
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
private const val CATEGORY_RAIL_CAP = 80
private const val TOP_RANKED = 10

/** What the page's rails are built from, read in one snapshot so a build sees one consistent page. */

/** The catalogue title a history ref belongs to: an episode's `series:<id>/<episode>` is its series. */
private fun titleRef(ref: String): String = ref.substringBefore('/')

private data class RailSources<T>(
    val genre: String?,
    val sort: CatalogSort,
    val continueWatching: List<WatchHistoryPreferences.RecentEntry>,
    val continueArt: Map<String, String>,
    /** The provider's catalogue, or null until it has loaded. */
    val provider: ProviderLoad.Loaded<T>?,
    val content: List<CatalogRow>,
    val themes: List<CatalogRow>,
    val addons: List<CatalogRow>,
    val genres: List<CatalogRow>,
    val shelfVisible: Map<String, Int>,
)

/** A provider category built for the page: its [cards], made from [titles] in [sort] order. */
private class ProviderShelf<T>(
    val titles: List<T>,
    val sort: CatalogSort,
    val sorted: List<T>,
    val cards: List<DeckCard>,
    val visibleCount: Int,
    val total: Int,
)

/**
 * What a page built last, per catalog kind, so returning to the page (back from a title page or the
 * player) composes from memory instead of flashing the skeleton and re-sorting the catalogue. The
 * [client] identity guards the provider account: a different provider invalidates what is held.
 */
private object PageMemory {
    private class Held<T>(
        val client: XtreamClient?,
        val load: ProviderLoad.Loaded<T>?,
        val kept: MutableMap<String, ProviderShelf<T>>?,
        val rails: List<DeckRail>?,
    )

    private val byKind = HashMap<String, Held<*>>()

    // The only cast in the cache: a kind key is written under one card type for the life of the process.
    @Suppress("UNCHECKED_CAST")
    private fun <T> held(
        kind: String,
        client: XtreamClient?,
    ): Held<T>? = (byKind[kind] as? Held<T>)?.takeIf { it.client === client }

    fun <T> load(
        kind: String,
        client: XtreamClient?,
    ): ProviderLoad.Loaded<T>? = held<T>(kind, client)?.load

    fun <T> kept(
        kind: String,
        client: XtreamClient?,
    ): MutableMap<String, ProviderShelf<T>>? = held<T>(kind, client)?.kept?.let { HashMap(it) }

    fun <T> rails(
        kind: String,
        client: XtreamClient?,
    ): List<DeckRail>? = held<T>(kind, client)?.rails

    fun <T> rememberLoad(
        kind: String,
        client: XtreamClient?,
        load: ProviderLoad.Loaded<T>,
        kept: MutableMap<String, ProviderShelf<T>>?,
    ) {
        val previous = held<T>(kind, client)
        byKind[kind] = Held(client, load, kept, previous?.rails)
    }

    fun <T> rememberRails(
        kind: String,
        client: XtreamClient?,
        rails: List<DeckRail>,
        kept: MutableMap<String, ProviderShelf<T>>?,
    ) {
        val previous = held<T>(kind, client)
        byKind[kind] = Held(client, previous?.load, kept, rails)
    }
}

/** Where the page's provider catalogue stands. */
private sealed interface ProviderLoad<out T> {
    data object Loading : ProviderLoad<Nothing>

    /** The provider could not be reached and nothing was held from before. */
    data object Failed : ProviderLoad<Nothing>

    /**
     * The catalogue as the page shows it: the [categories], their titles [byCategory] id, and the page-wide
     * [recentlyAdded] and [newest] rails, worked out once per catalogue rather than on every rebuild.
     */
    class Loaded<T>(
        val categories: List<XtreamClient.Category>,
        val byCategory: Map<String, List<T>>,
        val recentlyAdded: List<T>,
        val newest: List<T>,
    ) : ProviderLoad<T> {
        companion object {
            fun <T> empty() = Loaded<T>(emptyList(), emptyMap(), emptyList(), emptyList())
        }
    }
}

/** [titles] filed under their [categories]; a title whose category the provider does not list stays off the page.
 *  Adult categories are dropped before grouping so they never surface anywhere on On Demand. */
private fun <T> groupCatalog(
    categories: List<XtreamClient.Category>,
    titles: List<T>,
    categoryOf: (T) -> String?,
    key: (T) -> Any,
    sortKey: (T) -> CatalogSortKey,
): ProviderLoad.Loaded<T> {
    val safeCategories = categories.filterNot(::isAdultCategory)
    val listed = safeCategories.mapTo(HashSet()) { it.category_id }
    val byCategory = HashMap<String, MutableList<T>>()
    for (title in titles) {
        val category = categoryOf(title)?.takeIf { it in listed } ?: continue
        byCategory.getOrPut(category) { ArrayList() }.add(title)
    }
    val shelved = byCategory.values.flatten().distinctBy(key)
    return ProviderLoad.Loaded(
        categories = safeCategories,
        byCategory = byCategory,
        // A source that dates none of its titles has no additions to show, rather than a rail in its own order.
        recentlyAdded = sortedForBrowse(shelved, CatalogSort.ADDED, sortKey).take(NEWEST_CAP).takeWhile { sortKey(it).added != null },
        newest = sortedForBrowse(shelved, CatalogSort.NEWEST, sortKey).take(NEWEST_CAP),
    )
}

/** What Surprise me picks from: every title on the page once, however many shelves carry its name. Continue
 *  watching stays out: it resumes rather than opens. */
private fun surpriseTargets(rails: List<DeckRail>): List<DeckCard> =
    rails
        .asSequence()
        .filter { it.key != CONTINUE_RAIL }
        .flatMap { it.cards.asSequence() }
        .distinctBy { it.title.lowercase() }
        .toList()

private const val CONTINUE_RAIL = "cw"

@Composable
internal fun MoviesContent() {
    ScreenPage(bleedTop = true, bleedStart = true) {
        CombinedGrid(
            provider = null,
            catalog = VodCatalogCache,
            providerCategory = { it.categoryId },
            providerKey = { it.streamId },
            providerSortKey = ::movieSortKey,
            providerMeta = { m -> posterMeta(m.title.year, m.score?.label) },
            providerEntry = { m ->
                LibraryPreferences.Entry(
                    id = "movie:${m.streamId}",
                    type = "movie",
                    name = m.title.name,
                    poster = m.icon.orEmpty(),
                    year = m.title.year.orEmpty(),
                    rating = m.score?.figure.orEmpty(),
                )
            },
            providerBackdrop = { it.icon },
            providerOpen = { },
            providerPlay = null,
            providerDescription = { null },
            stremioType = "movie",
            focusZone = "movies",
            mix = VodMix.DEBRID,
        )
    }
}

@Composable
internal fun SeriesContent() {
    ScreenPage(bleedTop = true, bleedStart = true) {
        CombinedGrid(
            provider = null,
            catalog = SeriesCatalogCache,
            providerCategory = { it.categoryId },
            providerKey = { it.seriesId },
            providerSortKey = ::seriesSortKey,
            providerMeta = { sv -> posterMeta(sv.releaseDate?.take(4)?.takeIf { it.isNotBlank() }, sv.score?.label) },
            providerEntry = { sv ->
                LibraryPreferences.Entry(
                    id = "series:${sv.seriesId}",
                    type = "series",
                    name = sv.title.name,
                    poster = (sv.cover ?: sv.backdrop).orEmpty(),
                    year = sv.releaseDate?.take(4).orEmpty(),
                    rating = sv.score?.figure.orEmpty(),
                )
            },
            providerBackdrop = { sv -> sv.backdrop ?: sv.cover },
            providerOpen = { },
            providerPlay = null,
            providerDescription = { null },
            stremioType = "series",
            focusZone = "series",
            mix = VodMix.DEBRID,
        )
    }
}

/** Xtream VOD from the active provider, under Live TV — movies and shows the line already carries. */
@Composable
internal fun ProviderVodContent() {
    val client by ProviderSession.currentFlow.collectAsStateWithLifecycle()
    var media by rememberSaveable { mutableStateOf("movie") }
    ScreenPage(bleedTop = true, bleedStart = true) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .padding(start = ShellInsetStart, top = ShellTop, bottom = ThemeSpec.Space.sm),
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
            ) {
                SubNavTab(stringResource(R.string.nav_on_demand), media == "movie") { media = "movie" }
                SubNavTab(stringResource(R.string.nav_tv_shows), media == "series") { media = "series" }
            }
            Box(Modifier.weight(1f)) {
                key(media) {
                    if (media == "movie") {
                        CombinedGrid(
                            provider = client,
                            catalog = VodCatalogCache,
                            providerCategory = { it.categoryId },
                            providerKey = { it.streamId },
                            providerSortKey = ::movieSortKey,
                            providerMeta = { m -> posterMeta(m.title.year, m.score?.label) },
                            providerEntry = { m ->
                                LibraryPreferences.Entry(
                                    id = "movie:${m.streamId}",
                                    type = "movie",
                                    name = m.title.name,
                                    poster = m.icon.orEmpty(),
                                    year = m.title.year.orEmpty(),
                                    rating = m.score?.figure.orEmpty(),
                                )
                            },
                            // A film's listing carries a 2:3 poster only; the hero asks the lookup for a wide frame.
                            providerBackdrop = { null },
                            providerOpen = { m -> Nav.push(Route.Movie(m.streamId, m.name, m.ext, m.icon, m.rating)) },
                            providerPlay = { m ->
                                client?.let { c ->
                                    val url = c.movieUrl(m.streamId, m.ext)
                                    if (url.isBlank()) {
                                        Nav.push(Route.Movie(m.streamId, m.name, m.ext, m.icon, m.rating))
                                    } else {
                                        AppPreferences.watchHistory.addRecent("movie:${m.streamId}", m.name, url, m.icon.orEmpty())
                                        Nav.push(Route.Player(url, m.name, "movie:${m.streamId}"))
                                    }
                                }
                            },
                            providerDescription = { m -> suspendRunCatching { client?.vodInfo(m.streamId)?.plot }.getOrNull() },
                            stremioType = "vodMovie",
                            focusZone = "vodMovies",
                            mix = VodMix.PROVIDER,
                            topInset = 0.dp,
                        )
                    } else {
                        CombinedGrid(
                            provider = client,
                            catalog = SeriesCatalogCache,
                            providerCategory = { it.categoryId },
                            providerKey = { it.seriesId },
                            providerSortKey = ::seriesSortKey,
                            providerMeta = { sv -> posterMeta(sv.releaseDate?.take(4)?.takeIf { it.isNotBlank() }, sv.score?.label) },
                            providerEntry = { sv ->
                                LibraryPreferences.Entry(
                                    id = "series:${sv.seriesId}",
                                    type = "series",
                                    name = sv.title.name,
                                    poster = (sv.cover ?: sv.backdrop).orEmpty(),
                                    year = sv.releaseDate?.take(4).orEmpty(),
                                    rating = sv.score?.figure.orEmpty(),
                                )
                            },
                                        providerBackdrop = { sv -> sv.backdrop },
            providerOpen = { sv -> Nav.push(Route.Series(sv.seriesId, sv.name, sv.cover, sv.plot)) },
                            providerPlay = null,
                            providerDescription = { sv -> sv.plot },
                            stremioType = "vodSeries",
                            focusZone = "vodSeries",
                            mix = VodMix.PROVIDER,
                            topInset = 0.dp,
                        )
                    }
                }
            }
        }
    }
}
