package com.carteltv.tv.ui.settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.swallowTaps
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.nav.cardSurface
import com.carteltv.tv.ui.theme.*
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * In-memory session unlock latch. Resets automatically on process restart.
 * Backed by Compose snapshot state so locked screens recompose immediately on unlock.
 */
object PinLatch {
    private val unlockedZones = mutableStateMapOf<String, Boolean>()

    fun isOpen(zone: String): Boolean = unlockedZones[zone] == true

    fun open(zone: String) {
        unlockedZones[zone] = true
    }

    fun close(zone: String) {
        unlockedZones.remove(zone)
    }
}

/** Cross-composable hook allowing nested settings rows to request the SET-PIN overlay. */
object PinRequests {
    @Volatile var requestSet: (() -> Unit)? = null
}

private const val MAX_PIN_LENGTH = 8

@Composable
fun PinGate(
    title: String,
    onOk: suspend (pin: String) -> Boolean,
    onCancel: () -> Unit,
) {
    var entered by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val lockSec by produceState(0L, error) {
        while (error) {
            value = (AppPreferences.pin.pinLockRemainingMs() + 999) / 1000
            if (value <= 0L) break
            delay(1_000L)
        }
    }
    val firstKeyRef = remember { FocusRequester() }

    LaunchedEffect(Unit) { suspendRunCatching { firstKeyRef.awaitFocus() } }

    fun appendDigit(d: String) {
        if (entered.length < MAX_PIN_LENGTH) {
            entered += d
            error = false
        }
    }

    fun submit() {
        val pin = entered
        if (pin.isBlank() || submitting) return
        submitting = true
        scope.launch {
            try {
                if (onOk(pin)) return@launch
                error = true
                entered = ""
            } finally {
                submitting = false
            }
        }
    }

    BackHandler { onCancel() }

    Box(
        Modifier
            .fillMaxSize()
            .trapFocus()
            .background(ThemeSemantics.scrimModal)
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (ev.key) {
                    Key.One -> {
                        appendDigit("1")
                        true
                    }

                    Key.Two -> {
                        appendDigit("2")
                        true
                    }

                    Key.Three -> {
                        appendDigit("3")
                        true
                    }

                    Key.Four -> {
                        appendDigit("4")
                        true
                    }

                    Key.Five -> {
                        appendDigit("5")
                        true
                    }

                    Key.Six -> {
                        appendDigit("6")
                        true
                    }

                    Key.Seven -> {
                        appendDigit("7")
                        true
                    }

                    Key.Eight -> {
                        appendDigit("8")
                        true
                    }

                    Key.Nine -> {
                        appendDigit("9")
                        true
                    }

                    Key.Zero -> {
                        appendDigit("0")
                        true
                    }

                    Key.Backspace, Key.Delete -> {
                        if (entered.isNotEmpty()) entered = entered.dropLast(1)
                        true
                    }

                    else -> {
                        false
                    }
                }
            }.dismissScrim { onCancel() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(300.dp)
                .floatingPane(
                    RoundedCornerShape(ThemeSpec.Card.cornerLg),
                    edge = if (error) ThemeSemantics.danger else ThemeSemantics.hairline,
                ).swallowTaps()
                .padding(ThemeSpec.Space.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "•  •  •",
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(ThemeSpec.Space.sm))
            Text(
                stringResource(R.string.settings_parent_pin, title),
                fontSize = ThemeSpec.Type.body,
                fontWeight = FontWeight.Bold,
                color = if (error) ThemeSemantics.danger else ThemeSemantics.textEmphatic,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(ThemeSpec.Space.xs))
            Text(
                if (error) {
                    if (lockSec >
                        0
                    ) {
                        stringResource(R.string.settings_too_many_attempts_try_again_in, lockSec)
                    } else {
                        stringResource(R.string.settings_incorrect_pin)
                    }
                } else {
                    stringResource(R.string.settings_enter_pin)
                },
                fontSize = ThemeSpec.Type.label,
                color = if (error) ThemeSemantics.danger else ThemeSemantics.textSecondary,
            )
            Spacer(Modifier.height(ThemeSpec.Space.md))
            val masked = "•".repeat(entered.length).padEnd(maxOf(4, entered.length), '·')
            Text(masked, fontSize = ThemeSpec.Type.titleL, color = ThemeSemantics.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(ThemeSpec.Space.cozy))
            Keypad(
                firstKeyRef = firstKeyRef,
                onDigit = ::appendDigit,
                onBackspace = { if (entered.isNotEmpty()) entered = entered.dropLast(1) },
            )
            Spacer(Modifier.height(ThemeSpec.Space.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
                ActionButton(stringResource(R.string.common_cancel), filled = false) { onCancel() }
                ActionButton(stringResource(R.string.settings_enter), filled = true) { submit() }
            }
        }
    }
}

@Composable
private fun Keypad(
    firstKeyRef: FocusRequester,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val rows =
            listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("0", "⌫"),
            )
        rows.forEachIndexed { rIdx, rowKeys ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                rowKeys.forEachIndexed { cIdx, label ->
                    val mod = if (rIdx == 0 && cIdx == 0) Modifier.focusRequester(firstKeyRef) else Modifier
                    KeyCap(label, mod) {
                        if (label == "⌫") onBackspace() else onDigit(label)
                    }
                }
            }
            Spacer(Modifier.height(ThemeSpec.Space.sm))
        }
    }
}

@Composable
private fun KeyCap(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Text(
        label,
        fontSize = ThemeSpec.Type.body,
        color = if (focused) ThemeSemantics.textInverse else ThemeSemantics.textEmphatic,
        fontWeight = FontWeight.SemiBold,
        modifier =
            modifier
                .size(width = 52.dp, height = 48.dp)
                .cardSurface(focused)
                .background(if (focused) ThemeSemantics.accent else Color.Transparent)
                .onFocusChanged { focused = it.isFocused }
                .clickableTv { onClick() }
                .wrapContentSize(Alignment.Center),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
