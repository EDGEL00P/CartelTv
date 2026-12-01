package com.carteltv.tv.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.ui.components.AutoSizeText
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.contentFocus
import com.carteltv.tv.ui.components.listRow
import com.carteltv.tv.ui.components.listRowDim
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

/* Shared settings row primitives. Leaf composables used by every settings page; kept internal so the
   page files in this package compose them without re-declaring. */

/** How far row text, section heads and captions sit in from the pane edge. */
internal val RowInset = ThemeSpec.Space.lg

private val CatRowMinHeight = 88.dp
private val RowGlyphSize = 24.dp
private val StatusTagMaxWidth = 220.dp
private val SwitchTrackWidth = 58.dp
private val SwitchTrackHeight = 32.dp
private val SwitchThumb = 26.dp
private val SwitchInset = 3.dp
private val SwitchOnOffset = 28.dp
private val RadioSize = 22.dp
private val RadioStroke = 2.dp
private val RadioDotInset = 5.dp

@Composable
internal fun CatRow(
    ico: SettingsIcon,
    title: String,
    desc: String,
    modifier: Modifier = Modifier,
    status: String = "",
    onFocusGained: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var lit by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        Modifier
            .padding(vertical = ThemeSpec.Space.hair)
            .fillMaxWidth()
            .heightIn(min = CatRowMinHeight)
            .listRow(lit, pressed)
            .then(modifier)
            .contentFocus()
            .onFocusChanged {
                lit = it.isFocused
                if (it.isFocused) onFocusGained?.invoke()
            }.clickableTv(interaction) { onClick() }
            .padding(horizontal = RowInset, vertical = ThemeSpec.Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Icon well: a tonal square behind the glyph, so the row reads as one control from the couch.
        Box(
            Modifier
                .size(ThemeSpec.Layout.control)
                .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                .background(if (lit) ThemeSemantics.surfaceFocus else ThemeSemantics.surfaceRest),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(ico, tint = if (lit) ThemeSemantics.textEmphatic else ThemeSemantics.accent, size = RowGlyphSize)
        }
        Spacer(Modifier.width(ThemeSpec.Space.md))
        Column(Modifier.weight(1f)) {
            // The state rides the title line: beside the description it took a third of the row and cut the copy short.
            Row(verticalAlignment = Alignment.CenterVertically) {
                AutoSizeText(
                    title,
                    fontSize = ThemeSpec.Type.body,
                    modifier = Modifier.weight(1f, fill = false),
                    fontWeight = FontWeight.SemiBold,
                    color = ThemeSemantics.textEmphatic,
                    minScale = 0.8f,
                )
                if (status.isNotBlank()) StatusTag(status)
            }
            if (desc.isNotBlank()) {
                Text(
                    desc,
                    fontSize = ThemeSpec.Type.meta,
                    color = listRowDim(lit),
                    lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.meta, 1.4f),
                    modifier = Modifier.padding(top = ThemeSpec.Space.xs),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Chevron(listRowDim(lit))
    }
}

/** Current value as a tag, so a row's state reads at a glance from the couch. */
@Composable
internal fun StatusTag(text: String) {
    Text(
        text,
        fontSize = ThemeSpec.Type.label,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        color = ThemeSemantics.textEmphatic,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier
                .padding(start = ThemeSpec.Space.cozy)
                .widthIn(max = StatusTagMaxWidth)
                .clip(ThemeSpec.Card.tagShape)
                .background(ThemeSemantics.textEmphatic.copy(alpha = 0.14f))
                .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.cozy),
    )
}

/** Trailing "opens something" affordance. */
@Composable
internal fun Chevron(tint: Color) {
    PhosphorIcon(
        R.drawable.ph_caret_right,
        tint,
        ThemeSpec.Space.xl,
        Modifier.padding(start = ThemeSpec.Space.cozy),
    )
}

/** On/off switch drawn for a [listRow]: the state reads from position as well as colour. */
@Composable
internal fun ToggleSwitch(
    on: Boolean,
    focused: Boolean,
) {
    val track by animateColorAsState(
        when {
            on -> ThemeSemantics.accent
            focused -> ThemeSemantics.textEmphatic.copy(alpha = 0.42f)
            else -> ThemeSemantics.textEmphatic.copy(alpha = 0.28f)
        },
        tween(ThemeSpec.Motion.DUR_FAST),
        label = "swTrack",
    )
    val thumb = ThemeSemantics.textEmphatic
    val x by animateDpAsState(if (on) SwitchOnOffset else SwitchInset, tween(ThemeSpec.Motion.DUR_FAST), label = "swThumb")
    Box(Modifier.size(SwitchTrackWidth, SwitchTrackHeight).clip(RoundedCornerShape(ThemeSpec.Card.cornerSm)).background(track)) {
        Box(
            Modifier
                .offset(x = x, y = SwitchInset)
                .size(SwitchThumb)
                .clip(RoundedCornerShape(ThemeSpec.Card.cornerXs))
                .background(thumb),
        )
    }
}

/** Radio indicator: ring, with a filled dot when selected. */
@Composable
internal fun RadioDot(
    selected: Boolean,
    tint: Color,
) {
    Canvas(Modifier.size(RadioSize)) {
        val stroke = RadioStroke.toPx()
        drawCircle(tint, radius = size.minDimension / 2f - stroke / 2f, style = Stroke(width = stroke))
        if (selected) drawCircle(tint, radius = size.minDimension / 2f - RadioDotInset.toPx())
    }
}

/** Leaf action / value row inside a page. */
@Composable
internal fun ValueRow(
    title: String,
    desc: String,
    value: String,
    focus: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var f by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val fm = if (focus != null) Modifier.focusRequester(focus) else Modifier
    Row(
        Modifier
            .padding(vertical = ThemeSpec.Space.hair)
            .fillMaxWidth()
            .heightIn(min = ThemeSpec.Layout.target)
            .listRow(f, pressed)
            .then(fm)
            .contentFocus()
            .onFocusChanged { f = it.isFocused }
            .clickableTv(interaction) { onClick() }
            .padding(horizontal = RowInset, vertical = ThemeSpec.Space.cozy),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            AutoSizeText(
                title,
                fontSize = ThemeSpec.Type.body,
                fontWeight = FontWeight.Medium,
                color = ThemeSemantics.textEmphatic,
                minScale = 0.8f,
            )
            if (desc.isNotBlank()) {
                Text(
                    desc,
                    fontSize = ThemeSpec.Type.meta,
                    color = listRowDim(f),
                    lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.meta, 1.4f),
                    modifier = Modifier.padding(top = ThemeSpec.Space.xs),
                )
            }
        }
        if (value.isNotBlank()) {
            StatusTag(value)
            Chevron(listRowDim(f))
        }
    }
}

@Composable
internal fun PlainRow(
    title: String,
    desc: String,
    focus: FocusRequester?,
    onClick: (() -> Unit)? = null,
) {
    if (onClick != null) ValueRow(title, desc, "", focus) { onClick() } else ValueRow(title, desc, "", focus) { }
}

/** Radio row — selected row carries the check in the glyph slot, Shield-style. */
@Composable
internal fun ChoiceRow(
    title: String,
    selected: Boolean,
    focus: FocusRequester?,
    desc: String? = null,
    onClick: () -> Unit,
) {
    var f by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val fm = if (focus != null) Modifier.focusRequester(focus) else Modifier
    Row(
        Modifier
            .padding(vertical = ThemeSpec.Space.hair)
            .fillMaxWidth()
            .heightIn(min = ThemeSpec.Layout.target)
            .listRow(f, pressed)
            .then(fm)
            .contentFocus()
            .onFocusChanged { f = it.isFocused }
            .clickableTv(interaction) { onClick() }
            .padding(horizontal = RowInset, vertical = ThemeSpec.Space.cozy),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioDot(selected, if (selected) ThemeSemantics.textEmphatic else listRowDim(f))
        Spacer(Modifier.width(ThemeSpec.Space.md))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = ThemeSpec.Type.body,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                color = if (selected) ThemeSemantics.textEmphatic else listRowDim(f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            desc?.let {
                Text(
                    it,
                    fontSize = ThemeSpec.Type.meta,
                    color = listRowDim(f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Boolean row — current state rides at the right, exactly like the toggle prefs. */
@Composable
internal fun ToggleRow(
    title: String,
    desc: String?,
    value: Boolean,
    focus: FocusRequester?,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    var f by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val fm = if (focus != null) Modifier.focusRequester(focus) else Modifier
    Row(
        Modifier
            .padding(vertical = ThemeSpec.Space.hair)
            .fillMaxWidth()
            .heightIn(min = ThemeSpec.Layout.target)
            .listRow(f, pressed)
            .then(fm)
            .contentFocus()
            .onFocusChanged { f = it.isFocused }
            .clickableTv(interaction, hoverEffect = enabled, enabled = enabled) { onClick() }
            .padding(horizontal = RowInset, vertical = ThemeSpec.Space.cozy),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = ThemeSpec.Type.body,
                fontWeight = FontWeight.Medium,
                color = ThemeSemantics.textEmphatic,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            desc?.let {
                Text(
                    it,
                    fontSize = ThemeSpec.Type.meta,
                    color = listRowDim(f),
                    lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.meta, 1.4f),
                    modifier = Modifier.padding(top = ThemeSpec.Space.xs),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(ThemeSpec.Space.md))
        Text(
            if (value) stringResource(R.string.settings_on) else stringResource(R.string.settings_off_2),
            fontSize = ThemeSpec.Type.label,
            fontWeight = FontWeight.Medium,
            color = listRowDim(f),
        )
        Spacer(Modifier.width(ThemeSpec.Space.cozy))
        ToggleSwitch(value, f)
    }
}

@Composable
internal fun Section(label: String) {
    // A quiet accent label with a hairline rule: groups the rows without a heading competing with the masthead.
    Row(
        Modifier.fillMaxWidth().padding(start = RowInset, end = RowInset, top = ThemeSpec.Space.lg, bottom = ThemeSpec.Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontSize = ThemeSpec.Type.label,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.accent,
            maxLines = 1,
        )
        Spacer(Modifier.width(ThemeSpec.Space.cozy))
        Box(Modifier.weight(1f).height(ThemeSpec.Space.hair).background(ThemeSemantics.hairline))
    }
}

@Composable
internal fun Caption(text: String) {
    Text(
        text,
        fontSize = ThemeSpec.Type.label,
        color = ThemeSemantics.textSecondary,
        modifier = Modifier.padding(start = RowInset, top = ThemeSpec.Space.sm, bottom = ThemeSpec.Space.sm),
    )
}

@Composable
internal fun Result(text: String) {
    Text(
        text,
        fontSize = ThemeSpec.Type.label,
        color = ThemeSemantics.textPrimary,
        lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.label, 1.45f),
        modifier = Modifier.padding(start = RowInset, top = ThemeSpec.Space.xs, bottom = ThemeSpec.Space.xs),
    )
}
