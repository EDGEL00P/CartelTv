package com.carteltv.tv.ui.debug

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import com.carteltv.tv.BuildConfig
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.nav.stateKey
import com.carteltv.tv.ui.components.OverlayCoordinator
import com.carteltv.tv.ui.nav.ShellChrome
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.delay

/**
 * Debug-only instrumentation for the one focus failure this shell can have: a page is on screen, no modal owns the
 * screen, and nothing holds focus. That is the reported symptom — no ring at launch or after Back — and it is
 * invisible to a screenshot, because a missing ring looks the same as a page that has not been reached yet.
 *
 * It exists because the alternative is reading an unfiltered logcat for a 487-file app. The old tracing in
 * `FocusAudit` logs every focus change, so the failure is one line among thousands; this records it as one event
 * carrying the state that produced it.
 *
 * Two cases, because they have different causes and only one of them is always a defect:
 *
 * - [Kind.LOST] — focus was held on this route, then went away. Always a defect.
 * - [Kind.NEVER] — this route has been up for two seconds, has reported at least once, and has never held focus.
 *   The launch defect, but a page whose data has not arrived looks identical, so it is labelled rather than
 *   reported as a loss. [reported] keeps a cold start out of this: before the shell has said anything about focus
 *   there is nothing to conclude.
 *
 * Release builds return before reading any state, so none of this costs a release build anything.
 */
object FocusDiagnostics {
    /** Debug builds run the watch and render the badge; a release build does neither. */
    val available: Boolean = BuildConfig.DEBUG

    /** True while any node under the shell holds focus. The shell reports this from its one root. */
    var shellHasFocus by mutableStateOf(false)
        private set

    /** Whether the shell has reported a focus state at all. Until it has, "no focus" means "no information". */
    var reported by mutableStateOf(false)
        private set

    /** The most recent episode, cleared the moment anything takes focus again or it ages out. */
    var episode by mutableStateOf<Episode?>(null)
        private set

    enum class Kind { NEVER, LOST }

    /** The shell's state when an episode was recorded. A false [remembered] is the interesting case. */
    data class Episode(
        val kind: Kind,
        val route: String,
        val bar: String?,
        val remembered: Boolean,
    )

    fun onShellFocus(has: Boolean) {
        reported = true
        shellHasFocus = has
        if (has) episode = null
    }

    fun record(kind: Kind, route: String) {
        val event =
            Episode(
                kind = kind,
                route = route,
                bar = Nav.barSection?.toString(),
                remembered = ShellChrome.lastContentFocus != null,
            )
        episode = event
        Log.w(TAG, "focus-${kind.name.lowercase()} route=${event.route} bar=${event.bar} remembered=${event.remembered}")
    }

    /** Clears [event] only if it is still the one on screen, so a newer episode is never dropped by an old timer. */
    fun dismiss(event: Episode) {
        if (episode === event) episode = null
    }

    /** Frames before a route that has held focus counts as having lost it: 40 is about 0.7 s at 60 Hz. */
    internal const val LOST_FRAMES = 40

    /** Frames before a route that has never held focus is reported: 120 is about 2 s at 60 Hz. */
    internal const val NEVER_FRAMES = 120

    /** How long the badge stays up when focus never comes back. */
    internal const val BADGE_MS = 12_000L

    private const val TAG = "FocusDiagnostics"
}

/**
 * One layer per shell: the watch and, in debug builds, its badge.
 *
 * Re-arms on five things, because a stale key is a blind spot: the route, the shell's focus, whether the shell has
 * reported yet, whether any overlay is open, and [OverlayCoordinator.restoreTick]. The overlay set is read through
 * [OverlayCoordinator.anyOpen] rather than the modal counter alone, so the Cleaner and a locked app — which count
 * as overlays but do not touch `modals` — re-arm it too. `restoreTick` is what catches the case the brief reports:
 * a pane closes and focus never comes back, where neither the route nor the shell's focus changes.
 *
 * A full-size box with no pointer handler and no focus modifier: it reports the failure without becoming part of
 * it.
 */
@Composable
fun FocusDiagnosticsLayer() {
    if (!FocusDiagnostics.available) return
    val route = Nav.current
    val key = route.stateKey
    val focused = FocusDiagnostics.shellHasFocus
    val reported = FocusDiagnostics.reported
    val anyOpen = OverlayCoordinator.anyOpen()
    val restoreTick = OverlayCoordinator.restoreTick
    val view = LocalView.current
    // Route-scoped: whether focus has landed at least once since this page opened.
    val held = remember(key) { mutableStateOf(false) }

    // A surface hosting a View reports no Compose focus by design: AndroidView focus never reaches onFocusChanged,
    // so the browser would otherwise record "no focus" on a screen that is working correctly.
    val viewInterop = route == Route.Browser
    if (!viewInterop) {
        LaunchedEffect(key, focused, reported, anyOpen, restoreTick) {
            if (focused) {
                held.value = true
                return@LaunchedEffect
            }
            // Before the shell has reported, absence of focus is absence of information, not a defect.
            if (!reported || anyOpen) return@LaunchedEffect
            val window = if (held.value) FocusDiagnostics.LOST_FRAMES else FocusDiagnostics.NEVER_FRAMES
            repeat(window) {
                withFrameNanos { }
                if (FocusDiagnostics.shellHasFocus) return@LaunchedEffect
                if (OverlayCoordinator.anyOpen()) return@LaunchedEffect
            }
            // The TV's own quick settings or power menu takes the window's focus without pausing the composition,
            // and the activity can stay RESUMED underneath it. The window's own focus is the signal that matches
            // the condition being tested; a lifecycle check would let those through.
            if (!view.hasWindowFocus()) return@LaunchedEffect
            FocusDiagnostics.record(if (held.value) FocusDiagnostics.Kind.LOST else FocusDiagnostics.Kind.NEVER, key)
        }
    }

    val episode = FocusDiagnostics.episode
    LaunchedEffect(episode) {
        if (episode == null) return@LaunchedEffect
        delay(FocusDiagnostics.BADGE_MS)
        FocusDiagnostics.dismiss(episode)
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
        if (episode != null) Badge(episode)
    }
}

@Composable
private fun Badge(episode: FocusDiagnostics.Episode) {
    val shape = RoundedCornerShape(ThemeSpec.Card.cornerXs)
    Box(
        Modifier
            .padding(start = ThemeSpec.Safe.horizontal, bottom = ThemeSpec.Safe.vertical)
            .clip(shape)
            .background(ThemeSemantics.surfaceModal)
            .border(ThemeSpec.Focus.idleWidth, ThemeSemantics.danger, shape)
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.sm),
    ) {
        BasicText(
            text = if (episode.kind == FocusDiagnostics.Kind.LOST) "focus lost: ${episode.route}" else "no focus: ${episode.route}",
            style =
                TextStyle(
                    fontFamily = ThemeSpec.Font.mono,
                    fontSize = ThemeSpec.Type.micro,
                    color = ThemeSemantics.danger,
                ),
        )
    }
}
