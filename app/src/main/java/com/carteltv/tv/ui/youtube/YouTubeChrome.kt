package com.carteltv.tv.ui.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.youtube.YouTubeApiClient
import com.carteltv.tv.data.youtube.YouTubeDislikes
import com.carteltv.tv.data.youtube.YouTubeSubscriptions
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.clickableNoIndication
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.player.PlayerChrome
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

/* CARTEL · YOUTUBE chrome — floating panels, masthead extras and loading
   feedback for the mirror of YouTube's TV app; the screen-level banner lives
   in YouTubeScreen.kt. */

/** A passing line over the video: votes as a video starts, the chapter after a jump, a skipped segment. */
@Composable
internal fun YouTubeNote(
    text: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(ThemeSpec.Card.cornerLg)
    Box(
        modifier
            .background(PlayerChrome.chip, shape)
            .border(1.dp, YouTubeBrass.copy(alpha = 0.55f), shape)
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.sm),
    ) {
        Text(text, fontSize = ThemeSpec.Type.meta, color = PlayerChrome.ink)
    }
}

@Composable
internal fun YouTubeConceptPanels(
    visible: Boolean,
    note: String?,
    channel: String?,
    channelAvatar: String?,
    publishedMs: Long,
    publishedAt: Long = 0L,
    viewCount: String?,
    isLive: Boolean,
    votes: YouTubeDislikes.Votes?,
    next: YouTubeApiClient.YouTubeVideo?,
    related: List<YouTubeApiClient.YouTubeVideo>,
    onSelectRelated: (YouTubeApiClient.YouTubeVideo) -> Unit,
) {
    if (!visible) return
    // YouTube's own metadata face is relative ("3 days ago"), not an exact upload stamp.
    val age =
        remember(publishedMs, publishedAt) {
            YouTubeSubscriptions.uploadAge(if (publishedAt > 0L) publishedAt else publishedMs)
        }
    val viewNumber = remember(viewCount) { viewCount?.toLongOrNull() }
    val viewText =
        if (viewNumber != null) {
            stringResource(R.string.youtube_views, viewNumber)
        } else {
            viewCount?.takeIf { it.isNotBlank() }
        }
    val metaLine =
        listOfNotNull(
            if (isLive) stringResource(R.string.youtube_live) else null,
            viewText,
            age.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
    val votesLine = votes?.let { stringResource(R.string.youtube_likes_dislikes, it.likes, it.dislikes) }
    // One stack in the corner, so a note never lands on the card.
    Column(
        Modifier.padding(start = ThemeSpec.Safe.horizontal, top = ThemeSpec.Safe.vertical),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        // The control deck carries the title; this card is who posted the video and how it is doing.
        if (channel != null || metaLine.isNotBlank() || votesLine != null) {
            Column(
                Modifier
                    .widthIn(max = 560.dp)
                    .clip(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                    .background(PlayerChrome.chip)
                    .border(1.dp, ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.cornerLg))
                    .padding(ThemeSpec.Space.md),
                verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
            ) {
                if (channel != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                        Box(
                            Modifier.size(24.dp).clip(CircleShape).background(ThemeSemantics.surfaceRaised),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (channelAvatar != null) {
                                CardArtwork(channelAvatar, channel, Modifier.fillMaxSize())
                            } else {
                                Text(
                                    channel.take(1).uppercase(),
                                    fontSize = ThemeSpec.Type.micro,
                                    color = ThemeSemantics.textEmphatic,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(
                            channel,
                            fontSize = ThemeSpec.Type.meta,
                            color = PlayerChrome.ink,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
                if (metaLine.isNotBlank()) Text(metaLine, fontSize = ThemeSpec.Type.micro, color = PlayerChrome.inkMuted, maxLines = 1)
                votesLine?.let { Text(it, fontSize = ThemeSpec.Type.micro, color = PlayerChrome.inkMuted, maxLines = 1) }
            }
        }
        note?.let { YouTubeNote(it) }
    }

    if (related.isNotEmpty() || next != null) {
        val items = listOfNotNull(next) + related.filter { it.videoId != next?.videoId }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
            Column(Modifier.padding(start = ThemeSpec.Safe.horizontal, bottom = 112.dp, end = 260.dp)) {
                Text(
                    stringResource(R.string.youtube_up_next),
                    fontSize = ThemeSpec.Type.meta,
                    color = PlayerChrome.ink,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(ThemeSpec.Space.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                    items.take(3).forEach { v ->
                        val interaction = remember { MutableInteractionSource() }
                        val focused by interaction.collectIsFocusedAsState()
                        Column(
                            Modifier
                                .width(100.dp)
                                .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                                .border(
                                    ThemeSpec.Focus.ringWidth,
                                    if (focused) PlayerChrome.ink else Color.Transparent,
                                    RoundedCornerShape(ThemeSpec.Card.cornerSm),
                                ).clickableNoIndication(interaction) { onSelectRelated(v) },
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(
                                        60.dp,
                                    ).clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                                    .background(ThemeSemantics.surfaceRest),
                            ) {
                                CardArtwork(v.thumb, v.title, Modifier.fillMaxSize())
                                v.duration?.let { d ->
                                    Text(
                                        d,
                                        fontSize = ThemeSpec.Type.micro,
                                        color = ThemeSemantics.onMedia,
                                        modifier =
                                            Modifier
                                                .align(
                                                    Alignment.BottomEnd,
                                                ).padding(
                                                    ThemeSpec.Space.xs,
                                                ).background(
                                                    ThemeSemantics.scrimChip,
                                                    RoundedCornerShape(2.dp),
                                                ).padding(horizontal = 3.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            Text(
                                v.title,
                                fontSize = ThemeSpec.Type.micro,
                                color = PlayerChrome.ink,
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            Text(
                                v.channel ?: "",
                                fontSize = ThemeSpec.Type.micro,
                                color = PlayerChrome.inkMuted,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun YouTubeCommentsPanel(
    comments: List<YouTubeApiClient.YouTubeComment>?,
    onDismiss: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().clickableTv(hoverEffect = false, showHand = false) { onDismiss() })
        Column(
            Modifier
                .align(
                    Alignment.TopEnd,
                ).padding(top = ThemeSpec.Safe.vertical, end = ThemeSpec.Safe.horizontal, bottom = 96.dp)
                .width(200.dp)
                .clip(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                .background(PlayerChrome.chip)
                .border(1.dp, ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.cornerLg))
                .padding(ThemeSpec.Space.md),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        ) {
            Text(
                stringResource(R.string.player_comments),
                fontSize = ThemeSpec.Type.body,
                color = PlayerChrome.ink,
                fontWeight = FontWeight.Bold,
            )
            if (comments.isNullOrEmpty()) {
                Text(
                    stringResource(if (comments == null) R.string.youtube_loading_comments else R.string.youtube_no_comments),
                    fontSize = ThemeSpec.Type.micro,
                    color = PlayerChrome.inkMuted,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                    comments.forEach { c ->
                        Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    c.author,
                                    fontSize = ThemeSpec.Type.micro,
                                    color = PlayerChrome.ink,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                                c.time?.let { Text(it, fontSize = ThemeSpec.Type.micro, color = PlayerChrome.inkMuted, maxLines = 1) }
                            }
                            Text(
                                c.text,
                                fontSize = ThemeSpec.Type.micro,
                                color = PlayerChrome.inkMuted,
                                maxLines = 3,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            c.likes?.let {
                                Text(
                                    stringResource(R.string.youtube_likes, it),
                                    fontSize = ThemeSpec.Type.micro,
                                    color = PlayerChrome.inkMuted,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
