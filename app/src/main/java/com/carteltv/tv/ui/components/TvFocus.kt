package com.carteltv.tv.ui.components

import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import com.carteltv.tv.BuildConfig
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.ui.apps.CleanerOverlayState
import com.carteltv.tv.ui.nav.ShellChrome

/*
 * Focus rules for the whole app:
 *  - Movement is Compose's native 2D search. No screen wires up/down/left/right targets by hand,
 *    because a target that is not attached to a node makes the search throw.
 *  - A screen that wants initial focus marks exactly one node with [entryFocus].
 *  - A modal marks its root with [trapFocus]; focus can neither leave it nor start under it.
 */

/**
 * Temporary: focus tracing for two unexplained D-pad findings — Home showing no ring at launch and after Back, and
 * an Up in the live player leaving it for the channel list. One tag, so every line is removed with the tag.
 */
internal object FocusAudit {
    /** Debug only: this traces every focus change, which is noise in a release log and costs a line per move. */
    private val enabled = BuildConfig.DEBUG
    fun log(message: String) {
        if (enabled) Log.d("FocusAudit", message)
    }
}

/** Requests focus. Returns false while the target is not attached to the focus tree yet. */
fun FocusRequester.tryFocus(): Boolean =
    try {
        requestFocus()
    } catch (_: IllegalStateException) {
        false
    }

/** Waits frame by frame until the node attaches and accepts focus; false if it never does. */
suspend fun FocusRequester.awaitFocus(maxFrames: Int = 12): Boolean {
    repeat(maxFrames) {
        withFrameNanos { }
        if (tryFocus()) return true
    }
    return false
}

/**
 * Marks the screen's entry node: it takes focus when [key] changes (and on first composition).
 * One per screen; pass [enabled] = false while something else owns focus. Pass [requester] when
 * a parent (for example a row restorer) needs the same node as its fallback target.
 */
@Composable
fun Modifier.entryFocus(
    key: Any? = Unit,
    enabled: Boolean = true,
    requester: FocusRequester = remember { FocusRequester() },
): Modifier {
    val focusManager = LocalFocusManager.current
    LaunchedEffect(key, enabled) {
        if (!enabled) return@LaunchedEffect
        val took = requester.awaitFocus()
        FocusAudit.log("entry key=$key requested=$took id=${System.identityHashCode(requester)}")
        if (!took) focusManager.moveFocus(FocusDirection.Enter)
    }
    return this
        .onFocusChanged {
            if (it.hasFocus) {
                FocusAudit.log("entry gained id=${System.identityHashCode(requester)}")
                ShellChrome.lastContentFocus = requester
            }
        }
        .focusRequester(requester)
}

/**
 * Remembers this control as the shell's content focus, so a dialog or overlay that closes returns
 * here. Put it before the control's `clickable`/`focusable`.
 */
@Composable
fun Modifier.contentFocus(): Modifier {
    val self = remember { FocusRequester() }
    return this
        .focusRequester(self)
        .onFocusChanged { if (it.hasFocus) ShellChrome.lastContentFocus = self }
}

/**
 * Re-entering a horizontal row from above or below lands on the item focused last, not on the first one.
 * Before anything there has been focused, entry lands on [first] when given (the selected chip), else geometrically.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.restoreRowFocus(first: FocusRequester? = null): Modifier = this.focusRestorer(first ?: FocusRequester.Default)

/*
 * Identity-based focus memory. `focusRestorer` only survives while the composition lives;
 * a Nav push disposes the screen, so Back lands on the entry node instead of the title the
 * user opened. FocusMemoryStore persists the stable content key per zone so a returning screen
 * can scroll the remembered item into view and focus it by identity, not index.
 */

/** Last focused content key per screen zone. In-memory only: a fresh process starts clean. */
object FocusMemoryStore {
    private val last = mutableMapOf<String, String>()

    /** Ignores null so callers can pass lookup results straight through. */
    fun remember(
        zone: String,
        key: String?,
    ) {
        if (key != null) last[zone] = key
    }

    fun peek(zone: String): String? = last[zone]

    fun clear(zone: String) {
        last.remove(zone)
    }
}

/** Focus requesters for items currently composed, keyed by the same content key as FocusMemoryStore. */
@Composable
fun rememberKeyFocusRegistry(): MutableMap<String, FocusRequester> = remember { mutableMapOf() }

/**
 * Marks a lazy grid/row item as restorable under [zone] with the stable [key]:
 * records focus into [FocusMemoryStore] and registers its requester for identity restore.
 */
@Composable
fun Modifier.keyFocusTarget(
    registry: MutableMap<String, FocusRequester>,
    zone: String,
    key: String,
    requester: FocusRequester = remember { FocusRequester() },
): Modifier {
    DisposableEffect(key) {
        registry[key] = requester
        onDispose { if (registry[key] === requester) registry.remove(key) }
    }
    return this
        .onFocusChanged {
            if (it.hasFocus) {
                FocusMemoryStore.remember(zone, key)
                ShellChrome.lastContentFocus = requester
            }
        }.focusRequester(requester)
}

/**
 * Restores focus by content identity: scrolls [seek] to the remembered key's index in [keys], waits for the target
 * to be composed, then focuses it. Returns false when nothing was remembered, the item is gone from the current
 * data, or the target never attaches (deterministic fallback: the screen's entry focus).
 *
 * The wait is on the registry, not on a frame count. `scrollToItem` settles the scroll, but a lazy list registers
 * the target item a measure pass later, and a list whose data lands in the same frame can compose it later still;
 * polling the registry for the key is the difference between focusing the remembered card and silently falling
 * back to the top of the row.
 */
suspend fun restoreKeyFocus(
    zone: String,
    keys: List<String>,
    registry: Map<String, FocusRequester>,
    seek: suspend (Int) -> Unit,
): Boolean {
    val key = FocusMemoryStore.peek(zone) ?: return false
    val index = keys.indexOf(key)
    if (index < 0) return false
    seek(index)
    // One frame for the measure pass the seek scheduled, then the item's requester exists to be focused.
    withFrameNanos { }
    repeat(ATTACH_FRAMES) {
        if (registry[key]?.tryFocus() == true) return true
        withFrameNanos { }
    }
    return false
}

/** Frames a restored item may take to attach before the restore gives up and the entry focus wins. */
private const val ATTACH_FRAMES = 8

/** Arbitration for modal surfaces. Blocking ones (kids veil, profile picker, PIN gate) always win. */
object OverlayCoordinator {
    /** True while a blocking surface owns the screen. */
    var locked by mutableStateOf(false)

    /** Bumped when a modal that held focus leaves composition; the shell restores content focus. */
    var restoreTick by mutableStateOf(0)

    /** In-page modals on screen; the shell takes the top bar down while there is one. */
    var modals by mutableStateOf(0)

    fun anyOpen(): Boolean = locked || CleanerOverlayState.open || TvDialogs.current != null || AppLauncher.lockedOpen != null

    fun closeTransient() {
        CleanerOverlayState.hide()
        AppLauncher.dismissLockedOpen()
    }
}

/** Live focus traps, oldest first. Only the newest holds focus in, so a prompt stacked on a modal can take it. */
private val focusTraps = mutableListOf<Any>()

/** Keeps D-pad focus inside a modal and asks the shell to restore content focus when it closes. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Modifier.trapFocus(): Modifier {
    val everFocused = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) {
        OverlayCoordinator.modals++
        focusTraps.add(everFocused)
        onDispose {
            focusTraps.removeAll { it === everFocused }
            OverlayCoordinator.modals--
            if (everFocused[0]) OverlayCoordinator.restoreTick++
        }
    }
    return this
        .onFocusChanged { if (it.hasFocus) everFocused[0] = true }
        .focusProperties { onExit = { if (focusTraps.lastOrNull() === everFocused) cancelFocusChange() } }
        .focusGroup()
}

/** Full-screen tap-to-dismiss backdrop. Uses pointer input, not clickable, so `canFocus = false`
 never lands on this node — that flag would inherit down and make the whole dialog subtree
 unfocusable (the bug that left TV dialogs deaf to the D-pad). */
fun Modifier.dismissScrim(onDismiss: () -> Unit): Modifier =
    this
        .pointerInput(Unit) { detectTapGestures { onDismiss() } }

/** Swallows taps on panel content so they never reach the backdrop behind it. */
fun Modifier.swallowTaps(): Modifier =
    this
        .pointerInput(Unit) { detectTapGestures { } }
