package com.carteltv.tv.ui.youtube

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.youtube.YouTubeAccount
import com.carteltv.tv.data.youtube.YouTubeCatalog
import com.carteltv.tv.data.youtube.YouTubeChannelPage
import com.carteltv.tv.data.youtube.YouTubeChannelTab
import com.carteltv.tv.data.youtube.YouTubeFeedFilter
import com.carteltv.tv.data.youtube.YouTubeItem
import com.carteltv.tv.data.youtube.YouTubeLibrary
import com.carteltv.tv.data.youtube.YouTubePage
import com.carteltv.tv.data.youtube.YouTubePlaylist
import com.carteltv.tv.data.youtube.YouTubeSearchFilters
import com.carteltv.tv.data.youtube.YouTubeSession
import com.carteltv.tv.data.youtube.YouTubeShelf
import com.carteltv.tv.data.youtube.YouTubeSortChoice
import com.carteltv.tv.data.youtube.YouTubeSortOrder
import com.carteltv.tv.data.youtube.YouTubeSubscriptions
import com.carteltv.tv.data.youtube.YouTubeVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Where a listing is: nothing asked for yet, its first page on the way, shown, or its first page failed. */
internal enum class FeedStatus {
    IDLE,
    LOADING,
    READY,
    FAILED,
}

/**
 * One paged YouTube listing: its first page, then one more page at a time as the viewer nears the end. What is shown
 * is what came back run through [tidy], so a change to the viewer's filters re-tidies the pages already loaded.
 */
internal class YouTubeFeed<T>(
    private val scope: CoroutineScope,
    private val tidy: (List<T>) -> List<T>,
) {
    var status by mutableStateOf(FeedStatus.IDLE)
        private set
    var items by mutableStateOf<List<T>>(emptyList())
        private set

    /** What the listing holds, so a second ask for the same one keeps it. */
    var key by mutableStateOf<Any?>(null)
        private set
    private var next by mutableStateOf<String?>(null)
    val hasMore: Boolean get() = next != null

    private var raw: List<T> = emptyList()
    private var first: (suspend () -> YouTubePage<T>?)? = null
    private var more: (suspend (String) -> YouTubePage<T>?)? = null
    private var job: Job? = null
    private var paging: Job? = null

    /** Opens the listing for [key], unless it already holds it; a listing that failed is asked again. */
    fun show(
        key: Any,
        first: suspend () -> YouTubePage<T>?,
        more: (suspend (String) -> YouTubePage<T>?)? = null,
    ) {
        if (key == this.key && status != FeedStatus.FAILED) return
        load(key, first, more)
    }

    /** Opens the listing for [key] afresh. */
    fun load(
        key: Any,
        first: suspend () -> YouTubePage<T>?,
        more: (suspend (String) -> YouTubePage<T>?)? = null,
    ) {
        job?.cancel()
        paging?.cancel()
        this.key = key
        this.first = first
        this.more = more
        raw = emptyList()
        next = null
        items = emptyList()
        status = FeedStatus.LOADING
        job =
            scope.launch {
                val page = suspendRunCatching { first() }.getOrNull()
                if (page == null) {
                    android.util.Log.w(TAG, "first page failed: $key")
                    status = FeedStatus.FAILED
                    return@launch
                }
                take(page)
                status = FeedStatus.READY
                page(EMPTY_PAGES)
            }
    }

    /** The next page, while there is one; one fetch at a time. A page that fails keeps its token, so the next ask tries it again. */
    fun loadMore() {
        page(EMPTY_PAGES)
    }

    fun retry() {
        val key = key ?: return
        val first = first ?: return
        load(key, first, more)
    }

    /** Runs what is loaded through [tidy] again, after the viewer's filters changed. */
    fun retidy() {
        if (status == FeedStatus.READY) items = tidy(raw)
    }

    fun clear() {
        job?.cancel()
        paging?.cancel()
        key = null
        first = null
        more = null
        raw = emptyList()
        next = null
        items = emptyList()
        status = FeedStatus.IDLE
    }

    private fun page(emptyLeft: Int) {
        val more = more ?: return
        if (next == null || status != FeedStatus.READY || paging?.isActive == true) return
        paging =
            scope.launch {
                // A page the filters empty would leave nothing to scroll towards the next, so a few are fetched
                // past it; the loop stays inside this one job, which is itself the "already paging" guard.
                var left = emptyLeft
                while (left > 0) {
                    val token = next ?: break
                    val page = suspendRunCatching { more(token) }.getOrNull()
                    if (page == null) {
                        android.util.Log.w(TAG, "next page failed: $key")
                        break
                    }
                    take(page)
                    left--
                    if (items.isNotEmpty()) break
                }
            }
    }

    private fun take(page: YouTubePage<T>) {
        raw = raw + page.items
        next = page.next
        items = tidy(raw)
    }

    private companion object {
        const val TAG = "CartelTube"
        const val EMPTY_PAGES = 3
    }
}

/** A channel tab in one order; [order] is null for the order the tab opens in. */
private data class TabKey(
    val channelId: String,
    val tab: YouTubeChannelTab,
    val order: YouTubeSortOrder?,
)

/** The channels followed, and whether the account's own feed leads them. */
private data class SubsKey(
    val channelIds: List<String>,
    val signedIn: Boolean,
)

private data class SearchKey(
    val query: String,
    val filters: YouTubeSearchFilters,
)

/** Every listing the YouTube pages show, each loaded the first time its page opens. */
internal class YouTubeBrowseState(
    scope: CoroutineScope,
) {
    val home = YouTubeFeed<YouTubeShelf>(scope) { YouTubeFeedFilter.shelves(it) }
    val explore = YouTubeFeed<YouTubeShelf>(scope) { YouTubeFeedFilter.shelves(it) }
    val search = YouTubeFeed<YouTubeItem>(scope) { YouTubeFeedFilter.items(it) }
    val tab = YouTubeFeed<YouTubeItem>(scope) { YouTubeFeedFilter.items(it) }
    val playlist = YouTubeFeed<YouTubeVideo>(scope) { YouTubeFeedFilter.items(it) }

    // The viewer chose to follow these channels, so their uploads are never filtered.
    val subFeed = YouTubeFeed<YouTubeVideo>(scope) { it }
    val liked = YouTubeFeed<YouTubeVideo>(scope) { YouTubeFeedFilter.items(it) }
    val watchLater = YouTubeFeed<YouTubeVideo>(scope) { YouTubeFeedFilter.items(it) }
    val playlists = YouTubeFeed<YouTubePlaylist>(scope) { YouTubeFeedFilter.items(it) }

    var channel by mutableStateOf<YouTubeChannelPage?>(null)
        private set
    var channelTab by mutableStateOf(YouTubeChannelTab.VIDEOS)
        private set
    var sorts by mutableStateOf<List<YouTubeSortChoice>>(emptyList())
        private set
    var playlistHead by mutableStateOf<YouTubePlaylist?>(null)
        private set

    var query by mutableStateOf("")
        private set
    var filters by mutableStateOf(YouTubeSearchFilters())
        private set
    var subs by mutableStateOf(YouTubeSubscriptions.all())
        private set

    /** Loads what [view] shows, unless it is already loaded. */
    fun show(view: YouTubeView) {
        when (view) {
            YouTubeView.Home -> home.show(HOME, { YouTubeCatalog.home() }, YouTubeCatalog::homeMore)
            YouTubeView.Search -> Unit
            is YouTubeView.Explore -> explore.show(view.topic, { YouTubeCatalog.topic(view.topic) }, YouTubeCatalog::topicMore)
            YouTubeView.Subscriptions -> showSubs()
            YouTubeView.Library -> showAccount()
            YouTubeView.History -> Unit
            is YouTubeView.Channel -> showChannel(view.id)
            is YouTubeView.Playlist -> showPlaylist(view.id)
        }
    }

    // ── Search ──

    fun search(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        query = q
        val filters = filters
        search.show(SearchKey(q, filters), { YouTubeCatalog.search(q, filters) }, { YouTubeCatalog.searchMore(filters, it) })
    }

    /** The query joins the recent searches once the viewer acts on it, not at every pause in the typing. */
    fun noteSearch() {
        YouTubeLibrary.noteSearch(query)
    }

    /**
     * Applies [filters] and searches [text]: the field's words, so a filter picked before the typing pause
     * searches what is on screen rather than the query that was fetched last.
     */
    fun filter(
        filters: YouTubeSearchFilters,
        text: String,
    ) {
        this.filters = filters
        search(text)
    }

    // ── Channels ──

    private fun showChannel(id: String) {
        val loaded = channel?.channel?.id == id || (tab.key as? TabKey)?.channelId == id
        if (loaded && tab.status != FeedStatus.FAILED) return
        channel = null
        channelTab = YouTubeChannelTab.VIDEOS
        sorts = emptyList()
        tab.load(
            TabKey(id, YouTubeChannelTab.VIDEOS, null),
            first = {
                YouTubeCatalog.channel(id)?.let { page ->
                    channel = page
                    sorts = page.videos.sorts
                    page.videos.page
                }
            },
            more = ::tabMore,
        )
    }

    fun pickTab(pick: YouTubeChannelTab) {
        val page = channel ?: return
        channelTab = pick
        sorts = emptyList()
        tab.load(
            TabKey(page.channel.id, pick, null),
            first = { YouTubeCatalog.channelTab(page.channel, pick)?.also { sorts = it.sorts }?.page },
            more = ::tabMore,
        )
    }

    fun pickSort(choice: YouTubeSortChoice) {
        val page = channel ?: return
        tab.load(
            TabKey(page.channel.id, channelTab, choice.order),
            first = { YouTubeCatalog.sort(page.channel, choice)?.also { sorts = it.sorts }?.page },
            more = ::tabMore,
        )
    }

    private suspend fun tabMore(token: String): YouTubePage<YouTubeItem>? = channel?.let { YouTubeCatalog.tabMore(it.channel, token) }

    // ── Playlists ──

    private fun showPlaylist(id: String) {
        if (playlist.key == id && playlist.status != FeedStatus.FAILED) return
        playlistHead = null
        playlist.load(
            id,
            first = { YouTubeCatalog.playlist(id)?.also { playlistHead = it.playlist }?.videos },
            more = YouTubeCatalog::playlistMore,
        )
    }

    // ── Subscriptions and the account ──

    /** The uploads of the channels followed; asked again only when the channels or the account changed. */
    fun showSubs() {
        subs = YouTubeSubscriptions.all()
        subFeed.show(subsKey(), { YouTubePage(YouTubeSubscriptions.feed(), next = null) })
    }

    /** The uploads asked of every channel again, past the feed's cache. */
    fun reloadSubs() {
        subs = YouTubeSubscriptions.all()
        subFeed.load(subsKey(), { YouTubePage(YouTubeSubscriptions.feed(force = true), next = null) })
    }

    private fun subsKey(): SubsKey = SubsKey(subs.map { it.id }, YouTubeSession.signedIn())

    /** The account's own lists, once per sign-in. */
    private fun showAccount() {
        if (!YouTubeSession.signedIn()) return
        liked.show(ACCOUNT, { YouTubeAccount.likedVideos()?.let { YouTubePage(it, next = null) } })
        watchLater.show(ACCOUNT, { YouTubeAccount.watchLater()?.let { YouTubePage(it, next = null) } })
        playlists.show(ACCOUNT, { YouTubeAccount.playlists()?.let { YouTubePage(it, next = null) } })
    }

    /** Signing in or out changes whose lists these are. */
    fun accountChanged() {
        liked.clear()
        watchLater.clear()
        playlists.clear()
        reloadSubs()
    }

    /** A video marked Not interested leaves every listing at once. */
    fun retidy() {
        listOf(home, explore, search, tab, playlist, liked, watchLater, playlists).forEach { it.retidy() }
    }

    private companion object {
        const val HOME = "home"
        const val ACCOUNT = "account"
    }
}
