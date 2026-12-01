package com.carteltv.tv.ui.settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.badges.BadgePacks
import com.carteltv.tv.data.badges.StreamBadge
import com.carteltv.tv.data.debrid.RealDebridAuth
import com.carteltv.tv.data.debrid.RealDebridClient
import com.carteltv.tv.data.debrid.TorboxClient
import com.carteltv.tv.data.discovery.TmdbTitles
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.StreamPreferences
import com.carteltv.tv.data.scrape.BuiltInSources
import com.carteltv.tv.data.scrape.ScrapeRequest
import com.carteltv.tv.data.stremio.AddonLibrary
import com.carteltv.tv.data.stremio.StreamOrdering
import com.carteltv.tv.data.stremio.StremioClient
import com.carteltv.tv.data.stremio.streamMatchesRequest
import com.carteltv.tv.data.stremio.titleAliases
import com.carteltv.tv.data.stremio.yearIn
import com.carteltv.tv.data.usenet.UsenetSources
import com.carteltv.tv.engine.playback.AlternateSource
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.ui.catalog.invalidateCatalogRows
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.FilterChip
import com.carteltv.tv.ui.components.StreamBadgeRow
import com.carteltv.tv.ui.components.SubNavTab
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.TvTextField
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.contentFocus
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.listRow
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.components.swallowTaps
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.nav.cardSurface
import com.carteltv.tv.ui.theme.*
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.floatingPane
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun ManageAddonsPane(focus: FocusRequester) {
    val resources = LocalResources.current
    val ctx = LocalContext.current
    val url = rememberTextFieldState()
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val installed = remember { AddonLibrary.defaultUrls().toMutableStateList() }
    val scope = rememberCoroutineScope()
    var sendEvents by remember { mutableStateOf(AppPreferences.addons.sendEvents) }
    // The manifests behind these cards: names, descriptions and the Serves line are empty until the library is read,
    // and nothing else on this page asks for it. Bumped so the cards re-read once the read lands.
    var loadedTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        suspendRunCatching { AddonLibrary.refresh() }
        loadedTick++
    }

    Column(Modifier.fillMaxWidth().padding(bottom = ThemeSpec.Space.lg)) {
        Text(
            stringResource(R.string.addon_add_new_hint),
            fontSize = ThemeSpec.Type.meta,
            color = ThemeSemantics.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(ThemeSpec.Space.md))

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
            TvTextField(
                state = url,
                hint = "https://…/manifest.json",
                modifier = Modifier.weight(1f),
                requester = focus,
                label = stringResource(R.string.phone_addon_link),
                phoneLabel = stringResource(R.string.phone_addon_link),
            )
            ActionButton(
                if (busy) stringResource(R.string.settings_checking) else stringResource(R.string.settings_add),
                filled =
                    url.text.isNotBlank() && !busy,
            ) {
                // The label already says a check is running; a second OK must not start a rival one.
                if (busy) return@ActionButton
                busy = true
                err = null
                scope.launch {
                    val norm = StremioClient.normalizeBaseUrl(url.text.toString())
                    suspendRunCatching { StremioClient(norm).manifest() }
                        .onSuccess {
                            AppPreferences.addons.add(norm)
                            AddonLibrary.invalidateCollections()
                            url.clearText()
                            installed.clear()
                            installed.addAll(AddonLibrary.defaultUrls())
                            invalidateCatalogRows()
                        }.onFailure { err = resources.getString(R.string.settings_could_not_reach_the_add_on) }
                    busy = false
                }
            }
        }
        err?.let {
            Text(
                it,
                color = ThemeSemantics.danger,
                fontSize = ThemeSpec.Type.meta,
                modifier = Modifier.padding(top = ThemeSpec.Space.sm),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(ThemeSpec.Space.md))
        ToggleRow(
            title = stringResource(R.string.settings_send_stremio_events),
            desc = stringResource(R.string.settings_send_stremio_events_hint),
            value = sendEvents,
            focus = null,
        ) {
            AppPreferences.addons.sendEvents = !sendEvents
            sendEvents = AppPreferences.addons.sendEvents
        }

        Spacer(Modifier.height(InstalledCountTop))
        Text(
            stringResource(R.string.addon_installed_count, installed.size),
            fontSize = ThemeSpec.Type.meta,
            color = ThemeSemantics.accent,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(ThemeSpec.Space.sm))

        // Two-column card grid. This pane sits inside the settings page's own scrolling list, and a lazy grid cannot be
        // nested in an unbounded-height parent, so the pairs are laid out as plain equal-weight rows.
        installed.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                pair.forEach { u ->
                    key(u) {
                        var focused by remember { mutableStateOf(false) }
                        val known = remember(u, loadedTick) { suspendRunCatching { AddonLibrary.loaded().firstOrNull { it.url == u } }.getOrNull() }
                        val unreachable = known == null && AddonLibrary.lastErrors.any { it.startsWith(u) }
                        Column(
                            Modifier
                                .weight(1f)
                                .padding(vertical = ThemeSpec.Space.xs)
                                .cardSurface(focused)
                                .contentFocus()
                                .onFocusChanged { focused = it.isFocused }
                                .clickableTv {
                                    TvDialogs.confirm(
                                        resources.getString(R.string.settings_remove_addon),
                                        resources.getString(
                                            R.string.settings_remove,
                                            known?.manifest?.name ?: u,
                                        ),
                                        confirmLabel = resources.getString(R.string.settings_remove_2),
                                        destructive = true,
                                    ) {
                                        AppPreferences.addons.remove(u)
                                        AddonLibrary.invalidateCollections()
                                        installed.clear()
                                        installed.addAll(AddonLibrary.defaultUrls())
                                        scope.launch { invalidateCatalogRows() }
                                    }
                                }.padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val manifestName = known?.manifest?.name
                                val logo = known?.manifest?.logo
                                val fallback = u.substringAfter("//")
                                Box(
                                    Modifier
                                        .size(MonogramSize)
                                        .clip(MonogramShape)
                                        .background(if (logo != null) Color.Transparent else ThemeSemantics.surfaceRest)
                                        .then(
                                            if (logo ==
                                                null
                                            ) {
                                                Modifier.border(ThemeSpec.Focus.idleWidth, ThemeSemantics.hairline, MonogramShape)
                                            } else {
                                                Modifier
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (logo != null) {
                                        AsyncImage(
                                            model = logo,
                                            contentDescription =
                                                stringResource(
                                                    R.string.settings_logo,
                                                    manifestName?.takeIf { it.isNotBlank() }
                                                        ?: stringResource(R.string.settings_addon),
                                                ),
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        PhosphorIcon(R.drawable.ph_cube, ThemeSemantics.textSecondary, AddonGlyphSize)
                                    }
                                }
                                Spacer(Modifier.width(ThemeSpec.Space.md))
                                Text(
                                    // A manifest may ship a blank name (data, not an absence): fall back to the host.
                                    manifestName?.takeIf { it.isNotBlank() } ?: fallback.take(38),
                                    fontSize = ThemeSpec.Type.body,
                                    color = if (unreachable) ThemeSemantics.danger else ThemeSemantics.textEmphatic,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Text(
                                if (unreachable) {
                                    stringResource(R.string.settings_not_reachable_will_retry_later)
                                } else {
                                    known?.manifest?.description?.takeIf { it.isNotBlank() }
                                        ?: u
                                },
                                fontSize = ThemeSpec.Type.label,
                                color = ThemeSemantics.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = ThemeSpec.Space.xs),
                            )
                            // What this add-on answers for, read from its own manifest `resources`: the protocol's
                            // routing facts rather than the description's claims.
                            known?.manifest?.resourceNames?.takeIf { it.isNotEmpty() }?.let { names ->
                                Text(
                                    stringResource(R.string.addon_serves, names.joinToString(" · ")),
                                    fontSize = ThemeSpec.Type.label,
                                    color = ThemeSemantics.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = ThemeSpec.Space.xs),
                                )
                            }
                            Spacer(Modifier.height(ThemeSpec.Space.sm))
                            val configureUrl = known?.let { StremioClient.configureUrl(u, it.manifest) }
                            if (configureUrl != null) {
                                ActionButton(stringResource(R.string.settings_configure_addon), filled = false) {
                                    AppLauncher.external(ctx, configureUrl)
                                }
                                Spacer(Modifier.height(ThemeSpec.Space.xs))
                            }
                            AddonStatusPill(unreachable = unreachable, focused = focused)
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(InstalledCountTop))
        AddonCollectionsSection(installed) { url ->
            AppPreferences.addons.add(url)
            AddonLibrary.invalidateCollections()
            installed.clear()
            installed.addAll(AddonLibrary.defaultUrls())
            scope.launch { invalidateCatalogRows() }
        }
    }
}

/**
 * The other half of the `addon_catalog` resource: the collections an installed add-on publishes (Cinemeta, the stock
 * add-on, publishes the official and community ones). Read live from those manifests, so nothing here is a list built
 * into the app and an install never offers an add-on its collection does not have.
 */
@Composable
private fun AddonCollectionsSection(
    installed: List<String>,
    onInstall: (String) -> Unit,
) {
    var reading by remember { mutableStateOf(true) }
    var publishes by remember { mutableStateOf(false) }
    var listing by remember { mutableStateOf<List<AddonLibrary.CollectionAddon>?>(null) }

    // Keyed on the installed urls, not the list instance: installing one add-on re-reads the collections.
    LaunchedEffect(installed.toList()) {
        reading = true
        val loaded = suspendRunCatching { AddonLibrary.refresh() }.getOrNull().orEmpty()
        publishes = AddonLibrary.collections(loaded).isNotEmpty()
        listing = if (publishes) suspendRunCatching { AddonLibrary.collectionAddons(loaded) }.getOrNull() else null
        reading = false
    }

    Section(stringResource(R.string.settings_addon_collections))
    Caption(stringResource(R.string.addon_collections_hint))
    when {
        reading -> {
            Caption(stringResource(R.string.addon_reading_collections))
        }

        !publishes -> {
            Caption(stringResource(R.string.addon_no_collection_published))
        }

        listing == null -> {
            Caption(stringResource(R.string.addon_collection_unreadable))
        }

        listing.isNullOrEmpty() -> {
            Caption(stringResource(R.string.addon_collection_all_installed))
        }

        else -> {
            // Bounded: a community collection carries dozens of add-ons and this pane lives inside Settings' own
            // scrolling list. The remainder is counted from the live answer, never silently dropped.
            val shown = listing.orEmpty()
            shown.take(CollectionRows).forEach { entry ->
                CollectionAddonRow(entry) { onInstall(entry.url) }
            }
            if (shown.size > CollectionRows) {
                Caption(stringResource(R.string.addon_collection_more, shown.size - CollectionRows))
            }
        }
    }
}

@Composable
private fun CollectionAddonRow(
    entry: AddonLibrary.CollectionAddon,
    onInstall: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = ThemeSpec.Space.xs)
            .cardSurface(focused)
            .contentFocus()
            .onFocusChanged { focused = it.isFocused }
            .clickableTv { onInstall() }
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                entry.manifest.name.ifBlank { entry.url.substringAfter("//") },
                fontSize = ThemeSpec.Type.body,
                color = ThemeSemantics.textEmphatic,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Version, whether it needs its own setup page first, and the collection that listed it: all from the answer.
            val version = entry.manifest.version.takeIf { it.isNotBlank() }?.let { stringResource(R.string.addon_version, it) }
            val needsSetup =
                entry.manifest.behaviorHints?.configurationRequired == true ||
                    entry.manifest.configurationUrl != null
            Text(
                listOfNotNull(
                    version,
                    stringResource(R.string.addon_needs_setup).takeIf { needsSetup },
                    entry.collection.takeIf { it.isNotBlank() },
                ).joinToString(" · "),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = ThemeSpec.Space.xs),
            )
        }
        Spacer(Modifier.width(ThemeSpec.Space.md))
        Text(
            stringResource(R.string.settings_add),
            fontSize = ThemeSpec.Type.label,
            color = ThemeSemantics.accent,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier =
                Modifier
                    .clip(ThemeSpec.Card.tagShape)
                    .background(ThemeSemantics.accent.copy(alpha = 0.14f))
                    .padding(horizontal = ThemeSpec.Space.sm, vertical = ThemeSpec.Space.xs),
        )
    }
}

/** A status pill for an addon card: unreachable, or a remove affordance that names the OK action on focus. */
@Composable
private fun AddonStatusPill(
    unreachable: Boolean,
    focused: Boolean,
) {
    val label =
        when {
            unreachable -> {
                stringResource(R.string.settings_not_reachable)
            }

            focused -> {
                stringResource(R.string.settings_press_ok_to_remove)
            }

            else -> {
                stringResource(R.string.settings_remove_2)
            }
        }
    val tint = ThemeSemantics.danger
    Text(
        label,
        fontSize = ThemeSpec.Type.label,
        color = tint,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier
                .clip(ThemeSpec.Card.tagShape)
                .background(tint.copy(alpha = 0.14f))
                .padding(horizontal = ThemeSpec.Space.sm, vertical = ThemeSpec.Space.xs),
    )
}

@Composable
fun StreamPickerHost(
    met: StremioClient.Metum,
    onDismiss: () -> Unit,
    initialSeason: Int? = null,
    initialEpisode: Int? = null,
) {
    val isSeries = met.type.equals("series", ignoreCase = true)
    var episodes by remember(met.id) { mutableStateOf<List<StremioClient.Metum.Video>>(emptyList()) }
    var selSeason by remember(met.id) { mutableStateOf(initialSeason ?: 1) }
    var pickedEpisode by remember(met.id) { mutableStateOf<StremioClient.Metum.Video?>(null) }
    var loadingEpisodes by remember(met.id) { mutableStateOf(isSeries) }
    var episodesFailed by remember(met.id) { mutableStateOf(false) }
    var episodesAttempt by remember(met.id) { mutableIntStateOf(0) }

    var streams by remember { mutableStateOf(listOf<StremioClient.StreamTuple>()) }
    var resolving by remember { mutableStateOf(false) }
    var resolveErr by remember { mutableStateOf<String?>(null) }
    var failedAddons by remember { mutableIntStateOf(0) }
    var builtInFailed by remember { mutableStateOf(false) }
    var autoPlayed by remember { mutableStateOf(false) }
    // The last played source's `bingeGroup`: the next episode prefers a stream in the same group.
    var lastBinge by remember { mutableStateOf<String?>(null) }
    // List behaviour: persisted, because a household sets its order and filters once.
    var sort by remember { mutableStateOf(AppPreferences.stream.sort) }
    var resolutions by remember { mutableStateOf(AppPreferences.stream.resolutions) }
    var hdrOnly by remember { mutableStateOf(AppPreferences.stream.hdrOnly) }
    var cachedOnly by remember { mutableStateOf(AppPreferences.stream.cachedOnly) }
    var hiddenSources by remember { mutableStateOf(AppPreferences.stream.hiddenSources) }
    var autoPlay by remember { mutableStateOf(AppPreferences.stream.autoPlay) }
    val filters =
        remember(resolutions, hdrOnly, cachedOnly, hiddenSources) {
            StreamOrdering.Filters(
                resolutions = resolutions,
                hdrOnly = hdrOnly,
                cachedOnly = cachedOnly,
                hiddenSources = hiddenSources,
            )
        }
    val ordered =
        remember(streams, sort, filters) {
            StreamOrdering
                .apply(
                    streams,
                    StreamOrdering.sortOf(sort),
                    filters,
                )
        }
    // List keys are saved in the instance state, so they must be strings; two add-ons can send the same source twice.
    val orderedKeys =
        remember(ordered) {
            val seen = mutableMapOf<String, Int>()
            ordered.map { stream ->
                val id =
                    listOf(
                        stream.addon,
                        stream.name,
                        stream.title,
                        stream.url ?: stream.infoHash ?: stream.externalUrl,
                        stream.filename,
                    ).joinToString("|")
                val copy = (seen[id] ?: 0) + 1
                seen[id] = copy
                "$id#$copy"
            }
        }
    val firstFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    // Matched once per loaded list, off the main thread: a pack holds about a hundred patterns and a title can have hundreds of sources.
    val packBadges by produceState(emptyMap<StremioClient.StreamTuple, List<StreamBadge>>(), streams) {
        val shelf = BadgePacks.current()
        value =
            withContext(Dispatchers.Default) {
                val matcher = shelf.matcher
                if (matcher.isEmpty) emptyMap() else streams.associateWith { matcher.forSource(it.badgeTexts) }
            }
    }

    // The request the list on screen answers (stream id and attempt); until it matches, the sources are loading.
    var answered by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    BackHandler {
        if (isSeries && pickedEpisode != null) {
            pickedEpisode = null
            answered = null
            streams = emptyList()
            resolveErr = null
        } else {
            onDismiss()
        }
    }

    LaunchedEffect(met.id, isSeries, episodesAttempt) {
        if (!isSeries) return@LaunchedEffect
        loadingEpisodes = true
        val read = suspendRunCatching { AddonLibrary.meta("series", met.id) }
        episodesFailed = read.isFailure
        val fetched = read.getOrNull()?.videos.orEmpty()
        episodes =
            fetched
                .filter { (it.season ?: 0) > 0 && (it.episode ?: 0) > 0 }
                .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))
        selSeason = initialSeason ?: episodes.firstOrNull()?.season ?: 1
        if (initialEpisode != null) {
            pickedEpisode = episodes.firstOrNull { it.season == selSeason && it.episode == initialEpisode }
                ?: StremioClient.Metum.Video(season = selSeason, episode = initialEpisode)
        }
        loadingEpisodes = false
    }

    val targetStreamId =
        remember(met.id, isSeries, pickedEpisode) {
            when {
                !isSeries -> met.id
                pickedEpisode == null -> null
                else -> pickedEpisode?.let { it.id.ifBlank { "${met.id}:${it.season}:${it.episode}" } }
            }
        }
    val request = targetStreamId?.let { it to attempt }
    val loading = request != null && answered != request
    val playRef =
        remember(met.id, pickedEpisode) {
            pickedEpisode?.let { "series:${met.id}/${it.season}:${it.episode}" } ?: "stremio:${met.id}"
        }

    // The names TMDB shows: the title, and for a series each episode's own name instead of "Episode 3".
    val tmdbShow by produceState<TmdbTitles.Title?>(null, met.id) {
        value =
            suspendRunCatching {
                TmdbTitles.forImdb(met.id.substringBefore(':'), isSeries)
            }.getOrNull()
    }
    val showName = tmdbShow?.name ?: met.name
    val episodeSeason = pickedEpisode?.season ?: selSeason
    val episodeNames by produceState(emptyMap<Int, String>(), met.id, episodeSeason, isSeries) {
        value =
            if (!isSeries) {
                emptyMap()
            } else {
                suspendRunCatching {
                    TmdbTitles.seasonEpisodes(met.id.substringBefore(':'), episodeSeason)
                }.getOrDefault(emptyMap())
            }
    }
    val epName: (Int?) -> String? = { n -> n?.let { episodeNames[it] } }

    /**
     * Resolve and launch one row; alternates stay as fallbacks if the link dies mid-play. A row that is only a
     * YouTube video plays on the YouTube screen, as Stremio hands `ytId` streams to its YouTube player.
     */
    fun play(s: StremioClient.StreamTuple) {
        if (resolving) return
        s.ytId?.takeIf { s.url == null && s.torrent == null && s.nzbUrl == null }?.let { id ->
            AppLauncher.player(ctx, "https://www.youtube.com/watch?v=$id", s.title ?: met.name, "yt:$id")
            onDismiss()
            return
        }
        s.externalUrl?.takeIf { s.url == null && s.torrent == null && s.nzbUrl == null && s.ytId == null }?.let { link ->
            if (AppLauncher.external(ctx, link)) {
                onDismiss()
            } else {
                resolveErr =
                    resources.getString(R.string.settings_this_source_could_not_be_resolved)
            }
            return
        }
        resolving = true
        resolveErr = null
        scope.launch {
            val url =
                s.url
                    ?: s.nzbUrl?.let { AddonLibrary.resolveNzb(it, s.filename) }
                    ?: s.torrent?.let { AddonLibrary.resolveTorrent(it) }
            resolving = false
            if (url != null) {
                lastBinge = s.bingeGroup
                val ep = pickedEpisode
                val playTitle =
                    ep?.let { e ->
                        "$showName S${e.season}E${e.episode}" + (epName(e.episode) ?: e.title)?.let { " · $it" }.orEmpty()
                    } ?: (tmdbShow?.let { t -> t.year?.let { y -> "${t.name} ($y)" } ?: t.name } ?: s.title ?: met.name)
                AppPreferences.stream.remember(playRef, url, s.infoHash, s.title)
                val alternates =
                    ordered
                        .dropWhile { it !== s }
                        .drop(1)
                        .filter { it.url != null || it.torrent != null || it.nzbUrl != null }
                        .take(4)
                        .map {
                            AlternateSource(it.url, it.torrent, it.nzbUrl, it.filename, it.details)
                        }
                AppLauncher.player(ctx, url, playTitle, playRef, alternates, s.details)
                onDismiss()
            } else {
                resolveErr = resources.getString(R.string.settings_this_source_could_not_be_resolved)
            }
        }
    }

    LaunchedEffect(request) {
        val sid = request?.first ?: return@LaunchedEffect
        resolveErr = null
        // TMDB's name for the title, when a key is set; short wait so a slow lookup never holds the sources up.
        val tmdb =
            withTimeoutOrNull(2_500L) {
                suspendRunCatching {
                    TmdbTitles.forImdb(sid.substringBefore(':'), isSeries)
                }.getOrNull()
            }
        val otherNames = listOfNotNull(met.name.takeIf { tmdb != null && it != tmdb.name }, tmdb?.originalName).distinct()
        val builtIn =
            async {
                // The built-in scrapers look titles up by IMDb id; a kitsu: or other add-on id has none to give them.
                if (!AppPreferences.general.builtInSources || !sid.startsWith("tt")) {
                    return@async Result.success(emptyList<StremioClient.StreamTuple>())
                }
                suspendRunCatching {
                    BuiltInSources.search(
                        ScrapeRequest(
                            imdbId = sid.substringBefore(':'),
                            type = met.type ?: "movie",
                            title = tmdb?.name ?: met.name,
                            year = tmdb?.year ?: yearIn(met.releaseInfo),
                            season = pickedEpisode?.season,
                            episode = pickedEpisode?.episode,
                            aliases = otherNames,
                        ),
                    )
                }
            }
        // Every add-on is asked at once, so one slow server does not hold up the rest; the ones that fail are counted.
        // The free Usenet search runs alongside them, because NZBIndex is often slower than the add-ons.
        val usenetQuery =
            buildList {
                add(tmdb?.name ?: met.name)
                tmdb?.year?.let { add(it) }
                pickedEpisode?.let { add("S%02dE%02d".format(it.season, it.episode)) }
            }.joinToString(" ")
        val (answers, usenetAnswer) =
            coroutineScope {
                val usenet =
                    async {
                        if (AppPreferences.debrid.usenetEnabled && AppPreferences.debrid.torboxToken.isNotBlank()) {
                            suspendRunCatching { UsenetSources.search(usenetQuery) }
                        } else {
                            Result.success(emptyList())
                        }
                    }
                val rows =
                    AddonLibrary
                        .serving("stream", met.type ?: "movie", sid)
                        .map { addon ->
                            async {
                                suspendRunCatching { addon.client.streams(met.type ?: "movie", sid) }
                                    .map { list -> list.map { it.copy(addon = addon.manifest.name) } }
                            }
                        }.map { it.await() }
                rows to usenet.await()
            }
        failedAddons = answers.count { it.isFailure }
        val builtInAnswer = builtIn.await()
        builtInFailed = builtInAnswer.isFailure || usenetAnswer.isFailure
        val out = (answers + builtInAnswer).flatMap { it.getOrDefault(emptyList()) }
        // Release validation: a torrent stream whose release name can be read must
        // belong to this title/episode, or the addon surfaced unrelated junk. Streams
        // with no readable name and direct streams pass untouched (ReleaseTitleMatch).
        // Full addon meta carries alternate titles the catalog entry lacks, which
        // localized release names need ("Il Padrino" for The Godfather).
        // Aliases only widen the match; without them the plain title still matches, so a failed lookup costs nothing.
        val aliases =
            suspendRunCatching { AddonLibrary.meta(met.type ?: "movie", sid.substringBefore(':')) }
                .getOrNull()
                ?.titleAliases()
                .orEmpty()
        val matched =
            out.filter {
                streamMatchesRequest(
                    it,
                    type = met.type,
                    requested = met.name,
                    year = yearIn(met.releaseInfo),
                    season = pickedEpisode?.season,
                    episode = pickedEpisode?.episode,
                    aliases = aliases + otherNames,
                )
            }
        // Debrid rows stay only when a linked provider already holds the torrent —
        // instantly available or finished in the user's own cloud. A row that would
        // first have to download can never resolve from the picker, so it is not offered.
        val hashes = matched.mapNotNull { it.infoHash?.lowercase() }.distinct()
        val tbReady =
            AppPreferences.debrid.torboxToken.takeIf { it.isNotBlank() && hashes.isNotEmpty() }?.let { tok ->
                suspendRunCatching {
                    TorboxClient(tok)
                        .cachedHashes(hashes)
                }.getOrNull()
            }
        RealDebridAuth.ensureFreshOrKeep()
        val rdReady =
            AppPreferences.debrid.debridToken.takeIf { it.isNotBlank() && hashes.isNotEmpty() }?.let { tok ->
                suspendRunCatching {
                    val c =
                        RealDebridClient(tok)
                    // A finished torrent in the user's own cloud plays just as immediately as a fresh instant hit.
                    c.instantHashes(hashes).orEmpty() +
                        c.torrents().filter { it.status == "downloaded" }.mapNotNull { it.hash?.lowercase() }
                }.getOrNull()
            }
        // Both checks failed → unknown, keep the rows rather than wrongly empty the list.
        val baseStreams =
            if (hashes.isEmpty() || (tbReady == null && rdReady == null)) {
                matched
            } else {
                matched
                    .filter { s ->
                        val h = s.infoHash?.lowercase()
                        h == null || tbReady?.contains(h) == true || rdReady?.contains(h) == true
                    }.map { s ->
                        val h = s.infoHash?.lowercase()
                        if (h != null && (tbReady?.contains(h) == true || rdReady?.contains(h) == true)) s.copy(cached = true) else s
                    }
            }
        // Usenet rows were fetched alongside the add-ons; they resolve cached-only through TorBox.
        streams = baseStreams + usenetAnswer.getOrDefault(emptyList())
        answered = request
    }

    LaunchedEffect(targetStreamId) {
        autoPlayed = false
    }

    // Auto-play is opt-in, and only after the list settled: first best source, or the first name
    // matching the configured expression, falling back to the best when nothing matches.
    LaunchedEffect(targetStreamId, loading, ordered, autoPlay) {
        if (loading || resolving || autoPlayed) return@LaunchedEffect
        if (autoPlay == StreamPreferences.AutoPlay.MANUAL) return@LaunchedEffect
        delay(350)
        val regex =
            if (autoPlay == StreamPreferences.AutoPlay.REGEX) {
                AppPreferences.stream.autoPlayRegex.ifBlank { null }
            } else {
                null
            }
        val pick =
            if (regex == null) {
                ordered.firstOrNull()
            } else {
                StreamOrdering
                    .apply(
                        streams,
                        StreamOrdering.Sort.BEST,
                        filters.copy(regex = regex),
                    ).firstOrNull() ?: ordered.firstOrNull()
            }?.let { base ->
                // Stremio bingeGroup: the next episode continues on the same group when one is offered.
                lastBinge
                    ?.let { group -> ordered.firstOrNull { it.bingeGroup == group } }
                    ?: base
            }
        if (pick != null) {
            autoPlayed = true
            play(pick)
        }
    }

    LaunchedEffect(loading, loadingEpisodes, streams.size, pickedEpisode, selSeason) {
        if (!loading && !loadingEpisodes) {
            suspendRunCatching {
                val episodeList = isSeries && pickedEpisode == null
                val hasRows = if (episodeList) episodes.any { it.season == selSeason } else ordered.isNotEmpty()
                // The retry button takes focus itself.
                val offersRetry = !episodeList && streams.isEmpty() && (failedAddons > 0 || builtInFailed)
                // Same entry law as TvDialog: wait frame by frame, since the lazy rows attach after this effect starts.
                if (!(hasRows && firstFocus.awaitFocus()) && !offersRetry) closeFocus.awaitFocus()
            }
        }
    }

    Box(Modifier.fillMaxSize().background(ThemeSemantics.scrimModal).dismissScrim { onDismiss() }, contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .swallowTaps()
                .trapFocus()
                .widthIn(
                    max = DetailMaxWidth,
                ).fillMaxWidth()
                .floatingPane(
                    RoundedCornerShape(ThemeSpec.Card.cornerLg),
                    fill = ThemeSemantics.surfaceModal.compositeOver(ThemeSemantics.stage),
                ).padding(ThemeSpec.Space.xl * 2),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (met.poster !=
                    null
                ) {
                    AsyncImage(
                        model = met.poster,
                        contentDescription = stringResource(R.string.settings_poster, met.name),
                        modifier = Modifier.size(DetailPosterWidth, DetailPosterHeight).clip(RoundedCornerShape(ThemeSpec.Card.corner)),
                    )
                }
                Spacer(Modifier.width(ThemeSpec.Space.md))
                Column {
                    val headerTitle =
                        pickedEpisode?.let { ep ->
                            "$showName · S${ep.season}E${ep.episode}" +
                                (epName(ep.episode)?.let { " · $it" } ?: ep.title?.let { " · $it" }.orEmpty())
                        } ?: showName
                    Text(
                        headerTitle,
                        fontSize = ThemeSpec.Type.title,
                        color = ThemeSemantics.textEmphatic,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = ThemeSpec.Space.xs)) {
                        met.imdbRating?.let {
                            Text(
                                it,
                                fontSize = ThemeSpec.Type.meta,
                                color = ThemeSemantics.accentBright,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(ThemeSpec.Space.cozy))
                        }
                        met.releaseInfo?.let {
                            Text(
                                it,
                                fontSize = ThemeSpec.Type.meta,
                                color = ThemeSemantics.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        met.runtime?.let {
                            Text(
                                "  ·  $it",
                                fontSize = ThemeSpec.Type.meta,
                                color = ThemeSemantics.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                var closeFocused by remember { mutableStateOf(false) }
                Text(
                    stringResource(R.string.settings_close),
                    fontSize = ThemeSpec.Type.label,
                    fontWeight = FontWeight.Black,
                    color = if (closeFocused) ThemeSemantics.textEmphatic else ThemeSemantics.textSecondary,
                    fontFamily = ThemeSpec.Font.broadcast,
                    modifier =
                        Modifier
                            .focusRequester(closeFocus)
                            .cardSurface(closeFocused, ThemeSpec.Focus.liftCompact)
                            .onFocusChanged { closeFocused = it.isFocused }
                            .clickableTv { onDismiss() }
                            .padding(ThemeSpec.Space.sm),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(ThemeSpec.Space.md))
            Box(Modifier.fillMaxWidth().height(ThemeSpec.Space.hair).background(ThemeSemantics.hairline))

            // List controls: order, resolution, visual/cache filters, source scope and auto-play.
            // Every pick persists, so the next picker opens the way this one was left.
            LazyRow(
                Modifier.restoreRowFocus().padding(vertical = ThemeSpec.Space.sm),
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
            ) {
                item(key = "sort") {
                    FilterChip(
                        stringResource(R.string.settings_sort, sort.name.lowercase().replace('_', ' ')),
                        sort != StreamPreferences.Sort.BEST,
                    ) {
                        val next =
                            StreamPreferences.Sort.entries.let { values ->
                                values[(values.indexOf(sort) + 1) % values.size]
                            }
                        sort = next
                        AppPreferences.stream.sort = next
                    }
                }
                items(listOf("2160p", "1080p", "720p", "SD"), key = { "res:$it" }) { res ->
                    FilterChip(res, res in resolutions) {
                        resolutions = if (res in resolutions) resolutions - res else resolutions + res
                        AppPreferences.stream.resolutions = resolutions
                    }
                }
                item(key = "hdr") {
                    FilterChip("HDR/DV", hdrOnly) {
                        hdrOnly = !hdrOnly
                        AppPreferences.stream.hdrOnly = hdrOnly
                    }
                }
                item(key = "cached") {
                    FilterChip(stringResource(R.string.settings_cached), cachedOnly) {
                        cachedOnly = !cachedOnly
                        AppPreferences.stream.cachedOnly =
                            cachedOnly
                    }
                }
                item(key = "sources") {
                    val sources = remember(streams) { streams.mapNotNull { it.addon }.distinct().sorted() }
                    FilterChip(stringResource(R.string.settings_sources), hiddenSources.isNotEmpty()) {
                        TvDialogs.multiChoice(
                            resources.getString(R.string.settings_sources_2),
                            sources,
                            selected = sources.indices.filter { sources[it] !in hiddenSources }.toSet(),
                        ) { shown ->
                            // Sources this title does not offer keep whatever the viewer set for them elsewhere.
                            hiddenSources = hiddenSources - sources.toSet() + sources.filterIndexed { i, _ -> i !in shown }
                            AppPreferences.stream.hiddenSources = hiddenSources
                        }
                    }
                }
                item(key = "auto") {
                    FilterChip(
                        stringResource(R.string.settings_auto) +
                            when (autoPlay) {
                                StreamPreferences.AutoPlay.MANUAL -> stringResource(R.string.settings_off)
                                StreamPreferences.AutoPlay.FIRST -> stringResource(R.string.settings_first)
                                StreamPreferences.AutoPlay.REGEX -> stringResource(R.string.settings_match)
                            },
                        autoPlay != StreamPreferences.AutoPlay.MANUAL,
                    ) {
                        autoPlay =
                            StreamPreferences.AutoPlay.entries.let { values ->
                                values[(values.indexOf(autoPlay) + 1) % values.size]
                            }
                        AppPreferences.stream.autoPlay = autoPlay
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(ThemeSpec.Space.hair).background(ThemeSemantics.hairline))

            if (resolving) {
                Text(
                    stringResource(R.string.addon_resolving_debrid),
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.accent,
                    modifier = Modifier.padding(top = ThemeSpec.Space.sm),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            resolveErr?.let {
                Text(
                    it,
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.danger,
                    modifier = Modifier.padding(top = ThemeSpec.Space.sm),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(ThemeSpec.Space.cozy))
            val last =
                remember(playRef, streams.size) {
                    AppPreferences.stream.lastLink(playRef)?.takeIf { AppPreferences.stream.reuseLastLink }
                }
            when {
                // Loading stays a one-line loader: the picker keeps its own frame, and a page skeleton would not fit under its header.
                isSeries && pickedEpisode == null && loadingEpisodes -> {
                    Text(
                        stringResource(R.string.addon_loading_episodes),
                        fontSize = ThemeSpec.Type.meta,
                        color = ThemeSemantics.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                isSeries && pickedEpisode == null && episodesFailed -> {
                    EmptyState(
                        stringResource(R.string.detail_episodes_failed),
                        actionLabel = stringResource(R.string.catalog_retry),
                        onAction = {
                            // The button leaves with the message while it loads, so focus moves to Close first.
                            closeFocus.tryFocus()
                            episodesAttempt++
                        },
                    )
                }

                isSeries && pickedEpisode == null && episodes.isEmpty() -> {
                    EmptyState(
                        stringResource(R.string.addon_no_episodes),
                    )
                }

                isSeries && pickedEpisode == null -> {
                    val seasonNums = remember(episodes) { episodes.mapNotNull { it.season }.distinct().sorted() }
                    LazyRow(Modifier.restoreRowFocus(), horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                        items(seasonNums, key = { it }) { sn ->
                            SubNavTab("S$sn", selSeason == sn) { selSeason = sn }
                        }
                    }
                    Spacer(Modifier.height(ThemeSpec.Space.cozy))
                    val seasonEps = remember(episodes, selSeason) { episodes.filter { it.season == selSeason } }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.heightIn(min = EpisodeGridMinHeight),
                        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
                        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
                    ) {
                        items(seasonEps.size, key = { seasonEps[it].id.ifBlank { "$selSeason:$it" } }) { idx ->
                            val ep = seasonEps[idx]
                            var focused by remember { mutableStateOf(false) }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .then(if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier)
                                    .cardSurface(focused)
                                    .onFocusChanged { focused = it.isFocused }
                                    .clickableTv { pickedEpisode = ep }
                                    .padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.cozy),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "E${ep.episode}",
                                    fontSize = ThemeSpec.Type.meta,
                                    color = ThemeSemantics.accent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(EpisodeNumberWidth),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    epName(ep.episode) ?: ep.title ?: stringResource(R.string.settings_episode, ep.episode.toString()),
                                    fontSize = ThemeSpec.Type.meta,
                                    color = ThemeSemantics.textEmphatic,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (focused) PhosphorIcon(R.drawable.ph_caret_right, ThemeSemantics.accent, TagIconSize)
                            }
                        }
                    }
                }

                loading -> {
                    Text(
                        stringResource(R.string.addon_resolving_sources),
                        fontSize = ThemeSpec.Type.meta,
                        color = ThemeSemantics.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                streams.isEmpty() -> {
                    val silent =
                        listOfNotNull(
                            failedAddons.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.settings_addons_silent, it, it) },
                            stringResource(R.string.addon_builtin_silent).takeIf { builtInFailed },
                        ).joinToString(" ").ifEmpty { null }
                    EmptyState(
                        stringResource(R.string.addon_no_sources),
                        hint = silent,
                        actionLabel = if (silent != null) stringResource(R.string.catalog_retry) else null,
                        onAction = {
                            // The button leaves with the list while it loads, so focus moves to Close first.
                            closeFocus.tryFocus()
                            attempt++
                        },
                    )
                }

                ordered.isEmpty() -> {
                    EmptyState(
                        stringResource(R.string.settings_no_source_matches_these_filters),
                        hint = stringResource(R.string.settings_widen_the_resolution_hdr_or_cached),
                    )
                }

                else -> {
                    LazyColumn(modifier = Modifier.heightIn(min = StreamListMinHeight)) {
                        last?.let { l ->
                            item(key = "last-link") {
                                StreamRow(
                                    stream =
                                        StremioClient.StreamTuple(
                                            title = l.title ?: stringResource(R.string.settings_last_used_source),
                                            url = l.url,
                                            infoHash = l.infoHash,
                                            addon = stringResource(R.string.settings_last_used),
                                        ),
                                    focusedModifier = if (ordered.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
                                    onPlay = { play(it) },
                                    packBadges = emptyList(),
                                )
                            }
                        }
                        items(ordered.size, key = { orderedKeys[it] }) { i ->
                            val s = ordered[i]
                            StreamRow(
                                stream = s,
                                focusedModifier = if (i == 0 && last == null) Modifier.focusRequester(firstFocus) else Modifier,
                                onPlay = { play(it) },
                                packBadges = packBadges[s].orEmpty(),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One parsed tag on a [StreamRow]: cached in the accent with its bolt, seeders with the people glyph, a quality fact as text. */
@Composable
private fun StreamTagChip(tag: StreamOrdering.Tag) {
    val cached = tag == StreamOrdering.Tag.Cached
    val ink = if (cached) ThemeSemantics.accent else ThemeSemantics.textEmphatic
    val (icon, text) =
        when (tag) {
            StreamOrdering.Tag.Cached -> R.drawable.ph_lightning to stringResource(R.string.settings_cached)
            is StreamOrdering.Tag.Seeders -> R.drawable.ph_users to tag.count.toString()
            is StreamOrdering.Tag.Fact -> null to tag.text
        }
    Row(
        Modifier
            .background(
                if (cached) ThemeSemantics.accent.copy(alpha = 0.18f) else ThemeSemantics.hairline,
                ThemeSpec.Card.tagShape,
            ).padding(horizontal = ThemeSpec.Space.sm, vertical = ThemeSpec.Space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
    ) {
        val label = if (tag is StreamOrdering.Tag.Seeders) stringResource(R.string.settings_seeders) else null
        if (icon != null) PhosphorIcon(icon, ink, TagIconSize, label = label)
        Text(
            text,
            fontSize = ThemeSpec.Type.label,
            fontWeight = if (cached) FontWeight.Black else FontWeight.SemiBold,
            color = ink,
            maxLines = 1,
        )
    }
}

/** The glyph on a [StreamTagChip], sized to its label text. */
private val TagIconSize = 14.dp
/** Collection rows drawn inline; a longer list is counted rather than drawn into the settings list. */
private const val CollectionRows = 10

private val AddonGlyphSize = 22.dp
private val MonogramShape = RoundedCornerShape(ThemeSpec.Card.cornerSm)
private val MonogramSize = 40.dp
private val DetailMaxWidth = 960.dp - ThemeSpec.Safe.horizontal * 2
private val DetailPosterWidth = 74.dp
private val DetailPosterHeight = 106.dp
private val InstalledCountTop = 30.dp
private val EpisodeGridMinHeight = 330.dp
private val EpisodeNumberWidth = 46.dp
private val StreamListMinHeight = 380.dp
private val StreamBarWidth = 4.dp
private val StreamBarHeight = 36.dp

/** One resolvable source row: kind, name, parsed tags and the community badge set, all on one focusable line. */
@Composable
private fun StreamRow(
    stream: StremioClient.StreamTuple,
    focusedModifier: Modifier,
    onPlay: (StremioClient.StreamTuple) -> Unit,
    packBadges: List<StreamBadge>,
) {
    var focused by remember { mutableStateOf(false) }
    val tags =
        remember(stream) {
            StreamOrdering.tags(stream)
        }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(focusedModifier)
                .listRow(focused)
                .onFocusChanged { focused = it.isFocused }
                .clickableTv { onPlay(stream) }
                .padding(end = ThemeSpec.Space.cozy, top = ThemeSpec.Space.sm, bottom = ThemeSpec.Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(StreamBarWidth)
                    .height(StreamBarHeight)
                    .background(if (focused) ThemeSemantics.accent else Color.Transparent),
            )
            Spacer(Modifier.width(ThemeSpec.Space.cozy))
            Text(
                if (stream.url != null) stringResource(R.string.settings_web) else stringResource(R.string.settings_debrid),
                fontSize = ThemeSpec.Type.label,
                fontWeight = FontWeight.Black,
                color = ThemeSemantics.accent,
                modifier =
                    Modifier
                        .background(ThemeSemantics.accent.copy(alpha = 0.14f), ThemeSpec.Card.tagShape)
                        .padding(horizontal = ThemeSpec.Space.sm, vertical = ThemeSpec.Space.xs),
                maxLines = 1,
            )
            Spacer(Modifier.width(ThemeSpec.Space.cozy))
            Column(Modifier.weight(1f)) {
                Text(
                    stream.title ?: stream.name ?: stringResource(R.string.settings_unnamed_source),
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.textEmphatic,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(Modifier.padding(vertical = ThemeSpec.Space.xs), horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                    tags.take(7).forEach { StreamTagChip(it) }
                }
                if (packBadges.isNotEmpty()) StreamBadgeRow(packBadges, Modifier.padding(bottom = ThemeSpec.Space.xs))
                listOfNotNull(stream.addon, stream.description?.takeIf { it != stream.title })
                    .distinct()
                    .joinToString(" · ")
                    .takeIf { it.isNotBlank() }
                    ?.let {
                        Text(
                            it,
                            fontSize = ThemeSpec.Type.label,
                            color = ThemeSemantics.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
            }
            if (focused) PhosphorIcon(R.drawable.ph_play, ThemeSemantics.accent, TagIconSize)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(ThemeSemantics.hairline))
    }
}
