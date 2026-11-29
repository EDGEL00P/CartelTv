package com.carteltv.tv.ui.settings

import androidx.compose.ui.res.stringResource
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching

import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.ThemeSemantics
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.tv.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.ui.theme.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalFocusManager
import com.carteltv.tv.ui.catalog.ActionButton
import com.carteltv.tv.ui.components.TvTextField
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.glassRow
import com.carteltv.tv.ui.components.glassRowDim
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.nav.cardSurface

internal enum class SettingsPage {
    ROOT, PLAYBACK, PROVIDER, LAUNCHER, YOUTUBE, RECORDINGS,
    ACCOUNTS, DEVICE_CARE, SCREENSAVER, CONFIG, REMOTE, PROFILES, ABOUT, DNS,
    SPORTS, ADDONS, ADVANCED, ASSISTANT,
}

/** Where Back goes from a page: the low-level pages live under Advanced, everything else under the root list. */
private fun parentOf(page: SettingsPage): SettingsPage = when (page) {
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
    var page by rememberSaveable {
        mutableStateOf(
            when {
                SettingsDeepLink.addons -> SettingsPage.ADDONS
                SettingsDeepLink.recordings -> SettingsPage.RECORDINGS
                else -> SettingsPage.ROOT
            },
        ).also {
            SettingsDeepLink.addons = false
            SettingsDeepLink.recordings = false
        }
    }
    // Settings opens on the chooser (Cartel's pages or the TV's own); a deep link goes straight to its page.
    var cartelOpen by rememberSaveable { mutableStateOf(page != SettingsPage.ROOT) }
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
    var pinPrompt by remember { mutableStateOf<String?>(null) }   // null | "enter" | "set"
    val doorArmed = AppPreferences.settingsPinOn && AppPreferences.settingsPinIsSet()
    val doorOpen = doorArmed && PinLatch.isOpen("settings")

    /* BACK law, Shield-exact: dialog → page → root. Later handlers win. */
    BackHandler(enabled = page != SettingsPage.ROOT) { page = parentOf(page) }
    // From the top of Cartel's pages, Back returns to the chooser rather than leaving Settings.
    BackHandler(enabled = cartelOpen && page == SettingsPage.ROOT) { cartelOpen = false }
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
                if (AppPreferences.settingsPinVerify(pin)) { PinLatch.open("settings"); true } else false
            },
            onCancel = { pinPrompt = null; com.carteltv.tv.nav.Nav.pop() },
        )
        return
    }

    Box(Modifier.fillMaxSize()) {
        if (cartelOpen) {
            SettingsColumn(page, rootSel, openedRow, rootFocusers, pageFocus, cfg,
                onRootSelect = { i -> rootSel = i },
                onOpen = { p -> openedRow = rootSel; page = p },
                onTrakt = { showTrakt = true },
                onDebrid = { showDebrid = true },
            )
        } else {
            SettingsHub(onCartel = { cartelOpen = true })
        }
    }

    val cfgCtx = LocalContext.current
    val resources = LocalResources.current
    cfg.code?.let { code ->
        SettingsCodeDialog(heading = stringResource(R.string.settings_configuration_code), initial = code, readOnly = true, primary = stringResource(R.string.settings_copy)) {
            cfg.code = null
            if (it.isBlank()) return@SettingsCodeDialog
            val cm = cfgCtx.getSystemService(android.content.ClipboardManager::class.java)
            runCatching { cm?.setPrimaryClip(android.content.ClipData.newPlainText("cartel", code)) }
            cfg.status = resources.getString(R.string.settings_copied_to_the_clipboard)
        }
    }
    if (cfg.import) {
        SettingsCodeDialog(heading = stringResource(R.string.settings_import_configuration_code), initial = "", readOnly = false, primary = stringResource(R.string.settings_apply)) { pasted ->
            cfg.import = false
            if (pasted.isNotBlank()) {
                runCatching {
                    val snap = com.carteltv.tv.data.setup.SetupCodec.decode(pasted)
                    cfg.snapshot = com.carteltv.tv.data.setup.SetupCodec.apply(snap)
                    cfg.canUndo = true
                    cfg.status = resources.getString(R.string.settings_imported_you_can_revert_to_the)
                }.onFailure { cfg.status = resources.getString(R.string.settings_the_code_is_not_valid, it.message ?: resources.getString(R.string.settings_it_is_malformed)) }
            }
        }
    }

    DisposableEffect(Unit) {
        com.carteltv.tv.ui.settings.PinRequests.requestSet = { pinPrompt = "set" }
        onDispose { com.carteltv.tv.ui.settings.PinRequests.requestSet = null }
    }
    if (pinPrompt == "set") {
        PinGate(
            title = stringResource(R.string.settings_choose_a_new_pin),
            onOk = { pin ->
                if (pin.length in 1..8) {
                    AppPreferences.settingsPinSet(pin)
                    AppPreferences.settingsPinOn = true
                    PinLatch.open("settings")
                    pinPrompt = null
                    true
                } else false
            },
            onCancel = { pinPrompt = null },
        )
    }

    com.carteltv.tv.ui.settings.ProfilePinSetGate()

    if (showDebrid) {
        BackHandler(enabled = true) { showDebrid = false }
        Box(
            Modifier.fillMaxSize().background(ThemeSemantics.scrimModal).dismissScrim { showDebrid = false },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                // Dialog chrome: the surface3 sheet, so the downloads' panel-toned cards at rest still read as cards on it.
                Modifier.trapFocus().fillMaxWidth(0.92f).fillMaxHeight(0.9f).clip(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                    .background(ThemeSemantics.surfaceModal)
                    .glassLight()
                    .border(1.dp, ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.cornerLg)),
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
                Modifier.trapFocus().fillMaxWidth(0.85f).clip(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                    .background(ThemeSemantics.surfaceModal)
                    .glassLight()
                    .border(1.dp, ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.cornerLg)),
            ) { TraktPairPanel(onDone = { showTrakt = false }) }
        }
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
    Row(Modifier.fillMaxSize()) {
    if (page == SettingsPage.ROOT) {
        SettingsRoot(rootSel, rootFocusers, onRootSelect, onOpen)
    } else
    // Pages are flowing forms (sections, captions, rows in one item), so they stay a single wide column.
    LazyColumn(
        state = scroll,
        modifier = Modifier.fillMaxHeight().weight(1f).widthIn(max = 860.dp).focusGroup(),
        contentPadding = com.carteltv.tv.ui.nav.PagePadding,
    ) {
        when (page) {
            SettingsPage.ROOT -> Unit
            SettingsPage.PLAYBACK -> playbackPage(this, pageFocus)
            SettingsPage.PROVIDER -> providerPage(this, pageFocus)
            SettingsPage.LAUNCHER -> launcherPage(this, pageFocus)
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
    var capturePending by mutableStateOf<com.carteltv.tv.data.remap.KeyRemap.Flavor?>(null)
    /** action id awaiting a key capture */
    var actionForCapture by mutableStateOf<String?>(null)

    fun onCaptured(ctx: android.content.Context, flavor: com.carteltv.tv.data.remap.KeyRemap.Flavor, code: Int) {
        val act = actionForCapture
        capturePending = null
        actionForCapture = null
        if (act != null && code !in com.carteltv.tv.data.remap.KeyRemap.RESERVED) {
            AppPreferences.addRemapBinding(
                com.carteltv.tv.data.remap.KeyRemap.Bind(flavor, code, act),
            )
            com.carteltv.tv.data.remap.KeyRemapService.notifyPrefsChanged(ctx)
        }
    }
}

/**
 * The chooser Settings opens on, Shield-shaped: Cartel's own pages and the TV's own settings app are peers, so
 * neither has to hide inside the other.
 */
@Composable
private fun SettingsHub(onCartel: () -> Unit) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val cards = remember { List(2) { FocusRequester() } }
    var note by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { suspendRunCatching { cards[0].awaitFocus() } }
    Column(
        Modifier.fillMaxSize().padding(
            start = ThemeSpec.Space.margin,
            end = ThemeSpec.Safe.horizontal,
            top = ThemeSpec.Space.lg,
        ),
    ) {
        // The bar already names the section, so the chooser asks its question instead of repeating the title.
        Text(
            stringResource(R.string.settings_what_do_you_want_to_change),
            fontSize = ThemeSpec.Type.titleL, fontFamily = ThemeSpec.Font.display,
            fontWeight = FontWeight.Bold, color = ThemeSemantics.textEmphatic, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        Row(
            Modifier.fillMaxWidth().padding(top = ThemeSpec.Space.xl),
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.gutter),
        ) {
            HubCard(
                eyebrow = "Cartel",
                title = stringResource(R.string.settings_carteltv_settings),
                desc = stringResource(R.string.settings_provider_playback_appearance_sports_add_ons),
                icon = com.carteltv.tv.R.drawable.ph_gear_six,
                focus = cards[0],
                modifier = Modifier.weight(1f),
                onClick = onCartel,
            )
            HubCard(
                eyebrow = stringResource(R.string.settings_this_tv),
                title = stringResource(R.string.settings_device_settings),
                desc = stringResource(R.string.settings_display_and_sound_network_accounts_and, android.os.Build.MODEL),
                icon = com.carteltv.tv.R.drawable.ph_monitor_play,
                focus = cards[1],
                modifier = Modifier.weight(1f),
                onClick = {
                    note = ""
                    if (!openDeviceSettings(ctx)) note = resources.getString(R.string.settings_this_tv_does_not_expose_a)
                },
            )
        }
        if (note.isNotBlank()) {
            Text(
                note, fontSize = ThemeSpec.Type.label, color = ThemeSemantics.textSecondary,
                modifier = Modifier.padding(start = ThemeSpec.Space.md, top = ThemeSpec.Space.md),
            )
        }
    }
}

/** One door of the chooser: an icon plate, the title and a summary of what is behind it. */
@Composable
private fun HubCard(
    eyebrow: String,
    title: String,
    desc: String,
    icon: Int,
    focus: FocusRequester,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var here by remember { mutableStateOf(false) }
    Column(
        modifier.height(228.dp).cardSurface(here)
            .focusRequester(focus)
            .onFocusChanged { here = it.isFocused }
            .clickableTv(showHand = false) { onClick() }
            .padding(ThemeSpec.Space.xl),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(ThemeSpec.Card.corner)).background(
                    if (here) ThemeSemantics.textEmphatic.copy(alpha = 0.16f) else ThemeSemantics.accent.copy(alpha = 0.18f),
                ),
                contentAlignment = Alignment.Center,
            ) { PhosphorIcon(icon, if (here) ThemeSemantics.textEmphatic else ThemeSemantics.accent, 28.dp) }
            Spacer(Modifier.width(ThemeSpec.Space.lg))
            Text(
                eyebrow.uppercase(), fontSize = ThemeSpec.Type.label, fontWeight = FontWeight.Bold,
                color = ThemeSemantics.accent, letterSpacing = ThemeSpec.Type.trackCaps, maxLines = 1,
            )
        }
        Spacer(Modifier.height(ThemeSpec.Space.lg))
        Text(
            title, fontSize = ThemeSpec.Type.title, fontFamily = ThemeSpec.Font.display,
            fontWeight = FontWeight.Bold, color = ThemeSemantics.textEmphatic, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        Text(
            desc, fontSize = ThemeSpec.Type.meta, color = glassRowDim(here),
            lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.meta, 1.4f),
            modifier = Modifier.padding(top = ThemeSpec.Space.xs),
            maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.settings_open), fontSize = ThemeSpec.Type.label, fontWeight = FontWeight.Bold,
                color = ThemeSemantics.textEmphatic, letterSpacing = ThemeSpec.Type.trackCaps,
            )
            Chevron(glassRowDim(here))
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
        } catch (_: android.content.ActivityNotFoundException) {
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
    // Global index of each group's first row, so a rail header and its pane rows share one numbering.
    val starts = groups.scan(0) { n, g -> n + g.rows.size }.dropLast(1)
    val groupSel = starts.indexOfLast { it <= sel }.coerceAtLeast(0)
    val railFocus = remember { List(groups.size) { FocusRequester() } }
    val paneScroll = rememberLazyListState()
    LaunchedEffect(groupSel) { paneScroll.scrollToItem(0) }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.width(300.dp).fillMaxHeight().focusGroup(),
            contentPadding =
                PaddingValues(
                    start = ThemeSpec.Space.margin,
                    end = ThemeSpec.Space.cozy,
                    top = ThemeSpec.Space.md,
                    bottom = ThemeSpec.Space.margin,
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
            modifier = Modifier.weight(1f).fillMaxHeight().widthIn(max = 860.dp).focusGroup(),
            contentPadding = com.carteltv.tv.ui.nav.PagePadding,
        ) {
            item(key = "pane_head_$groupSel") { Section(stringResource(groups[groupSel].label)) }
            items(groups[groupSel].rows.size, key = { "pane_${starts[groupSel] + it}" }) { j ->
                val i = starts[groupSel] + j
                val r = groups[groupSel].rows[j]
                CatRow(
                    r.ico,
                    androidx.compose.ui.res.stringResource(r.title),
                    stringResource(r.detail),
                    // Geometry would pick whichever header sits level with the row, and switch groups on the way out.
                    modifier = Modifier.focusRequester(rowFocusers[i]).focusProperties { left = railFocus[groupSel] },
                    status = r.status?.let { stringResource(it) }.orEmpty(),
                    onFocusGained = { onSelect(i) },
                ) { onOpen(r.page) }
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
        Modifier.fillMaxWidth().height(56.dp)
            .glassRow(here)
            .focusRequester(focus)
            .onFocusChanged {
                here = it.isFocused
                if (it.isFocused) onFocused()
            }
            .onKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown &&
                    (ev.key == Key.DirectionRight || ev.key == Key.DirectionCenter || ev.key == Key.Enter)
                ) {
                    enterPane()
                    true
                } else {
                    false
                }
            }
            .clickableTv(showHand = false) { enterPane() }
            .padding(horizontal = ThemeSpec.Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon, tint = if (lit) ThemeSemantics.textEmphatic else ThemeSemantics.textSecondary, size = 20.dp)
        Spacer(Modifier.width(ThemeSpec.Space.md))
        Text(
            label, fontSize = ThemeSpec.Type.cell,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (lit) ThemeSemantics.textEmphatic else ThemeSemantics.textSecondary,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Box(Modifier.width(3.dp).height(24.dp).clip(CircleShape).background(ThemeSemantics.accent))
        }
    }
}

/** One settings category: its row in the pane and the copy the row shows while it has focus. */
private class RootEntry(val ico: SettingsIcon, @param:androidx.annotation.StringRes val title: Int, @param:androidx.annotation.StringRes val status: Int?, @param:androidx.annotation.StringRes val detail: Int, val page: SettingsPage)

/** A rail header and the categories it holds. The rail and the pane both read this, so they cannot drift apart. */
private class RootGroup(@param:androidx.annotation.StringRes val label: Int, val icon: SettingsIcon, val rows: List<RootEntry>)

/** The categories in rail order. */
private fun rootGroups(): List<RootGroup> {
    val connected = AppPreferences.credentials != null
    return listOf(
        RootGroup(
            R.string.settings_account,
            SettingsIcon.PEOPLE,
            listOf(
                RootEntry(SettingsIcon.PROVIDER, com.carteltv.tv.R.string.set_provider, if (connected) R.string.settings_connected else R.string.settings_not_connected,
                    R.string.settings_your_server_address_username_and_password, SettingsPage.PROVIDER),
                RootEntry(SettingsIcon.NETWORK, com.carteltv.tv.R.string.set_linked_accounts, null,
                    R.string.settings_trakt_simkl_stremio_cloud_your_tmdb, SettingsPage.ACCOUNTS),
                RootEntry(SettingsIcon.PEOPLE, com.carteltv.tv.R.string.set_profiles, null,
                    R.string.settings_who_is_watching_which_profile_opens, SettingsPage.PROFILES),
            ),
        ),
        RootGroup(
            R.string.settings_watching,
            SettingsIcon.PLAYBACK,
            listOf(
                RootEntry(SettingsIcon.PLAYBACK, com.carteltv.tv.R.string.set_playback, null,
                    R.string.settings_display_and_audio_languages_up_next, SettingsPage.PLAYBACK),
                RootEntry(SettingsIcon.SPORTS, com.carteltv.tv.R.string.set_sports, null,
                    R.string.settings_display_privacy_auto_play_time_zone, SettingsPage.SPORTS),
                RootEntry(SettingsIcon.TUBE, com.carteltv.tv.R.string.set_youtube, null,
                    R.string.settings_direct_feed_playback_segment_bypass_and, SettingsPage.YOUTUBE),
                RootEntry(SettingsIcon.REC, com.carteltv.tv.R.string.set_recordings, null,
                    R.string.settings_saved_and_scheduled_recordings_and_how, SettingsPage.RECORDINGS),
                RootEntry(SettingsIcon.ADDON, com.carteltv.tv.R.string.set_addons, null,
                    R.string.settings_add_and_manage_your_add_ons, SettingsPage.ADDONS),
            ),
        ),
        RootGroup(
            R.string.settings_appearance,
            SettingsIcon.GRID,
            listOf(
                RootEntry(SettingsIcon.GRID, com.carteltv.tv.R.string.set_theme, null,
                    R.string.settings_color_themes_glass_transparency_security_app, SettingsPage.LAUNCHER),
                RootEntry(SettingsIcon.MOON, com.carteltv.tv.R.string.set_standby, null,
                    R.string.settings_what_the_tv_shows_while_it, SettingsPage.SCREENSAVER),
            ),
        ),
        RootGroup(
            R.string.settings_system,
            SettingsIcon.TOOLS,
            listOf(
                RootEntry(SettingsIcon.MIC, com.carteltv.tv.R.string.set_assistant, null,
                    R.string.settings_open_cartel_with_the_remote_mic, SettingsPage.ASSISTANT),
                RootEntry(SettingsIcon.TOOLS, com.carteltv.tv.R.string.set_advanced, null,
                    R.string.settings_buffering_display_audio_controls_dns_blockin, SettingsPage.ADVANCED),
                RootEntry(SettingsIcon.INFO, com.carteltv.tv.R.string.set_about, null,
                    R.string.settings_system_information_and_updates, SettingsPage.ABOUT),
            ),
        ),
    )
}

@Composable
internal fun SettingsCodeDialog(
    heading: String,
    initial: String,
    readOnly: Boolean,
    primary: String,
    onClear: (() -> Unit)? = null,
    onDone: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    val primaryFocus = remember { FocusRequester() }
    // The export box takes no input, but if focus lands on it, it should answer like any field.
    var codeFocused by remember { mutableStateOf(false) }
    val fieldShape = RoundedCornerShape(ThemeSpec.Card.corner)
    LaunchedEffect(Unit) { suspendRunCatching { primaryFocus.awaitFocus() } }
    BackHandler(enabled = true) { onDone("") }
    Box(
        Modifier.fillMaxSize().trapFocus().background(ThemeSemantics.scrimModal)
            .dismissScrim { onDone("") },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 760.dp).clip(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                .background(ThemeSemantics.surfaceModal)
                .glassLight()
                .border(1.dp, ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.cornerLg))
                .padding(ThemeSpec.Space.lg),
        ) {
            Text(heading, fontSize = ThemeSpec.Type.meta, color = ThemeSemantics.accent, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Spacer(Modifier.height(ThemeSpec.Space.cozy))
            // Multi-line and, when exporting, read-only: not a TvTextField, but the same surface steps (surface2 to surface4 on focus).
            BasicTextField(
                value = text,
                onValueChange = { if (!readOnly) text = it },
                readOnly = readOnly,
                textStyle = TextStyle(
                    fontSize = ThemeSpec.Type.meta, color = ThemeSemantics.textEmphatic,
                    fontFamily = ThemeSpec.Font.body,
                ),
                cursorBrush = SolidColor(ThemeSemantics.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 150.dp)
                    .then(if (!readOnly) Modifier.focusRequester(primaryFocus) else Modifier)
                    .onFocusChanged { codeFocused = it.isFocused }
                    .clip(fieldShape)
                    .background(if (codeFocused) ThemeSemantics.surfaceFocus else ThemeSemantics.surfaceRaised)
                    .focusRing(codeFocused, fieldShape, idle = ThemeSemantics.hairline)
                    .glassLight()
                    .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy),
            )
            Spacer(Modifier.height(ThemeSpec.Space.md))
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
                ActionButton(
                    primary,
                    filled = true,
                    modifier = if (readOnly) Modifier.focusRequester(primaryFocus) else Modifier,
                ) { onDone(text) }
                ActionButton(stringResource(R.string.settings_close_2), filled = false) { onDone("") }
                if (onClear != null) ActionButton(stringResource(R.string.settings_clear), filled = false) { onClear() }
            }
            if (readOnly) {
                Spacer(Modifier.height(ThemeSpec.Space.sm))
                Text(stringResource(R.string.settings_credentials_are_excluded_and_remain_local),
                    fontSize = ThemeSpec.Type.label, color = ThemeSemantics.textSecondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}
