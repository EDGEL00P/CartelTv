package com.carteltv.tv.ui.home

import android.graphics.drawable.BitmapDrawable
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.engine.stability.NotificationMirror
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.floatingPane

/**
 * The Home notice banner: the newest live notification, bottom-right over the deck. The posting
 * app's icon, title, text and age sit in a theme pane; the [drain] hairline shows the time left
 * before it lowers, so the wait is visible without a countdown.
 */
@Composable
fun NoticeBanner(
    notice: NotificationMirror.Notice,
    visible: Boolean,
    drain: () -> Float,
    nowMs: Long,
    modifier: Modifier = Modifier,
) {
    val paneShape = RoundedCornerShape(ThemeSpec.Card.cornerLg)
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(ThemeSpec.Motion.tweenMid()) + slideInVertically(ThemeSpec.Motion.tweenMid()) { it / 3 },
        exit = fadeOut(ThemeSpec.Motion.tweenMid()) + slideOutVertically(ThemeSpec.Motion.tweenMid()) { it / 3 },
        modifier = modifier,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(end = ThemeSpec.Safe.horizontal, bottom = ThemeSpec.Safe.vertical),
            contentAlignment = Alignment.BottomEnd,
        ) {
            Column(Modifier.widthIn(max = 420.dp)) {
                Column(
                    Modifier
                        .floatingPane(paneShape)
                        .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.md),
                    verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy),
                ) {
                    AnimatedContent(
                        targetState = notice,
                        transitionSpec = {
                            (fadeIn(ThemeSpec.Motion.tweenMid()) + slideInVertically(ThemeSpec.Motion.tweenMid()) { it / 3 })
                                .togetherWith(
                                    fadeOut(ThemeSpec.Motion.tweenFast()) + slideOutVertically(ThemeSpec.Motion.tweenFast()) { -it / 3 },
                                )
                        },
                        label = "notice",
                    ) { n ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg),
                        ) {
                            AppIcon(n.pkg)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    n.title.ifBlank { n.pkg },
                                    fontSize = ThemeSpec.Type.body,
                                    fontFamily = ThemeSpec.Font.broadcast,
                                    color = ThemeSemantics.textEmphatic,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (n.text.isNotBlank()) {
                                    Text(
                                        n.text,
                                        fontSize = ThemeSpec.Type.meta,
                                        color = ThemeSemantics.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (n.whenMs > 0) {
                                Text(
                                    relativeTime(n.whenMs, nowMs),
                                    fontSize = ThemeSpec.Type.micro,
                                    color = ThemeSemantics.textSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    // The drain hairline: the time the banner has left before it lowers again.
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.cornerXs)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .graphicsLayer {
                                    scaleX = drain().coerceIn(0f, 1f)
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                }.background(ThemeSemantics.accent, RoundedCornerShape(ThemeSpec.Card.cornerXs)),
                        )
                    }
                }
            }
        }
    }
}

/** The posting app's launcher icon; the chat icon stands in when the package has none. */
@Composable
private fun AppIcon(pkg: String) {
    val ctx = LocalContext.current
    val bitmap =
        remember(pkg) {
            suspendRunCatching {
                (ctx.packageManager.getApplicationIcon(pkg) as? BitmapDrawable)?.bitmap?.asImageBitmap()
            }.getOrNull()
        }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(40.dp),
        )
    } else {
        Icon(
            painter = painterResource(R.drawable.ph_chat_centered_text),
            contentDescription = null,
            tint = ThemeSemantics.textSecondary,
            modifier = Modifier.size(40.dp),
        )
    }
}

private fun relativeTime(
    whenMs: Long,
    nowMs: Long,
): String =
    DateUtils
        .getRelativeTimeSpanString(
            whenMs,
            nowMs,
            DateUtils.MINUTE_IN_MILLIS,
        ).toString()
