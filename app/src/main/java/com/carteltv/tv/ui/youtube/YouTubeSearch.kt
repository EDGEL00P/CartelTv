package com.carteltv.tv.ui.youtube

import android.app.Activity
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.youtube.YouTubeCatalog
import com.carteltv.tv.data.youtube.YouTubeChannel
import com.carteltv.tv.data.youtube.YouTubeDuration
import com.carteltv.tv.data.youtube.YouTubeItem
import com.carteltv.tv.data.youtube.YouTubeLibrary
import com.carteltv.tv.data.youtube.YouTubePlaylist
import com.carteltv.tv.data.youtube.YouTubeSearchFilters
import com.carteltv.tv.data.youtube.YouTubeSearchSort
import com.carteltv.tv.data.youtube.YouTubeSearchType
import com.carteltv.tv.data.youtube.YouTubeShort
import com.carteltv.tv.data.youtube.YouTubeUploadDate
import com.carteltv.tv.data.youtube.YouTubeVideo
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.FilterChip
import com.carteltv.tv.ui.components.FocusMemoryStore
import com.carteltv.tv.ui.components.TvTextField
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.combinedClickableNoIndication
import com.carteltv.tv.ui.components.keyFocusTarget
import com.carteltv.tv.ui.components.listRow
import com.carteltv.tv.ui.components.listRowDim
import com.carteltv.tv.ui.components.rememberKeyFocusRegistry
import com.carteltv.tv.ui.components.restoreKeyFocus
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.components.shimmer
import com.carteltv.tv.ui.nav.PageChipRow
import com.carteltv.tv.ui.nav.ShellStart
import com.carteltv.tv.ui.nav.ShellTop
import com.carteltv.tv.ui.player.PlayerGlyph
import com.carteltv.tv.ui.player.PlayerGlyphIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.voice.SearchPrefill
import com.carteltv.tv.voice.VoiceEngine
import kotlinx.coroutines.delay

/**
 * Search: the field, then YouTube's completions while typing (the recent searches while blank), the filters, and one
 * row per result. Results follow the typing, as on the house Search page.
 */
@Composable
internal fun YouTubeSearch(
    browse: YouTubeBrowseState,
    savedIds: Set<String>,
    libTick: Int,
    entry: FocusRequester,
    actions: YouTubeActions,
) {
    val feed = browse.search
    // Where Down leaves the chips: the type row below them, which the nearest-target search skips.
    val typeEntry = remember { FocusRequester() }
    val zone = YouTubeView.Search.zone
    val typed = rememberTextFieldState(browse.query)
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    val text = typed.text.toString().trim()
    val recents = remember(libTick, feed.key) { YouTubeLibrary.searches() }
    val results = remember(feed.items) { feed.items.distinctBy { it.key } }
    // Asked after a pause in the typing, so a word is not fetched once per key.
    LaunchedEffect(text) {
        if (text.length < MIN_QUERY) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(TYPING_PAUSE_MS)
        browse.search(text)
        suggestions = YouTubeCatalog.suggestions(text).orEmpty().filterNot { it.equals(text, ignoreCase = true) }
    }

    fun searchNow(q: String) {
        typed.setTextAndPlaceCursorAtEnd(q)
        browse.search(q)
        browse.noteSearch()
    }

    // A filter picked mid-typing searches the field's words, not the query fetched before the pause.
    fun applyFilter(filters: YouTubeSearchFilters) {
        browse.filter(filters, text.takeIf { it.length >= MIN_QUERY } ?: browse.query)
    }

    // The YouTube screen points SearchPrefill here while this page is on top; a spoken query fills the field.
    LaunchedEffect(SearchPrefill.pending) {
        val spoken = SearchPrefill.pending ?: return@LaunchedEffect
        SearchPrefill.pending = null
        searchNow(spoken)
    }

    // A search the viewer acts on goes into the recent searches; a pause in the typing does not.
    val pick =
        remember(actions) {
            ResultActions(
                play = { v, list ->
                    browse.noteSearch()
                    actions.play(v, list)
                },
                playShorts = {
                    browse.noteSearch()
                    actions.playShorts(it)
                },
                open = {
                    browse.noteSearch()
                    actions.open(it)
                },
                menu = actions.menu,
            )
        }

    val chips = (if (text.isEmpty()) recents else suggestions).distinct()
    val showFilters = text.isNotEmpty()
    val refine = showFilters && browse.filters.type.refinable
    // Below the query floor nothing is asked for, so nothing is shown: older results must not read as this query's.
    val showResults = text.length >= MIN_QUERY
    // The rows above the results, so a remembered result is scrolled to by its place in the column.
    val headRows = 1 + (if (chips.isNotEmpty()) 1 else 0) + (if (showFilters) 1 else 0) + (if (refine) 1 else 0)

    val listState = rememberLazyListState()
    val registry = rememberKeyFocusRegistry()
    LaunchedEffect(Unit) {
        val keys = if (showResults) results.map { it.key } else emptyList()
        if (!restoreKeyFocus(zone, keys, registry) { listState.scrollToItem(headRows + it) }) entry.awaitFocus()
    }
    // Back on the field or the chips, the viewer is no longer on a result to come back to.
    val leavesResults = Modifier.onFocusChanged { if (it.hasFocus) FocusMemoryStore.clear(zone) }

    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding =
            PaddingValues(
                start = ShellStart,
                end = ThemeSpec.Safe.horizontal,
                top = ShellTop + ThemeSpec.Space.sm,
                bottom = ListFoot,
            ),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        item(key = "field") {
            val context = LocalContext.current
            TvTextField(
                state = typed,
                modifier = leavesResults,
                hint = stringResource(R.string.youtube_search_hint),
                label = stringResource(R.string.nav_search),
                phoneLabel = stringResource(R.string.youtube_search_phone),
                requester = entry,
                clearable = true,
                onVoice = { (context as? Activity)?.let { VoiceEngine.toggle(it) } },
                onKeyboardAction = { if (text.isNotEmpty()) searchNow(text) },
            )
        }
        if (chips.isNotEmpty()) {
            item(key = "chips") {
                Column(leavesResults) {
                    if (text.isEmpty()) {
                        Text(
                            stringResource(R.string.youtube_recent_searches),
                            fontSize = ThemeSpec.Type.meta,
                            color = YouTubeDim,
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = ThemeSpec.Space.sm),
                        )
                    }
                    PageChipRow(gutter = 0.dp) {
                        items(chips, key = { it }) { q ->
                            FilterChip(
                                q,
                                selected = false,
                                modifier = if (showFilters) Modifier.focusProperties { down = typeEntry } else Modifier,
                            ) { searchNow(q) }
                        }
                    }
                }
            }
        }
        if (showFilters) {
            item(key = "types") {
                Row(leavesResults.restoreRowFocus(typeEntry), horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                    YouTubeSearchType.entries.forEach { t ->
                        FilterChip(
                            stringResource(t.labelRes),
                            browse.filters.type == t,
                            modifier =
                                if (browse.filters.type == t) {
                                    Modifier.focusRequester(typeEntry)
                                } else {
                                    Modifier
                                },
                        ) { applyFilter(browse.filters.ofType(t)) }
                    }
                }
            }
        }
        if (refine) {
            item(key = "refine") { RefineRow(browse.filters, leavesResults, ::applyFilter) }
        }
        if (showResults) {
            resultRows(results, savedIds, registry, zone, pick)
            if (results.isNotEmpty() && feed.hasMore) {
                item(key = "more") {
                    LaunchedEffect(results.size) { feed.loadMore() }
                    SkeletonRow()
                }
            }
        }
        item(key = "state") {
            val settled = text == browse.query.trim()
            when {
                text.isEmpty() -> {
                    if (recents.isEmpty()) {
                        EmptyState(
                            stringResource(R.string.youtube_search_prompt),
                            hint = stringResource(R.string.youtube_search_type_hint),
                        )
                    }
                }

                results.isNotEmpty() || text.length < MIN_QUERY -> {
                    Unit
                }

                !settled || feed.status == FeedStatus.IDLE || feed.status == FeedStatus.LOADING -> {
                    SkeletonResults()
                }

                // No Retry button: one would take focus off the field mid-word. Done on the field asks again.
                feed.status == FeedStatus.FAILED -> {
                    EmptyState(stringResource(R.string.youtube_search_failed))
                }

                else -> {
                    EmptyState(stringResource(R.string.youtube_no_results, text), hint = stringResource(R.string.youtube_search_try_fewer))
                }
            }
        }
    }
}

/** What a result row does, with the search noted first. */
private class ResultActions(
    val play: (YouTubeVideo, List<YouTubeVideo>) -> Unit,
    val playShorts: (List<YouTubeShort>) -> Unit,
    val open: (YouTubeView) -> Unit,
    val menu: (YouTubeVideo) -> Unit,
)

private fun LazyListScope.resultRows(
    results: List<YouTubeItem>,
    savedIds: Set<String>,
    registry: MutableMap<String, FocusRequester>,
    zone: String,
    actions: ResultActions,
) {
    val videos = results.filterIsInstance<YouTubeVideo>()
    val shorts = results.filterIsInstance<YouTubeShort>()
    items(results, key = { RESULT_KEY_PREFIX + it.key }, contentType = { it::class }) { item ->
        val target = Modifier.keyFocusTarget(registry, zone, item.key)
        when (item) {
            is YouTubeVideo -> VideoRow(item, item.videoId in savedIds, target, { actions.play(item, videos) }, { actions.menu(item) })
            is YouTubeShort -> ShortRow(item, target) { actions.playShorts(shorts.dropWhile { it.videoId != item.videoId }) }
            is YouTubePlaylist -> PlaylistRow(item, target) { actions.open(YouTubeView.Playlist(item.id, item.title)) }
            is YouTubeChannel -> ChannelRow(item, target) { actions.open(YouTubeView.Channel(item.id, item.name)) }
        }
    }
}

/** Upload date, length and order: one pick list, the three groups set apart. */
@Composable
private fun RefineRow(
    filters: YouTubeSearchFilters,
    modifier: Modifier,
    onFilter: (YouTubeSearchFilters) -> Unit,
) {
    PageChipRow(modifier, gutter = 0.dp) {
        items(YouTubeUploadDate.entries, key = { "uploaded:${it.name}" }) { u ->
            FilterChip(stringResource(u.labelRes), filters.uploaded == u, compact = true) { onFilter(filters.copy(uploaded = u)) }
        }
        item(key = "gap:length") { GroupGap() }
        items(YouTubeDuration.entries, key = { "length:${it.name}" }) { d ->
            FilterChip(stringResource(d.labelRes), filters.duration == d, compact = true) { onFilter(filters.copy(duration = d)) }
        }
        item(key = "gap:sort") { GroupGap() }
        items(YouTubeSearchSort.entries, key = { "sort:${it.name}" }) { s ->
            FilterChip(stringResource(s.labelRes), filters.sort == s, compact = true) { onFilter(filters.copy(sort = s)) }
        }
    }
}

@Composable
private fun GroupGap() {
    Spacer(Modifier.width(ThemeSpec.Space.xl))
}

// ── Rows ──

/** How a row's picture is framed: a video frame, a Short's portrait or a channel's face. */
private enum class ResultArt {
    WIDE,
    PORTRAIT,
    AVATAR,
}

@Composable
private fun VideoRow(
    v: YouTubeVideo,
    saved: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onMenu: () -> Unit,
) {
    val corner = if (v.isLive) stringResource(R.string.common_live) else v.duration
    ResultRow(ResultArt.WIDE, v.thumb, v.title, modifier, onClick, onMenu, badge = corner, live = v.isLive) { dim ->
        ChannelByline(v, dim, ThemeSpec.Type.meta)
        remember(v) { uploadLine(v) }?.let { MetaLine(it, dim) }
        if (saved) {
            Box(Modifier.padding(top = ThemeSpec.Space.sm)) { PlayerGlyphIcon(PlayerGlyph.BOOKMARK_ON, YouTubeBrass, SavedMarkSize) }
        }
    }
}

@Composable
private fun ShortRow(
    s: YouTubeShort,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    ResultRow(ResultArt.PORTRAIT, s.thumb, s.title ?: stringResource(R.string.youtube_kind_shorts), modifier, onClick) { dim ->
        val meta = listOfNotNull(s.channel, s.viewsText).joinToString(META_SEPARATOR)
        if (meta.isNotEmpty()) MetaLine(meta, dim)
    }
}

@Composable
private fun PlaylistRow(
    p: YouTubePlaylist,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    ResultRow(ResultArt.WIDE, p.thumb, p.title, modifier, onClick, badge = p.videoCount) { dim ->
        MetaLine(stringResource(R.string.youtube_playlist), dim)
        p.owner?.let { MetaLine(it, dim) }
    }
}

@Composable
private fun ChannelRow(
    c: YouTubeChannel,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    ResultRow(ResultArt.AVATAR, c.avatar, c.name, modifier, onClick) { dim ->
        val meta = listOfNotNull(c.handle, c.subscribers).joinToString(META_SEPARATOR)
        if (meta.isNotEmpty()) MetaLine(meta, dim)
    }
}

/** One result: its picture in a slot every row shares, so the titles line up whatever the kind. */
@Composable
private fun ResultRow(
    art: ResultArt,
    image: String?,
    title: String,
    modifier: Modifier,
    onClick: () -> Unit,
    onMenu: (() -> Unit)? = null,
    badge: String? = null,
    live: Boolean = false,
    lines: @Composable (dim: Color) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier
            .fillMaxWidth()
            .listRow(focused, pressed)
            .combinedClickableNoIndication(interactionSource = interaction, onLongClick = onMenu, onClick = onClick)
            .padding(ThemeSpec.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg),
    ) {
        Box(Modifier.size(ArtWidth, ArtHeight), contentAlignment = Alignment.Center) {
            when (art) {
                ResultArt.WIDE -> CardArtwork(image, title, Modifier.fillMaxSize().clip(ArtShape))
                ResultArt.PORTRAIT -> CardArtwork(image, title, Modifier.fillMaxHeight().aspectRatio(PORTRAIT_RATIO).clip(ArtShape))
                ResultArt.AVATAR -> CardArtwork(image, title, Modifier.size(AvatarSize).clip(CircleShape))
            }
            badge?.let { ArtBadge(it, live) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
            Text(
                title,
                fontSize = ThemeSpec.Type.body,
                fontWeight = FontWeight.Medium,
                color = ThemeSemantics.textEmphatic,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            lines(listRowDim(focused))
        }
    }
}

/** A duration, a count or LIVE, in the frame's corner; LIVE wears the house live colour. */
@Composable
private fun BoxScope.ArtBadge(
    text: String,
    live: Boolean,
) {
    Text(
        text,
        fontSize = ThemeSpec.Type.label,
        fontWeight = FontWeight.Bold,
        color = ThemeSemantics.textEmphatic,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier
                .align(Alignment.BottomEnd)
                .padding(ThemeSpec.Space.sm)
                .background(if (live) ThemeSemantics.live else ThemeSemantics.scrimChip, RoundedCornerShape(ThemeSpec.Card.cornerSm))
                .padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.xs),
    )
}

@Composable
private fun MetaLine(
    text: String,
    color: Color,
) {
    Text(text, fontSize = ThemeSpec.Type.micro, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Results on their way in: rows in the shape they arrive in, under one shared sweep. */
@Composable
private fun SkeletonResults() {
    Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) { repeat(SKELETON_ROWS) { SkeletonRow() } }
}

@Composable
private fun SkeletonRow() {
    val block = Modifier.clip(RoundedCornerShape(ThemeSpec.Card.cornerSm)).background(ThemeSemantics.surfaceRaised)
    Row(
        Modifier.fillMaxWidth().shimmer().padding(ThemeSpec.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg),
    ) {
        Box(Modifier.size(ArtWidth, ArtHeight).clip(ArtShape).background(ThemeSemantics.surfaceRaised))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
            Box(Modifier.fillMaxWidth(TITLE_BLOCK).height(SkeletonTitle).then(block))
            Box(Modifier.fillMaxWidth(META_BLOCK).height(SkeletonMeta).then(block))
        }
    }
}

// ── Filters ──

/** Upload date, length and order apply to videos; a search for Shorts, channels or playlists drops them. */
private val YouTubeSearchType.refinable: Boolean
    get() = this == YouTubeSearchType.ALL || this == YouTubeSearchType.VIDEOS || this == YouTubeSearchType.LIVE

private fun YouTubeSearchFilters.ofType(type: YouTubeSearchType): YouTubeSearchFilters =
    if (type.refinable) copy(type = type) else YouTubeSearchFilters(type = type)

@get:StringRes
private val YouTubeSearchType.labelRes: Int
    get() =
        when (this) {
            YouTubeSearchType.ALL -> R.string.youtube_kind_all
            YouTubeSearchType.VIDEOS -> R.string.youtube_kind_videos
            YouTubeSearchType.SHORTS -> R.string.youtube_kind_shorts
            YouTubeSearchType.LIVE -> R.string.youtube_kind_live
            YouTubeSearchType.CHANNELS -> R.string.youtube_kind_channels
            YouTubeSearchType.PLAYLISTS -> R.string.youtube_kind_playlists
        }

@get:StringRes
private val YouTubeUploadDate.labelRes: Int
    get() =
        when (this) {
            YouTubeUploadDate.ANY -> R.string.youtube_uploaded_any
            YouTubeUploadDate.TODAY -> R.string.youtube_uploaded_today
            YouTubeUploadDate.WEEK -> R.string.youtube_uploaded_week
            YouTubeUploadDate.MONTH -> R.string.youtube_uploaded_month
            YouTubeUploadDate.YEAR -> R.string.youtube_uploaded_year
        }

@get:StringRes
private val YouTubeDuration.labelRes: Int
    get() =
        when (this) {
            YouTubeDuration.ANY -> R.string.youtube_length_any
            YouTubeDuration.UNDER_FOUR -> R.string.youtube_length_under_four
            YouTubeDuration.FOUR_TO_TWENTY -> R.string.youtube_length_four_to_twenty
            YouTubeDuration.OVER_TWENTY -> R.string.youtube_length_over_twenty
        }

@get:StringRes
private val YouTubeSearchSort.labelRes: Int
    get() =
        when (this) {
            YouTubeSearchSort.RELEVANCE -> R.string.youtube_sort_relevance
            YouTubeSearchSort.POPULARITY -> R.string.youtube_sort_popularity
        }

/** Below this many letters a query is still being typed. */
private const val MIN_QUERY = 2
private const val TYPING_PAUSE_MS = 450L
private const val RESULT_KEY_PREFIX = "result:"
private const val PORTRAIT_RATIO = 9f / 16f
private const val SKELETON_ROWS = 4
private const val TITLE_BLOCK = 0.6f
private const val META_BLOCK = 0.35f

private val ArtWidth = 220.dp
private val ArtHeight = 124.dp
private val AvatarSize = 96.dp
private val ArtShape = RoundedCornerShape(ThemeSpec.Card.corner)
private val SavedMarkSize = 22.dp
private val SkeletonTitle = 18.dp
private val SkeletonMeta = 14.dp

/** Room under the last row, so it scrolls clear of the screen's foot. */
private val ListFoot = 90.dp
