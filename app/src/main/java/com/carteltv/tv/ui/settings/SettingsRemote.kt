package com.carteltv.tv.ui.settings

import androidx.compose.ui.res.stringResource
import com.carteltv.tv.R
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.core.suspendRunCatching

import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.ThemeSemantics
import android.content.Context
import com.carteltv.tv.ui.components.TvDialogs
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.tv.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.ui.theme.*
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.carteltv.tv.ui.components.awaitFocus
private fun homeRowName(
    ctx: Context,
    id: String,
): String =
    ctx.getString(
        when (id) {
            "sports" -> R.string.home_row_live_sports
            "continue" -> R.string.catalog_continue_watching
            "mylist" -> R.string.home_row_my_list
            "episodes" -> R.string.home_row_new_episodes
            "sports:upcoming" -> R.string.home_row_upcoming
            "sports:results" -> R.string.home_row_results
            "live" -> R.string.nav_live
            "yt-trending" -> R.string.home_row_youtube
            "streaming-services" -> R.string.home_row_streaming
            "catalog" -> R.string.nav_on_demand
            else -> R.string.home_row_cinemas
        },
    )

/** Home's rows in their order; picking one offers to show, hide or move it. */
private fun pickHomeRow(ctx: Context) {
    val order = AppPreferences.homeRows()
    val hidden = AppPreferences.hiddenHomeRows()
    val names =
        order.map { id ->
            val name = homeRowName(ctx, id)
            if (id in hidden) ctx.getString(R.string.settings_home_row_hidden, name) else name
        }
    TvDialogs.menu(ctx.getString(R.string.settings_home_rows), names) { editHomeRow(ctx, order[it]) }
}

private fun editHomeRow(
    ctx: Context,
    id: String,
) {
    val hidden = AppPreferences.hiddenHomeRows()
    val actions =
        listOf(
            ctx.getString(if (id in hidden) R.string.settings_show else R.string.settings_hide),
            ctx.getString(R.string.settings_move_up),
            ctx.getString(R.string.settings_move_down),
        )
    TvDialogs.menu(homeRowName(ctx, id), actions, onCancel = { pickHomeRow(ctx) }) { pick ->
        if (pick == 0) {
            AppPreferences.setHiddenHomeRows(if (id in hidden) hidden - id else hidden + id)
        } else {
            val order = AppPreferences.homeRows().toMutableList()
            val from = order.indexOf(id)
            val to = (from + if (pick == 1) -1 else 1).coerceIn(order.indices)
            order.add(to, order.removeAt(from))
            AppPreferences.setHomeRows(order)
        }
        pickHomeRow(ctx)
    }
}

internal fun remotePage(scope: LazyListScope, focus: FocusRequester, st: RemapUiState) {
    scope.item {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val resources = androidx.compose.ui.platform.LocalResources.current
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

        var sinkOn by remember { mutableStateOf(com.carteltv.tv.data.remap.KeyRemapService.isEnabled(ctx)) }
        var overrideHome by remember { mutableStateOf(AppPreferences.overrideHomeButton) }
        var enhancedHome by remember { mutableStateOf(AppPreferences.enhancedHomeDetection) }
        var overrideBack by remember { mutableStateOf(AppPreferences.overrideBackButton) }
        var startOnBoot by remember { mutableStateOf(AppPreferences.startOnBoot) }
        var showWatchNext by remember { mutableStateOf(AppPreferences.showWatchNext) }

        val canWrite = remember { com.carteltv.tv.engine.stability.HomeAuthority.canWriteSecure(ctx) }
        var grantLine by remember { mutableStateOf<String?>(null) }
        var bindTick by remember { mutableIntStateOf(0) }

        DisposableEffect(lifecycleOwner) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    val wasOn = sinkOn
                    val nowOn = com.carteltv.tv.data.remap.KeyRemapService.isEnabled(ctx)
                    sinkOn = nowOn
                    if (nowOn && (!wasOn || !AppPreferences.accessibilityDefaultsConfigured)) {
                        AppPreferences.accessibilityDefaultsConfigured = true
                        AppPreferences.overrideHomeButton = true
                        AppPreferences.overrideBackButton = true
                        AppPreferences.startOnBoot = true
                        overrideHome = true
                        overrideBack = true
                        startOnBoot = true
                        com.carteltv.tv.data.remap.KeyRemapService.notifyPrefsChanged(ctx)
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        Section(stringResource(R.string.settings_launcher_and_boot_controls))
        ValueRow(
            title = if (sinkOn) stringResource(R.string.settings_accessibility_service_active) else stringResource(R.string.settings_accessibility_service_inactive),
            desc = when {
                sinkOn -> stringResource(R.string.settings_the_home_override_and_system_wide)
                canWrite -> stringResource(R.string.settings_permission_available_select_enable_to_turn)
                else -> stringResource(R.string.settings_select_to_open_the_accessibility_settings)
            },
            value = when {
                sinkOn -> stringResource(R.string.settings_active)
                canWrite -> stringResource(R.string.settings_enable)
                else -> stringResource(R.string.settings_open)
            },
            focus = focus,
        ) {
            if (!sinkOn && canWrite) {
                val svc = "com.carteltv.tv/com.carteltv.tv.data.remap.KeyRemapService"
                val cur = android.provider.Settings.Secure.getString(
                    ctx.contentResolver,
                    android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                ) ?: ""
                runCatching {
                    android.provider.Settings.Secure.putString(
                        ctx.contentResolver,
                        android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                        if (cur.isBlank()) svc else "$cur:$svc",
                    )
                    android.provider.Settings.Secure.putInt(
                        ctx.contentResolver, android.provider.Settings.Secure.ACCESSIBILITY_ENABLED, 1,
                    )
                    sinkOn = true
                    AppPreferences.accessibilityDefaultsConfigured = true
                    AppPreferences.overrideHomeButton = true
                    overrideHome = true
                    com.carteltv.tv.data.remap.KeyRemapService.notifyPrefsChanged(ctx)
                    grantLine = resources.getString(R.string.settings_the_accessibility_service_is_on)
                }
            } else {
                com.carteltv.tv.data.remap.KeyRemapService.openAccessibilitySettings(ctx)
            }
        }
        grantLine?.let { Result(it) }

        ToggleRow(
            title = stringResource(R.string.settings_replace_the_default_launcher),
            desc = stringResource(R.string.settings_send_the_default_launchers_home_screen),
            value = overrideHome,
            focus = null,
        ) {
            if (!sinkOn) {
                TransientStatus.show(resources.getString(R.string.settings_turn_on_the_accessibility_service_first))
                return@ToggleRow
            }
            overrideHome = !overrideHome
            AppPreferences.overrideHomeButton = overrideHome
            com.carteltv.tv.data.remap.KeyRemapService.notifyPrefsChanged(ctx)
        }

        ToggleRow(
            title = stringResource(R.string.settings_enhanced_home_detection),
            desc = stringResource(R.string.settings_intercept_the_home_key_directly_so),
            value = enhancedHome,
            focus = null,
        ) {
            if (!sinkOn) {
                TransientStatus.show(resources.getString(R.string.settings_turn_on_the_accessibility_service_first))
                return@ToggleRow
            }
            enhancedHome = !enhancedHome
            AppPreferences.enhancedHomeDetection = enhancedHome
            com.carteltv.tv.data.remap.KeyRemapService.notifyPrefsChanged(ctx)
        }
        Caption(stringResource(R.string.settings_enhanced_home_detection_may_affect_the))

        ToggleRow(
            title = stringResource(R.string.settings_lock_the_back_button_on_home),
            desc = stringResource(R.string.settings_stop_back_from_exiting_carteltv_to),
            value = overrideBack,
            focus = null,
        ) {
            overrideBack = !overrideBack
            AppPreferences.overrideBackButton = overrideBack
        }

        ToggleRow(
            title = stringResource(R.string.settings_start_at_boot),
            desc = stringResource(R.string.settings_open_carteltv_automatically_when_the_device),
            value = startOnBoot,
            focus = null,
        ) {
            startOnBoot = !startOnBoot
            AppPreferences.startOnBoot = startOnBoot
        }

        ToggleRow(
            title = stringResource(R.string.settings_android_tv_watch_next_row),
            desc = stringResource(R.string.settings_show_android_tv_watch_next_programmes),
            value = showWatchNext,
            focus = null,
        ) {
            showWatchNext = !showWatchNext
            AppPreferences.showWatchNext = showWatchNext
            com.carteltv.tv.data.watch.WatchNextRepository.invalidate()
        }

        ValueRow(
            title = stringResource(R.string.settings_home_rows),
            desc = stringResource(R.string.settings_home_rows_desc),
            value = stringResource(R.string.settings_open),
        ) {
            pickHomeRow(ctx)
        }

        // "Navigation Sounds" removed: the real click-sound gate is AppPreferences.focusSounds
        // (read in Theme.kt); navSounds never had a reader.

        Section(stringResource(R.string.settings_assigned_keys))
        val binds = remember(bindTick, st.capturePending) { AppPreferences.remapBindings() }
        if (binds.isEmpty()) {
            Caption(stringResource(R.string.settings_no_keys_are_assigned_yet))
        } else {
            binds.forEach { b ->
                ValueRow(
                    title = "${com.carteltv.tv.data.remap.KeyRemap.keyLabel(b.keyCode)} · " +
                        if (b.flavor == com.carteltv.tv.data.remap.KeyRemap.Flavor.PLAIN) stringResource(R.string.settings_press) else stringResource(R.string.settings_hold),
                    desc = com.carteltv.tv.data.remap.KeyRemap.actionById(b.action)?.label ?: b.action,
                    value = stringResource(R.string.settings_clear), focus = null,
                ) {
                    AppPreferences.clearRemapBinding(b)
                    com.carteltv.tv.data.remap.KeyRemapService.notifyPrefsChanged(ctx)
                    bindTick++
                }
            }
        }

        Section(stringResource(R.string.settings_new_assignment))
        Caption(stringResource(R.string.settings_select_an_action_then_assign_a))
        var pickedAction by remember { mutableStateOf<String?>(null) }
        com.carteltv.tv.data.remap.KeyRemap.ACTIONS.forEach { a ->
            ChoiceRow(
                title = a.label,
                selected = pickedAction == a.id,
                focus = null,
            ) { pickedAction = a.id }
        }
        ValueRow(
            title = stringResource(R.string.settings_assign_a_key_short_press),
            desc = stringResource(R.string.settings_the_action_runs_when_the_key),
            value = stringResource(R.string.settings_assign), focus = null,
        ) {
            pickedAction?.let {
                st.actionForCapture = it
                st.capturePending = com.carteltv.tv.data.remap.KeyRemap.Flavor.PLAIN
            }
        }
        ValueRow(
            title = stringResource(R.string.settings_assign_a_key_long_press),
            desc = stringResource(R.string.settings_the_action_runs_when_the_key_2),
            value = stringResource(R.string.settings_assign), focus = null,
        ) {
            pickedAction?.let {
                st.actionForCapture = it
                st.capturePending = com.carteltv.tv.data.remap.KeyRemap.Flavor.LONG
            }
        }
        if (pickedAction == null) Caption(stringResource(R.string.settings_select_an_action_first))
    }
}

@Composable
internal fun KeyCaptureOverlay(
    onCaptured: (com.carteltv.tv.data.remap.KeyRemap.Flavor, Int) -> Unit,
    onCancel: () -> Unit,
) {
    var downMs by remember { mutableLongStateOf(0L) }
    val captureFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { suspendRunCatching { captureFocus.awaitFocus() } }
    BackHandler { onCancel() }

    Box(
        Modifier.fillMaxSize().background(ThemeSemantics.scrimModal)
            .focusRequester(captureFocus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                when {
                    ev.type == KeyEventType.KeyDown -> {
                        if (ev.key.nativeKeyCode == android.view.KeyEvent.KEYCODE_BACK) {
                            onCancel(); true
                        } else {
                            if (downMs == 0L) downMs = System.currentTimeMillis()
                            true
                        }
                    }
                    ev.type == KeyEventType.KeyUp && downMs > 0 -> {
                        val held = System.currentTimeMillis() - downMs
                        downMs = 0L
                        val flavor = if (held >= 800)
                            com.carteltv.tv.data.remap.KeyRemap.Flavor.LONG
                        else com.carteltv.tv.data.remap.KeyRemap.Flavor.PLAIN
                        onCaptured(flavor, ev.key.nativeKeyCode)
                        true
                    }
                    else -> false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.settings_press_a_key), fontSize = ThemeSpec.Type.title, fontWeight = FontWeight.Bold, color = ThemeSemantics.textEmphatic, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Spacer(Modifier.height(ThemeSpec.Space.sm))
            Text(stringResource(R.string.settings_press_or_hold_the_key_you),
                fontSize = ThemeSpec.Type.meta, color = ThemeSemantics.textSecondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

