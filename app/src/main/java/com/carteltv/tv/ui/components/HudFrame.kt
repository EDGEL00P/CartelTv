package com.carteltv.tv.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

private val HudShape = RoundedCornerShape(ThemeSpec.Glass.panelRadius)
private val FadeWidth = 36.dp

/** The Home banner's frame: a rim lit in [accent] with corner brackets. */
internal fun Modifier.hudFrame(accent: Color): Modifier =
    clip(HudShape)
        .drawWithContent {
            drawContent()
            rim(accent)
            brackets(accent)
        }

/** The focused pane of the banner. */
internal fun Modifier.focusRing(focused: Boolean): Modifier =
    if (focused) border(2.dp, ThemeSemantics.focusRing, HudShape).clip(HudShape) else this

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

private fun DrawScope.rim(accent: Color) {
    val width = 1.dp.toPx()
    drawRoundRect(
        Brush.linearGradient(
            listOf(accent.copy(alpha = 0.9f), ThemeSemantics.textEmphatic.copy(alpha = 0.10f), accent.copy(alpha = 0.55f)),
        ),
        topLeft = Offset(width / 2, width / 2),
        size = Size(size.width - width, size.height - width),
        cornerRadius = CornerRadius(ThemeSpec.Glass.panelRadius.toPx() - width / 2),
        style = Stroke(width),
    )
}

private fun DrawScope.brackets(accent: Color) {
    val inset = 7.dp.toPx()
    val arm = 12.dp.toPx()
    val width = 1.5.dp.toPx()
    for ((x, right) in listOf(inset to 1f, size.width - inset to -1f)) {
        for ((y, down) in listOf(inset to 1f, size.height - inset to -1f)) {
            val corner = Offset(x, y)
            drawLine(accent, corner, Offset(x + arm * right, y), width, StrokeCap.Round)
            drawLine(accent, corner, Offset(x, y + arm * down), width, StrokeCap.Round)
        }
    }
}
