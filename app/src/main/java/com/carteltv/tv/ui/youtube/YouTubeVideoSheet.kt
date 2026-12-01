package com.carteltv.tv.ui.youtube

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.youtube.YouTubeVideo
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.listRow
import com.carteltv.tv.ui.components.listRowDim
import com.carteltv.tv.ui.components.swallowTaps
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.floatingPane

/**
 * What a long press on a video offers, on a sheet that slides in from the right the way the TV app's own
 * menu does: the video at the top so the viewer sees what the actions apply to, then one row per action.
 * Back or a tap outside closes it, and focus goes back to the tile it was opened from.
 */
@Composable
internal fun YouTubeVideoSheet(
    video: YouTubeVideo,
    meta: String?,
    saved: Boolean,
    subscribed: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onToggleSaved: () -> Unit,
    /** Null while signed out: a rating goes to the account. */
    onLike: (() -> Unit)?,
    onDislike: (() -> Unit)?,
    onNotInterested: () -> Unit,
    onChannel: (() -> Unit)?,
    onToggleSub: (() -> Unit)?,
    onRemoveHistory: (() -> Unit)?,
) {
    val first = remember { FocusRequester() }
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    LaunchedEffect(Unit) { suspendRunCatching { first.awaitFocus() } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().dismissScrim(onDismiss)) {
            AnimatedVisibility(
                visibleState = shown,
                enter = fadeIn(ThemeSpec.Motion.tweenSlow()) + slideInHorizontally(ThemeSpec.Motion.tweenSlow()) { it / SLIDE_FRACTION },
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                Column(
                    Modifier
                        .fillMaxHeight()
                        .width(SheetWidth)
                        .floatingPane(
                            RoundedCornerShape(
                                topStart = ThemeSpec.Card.cornerLg,
                                bottomStart = ThemeSpec.Card.cornerLg,
                            ),
                        ).swallowTaps()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Safe.vertical),
                ) {
                    CardArtwork(
                        video.thumb,
                        video.title,
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                            .background(ThemeSemantics.surfaceRest),
                    )
                    Text(
                        video.title,
                        fontSize = ThemeSpec.Type.body,
                        fontWeight = FontWeight.Bold,
                        color = ThemeSemantics.textEmphatic,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = ThemeSpec.Space.md),
                    )
                    meta?.let {
                        Text(
                            it,
                            fontSize = ThemeSpec.Type.label,
                            color = ThemeSemantics.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = ThemeSpec.Space.xs),
                        )
                    }
                    Spacer(Modifier.height(ThemeSpec.Space.lg))
                    SheetAction(R.drawable.ph_play, stringResource(R.string.youtube_play), Modifier.focusRequester(first), onPlay)
                    SheetAction(
                        if (saved) R.drawable.ph_bookmark_simple_fill else R.drawable.ph_bookmark_simple,
                        stringResource(if (saved) R.string.youtube_remove_from_saved else R.string.youtube_save_for_later),
                        onClick = onToggleSaved,
                    )
                    onLike?.let { SheetAction(R.drawable.ph_thumbs_up, stringResource(R.string.youtube_like), onClick = it) }
                    onDislike?.let { SheetAction(R.drawable.ph_thumbs_down, stringResource(R.string.youtube_dislike), onClick = it) }
                    SheetAction(R.drawable.ph_eye_slash, stringResource(R.string.youtube_not_interested), onClick = onNotInterested)
                    onChannel?.let { SheetAction(R.drawable.ph_user, stringResource(R.string.youtube_go_to_channel), onClick = it) }
                    onToggleSub?.let {
                        SheetAction(
                            if (subscribed) R.drawable.ph_user_minus else R.drawable.ph_user_plus,
                            stringResource(if (subscribed) R.string.youtube_unsubscribe else R.string.youtube_subscribe),
                            onClick = it,
                        )
                    }
                    onRemoveHistory?.let {
                        SheetAction(
                            R.drawable.ph_clock_counter_clockwise,
                            stringResource(R.string.youtube_remove_from_history),
                            onClick = it,
                        )
                    }
                }
            }
        }
    }
}

/** One action: its icon and name on a list row, lit only under focus. */
@Composable
private fun SheetAction(
    @DrawableRes icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier
            .fillMaxWidth()
            .listRow(focused)
            .clickableTv(interaction, onClick = onClick)
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        PhosphorIcon(icon, if (focused) ThemeSemantics.textEmphatic else listRowDim(false), ActionIconSize)
        Text(
            label,
            fontSize = ThemeSpec.Type.meta,
            fontWeight = FontWeight.SemiBold,
            color = ThemeSemantics.textEmphatic,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val SheetWidth = 380.dp
private val ActionIconSize = 22.dp

/** The sheet travels a quarter of its width as it fades in: enough to say where it came from. */
private const val SLIDE_FRACTION = 4
