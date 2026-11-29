package com.carteltv.tv.ui.apps

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.apps.InstalledAppsCache
import com.carteltv.tv.data.cleaner.AppEntry
import com.carteltv.tv.data.cleaner.CleanPlan
import com.carteltv.tv.data.cleaner.DeviceCleaner
import com.carteltv.tv.data.cleaner.Guard
import com.carteltv.tv.data.cleaner.JunkKind
import com.carteltv.tv.data.cleaner.ShellStatus
import com.carteltv.tv.data.cleaner.Snapshot
import com.carteltv.tv.ui.components.AutoSizeText
import com.carteltv.tv.ui.components.OverlayCoordinator
import com.carteltv.tv.ui.components.SectionTitle
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableNoIndication
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.glassRow
import com.carteltv.tv.ui.components.glassRowDim
import com.carteltv.tv.ui.components.rememberAppIcon
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.nav.PagePadding
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object CleanerOverlayState {
    var open by mutableStateOf(false)
        private set

    fun show() {
        open = true
    }

    fun hide() {
        open = false
    }
}

// Status copy comes from string resources; see cleaner_scanning / cleaner_needs_power.
private val AppIconSize = 36.dp

/** The Apps page's cleaner: stop what is running, empty caches, delete junk, and manage each app. */
@Composable
fun CleanerOverlay() {
    if (!CleanerOverlayState.open) return

    val ctx = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    // One pass at a time: a rescan started by a package change waits for the clean already running.
    val gate = remember { Mutex() }
    val listState = rememberLazyListState()
    val firstRow = remember { FocusRequester() }
    var snapshot by remember { mutableStateOf<Snapshot?>(null) }
    val scanning = resources.getString(R.string.cleaner_scanning)
    val needsPower = resources.getString(R.string.cleaner_needs_power)
    var busy by remember { mutableStateOf<String?>(scanning) }
    // How the last "turn on" ended, so the row can say why full power is still off.
    var attempt by remember { mutableStateOf<ShellStatus?>(null) }
    var listFocused by remember { mutableStateOf(false) }
    val launcherApps = InstalledAppsCache.apps
    val size: (Long) -> String = { Formatter.formatShortFileSize(ctx, it) }

    suspend fun rescan(): Snapshot = DeviceCleaner.scan(ctx, InstalledAppsCache.apps).also { snapshot = it }

    /** Runs [block] as the one pass in flight and shows what it returns in the status pill. */
    fun work(
        label: String,
        block: suspend () -> String?,
    ) {
        if (busy != null) return
        busy = label
        scope.launch {
            gate.withLock {
                busy = label
                try {
                    block()?.let(TransientStatus::show)
                } finally {
                    busy = null
                }
            }
        }
    }

    fun clean(
        label: String,
        plan: CleanPlan,
    ) = work(label) {
        val before = snapshot ?: return@work null
        DeviceCleaner.execute(ctx, plan)
        DeviceCleaner.report(ctx, before, rescan(), plan, size)
    }

    fun turnOn() {
        work(resources.getString(R.string.cleaner_waiting_debug)) {
            val status = DeviceCleaner.enableShell(ctx)
            attempt = status
            rescan()
            when (status) {
                ShellStatus.READY -> resources.getString(R.string.cleaner_power_on_done)
                ShellStatus.DEBUGGING_OFF -> resources.getString(R.string.cleaner_debug_off_done)
                ShellStatus.NOT_ALLOWED -> resources.getString(R.string.cleaner_not_allowed_done)
                else -> resources.getString(R.string.cleaner_no_shell_done)
            }
        }
    }

    fun askPower() {
        val title = resources.getString(R.string.cleaner_turn_on_power_title)
        val message = resources.getString(R.string.cleaner_power_message)
        val confirmLabel = resources.getString(R.string.cleaner_turn_on)
        val waitingDebug = resources.getString(R.string.cleaner_waiting_debug)
        val powerOnDone = resources.getString(R.string.cleaner_power_on_done)
        val debugOffDone = resources.getString(R.string.cleaner_debug_off_done)
        val notAllowedDone = resources.getString(R.string.cleaner_not_allowed_done)
        val noShellDone = resources.getString(R.string.cleaner_no_shell_done)
        TvDialogs.confirm(
            title = title,
            message = message,
            confirmLabel = confirmLabel,
        ) {
            work(waitingDebug) {
                val status = DeviceCleaner.enableShell(ctx)
                attempt = status
                rescan()
                when (status) {
                    ShellStatus.READY -> powerOnDone
                    ShellStatus.DEBUGGING_OFF -> debugOffDone
                    ShellStatus.NOT_ALLOWED -> notAllowedDone
                    else -> noShellDone
                }
            }
        }
    }

    BackHandler { CleanerOverlayState.hide() }

    LaunchedEffect(launcherApps) {
        gate.withLock {
            busy = scanning
            try {
                rescan()
            } finally {
                busy = null
            }
        }
    }

    // Start scanning immediately on launch, in addition to the "force-stop/close" flow.
    LaunchedEffect(Unit) {
        if (busy == null) {
            rescan()
        }
    }

    // Focus needs a home on open, and again whenever the row holding it is cleaned away.
    LaunchedEffect(snapshot) {
        repeat(2) { withFrameNanos { } }
        if (!listFocused) {
            listState.scrollToItem(0)
            firstRow.awaitFocus()
        }
    }

    val snap = snapshot
    val ready = snap?.shell == ShellStatus.READY
    val shell = snap?.shell?.takeIf { it != ShellStatus.OFF } ?: attempt?.takeIf { it != ShellStatus.READY } ?: ShellStatus.OFF
    val files = snap?.files.orEmpty()
    val appCaches = remember(files) { files.filter { it.kind == JunkKind.APP_CACHE } }
    val junk = remember(files) { files.filter { it.kind == JunkKind.TEMP || it.kind == JunkKind.THUMBNAIL } }
    val installers = remember(files) { files.filter { it.kind == JunkKind.INSTALLER } }
    val review = remember(files) { files.filter { !it.kind.sweepable } }

    fun appMenu(app: AppEntry) {
        val actions = ArrayList<Pair<String, () -> Unit>>()
        // The box depends on these; a force-stop or reset would leave it without a keyboard, a home screen or its VPN.
        val protected = app.guard != null && app.guard != Guard.KEPT
        if (!protected) {
            actions +=
                (if (ready) resources.getString(R.string.cleaner_force_stop) else resources.getString(R.string.cleaner_close_in_background)) to {
                    clean(resources.getString(R.string.cleaner_stopping_app, app.label), CleanPlan(stop = listOf(app.packageName)))
                }
            actions +=
                (
                    if (app.guard ==
                        Guard.KEPT
                    ) {
                        resources.getString(R.string.cleaner_stop_during)
                    } else {
                        resources.getString(R.string.cleaner_keep_running)
                    }
                ) to
                {
                    DeviceCleaner.setKept(ctx, app.packageName, app.guard != Guard.KEPT)
                    work(scanning) {
                        rescan()
                        null
                    }
                }
            if (ready) {
                actions += resources.getString(R.string.cleaner_reset_app_data) to {
                    TvDialogs.confirm(
                        title = resources.getString(R.string.cleaner_reset_app_confirm, app.label),
                        message = resources.getString(R.string.cleaner_reset_message),
                        confirmLabel = resources.getString(R.string.cleaner_reset),
                        destructive = true,
                    ) {
                        work(resources.getString(R.string.cleaner_resetting, app.label)) {
                            val done = DeviceCleaner.resetApp(ctx, app.packageName)
                            rescan()
                            if (done) {
                                resources.getString(
                                    R.string.cleaner_app_reset,
                                    app.label,
                                )
                            } else {
                                resources.getString(R.string.cleaner_app_reset_failed, app.label)
                            }
                        }
                    }
                }
                if (!app.system) {
                    actions += resources.getString(R.string.cleaner_uninstall) to {
                        TvDialogs.confirm(
                            title = resources.getString(R.string.cleaner_uninstall_confirm, app.label),
                            message = resources.getString(R.string.cleaner_uninstall_message),
                            confirmLabel = resources.getString(R.string.cleaner_uninstall),
                            destructive = true,
                        ) {
                            work(resources.getString(R.string.cleaner_uninstalling, app.label)) {
                                val done = DeviceCleaner.uninstall(ctx, app.packageName)
                                if (done) InstalledAppsCache.reload(ctx)
                                rescan()
                                if (done) {
                                    resources.getString(
                                        R.string.cleaner_app_uninstalled,
                                        app.label,
                                    )
                                } else {
                                    resources.getString(R.string.cleaner_app_uninstall_failed, app.label)
                                }
                            }
                        }
                    }
                }
            }
        }
        actions += resources.getString(R.string.cleaner_app_info) to {
            open(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.parse("package:${app.packageName}")))
        }
        TvDialogs.menu(title = app.label, items = actions.map { it.first }, message = guardNote(ctx, app.guard)) { actions[it].second() }
    }

    Box(Modifier.fillMaxSize().trapFocus()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(ThemeSemantics.scrimModal)
                .dismissScrim { CleanerOverlayState.hide() },
        )

        // The All apps sheet's geometry, so both Apps-page overlays open as the same panel.
        val sheetWidth = ThemeSpec.Safe.horizontal * 2 + ThemeSpec.Layout.appOverlaySheetWidth * 4 + ThemeSpec.Space.md * 3
        val sheetShape = RoundedCornerShape(topEnd = ThemeSpec.Card.cornerLg, bottomEnd = ThemeSpec.Card.cornerLg)
        Column(
            Modifier
                .fillMaxHeight()
                .width(sheetWidth)
                .clip(sheetShape)
                .background(ThemeSemantics.surfaceRest)
                .border(1.dp, ThemeSemantics.hairline, sheetShape),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = ThemeSpec.Space.margin,
                        top = ThemeSpec.Space.md,
                        end = ThemeSpec.Safe.horizontal,
                        bottom = ThemeSpec.Space.sm,
                    ),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AutoSizeText(
                        resources.getString(R.string.cleaner_title),
                        fontSize = ThemeSpec.Type.titleL,
                        fontWeight = FontWeight.Bold,
                        fontFamily = ThemeSpec.Font.display,
                        color = ThemeSemantics.textEmphatic,
                        letterSpacing = ThemeSpec.Type.trackHeadline,
                    )
                    Spacer(Modifier.width(ThemeSpec.Space.cozy))
                    Box(Modifier.size(6.dp).background(ThemeSemantics.accent, CircleShape))
                    Spacer(Modifier.width(ThemeSpec.Space.sm))
                    Text(
                        if (ready) resources.getString(R.string.cleaner_full_power) else resources.getString(R.string.cleaner_limited),
                        fontSize = ThemeSpec.Type.meta,
                        color = ThemeSemantics.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    busy
                        ?: snap
                            ?.let {
                                resources.getString(
                                    R.string.cleaner_memory_free,
                                    size(it.ramFree),
                                    size(it.ramTotal),
                                    size(it.diskFree),
                                    size(it.diskTotal),
                                )
                            }.orEmpty(),
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            LazyColumn(
                state = listState,
                contentPadding = PagePadding,
                verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
                modifier = Modifier.weight(1f).onFocusChanged { listFocused = it.hasFocus },
            ) {
                item(key = "all") {
                    CleanerRow(
                        title = resources.getString(R.string.cleaner_clean_everything),
                        detail =
                            when {
                                snap == null -> {
                                    scanning
                                }

                                ready -> {
                                    resources.getString(
                                        R.string.cleaner_clean_everything_detail,
                                        count(ctx, snap.stoppable.size, R.string.cleaner_noun_app, R.string.cleaner_noun_apps),
                                        count(ctx, junk.size, R.string.cleaner_noun_junk, R.string.cleaner_noun_junks),
                                    )
                                }

                                else -> {
                                    resources.getString(R.string.cleaner_close_background)
                                }
                            },
                        modifier = Modifier.focusRequester(firstRow),
                    ) {
                        if (snap == null) return@CleanerRow
                        val plan = CleanPlan(stop = snap.stoppable, killCached = true, trimCaches = true, delete = appCaches + junk)
                        if (!ready) {
                            clean(resources.getString(R.string.cleaner_closing_apps), plan)
                        } else {
                            TvDialogs.confirm(
                                title = resources.getString(R.string.cleaner_clean_everything_confirm),
                                message =
                                    resources.getString(
                                        R.string.cleaner_clean_everything_message,
                                        count(ctx, snap.stoppable.size, R.string.cleaner_noun_app, R.string.cleaner_noun_apps),
                                        count(ctx, junk.size, R.string.cleaner_noun_junk, R.string.cleaner_noun_junks),
                                    ),
                                confirmLabel = resources.getString(R.string.cleaner_clean),
                            ) { clean(resources.getString(R.string.cleaner_cleaning), plan) }
                        }
                    }
                }
                item(key = "stop") {
                    CleanerRow(
                        title = resources.getString(R.string.cleaner_stop_running),
                        detail =
                            when {
                                snap == null -> {
                                    scanning
                                }

                                !ready -> {
                                    resources.getString(
                                        R.string.cleaner_ask_to_close,
                                        count(ctx, snap.stoppable.size, R.string.cleaner_noun_app, R.string.cleaner_noun_apps),
                                    )
                                }

                                snap.stoppable.isEmpty() -> {
                                    resources.getString(R.string.cleaner_nothing_to_stop)
                                }

                                else -> {
                                    resources.getString(
                                        R.string.cleaner_running_in_use,
                                        snap.stoppable.size,
                                        size(snap.stoppable.sumOf { snap.running[it] ?: 0L }),
                                    )
                                }
                            },
                    ) {
                        if (snap !=
                            null
                        ) {
                            clean(resources.getString(R.string.cleaner_stopping_apps), CleanPlan(stop = snap.stoppable, killCached = true))
                        }
                    }
                }
                item(key = "caches") {
                    CleanerRow(
                        title = resources.getString(R.string.cleaner_clear_caches),
                        detail =
                            when {
                                snap == null -> {
                                    scanning
                                }

                                !ready -> {
                                    needsPower
                                }

                                else -> {
                                    snap.cacheTotal?.let { resources.getString(R.string.cleaner_cached_across, size(it)) }
                                        ?: resources.getString(R.string.cleaner_every_app_cache)
                                }
                            },
                    ) {
                        if (snap == null) return@CleanerRow
                        if (ready) {
                            clean(
                                resources.getString(R.string.cleaner_clearing_caches),
                                CleanPlan(trimCaches = true, delete = appCaches),
                            )
                        } else {
                            askPower()
                        }
                    }
                }
                item(key = "junk") {
                    CleanerRow(
                        title = resources.getString(R.string.cleaner_delete_junk),
                        detail =
                            when {
                                snap == null -> {
                                    scanning
                                }

                                !ready -> {
                                    needsPower
                                }

                                junk.isEmpty() -> {
                                    resources.getString(R.string.cleaner_nothing_found)
                                }

                                else -> {
                                    resources.getString(
                                        R.string.cleaner_count_size,
                                        count(ctx, junk.size, R.string.cleaner_noun_file, R.string.cleaner_noun_files),
                                        size(junk.sumOf { it.bytes }),
                                    )
                                }
                            },
                    ) {
                        when {
                            snap == null -> {
                                Unit
                            }

                            !ready -> {
                                askPower()
                            }

                            junk.isNotEmpty() -> {
                                TvDialogs.confirm(
                                    title =
                                        resources.getString(
                                            R.string.cleaner_delete_junk_confirm,
                                            count(ctx, junk.size, R.string.cleaner_noun_junk, R.string.cleaner_noun_junks),
                                        ),
                                    message =
                                        resources.getString(
                                            R.string.cleaner_junk_message,
                                            size(junk.sumOf { it.bytes }),
                                        ),
                                    confirmLabel = resources.getString(R.string.cleaner_delete),
                                    destructive = true,
                                ) { clean(resources.getString(R.string.cleaner_deleting_junk), CleanPlan(delete = junk)) }
                            }
                        }
                    }
                }
                if (installers.isNotEmpty()) {
                    item(key = "installers") {
                        CleanerRow(
                            title = resources.getString(R.string.cleaner_delete_installers),
                            detail =
                                resources.getString(
                                    R.string.cleaner_count_size,
                                    count(ctx, installers.size, R.string.cleaner_noun_apk, R.string.cleaner_noun_apks),
                                    size(installers.sumOf { it.bytes }),
                                ),
                        ) {
                            TvDialogs.confirm(
                                title =
                                    resources.getString(
                                        R.string.cleaner_delete_installers_confirm,
                                        count(ctx, installers.size, R.string.cleaner_noun_installer, R.string.cleaner_noun_installers),
                                    ),
                                message = resources.getString(R.string.cleaner_installers_message),
                                confirmLabel = resources.getString(R.string.cleaner_delete),
                                destructive = true,
                            ) { clean(resources.getString(R.string.cleaner_deleting_installers), CleanPlan(delete = installers)) }
                        }
                    }
                }
                item(key = "power") {
                    when (shell) {
                        ShellStatus.READY -> {
                            CleanerRow(resources.getString(R.string.cleaner_power_on), resources.getString(R.string.cleaner_power_connected)) {
                                TvDialogs.confirm(
                                    title = resources.getString(R.string.cleaner_power_off_confirm),
                                    message = resources.getString(R.string.cleaner_power_off_message),
                                    confirmLabel = resources.getString(R.string.cleaner_turn_off),
                                ) {
                                    DeviceCleaner.disableShell(ctx)
                                    attempt = null
                                    work(scanning) {
                                        rescan()
                                        null
                                    }
                                }
                            }
                        }

                        ShellStatus.DEBUGGING_OFF -> {
                            CleanerRow(resources.getString(R.string.cleaner_debug_off), resources.getString(R.string.cleaner_debug_off_detail)) {
                                TvDialogs.menu(
                                    title = resources.getString(R.string.cleaner_debug_off),
                                    items =
                                        listOf(
                                            resources.getString(R.string.cleaner_open_dev_options),
                                            resources.getString(R.string.cleaner_try_again),
                                        ),
                                    message = resources.getString(R.string.cleaner_dev_options_note),
                                ) { pick ->
                                    if (pick == 0) open(ctx, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) else turnOn()
                                }
                            }
                        }

                        ShellStatus.NOT_ALLOWED -> {
                            CleanerRow(
                                resources.getString(R.string.cleaner_not_allowed),
                                resources.getString(R.string.cleaner_not_allowed_detail),
                            ) { turnOn() }
                        }

                        ShellStatus.FAILED -> {
                            CleanerRow(resources.getString(R.string.cleaner_no_shell), resources.getString(R.string.cleaner_try_again)) { turnOn() }
                        }

                        ShellStatus.OFF -> {
                            CleanerRow(
                                resources.getString(R.string.cleaner_turn_on_power),
                                resources.getString(R.string.cleaner_turn_on_power_detail),
                            ) { askPower() }
                        }
                    }
                }

                if (snap != null && snap.apps.isNotEmpty()) {
                    item(key = "apps-title") {
                        SectionTitle(
                            resources.getString(R.string.cleaner_apps),
                            Modifier.padding(top = ThemeSpec.Space.md),
                            note = "${snap.apps.size}",
                        )
                    }
                    items(snap.apps, key = { "app:${it.packageName}" }) { app ->
                        CleanerRow(
                            title = app.label,
                            detail = appDetail(ctx, app, size),
                            badge = app.guard?.let { guardBadge(ctx, it) },
                            leading = { AppIcon(app) },
                        ) { appMenu(app) }
                    }
                }

                if (review.isNotEmpty()) {
                    item(key = "files-title") {
                        SectionTitle(
                            resources.getString(
                                R.string.cleaner_files_review,
                            ),
                            Modifier.padding(top = ThemeSpec.Space.md),
                            note =
                                size(
                                    review.sumOf {
                                        it.bytes
                                    },
                                ),
                        )
                    }
                    items(review, key = { "file:${it.path}" }) { file ->
                        CleanerRow(title = file.name, detail = "${size(file.bytes)} · ${file.folder}") {
                            TvDialogs.confirm(
                                title = resources.getString(R.string.cleaner_delete_file_confirm, file.name),
                                message = resources.getString(R.string.cleaner_file_message, size(file.bytes), file.folder),
                                confirmLabel = resources.getString(R.string.cleaner_delete),
                                destructive = true,
                            ) { clean(resources.getString(R.string.cleaner_deleting_file, file.name), CleanPlan(delete = listOf(file))) }
                        }
                    }
                }
            }

            Text(
                resources.getString(R.string.cleaner_hint),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                modifier = Modifier.padding(start = ThemeSpec.Space.margin, top = ThemeSpec.Space.sm, bottom = ThemeSpec.Space.cozy),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CleanerRow(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    badge: String? = null,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier
            .fillMaxWidth()
            .glassRow(focused, pressed)
            .clickableNoIndication(interaction, onClick)
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(ThemeSpec.Space.cozy))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = ThemeSpec.Type.body,
                color = if (focused) ThemeSemantics.textEmphatic else ThemeSemantics.textPrimary,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(detail, fontSize = ThemeSpec.Type.meta, color = glassRowDim(focused), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (badge != null) {
            Spacer(Modifier.width(ThemeSpec.Space.cozy))
            Text(
                badge,
                fontSize = ThemeSpec.Type.label,
                fontWeight = FontWeight.Black,
                fontFamily = ThemeSpec.Font.broadcast,
                letterSpacing = ThemeSpec.Type.trackCaps,
                color = glassRowDim(focused),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AppIcon(app: AppEntry) {
    val icon = app.launcher?.let { rememberAppIcon(it) }
    Box(
        Modifier
            .size(AppIconSize)
            .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
            .background(ThemeSemantics.textEmphatic.copy(alpha = 0.06f)),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Image(bitmap = icon, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(
                app.label.take(1).uppercase(),
                fontSize = ThemeSpec.Type.body,
                color = ThemeSemantics.accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

private fun appDetail(
    ctx: Context,
    app: AppEntry,
    size: (Long) -> String,
): String =
    listOfNotNull(
        app.ramBytes?.let { ctx.getString(R.string.cleaner_running_mem, size(it)) },
        app.storageBytes?.let { ctx.getString(R.string.cleaner_storage, size(it)) },
        app.cacheBytes?.takeIf { it > 0 }?.let { ctx.getString(R.string.cleaner_cache, size(it)) },
    ).joinToString(" · ").ifEmpty { app.packageName }

private fun guardBadge(
    ctx: Context,
    guard: Guard,
): String =
    when (guard) {
        Guard.HOME -> ctx.getString(R.string.guard_home)
        Guard.KEYBOARD -> ctx.getString(R.string.guard_keyboard)
        Guard.ACCESSIBILITY -> ctx.getString(R.string.guard_accessibility)
        Guard.VPN -> ctx.getString(R.string.guard_vpn)
        Guard.KEPT -> ctx.getString(R.string.guard_kept)
    }

private fun guardNote(
    ctx: Context,
    guard: Guard?,
): String? =
    when (guard) {
        Guard.HOME -> ctx.getString(R.string.guard_home_note)
        Guard.KEYBOARD -> ctx.getString(R.string.guard_keyboard_note)
        Guard.ACCESSIBILITY -> ctx.getString(R.string.guard_accessibility_note)
        Guard.VPN -> ctx.getString(R.string.guard_vpn_note)
        Guard.KEPT -> ctx.getString(R.string.guard_kept_note)
        null -> null
    }

private fun count(
    ctx: Context,
    n: Int,
    singular: Int,
    plural: Int,
): String =
    if (n == 1) {
        ctx.getString(R.string.cleaner_one, ctx.getString(singular))
    } else {
        ctx.getString(R.string.cleaner_many, n, ctx.getString(plural))
    }

private fun open(
    ctx: Context,
    intent: Intent,
) {
    val launched = runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    if (!launched) TransientStatus.show(ctx.getString(R.string.cleaner_settings_missing))
}
