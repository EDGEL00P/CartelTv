package com.carteltv.tv.ui.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.youtube.YouTubeApiClient
import com.carteltv.tv.data.youtube.YouTubeDislikes
import com.carteltv.tv.data.youtube.YouTubeSubscriptions
import com.carteltv.tv.data.youtube.YouTubeVideo
import com.carteltv.tv.data.youtube.YouTubeWatchPage
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.player.PlayerChrome
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusRing
import com.carteltv.tv.ui.theme.focusScaleState

/* CARTEL · YOUTUBE chrome: what sits over the video besides the shared deck; the screen-level
   banner lives in YouTubeScreen.kt. */

/** A passing line over the video: votes as a video starts, the chapter after a jump, a skipped segment. */
@Composable
internal fun YouTubeNote(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        fontSize = ThemeSpec.Type.meta,
        color = PlayerChrome.ink,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier =
            modifier
                .widthIn(max = NoteMaxWidth)
                .background(PlayerChrome.sheet, RoundedCornerShape(ThemeSpec.Card.corner))
                .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.sm),
    )
}

/** Who posted [video]: the watch page's channel when it came, else the listing's. */
internal fun youTubeChannelName(
    video: YouTubeVideo,
    watch: YouTubeWatchPage?,
): String? = watch?.channel?.name?.takeIf { it.isNotBlank() } ?: video.channel?.takeIf { it.isNotBlank() }

/**
 * Who posted the video and how it is doing, in the corner while the deck is up; the deck carries the title.
 * It sits straight on the deck's top scrim, and below it the next few videos.
 */
@Composable
internal fun YouTubeVideoInfo(
    visible: Boolean,
    note: String?,
    video: YouTubeVideo,
    streams: YouTubeApiClient.YouTubeStreams,
    watch: YouTubeWatchPage?,
    votes: YouTubeDislikes.Votes?,
    related: List<YouTubeVideo>,
    onPick: (YouTubeVideo) -> Unit,
) {
    if (!visible) return
    val channel = youTubeChannelName(video, watch)
    val channelAvatar = watch?.channel?.avatar ?: video.channelAvatar
    // YouTube's own metadata face is relative ("3 days ago"), not an exact upload stamp.
    val age =
        remember(streams.publishedAt, video.publishedMs) {
            YouTubeSubscriptions.uploadAge(if (streams.publishedAt > 0L) streams.publishedAt else video.publishedMs)
        }
    val counted = streams.viewCount?.toLongOrNull()?.let { stringResource(R.string.youtube_views, it) }
    val views = watch?.viewsText ?: video.viewsText ?: counted ?: streams.viewCount?.takeIf { it.isNotBlank() }
    val date = watch?.dateText ?: video.publishedText ?: age.takeIf { it.isNotBlank() }
    val metaLine =
        listOfNotNull(
            stringResource(R.string.youtube_live).takeIf { streams.isLive },
            views,
            date,
            votes?.let { stringResource(R.string.youtube_likes_dislikes, it.likes, it.dislikes) },
        ).joinToString(META_SEPARATOR)
    // One stack in the corner, so a note never lands on the channel line.
    Column(
        Modifier.padding(start = ThemeSpec.Safe.horizontal, top = ThemeSpec.Safe.vertical),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        if (channel != null || metaLine.isNotBlank()) {
            Row(
                Modifier.widthIn(max = InfoMaxWidth),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy),
            ) {
                if (channel != null) {
                    Box(
                        Modifier.size(AvatarSize).clip(CircleShape).background(PlayerChrome.wellStrong),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (channelAvatar != null) {
                            CardArtwork(channelAvatar, channel, Modifier.fillMaxSize())
                        } else {
                            PhosphorIcon(R.drawable.ph_user, PlayerChrome.ink, ChannelGlyphSize)
                        }
                    }
                }
                Column {
                    if (channel != null) {
                        Text(
                            channel,
                            style = TextStyle(fontFamily = ThemeSpec.Font.broadcast, shadow = PlayerChrome.textLift),
                            fontSize = ThemeSpec.Type.meta,
                            color = PlayerChrome.ink,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (metaLine.isNotBlank()) {
                        Text(
                            metaLine,
                            style = TextStyle(fontFamily = ThemeSpec.Font.broadcast, shadow = PlayerChrome.textLift),
                            fontSize = ThemeSpec.Type.label,
                            color = PlayerChrome.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        note?.let { YouTubeNote(it) }
    }

    if (related.isEmpty()) return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
        Column(Modifier.padding(start = ThemeSpec.Safe.horizontal, bottom = RelatedInsetBottom)) {
            Text(
                stringResource(R.string.youtube_up_next),
                style = TextStyle(fontFamily = ThemeSpec.Font.broadcast, shadow = PlayerChrome.textLift),
                fontSize = ThemeSpec.Type.label,
                color = PlayerChrome.inkMuted,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(ThemeSpec.Space.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                related.take(RELATED_SHOWN).forEach { v -> RelatedTile(v) { onPick(v) } }
            }
        }
    }
}

/** One of the next videos: its frame, title and channel, lifted and ringed under focus like every tile. */
@Composable
private fun RelatedTile(
    video: YouTubeVideo,
    onSelect: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(ThemeSpec.Card.cornerSm)
    Column(
        Modifier
            .width(RelatedWidth)
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact))
            .clickableTv(interaction) { onSelect() },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(shape)
                .background(PlayerChrome.well)
                .focusRing(focused, shape),
        ) {
            CardArtwork(video.thumb, video.title, Modifier.fillMaxSize())
            video.duration?.let { d ->
                Text(
                    d,
                    fontSize = ThemeSpec.Type.micro,
                    color = ThemeSemantics.onMedia,
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(ThemeSpec.Space.xs)
                            .background(ThemeSemantics.scrimChip, RoundedCornerShape(ThemeSpec.Card.cornerSm))
                            .padding(horizontal = ThemeSpec.Space.xs),
                )
            }
        }
        Text(
            video.title,
            style = TextStyle(fontFamily = ThemeSpec.Font.broadcast, shadow = PlayerChrome.textLift),
            fontSize = ThemeSpec.Type.micro,
            color = PlayerChrome.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = ThemeSpec.Space.xs),
        )
    }
}

private val NoteMaxWidth = 420.dp
private val InfoMaxWidth = 560.dp
private val AvatarSize = 36.dp
private val ChannelGlyphSize = 20.dp
private val RelatedWidth = 136.dp

/** Clears the deck's transport row, so the tiles sit just above it. */
private val RelatedInsetBottom = 112.dp
private const val RELATED_SHOWN = 3
