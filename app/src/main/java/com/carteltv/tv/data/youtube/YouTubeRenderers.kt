package com.carteltv.tv.data.youtube

import android.net.Uri
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads InnerTube answers into listings. Pure: each function takes a parsed response and returns typed values, so
 * ANDROID_VR's compact renderers and WEB's rich grids and view models share one reader. A page's next token comes
 * from the container it pages, never from a search of the whole answer: headers and engagement panels carry
 * continuation tokens of their own.
 */
internal object YouTubeRenderers {
    /** The shelf for items an answer lists without a shelf of their own. */
    const val LOOSE_SHELF = "Recommended"

    private const val VIDEO_ID_LENGTH = 11
    private const val CHANNEL_ID_PREFIX = "UC"
    private const val CHANNEL_ID_MIN_LENGTH = 20
    private const val THUMB_BASE = "https://i.ytimg.com/vi/"
    private const val LIVE = "LIVE"
    private const val VERIFIED_ICON = "CHECK_CIRCLE_FILLED"
    private const val NOT_INTERESTED_ICON = "NOT_INTERESTED"
    private const val PLAYLIST_LABEL = "Playlist"
    private const val HANDLE_PREFIX = "@"
    private const val COMMENTS_SECTION = "comment-item-section"

    // YouTube's own separator in a video card's metadata line ("88M views · 1 month ago").
    private const val CARD_METADATA_SEPARATOR = " · "

    // Live chat asks for a wait with every poll; this covers an answer that leaves it out.
    private const val CHAT_WAIT_MS = 5_000L

    private const val LOCKUP_VIDEO = "LOCKUP_CONTENT_TYPE_VIDEO"
    private val LOCKUP_COLLECTIONS =
        setOf("LOCKUP_CONTENT_TYPE_PLAYLIST", "LOCKUP_CONTENT_TYPE_STATION", "LOCKUP_CONTENT_TYPE_PODCAST")

    private val VIDEO_RENDERERS =
        listOf("compactVideoRenderer", "videoRenderer", "gridVideoRenderer", "playlistVideoRenderer", "videoCardRenderer")
    private val CHANNEL_RENDERERS = listOf("compactChannelRenderer", "channelRenderer")
    private val BYLINES = listOf("longBylineText", "shortBylineText", "ownerText", "bylineText")
    private val SHELF_LISTS =
        listOf("verticalListRenderer", "horizontalListRenderer", "gridRenderer", "expandedShelfContentsRenderer")
    private val CONTINUATION_ENVELOPES =
        listOf("onResponseReceivedActions", "onResponseReceivedEndpoints", "onResponseReceivedCommands")
    private val CHAT_CONTINUATIONS = listOf("invalidationContinuationData", "timedContinuationData")

    private val AD_RENDERERS =
        setOf(
            "adSlotRenderer",
            "promotedSparklesWebRenderer",
            "promotedSparklesTextSearchRenderer",
            "promotedVideoRenderer",
            "compactPromotedVideoRenderer",
            "searchPyvRenderer",
            "displayAdRenderer",
            "inFeedAdLayoutRenderer",
            "videoMastheadAdV3Renderer",
            "statementBannerRenderer",
            "bannerPromoRenderer",
        )

    // ── Listings ──

    /** A browse answer as shelves: a home or topic page, or the next page of one. */
    fun shelves(root: JsonObject): YouTubePage<YouTubeShelf> {
        val tab = tabContent(root)
        val list =
            tab?.obj("sectionListRenderer")
                ?: tab?.obj("richGridRenderer")
                ?: root.obj("continuationContents")?.obj("sectionListContinuation")
        val entries = list?.arr("contents") ?: continuationItems(root)
        val listing = Listing()
        collect(entries, listing)
        return YouTubePage(listing.shelves(), nextContinuation(list) ?: trailingContinuation(entries))
    }

    /** A search answer or its next page, from either client, in YouTube's order. */
    fun searchResults(root: JsonObject): YouTubePage<YouTubeItem> {
        val contents = root.obj("contents")
        contents?.obj("sectionListRenderer")?.arr("contents")?.let { sections ->
            return YouTubePage(items(sections), sections.firstNotNullOfOrNull { nextContinuation(it.obj("itemSectionRenderer")) })
        }
        root.obj("continuationContents")?.obj("itemSectionContinuation")?.let { section ->
            return YouTubePage(items(section.arr("contents").orEmpty()), nextContinuation(section))
        }
        val entries =
            contents
                ?.obj("twoColumnSearchResultsRenderer")
                ?.obj("primaryContents")
                ?.obj("sectionListRenderer")
                ?.arr("contents")
                ?: continuationItems(root)
        return listPage(entries)
    }

    /** A WEB channel page opened on one of its tabs. */
    fun channelPage(
        root: JsonObject,
        channelId: String,
    ): YouTubeChannelPage? {
        val header = root.obj("header")?.obj("pageHeaderRenderer")?.obj("content")?.obj("pageHeaderViewModel")
        val meta = root.obj("metadata")?.obj("channelMetadataRenderer")
        val name =
            header?.obj("title")?.obj("dynamicTextViewModel")?.obj("text")?.str("content")
                ?: meta?.str("title")
                ?: return null
        val facts = metadataRows(header?.obj("metadata")).flatten().mapNotNull { it.str("content") }
        val avatar =
            header?.obj("image")?.find("avatarViewModel")?.obj("image")?.arr("sources").largestUrl()
                ?: meta?.obj("avatar")?.arr("thumbnails").largestUrl()
        return YouTubeChannelPage(
            channel =
                YouTubeChannel(
                    id = channelId,
                    name = name,
                    avatar = avatar,
                    subscribers = facts.firstOrNull(::isSubscriberCount),
                    handle = facts.firstOrNull { it.startsWith(HANDLE_PREFIX) },
                ),
            banner = header?.obj("banner")?.obj("imageBannerViewModel")?.obj("image")?.arr("sources").largestUrl(),
            videoCount = facts.firstOrNull { !it.startsWith(HANDLE_PREFIX) && !isSubscriberCount(it) },
            description =
                header?.obj("description")?.obj("descriptionPreviewViewModel")?.obj("description")?.str("content")
                    ?: meta?.str("description"),
            tabs = channelTabs(root),
            videos = tabPage(root),
        )
    }

    /** A channel tab, a re-sort of it, or its next page: the items, and the orders the tab offers. */
    fun tabPage(root: JsonObject): YouTubeTabPage {
        val tab = tabContent(root)
        val grid = tab?.obj("richGridRenderer")
        val entries = grid?.arr("contents") ?: tab?.obj("sectionListRenderer")?.arr("contents") ?: continuationItems(root)
        // A re-sort answers with the chip bar again, ahead of the items.
        val chips = grid?.obj("header")?.obj("chipBarViewModel") ?: entries.firstNotNullOfOrNull { it.obj("chipBarViewModel") }
        return YouTubeTabPage(listPage(entries), sorts(chips))
    }

    /** An ANDROID_VR playlist browse (`VL` + id): its header and first page of videos. */
    fun playlist(root: JsonObject): YouTubePlaylistPage? {
        val header = root.obj("header")?.obj("playlistHeaderRenderer") ?: return null
        val list =
            tabContent(root)
                ?.obj("sectionListRenderer")
                ?.arr("contents")
                ?.firstNotNullOfOrNull { it.obj("playlistVideoListRenderer") }
        val playlist =
            YouTubePlaylist(
                id = header.str("playlistId") ?: return null,
                title = header.obj("title").text() ?: return null,
                owner = header.obj("ownerText").text(),
                videoCount = header.obj("numVideosText").text(),
                thumb =
                    header
                        .obj("playlistHeaderBanner")
                        ?.obj("heroPlaylistThumbnailRenderer")
                        ?.obj("thumbnail")
                        ?.arr("thumbnails")
                        .largestUrl(),
            )
        return YouTubePlaylistPage(playlist, playlistVideos(list))
    }

    fun playlistContinuation(root: JsonObject): YouTubePage<YouTubeVideo> =
        playlistVideos(root.obj("continuationContents")?.obj("playlistVideoListContinuation"))

    /** A WEB `next` answer for a video: what surrounds it on its watch page. */
    fun watchPage(
        root: JsonObject,
        videoId: String,
    ): YouTubeWatchPage {
        val watch = root.obj("contents")?.obj("twoColumnWatchNextResults")
        val sections = watch?.obj("results")?.obj("results")?.arr("contents").orEmpty()
        val primary = sections.firstNotNullOfOrNull { it.obj("videoPrimaryInfoRenderer") }
        val secondary = sections.firstNotNullOfOrNull { it.obj("videoSecondaryInfoRenderer") }
        val views = primary?.obj("viewCount")?.obj("videoViewCountRenderer")
        val related = listPage(watch?.obj("secondaryResults")?.obj("secondaryResults")?.arr("results").orEmpty())
        val autoplayId =
            watch
                ?.obj("autoplay")
                ?.obj("autoplay")
                ?.arr("sets")
                ?.firstOrNull()
                ?.obj("autoplayVideo")
                ?.obj("watchEndpoint")
                ?.str("videoId")
        val comments =
            sections
                .mapNotNull { it.obj("itemSectionRenderer") }
                .firstOrNull { it.str("sectionIdentifier") == COMMENTS_SECTION }
        return YouTubeWatchPage(
            videoId = videoId,
            description = secondary?.obj("attributedDescription")?.str("content")?.takeIf(String::isNotBlank),
            viewsText = views?.obj("viewCount").text(),
            dateText = primary?.obj("dateText").text(),
            channel = secondary?.obj("owner")?.obj("videoOwnerRenderer")?.let(::owner),
            related = related,
            autoplay = related.items.firstOrNull { it.key == autoplayId } as? YouTubeVideo ?: overlayAutoplay(root),
            chapters = YouTubeChapters.parse(root),
            commentsToken = comments?.arr("contents")?.let(::trailingContinuation),
            liveChatToken =
                watch
                    ?.obj("conversationBar")
                    ?.obj("liveChatRenderer")
                    ?.arr("continuations")
                    ?.firstNotNullOfOrNull { it.obj("reloadContinuationData")?.str("continuation") }
                    ?.takeIf { views?.bool("isLive") == true },
        )
    }

    /** A page of top-level comments. The text lives in entity mutations, keyed from each thread's view model. */
    fun comments(root: JsonObject): YouTubePage<YouTubeComment> {
        val entries = continuationItems(root)
        val payloads =
            root
                .obj("frameworkUpdates")
                ?.obj("entityBatchUpdate")
                ?.arr("mutations")
                .orEmpty()
                .mapNotNull { m -> m.str("entityKey")?.let { key -> m.obj("payload")?.obj("commentEntityPayload")?.let { key to it } } }
                .toMap()
        val comments =
            entries.mapNotNull { entry ->
                val view = entry.obj("commentThreadRenderer")?.obj("commentViewModel")?.obj("commentViewModel")
                view?.str("commentKey")?.let(payloads::get)?.let { comment(it, pinned = view.str("pinnedText") != null) }
            }
        // Each thread's replies close with a token of their own; the page's is the one closing the list.
        return YouTubePage(comments, trailingContinuation(entries))
    }

    /** A page of YouTube's vertical Shorts feed. It starts after the Short it was opened from. */
    fun shortsSequence(root: JsonObject): YouTubePage<YouTubeShort> {
        val shorts =
            root.arr("entries").orEmpty().mapNotNull { entry ->
                val endpoint = entry.obj("command")?.obj("reelWatchEndpoint") ?: return@mapNotNull null
                // Only the first few entries ship their player response; the rest are ids and art.
                val details = endpoint.obj("unserializedPrefetchData")?.obj("playerResponse")?.obj("videoDetails")
                YouTubeShort(
                    videoId = endpoint.str("videoId") ?: return@mapNotNull null,
                    title = details?.str("title"),
                    viewsText = null,
                    thumb = endpoint.obj("thumbnail")?.arr("thumbnails").largestUrl(),
                    sequenceParams = null,
                    channel = details?.str("author"),
                    channelId = details?.str("channelId"),
                )
            }
        return YouTubePage(shorts, root.obj("continuationEndpoint")?.obj("continuationCommand")?.str("token"))
    }

    /** One live chat poll; null when the answer is no chat at all (the stream ended or the token died). */
    fun chat(root: JsonObject): YouTubeChatBatch? {
        val chat = root.obj("continuationContents")?.obj("liveChatContinuation") ?: return null
        val messages =
            chat.arr("actions").orEmpty().mapNotNull { action ->
                val m = action.obj("addChatItemAction")?.obj("item")?.obj("liveChatTextMessageRenderer") ?: return@mapNotNull null
                YouTubeChatMessage(
                    id = m.str("id") ?: return@mapNotNull null,
                    author = m.obj("authorName").text() ?: return@mapNotNull null,
                    text = chatText(m.obj("message")) ?: return@mapNotNull null,
                    avatar = m.obj("authorPhoto")?.arr("thumbnails").largestUrl(),
                )
            }
        val next = chat.arr("continuations").orEmpty().firstNotNullOfOrNull { c -> CHAT_CONTINUATIONS.firstNotNullOfOrNull(c::obj) }
        return YouTubeChatBatch(messages, next?.str("continuation"), next?.long("timeoutMs") ?: CHAT_WAIT_MS)
    }

    // ── Items ──

    private fun item(o: JsonObject): YouTubeItem? {
        if (o.keys.any { it in AD_RENDERERS }) return null
        o.obj("richItemRenderer")?.obj("content")?.let { return item(it) }
        VIDEO_RENDERERS.firstNotNullOfOrNull(o::obj)?.let { return video(it) }
        CHANNEL_RENDERERS.firstNotNullOfOrNull(o::obj)?.let { return channel(it) }
        o.obj("compactPlaylistRenderer")?.let { return compactPlaylist(it) }
        o.obj("lockupViewModel")?.let { return lockup(it) }
        o.obj("shortsLockupViewModel")?.let { return shortsLockup(it) }
        return null
    }

    private fun video(v: JsonObject): YouTubeVideo? {
        val id = v.str("videoId") ?: return null
        val title = v.obj("title").text() ?: return null
        val duration =
            v.obj("lengthText").text()
                ?: v.arr("thumbnailOverlays")?.firstNotNullOfOrNull { it.obj("thumbnailOverlayTimeStatusRenderer")?.obj("text").text() }
        // A video card puts views and age in one line instead of a field each.
        val card = v.obj("metadataText").text()?.split(CARD_METADATA_SEPARATOR).orEmpty()
        val views = v.obj("viewCountText").text() ?: v.obj("shortViewCountText").text() ?: card.firstOrNull(::isViewCount)
        val badges = badgeLabels(v)
        return YouTubeVideo(
            videoId = id,
            title = title,
            channel = BYLINES.firstNotNullOfOrNull { v.obj(it).text() },
            duration = duration,
            thumb = v.obj("thumbnail")?.arr("thumbnails").largestUrl() ?: fallbackThumb(id),
            channelId = channelId(v),
            publishedText = v.obj("publishedTimeText").text() ?: card.firstOrNull { it != views },
            viewsText = views,
            channelAvatar =
                v
                    .obj("channelThumbnailSupportedRenderers")
                    ?.obj("channelThumbnailWithLinkRenderer")
                    ?.obj("thumbnail")
                    ?.arr("thumbnails")
                    .largestUrl(),
            verified = badges.any { it.contains("verified", ignoreCase = true) },
            isLive = isLive(duration, views) || badges.any { it.equals(LIVE, ignoreCase = true) },
            notInterestedToken = notInterestedToken(v),
        )
    }

    private fun lockup(l: JsonObject): YouTubeItem? {
        val id = l.str("contentId") ?: return null
        val meta = l.obj("metadata")?.obj("lockupMetadataViewModel") ?: return null
        val title = meta.obj("title")?.str("content") ?: return null
        val rows = metadataRows(meta.obj("metadata"))
        return when (l.str("contentType")) {
            LOCKUP_VIDEO, null -> lockupVideo(l, id, title, meta, rows)
            in LOCKUP_COLLECTIONS -> lockupCollection(l, id, title, rows)
            else -> null
        }
    }

    private fun lockupVideo(
        l: JsonObject,
        id: String,
        title: String,
        meta: JsonObject,
        rows: List<List<JsonObject>>,
    ): YouTubeVideo? {
        if (id.length != VIDEO_ID_LENGTH) return null
        // The channel heads the rows, except on the channel's own page, where views and age are the only row.
        val byline = rows.takeIf { it.size > 1 }?.first()?.firstOrNull()
        val stats = rows.drop(if (byline != null) 1 else 0).flatten().mapNotNull { it.str("content") }
        val views = stats.firstOrNull(::isViewCount)
        val image = l.obj("contentImage")?.obj("thumbnailViewModel")
        val duration = image?.arr("overlays")?.firstNotNullOfOrNull(::overlayBadge)
        return YouTubeVideo(
            videoId = id,
            title = title,
            // Lockup bylines can arrive with trailing space, which showed as a double gap before the views.
            channel = byline?.str("content")?.trim(),
            duration = duration,
            thumb = image?.obj("image")?.arr("sources").largestUrl() ?: fallbackThumb(id),
            channelId = channelId(l),
            publishedText = stats.firstOrNull { it != views },
            viewsText = views,
            channelAvatar = meta.obj("image")?.find("avatarViewModel")?.obj("image")?.arr("sources").largestUrl(),
            verified = byline?.arr("attachmentRuns")?.any { it.find("clientResource")?.str("imageName") == VERIFIED_ICON } == true,
            isLive = isLive(duration, views),
        )
    }

    /** A playlist, mix station or podcast lockup: all open as playlists. */
    private fun lockupCollection(
        l: JsonObject,
        id: String,
        title: String,
        rows: List<List<JsonObject>>,
    ): YouTubePlaylist {
        val image = l.obj("contentImage")?.obj("collectionThumbnailViewModel")?.obj("primaryThumbnail")?.obj("thumbnailViewModel")
        return YouTubePlaylist(
            id = id,
            title = title,
            owner = rows.firstOrNull()?.firstOrNull()?.str("content")?.takeIf { it != PLAYLIST_LABEL },
            videoCount = image?.arr("overlays")?.firstNotNullOfOrNull(::overlayBadge),
            thumb = image?.obj("image")?.arr("sources").largestUrl(),
        )
    }

    private fun shortsLockup(s: JsonObject): YouTubeShort? {
        val endpoint = s.obj("onTap")?.obj("innertubeCommand")?.obj("reelWatchEndpoint") ?: return null
        val overlay = s.obj("overlayMetadata")
        // The lockup's own art is YouTube's chosen portrait cover; the endpoint's is only the first frame.
        val cover =
            s
                .obj("thumbnailViewModel")
                ?.obj("thumbnailViewModel")
                ?.obj("image")
                ?.arr("sources")
                ?.maxByOrNull { it.long("height") ?: 0L }
                ?.str("url")
        return YouTubeShort(
            videoId = endpoint.str("videoId") ?: return null,
            title = overlay?.obj("primaryText")?.str("content"),
            viewsText = overlay?.obj("secondaryText")?.str("content"),
            thumb = cover ?: endpoint.obj("thumbnail")?.arr("thumbnails").largestUrl(),
            sequenceParams = endpoint.str("sequenceParams"),
        )
    }

    private fun channel(c: JsonObject): YouTubeChannel? {
        // The two count fields hold the handle and the subscriber count, in either order by client.
        val counts = listOfNotNull(c.obj("subscriberCountText").text(), c.obj("videoCountText").text())
        return YouTubeChannel(
            id = c.str("channelId") ?: return null,
            name = c.obj("title").text() ?: c.obj("displayName").text() ?: return null,
            avatar = c.obj("thumbnail")?.arr("thumbnails").largestUrl(),
            subscribers = counts.firstOrNull(::isSubscriberCount),
            handle = counts.firstOrNull { it.startsWith(HANDLE_PREFIX) },
        )
    }

    /** A watch page's uploader, which names its channel only through the link it opens. */
    private fun owner(o: JsonObject): YouTubeChannel? =
        YouTubeChannel(
            id = o.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("browseId") ?: return null,
            name = o.obj("title").text() ?: return null,
            avatar = o.obj("thumbnail")?.arr("thumbnails").largestUrl(),
            subscribers = o.obj("subscriberCountText").text(),
        )

    private fun compactPlaylist(p: JsonObject): YouTubePlaylist? =
        YouTubePlaylist(
            id = p.str("playlistId") ?: return null,
            title = p.obj("title").text() ?: return null,
            owner = p.obj("shortBylineText").text() ?: p.obj("longBylineText").text(),
            videoCount = p.obj("videoCountText").text(),
            thumb = p.obj("thumbnail")?.arr("thumbnails").largestUrl(),
        )

    private fun comment(
        payload: JsonObject,
        pinned: Boolean,
    ): YouTubeComment? {
        val author = payload.obj("author")
        val properties = payload.obj("properties")
        val toolbar = payload.obj("toolbar")
        return YouTubeComment(
            author = author?.str("displayName") ?: return null,
            text = properties?.obj("content")?.str("content")?.takeIf(String::isNotBlank) ?: return null,
            time = properties.str("publishedTime"),
            // A comment without likes or replies sends a blank count.
            likes = toolbar?.str("likeCountNotliked")?.takeIf(String::isNotBlank),
            avatar = author.str("avatarThumbnailUrl"),
            replies = toolbar?.str("replyCount")?.takeIf(String::isNotBlank),
            pinned = pinned,
        )
    }

    /** The video YouTube's end screen counts down to, for a related list that does not hold it. */
    private fun overlayAutoplay(root: JsonObject): YouTubeVideo? {
        val next =
            root
                .obj("playerOverlays")
                ?.obj("playerOverlayRenderer")
                ?.obj("autoplay")
                ?.obj("playerOverlayAutoplayRenderer")
                ?: return null
        val id = next.str("videoId") ?: return null
        return YouTubeVideo(
            videoId = id,
            title = next.obj("videoTitle").text() ?: return null,
            channel = next.obj("byline").text(),
            duration = null,
            thumb = next.obj("background")?.arr("thumbnails").largestUrl() ?: fallbackThumb(id),
            channelId = channelId(next.obj("byline")),
            viewsText = next.obj("shortViewCountText").text(),
        )
    }

    // ── Walking listings ──

    /** What one walk over an answer's entries found: titled shelves, and items listed loose around them. */
    private class Listing {
        val shelves = ArrayList<YouTubeShelf>()
        val loose = ArrayList<YouTubeItem>()

        fun shelves(): List<YouTubeShelf> =
            buildList {
                if (loose.isNotEmpty()) add(YouTubeShelf(LOOSE_SHELF, loose.distinctBy { it.key }))
                addAll(shelves)
            }
    }

    private class RawShelf(
        val title: String?,
        val entries: List<JsonElement>,
    )

    private fun collect(
        entries: List<JsonElement>,
        into: Listing,
    ) {
        for (entry in entries) {
            val o = entry.obj() ?: continue
            val shelf = shelfOf(o)
            val section = sectionEntries(o)
            when {
                shelf != null -> {
                    val items = items(shelf.entries)
                    when {
                        shelf.title == null -> into.loose += items
                        items.isNotEmpty() -> into.shelves += YouTubeShelf(shelf.title, items)
                    }
                }

                section != null -> {
                    collect(section, into)
                }

                else -> {
                    item(o)?.let(into.loose::add)
                }
            }
        }
    }

    /** The items under [entries] in order, each once, however shelves and sections nest them. */
    private fun items(entries: List<JsonElement>): List<YouTubeItem> {
        val out = ArrayList<YouTubeItem>()
        flatten(entries, out)
        return out.distinctBy { it.key }
    }

    private fun flatten(
        entries: List<JsonElement>,
        into: MutableList<YouTubeItem>,
    ) {
        for (entry in entries) {
            val o = entry.obj() ?: continue
            val nested = shelfOf(o)?.entries ?: sectionEntries(o)
            if (nested != null) flatten(nested, into) else item(o)?.let(into::add)
        }
    }

    private fun shelfOf(o: JsonObject): RawShelf? {
        o.obj("shelfRenderer")?.let { s ->
            val content = s.obj("content")
            return RawShelf(s.obj("title").text(), SHELF_LISTS.firstNotNullOfOrNull { content?.obj(it)?.arr("items") }.orEmpty())
        }
        o.obj("richShelfRenderer")?.let { return RawShelf(it.obj("title").text(), it.arr("contents").orEmpty()) }
        o.obj("reelShelfRenderer")?.let { return RawShelf(it.obj("title").text(), it.arr("items").orEmpty()) }
        o.obj("horizontalCardListRenderer")?.let {
            return RawShelf(it.obj("header")?.obj("richListHeaderRenderer")?.obj("title").text(), it.arr("cards").orEmpty())
        }
        o.obj("gridShelfViewModel")?.let {
            return RawShelf(it.obj("header")?.obj("sectionHeaderViewModel")?.obj("headline")?.str("content"), it.arr("contents").orEmpty())
        }
        o.obj("gridRenderer")?.let { return RawShelf(null, it.arr("items").orEmpty()) }
        return null
    }

    /** The entries of a section, which groups items or shelves without a title of its own; an account playlist is one. */
    private fun sectionEntries(o: JsonObject): List<JsonElement>? =
        o.obj("itemSectionRenderer")?.arr("contents")
            ?: o.obj("richSectionRenderer")?.obj("content")?.let(::listOf)
            ?: o.obj("playlistVideoListRenderer")?.arr("contents")

    /** The content of the tab a browse answer opened: the first with entries (ANDROID_VR's home adds tabs that only reload). */
    private fun tabContent(root: JsonObject): JsonObject? {
        val results = root.obj("contents")?.let { it.obj("singleColumnBrowseResultsRenderer") ?: it.obj("twoColumnBrowseResultsRenderer") }
        return results?.arr("tabs").orEmpty().firstNotNullOfOrNull { tab ->
            tab.obj("tabRenderer")?.obj("content")?.takeIf { content ->
                (content.obj("sectionListRenderer") ?: content.obj("richGridRenderer"))?.arr("contents").orEmpty().isNotEmpty()
            }
        }
    }

    private fun listPage(entries: List<JsonElement>): YouTubePage<YouTubeItem> = YouTubePage(items(entries), trailingContinuation(entries))

    private fun playlistVideos(list: JsonObject?): YouTubePage<YouTubeVideo> =
        YouTubePage(items(list?.arr("contents").orEmpty()).filterIsInstance<YouTubeVideo>(), nextContinuation(list))

    // ── Continuations ──

    /** ANDROID_VR's next page, kept on the container it pages; its `reloadContinuationData` only reloads the same page. */
    private fun nextContinuation(container: JsonObject?): String? =
        container?.arr("continuations")?.firstNotNullOfOrNull { it.obj("nextContinuationData")?.str("continuation") }

    /** WEB's next page: the `continuationItemRenderer` closing a list, or closing the list's last section or grid. */
    private fun trailingContinuation(entries: List<JsonElement>): String? {
        val last = entries.lastOrNull()?.obj() ?: return null
        last.obj("continuationItemRenderer")?.let { return it.obj("continuationEndpoint")?.obj("continuationCommand")?.str("token") }
        return (shelfOf(last)?.entries ?: sectionEntries(last))?.let(::trailingContinuation)
    }

    /** The entries a WEB continuation answer carries, from whichever envelope its route uses. */
    private fun continuationItems(root: JsonObject): List<JsonElement> =
        CONTINUATION_ENVELOPES.flatMap { root.arr(it).orEmpty() }.flatMap { action ->
            (action.obj("appendContinuationItemsAction") ?: action.obj("reloadContinuationItemsCommand"))
                ?.arr("continuationItems")
                .orEmpty()
        }

    private fun sorts(chips: JsonObject?): List<YouTubeSortChoice> =
        chips?.arr("chips").orEmpty().mapNotNull { chip ->
            val view = chip.obj("chipViewModel") ?: return@mapNotNull null
            YouTubeSortChoice(
                order = YouTubeSortOrder.entries.firstOrNull { it.label == view.str("text") } ?: return@mapNotNull null,
                token =
                    view
                        .obj("tapCommand")
                        ?.obj("innertubeCommand")
                        ?.obj("continuationCommand")
                        ?.str("token") ?: return@mapNotNull null,
                selected = view.bool("selected") == true,
            )
        }

    /** The tabs this app shows that the channel has, matched by browse params (YouTube sends them URL-encoded). */
    private fun channelTabs(root: JsonObject): List<YouTubeChannelTab> {
        val offered =
            root
                .obj("contents")
                ?.obj("twoColumnBrowseResultsRenderer")
                ?.arr("tabs")
                .orEmpty()
                .mapNotNullTo(HashSet()) { it.obj("tabRenderer")?.obj("endpoint")?.obj("browseEndpoint")?.str("params")?.let(Uri::decode) }
        return YouTubeChannelTab.entries.filter { it.params in offered }
    }

    // ── Fields ──

    /** A view model's metadata rows, each as the text nodes of its parts. */
    private fun metadataRows(metadata: JsonObject?): List<List<JsonObject>> =
        metadata?.obj("contentMetadataViewModel")?.arr("metadataRows").orEmpty().map { row ->
            row.arr("metadataParts").orEmpty().mapNotNull { it.obj("text") }
        }

    /** A lockup thumbnail's badge text (a duration, LIVE, or a playlist's count), in either overlay shape. */
    private fun overlayBadge(overlay: JsonElement): String? {
        val badges =
            overlay.obj("thumbnailBottomOverlayViewModel")?.arr("badges")
                ?: overlay.obj("thumbnailOverlayBadgeViewModel")?.arr("thumbnailBadges")
        return badges?.firstNotNullOfOrNull { it.obj("thumbnailBadgeViewModel")?.str("text") }
    }

    /** Verified, NEW and LIVE chips, read through every shape YouTube labels them with. */
    private fun badgeLabels(v: JsonObject): List<String> =
        (v.arr("ownerBadges").orEmpty() + v.arr("badges").orEmpty()).mapNotNull { node ->
            val badge = node.obj("metadataBadgeRenderer") ?: return@mapNotNull null
            badge.obj("label").text()
                ?: badge.str("tooltip")
                ?: badge.obj("accessibility")?.obj("accessibilityData")?.str("label")
        }

    /** The feedback token behind a signed-in listing's "Not interested" menu entry. */
    private fun notInterestedToken(v: JsonObject): String? =
        v.obj("menu")?.obj("menuRenderer")?.arr("items").orEmpty().firstNotNullOfOrNull { entry ->
            entry
                .obj("menuServiceItemRenderer")
                ?.takeIf { it.obj("icon")?.str("iconType") == NOT_INTERESTED_ICON }
                ?.obj("serviceEndpoint")
                ?.obj("feedbackEndpoint")
                ?.str("feedbackToken")
        }

    /** The first channel `browseId` anywhere inside a renderer: its byline's link. */
    private fun channelId(node: JsonElement?): String? {
        when (node) {
            is JsonObject -> {
                node.str("browseId")?.takeIf { it.startsWith(CHANNEL_ID_PREFIX) && it.length >= CHANNEL_ID_MIN_LENGTH }?.let { return it }
                for (child in node.values) channelId(child)?.let { return it }
            }

            is JsonArray -> {
                for (child in node) channelId(child)?.let { return it }
            }

            else -> {}
        }
        return null
    }

    /** A chat message's words, with each emoji as its character or, for a channel's own emoji, its shortcut. */
    private fun chatText(message: JsonObject?): String? =
        message
            ?.arr("runs")
            ?.mapNotNull { run ->
                run.str("text") ?: run.obj("emoji")?.let { emoji ->
                    if (emoji.bool("isCustomEmoji") == true) emoji.arr("shortcuts")?.firstOrNull()?.let { (it as? JsonPrimitive)?.content } else emoji.str("emojiId")
                }
            }?.joinToString("")
            ?.takeIf(String::isNotBlank)

    private fun isViewCount(text: String): Boolean = text.contains("view", ignoreCase = true) || text.contains("watching", ignoreCase = true)

    private fun isSubscriberCount(text: String): Boolean = text.contains("subscriber", ignoreCase = true)

    private fun isLive(
        duration: String?,
        views: String?,
    ): Boolean = duration.equals(LIVE, ignoreCase = true) || views?.contains("watching", ignoreCase = true) == true

    private fun fallbackThumb(videoId: String): String = "$THUMB_BASE$videoId/hqdefault.jpg"
}
