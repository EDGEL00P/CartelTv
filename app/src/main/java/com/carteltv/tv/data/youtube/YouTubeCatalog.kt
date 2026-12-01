package com.carteltv.tv.data.youtube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.util.Base64

/**
 * What YouTube lists, signed out: home, topics, search, channels, playlists and a video's watch page. Each call is one
 * InnerTube request on the client that answers it best (ANDROID_VR for home, search and playlists; WEB for the rest)
 * and returns null when the request fails, so a failed load never reads as an empty one.
 */
object YouTubeCatalog {
    private const val TAG = "CartelTube"
    private const val HOME = "FEwhat_to_watch"
    private const val PLAYLIST_BROWSE_PREFIX = "VL"
    private const val SUGGEST_URL = "https://suggestqueries.google.com/complete/search"

    // YouTube's search params are a protobuf: field 1 the order, field 2 the filters (1 upload date, 2 type,
    // 3 duration, 8 live). Every value fits one varint byte.
    private const val TAG_SORT = 0x08
    private const val TAG_FILTERS = 0x12
    private const val TAG_UPLOAD_DATE = 0x08
    private const val TAG_TYPE = 0x10
    private const val TAG_DURATION = 0x18
    private const val TAG_LIVE = 0x40
    private const val TYPE_VIDEO = 1
    private const val TYPE_CHANNEL = 2
    private const val TYPE_PLAYLIST = 3
    private const val TYPE_SHORTS = 9
    private const val LIVE_ON = 1

    // ── Browse ──

    /** The signed-out home feed's first page. */
    suspend fun home(): YouTubePage<YouTubeShelf>? =
        // The first page answers without visitor data, so a cold start does not wait for one to be minted.
        YouTubeApiClient
            .post("browse", browse(HOME), YouTubeApiClient.CLIENT_ANDROID_VR, vd = YouTubeApiClient.currentVisitorData())
            ?.let(YouTubeRenderers::shelves)

    suspend fun homeMore(token: String): YouTubePage<YouTubeShelf>? = vr("browse", continuation(token))?.let(YouTubeRenderers::shelves)

    /** A topic's page; only WEB answers topic channels with their shelves. */
    suspend fun topic(topic: YouTubeTopic): YouTubePage<YouTubeShelf>? = web("browse", browse(topic.channelId))?.let(YouTubeRenderers::shelves)

    suspend fun topicMore(token: String): YouTubePage<YouTubeShelf>? = web("browse", continuation(token))?.let(YouTubeRenderers::shelves)

    // ── Search ──

    suspend fun search(
        query: String,
        filters: YouTubeSearchFilters,
    ): YouTubePage<YouTubeItem>? {
        val params = searchParams(filters)?.let { ",\"params\":${quoted(it)}" }.orEmpty()
        return YouTubeApiClient
            .post("search", "\"query\":${quoted(query)}$params", searchClient(filters), vd = YouTubeApiClient.ensureVisitorData())
            ?.let(YouTubeRenderers::searchResults)
    }

    /** The page after one of [search]'s, asked of the client that answered it. */
    suspend fun searchMore(
        filters: YouTubeSearchFilters,
        token: String,
    ): YouTubePage<YouTubeItem>? =
        YouTubeApiClient
            .post("search", continuation(token), searchClient(filters), vd = YouTubeApiClient.ensureVisitorData())
            ?.let(YouTubeRenderers::searchResults)

    /** YouTube's completions for what has been typed so far. */
    suspend fun suggestions(prefix: String): List<String>? =
        withContext(Dispatchers.IO) {
            val url =
                SUGGEST_URL
                    .toHttpUrl()
                    .newBuilder()
                    .addQueryParameter("client", "firefox")
                    .addQueryParameter("ds", "yt")
                    .addQueryParameter("hl", "en")
                    .addQueryParameter("gl", "us")
                    .addQueryParameter("q", prefix)
                    .build()
            val request = Request.Builder().url(url).header("User-Agent", YouTubeRequestPolicy.UA_WEB).build()
            runCatching {
                YouTubeApiClient.client.newCall(request).execute().use { r ->
                    if (!r.isSuccessful) error("suggestions HTTP ${r.code}")
                    // The answer is [prefix, [completion, …], …].
                    val answer = YouTubeApiClient.json.parseToJsonElement(r.body?.string().orEmpty()) as? JsonArray
                    (answer?.getOrNull(1) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                        ?: error("suggestions: unexpected answer")
                }
            }.onFailure { android.util.Log.w(TAG, "suggestions failed: ${it.message}") }
                .getOrNull()
        }

    // ── Channels and playlists ──

    /** A channel's header and its Videos tab. */
    suspend fun channel(channelId: String): YouTubeChannelPage? {
        val root = web("browse", browse(channelId, YouTubeChannelTab.VIDEOS.params)) ?: return null
        val page = YouTubeRenderers.channelPage(root, channelId) ?: return null
        return page.copy(videos = page.videos.byChannel(page.channel))
    }

    suspend fun channelTab(
        channel: YouTubeChannel,
        tab: YouTubeChannelTab,
    ): YouTubeTabPage? = web("browse", browse(channel.id, tab.params))?.let { YouTubeRenderers.tabPage(it).byChannel(channel) }

    /** A tab listed again in another order. */
    suspend fun sort(
        channel: YouTubeChannel,
        choice: YouTubeSortChoice,
    ): YouTubeTabPage? = web("browse", continuation(choice.token))?.let { YouTubeRenderers.tabPage(it).byChannel(channel) }

    suspend fun tabMore(
        channel: YouTubeChannel,
        token: String,
    ): YouTubePage<YouTubeItem>? = web("browse", continuation(token))?.let { YouTubeRenderers.tabPage(it).page.byChannel(channel) }

    /** Any playlist, mix or album by id; null when the request fails or the id is not a playlist. */
    suspend fun playlist(id: String): YouTubePlaylistPage? = vr("browse", browse(PLAYLIST_BROWSE_PREFIX + id))?.let(YouTubeRenderers::playlist)

    suspend fun playlistMore(token: String): YouTubePage<YouTubeVideo>? =
        vr("browse", continuation(token))?.let(YouTubeRenderers::playlistContinuation)

    // ── Watching ──

    suspend fun watchPage(videoId: String): YouTubeWatchPage? =
        web("next", "\"videoId\":${quoted(videoId)}")?.let { YouTubeRenderers.watchPage(it, videoId) }

    /** A page of comments, from a watch page's [YouTubeWatchPage.commentsToken] or the page before. */
    suspend fun comments(token: String): YouTubePage<YouTubeComment>? = web("next", continuation(token))?.let(YouTubeRenderers::comments)

    /** Seek previews; null when the request fails or the video has none (live streams have none). */
    suspend fun storyboard(videoId: String): YouTubeStoryboard? =
        // Only the app clients' player answers carry the storyboard spec; WEB's does not.
        vr("player", "\"videoId\":${quoted(videoId)}")
            ?.obj("storyboards")
            ?.obj("playerStoryboardSpecRenderer")
            ?.str("spec")
            ?.let(YouTubeStoryboard::parse)

    /** A page of YouTube's vertical Shorts feed, from a Short's [YouTubeShort.sequenceParams] or the page before. */
    suspend fun shorts(sequenceParams: String): YouTubePage<YouTubeShort>? =
        web("reel/reel_watch_sequence", "\"sequenceParams\":${quoted(sequenceParams)}")?.let(YouTubeRenderers::shortsSequence)

    // ── Requests ──

    private suspend fun web(
        route: String,
        body: String,
    ): JsonObject? = YouTubeApiClient.post(route, body, YouTubeApiClient.CLIENT_WEB, vd = YouTubeApiClient.ensureVisitorData())

    // A continuation sent without visitor data has come back empty, so every request but home's first waits for it.
    private suspend fun vr(
        route: String,
        body: String,
    ): JsonObject? = YouTubeApiClient.post(route, body, YouTubeApiClient.CLIENT_ANDROID_VR, vd = YouTubeApiClient.ensureVisitorData())

    private fun browse(
        browseId: String,
        params: String? = null,
    ): String = "\"browseId\":${quoted(browseId)}" + params?.let { ",\"params\":${quoted(it)}" }.orEmpty()

    private fun continuation(token: String): String = "\"continuation\":${quoted(token)}"

    private fun quoted(value: String): String = JsonPrimitive(value).toString()

    // ANDROID_VR ignores the Shorts filter, so a Shorts search goes to WEB.
    private fun searchClient(filters: YouTubeSearchFilters): YouTubeApiClient.Identity =
        if (filters.type == YouTubeSearchType.SHORTS) YouTubeApiClient.CLIENT_WEB else YouTubeApiClient.CLIENT_ANDROID_VR

    private fun searchParams(filters: YouTubeSearchFilters): String? {
        val inner =
            buildList {
                if (filters.uploaded != YouTubeUploadDate.ANY) add(TAG_UPLOAD_DATE to filters.uploaded.code)
                typeCode(filters.type)?.let { add(TAG_TYPE to it) }
                if (filters.duration != YouTubeDuration.ANY) add(TAG_DURATION to filters.duration.code)
                if (filters.type == YouTubeSearchType.LIVE) add(TAG_LIVE to LIVE_ON)
            }.flatMap { it.toList() }
        val bytes =
            buildList {
                if (filters.sort != YouTubeSearchSort.RELEVANCE) addAll(listOf(TAG_SORT, filters.sort.code))
                if (inner.isNotEmpty()) addAll(listOf(TAG_FILTERS, inner.size) + inner)
            }
        if (bytes.isEmpty()) return null
        return Base64.getEncoder().encodeToString(ByteArray(bytes.size) { bytes[it].toByte() })
    }

    private fun typeCode(type: YouTubeSearchType): Int? =
        when (type) {
            YouTubeSearchType.ALL, YouTubeSearchType.LIVE -> null
            YouTubeSearchType.VIDEOS -> TYPE_VIDEO
            YouTubeSearchType.SHORTS -> TYPE_SHORTS
            YouTubeSearchType.CHANNELS -> TYPE_CHANNEL
            YouTubeSearchType.PLAYLISTS -> TYPE_PLAYLIST
        }

    // A channel's own tabs leave its name off every card.

    private fun YouTubeTabPage.byChannel(channel: YouTubeChannel): YouTubeTabPage = copy(page = page.byChannel(channel))

    private fun YouTubePage<YouTubeItem>.byChannel(channel: YouTubeChannel): YouTubePage<YouTubeItem> =
        copy(items = items.map { it.byChannel(channel) })

    private fun YouTubeItem.byChannel(channel: YouTubeChannel): YouTubeItem =
        when (this) {
            is YouTubeVideo -> {
                copy(
                    channel = this.channel ?: channel.name,
                    channelId = channelId ?: channel.id,
                    channelAvatar = channelAvatar ?: channel.avatar,
                )
            }

            is YouTubeShort -> {
                copy(channel = this.channel ?: channel.name, channelId = channelId ?: channel.id)
            }

            is YouTubePlaylist -> {
                copy(owner = owner ?: channel.name)
            }

            is YouTubeChannel -> {
                this
            }
        }
}
