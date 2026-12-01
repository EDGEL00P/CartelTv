package com.carteltv.tv.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusRing

private val HudShape = RoundedCornerShape(ThemeSpec.Card.cornerLg)
private val FadeWidth = 36.dp

/** The focused pane of the banner: the house focus ring at the banner's corner. */
internal fun Modifier.focusRing(focused: Boolean): Modifier = focusRing(focused, HudShape).clip(HudShape)

/** Melts a pane's picture into the banner at its left edge, and at its right when [end]. */
internal fun Modifier.edgeFade(end: Boolean = false): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val share = FadeWidth.toPx() / size.width
            val last = if (end) Color.Transparent else Color.Black
            drawRect(
                Brush.horizontalGradient(0f to Color.Transparent, share to Color.Black, 1f - share to Color.Black, 1f to last),
                blendMode = BlendMode.DstIn,
            )
        }
