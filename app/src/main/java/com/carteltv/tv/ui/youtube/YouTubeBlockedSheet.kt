package com.carteltv.tv.ui.youtube

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.youtube.YouTubeApiClient
import com.carteltv.tv.data.youtube.YouTubeVideo
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.ui.components.DeckButton
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.swallowTaps
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.floatingPane

/** A video YouTube refuses to play, and the reason it gave. */
internal class BlockedVideo(
    val video: YouTubeVideo,
    val reason: YouTubeApiClient.YouTubeBlock,
)

/**
 * What a refused video says instead of a black screen or a dead tap: YouTube's own reason, and the way out — the
 * same video in the YouTube app, where an account, a region or a membership can play it.
 */
@Composable
internal fun YouTubeBlockedSheet(
    blocked: BlockedVideo,
    onDismiss: () -> Unit,
    /** Seconds until the queue moves on by itself; 0 when it will not. */
    nextIn: Int = 0,
) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { suspendRunCatching { first.awaitFocus() } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().dismissScrim(onDismiss)) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .width(SheetWidth)
                    .floatingPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                    .swallowTaps()
                    .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.lg),
                verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
            ) {
                Text(
                    stringResource(R.string.youtube_blocked_title),
                    fontSize = ThemeSpec.Type.body,
                    fontWeight = FontWeight.Bold,
                    color = ThemeSemantics.textEmphatic,
                )
                Text(
                    blocked.video.title,
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(youtubeBlockedText(blocked.reason)),
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.textEmphatic,
                )
                if (nextIn > 0) {
                    Text(
                        stringResource(R.string.youtube_next_in, nextIn),
                        fontSize = ThemeSpec.Type.meta,
                        color = ThemeSemantics.textSecondary,
                    )
                }
                Row(
                    Modifier.padding(top = ThemeSpec.Space.sm),
                    horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
                ) {
                    DeckButton(
                        stringResource(R.string.youtube_open_in),
                        primary = true,
                        modifier = Modifier.focusRequester(first),
                    ) {
                        // Nothing that opens the link leaves the sheet up, so Close is still a way out.
                        if (AppLauncher.external(context, "https://www.youtube.com/watch?v=${blocked.video.videoId}")) onDismiss()
                    }
                    DeckButton(stringResource(R.string.youtube_blocked_close), primary = false, modifier = Modifier, onClick = onDismiss)
                }
            }
        }
    }
}

/** The words a refusal is said in: on the browse stage and in the player's error card alike. */
@StringRes
internal fun youtubeBlockedText(reason: YouTubeApiClient.YouTubeBlock): Int =
    when (reason) {
        YouTubeApiClient.YouTubeBlock.BOT_WALL -> R.string.youtube_blocked_bot
        YouTubeApiClient.YouTubeBlock.SIGN_IN -> R.string.youtube_blocked_sign_in
        YouTubeApiClient.YouTubeBlock.AGE_RESTRICTED -> R.string.youtube_blocked_age
        YouTubeApiClient.YouTubeBlock.GEO_BLOCKED -> R.string.youtube_blocked_geo
        YouTubeApiClient.YouTubeBlock.PRIVATE -> R.string.youtube_blocked_private
        YouTubeApiClient.YouTubeBlock.REMOVED -> R.string.youtube_blocked_removed
        YouTubeApiClient.YouTubeBlock.MEMBERS_ONLY -> R.string.youtube_blocked_members
        YouTubeApiClient.YouTubeBlock.PREMIERE -> R.string.youtube_blocked_premiere
        YouTubeApiClient.YouTubeBlock.NOT_AVAILABLE -> R.string.youtube_video_unavailable
    }

private val SheetWidth = 520.dp
