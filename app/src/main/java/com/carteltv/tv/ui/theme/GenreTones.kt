package com.carteltv.tv.ui.theme

import androidx.compose.ui.graphics.Color

/** Scales the alpha a token already has. `copy(alpha = x)` would replace it, and Glass panels are translucent. */
fun Color.scaleAlpha(factor: Float): Color = copy(alpha = alpha * factor)
