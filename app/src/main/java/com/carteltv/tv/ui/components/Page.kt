package com.carteltv.tv.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import com.carteltv.tv.ui.theme.ThemeSpec

/**
 * The one Page reading column: at most [ThemeSpec.Layout.pageWidth] on the safe margin. Apply it after the
 * page's own padding and before [fillMaxHeight], so a detail page, a form and a configuration surface all
 * stop at the same 720 dp edge instead of stretching across the 960 dp canvas.
 */
fun Modifier.pageColumn(): Modifier = widthIn(max = ThemeSpec.Layout.pageWidth).fillMaxWidth()
