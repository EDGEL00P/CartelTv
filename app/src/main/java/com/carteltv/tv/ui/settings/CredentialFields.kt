package com.carteltv.tv.ui.settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.ui.components.TvSecretField
import com.carteltv.tv.ui.components.TvTextField
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

/**
 * A field state mirroring a settings string: the field's edits go out through [onValueChange], and a [value] that
 * changes from outside the field (a Clear button, a reset, the phone filling a form) replaces its text. A value equal
 * to the last one sent is the field's own edit coming back, so it never overwrites typing that has gone on since.
 */
@Composable
internal fun rememberStringField(
    value: String,
    onValueChange: (String) -> Unit,
): TextFieldState {
    val state = remember { TextFieldState(value) }
    val sent = remember { mutableStateOf(value) }
    val report by rememberUpdatedState(onValueChange)
    LaunchedEffect(value) {
        if (value != sent.value) state.setTextAndPlaceCursorAtEnd(value)
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect {
            if (it != sent.value) {
                sent.value = it
                report(it)
            }
        }
    }
    return state
}

/** Sign-in fields share one measure: a portal URL fits on a single line and stays clear of the phone panel docked right. */
private val FIELD_WIDTH = 460.dp

/**
 * Reusable credential input field used across all login screens. Plain entries are the house
 * [TvTextField]; secrets go to [TvSecretField], which wears the same chrome.
 */
@Composable
fun CredentialInputField(
    label: String,
    value: String,
    placeholder: String = "",
    password: Boolean = false,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onValueChange: (String) -> Unit,
) {
    Column {
        Text(label, fontSize = ThemeSpec.Type.label, color = ThemeSemantics.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(ThemeSpec.Space.xs))
        CompactField(
            value,
            placeholder,
            password,
            modifier.widthIn(max = FIELD_WIDTH),
            focusRequester,
            phoneLabel = label,
            label = label,
            onValueChange = onValueChange,
        )
    }
}

/**
 * Compact field variant for inline settings forms (narrower, no label).
 */
@Composable
fun CompactField(
    value: String,
    placeholder: String = "",
    password: Boolean = false,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    phoneLabel: String = placeholder,
    label: String? = null,
    onValueChange: (String) -> Unit,
) {
    val state = rememberStringField(value, onValueChange)
    if (password) {
        TvSecretField(state, modifier, hint = placeholder, label = label, requester = focusRequester, phoneLabel = phoneLabel)
    } else {
        TvTextField(state, modifier, hint = placeholder, label = label, requester = focusRequester, phoneLabel = phoneLabel)
    }
}
