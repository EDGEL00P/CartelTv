package com.carteltv.tv.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.pageColumn
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.nav.HideBarWhile
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusRing

/**
 * A configuration code as a Page: one 720 dp reading column on the floor, its own title and hairline, and
 * no shell bar (a full-page route that hides the bar carries its own title). Export is read-only; import
 * is the same surface with an editable field. Back closes the page without applying anything.
 */
@Composable
internal fun SettingsCodePage(
    heading: String,
    initial: String,
    readOnly: Boolean,
    primary: String,
    onClear: (() -> Unit)? = null,
    onDone: (String) -> Unit,
) {
    HideBarWhile()
    val text = rememberTextFieldState(initialText = initial)
    val primaryFocus = remember { FocusRequester() }
    // The export box takes no input, but if focus lands on it, it should answer like any field.
    var codeFocused by remember { mutableStateOf(false) }
    val fieldShape = RoundedCornerShape(ThemeSpec.Card.corner)
    LaunchedEffect(Unit) { suspendRunCatching { primaryFocus.awaitFocus() } }
    BackHandler(enabled = true) { onDone("") }
    // A full-surface Page starts on the same 48 dp safe edge as every other page; the route has no inset
    // of its own under this overlay.
    Box(
        Modifier
            .fillMaxSize()
            .trapFocus()
            .background(ThemeSemantics.stage),
        contentAlignment = Alignment.TopStart,
    ) {
        Column(
            Modifier
                .padding(
                    start = ThemeSpec.Safe.horizontal,
                    end = ThemeSpec.Safe.horizontal,
                    top = ThemeSpec.Safe.vertical,
                    bottom = ThemeSpec.Safe.vertical,
                ).pageColumn()
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                heading,
                fontSize = ThemeSpec.Type.title,
                fontFamily = ThemeSpec.Font.display,
                color = ThemeSemantics.textEmphatic,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(ThemeSpec.Space.sm))
            Box(Modifier.fillMaxWidth().height(ThemeSpec.Space.hair).background(ThemeSemantics.hairline))
            Spacer(Modifier.height(ThemeSpec.Space.lg))
            // Multi-line and, when exporting, read-only: not a TvTextField, but the same surface steps
            // (surfaceRaised to surfaceFocus on focus).
            BasicTextField(
                state = text,
                readOnly = readOnly,
                lineLimits = TextFieldLineLimits.MultiLine(),
                textStyle =
                    TextStyle(
                        fontSize = ThemeSpec.Type.meta,
                        color = ThemeSemantics.textEmphatic,
                        fontFamily = ThemeSpec.Font.body,
                    ),
                cursorBrush = SolidColor(ThemeSemantics.accent),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 150.dp)
                        .then(if (!readOnly) Modifier.focusRequester(primaryFocus) else Modifier)
                        .onFocusChanged { codeFocused = it.isFocused }
                        .clip(fieldShape)
                        .background(if (codeFocused) ThemeSemantics.surfaceFocus else ThemeSemantics.surfaceRaised)
                        .focusRing(codeFocused, fieldShape, idle = ThemeSemantics.hairline)
                        .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy),
            )
            Spacer(Modifier.height(ThemeSpec.Space.md))
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
                ActionButton(
                    primary,
                    filled = true,
                    modifier = if (readOnly) Modifier.focusRequester(primaryFocus) else Modifier,
                ) { onDone(text.text.toString()) }
                ActionButton(stringResource(R.string.settings_close_2), filled = false) { onDone("") }
                if (onClear != null) ActionButton(stringResource(R.string.settings_clear), filled = false) { onClear() }
            }
            if (readOnly) {
                Spacer(Modifier.height(ThemeSpec.Space.sm))
                Text(
                    stringResource(R.string.settings_credentials_are_excluded_and_remain_local),
                    fontSize = ThemeSpec.Type.label,
                    color = ThemeSemantics.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
