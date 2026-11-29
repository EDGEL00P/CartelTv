@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.carteltv.tv.ui.nav
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.carteltv.tv.R
import com.carteltv.tv.data.apps.LauncherApp
import com.carteltv.tv.data.cleaner.DeviceCleaner
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.ui.components.clickableNoIndication
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.glassRow
import com.carteltv.tv.ui.components.swallowTaps
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.settings.PinGate
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

/*
 * The long-press menu and PIN prompt that every app shelf raises. Shell-level overlay
 * infrastructure: Home hosts it, and any screen that shows an app shelf raises through it.
 */

internal data class HomeMenuSpec(
    val title: String,
    val verbs: List<Pair<String, () -> Unit>>,
)

/** Bumped when an app is hidden or shown again, so every app list on screen re-reads the set. */
internal object AppListChanges {
    var revision by mutableIntStateOf(0)
}

/** Asks for the PIN of whatever app [AppLauncher.openApp] held back. The shell hosts exactly one. */
@Composable
internal fun LockedAppGate() {
    val open = AppLauncher.lockedOpen ?: return
    key(open) {
        PinGate(
            title = open.label,
            onOk = { entered ->
                if (AppPreferences.verifyAppPin(open.packageName, entered)) {
                    AppLauncher.dismissLockedOpen()
                    open.proceed()
                    true
                } else false
            },
            onCancel = AppLauncher::dismissLockedOpen,
        )
    }
}

internal sealed interface HomePinSpec {
    val app: LauncherApp
    data class Clear(override val app: LauncherApp) : HomePinSpec
    data class Set(override val app: LauncherApp) : HomePinSpec
}

/**
 * Hosts the app context menu and PIN gate. Each screen that shows a shelf has to call this,
 * or those requests are silently dropped.
 */
@Composable
internal fun AppOverlayHost(
    menu: HomeMenuSpec?,
    onMenuDismiss: () -> Unit,
    pin: HomePinSpec?,
    onPinClose: () -> Unit,
    onChanged: () -> Unit,
) {
    menu?.let { spec -> ContextMenu(title = spec.title, verbs = spec.verbs, onDismiss = onMenuDismiss) }
    pin?.let { spec ->
        when (spec) {
            is HomePinSpec.Clear -> PinGate(
                title = stringResource(R.string.apps_remove_pin_for, spec.app.label),
                onOk = { entered ->
                    if (AppPreferences.verifyAppPin(spec.app.packageName, entered)) {
                        AppPreferences.clearAppPin(spec.app.packageName)
                        onPinClose()
                        onChanged()
                        true
                    } else false
                },
                onCancel = onPinClose,
            )
            is HomePinSpec.Set -> PinGate(
                title = stringResource(R.string.apps_set_pin_for, spec.app.label),
                onOk = { entered ->
                    if (entered.length in 1..8) {
                        AppPreferences.setAppPin(spec.app.packageName, entered)
                        onPinClose()
                        onChanged()
                        true
                    } else false
                },
                onCancel = onPinClose,
            )
        }
    }
}

internal fun appMenuSpec(
    ctx: Context,
    app: LauncherApp,
    isLocked: Boolean,
    onClick: () -> Unit,
    onRequestPin: (HomePinSpec) -> Unit,
    /** The favourites rail as drawn, so this menu can move [app] along it; empty everywhere else. */
    rail: List<String> = emptyList(),
    onChanged: () -> Unit,
): HomeMenuSpec {
    val isHidden = app.packageName in AppPreferences.hiddenApps()
    val favourites = AppPreferences.favouriteApps()
    val isFavourite = app.packageName in favourites

    fun saveFavourites(order: List<String>) {
        AppPreferences.setFavouriteApps(order)
        AppListChanges.revision++
        onChanged()
    }

    // Swaps with the neighbour on screen, stepping over favourites that are hidden or uninstalled.
    fun moveVerb(label: Int, step: Int): Pair<String, () -> Unit>? {
        val at = rail.indexOf(app.packageName)
        val other = if (at < 0) null else rail.getOrNull(at + step)
        if (other == null) return null
        return ctx.getString(label) to {
            saveFavourites(favourites.map { if (it == app.packageName) other else if (it == other) app.packageName else it })
        }
    }

    val favouriteVerbs =
        listOfNotNull(
            ctx.getString(if (isFavourite) R.string.apps_favourite_remove else R.string.apps_favourite_add) to {
                saveFavourites(if (isFavourite) favourites - app.packageName else favourites + app.packageName)
            },
            moveVerb(R.string.apps_move_left, -1),
            moveVerb(R.string.apps_move_right, 1),
        )
    return HomeMenuSpec(
        title = app.label,
        verbs = listOf(
            ctx.getString(R.string.settings_open) to onClick,
        ) + favouriteVerbs + listOf(
            ctx.getString(R.string.apps_info) to {
                runCatching {
                    android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                        .setData(android.net.Uri.parse("package:${app.packageName}"))
                        .let { ctx.startActivity(it) }
                }
            },
            // Only the Cleaner's full power can really force-stop; without it the system is merely asked to close the app.
            ctx.getString(if (DeviceCleaner.fullPower(ctx)) R.string.apps_force_stop else R.string.apps_close_background) to {
                DeviceCleaner.stop(ctx, app.packageName)
            },
            if (isLocked) ctx.getString(R.string.apps_remove_pin) to { onRequestPin(HomePinSpec.Clear(app)) }
            else ctx.getString(R.string.apps_lock_pin) to { onRequestPin(HomePinSpec.Set(app)) },
            ctx.getString(if (isHidden) R.string.apps_unhide else R.string.apps_hide) to {
                val hidden = AppPreferences.hiddenApps()
                AppPreferences.setHiddenApps(if (isHidden) hidden - app.packageName else hidden + app.packageName)
                AppListChanges.revision++
                onChanged()
            },
        ),
    )
}

@Composable
private fun ContextMenu(
    title: String,
    verbs: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit,
) {
    val firstVerbRef = remember { FocusRequester() }
    var verbFocused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Focus races the composition on cold opens; keep claiming until a verb actually holds it.
        var tries = 0
        while (!verbFocused && tries < 240) {
            firstVerbRef.tryFocus()
            kotlinx.coroutines.delay(50)
            tries++
        }
    }
    androidx.activity.compose.BackHandler { onDismiss() }

    Box(
        Modifier
            .fillMaxSize()
            .trapFocus()
            // The one dialog veil, so the menu dims the stage exactly as the PIN gate and onboarding do.
            .background(ThemeSemantics.scrimModal)
            .dismissScrim { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(ThemeSpec.Layout.dialogCompact)
                .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                .background(ThemeSemantics.surfaceModal.compositeOver(ThemeSemantics.stage))
                .border(1.dp, ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.corner))
                .swallowTaps()
                .padding(ThemeSpec.Space.md),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
        ) {
            Text(
                title, fontSize = ThemeSpec.Type.meta, color = ThemeSemantics.textSecondary, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.sm), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            verbs.forEachIndexed { idx, (label, action) ->
                var focused by remember { mutableStateOf(false) }
                Text(
                    label, fontSize = ThemeSpec.Type.body,
                    color = if (focused) ThemeSemantics.accentBright else ThemeSemantics.textPrimary,
                    fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (idx == 0) Modifier.focusRequester(firstVerbRef) else Modifier)
                        .glassRow(focused)
                        .onFocusChanged { focused = it.isFocused; if (it.isFocused) verbFocused = true }
                        .clickableNoIndication { action(); onDismiss() }
                        .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.sm), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}