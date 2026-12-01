package com.carteltv.tv.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.controlSurface

/** A long label shrinks to fit this before it ellipsizes, so one wordy action cannot stretch across its row. */
private val MAX_WIDTH = 320.dp

@Composable
fun ActionButton(
    label: String,
    filled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    // The primary action rests on the accent, the way a selected chip does; focus is the same white key light.
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .widthIn(max = MAX_WIDTH)
            // A short label is still the house 48dp target once the remote lands on it.
            .heightIn(min = ThemeSpec.Layout.target)
            .controlSurface(focused, filled, pressed)
            .onFocusChanged { focused = it.isFocused }
            .clickableTv(interaction) { onClick() }
            .padding(horizontal = ThemeSpec.Space.lg),
        contentAlignment = Alignment.Center,
    ) {
        AutoSizeText(
            label,
            fontSize = ThemeSpec.Type.meta,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = if (focused || filled) FontWeight.Bold else FontWeight.SemiBold,
            color = ThemeSemantics.controlInk(focused, filled),
            minScale = 0.75f,
        )
    }
}
