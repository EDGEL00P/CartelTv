package com.carteltv.tv.data.youtube

/** Anything a YouTube listing can hold. [key] is unique within one listing. */
sealed interface YouTubeItem {
    val key: String
}

data class YouTubeVideo(
    val videoId: String,
    val title: String,
    val channel: String?,
    val duration: String?,
    val thumb: String?,
    val channelId: String? = null,
    val publishedMs: Long = 0L,
    /** YouTube's own upload age text ("2 days ago") when the renderer ships one. */
    val publishedText: String? = null,
    /** YouTube's own view count text ("1.2M views") when the renderer ships one. */
    val viewsText: String? = null,
    /** Channel thumbnail from the renderer, so a clip's byline carries the channel's face. */
    val channelAvatar: String? = null,
    /** Verified channel badge, shown inline with the channel name like YouTube's clips. */
    val verified: Boolean = false,
    /** A live stream: the thumbnail wears a LIVE badge instead of a duration. */
    val isLive: Boolean = false,
    /** The account's "Not interested" token, which only signed-in listings carry. */
    val notInterestedToken: String? = null,
) : YouTubeItem {
    override val key: String get() = videoId
}

/** A Short: portrait art, and the token that starts YouTube's own vertical feed from it. */
data class YouTubeShort(
    val videoId: String,
    /** Null for the Shorts further down YouTube's vertical feed, which arrive as ids and art only. */
    val title: String?,
    val viewsText: String?,
    val thumb: String?,
    val sequenceParams: String?,
    val channel: String? = null,
    val channelId: String? = null,
) : YouTubeItem {
    override val key: String get() = videoId
}

data class YouTubePlaylist(
    val id: String,
    val title: String,
    val owner: String?,
    /** YouTube's own count text ("198 videos"). */
    val videoCount: String?,
    val thumb: String?,
) : YouTubeItem {
    override val key: String get() = id
}

/** A channel as a listing shows it; [YouTubeChannelPage] is the channel opened. */
data class YouTubeChannel(
    val id: String,
    val name: String,
    val avatar: String?,
    /** YouTube's own text ("15.8M subscribers"). */
    val subscribers: String? = null,
    val handle: String? = null,
) : YouTubeItem {
    override val key: String get() = id
}

data class YouTubeShelf(
    val title: String,
    val items: List<YouTubeItem>,
) {
    val videos: List<YouTubeVideo> get() = items.filterIsInstance<YouTubeVideo>()
}

data class YouTubePlaylistPage(
    val playlist: YouTubePlaylist,
    val videos: YouTubePage<YouTubeVideo>,
)

/** One page of a listing; [next] asks for the page after it, null at the end. */
data class YouTubePage<T>(
    val items: List<T>,
    val next: String?,
)

/** YouTube's topic channels, in the order of its own Explore menu; each opens as a page of shelves. */
enum class YouTubeTopic(
    internal val channelId: String,
) {
    MUSIC("UC-9-kyTW8ZkZNDHQJ6FgpwQ"),
    LIVE("UC4R8DWoMoI7CAwX8_LjQHig"),
    GAMING("UCOpNcN46UbXVtpKMrmU4Abg"),
    NEWS("UCYfdidRxbB8Qhf0Nx7ioOYw"),
    SPORTS("UCEgdi0XIXXZ-qJOFPf4JSKw"),
}

/** The tabs of a channel page this app shows, by the browse params YouTube names them with. */
enum class YouTubeChannelTab(
    internal val params: String,
    internal val title: String,
) {
    VIDEOS("EgZ2aWRlb3PyBgQKAjoA", "Videos"),
    SHORTS("EgZzaG9ydHPyBgUKA5oBAA==", "Shorts"),
    LIVE("EgdzdHJlYW1z8gYECgJ6AA==", "Live"),
    PLAYLISTS("EglwbGF5bGlzdHPyBgoKCEIGCgIQaCIA", "Playlists"),
}

/** A channel tab's order, by the chip label YouTube sends (requests ask for English). */
enum class YouTubeSortOrder(
    internal val label: String,
) {
    LATEST("Latest"),
    POPULAR("Popular"),
    OLDEST("Oldest"),
}

data class YouTubeSortChoice(
    val order: YouTubeSortOrder,
    val token: String,
    val selected: Boolean,
)

/** One tab's listing, with the orders it offers (none for Playlists). */
data class YouTubeTabPage(
    val page: YouTubePage<YouTubeItem>,
    val sorts: List<YouTubeSortChoice>,
)

data class YouTubeChannelPage(
    val channel: YouTubeChannel,
    val banner: String?,
    /** YouTube's own text ("492 videos"). */
    val videoCount: String?,
    val description: String?,
    val tabs: List<YouTubeChannelTab>,
    /** The Videos tab, which the page opens on. */
    val videos: YouTubeTabPage,
)

/** What a search result list holds; [LIVE] is YouTube's "Live" feature filter rather than a type. */
enum class YouTubeSearchType {
    ALL,
    VIDEOS,
    SHORTS,
    LIVE,
    CHANNELS,
    PLAYLISTS,
}

// The filters and their codes are the ones YouTube's own search filter sheet offers.

enum class YouTubeUploadDate(
    internal val code: Int,
) {
    ANY(0),
    TODAY(2),
    WEEK(3),
    MONTH(4),
    YEAR(5),
}

enum class YouTubeDuration(
    internal val code: Int,
) {
    ANY(0),
    UNDER_FOUR(1),
    FOUR_TO_TWENTY(3),
    OVER_TWENTY(2),
}

enum class YouTubeSearchSort(
    internal val code: Int,
) {
    RELEVANCE(0),
    POPULARITY(3),
}

data class YouTubeSearchFilters(
    val type: YouTubeSearchType = YouTubeSearchType.ALL,
    val uploaded: YouTubeUploadDate = YouTubeUploadDate.ANY,
    val duration: YouTubeDuration = YouTubeDuration.ANY,
    val sort: YouTubeSearchSort = YouTubeSearchSort.RELEVANCE,
)

/** The watch page around a video: its description, what plays after it, chapters and where comments and chat start. */
data class YouTubeWatchPage(
    val videoId: String,
    val description: String?,
    val viewsText: String?,
    val dateText: String?,
    /** Who posted it, with YouTube's own subscriber text. */
    val channel: YouTubeChannel?,
    val related: YouTubePage<YouTubeItem>,
    /** The video YouTube itself would autoplay next. */
    val autoplay: YouTubeVideo?,
    val chapters: List<YouTubeChapters.Chapter>,
    val commentsToken: String?,
    /** Present only while the video is live. */
    val liveChatToken: String?,
)

data class YouTubeComment(
    val author: String,
    val text: String,
    val time: String?,
    val likes: String?,
    val avatar: String?,
    val replies: String?,
    val pinned: Boolean,
)

data class YouTubeChatMessage(
    val id: String,
    val author: String,
    val text: String,
    val avatar: String?,
)

/** One live chat poll: new messages, the token for the next poll, and how long YouTube asks to wait for it. */
data class YouTubeChatBatch(
    val messages: List<YouTubeChatMessage>,
    val next: String?,
    val waitMs: Long,
)

/** The viewer's rating of a video on the account. */
enum class YouTubeRating {
    NONE,
    LIKE,
    DISLIKE,
}
