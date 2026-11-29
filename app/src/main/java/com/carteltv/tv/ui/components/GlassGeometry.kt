package com.carteltv.tv.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusScaleState
import com.carteltv.tv.ui.theme.glassSurface

private val RowShape = RoundedCornerShape(ThemeSpec.Card.corner)

/** A list row: the glass surface with a small lift and a solid ring while focused, since rows are dense. */
@Composable
internal fun Modifier.glassRow(focused: Boolean, pressed: Boolean = false): Modifier =
    this.focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed))
        .glassSurface(focused, RowShape, ringWidth = ThemeSpec.Focus.ringWidth)

/** Secondary text colour for content sitting on a [glassRow]. */
internal fun glassRowDim(focused: Boolean): Color = if (focused) ThemeSemantics.textEmphatic.copy(alpha = 0.78f) else ThemeSemantics.textSecondary
