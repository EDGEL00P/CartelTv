package com.carteltv.tv.ui.youtube

import androidx.annotation.DrawableRes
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.PageError
import com.carteltv.tv.ui.components.TileProgress
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.combinedClickableNoIndication
import com.carteltv.tv.ui.components.keyFocusTarget
import com.carteltv.tv.ui.components.rememberKeyFocusRegistry
import com.carteltv.tv.ui.components.restoreKeyFocus
import com.carteltv.tv.ui.components.shimmer
import com.carteltv.tv.ui.nav.MenuKeyHub
import com.carteltv.tv.ui.nav.ShellStart
import com.carteltv.tv.ui.nav.ShellTop
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusRing
import com.carteltv.tv.ui.theme.focusScaleState

/*
 * YouTube's own browse face.
 *
 * The rest of the app browses through the deck: one picked title's art behind a hero, poster shelves under it.
 * YouTube is a crate of clips instead — a grid of 16:9 frames, each with the channel's face, a two-line title and
 * the clip's views and age beneath the frame, with section heads between the runs. That is the shape people know,
 * so it is the shape this file draws.
 *
 * Every colour, size, radius, gap and spring comes from ui/theme, so the grid is not a fixed YouTube skin: each
 * theme preset repaints it. Nothing here is YouTube's red or a hard-coded dark.
 */

/** Which frame a tile's art takes: a clip, a Short, or a channel's face. */
internal enum class TileFace(
    /** The art's aspect: a clip's frame, a Short's portrait, a channel's face. */
    val ratio: Float,
) {
    VIDEO(16f / 9f),
    PORTRAIT(9f / 16f),
    AVATAR(1f),
}

/**
 * One thing on a YouTube page in YouTube's own arrangement: the art and its marks, then the channel's face, the
 * title and the numbers. [play] is what the tile's Select press does; [menu] is its long press and the Menu key.
 */
internal class YouTubeTileSpec(
    val key: String,
    val title: String,
    val play: () -> Unit,
    val menu: (() -> Unit)? = null,
    val face: TileFace = TileFace.VIDEO,
    val art: String? = null,
    /** The frame's own mark: a duration, or LIVE. */
    val badge: String? = null,
    val live: Boolean = false,
    /** How far through the clip the viewer is, for the frame's resume bar. */
    val progress: Float = 0f,
    val avatar: String? = null,
    val channel: String? = null,
    val verified: Boolean = false,
    /** The clip's numbers: "1.2M views · 3 days ago". */
    val meta: String? = null,
    /** A glyph in the face slot for an item with no channel: a playlist's stack, a channel with no picture. */
    @DrawableRes val icon: Int? = null,
)

/** How a page run is laid out: the grid of clips, or one scrolling line of them (Shorts, channels). */
internal enum class SectionLayout { GRID, RAIL }

/** One run of a YouTube page: a heading and the tiles under it. */
internal class YouTubeRun(
    val key: String,
    val title: String?,
    val tiles: List<YouTubeTileSpec>,
    val layout: SectionLayout = SectionLayout.GRID,
)

/** What a page shows when it has no runs: its first page on the way, its failure, or the empty line. */
internal class YouTubePageState(
    val status: FeedStatus,
    val empty: String,
    /** The failure line. Null for a page whose feed cannot fail, which then never shows the error card. */
    val failed: String? = null,
    val onRetry: () -> Unit = {},
)

/** How many clips stand in a grid row: as many as fit at [MinTileWidth]. */
@Composable
private fun youTubeColumns(): Int {
    val room = LocalConfiguration.current.screenWidthDp.dp - ShellStart - ThemeSpec.Safe.horizontal
    return ((room + TileGutter) / (MinTileWidth + TileGutter)).toInt().coerceIn(MinColumns, MaxColumns)
}

/** The width one grid tile takes, so a row's clips share the page's gutters exactly. */
@Composable
private fun youTubeTileWidth(columns: Int): Dp {
    val room = LocalConfiguration.current.screenWidthDp.dp - ShellStart - ThemeSpec.Safe.horizontal
    return (room - TileGutter * (columns - 1)) / columns
}

/**
 * Every YouTube page: an optional header (chips, a channel's identity), then the runs in order. Tiles restore by
 * identity, so Back and a return from a video land on the clip the viewer left.
 */
@Composable
internal fun YouTubePage(
    zone: String,
    entry: FocusRequester,
    sections: List<YouTubeRun>,
    resetTick: Int = 0,
    state: YouTubePageState? = null,
    header: (@Composable () -> Unit)? = null,
    onNearLast: (() -> Unit)? = null,
) {
    val columns = youTubeColumns()
    val width = youTubeTileWidth(columns)
    val entries = remember(sections, columns) { pageEntries(sections, columns) }
    val registry = rememberKeyFocusRegistry()
    val listState = rememberLazyListState()
    val head = if (header != null) 1 else 0
    val blank = entries.isEmpty()
    // The page's entry node is its first clip: the screen's requester has to live on a focusable node.
    val first = entries.firstOrNull { it.tiles.isNotEmpty() }?.tiles?.firstOrNull()?.key

    // A remembered clip is scrolled back into view and focused; a first visit takes the page's entry node.
    LaunchedEffect(entries.size) {
        if (entries.isEmpty()) return@LaunchedEffect
        val keys = entries.flatMap { it.tiles }.map { it.key }
        val restored =
            restoreKeyFocus(zone, keys, registry) { at ->
                val key = keys[at]
                val item = entries.indexOfFirst { run -> run.tiles.any { it.key == key } }
                listState.scrollToItem(head + item.coerceAtLeast(0))
            }
        if (!restored) entry.awaitFocus()
    }
    // A pick on the top bar starts the page afresh, at its top.
    LaunchedEffect(resetTick) {
        if (resetTick <= 0) return@LaunchedEffect
        listState.scrollToItem(0)
        entry.awaitFocus()
    }
    // A paged run is asked for its next one before the viewer reaches the foot of the page.
    LaunchedEffect(onNearLast, entries.size) {
        val load = onNearLast ?: return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= head + entries.size - PageAheadItems) load() }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding =
            PaddingValues(
                start = ShellStart,
                end = ThemeSpec.Safe.horizontal,
                top = ShellTop + ThemeSpec.Space.sm,
                bottom = PageFoot,
            ),
        verticalArrangement = Arrangement.spacedBy(SectionGap),
    ) {
        if (header != null) item(key = "header") { header() }
        itemsIndexed(entries, key = { _, run -> run.key }) { _, run ->
            when (run) {
                is PageRun.Heading -> SectionHeading(run.text)
                is PageRun.Grid -> GridRow(run.tiles, width, registry, zone, entry, first)
                is PageRun.Rail -> RailRow(run.tiles, registry, zone, entry, first)
            }
        }
        if (blank && state != null) {
            item(key = "state") {
                Box(Modifier.fillMaxWidth().height(StateBand), contentAlignment = Alignment.Center) {
                    when (state.status) {
                        FeedStatus.IDLE, FeedStatus.LOADING -> GridSkeleton(columns, width)
                        FeedStatus.FAILED -> state.failed?.let { PageError(it, onRetry = state.onRetry) }
                        FeedStatus.READY -> EmptyState(state.empty)
                    }
                }
            }
        }
    }
}

// ── Runs ──

private sealed class PageRun(
    val key: String,
    val tiles: List<YouTubeTileSpec>,
) {
    class Heading(
        val text: String,
        key: String,
    ) : PageRun(key, emptyList())

    class Grid(
        key: String,
        tiles: List<YouTubeTileSpec>,
    ) : PageRun(key, tiles)

    class Rail(
        key: String,
        tiles: List<YouTubeTileSpec>,
    ) : PageRun(key, tiles)
}

/** The runs of a page in order: each section's heading, then its rows of clips or its one line. */
private fun pageEntries(
    sections: List<YouTubeRun>,
    columns: Int,
): List<PageRun> =
    buildList {
        sections.forEach { section ->
            if (section.tiles.isEmpty()) return@forEach
            // Keyed by the section, not its words: YouTube repeats a heading (two Trending runs) and a lazy key must be unique.
            section.title?.takeIf { it.isNotBlank() }?.let { add(PageRun.Heading(it, "heading:${section.key}")) }
            when (section.layout) {
                SectionLayout.RAIL -> add(PageRun.Rail("rail:${section.key}", section.tiles))
                SectionLayout.GRID ->
                    section.tiles
                        .chunked(columns)
                        .forEachIndexed { at, row -> add(PageRun.Grid("${section.key}:$at", row)) }
            }
        }
    }

@Composable
private fun SectionHeading(text: String) {
    Text(
        text,
        fontSize = ThemeSpec.Type.title,
        fontFamily = ThemeSpec.Font.display,
        fontWeight = FontWeight.Bold,
        color = ThemeSemantics.textPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun GridRow(
    tiles: List<YouTubeTileSpec>,
    width: Dp,
    registry: MutableMap<String, FocusRequester>,
    zone: String,
    entry: FocusRequester,
    first: String?,
) {
    // A tile's width is the column's, so the row's clips share the page's gutters with no filler at its end.
    Row(horizontalArrangement = Arrangement.spacedBy(TileGutter)) {
        tiles.forEach { tile -> YouTubeTile(tile, width, TileTarget(tile, registry, zone, entry, first)) }
    }
}

@Composable
private fun RailRow(
    tiles: List<YouTubeTileSpec>,
    registry: MutableMap<String, FocusRequester>,
    zone: String,
    entry: FocusRequester,
    first: String?,
) {
    LazyRow(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(end = ThemeSpec.Safe.horizontal),
        horizontalArrangement = Arrangement.spacedBy(TileGutter),
    ) {
        items(tiles, key = { it.key }) { tile ->
            YouTubeTile(tile, railWidth(tile.face), TileTarget(tile, registry, zone, entry, first))
        }
    }
}

/** A tile's focus wiring: it restores by identity, and the page's first clip is also the page's entry node. */
@Composable
private fun TileTarget(
    tile: YouTubeTileSpec,
    registry: MutableMap<String, FocusRequester>,
    zone: String,
    entry: FocusRequester,
    first: String?,
): Modifier {
    val restore = Modifier.keyFocusTarget(registry, zone, tile.key)
    return if (tile.key == first) restore.focusRequester(entry) else restore
}

// ── The tile ──

/** One clip: its frame, then the channel's face, the title and the numbers, exactly as YouTube sets them. */
@Composable
private fun YouTubeTile(
    tile: YouTubeTileSpec,
    width: Dp,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    // The Menu key opens this clip's sheet while it holds focus, as a deck card's does.
    DisposableEffect(tile.menu, focused) {
        val open = tile.menu
        MenuKeyHub.set(
            open?.let {
                {
                    it()
                    true
                }
            },
            enabled = open != null && focused,
        )
        onDispose { MenuKeyHub.set(null, enabled = true) }
    }
    val shape = if (tile.face == TileFace.AVATAR) CircleShape else RoundedCornerShape(ThemeSpec.Card.corner)
    Column(
        modifier
            .width(width)
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed))
            .then(
                if (tile.menu != null) {
                    Modifier.combinedClickableNoIndication(
                        interactionSource = interaction,
                        onLongClick = tile.menu,
                        onClick = tile.play,
                    )
                } else {
                    Modifier.clickableTv(interaction, onClick = tile.play)
                },
            ),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(tile.face.ratio)
                .clip(shape)
                .background(ThemeSemantics.surfaceRaised)
                .focusRing(focused, shape),
        ) {
            // The caption under the frame names the clip, so the picture is decorative.
            CardArtwork(tile.art, tile.title, Modifier.fillMaxSize(), contentDescription = null)
            tile.badge?.takeIf { it.isNotBlank() }?.let { FrameMark(it, tile.live) }
            if (tile.progress > 0f) TileProgress(tile.progress, Modifier.align(Alignment.BottomStart))
        }
        Row(
            Modifier.fillMaxWidth().padding(top = ThemeSpec.Space.md),
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
        ) {
            // A channel's own face is its circle: no second avatar beside it.
            if (tile.face != TileFace.AVATAR) FaceSlot(tile)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                Text(
                    tile.title,
                    fontSize = ThemeSpec.Type.cell,
                    lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.cell, 1.25f),
                    fontFamily = ThemeSpec.Font.body,
                    fontWeight = FontWeight.SemiBold,
                    color = ThemeSemantics.textPrimary,
                    textAlign = if (tile.face == TileFace.AVATAR) TextAlign.Center else TextAlign.Start,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                ChannelLine(tile)
                tile.meta?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        fontSize = ThemeSpec.Type.micro,
                        fontFamily = ThemeSpec.Font.body,
                        color = ThemeSemantics.textTertiary,
                        textAlign = if (tile.face == TileFace.AVATAR) TextAlign.Center else TextAlign.Start,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** The channel's small round face under the frame, or the glyph that stands in for it. */
@Composable
private fun FaceSlot(tile: YouTubeTileSpec) {
    Box(
        Modifier.size(FaceSize).clip(CircleShape).background(ThemeSemantics.surfaceRaised),
        contentAlignment = Alignment.Center,
    ) {
        val art = tile.avatar
        val icon = tile.icon
        when {
            !art.isNullOrBlank() -> CardArtwork(art, tile.channel ?: tile.title, Modifier.fillMaxSize(), contentDescription = null)
            icon != null -> PhosphorIcon(icon, ThemeSemantics.textSecondary, FaceGlyph)
            tile.channel != null -> PhosphorIcon(R.drawable.ph_user, ThemeSemantics.textSecondary, FaceGlyph)
        }
    }
}

/** The line under the title: who posted it, with the verified check where YouTube flags the channel. */
@Composable
private fun ChannelLine(tile: YouTubeTileSpec) {
    val channel = tile.channel?.takeIf { it.isNotBlank() } ?: return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
    ) {
        Text(
            channel,
            fontSize = ThemeSpec.Type.micro,
            fontFamily = ThemeSpec.Font.body,
            color = ThemeSemantics.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (tile.verified) {
            PhosphorIcon(
                R.drawable.ph_check,
                ThemeSemantics.textSecondary,
                VerifiedGlyph,
                label = stringResource(R.string.youtube_verified),
            )
        }
    }
}

/** The frame's mark in its bottom corner: the duration, or LIVE in the theme's live colour. */
@Composable
private fun BoxScope.FrameMark(
    text: String,
    live: Boolean,
) {
    Text(
        text,
        fontSize = ThemeSpec.Type.label,
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = FontWeight.Bold,
        color = if (live) ThemeSemantics.textInverse else ThemeSemantics.onMedia,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier
                .align(Alignment.BottomEnd)
                .padding(ThemeSpec.Space.sm)
                .clip(RoundedCornerShape(ThemeSpec.Card.cornerXs))
                .background(if (live) ThemeSemantics.live else ThemeSemantics.scrimChip)
                .padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.xs),
    )
}

/** Clips on their way in: the frames the grid is about to hold, under one shared sweep. */
@Composable
private fun GridSkeleton(
    columns: Int,
    width: Dp,
) {
    val block = Modifier.clip(RoundedCornerShape(ThemeSpec.Card.corner)).background(ThemeSemantics.surfaceRaised)
    Column(Modifier.fillMaxWidth().shimmer(), verticalArrangement = Arrangement.spacedBy(TileGutter)) {
        repeat(SkeletonRows) {
            Row(horizontalArrangement = Arrangement.spacedBy(TileGutter)) {
                repeat(columns) { Box(Modifier.width(width).height(width * 9f / 16f).then(block)) }
            }
        }
    }
}

/** A rail's tile width per frame: clips read at a glance, Shorts stand tall, channels are their circle. */
private fun railWidth(face: TileFace): Dp =
    when (face) {
        TileFace.VIDEO -> 260.dp
        TileFace.PORTRAIT -> 132.dp
        TileFace.AVATAR -> 104.dp
    }

private val MinTileWidth = 260.dp
private const val MinColumns = 2
private const val MaxColumns = 4
private val TileGutter = ThemeSpec.Space.gutter
private val SectionGap = ThemeSpec.Space.xl
private val PageFoot = 90.dp
private val StateBand = 340.dp
private val FaceSize = 30.dp
private val FaceGlyph = 16.dp
private val VerifiedGlyph = 13.dp
private const val SkeletonRows = 2

/** How many runs from the foot of the page a paged listing asks for its next one. */
private const val PageAheadItems = 2
