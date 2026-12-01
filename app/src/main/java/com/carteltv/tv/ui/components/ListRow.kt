package com.carteltv.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusElevation
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusRing
import com.carteltv.tv.ui.theme.focusScaleState

private val RowShape = RoundedCornerShape(ThemeSpec.Card.corner)

/**
 * A list row. Rows sit on a panel or sheet, so at rest a row is flat on it rather than a card on a card; focus
 * raises the card's focused surface with the compact lift, since rows are dense.
 */
@Composable
internal fun Modifier.listRow(focused: Boolean, pressed: Boolean = false): Modifier =
    this.focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed))
        .focusElevation(focused, RowShape)
        .clip(RowShape)
        .background(if (focused) ThemeSemantics.surfaceFocus else Color.Transparent)
        .focusRing(focused, RowShape)

/** Secondary text colour for content sitting on a [listRow]. */
internal fun listRowDim(focused: Boolean): Color = if (focused) ThemeSemantics.textEmphatic.copy(alpha = 0.78f) else ThemeSemantics.textSecondary
