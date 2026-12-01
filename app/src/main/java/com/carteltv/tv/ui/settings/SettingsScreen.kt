package com.carteltv.tv.ui.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.remap.KeyRemap
import com.carteltv.tv.data.remap.KeyRemapService
import com.carteltv.tv.data.setup.SetupCodec
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.TvTextField
import com.carteltv.tv.ui.components.pageColumn
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.listRow
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.theme.*

internal enum class SettingsPage {
    ROOT,
    PLAYBACK,
    PROVIDER,
    LAUNCHER,
    THEMES,
    YOUTUBE,
    RECORDINGS,
    ACCOUNTS,
    DEVICE_CARE,
    SCREENSAVER,
    CONFIG,
    REMOTE,
    PROFILES,
    ABOUT,
    DNS,
    SPORTS,
    ADDONS,
    ADVANCED,
    ASSISTANT,
}

/** Where Back goes from a page: the low-level pages live under Advanced, everything else under the root list. */
private fun parentOf(page: SettingsPage): SettingsPage =
    when (page) {
        SettingsPage.REMOTE, SettingsPage.DNS, SettingsPage.CONFIG, SettingsPage.DEVICE_CARE -> SettingsPage.ADVANCED
        else -> SettingsPage.ROOT
    }

/** One-shot request for the next Settings screen to open straight on a page. */
internal object SettingsDeepLink {
    var addons = false
    var recordings = false
}

@Composable
fun SettingsScreen() {
    var page by rememberSaveable { mutableStateOf(SettingsPage.ROOT) }
    // The request is read here, not in the initializer above: a restored page skips that lambda, which would ignore
    // the link and leave its flag set for some later, unrelated visit.
    LaunchedEffect(Unit) {
        val linked =
            when {
                SettingsDeepLink.addons -> SettingsPage.ADDONS
                SettingsDeepLink.recordings -> SettingsPage.RECORDINGS
                else -> null
            } ?: return@LaunchedEffect
        SettingsDeepLink.addons = false
        SettingsDeepLink.recordings = false
        page = linked
    }
    var rootSel by rememberSaveable { mutableIntStateOf(0) }
    // The row the user last opened. Unlike rootSel it is only set by opening a page, so an incidental focus event on
    // the list when it returns cannot overwrite where Back should land.
    var openedRow by rememberSaveable { mutableIntStateOf(0) }
    // One focus target per category row, numbered in rail order; the count comes from the groups, so a row added
    // there cannot leave this list short.
    val rootFocusers = remember { List(rootGroups().sumOf { it.rows.size }) { FocusRequester() } }
    val pageFocus = remember { FocusRequester() }

    // dialog state (Shield overlays these on top of the column)
    var showTrakt by rememberSaveable { mutableStateOf(false) }
    var showDebrid by rememberSaveable { mutableStateOf(false) }
    val cfg = remember { ConfigState() }

    // Settings-door PIN: memory latch dies with the process.
    // Zone "settings" opens once per app run; SET flow reuses the same overlay.
    var pinPrompt by remember { mutableStateOf<String?>(null) } // null | "enter" | "set"
    val doorArmed = AppPreferences.pin.settingsPinOn && AppPreferences.pin.settingsPinIsSet()
    val doorOpen = doorArmed && PinLatch.isOpen("settings")

    // BACK law, Shield-exact: dialog → page → root. Later handlers win.
    BackHandler(enabled = page != SettingsPage.ROOT) { page = parentOf(page) }
    BackHandler(enabled = showTrakt) { showTrakt = false }
    BackHandler(enabled = showDebrid) { showDebrid = false }
    BackHandler(enabled = pinPrompt != null) { pinPrompt = null }

    // initial focus lands on the remembered row; returning from a page
    // restores it instead of snapping back to the top (Shield behaviour)
    // Returning to the list is handled in SettingsColumn, which scrolls the remembered row into view before
    // asking for its focus; a second request from here only raced with it.
    LaunchedEffect(page) {
        if (page != SettingsPage.ROOT) suspendRunCatching { pageFocus.awaitFocus() }
    }

    // Door PIN overlay: check BEFORE mounting SettingsColumn so focus never leaks underneath.
    if (doorArmed && !doorOpen && pinPrompt == null) {
        PinGate(
            title = stringResource(R.string.nav_settings),
            onOk = { pin ->
                if (AppPreferences.pin.settingsPinVerify(pin)) {
                    PinLatch.open("settings")
                    true
                } else {
                    false
                }
            },
            onCancel = {
                pinPrompt = null
                Nav.pop()
            },
        )
        return
    }

    SettingsColumn(
        page,
        rootSel,
        openedRow,
        rootFocusers,
        pageFocus,
        cfg,
        onRootSelect = { i -> rootSel = i },
        onOpen = { p ->
            openedRow = rootSel
            page = p
        },
        onTrakt = { showTrakt = true },
        onDebrid = { showDebrid = true },
    )

    val cfgCtx = LocalContext.current
    val resources = LocalResources.current
    cfg.code?.let { code ->
        SettingsCodePage(
            heading = stringResource(R.string.settings_configuration_code),
            initial = code,
            readOnly = true,
            primary = stringResource(R.string.settings_copy),
        ) {
            cfg.code = null
            if (it.isBlank()) return@SettingsCodePage
            val cm = cfgCtx.getSystemService(ClipboardManager::class.java)
            suspendRunCatching { cm?.setPrimaryClip(ClipData.newPlainText("cartel", code)) }
            cfg.status = resources.getString(R.string.settings_copied_to_the_clipboard)
        }
    }
    if (cfg.import) {
        SettingsCodePage(
            heading = stringResource(R.string.settings_import_configuration_code),
            initial = "",
            readOnly = false,
            primary = stringResource(R.string.settings_apply),
        ) { pasted ->
            cfg.import = false
            if (pasted.isNotBlank()) {
                suspendRunCatching {
                    val snap = SetupCodec.decode(pasted)
                    cfg.snapshot = SetupCodec.apply(snap)
                    cfg.canUndo = true
                    cfg.status = resources.getString(R.string.settings_imported_you_can_revert_to_the)
                }.onFailure {
                    cfg.status = resources.getString(R.string.settings_the_code_is_not_valid)
                }
            }
        }
    }

    DisposableEffect(Unit) {
        PinRequests.requestSet = { pinPrompt = "set" }
        onDispose { PinRequests.requestSet = null }
    }
    if (pinPrompt == "set") {
        PinGate(
            title = stringResource(R.string.settings_choose_a_new_pin),
            onOk = { pin ->
                if (pin.length in 1..8) {
                    AppPreferences.pin.settingsPinSet(pin)
                    AppPreferences.pin.settingsPinOn = true
                    PinLatch.open("settings")
                    pinPrompt = null
                    true
                } else {
                    false
                }
            },
            onCancel = { pinPrompt = null },
        )
    }

    ProfilePinSetGate()

    if (showDebrid) {
        BackHandler(enabled = true) { showDebrid = false }
        Box(
            Modifier.fillMaxSize().background(ThemeSemantics.scrimModal).dismissScrim { showDebrid = false },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                // Dialog chrome: the modal surface, so the downloads' panel-toned cards at rest still read as cards on it.
                Modifier
                    .trapFocus()
                    .width(ThemeSpec.Layout.dialogWide)
                    .fillMaxHeight(0.9f)
                    .floatingPane(RoundedCornerShape(ThemeSpec.Card.cornerLg)),
            ) { DebridDownloads() }
        }
    }

    if (showTrakt) {
        BackHandler(enabled = true) { showTrakt = false }
        Box(
            Modifier.fillMaxSize().background(ThemeSemantics.scrimModal).dismissScrim { showTrakt = false },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .trapFocus()
                    .width(ThemeSpec.Layout.dialogWide)
                    .floatingPane(RoundedCornerShape(ThemeSpec.Card.cornerLg)),
            ) { TraktPairPanel(onDone = { showTrakt = false }) }
        }
    }
}

/**
 * The floor the Page sits on. The route already holds the shell's start inset; the margin here completes the
 * 48 dp safe edge, so the 280 dp index, the 24 dp gap and the 560 dp pane divide the page exactly, and a detail
 * page starts at the same edge.
 */
@Composable
private fun SettingsSheet(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().padding(
            start = ThemeSpec.Space.margin,
            end = ThemeSpec.Safe.horizontal,
            top = ThemeSpec.Space.md,
            bottom = ThemeSpec.Space.margin,
        ),
    ) {
        content()
    }
}

@Composable
private fun SettingsColumn(
    page: SettingsPage,
    rootSel: Int,
    restoreSel: Int,
    rootFocusers: List<FocusRequester>,
    pageFocus: FocusRequester,
    cfg: ConfigState,
    onRootSelect: (Int) -> Unit,
    onOpen: (SettingsPage) -> Unit,
    onTrakt: () -> Unit,
    onDebrid: () -> Unit,
) {
    val scroll = rememberLazyListState()
    val remap = remember { RemapUiState() }
    // Back from a page (and the first entry from the chooser): the remembered row wins even if an incidental focus
    // event already moved the list. Select it first, then ask frame by frame, so the pane has time to compose its group.
    LaunchedEffect(page) {
        if (page == SettingsPage.ROOT) {
            val row = restoreSel.coerceIn(rootFocusers.indices)
            onRootSelect(row)
            suspendRunCatching { rootFocusers[row].awaitFocus() }
        } else {
            // The list state is shared with the root list, so a page would open scrolled to wherever the root was,
            // with its first row, and its focus target, out of the list.
            scroll.scrollToItem(0)
        }
    }
    SettingsSheet {
        if (page == SettingsPage.ROOT) {
            SettingsRoot(rootSel, rootFocusers, onRootSelect, onOpen)
        } else {
            // Pages are flowing forms (sections, captions, rows in one item), so they stay a single wide column.
            LazyColumn(
                state = scroll,
                // Every Settings page is one seated plate rather than rows floating on the stage: the
                // same material as a dialog, used here as the page's paper. The list scrolls inside it.
                modifier =
                    Modifier
                        .pageColumn()
                        .fillMaxHeight()
                        .floatingPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                        .padding(horizontal = ThemeSpec.Space.md)
                        .focusGroup(),
                contentPadding = PaddingValues(vertical = ThemeSpec.Space.md),
            ) {
                when (page) {
                    SettingsPage.ROOT -> Unit
                    SettingsPage.PLAYBACK -> playbackPage(this, pageFocus)
                    SettingsPage.PROVIDER -> providerPage(this, pageFocus)
                    SettingsPage.LAUNCHER -> launcherPage(this, pageFocus)
                    SettingsPage.THEMES -> themesPage(this, pageFocus)
                    SettingsPage.YOUTUBE -> youtubePage(this, pageFocus)
                    SettingsPage.RECORDINGS -> recordingsPage(this, pageFocus)
                    SettingsPage.ACCOUNTS -> accountsPage(this, pageFocus, onTrakt, onDebrid)
                    SettingsPage.DEVICE_CARE -> deviceCarePage(this, pageFocus)
                    SettingsPage.SCREENSAVER -> screensaverPage(this, pageFocus)
                    SettingsPage.CONFIG -> configPage(this, pageFocus, cfg)
                    SettingsPage.REMOTE -> remotePage(this, pageFocus, remap)
                    SettingsPage.PROFILES -> profilesPage(this, pageFocus)
                    SettingsPage.ABOUT -> aboutPage(this, pageFocus)
                    SettingsPage.ASSISTANT -> assistantPage(this, pageFocus)
                    SettingsPage.DNS -> dnsPage(this, pageFocus)
                    SettingsPage.SPORTS -> sportsPage(this, pageFocus)
                    SettingsPage.ADDONS -> addonsPage(this, pageFocus)
                    SettingsPage.ADVANCED -> advancedPage(this, pageFocus, onOpen)
                }
            }
        }
    }

    // remap capture overlay rides above everything
    val captureCtx = LocalContext.current
    remap.capturePending?.let { flavor ->
        KeyCaptureOverlay(
            onCaptured = { fl, code -> remap.onCaptured(captureCtx, fl, code) },
            onCancel = { remap.capturePending = null },
        )
    }
}

/** REMOTE-page state (mirrors ConfigState pattern). */
internal class RemapUiState {
    /** flavor awaiting a key; null = idle */
    var capturePending by mutableStateOf<KeyRemap.Flavor?>(null)

    /** action id awaiting a key capture */
    var actionForCapture by mutableStateOf<String?>(null)

    fun onCaptured(
        ctx: Context,
        flavor: KeyRemap.Flavor,
        code: Int,
    ) {
        val act = actionForCapture
        capturePending = null
        actionForCapture = null
        if (act != null && code !in KeyRemap.RESERVED) {
            AppPreferences.general.addRemapBinding(
                KeyRemap.Bind(flavor, code, act),
            )
            KeyRemapService.notifyPrefsChanged(ctx)
        }
    }
}

/**
 * Opens the TV's own settings app. Shield, Google TV and AOSP all answer `com.android.tv.settings/.MainSettings`
 * (exported on every TvSettings build); the plain action covers the panels that register only for it. False means
 * the TV has neither, so the caller can say so instead of leaving the button silent.
 */
private fun openDeviceSettings(ctx: Context): Boolean {
    val intents =
        listOf(
            Intent(Intent.ACTION_MAIN).setComponent(
                ComponentName("com.android.tv.settings", "com.android.tv.settings.MainSettings"),
            ),
            Intent(Settings.ACTION_SETTINGS),
        )
    for (intent in intents) {
        // A settings app belongs in its own task: Back from it returns here, and a non-Activity context needs the flag.
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(intent)
            return true
        } catch (_: ActivityNotFoundException) {
            // Next candidate.
        } catch (_: SecurityException) {
            // A locked-down panel can refuse it; fall through to the next candidate.
        }
    }
    return false
}

/**
 * Shield's settings home: the groups stand in a column on the left, the rows of the focused group in the pane to the
 * right. Right/OK on a header enters the pane; Left off a row returns to the header of the group on show.
 */
@Composable
private fun SettingsRoot(
    sel: Int,
    rowFocusers: List<FocusRequester>,
    onSelect: (Int) -> Unit,
    onOpen: (SettingsPage) -> Unit,
) {
    val groups = rootGroups()
    val ctx = LocalContext.current
    val resources = LocalResources.current
    // Global index of each group's first row, so a rail header and its pane rows share one numbering.
    val starts = groups.scan(0) { n, g -> n + g.rows.size }.dropLast(1)
    val groupSel = starts.indexOfLast { it <= sel }.coerceAtLeast(0)
    val railFocus = remember { List(groups.size) { FocusRequester() } }
    val paneScroll = rememberLazyListState()
    LaunchedEffect(groupSel) { paneScroll.scrollToItem(0) }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier =
                Modifier
                    .width(ThemeSpec.Layout.indexRail)
                    .fillMaxHeight()
                    .floatingPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                    .focusGroup(),
            contentPadding =
                PaddingValues(
                    start = ThemeSpec.Layout.sectionGap,
                    end = ThemeSpec.Space.md,
                    top = ThemeSpec.Space.xl,
                    bottom = ThemeSpec.Space.xl,
                ),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
        ) {
            items(groups.size, key = { "rail_$it" }) { g ->
                RailItem(
                    label = stringResource(groups[g].label),
                    icon = groups[g].icon,
                    selected = g == groupSel,
                    focus = railFocus[g],
                    onFocused = { onSelect(starts[g]) },
                )
            }
        }
        // The pane is a flowing form (a section head, then its rows), so it stays a single wide column.
        LazyColumn(
            state = paneScroll,
            modifier =
                Modifier
                    .widthIn(max = ThemeSpec.Layout.indexContent)
                    .fillMaxHeight()
                    .floatingPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                    .padding(start = ThemeSpec.Space.sm, end = ThemeSpec.Space.xs)
                    .focusGroup(),
            contentPadding =
                PaddingValues(
                    start = ThemeSpec.Layout.sectionGap,
                    end = ThemeSpec.Layout.sectionGap,
                    top = ThemeSpec.Space.md,
                    bottom = ThemeSpec.Space.md,
                ),
        ) {
            item(key = "pane_head_$groupSel") { Section(stringResource(groups[groupSel].label)) }
            items(groups[groupSel].rows.size, key = { "pane_${starts[groupSel] + it}" }) { j ->
                val i = starts[groupSel] + j
                val r = groups[groupSel].rows[j]
                CatRow(
                    r.ico,
                    stringResource(r.title),
                    stringResource(r.detail),
                    // Geometry would pick whichever header sits level with the row, and switch groups on the way out.
                    modifier = Modifier.focusRequester(rowFocusers[i]).focusProperties { left = railFocus[groupSel] },
                    status = r.status?.let { stringResource(it) }.orEmpty(),
                    onFocusGained = { onSelect(i) },
                    onClick = {
                        if (r.device) {
                            if (!openDeviceSettings(ctx)) {
                                TransientStatus.show(resources.getString(R.string.settings_this_tv_does_not_expose_a))
                            }
                        } else {
                            onOpen(r.page)
                        }
                    },
                )
            }
        }
    }
}

/** A header in the left column: the group's face, with the open one marked by an accent tick. */
@Composable
private fun RailItem(
    label: String,
    icon: SettingsIcon,
    selected: Boolean,
    focus: FocusRequester,
    onFocused: () -> Unit,
) {
    var here by remember { mutableStateOf(false) }
    val lit = selected || here
    // Right and OK open the group: focus moves sideways to the pane, which is already showing this group.
    val focusManager = LocalFocusManager.current
    val enterPane = { focusManager.moveFocus(FocusDirection.Right) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .listRow(here)
            .focusRequester(focus)
            .onFocusChanged {
                here = it.isFocused
                if (it.isFocused) onFocused()
            }.onKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown &&
                    (ev.key == Key.DirectionRight || ev.key == Key.DirectionCenter || ev.key == Key.Enter)
                ) {
                    enterPane()
                    true
                } else {
                    false
                }
            }.clickableTv(showHand = false) { enterPane() }
            .padding(horizontal = ThemeSpec.Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon, tint = if (lit) ThemeSemantics.textEmphatic else ThemeSemantics.textSecondary, size = 20.dp)
        Spacer(Modifier.width(ThemeSpec.Space.md))
        Text(
            label,
            fontSize = ThemeSpec.Type.cell,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (lit) ThemeSemantics.textEmphatic else ThemeSemantics.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Box(Modifier.width(3.dp).height(24.dp).background(ThemeSemantics.accent))
        }
    }
}

/** One settings category: its row in the pane and the copy the row shows while it has focus. */
private class RootEntry(
    val ico: SettingsIcon,
    @param:StringRes val title: Int,
    @param:StringRes val status: Int?,
    @param:StringRes val detail: Int,
    val page: SettingsPage,
    /** Opens the TV's own settings app instead of a Cartel page. */
    val device: Boolean = false,
)

/** A rail header and the categories it holds. The rail and the pane both read this, so they cannot drift apart. */
private class RootGroup(
    @param:StringRes val label: Int,
    val icon: SettingsIcon,
    val rows: List<RootEntry>,
)

/** The categories in rail order. */
private fun rootGroups(): List<RootGroup> {
    val connected = AppPreferences.provider.credentials != null
    return listOf(
        RootGroup(
            R.string.settings_account,
            SettingsIcon.PEOPLE,
            listOf(
                RootEntry(
                    SettingsIcon.PROVIDER,
                    R.string.set_provider,
                    if (connected) R.string.settings_connected else R.string.settings_not_connected,
                    R.string.settings_your_server_address_username_and_password,
                    SettingsPage.PROVIDER,
                ),
                RootEntry(
                    SettingsIcon.NETWORK,
                    R.string.set_linked_accounts,
                    null,
                    R.string.settings_trakt_simkl_stremio_cloud_your_tmdb,
                    SettingsPage.ACCOUNTS,
                ),
                RootEntry(
                    SettingsIcon.PEOPLE,
                    R.string.set_profiles,
                    null,
                    R.string.settings_who_is_watching_which_profile_opens,
                    SettingsPage.PROFILES,
                ),
            ),
        ),
        RootGroup(
            R.string.settings_watching,
            SettingsIcon.PLAYBACK,
            listOf(
                RootEntry(
                    SettingsIcon.PLAYBACK,
                    R.string.set_playback,
                    null,
                    R.string.settings_display_and_audio_languages_up_next,
                    SettingsPage.PLAYBACK,
                ),
                RootEntry(
                    SettingsIcon.SPORTS,
                    R.string.set_sports,
                    null,
                    R.string.settings_display_privacy_auto_play_time_zone,
                    SettingsPage.SPORTS,
                ),
                RootEntry(
                    SettingsIcon.TUBE,
                    R.string.set_youtube,
                    null,
                    R.string.settings_direct_feed_playback_segment_bypass_and,
                    SettingsPage.YOUTUBE,
                ),
                RootEntry(
                    SettingsIcon.REC,
                    R.string.set_recordings,
                    null,
                    R.string.settings_saved_and_scheduled_recordings_and_how,
                    SettingsPage.RECORDINGS,
                ),
                RootEntry(
                    SettingsIcon.ADDON,
                    R.string.set_addons,
                    null,
                    R.string.settings_add_and_manage_your_add_ons,
                    SettingsPage.ADDONS,
                ),
            ),
        ),
        RootGroup(
            R.string.settings_appearance,
            SettingsIcon.GRID,
            listOf(
                RootEntry(
                    SettingsIcon.CALENDAR,
                    R.string.set_seasonal_themes,
                    null,
                    R.string.settings_seasonal_themes_detail,
                    SettingsPage.THEMES,
                ),
                RootEntry(
                    SettingsIcon.GRID,
                    R.string.set_interface,
                    null,
                    R.string.settings_text_security_app_channels,
                    SettingsPage.LAUNCHER,
                ),
                RootEntry(
                    SettingsIcon.MOON,
                    R.string.set_standby,
                    null,
                    R.string.settings_what_the_tv_shows_while_it,
                    SettingsPage.SCREENSAVER,
                ),
            ),
        ),
        RootGroup(
            R.string.settings_system,
            SettingsIcon.TOOLS,
            listOf(
                RootEntry(
                    SettingsIcon.MIC,
                    R.string.set_assistant,
                    null,
                    R.string.settings_open_cartel_with_the_remote_mic,
                    SettingsPage.ASSISTANT,
                ),
                RootEntry(
                    SettingsIcon.TOOLS,
                    R.string.set_advanced,
                    null,
                    R.string.settings_buffering_display_audio_controls_dns_blockin,
                    SettingsPage.ADVANCED,
                ),
                RootEntry(
                    SettingsIcon.INFO,
                    R.string.set_about,
                    null,
                    R.string.settings_system_information_and_updates,
                    SettingsPage.ABOUT,
                ),
                RootEntry(
                    SettingsIcon.TV,
                    R.string.settings_device_settings,
                    null,
                    R.string.settings_device_settings_detail,
                    SettingsPage.ROOT,
                    device = true,
                ),
            ),
        ),
    )
}
