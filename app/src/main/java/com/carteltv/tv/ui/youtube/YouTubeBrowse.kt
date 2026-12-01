package com.carteltv.tv.ui.youtube

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.youtube.YouTubeChannel
import com.carteltv.tv.data.youtube.YouTubeChannelPage
import com.carteltv.tv.data.youtube.YouTubeChannelTab
import com.carteltv.tv.data.youtube.YouTubeItem
import com.carteltv.tv.data.youtube.YouTubeLibrary
import com.carteltv.tv.data.youtube.YouTubePlaylist
import com.carteltv.tv.data.youtube.YouTubeSession
import com.carteltv.tv.data.youtube.YouTubeShelf
import com.carteltv.tv.data.youtube.YouTubeShort
import com.carteltv.tv.data.youtube.YouTubeSortOrder
import com.carteltv.tv.data.youtube.YouTubeSubscriptions
import com.carteltv.tv.data.youtube.YouTubeTopic
import com.carteltv.tv.data.youtube.YouTubeVideo
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.FilterChip
import com.carteltv.tv.ui.components.SubNavTab
import com.carteltv.tv.ui.nav.PageChipRow
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

/**
 * CARTEL · YOUTUBE's pages, in YouTube's own arrangement: a header where the page has one, then runs of 16:9 clips
 * with the channel's face, the title and the clip's numbers under each frame (see [YouTubePage]).
 *
 * The pages used to ride the catalogue deck — one picked title's art behind a hero, poster shelves under it — which
 * made YouTube read like a streaming service. YouTube is a crate of clips, so the pages are a grid; the player, the
 * search list and the Shorts feed keep their own shape.
 */

/** What the YouTube pages ask of the screen that holds them. */
internal class YouTubeActions(
    val play: (YouTubeVideo, List<YouTubeVideo>) -> Unit,
    /** Plays these Shorts from the first on. */
    val playShorts: (List<YouTubeShort>) -> Unit,
    /** Opens a page on top of the one shown. */
    val open: (YouTubeView) -> Unit,
    /** Shows another page of the same kind in this one's place, such as the next Explore topic. */
    val swap: (YouTubeView) -> Unit,
    val menu: (YouTubeVideo) -> Unit,
    val toggleSaved: (YouTubeVideo) -> Unit,
    val toggleSub: (YouTubeSubscriptions.Sub) -> Unit,
    val reloadSubs: () -> Unit,
    val clearHistory: () -> Unit,
)

/** Every YouTube page. Search keeps its own field and result rows. */
@Composable
internal fun YouTubeStage(
    view: YouTubeView,
    browse: YouTubeBrowseState,
    libTick: Int,
    entry: FocusRequester,
    resetTick: Int,
    actions: YouTubeActions,
) {
    val resources = LocalResources.current
    val labels = remember(resources) { YouTubeLabels(resources) }
    when (view) {
        YouTubeView.Home -> HomePage(view, browse, libTick, entry, resetTick, labels, actions)
        // Only the result rows mark what is already saved, so only that page reads the saved list.
        YouTubeView.Search -> {
            val saved = remember(libTick) { YouTubeLibrary.saved().mapTo(HashSet()) { it.videoId } }
            YouTubeSearch(browse, saved, libTick, entry, actions)
        }
        is YouTubeView.Explore -> ExplorePage(view, browse.explore, entry, resetTick, labels, actions)
        YouTubeView.Subscriptions -> SubscriptionsPage(browse, entry, resetTick, labels, actions)
        YouTubeView.Library -> LibraryPage(browse, libTick, entry, resetTick, labels, actions)
        YouTubeView.History -> HistoryPage(libTick, entry, resetTick, labels, actions)
        is YouTubeView.Channel -> ChannelPage(view, browse, libTick, entry, resetTick, labels, actions)
        is YouTubeView.Playlist -> PlaylistPage(view, browse, entry, resetTick, labels, actions)
    }
}

// ── Pages ──

@Composable
private fun HomePage(
    view: YouTubeView,
    browse: YouTubeBrowseState,
    libTick: Int,
    entry: FocusRequester,
    resetTick: Int,
    labels: YouTubeLabels,
    actions: YouTubeActions,
) {
    val resources = LocalResources.current
    val subFeed = browse.subFeed.items
    val local = remember(libTick, subFeed) { localShelves(resources, subFeed) }
    val feed = browse.home
    val sections =
        remember(local, feed.items, labels, actions) {
            (local + feed.items).flatMapIndexed { at, shelf -> shelf.section("shelf:$at", labels, actions) }.distinctClips()
        }
    YouTubePage(
        zone = view.zone,
        entry = entry,
        sections = sections,
        resetTick = resetTick,
        state = pageState(resources, feed, failed = R.string.youtube_feed_failed),
        onNearLast = feed::loadMore,
    )
}

@Composable
private fun ExplorePage(
    view: YouTubeView.Explore,
    feed: YouTubeFeed<YouTubeShelf>,
    entry: FocusRequester,
    resetTick: Int,
    labels: YouTubeLabels,
    actions: YouTubeActions,
) {
    val resources = LocalResources.current
    val sections =
        remember(feed.items, labels, actions) {
            feed.items.flatMapIndexed { at, shelf -> shelf.section("explore:$at", labels, actions) }.distinctClips()
        }
    YouTubePage(
        zone = view.zone,
        entry = entry,
        sections = sections,
        resetTick = resetTick,
        state = pageState(resources, feed),
        header = {
            PageChipRow(gutter = 0.dp) {
                items(YouTubeTopic.entries) { topic ->
                    FilterChip(stringResource(topic.labelRes), topic == view.topic) { actions.swap(YouTubeView.Explore(topic)) }
                }
            }
        },
        onNearLast = feed::loadMore,
    )
}

@Composable
private fun SubscriptionsPage(
    browse: YouTubeBrowseState,
    entry: FocusRequester,
    resetTick: Int,
    labels: YouTubeLabels,
    actions: YouTubeActions,
) {
    val resources = LocalResources.current
    val feed = browse.subFeed
    val sections =
        remember(feed.items, browse.subs, labels, actions) {
            buildList {
                if (feed.items.isNotEmpty()) {
                    addAll(sectionOf("uploads", resources.getString(R.string.youtube_latest_uploads), feed.items, labels, actions))
                }
                if (browse.subs.isNotEmpty()) {
                    add(
                        YouTubeRun(
                            "channels",
                            resources.getString(R.string.youtube_channels),
                            browse.subs.map { channelTile(YouTubeChannel(it.id, it.name, it.avatar), actions) },
                            SectionLayout.RAIL,
                        ),
                    )
                }
            }.distinctClips()
        }
    // The feed never fails outright: a signed-in account with nothing to show is one whose feed did not load.
    val status =
        when {
            feed.status == FeedStatus.IDLE || feed.status == FeedStatus.LOADING -> FeedStatus.LOADING
            YouTubeSession.signedIn() -> FeedStatus.FAILED
            else -> FeedStatus.READY
        }
    YouTubePage(
        zone = YouTubeView.Subscriptions.zone,
        entry = entry,
        sections = sections,
        resetTick = resetTick,
        state = pageState(resources, status, R.string.youtube_subs_failed, R.string.youtube_subs_empty, actions.reloadSubs),
        header = {
            FilterChip(labels.refresh, selected = false) { actions.reloadSubs() }
        },
    )
}

@Composable
private fun LibraryPage(
    browse: YouTubeBrowseState,
    libTick: Int,
    entry: FocusRequester,
    resetTick: Int,
    labels: YouTubeLabels,
    actions: YouTubeActions,
) {
    val resources = LocalResources.current
    val saved = remember(libTick) { YouTubeLibrary.saved() }
    val history = remember(libTick) { YouTubeLibrary.history() }
    // Saved is built first, so a clip kept in both Saved and History stays in Saved and leaves History.
    val sections =
        remember(saved, history, browse.liked.items, browse.watchLater.items, browse.playlists.items, labels, actions) {
            buildList {
                addAll(sectionOf("saved", resources.getString(R.string.youtube_saved_for_later), saved, labels, actions))
                addAll(sectionOf("liked", resources.getString(R.string.youtube_liked_videos), browse.liked.items, labels, actions))
                addAll(sectionOf("watchLater", resources.getString(R.string.youtube_watch_later_rail), browse.watchLater.items, labels, actions))
                addAll(sectionOf("playlists", resources.getString(R.string.youtube_your_playlists), browse.playlists.items, labels, actions))
                addAll(sectionOf("history", resources.getString(R.string.youtube_history), history, labels, actions))
            }.distinctClips()
        }
    val loading = listOf(browse.liked, browse.watchLater, browse.playlists).any { it.status == FeedStatus.LOADING }
    YouTubePage(
        zone = YouTubeView.Library.zone,
        entry = entry,
        sections = sections,
        resetTick = resetTick,
        state = YouTubePageState(if (loading) FeedStatus.LOADING else FeedStatus.READY, resources.getString(R.string.youtube_library_empty)),
    )
}

@Composable
private fun HistoryPage(
    libTick: Int,
    entry: FocusRequester,
    resetTick: Int,
    labels: YouTubeLabels,
    actions: YouTubeActions,
) {
    val resources = LocalResources.current
    val history = remember(libTick) { YouTubeLibrary.history() }
    val sections = remember(history, labels, actions) { sectionOf("history", null, history, labels, actions) }
    YouTubePage(
        zone = YouTubeView.History.zone,
        entry = entry,
        sections = sections,
        resetTick = resetTick,
        state = YouTubePageState(FeedStatus.READY, resources.getString(R.string.youtube_history_empty)),
        header = {
            FilterChip(labels.clearHistory, selected = false) { actions.clearHistory() }
        },
    )
}

@Composable
private fun ChannelPage(
    view: YouTubeView.Channel,
    browse: YouTubeBrowseState,
    libTick: Int,
    entry: FocusRequester,
    resetTick: Int,
    labels: YouTubeLabels,
    actions: YouTubeActions,
) {
    val resources = LocalResources.current
    val feed = browse.tab
    val page = browse.channel?.takeIf { it.channel.id == view.id }
    // A feed can repeat a clip across its pages; one copy, as on every other page.
    val sections = remember(feed.items, labels, actions) { sectionOf("tab", null, feed.items, labels, actions).distinctClips() }
    YouTubePage(
        zone = view.zone,
        entry = entry,
        sections = if (page == null) emptyList() else sections,
        resetTick = resetTick,
        state = pageState(resources, feed),
        header =
            if (page == null) {
                null
            } else {
                {
                    val subscribed = remember(libTick, page.channel.id) { YouTubeSubscriptions.isSubscribed(page.channel.id) }
                    ChannelHeader(page, subscribed, labels, browse, actions)
                }
            },
        onNearLast = feed::loadMore,
    )
}

@Composable
private fun PlaylistPage(
    view: YouTubeView.Playlist,
    browse: YouTubeBrowseState,
    entry: FocusRequester,
    resetTick: Int,
    labels: YouTubeLabels,
    actions: YouTubeActions,
) {
    val resources = LocalResources.current
    val feed = browse.playlist
    val head = browse.playlistHead?.takeIf { feed.key == view.id }
    val sections = remember(feed.items, labels, actions) { sectionOf("videos", null, feed.items, labels, actions).distinctClips() }
    YouTubePage(
        zone = view.zone,
        entry = entry,
        sections = sections,
        resetTick = resetTick,
        state =
            YouTubePageState(
                feed.status,
                resources.getString(R.string.youtube_page_failed),
                resources.getString(R.string.youtube_playlist_empty),
                feed::retry,
            ),
        header = if (head == null) null else { { PlaylistHeader(head, feed.items, labels, actions) } },
        onNearLast = feed::loadMore,
    )
}

// ── Page headers ──

/** A channel as YouTube opens it: its banner, its face and numbers, Subscribe, then its tabs. */
@Composable
private fun ChannelHeader(
    page: YouTubeChannelPage,
    subscribed: Boolean,
    labels: YouTubeLabels,
    browse: YouTubeBrowseState,
    actions: YouTubeActions,
) {
    val channel = page.channel
    Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(BannerHeight)
                .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                .background(ThemeSemantics.surfaceRaised),
        ) {
            CardArtwork(page.banner, channel.name, Modifier.fillMaxSize())
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg)) {
            Box(
                Modifier.size(ChannelFace).clip(CircleShape).background(ThemeSemantics.surfaceRaised),
                contentAlignment = Alignment.Center,
            ) {
                if (channel.avatar.isNullOrBlank()) {
                    PhosphorIcon(R.drawable.ph_user, ThemeSemantics.textSecondary, ChannelGlyph)
                } else {
                    CardArtwork(channel.avatar, channel.name, Modifier.fillMaxSize())
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                Text(
                    channel.name,
                    fontSize = ThemeSpec.Type.title,
                    fontFamily = ThemeSpec.Font.display,
                    fontWeight = FontWeight.Bold,
                    color = ThemeSemantics.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(channel.handle, channel.subscribers, page.videoCount).joinToString(META_SEPARATOR),
                    fontSize = ThemeSpec.Type.micro,
                    color = ThemeSemantics.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ActionButton(
                if (subscribed) labels.unsubscribe else labels.subscribe,
                filled = !subscribed,
            ) { actions.toggleSub(YouTubeSubscriptions.Sub(channel.id, channel.name, channel.avatar)) }
        }
        PageChipRow(gutter = 0.dp) {
            items(page.tabs) { pick ->
                SubNavTab(stringResource(pick.labelRes), pick == browse.channelTab) { browse.pickTab(pick) }
            }
        }
        if (browse.sorts.isNotEmpty()) {
            PageChipRow(gutter = 0.dp) {
                items(browse.sorts) { choice ->
                    FilterChip(stringResource(choice.order.labelRes), choice.selected) { browse.pickSort(choice) }
                }
            }
        }
    }
}

/** A playlist as YouTube opens it: its frame, its name and numbers, then Play all. */
@Composable
private fun PlaylistHeader(
    head: YouTubePlaylist,
    videos: List<YouTubeVideo>,
    labels: YouTubeLabels,
    actions: YouTubeActions,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(PlaylistArtWidth)
                .height(PlaylistArtHeight)
                .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                .background(ThemeSemantics.surfaceRaised),
        ) {
            CardArtwork(head.thumb, head.title, Modifier.fillMaxSize())
        }
        Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
            Text(
                head.title,
                fontSize = ThemeSpec.Type.title,
                fontFamily = ThemeSpec.Font.display,
                fontWeight = FontWeight.Bold,
                color = ThemeSemantics.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(head.owner, head.videoCount).joinToString(META_SEPARATOR),
                fontSize = ThemeSpec.Type.micro,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (videos.isNotEmpty()) {
                ActionButton(labels.playAll, filled = true) { actions.play(videos.first(), videos) }
            }
        }
    }
}

// ── Tiles ──

/** The words a page's tiles share, read once per page rather than once per tile. */
private class YouTubeLabels(
    resources: Resources,
) {
    val live: String = resources.getString(R.string.common_live)
    val shorts: String = resources.getString(R.string.youtube_kind_shorts)
    val subscribe: String = resources.getString(R.string.youtube_subscribe)
    val unsubscribe: String = resources.getString(R.string.youtube_unsubscribe)
    val playAll: String = resources.getString(R.string.youtube_play_all)
    val refresh: String = resources.getString(R.string.youtube_refresh)
    val clearHistory: String = resources.getString(R.string.youtube_clear_history)
}

/**
 * Each item once, in the order the runs were put on the page: the run that holds it first keeps it, the later copy
 * goes, and a run left with nothing goes with it. Tiles match by key — a clip's video id, a playlist's or channel's
 * id — so the same clip is caught across two runs whatever put it there. Callers list their most personal run first.
 *
 * The set lives for one assembly by design. A feed publishes each new page as a new list, so an appended page
 * reassembles the page and is walked against everything already on screen; a set kept across assemblies would go on
 * hiding a clip after it had become the only copy left.
 */
private fun List<YouTubeRun>.distinctClips(): List<YouTubeRun> {
    // A clip's tile key is its video id, so the same clip matches across a local shelf and a YouTube one.
    val seen = HashSet<String>()
    return mapNotNull { run ->
        val kept = run.tiles.filter { seen.add(it.key) }
        when {
            kept.isEmpty() -> null
            kept.size == run.tiles.size -> run
            else -> YouTubeRun(run.key, run.title, kept, run.layout)
        }
    }
}

/** A paged page's blank state: its failure line, its empty line and its retry. */
private fun pageState(
    resources: Resources,
    feed: YouTubeFeed<*>,
    @StringRes failed: Int = R.string.youtube_page_failed,
    @StringRes empty: Int = R.string.youtube_nothing_yet,
): YouTubePageState = YouTubePageState(feed.status, resources.getString(empty), resources.getString(failed), feed::retry)

/** The same for a page that decides its own status. */
private fun pageState(
    resources: Resources,
    status: FeedStatus,
    @StringRes failed: Int,
    @StringRes empty: Int,
    onRetry: () -> Unit,
): YouTubePageState = YouTubePageState(status, resources.getString(empty), resources.getString(failed), onRetry)

/**
 * A section of a page: [items] in YouTube's own frames, under [title] where the page names the run. YouTube shelves
 * Shorts apart from clips and so does this: a run that mixes them becomes a grid of clips with the Shorts in a rail
 * under it, because a 9:16 tile in a column of 16:9 frames drops that row's captions off the grid's baseline.
 */
private fun sectionOf(
    key: String,
    title: String?,
    items: List<YouTubeItem>,
    labels: YouTubeLabels,
    actions: YouTubeActions,
): List<YouTubeRun> {
    val clips = items.filterNot { it is YouTubeShort }
    val shorts = items.filterIsInstance<YouTubeShort>()
    return when {
        items.isEmpty() -> emptyList()
        shorts.isEmpty() -> listOf(YouTubeRun(key, title, clips.tiles(labels, actions), SectionLayout.GRID))
        clips.isEmpty() -> listOf(YouTubeRun(key, title, shorts.tiles(labels, actions), SectionLayout.RAIL))
        else ->
            listOf(
                YouTubeRun(key, title, clips.tiles(labels, actions), SectionLayout.GRID),
                // No heading of its own: the run's heading already names the section the Shorts came from.
                YouTubeRun("$key:shorts", null, shorts.tiles(labels, actions), SectionLayout.RAIL),
            )
    }
}

private fun YouTubeShelf.section(
    key: String,
    labels: YouTubeLabels,
    actions: YouTubeActions,
): List<YouTubeRun> = sectionOf(key, title, items, labels, actions)

/** Every item of a run in its YouTube frame. */
private fun List<YouTubeItem>.tiles(
    labels: YouTubeLabels,
    actions: YouTubeActions,
): List<YouTubeTileSpec> {
    val videos = filterIsInstance<YouTubeVideo>()
    val shorts = filterIsInstance<YouTubeShort>()
    return map { item ->
        when (item) {
            is YouTubeVideo -> videoTile(item, videos, labels, actions)
            is YouTubeShort -> shortTile(item, shorts, labels, actions)
            is YouTubePlaylist -> playlistTile(item, actions)
            is YouTubeChannel -> channelTile(item, actions)
        }
    }
}

/** A clip: its frame, its channel's face, and views · age under the title, as YouTube sets it. */
private fun videoTile(
    v: YouTubeVideo,
    list: List<YouTubeVideo>,
    labels: YouTubeLabels,
    actions: YouTubeActions,
): YouTubeTileSpec =
    YouTubeTileSpec(
        key = v.key,
        title = v.title,
        play = { actions.play(v, list.ifEmpty { listOf(v) }) },
        menu = { actions.menu(v) },
        art = v.thumb,
        badge = if (v.isLive) labels.live else v.duration,
        live = v.isLive,
        progress = resumeFraction(v),
        avatar = v.channelAvatar,
        channel = v.channel,
        verified = v.verified,
        meta = uploadLine(v),
    )

/** A Short: portrait art, and the views YouTube prints under it. */
private fun shortTile(
    s: YouTubeShort,
    list: List<YouTubeShort>,
    labels: YouTubeLabels,
    actions: YouTubeActions,
): YouTubeTileSpec =
    YouTubeTileSpec(
        key = s.key,
        title = s.title?.takeIf { it.isNotBlank() } ?: labels.shorts,
        play = { actions.playShorts(list.dropWhile { it.videoId != s.videoId }) },
        face = TileFace.PORTRAIT,
        art = s.thumb,
        channel = s.channel,
        meta = s.viewsText,
    )

/** A playlist: a clip's frame with the playlist's own count, and the stack glyph where a channel's face goes. */
private fun playlistTile(
    p: YouTubePlaylist,
    actions: YouTubeActions,
): YouTubeTileSpec =
    YouTubeTileSpec(
        key = p.key,
        title = p.title,
        play = { actions.open(YouTubeView.Playlist(p.id, p.title)) },
        art = p.thumb,
        badge = p.videoCount,
        icon = R.drawable.ph_stack,
        meta = p.owner,
    )

/** A channel: its face, its name and its handle · subscribers. */
private fun channelTile(
    c: YouTubeChannel,
    actions: YouTubeActions,
): YouTubeTileSpec =
    YouTubeTileSpec(
        key = c.key,
        title = c.name,
        play = { actions.open(YouTubeView.Channel(c.id, c.name)) },
        face = TileFace.AVATAR,
        art = c.avatar,
        meta = listOfNotNull(c.handle, c.subscribers).joinToString(META_SEPARATOR).ifEmpty { null },
    )

/** Shelves built from the viewer's own activity, shown above YouTube's. */
private fun localShelves(
    resources: Resources,
    subFeed: List<YouTubeVideo>,
): List<YouTubeShelf> =
    buildList {
        val resumable = YouTubeLibrary.history().filter { resumeMs(it) > RESUME_MIN_MS }.take(LOCAL_SHELF_CAP)
        if (resumable.isNotEmpty()) add(YouTubeShelf(resources.getString(R.string.youtube_shelf_continue), resumable))
        if (subFeed.isNotEmpty()) add(YouTubeShelf(resources.getString(R.string.youtube_from_subs), subFeed.take(SUBS_SHELF_CAP)))
        val saved = YouTubeLibrary.saved().take(LOCAL_SHELF_CAP)
        if (saved.isNotEmpty()) add(YouTubeShelf(resources.getString(R.string.youtube_saved_for_later), saved))
    }

// ── Shared lines ──

/** "Channel · 1.2M views · 3 days ago": the metadata line under a dialog title. */
internal fun byline(v: YouTubeVideo): String? =
    listOfNotNull(
        v.channel,
        v.viewsText,
        uploadedLabel(v).takeIf { it.isNotEmpty() },
    ).joinToString(META_SEPARATOR).ifEmpty { null }

/** YouTube's relative age straight from the renderer, or a relative age derived from an RSS timestamp. */
internal fun uploadedLabel(v: YouTubeVideo): String =
    v.publishedText?.takeIf { it.isNotBlank() } ?: YouTubeSubscriptions.uploadAge(v.publishedMs)

/** "1.2M views · 3 days ago", the two facts YouTube prints under a clip's title. */
internal fun uploadLine(v: YouTubeVideo): String? =
    listOfNotNull(v.viewsText, uploadedLabel(v).takeIf { it.isNotEmpty() }).joinToString(META_SEPARATOR).ifEmpty { null }

/**
 * The channel face YouTube puts on a clip: a small circular avatar, the channel name and, when the
 * renderer flags it, the verified check. Kept as one composable so cards and search rows read the same.
 */
@Composable
internal fun ChannelByline(
    v: YouTubeVideo,
    color: Color,
    fontSize: TextUnit = ThemeSpec.Type.label,
) {
    val channel = v.channel?.takeIf { it.isNotBlank() }
    if (channel == null && v.channelAvatar.isNullOrBlank() && !v.verified) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
    ) {
        if (!v.channelAvatar.isNullOrBlank()) {
            AsyncImage(
                model = v.channelAvatar,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(16.dp).clip(CircleShape),
            )
        }
        if (channel != null) {
            Text(
                channel,
                fontSize = fontSize,
                fontFamily = ThemeSpec.Font.body,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        if (v.verified) {
            Box(
                Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center,
            ) {
                PhosphorIcon(
                    R.drawable.ph_check,
                    tint = color,
                    size = 9.dp,
                    label = stringResource(R.string.youtube_verified),
                )
            }
        }
    }
}

internal const val META_SEPARATOR = " · "

private fun resumeMs(v: YouTubeVideo): Long = AppPreferences.playback.titleResumeMs("yt:${v.videoId}")

/** How far through a half-watched video is; 0 when it has not been started. */
internal fun resumeFraction(v: YouTubeVideo): Float {
    val resume = resumeMs(v)
    val total = durationSecs(v.duration) * 1000L
    return if (resume > RESUME_MIN_MS && total > 0) (resume.toFloat() / total).coerceIn(MIN_PROGRESS, 1f) else 0f
}

/** "1:02:03" / "12:34" → seconds; 0 when absent or unparsable (e.g. LIVE). */
private fun durationSecs(d: String?): Long =
    d?.split(":")?.map { it.toLongOrNull() ?: return 0L }?.fold(0L) { acc, p -> acc * 60 + p } ?: 0L

@get:StringRes
private val YouTubeTopic.labelRes: Int
    get() =
        when (this) {
            YouTubeTopic.MUSIC -> R.string.youtube_topic_music
            YouTubeTopic.LIVE -> R.string.youtube_topic_live
            YouTubeTopic.GAMING -> R.string.youtube_topic_gaming
            YouTubeTopic.NEWS -> R.string.youtube_topic_news
            YouTubeTopic.SPORTS -> R.string.youtube_topic_sports
        }

@get:StringRes
private val YouTubeChannelTab.labelRes: Int
    get() =
        when (this) {
            YouTubeChannelTab.VIDEOS -> R.string.youtube_kind_videos
            YouTubeChannelTab.SHORTS -> R.string.youtube_kind_shorts
            YouTubeChannelTab.LIVE -> R.string.youtube_kind_live
            YouTubeChannelTab.PLAYLISTS -> R.string.youtube_kind_playlists
        }

@get:StringRes
private val YouTubeSortOrder.labelRes: Int
    get() =
        when (this) {
            YouTubeSortOrder.LATEST -> R.string.youtube_order_latest
            YouTubeSortOrder.POPULAR -> R.string.youtube_order_popular
            YouTubeSortOrder.OLDEST -> R.string.youtube_order_oldest
        }

/** A video counts as started once this much of it has played. */
private const val RESUME_MIN_MS = 5_000L

/** A just-started video still shows a sliver of progress. */
private const val MIN_PROGRESS = 0.02f
private const val LOCAL_SHELF_CAP = 12
private const val SUBS_SHELF_CAP = 16

private val BannerHeight = 120.dp
private val ChannelFace = 72.dp
private val ChannelGlyph = 28.dp
private val PlaylistArtWidth = 200.dp
private val PlaylistArtHeight = 112.dp
