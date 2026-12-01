package com.carteltv.tv.ui.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.youtube.YouTubeCatalog
import com.carteltv.tv.data.youtube.YouTubeChatEvent
import com.carteltv.tv.data.youtube.YouTubeChatMessage
import com.carteltv.tv.data.youtube.YouTubeComment
import com.carteltv.tv.data.youtube.YouTubeLiveChat
import com.carteltv.tv.data.youtube.YouTubeVideo
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.listRow
import com.carteltv.tv.ui.components.listRowDim
import com.carteltv.tv.ui.components.shimmer
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.player.PickerHeader
import com.carteltv.tv.ui.player.PlayerChrome
import com.carteltv.tv.ui.player.PlayerGlyph
import com.carteltv.tv.ui.player.PlayerGlyphIcon
import com.carteltv.tv.ui.player.playerPane
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

/* CARTEL · YOUTUBE player panels: the comments and the queue beside the video, and a live stream's chat over it. */

private val PaneWidth = 420.dp
private val ChatWidth = 340.dp
private val CommentAvatarSize = 32.dp
private val ChatAvatarSize = 24.dp
private val QueueArtWidth = 112.dp
private val QueueArtHeight = 63.dp
private val SkeletonLine = 14.dp
private val PaneShape = RoundedCornerShape(ThemeSpec.Card.cornerLg)
private val ArtShape = RoundedCornerShape(ThemeSpec.Card.cornerSm)

private const val COMMENT_LINES = 4
private const val CHAT_LINES = 3
private const val SKELETON_ROWS = 5

/** The next page is asked for once focus is this close to the last comment. */
private const val PAGE_AHEAD = 3

/** Messages kept on screen; older ones scroll away for good. */
private const val CHAT_KEPT = 60

/** A modal pane at the right of the picture: it holds the remote until Back, which the player overlay owns, closes it. */
@Composable
private fun SidePane(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().dismissScrim(onDismiss))
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(vertical = ThemeSpec.Safe.vertical)
                .padding(end = ThemeSpec.Safe.horizontal)
                .fillMaxHeight()
                .width(PaneWidth)
                .trapFocus()
                .playerPane(PaneShape)
                .padding(ThemeSpec.Space.lg),
            content = content,
        )
    }
}

// ── Comments ──

/**
 * A video's comments from [token], a page at a time as focus nears the end. Focus starts on the first comment, or on
 * Retry when they failed; until then it stays on the deck's Comments key that opened the pane.
 */
@Composable
internal fun YouTubeCommentsPanel(
    feed: YouTubeFeed<YouTubeComment>,
    token: String,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(token) { feed.show(token, { YouTubeCatalog.comments(token) }, YouTubeCatalog::comments) }
    val first = remember { FocusRequester() }
    val retry = remember { FocusRequester() }
    val target =
        when {
            feed.items.isNotEmpty() -> first
            feed.status == FeedStatus.FAILED -> retry
            else -> null
        }
    LaunchedEffect(target) { target?.let { suspendRunCatching { it.awaitFocus() } } }

    SidePane(onDismiss) {
        PickerHeader(PlayerGlyph.COMMENTS, stringResource(R.string.player_comments), null, stringResource(R.string.player_press_back_to_close))
        when {
            feed.items.isNotEmpty() -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                    itemsIndexed(feed.items, contentType = { _, _ -> COMMENT }) { index, comment ->
                        CommentRow(
                            comment,
                            Modifier
                                .then(if (index == 0) Modifier.focusRequester(first) else Modifier)
                                .onFocusChanged { if (it.isFocused && index >= feed.items.size - PAGE_AHEAD) feed.loadMore() },
                        )
                    }
                    if (feed.hasMore) item(contentType = SKELETON) { CommentSkeleton() }
                }
            }

            feed.status == FeedStatus.FAILED -> {
                PaneMessage(stringResource(R.string.youtube_comments_failed))
                ActionButton(
                    stringResource(R.string.catalog_retry),
                    filled = true,
                    modifier = Modifier.padding(top = ThemeSpec.Space.md).focusRequester(retry),
                    onClick = feed::retry,
                )
            }

            feed.status == FeedStatus.READY -> {
                PaneMessage(stringResource(R.string.youtube_no_comments))
            }

            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) { repeat(SKELETON_ROWS) { CommentSkeleton() } }
            }
        }
    }
}

/** One comment; OK opens the whole text when it runs past its lines. */
@Composable
private fun CommentRow(
    comment: YouTubeComment,
    modifier: Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    var whole by remember { mutableStateOf(false) }
    val dim = listRowDim(focused)
    Row(
        modifier
            .fillMaxWidth()
            .listRow(focused, pressed)
            .clickableTv(interaction) { whole = !whole }
            .padding(ThemeSpec.Space.md),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        CardArtwork(comment.avatar, comment.author, Modifier.size(CommentAvatarSize).clip(CircleShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
            if (comment.pinned) {
                Text(
                    stringResource(R.string.youtube_comment_pinned),
                    fontSize = ThemeSpec.Type.micro,
                    fontWeight = FontWeight.Bold,
                    color = ThemeSemantics.accentBright,
                    maxLines = 1,
                )
            }
            Text(
                listOfNotNull(comment.author, comment.time).joinToString(META_SEPARATOR),
                fontSize = ThemeSpec.Type.label,
                fontWeight = FontWeight.SemiBold,
                color = ThemeSemantics.textEmphatic,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                comment.text,
                fontSize = ThemeSpec.Type.label,
                color = dim,
                lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.label, COMMENT_LEADING),
                maxLines = if (whole) Int.MAX_VALUE else COMMENT_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            val counts =
                listOfNotNull(
                    comment.likes?.let { pluralStringResource(R.plurals.youtube_comment_likes, quantityOf(it), it) },
                    comment.replies?.let { pluralStringResource(R.plurals.youtube_comment_replies, quantityOf(it), it) },
                )
            if (counts.isNotEmpty()) {
                Text(counts.joinToString(META_SEPARATOR), fontSize = ThemeSpec.Type.micro, color = dim, maxLines = 1)
            }
        }
    }
}

private const val COMMENT = "comment"
private const val SKELETON = "skeleton"
private const val COMMENT_LEADING = 1.4f

// YouTube sends counts as display text ("1.2K"); only the digits pick the plural form.
private fun quantityOf(count: String): Int = count.filter(Char::isDigit).toIntOrNull() ?: 0

/** A comment on its way in, in the shape it will have. */
@Composable
private fun CommentSkeleton() {
    val block = Modifier.clip(RoundedCornerShape(ThemeSpec.Card.cornerXs)).background(PlayerChrome.well)
    Row(
        Modifier.fillMaxWidth().shimmer().padding(ThemeSpec.Space.md),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        Box(Modifier.size(CommentAvatarSize).clip(CircleShape).background(PlayerChrome.well))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
            Box(Modifier.fillMaxWidth(SKELETON_NAME).height(SkeletonLine).then(block))
            Box(Modifier.fillMaxWidth().height(SkeletonLine).then(block))
            Box(Modifier.fillMaxWidth(SKELETON_TAIL).height(SkeletonLine).then(block))
        }
    }
}

private const val SKELETON_NAME = 0.4f
private const val SKELETON_TAIL = 0.7f

@Composable
private fun PaneMessage(text: String) {
    Text(text, fontSize = ThemeSpec.Type.meta, color = PlayerChrome.inkMuted, maxLines = 3, overflow = TextOverflow.Ellipsis)
}

// ── Queue ──

/** What plays in turn, with the video playing marked; focus starts on it and OK plays the one picked. */
@Composable
internal fun YouTubeQueuePanel(
    queue: List<YouTubeVideo>,
    currentId: String,
    onDismiss: () -> Unit,
    onPick: (YouTubeVideo) -> Unit,
) {
    val current = queue.indexOfFirst { it.videoId == currentId }.coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = current)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { suspendRunCatching { focus.awaitFocus() } }
    SidePane(onDismiss) {
        PickerHeader(PlayerGlyph.QUEUE, stringResource(R.string.player_up_next), "${queue.size}", stringResource(R.string.player_press_ok_to_select))
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
            itemsIndexed(queue, key = { _, v -> v.videoId }) { index, video ->
                QueueRow(
                    video,
                    playing = index == current,
                    modifier = if (index == current) Modifier.focusRequester(focus) else Modifier,
                ) { onPick(video) }
            }
        }
    }
}

@Composable
private fun QueueRow(
    video: YouTubeVideo,
    playing: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val dim = listRowDim(focused)
    Row(
        modifier
            .fillMaxWidth()
            .listRow(focused, pressed)
            .clickableTv(interaction, onClick = onClick)
            .padding(ThemeSpec.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        CardArtwork(video.thumb, video.title, Modifier.size(QueueArtWidth, QueueArtHeight).clip(ArtShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
            if (playing) {
                Text(
                    stringResource(R.string.youtube_queue_playing),
                    fontSize = ThemeSpec.Type.micro,
                    fontWeight = FontWeight.Bold,
                    color = ThemeSemantics.accentBright,
                    maxLines = 1,
                )
            }
            Text(
                video.title,
                fontSize = ThemeSpec.Type.label,
                fontWeight = FontWeight.SemiBold,
                color = ThemeSemantics.textEmphatic,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(video.channel, video.duration).joinToString(META_SEPARATOR)
            if (meta.isNotEmpty()) Text(meta, fontSize = ThemeSpec.Type.micro, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ── Live chat ──

/** Where a live chat is: waiting for its first messages, running, closed by YouTube, or no longer answering. */
private enum class ChatStatus {
    LOADING,
    RUNNING,
    ENDED,
    UNAVAILABLE,
}

/**
 * A live stream's chat from [token], newest at the bottom. It never takes focus, so the remote keeps working the
 * player while it runs.
 */
@Composable
internal fun YouTubeLiveChatPane(
    token: String,
    modifier: Modifier = Modifier,
) {
    var messages by remember(token) { mutableStateOf<List<YouTubeChatMessage>>(emptyList()) }
    var status by remember(token) { mutableStateOf(ChatStatus.LOADING) }
    LaunchedEffect(token) {
        YouTubeLiveChat.events(token).collect { event ->
            when (event) {
                is YouTubeChatEvent.Messages -> {
                    messages = (messages + event.messages).distinctBy { it.id }.takeLast(CHAT_KEPT)
                    status = ChatStatus.RUNNING
                }

                YouTubeChatEvent.Ended -> {
                    status = ChatStatus.ENDED
                }

                YouTubeChatEvent.Unavailable -> {
                    status = ChatStatus.UNAVAILABLE
                }
            }
        }
    }
    // Laid out from the bottom, so the newest message is the first item; a new one would otherwise land out of view.
    val list = rememberLazyListState()
    LaunchedEffect(messages) { list.scrollToItem(0) }
    val newestFirst = remember(messages) { messages.asReversed() }

    Column(modifier.width(ChatWidth).playerPane(PaneShape).padding(ThemeSpec.Space.md)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
            PlayerGlyphIcon(PlayerGlyph.LIVE_CHAT, ThemeSemantics.accentBright, ChatAvatarSize)
            Text(
                stringResource(R.string.player_live_chat),
                fontSize = ThemeSpec.Type.label,
                fontWeight = FontWeight.Bold,
                color = PlayerChrome.ink,
                maxLines = 1,
            )
        }
        LazyColumn(
            Modifier.weight(1f).padding(top = ThemeSpec.Space.sm),
            state = list,
            reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        ) {
            itemsIndexed(newestFirst, key = { _, m -> m.id }) { _, message -> ChatLine(message) }
        }
        val line =
            when (status) {
                ChatStatus.LOADING -> R.string.youtube_chat_loading
                ChatStatus.RUNNING -> null
                ChatStatus.ENDED -> R.string.youtube_chat_ended
                ChatStatus.UNAVAILABLE -> R.string.youtube_chat_unavailable
            }
        line?.let {
            Text(
                stringResource(it),
                fontSize = ThemeSpec.Type.micro,
                color = PlayerChrome.inkMuted,
                maxLines = 1,
                modifier = Modifier.padding(top = ThemeSpec.Space.sm),
            )
        }
    }
}

@Composable
private fun ChatLine(message: YouTubeChatMessage) {
    Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
        CardArtwork(message.avatar, message.author, Modifier.size(ChatAvatarSize).clip(CircleShape))
        Column(Modifier.weight(1f)) {
            Text(
                message.author,
                fontSize = ThemeSpec.Type.micro,
                fontWeight = FontWeight.SemiBold,
                color = PlayerChrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                message.text,
                fontSize = ThemeSpec.Type.label,
                color = PlayerChrome.ink,
                maxLines = CHAT_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
