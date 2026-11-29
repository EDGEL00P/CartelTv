package com.carteltv.tv.ui.settings

import androidx.compose.ui.res.stringResource
import com.carteltv.tv.R
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.core.suspendRunCatching

import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.ThemeSemantics
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.tv.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.network.isHttpUrl
import com.carteltv.tv.engine.stability.NotificationMirror
import com.carteltv.tv.data.trakt.TraktAuth
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.system.SleepTimerState
import com.carteltv.tv.ui.theme.*
import androidx.compose.ui.input.key.key
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.carteltv.tv.ui.catalog.ActionButton
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.TvTextField
internal fun accountsPage(scope: LazyListScope, focus: FocusRequester, onTrakt: () -> Unit, onDebrid: () -> Unit) {
    scope.item {
        var tmdbOpen by remember { mutableStateOf(false) }
        var tmdbTick by remember { mutableIntStateOf(0) }
        val hasTmdb = remember(tmdbTick) { AppPreferences.tmdbKey.isNotBlank() }
        Section(stringResource(R.string.set_linked_accounts))
        ValueRow(
            title = if (TraktAuth.client != null) stringResource(R.string.settings_trakt, if (TraktAuth.needsReconnect) stringResource(R.string.settings_reconnect_needed) else TraktAuth.userName ?: stringResource(R.string.settings_linked)) else "Trakt",
            desc = stringResource(R.string.settings_device_authorization_and_history_sync),
            value = if (TraktAuth.client != null) stringResource(R.string.settings_manage) else stringResource(R.string.settings_link), focus = focus,
        ) { onTrakt() }
        ValueRow(
            title = if (hasTmdb) stringResource(R.string.settings_tmdb_configured) else stringResource(R.string.settings_tmdb_key),
            desc = stringResource(R.string.settings_themoviedb_org_provides_metadata_and_indexin),
            value = if (hasTmdb) stringResource(R.string.settings_edit_2) else stringResource(R.string.settings_add), focus = null,
        ) { tmdbOpen = !tmdbOpen }
        if (tmdbOpen) {
            var key by remember { mutableStateOf(TextFieldValue(AppPreferences.tmdbKey, TextRange(AppPreferences.tmdbKey.length))) }
            Section(stringResource(R.string.settings_tmdb_api_key))
            TvTextField(
                value = key,
                onValueChange = { key = it },
                modifier = Modifier
                    .padding(start = RowInset, bottom = ThemeSpec.Space.sm)
                    .widthIn(max = 420.dp),
            )
            Row(Modifier.padding(start = RowInset, bottom = ThemeSpec.Space.sm), horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
                ActionButton(stringResource(R.string.common_save), filled = key.text.isNotBlank()) { AppPreferences.tmdbKey = key.text; tmdbTick++; tmdbOpen = false }
                if (hasTmdb) {
                    ActionButton(stringResource(R.string.settings_clear), filled = false) { AppPreferences.tmdbKey = ""; key = TextFieldValue(""); tmdbTick++ }
                }
            }
        }
        ValueRow(
            title = if (AppPreferences.debridToken.isNotBlank()) stringResource(R.string.settings_debrid_linked) else "Debrid",
            desc = stringResource(R.string.settings_resolves_sources_and_stores_downloads),
            value = if (AppPreferences.debridToken.isNotBlank()) stringResource(R.string.settings_manage) else stringResource(R.string.settings_link), focus = null,
        ) { onDebrid() }

        val accScope = rememberCoroutineScope()
        val epgCtx = androidx.compose.ui.platform.LocalContext.current
        val resources = androidx.compose.ui.platform.LocalResources.current
        var epgTick by remember { mutableIntStateOf(0) }
        var epgBusy by remember { mutableStateOf(false) }
        Section(stringResource(R.string.settings_tv_guide_epg))
        val epgStatus = remember(epgTick, epgBusy) {
            val ok = AppPreferences.epgSyncOkMs
            when {
                epgBusy -> resources.getString(R.string.settings_updating)
                ok == 0L -> resources.getString(R.string.settings_not_downloaded_yet)
                else -> {
                    val mins = ((System.currentTimeMillis() - ok) / 60_000L).coerceAtLeast(0)
                    resources.getString(R.string.settings_updated) + if (mins < 60) resources.getString(R.string.settings_min_ago, mins) else resources.getString(R.string.settings_h_ago, mins / 60)
                }
            }
        }
        ValueRow(
            title = stringResource(R.string.settings_update_guide_now), desc = epgStatus,
            value = if (epgBusy) "…" else stringResource(R.string.settings_update), focus = null,
        ) {
            val client = ProviderSession.current
            if (epgBusy) return@ValueRow
            if (client == null) {
                TransientStatus.show(resources.getString(NEED_PROVIDER))
                return@ValueRow
            }
            epgBusy = true
            accScope.launch {
                val ok = suspendRunCatching { com.carteltv.tv.data.xtream.EpgSync.refreshIfDue(epgCtx, client, force = true) }
                    .getOrDefault(false)
                epgBusy = false
                epgTick++
                TransientStatus.show(if (ok) resources.getString(R.string.settings_guide_updated) else resources.getString(R.string.settings_the_guide_could_not_be_updated))
            }
        }
        val customUrl = remember(epgTick) { AppPreferences.customXmltvUrl }
        ValueRow(
            title = stringResource(R.string.settings_custom_guide_url), desc = customUrl.ifBlank { stringResource(R.string.settings_using_your_providers_guide) },
            value = if (customUrl.isNotBlank()) stringResource(R.string.settings_edit_2) else stringResource(R.string.settings_add), focus = null,
        ) {
            TvDialogs.input(
                resources.getString(R.string.settings_custom_xmltv_url), initial = customUrl, hint = "https://…/guide.xml",
                extraLabel = resources.getString(R.string.settings_use_providers_guide),
                onExtra = { AppPreferences.customXmltvUrl = ""; AppPreferences.epgSyncOkMs = 0L; epgTick++ },
            ) { value ->
                val v = value.trim()
                val valid = v.isEmpty() || v.isHttpUrl()
                if (valid) { AppPreferences.customXmltvUrl = v; AppPreferences.epgSyncOkMs = 0L; epgTick++ }
                else TransientStatus.show(resources.getString(NEED_HTTP_URL))
            }
        }
        ValueRow(
            title = stringResource(SUGGESTED_GUIDES), desc = stringResource(R.string.settings_free_guides_by_country_from_epg),
            value = stringResource(R.string.settings_pick), focus = null,
        ) {
            val presets = com.carteltv.tv.data.xtream.EpgPresets.all
            TvDialogs.menu(resources.getString(SUGGESTED_GUIDES), presets.map { it.label }) { i ->
                AppPreferences.customXmltvUrl = presets[i].url; AppPreferences.epgSyncOkMs = 0L; epgTick++
            }
        }
        val extraUrls = remember(epgTick) { AppPreferences.extraGuideUrls }
        Caption(stringResource(R.string.settings_extra_guides_supply_channel_listings_that))
        extraUrls.forEachIndexed { i, u ->
            ValueRow(
                title = "${i + 1}. ${guideLabel(u)}", desc = u,
                value = stringResource(R.string.settings_manage), focus = null,
            ) { showGuideMenu(epgCtx, accScope, u) { epgTick++ } }
        }
        ValueRow(
            title = stringResource(R.string.settings_add_guide),
            desc = stringResource(R.string.settings_of_extra_guides, extraUrls.size, com.carteltv.tv.data.xtream.EpgSync.MAX_SOURCES - 1),
            value = stringResource(R.string.settings_add), focus = null,
        ) { showAddGuide(epgCtx, accScope) { epgTick++ } }
        val idExport = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain"),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            accScope.launch {
                val msg = withContext(Dispatchers.IO) {
                    runCatching {
                        val ids = com.carteltv.tv.data.xtream.EpgIndexDatabase.get(epgCtx).providerEpgIds()
                        if (ids.isEmpty()) resources.getString(R.string.settings_no_channel_ids_yet_open_live)
                        else {
                            val text = com.carteltv.tv.data.xtream.EpgIdExport.format(ids)
                            (epgCtx.contentResolver.openOutputStream(uri, "wt")
                                ?: throw IllegalStateException("Could not open output stream"))
                                .use { it.write(text.toByteArray(Charsets.UTF_8)) }
                            resources.getString(R.string.settings_saved_channel_ids, com.carteltv.tv.data.xtream.EpgIdExport.count(ids))
                        }
                    }.getOrElse { resources.getString(R.string.settings_export_failed, it.message) }
                }
                TransientStatus.show(msg)
            }
        }
        ValueRow(
            title = stringResource(R.string.settings_export_channel_ids), desc = stringResource(R.string.settings_your_channels_guide_ids_in_a),
            value = stringResource(R.string.settings_export), focus = null,
        ) {
            runCatching { idExport.launch("provider_epg_ids.txt") }
                .onFailure { TransientStatus.show(resources.getString(R.string.settings_no_file_picker_available_on_this)) }
        }
        Caption(stringResource(R.string.settings_a_custom_url_replaces_your_providers))
        Section("Simkl")
        var simklTick by remember { mutableIntStateOf(0) }
        var simklMsg by remember { mutableStateOf("") }
        var simklPin by remember { mutableStateOf<com.carteltv.tv.data.simkl.SimklClient.PinCode?>(null) }
        val simklConnected = remember(simklTick) { com.carteltv.tv.data.simkl.SimklClient.isConnected }
        val simklHasId = remember(simklTick) { com.carteltv.tv.data.simkl.SimklClient.isConfigured }
        var simklIdEdit by remember { mutableStateOf(false) }
        ValueRow(
            title = if (simklConnected) stringResource(R.string.settings_simkl, com.carteltv.tv.data.simkl.SimklClient.userName.ifBlank { stringResource(R.string.settings_linked) }) else "Simkl",
            desc = if (simklHasId) stringResource(R.string.settings_device_pairing_syncs_continue_watching_and)
                   else stringResource(R.string.settings_enter_your_simkl_client_id_or),
            value = if (simklConnected) stringResource(R.string.settings_disconnect) else if (simklHasId) stringResource(R.string.settings_link) else stringResource(R.string.settings_client_id),
            focus = null,
        ) {
            when {
                simklConnected -> {
                    com.carteltv.tv.data.simkl.SimklClient.signOut()
                    simklTick++; simklMsg = resources.getString(R.string.settings_signed_out_of_simkl)
                    simklPin = null
                }
                !simklHasId -> simklIdEdit = !simklIdEdit
                else -> accScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val pin = com.carteltv.tv.data.simkl.SimklClient.startPairing()
                        simklPin = pin
                        val ok = com.carteltv.tv.data.simkl.SimklClient.pollPairing(pin)
                        simklMsg = if (ok) resources.getString(R.string.settings_simkl_connected) else com.carteltv.tv.data.simkl.SimklClient.lastError
                        simklPin = null
                        simklTick++
                    }.onFailure {
                        simklMsg = it.message ?: resources.getString(R.string.settings_simkl_could_not_be_connected)
                        simklPin = null
                    }
                }
            }
        }
        if (simklHasId && !simklConnected) {
            ValueRow(
                title = stringResource(R.string.settings_simkl_client_id), desc = stringResource(R.string.settings_edit_or_remove_the_saved_client),
                value = stringResource(R.string.settings_edit_2), focus = null,
            ) { simklIdEdit = !simklIdEdit }
        }
        if (simklIdEdit) {
            var cid by remember { mutableStateOf(AppPreferences.simklClientId) }
            CompactField(
                value = cid,
                placeholder = stringResource(R.string.settings_simkl_client_id),
                modifier = Modifier.padding(start = RowInset, bottom = ThemeSpec.Space.sm).widthIn(max = 420.dp),
            ) { cid = it }
            Row(Modifier.padding(start = RowInset, bottom = ThemeSpec.Space.sm), horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
                ActionButton(stringResource(R.string.common_save), filled = cid.isNotBlank()) {
                    AppPreferences.simklClientId = cid; simklTick++; simklIdEdit = false
                }
                if (simklHasId) {
                    ActionButton(stringResource(R.string.settings_clear), filled = false) {
                        AppPreferences.simklClientId = ""; cid = ""; simklTick++; simklIdEdit = false
                    }
                }
            }
        }
        simklPin?.let { pin ->
            Column(
                Modifier.padding(start = RowInset, top = ThemeSpec.Space.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                QrCode(text = pin.qrUrl, cellSize = 6.dp)
                Spacer(Modifier.height(ThemeSpec.Space.sm))
                Text(
                    pin.userCode,
                    fontSize = ThemeSpec.Type.titleL,
                    fontWeight = FontWeight.Black,
                    color = ThemeSemantics.accentBright,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(ThemeSpec.Space.xs))
                Text(stringResource(R.string.settings_go_to, pin.verifyUrl), fontSize = ThemeSpec.Type.meta, color = ThemeSemantics.textSecondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        if (simklMsg.isNotBlank() && simklPin == null) Result(simklMsg)

        Section(stringResource(R.string.settings_stremio_cloud))
        var stremioTick by remember { mutableIntStateOf(0) }
        var stremioMsg by remember { mutableStateOf("") }
        var stremioSession by remember { mutableStateOf<com.carteltv.tv.data.stremio.StremioAccount.LinkSession?>(null) }
        val stremioConnected = remember(stremioTick) { com.carteltv.tv.data.stremio.StremioAccount.isConnected }
        ValueRow(
            title = if (stremioConnected) stringResource(R.string.settings_stremio, com.carteltv.tv.data.stremio.StremioAccount.email.ifBlank { stringResource(R.string.settings_linked) }) else stringResource(R.string.settings_stremio_account),
            desc = stringResource(R.string.settings_link_with_a_code_from_your),
            value = if (stremioConnected) stringResource(R.string.settings_sync_add_ons) else stringResource(R.string.settings_link),
            focus = null,
        ) {
            if (stremioConnected) {
                accScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val res = com.carteltv.tv.data.stremio.StremioAccount.syncAddonsToPreferences()
                    stremioMsg = res.fold(
                        onSuccess = { n -> resources.getString(R.string.settings_synced_new_stremio_add_on_s, n) },
                        onFailure = { e -> resources.getString(R.string.settings_sync_failed, e.message) },
                    )
                }
            } else {
                accScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val sess = com.carteltv.tv.data.stremio.StremioAccount.startLink()
                        stremioSession = sess
                        val ok = com.carteltv.tv.data.stremio.StremioAccount.pollLink(sess)
                        stremioMsg = if (ok) {
                            // Import cloud addons right away so On Demand rows populate without a second tap.
                            val synced = com.carteltv.tv.data.stremio.StremioAccount.syncAddonsToPreferences()
                            synced.fold(
                                onSuccess = { n -> resources.getString(R.string.settings_stremio_linked_imported_add_on_s, n) },
                                onFailure = { e -> resources.getString(R.string.settings_stremio_linked_but_add_ons_could, e.message) },
                            )
                        } else com.carteltv.tv.data.stremio.StremioAccount.lastError
                        stremioSession = null
                        stremioTick++
                    }.onFailure {
                        if (it is kotlinx.coroutines.CancellationException) throw it
                        stremioMsg = it.message ?: resources.getString(R.string.settings_stremio_could_not_be_linked)
                        stremioSession = null
                    }
                }
            }
        }
        stremioSession?.let { sess ->
            Column(
                Modifier.padding(start = RowInset, top = ThemeSpec.Space.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                QrCode(text = sess.verifyUrl, cellSize = 6.dp)
                Spacer(Modifier.height(ThemeSpec.Space.sm))
                Text(
                    sess.code,
                    fontSize = ThemeSpec.Type.titleL,
                    fontWeight = FontWeight.Black,
                    color = ThemeSemantics.accentBright,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(ThemeSpec.Space.xs))
                Text(stringResource(R.string.settings_go_to, sess.verifyUrl), fontSize = ThemeSpec.Type.meta, color = ThemeSemantics.textSecondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        if (stremioConnected) {
            ValueRow(
                title = stringResource(R.string.settings_unlink_stremio), desc = stringResource(R.string.settings_removes_the_saved_stremio_sign_in),
                value = stringResource(R.string.settings_disconnect), focus = null,
            ) {
                com.carteltv.tv.data.stremio.StremioAccount.signOut()
                stremioTick++; stremioMsg = resources.getString(R.string.settings_signed_out_of_stremio)
            }
        }
        if (stremioMsg.isNotBlank()) Result(stremioMsg)
    }
}

internal fun deviceCarePage(scope: LazyListScope, focus: FocusRequester) {
    scope.item {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val resources = androidx.compose.ui.platform.LocalResources.current
        var assessing by remember { mutableStateOf(false) }
        var notes by remember { mutableStateOf(AppPreferences.assessmentNotes) }
        val scope2 = rememberCoroutineScope()
        val assessed = notes.isNotBlank()
        ValueRow(
            title = if (assessed) stringResource(R.string.settings_device_check_complete) else stringResource(R.string.settings_device_check),
            desc = notes.ifBlank { stringResource(R.string.settings_memory_video_audio_storage) },
            value = if (assessing) stringResource(R.string.settings_running) else if (assessed) stringResource(R.string.settings_run_again) else stringResource(R.string.settings_run), focus = focus,
        ) {
            if (assessing) return@ValueRow
            assessing = true
            scope2.launch {
                val v = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.carteltv.tv.engine.stability.DeviceBudget.probe(ctx)
                }
                AppPreferences.assessmentNotes = v.summaryAndNotes
                AppPreferences.bufferPreset = v.recommendedPreset
                notes = v.summaryAndNotes
                assessing = false
            }
        }
        if (notes.isNotBlank()) Result(notes)

        val hasPerm = remember { com.carteltv.tv.engine.stability.HomeAuthority.canWriteSecure(ctx) }
        val homeState = remember { com.carteltv.tv.engine.stability.HomeAuthority.homeSummary(ctx) }
        var resultLine by remember { mutableStateOf<String?>(null) }
        ValueRow(
            title = if (hasPerm) stringResource(R.string.settings_system_permission_granted) else stringResource(R.string.settings_system_permission),
            desc = homeState + if (hasPerm) "" else stringResource(R.string.settings_grant_write_secure_settings_via_adb),
            value = if (hasPerm) stringResource(R.string.settings_apply) else stringResource(R.string.settings_info), focus = null,
        ) {
            if (!hasPerm) {
                resultLine = "adb shell pm grant com.carteltv.tv android.permission.WRITE_SECURE_SETTINGS"
            } else {
                resultLine = com.carteltv.tv.engine.stability.HomeAuthority.registerScreensaver(ctx)
                if (!com.carteltv.tv.engine.stability.HomeAuthority.listenerGranted(ctx)) {
                    resultLine += " · " + com.carteltv.tv.engine.stability.HomeAuthority.grantRevivalSelf(ctx)
                }
            }
        }
        resultLine?.let { Result(it) }

        val installed = remember { runCatching { ctx.packageManager.getPackageInfo("com.shielddoctor.tv", 0) }.isSuccess }
        ValueRow(
            title = "Shield Doctor",
            desc = if (installed) stringResource(R.string.settings_storage_background_processes)
                   else stringResource(R.string.settings_not_installed),
            value = if (installed) stringResource(R.string.settings_open) else stringResource(R.string.settings_unavailable), focus = null,
        ) {
            if (installed) runCatching {
                ctx.startActivity(
                    Intent().setClassName("com.shielddoctor.tv", "com.shielddoctor.tv.MainActivity")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }

        Section(stringResource(R.string.settings_timers))
        var timerLine by remember { mutableStateOf<String?>(null) }
        var sleepDefault by remember { mutableIntStateOf(AppPreferences.sleepMinutes) }
        Caption(stringResource(R.string.settings_standby_timer_shows_the_idle_display))
        listOf(15, 30, 45, 60, 90).forEach { m ->
            ValueRow(
                title = stringResource(R.string.settings_standby_min, m),
                desc = stringResource(R.string.settings_shows_the_standby_clock_when_the),
                value = if (sleepDefault == m) stringResource(R.string.settings_default) else stringResource(R.string.settings_start), focus = null,
            ) {
                AppPreferences.sleepMinutes = m
                sleepDefault = m
                SleepTimerState.armSleep(m)
                timerLine = resources.getString(R.string.settings_standby_timer_set_for) + java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
                    .format(java.util.Date(SleepTimerState.sleepAtMs))
            }
        }
        Caption(stringResource(R.string.settings_auto_pause_pauses_playback_when_the))
        listOf(30, 60, 120).forEach { m ->
            ValueRow(
                title = stringResource(R.string.settings_auto_pause_min, m),
                desc = stringResource(R.string.settings_applies_to_the_next_video_you),
                value = stringResource(R.string.settings_start), focus = null,
            ) {
                SleepTimerState.armMediaStop(m)
                timerLine = resources.getString(R.string.settings_auto_pause_timer_set_for_min, m)
            }
        }
        ValueRow(
            title = stringResource(R.string.settings_clear_auto_pause), desc = stringResource(R.string.settings_removes_the_auto_pause_timer),
            value = stringResource(R.string.settings_clear), focus = null,
        ) { SleepTimerState.clearMedia(); timerLine = resources.getString(R.string.settings_cleared) }
        timerLine?.let { Result(it) }

        Section(stringResource(R.string.settings_notices))
        var noticePopups by remember { mutableStateOf(AppPreferences.noticePopups) }
        ValueRow(
            title = if (NotificationMirror.connected) stringResource(R.string.settings_listener_active_queued, NotificationMirror.items.size)
                    else stringResource(R.string.settings_listener_inactive),
            desc = if (NotificationMirror.connected) stringResource(R.string.settings_the_latest_notices_are_listed_below)
                   else "adb: cmd notification allow_listener com.carteltv.tv/.guard.NotificationListenerGuard",
            value = if (noticePopups) stringResource(R.string.settings_on) else stringResource(R.string.settings_off_2), focus = null,
        ) {
            noticePopups = !noticePopups
            AppPreferences.noticePopups = noticePopups
        }
        NotificationMirror.items.take(4).forEach { n ->
            ValueRow(
                title = n.title.ifBlank { n.pkg },
                desc = n.text.take(90).ifBlank { " " },
                value = stringResource(R.string.settings_clear), focus = null,
            ) { runCatching { NotificationMirror.items.removeAll { it.key == n.key } } }
        }

        Section(stringResource(R.string.settings_diagnostic_bundle))
        var diagText by remember { mutableStateOf("") }
        ValueRow(
            title = stringResource(R.string.settings_privacy_safe_report),
            desc = stringResource(R.string.settings_removes_tokens_ip_and_mac_addresses),
            value = stringResource(R.string.settings_generate), focus = null,
        ) {
            scope2.launch {
                val txt = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val snap = com.carteltv.tv.engine.stability.DiagnosticsReport.build(ctx)
                    com.carteltv.tv.engine.stability.DiagnosticsReport.format(snap)
                }
                diagText = txt
                val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                runCatching { cm?.setPrimaryClip(android.content.ClipData.newPlainText("carteltv_diag", txt)) }
            }
        }
        if (diagText.isNotBlank()) Result(diagText.take(420))
    }
}

internal fun screensaverPage(scope: LazyListScope, focus: FocusRequester) {
    scope.item {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        ValueRow(
            title = stringResource(R.string.settings_carteltv_standby_clock),
            desc = stringResource(R.string.settings_open_the_system_screen_saver_settings),
            value = stringResource(R.string.settings_open), focus = focus,
        ) {
            runCatching {
                ctx.startActivity(Intent(Settings.ACTION_DREAM_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}

internal class ConfigState {
    var code by mutableStateOf<String?>(null)
    var import by mutableStateOf(false)
    var status by mutableStateOf("")
    var canUndo by mutableStateOf(false)
    var snapshot by mutableStateOf<String?>(null)
}

internal fun configPage(scope: LazyListScope, focus: FocusRequester, cfg: ConfigState) {
    scope.item {
        ValueRow(
            title = stringResource(R.string.settings_export_configuration),
            desc = stringResource(R.string.settings_creates_a_portable_code_passwords_and),
            value = stringResource(R.string.settings_export), focus = focus,
        ) {
            cfg.code = com.carteltv.tv.data.setup.SetupCodec.encode(
                com.carteltv.tv.data.setup.SetupCodec.capture())
            cfg.status = ""
        }
        ValueRow(
            title = stringResource(R.string.settings_import_configuration),
            desc = stringResource(R.string.settings_applies_immediately_you_can_revert_to),
            value = stringResource(R.string.settings_import), focus = null,
        ) { cfg.import = true }
        val undoCtx = androidx.compose.ui.platform.LocalContext.current
        val resources = androidx.compose.ui.platform.LocalResources.current
        if (cfg.canUndo) {
            ValueRow(
                title = stringResource(R.string.settings_revert_import),
                desc = stringResource(R.string.settings_restore_the_previous_configuration),
                value = stringResource(R.string.settings_revert), focus = null,
            ) {
                runCatching {
                    val snap = cfg.snapshot ?: return@ValueRow
                    com.carteltv.tv.data.setup.SetupCodec.apply(
                        com.carteltv.tv.data.setup.SetupCodec.decode(snap))
                    cfg.canUndo = false
                    cfg.status = resources.getString(R.string.settings_the_previous_configuration_has_been_restored)
                }
            }
        }
        val libCtx = androidx.compose.ui.platform.LocalContext.current
        val backupScope = rememberCoroutineScope()
        val libExport = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            backupScope.launch {
                cfg.status = resources.getString(R.string.settings_saving_library)
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = com.carteltv.tv.data.setup.LibraryBackup.encode(
                            com.carteltv.tv.data.preferences.AppPreferences.favIds(), com.carteltv.tv.data.preferences.AppPreferences.recents())
                        (libCtx.contentResolver.openOutputStream(uri, "wt")
                            ?: throw IllegalStateException("Could not open output stream"))
                            .use { it.write(text.toByteArray(Charsets.UTF_8)) }
                        resources.getString(R.string.settings_library_saved)
                    }.getOrElse { resources.getString(R.string.settings_export_failed, it.message) }
                }
                cfg.status = result
            }
        }
        val libImport = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            backupScope.launch {
                cfg.status = resources.getString(R.string.settings_restoring_library)
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = (libCtx.contentResolver.openInputStream(uri)
                            ?: throw IllegalStateException("Could not open input stream"))
                            .use { it.readBytes().toString(Charsets.UTF_8) }
                        val (favs, recents) = com.carteltv.tv.data.preferences.AppPreferences.restoreLibrary(
                            com.carteltv.tv.data.setup.LibraryBackup.decode(text))
                        resources.getString(R.string.settings_library_restored_added_favourites_and_contin, favs, recents)
                    }.getOrElse { resources.getString(R.string.settings_import_failed, it.message) }
                }
                cfg.status = result
            }
        }
        ValueRow(
            title = stringResource(R.string.settings_export_library),
            desc = stringResource(R.string.settings_save_favourites_and_continue_watching_to),
            value = stringResource(R.string.settings_export), focus = null,
        ) {
            runCatching { libExport.launch("carteltv-library.json") }
                .onFailure { cfg.status = resources.getString(R.string.settings_no_file_picker_available_on_this) }
        }
        ValueRow(
            title = stringResource(R.string.settings_import_library),
            desc = stringResource(R.string.settings_adds_the_contents_of_a_saved),
            value = stringResource(R.string.settings_import), focus = null,
        ) {
            runCatching { libImport.launch(arrayOf("application/json", "text/plain", "*/*")) }
                .onFailure { cfg.status = resources.getString(R.string.settings_no_file_picker_available_on_this) }
        }
        cfg.status.takeIf { it.isNotBlank() }?.let { Result(it) }

        val cfgCtx2 = androidx.compose.ui.platform.LocalContext.current
        Section(stringResource(R.string.settings_phone_companion))
        var companionOn by remember { mutableStateOf(com.carteltv.tv.companion.PhoneCompanionServer.running) }
        var companionUrl by remember { mutableStateOf(com.carteltv.tv.companion.PhoneCompanionServer.activeUrl(cfgCtx2).orEmpty()) }
        DisposableEffect(Unit) {
            onDispose { com.carteltv.tv.companion.PhoneCompanionServer.stop() }
        }
        ToggleRow(
            title = stringResource(R.string.settings_control_from_phone),
            desc = if (companionOn && companionUrl.isNotBlank()) companionUrl
                   else stringResource(R.string.settings_starts_a_token_protected_web_page),
            value = companionOn, focus = null,
        ) {
            if (companionOn) {
                com.carteltv.tv.companion.PhoneCompanionServer.stop()
                companionOn = false
                companionUrl = ""
            } else {
                val p = com.carteltv.tv.companion.PhoneCompanionServer.start(cfgCtx2)
                companionOn = p != null
                companionUrl = com.carteltv.tv.companion.PhoneCompanionServer.activeUrl(cfgCtx2)
                    ?: if (p != null) resources.getString(R.string.settings_listening_on_port_no_ipv4, p) else resources.getString(R.string.settings_no_free_port)
            }
        }
        if (companionOn && companionUrl.isNotBlank()) {
            Result(stringResource(R.string.settings_on_your_phone_open, companionUrl))
            Spacer(Modifier.height(ThemeSpec.Space.cozy))
            QrCode(text = companionUrl, cellSize = 5.dp)
        }

        Section(stringResource(R.string.settings_sync_between_tvs))
        var peerMain by remember { mutableStateOf(AppPreferences.peerSyncRole == "main") }
        var pairCodeShown by remember { mutableStateOf(com.carteltv.tv.data.sync.PeerSync.pairCode) }
        ToggleRow(
            title = stringResource(R.string.settings_use_as_the_main_tv),
            desc = stringResource(R.string.settings_syncs_selected_settings_with_other_tvs),
            value = peerMain, focus = null,
        ) {
            peerMain = !peerMain
            if (peerMain) {
                AppPreferences.peerSyncRole = "main"
                com.carteltv.tv.data.sync.PeerSync.startMainServer(cfgCtx2)
            } else {
                AppPreferences.peerSyncRole = "off"
                com.carteltv.tv.data.sync.PeerSync.stopMainServer()
                pairCodeShown = ""
            }
        }
        if (peerMain) {
            ValueRow(
                title = stringResource(R.string.settings_show_pairing_code),
                desc = if (pairCodeShown.isNotBlank()) stringResource(R.string.settings_code_port, pairCodeShown, com.carteltv.tv.data.sync.PeerSync.activePort)
                       else stringResource(R.string.settings_creates_a_four_digit_code_that),
                value = stringResource(R.string.settings_show_code), focus = null,
            ) {
                pairCodeShown = com.carteltv.tv.data.sync.PeerSync.openPairing()
            }
            if (pairCodeShown.isNotBlank()) Result(stringResource(R.string.settings_pairing_code_valid_for_5_minutes, pairCodeShown))
        }
    }
}

