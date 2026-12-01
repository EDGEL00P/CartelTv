package com.carteltv.tv.ui.components

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.ui.nav.cardSurface
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.controlSurface
import com.carteltv.tv.ui.theme.floatingPane
import com.carteltv.tv.ui.theme.focusRing

/*
 * The one dialog for the whole app: menus, confirmations, text entry, multi-choice and notices.
 * It replaces the phone-style AlertDialog, which is hard to drive with a D-pad. Callers describe the
 * dialog; [TvDialogHost], mounted once above the screens, draws it with a focus trap, a scrim,
 * Back to cancel and the first sensible control focused.
 */

sealed interface TvDialogSpec {
    val title: String
    val message: String?
    val onCancel: (() -> Unit)?
}

class TvMenuSpec(
    override val title: String,
    override val message: String?,
    val items: List<String>,
    val cancelLabel: String?,
    override val onCancel: (() -> Unit)?,
    val onPick: (Int) -> Unit,
) : TvDialogSpec

class TvConfirmSpec(
    override val title: String,
    override val message: String?,
    val confirmLabel: String,
    val cancelLabel: String?,
    val destructive: Boolean,
    override val onCancel: (() -> Unit)?,
    val onConfirm: () -> Unit,
) : TvDialogSpec

class TvInputSpec(
    override val title: String,
    override val message: String?,
    val initial: String,
    val hint: String,
    val confirmLabel: String?,
    val cancelLabel: String?,
    val extraLabel: String?,
    val onExtra: (() -> Unit)?,
    override val onCancel: (() -> Unit)?,
    val onSubmit: (String) -> Unit,
) : TvDialogSpec

class TvChoiceSpec(
    override val title: String,
    override val message: String?,
    val items: List<String>,
    val selected: Set<Int>,
    val confirmLabel: String?,
    val cancelLabel: String?,
    override val onCancel: (() -> Unit)?,
    val onSave: (Set<Int>) -> Unit,
) : TvDialogSpec

class TvInfoSpec(
    override val title: String,
    override val message: String?,
) : TvDialogSpec {
    override val onCancel: (() -> Unit)? = null
}

object TvDialogs {
    /** The dialog on screen, or null. A new call replaces it, so one dialog can lead straight to the next. */
    var current by mutableStateOf<TvDialogSpec?>(null)
        private set

    /** Set by TvDialogHost while a selection-driven dialog is up; Activity dispatch forwards D-pad keys here. */
    var keyHandler: ((keyCode: Int) -> Boolean)? = null

    fun dispatchKey(keyCode: Int): Boolean = keyHandler?.invoke(keyCode) ?: false

    fun menu(
        title: String,
        items: List<String>,
        message: String? = null,
        cancelLabel: String? = null,
        onCancel: (() -> Unit)? = null,
        onPick: (Int) -> Unit,
    ) {
        current = TvMenuSpec(title, message, items, cancelLabel, onCancel, onPick)
    }

    fun confirm(
        title: String,
        message: String? = null,
        confirmLabel: String,
        destructive: Boolean = false,
        cancelLabel: String? = null,
        onCancel: (() -> Unit)? = null,
        onConfirm: () -> Unit,
    ) {
        current = TvConfirmSpec(title, message, confirmLabel, cancelLabel, destructive, onCancel, onConfirm)
    }

    fun input(
        title: String,
        initial: String = "",
        hint: String = "",
        message: String? = null,
        confirmLabel: String? = null,
        cancelLabel: String? = null,
        extraLabel: String? = null,
        onExtra: (() -> Unit)? = null,
        onCancel: (() -> Unit)? = null,
        onSubmit: (String) -> Unit,
    ) {
        current = TvInputSpec(title, message, initial, hint, confirmLabel, cancelLabel, extraLabel, onExtra, onCancel, onSubmit)
    }

    fun multiChoice(
        title: String,
        items: List<String>,
        selected: Set<Int>,
        message: String? = null,
        confirmLabel: String? = null,
        cancelLabel: String? = null,
        onCancel: (() -> Unit)? = null,
        onSave: (Set<Int>) -> Unit,
    ) {
        current = TvChoiceSpec(title, message, items, selected, confirmLabel, cancelLabel, onCancel, onSave)
    }

    fun info(
        title: String,
        message: String?,
    ) {
        current = TvInfoSpec(title, message)
    }

    /** Closes the dialog without running a callback. Callers use it before they run their own. */
    internal fun close() {
        current = null
    }

    /** Back or a click on the scrim: close, then let the dialog say what cancelling means. */
    fun cancel() {
        val spec = current ?: return
        current = null
        spec.onCancel?.invoke()
    }
}

@Composable
fun TvDialogHost() {
    val spec = TvDialogs.current ?: return
    // The 320/480/680 pane model: confirmations and notices take the standard pane; menus, inputs and
    // multi-choice lists take the wide one. The narrow 320 pane belongs to the Apps overlay.
    val paneWidth =
        when (spec) {
            is TvConfirmSpec, is TvInfoSpec -> ThemeSpec.Layout.dialogStandard
            is TvMenuSpec, is TvInputSpec, is TvChoiceSpec -> ThemeSpec.Layout.dialogWide
        }
    BackHandler(enabled = true) { TvDialogs.cancel() }
    key(spec) {
        // Selection-driven, not focus-driven: TV D-pad keys are forwarded by MainActivity, so the
        // dialog never depends on Compose focus landing inside the modal (unreliable on-device).
        val rows =
            when (spec) {
                is TvMenuSpec -> spec.items.size + 1
                is TvConfirmSpec -> 2
                is TvInfoSpec -> 1
                else -> 0
            }
        var sel by remember(spec) {
            val start = if (spec is TvConfirmSpec && spec.destructive) 1 else 0
            mutableIntStateOf(start)
        }
        DisposableEffect(spec) {
            TvDialogs.keyHandler = { keyCode ->
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (rows > 0) {
                            sel = (sel + 1) % rows
                            true
                        } else {
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (rows > 0) {
                            sel = (sel + rows - 1) % rows
                            true
                        } else {
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        // Off before the callback, not at the next frame: a queued repeat must not pick twice.
                        TvDialogs.keyHandler = null
                        when (spec) {
                            is TvMenuSpec -> {
                                if (sel < spec.items.size) {
                                    TvDialogs.close()
                                    spec.onPick(sel)
                                } else {
                                    TvDialogs.cancel()
                                }
                            }

                            is TvConfirmSpec -> {
                                if (sel == 0) {
                                    TvDialogs.close()
                                    spec.onConfirm()
                                } else {
                                    TvDialogs.cancel()
                                }
                            }

                            is TvInfoSpec -> {
                                TvDialogs.close()
                            }

                            else -> {
                                false
                            }
                        }
                        true
                    }

                    else -> {
                        false
                    }
                }
            }
            onDispose { TvDialogs.keyHandler = null }
        }
        Box(
            Modifier.fillMaxSize().background(ThemeSemantics.scrimModal).dismissScrim { TvDialogs.cancel() },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .swallowTaps()
                    .trapFocus()
                    .widthIn(max = paneWidth)
                    .floatingPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                    // Wide enough at the sides that a full-width row's focus lift stays inside the pane.
                    .padding(horizontal = ThemeSpec.Space.xl, vertical = ThemeSpec.Space.lg),
                verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
            ) {
                BroadcastHeader(spec.title)
                spec.message?.let {
                    Text(
                        it,
                        fontSize = ThemeSpec.Type.meta,
                        color = ThemeSemantics.textSecondary,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                when (spec) {
                    is TvMenuSpec -> MenuBody(spec, sel)
                    is TvConfirmSpec -> ConfirmBody(spec, sel)
                    is TvInputSpec -> InputBody(spec)
                    is TvChoiceSpec -> ChoiceBody(spec)
                    is TvInfoSpec -> InfoBody(spec)
                }
                if (spec !is TvInfoSpec) {
                    BroadcastFooter(stringResource(R.string.dialog_back_cancels))
                }
            }
        }
    }
}

@Composable
private fun MenuBody(
    spec: TvMenuSpec,
    sel: Int,
) {
    LazyVerticalGrid(
        GridCells.Fixed(1),
        Modifier.heightIn(max = 400.dp),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
    ) {
        itemsIndexed(spec.items) { i, label ->
            DialogRow(label, selected = i == sel) {
                TvDialogs.close()
                spec.onPick(i)
            }
        }
    }
    DialogAction(spec.cancelLabel ?: stringResource(R.string.common_cancel), Emphasis.Quiet, selected = sel == spec.items.size) {
        TvDialogs.cancel()
    }
}

@Composable
private fun ConfirmBody(
    spec: TvConfirmSpec,
    sel: Int,
) {
    val confirm = @Composable {
        DialogAction(
            spec.confirmLabel,
            if (spec.destructive) Emphasis.Danger else Emphasis.Primary,
            selected = sel == 0,
        ) {
            TvDialogs.close()
            spec.onConfirm()
        }
    }
    val cancel = @Composable {
        DialogAction(spec.cancelLabel ?: stringResource(R.string.common_cancel), Emphasis.Quiet, selected = sel == 1) { TvDialogs.cancel() }
    }
    // A destructive action never sits beside the way out: it gets its own row, a section gap above Cancel.
    if (spec.destructive) {
        Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Layout.sectionGap)) {
            confirm()
            cancel()
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
            confirm()
            cancel()
        }
    }
}

@Composable
private fun InfoBody(spec: TvInfoSpec) {
    DialogAction(stringResource(R.string.settings_close_2), Emphasis.Primary, selected = true) { TvDialogs.close() }
}

/**
 * The one TV text field: [ThemeSpec.Card.corner] radius, surfaceRaised at rest lifting to surfaceFocus on focus,
 * accent caret, tertiary hint. Every single-line entry in the house (dialog inputs, provider keys,
 * tokens, pairing codes) routes through here, or through [TvSecretField] for secrets, so fields share one focus
 * treatment.
 *
 * Focus alone does not raise the keyboard: a field is often just the first stop on a page, and the keyboard would
 * cover the page the viewer came to read. OK raises it. A caller that exists only to be typed in passes
 * `showKeyboardOnFocus = true`.
 */
@Composable
fun TvTextField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    hint: String = "",
    label: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    onKeyboardAction: KeyboardActionHandler? = null,
    inputTransformation: InputTransformation? = null,
    requester: FocusRequester? = null,
    phoneLabel: String? = hint,
    clearable: Boolean = false,
    onVoice: (() -> Unit)? = null,
) {
    HouseField(
        state,
        modifier,
        hint,
        label,
        keyboardOptions,
        requester,
        phoneLabel,
        clearable = clearable,
        onVoice = onVoice,
    ) { fieldModifier, sessionOptions, decorator ->
        BasicTextField(
            state = state,
            modifier = fieldModifier,
            inputTransformation = inputTransformation,
            textStyle = fieldText(),
            keyboardOptions = sessionOptions,
            onKeyboardAction = onKeyboardAction,
            lineLimits = TextFieldLineLimits.SingleLine,
            cursorBrush = SolidColor(ThemeSemantics.accent),
            decorator = decorator,
        )
    }
}

/** [TvTextField] for passwords and client secrets: the same chrome and keyboard rules, the text masked. */
@Composable
fun TvSecretField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    hint: String = "",
    label: String? = null,
    requester: FocusRequester? = null,
    phoneLabel: String? = hint,
) {
    HouseField(
        state,
        modifier,
        hint,
        label,
        SecretKeyboard,
        requester,
        phoneLabel,
        mirrorText = false,
    ) { fieldModifier, sessionOptions, decorator ->
        BasicSecureTextField(
            state = state,
            modifier = fieldModifier,
            textStyle = fieldText(),
            keyboardOptions = sessionOptions,
            cursorBrush = SolidColor(ThemeSemantics.accent),
            decorator = decorator,
        )
    }
}

private val SecretKeyboard = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)

private fun fieldText() = TextStyle(fontSize = ThemeSpec.Type.body, color = ThemeSemantics.textEmphatic)

/**
 * What both house fields share: chrome, remote keys, the keyboard rule and the phone button. [field] draws the field.
 *
 * The phone QR is offered, never pushed: a phone button sits after the field (Right from the field's end reaches it),
 * and only pressing it brings up [PhoneTypePill]. Focus goes back to the field, which is where the phone's typing
 * lands, and the QR goes away once focus leaves the field and its button.
 */
@Composable
private fun HouseField(
    state: TextFieldState,
    modifier: Modifier,
    hint: String,
    label: String?,
    keyboardOptions: KeyboardOptions,
    requester: FocusRequester?,
    phoneLabel: String?,
    /** False for password fields: their text must never reach the phone. */
    mirrorText: Boolean = true,
    /** Adds a control that wipes the field, shown only while it holds text. */
    clearable: Boolean = false,
    /** Adds the mic control; the caller starts recognition. */
    onVoice: (() -> Unit)? = null,
    field: @Composable (Modifier, KeyboardOptions, TextFieldDecorator) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // Set by OK, cleared when focus leaves. The field holds an input session only while it is set, and the platform
    // shows the keyboard whenever a session starts, so without one focus can never bring the keyboard up.
    var typing by remember { mutableStateOf(false) }
    val session = typing || keyboardOptions.showKeyboardOnFocus == true
    // Kept for the phone pill, which docks on the half of the screen away from the field.
    var lowerHalf by remember { mutableStateOf(false) }
    val self = remember { Any() }
    val ownFocus = remember { FocusRequester() }
    val fieldFocus = requester ?: ownFocus
    val thisField = stringResource(R.string.phone_this_field)
    val pillLabel = phoneLabel.takeIf { LocalPhonePill.current }
    val shape = RoundedCornerShape(ThemeSpec.Card.corner)
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    // OK opens the keyboard on its key-up, but only for a press that began here: the OK that opened the page
    // (pressed on a bar title) ends on this field and must not pop it.
    var okDownHere by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { PhoneTyping.leave(self) } }
    // The field's text mirrors to the phone page as it changes, so both screens show the same words.
    // Password fields opt out: what is typed there stays on the TV.
    if (mirrorText) {
        LaunchedEffect(self) {
            snapshotFlow { state.text }.collect { PhoneTyping.update(self, it.toString()) }
        }
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            // The group target gives this callback the pair's combined state; without it each child reports its own,
            // and the button going inactive as OK hands focus to the field would drop the pill it just asked for.
            .onFocusChanged { if (!it.hasFocus) PhoneTyping.leave(self) }
            // Up and Down arrive at the field: the button is narrow and sits nearer a wide row's centre, so the
            // nearest-target search would pick it.
            .focusProperties {
                onEnter = {
                    if (requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down) {
                        fieldFocus.requestFocus()
                    }
                }
            }.focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        field(
            Modifier
                .weight(1f)
                .semantics { label?.let { contentDescription = it } }
                .focusRequester(fieldFocus)
                // A single-line field swallows Up/Down to move its caret, which traps the remote once the
                // keyboard is closed. They leave the field instead.
                .onPreviewKeyEvent { ev ->
                    val ok = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
                    if (ok && ev.type == KeyEventType.KeyUp) {
                        // A running session only needs its keyboard back after Back put it away.
                        if (okDownHere) {
                            if (session) keyboard?.show() else typing = true
                        }
                        okDownHere = false
                        return@onPreviewKeyEvent true
                    }
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            okDownHere = true
                            true
                        }

                        Key.DirectionDown -> {
                            focusManager.moveFocus(FocusDirection.Down)
                        }

                        Key.DirectionUp -> {
                            focusManager.moveFocus(FocusDirection.Up)
                            true
                        }

                        else -> {
                            false
                        }
                    }
                }.onFocusChanged {
                    focused = it.isFocused
                    if (!it.isFocused) typing = false
                }.onGloballyPositioned {
                    lowerHalf = it.boundsInRoot().center.y > it.findRootCoordinates().size.height / 2f
                    PhoneTyping.move(self, lowerHalf)
                }.clip(shape)
                .background(if (focused) ThemeSemantics.surfaceFocus else ThemeSemantics.surfaceRaised)
                .focusRing(focused, shape, idle = ThemeSemantics.hairline)
                .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy),
            keyboardOptions.copy(showKeyboardOnFocus = session, hintLocales = keyboardOptions.hintLocales),
            TextFieldDecorator { inner ->
                Box {
                    if (state.text.isEmpty() && hint.isNotEmpty()) {
                        Text(hint, fontSize = ThemeSpec.Type.body, color = ThemeSemantics.textTertiary, maxLines = 1)
                    }
                    inner()
                }
            },
        )
        if (onVoice != null) {
            FieldButton(R.drawable.ph_microphone, stringResource(R.string.common_voice_search), onVoice)
        }
        if (clearable && state.text.isNotEmpty()) {
            FieldButton(R.drawable.ph_x, stringResource(R.string.common_clear_field)) {
                state.setTextAndPlaceCursorAtEnd("")
                fieldFocus.requestFocus()
            }
        }
        if (pillLabel != null) {
            val shown = PhoneTyping.shownFor(self)
            PhoneButton(shown) {
                if (shown) {
                    PhoneTyping.leave(self)
                } else {
                    PhoneTyping.enter(self, pillLabel.ifBlank { thisField }, lowerHalf)
                    fieldFocus.tryFocus()
                }
            }
        }
    }
}

private val PhoneGlyph = 20.dp

private val FieldGlyph = 20.dp

/** Square control after a field: the mic, the clear, the phone. */
@Composable
private fun FieldButton(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxHeight()
            .aspectRatio(1f)
            .controlSurface(focused)
            .onFocusChanged { focused = it.isFocused }
            .clickableTv { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        PhosphorIcon(icon, ThemeSemantics.controlInk(focused, false), FieldGlyph, label = label)
    }
}

/** Square control after a field that offers the phone QR; selected while the QR is up for that field. */
@Composable
private fun PhoneButton(
    shown: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxHeight()
            .aspectRatio(1f)
            .controlSurface(focused, shown)
            .onFocusChanged { focused = it.isFocused }
            .clickableTv { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        PhosphorIcon(
            R.drawable.ph_device_mobile,
            ThemeSemantics.controlInk(focused, shown),
            PhoneGlyph,
            label = stringResource(R.string.phone_type_title),
        )
    }
}

@Composable
private fun InputBody(spec: TvInputSpec) {
    val text = rememberTextFieldState(spec.initial)
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.awaitFocus() }
    val submit = {
        TvDialogs.close()
        spec.onSubmit(text.text.toString())
    }
    TvTextField(
        state = text,
        hint = spec.hint,
        label = spec.title,
        phoneLabel = spec.title,
        // The dialog was opened to type, so its keyboard comes with it.
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, showKeyboardOnFocus = true),
        onKeyboardAction = { submit() },
        requester = field,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
        DialogAction(spec.confirmLabel ?: stringResource(R.string.common_save), Emphasis.Primary) { submit() }
        DialogAction(spec.cancelLabel ?: stringResource(R.string.common_cancel), Emphasis.Quiet) { TvDialogs.cancel() }
        if (spec.extraLabel != null) {
            DialogAction(spec.extraLabel, Emphasis.Quiet) {
                TvDialogs.close()
                spec.onExtra?.invoke()
            }
        }
    }
}

@Composable
private fun ChoiceBody(spec: TvChoiceSpec) {
    val picked = remember { mutableStateListOf<Boolean>().apply { spec.items.indices.forEach { add(it in spec.selected) } } }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.awaitFocus() }
    LazyVerticalGrid(
        GridCells.Fixed(1),
        Modifier.heightIn(max = 400.dp),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
    ) {
        itemsIndexed(spec.items) { i, label ->
            DialogRow(
                label,
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                leading = if (picked[i]) "\u2713" else "",
            ) { picked[i] = !picked[i] }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
        DialogAction(spec.confirmLabel ?: stringResource(R.string.common_save), Emphasis.Primary) {
            TvDialogs.close()
            spec.onSave(picked.indices.filter { picked[it] }.toSet())
        }
        DialogAction(spec.cancelLabel ?: stringResource(R.string.common_cancel), Emphasis.Quiet) { TvDialogs.cancel() }
    }
}

@Composable
private fun DialogRow(
    label: String,
    modifier: Modifier = Modifier,
    leading: String? = null,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val hot = focused || selected
    Row(
        modifier
            .fillMaxWidth()
            .cardSurface(hot)
            .onFocusChanged { focused = it.isFocused }
            .clickableTv(onClick = onClick)
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            Text(leading, fontSize = ThemeSpec.Type.body, color = ThemeSemantics.accent, modifier = Modifier.width(28.dp), maxLines = 1)
        }
        Text(
            label,
            fontSize = ThemeSpec.Type.body,
            fontWeight = if (hot) FontWeight.SemiBold else FontWeight.Medium,
            color = if (hot) ThemeSemantics.textEmphatic else ThemeSemantics.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private enum class Emphasis { Primary, Quiet, Danger }

@Composable
private fun DialogAction(
    label: String,
    emphasis: Emphasis,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val primary = emphasis == Emphasis.Primary
    Text(
        label,
        fontSize = ThemeSpec.Type.meta,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        color =
            if (emphasis == Emphasis.Danger && !focused) {
                ThemeSemantics.danger
            } else {
                ThemeSemantics.controlInk(focused, primary || selected)
            },
        modifier =
            modifier
                .widthIn(max = 320.dp)
                .controlSurface(focused, primary || selected)
                .onFocusChanged { focused = it.isFocused }
                .clickableTv(onClick = onClick)
                .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.cozy),
    )
}
