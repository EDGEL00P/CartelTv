package com.carteltv.tv.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.companion.PhoneCompanionServer
import com.carteltv.tv.companion.SigninRelay
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.network.isHttpUrl
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.setup.LibraryBackup
import com.carteltv.tv.data.setup.SetupCodec
import com.carteltv.tv.data.simkl.SimklClient
import com.carteltv.tv.data.stremio.StremioAccount
import com.carteltv.tv.data.sync.PeerSync
import com.carteltv.tv.data.trakt.TraktAuth
import com.carteltv.tv.data.xtream.EpgIdExport
import com.carteltv.tv.data.xtream.EpgIndexDatabase
import com.carteltv.tv.data.xtream.EpgPresets
import com.carteltv.tv.data.xtream.EpgSync
import com.carteltv.tv.data.xtream.PlaylistExport
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.engine.stability.DeviceBudget
import com.carteltv.tv.engine.stability.DiagnosticsReport
import com.carteltv.tv.engine.stability.HomeAuthority
import com.carteltv.tv.engine.stability.NotificationMirror
import com.carteltv.tv.system.SleepTimerState
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.TvTextField
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.theme.*
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun accountsPage(
    scope: LazyListScope,
    focus: FocusRequester,
    onTrakt: () -> Unit,
    onDebrid: () -> Unit,
) {
    scope.item {
        var tmdbOpen by remember { mutableStateOf(false) }
        var tmdbTick by remember { mutableIntStateOf(0) }
        val hasTmdb = remember(tmdbTick) { AppPreferences.debrid.tmdbKey.isNotBlank() }
        // Save closes the editor and Clear takes itself away, each under focus, so focus moves before the button goes.
        val tmdbRow = remember { FocusRequester() }
        val tmdbField = remember { FocusRequester() }
        Section(stringResource(R.string.set_linked_accounts))
        ValueRow(
            title = "Trakt",
            desc =
                when {
                    TraktAuth.client == null -> stringResource(R.string.settings_device_authorization_and_history_sync)
                    TraktAuth.needsReconnect -> stringResource(R.string.settings_reconnect_needed)
                    else -> signedIn(TraktAuth.userName)
                },
            value =
                if (TraktAuth.client !=
                    null
                ) {
                    stringResource(R.string.settings_manage)
                } else {
                    stringResource(R.string.settings_link)
                },
            focus = focus,
        ) { onTrakt() }
        ValueRow(
            title = stringResource(R.string.settings_tmdb_key),
            desc = stringResource(R.string.settings_themoviedb_org_provides_metadata_and_indexin),
            value = if (hasTmdb) stringResource(R.string.settings_edit_2) else stringResource(R.string.settings_add),
            focus = tmdbRow,
        ) { tmdbOpen = !tmdbOpen }
        if (tmdbOpen) {
            val key = rememberTextFieldState(AppPreferences.debrid.tmdbKey)
            Section(stringResource(R.string.settings_tmdb_api_key))
            TvTextField(
                state = key,
                modifier =
                    Modifier
                        .padding(start = RowInset, bottom = ThemeSpec.Space.sm)
                        .widthIn(max = 420.dp),
                requester = tmdbField,
                label = stringResource(R.string.settings_tmdb_api_key),
                phoneLabel = stringResource(R.string.settings_tmdb_api_key),
            )
            Row(
                Modifier.padding(start = RowInset, bottom = ThemeSpec.Space.sm),
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy),
            ) {
                ActionButton(stringResource(R.string.common_save), filled = key.text.isNotBlank()) {
                    tmdbRow.tryFocus()
                    AppPreferences.debrid.tmdbKey = key.text.toString()
                    tmdbTick++
                    tmdbOpen = false
                }
                if (hasTmdb) {
                    ActionButton(stringResource(R.string.settings_clear), filled = false) {
                        tmdbField.tryFocus()
                        AppPreferences.debrid.tmdbKey = ""
                        key.clearText()
                        tmdbTick++
                    }
                }
            }
        }
        // Linked when either service holds a key: Torbox alone is a linked account too.
        val debridLinked = AppPreferences.debrid.debridToken.isNotBlank() || AppPreferences.debrid.torboxToken.isNotBlank()
        ValueRow(
            title = "Debrid",
            desc =
                if (debridLinked) {
                    stringResource(
                        R.string.settings_linked,
                    )
                } else {
                    stringResource(R.string.settings_resolves_sources_and_stores_downloads)
                },
            value = if (debridLinked) stringResource(R.string.settings_manage) else stringResource(R.string.settings_link),
            focus = null,
        ) { onDebrid() }

        val accScope = rememberCoroutineScope()
        val epgCtx = LocalContext.current
        val resources = LocalResources.current
        var epgTick by remember { mutableIntStateOf(0) }
        var epgBusy by remember { mutableStateOf(false) }
        Section(stringResource(R.string.settings_tv_guide_epg))
        val epgStatus =
            remember(epgTick, epgBusy) {
                val ok = AppPreferences.epg.epgSyncOkMs
                when {
                    epgBusy -> {
                        resources.getString(R.string.settings_updating)
                    }

                    ok == 0L -> {
                        resources.getString(R.string.settings_not_downloaded_yet)
                    }

                    else -> {
                        val mins = ((System.currentTimeMillis() - ok) / 60_000L).coerceAtLeast(0)
                        resources.getString(R.string.settings_updated) +
                            if (mins <
                                60
                            ) {
                                resources.getString(R.string.settings_min_ago, mins)
                            } else {
                                resources.getString(
                                    R.string.settings_h_ago,
                                    mins / 60,
                                )
                            }
                    }
                }
            }
        ValueRow(
            title = stringResource(R.string.settings_update_guide_now),
            desc = epgStatus,
            value = if (epgBusy) "…" else stringResource(R.string.settings_update),
            focus = null,
        ) {
            val client = ProviderSession.current
            if (epgBusy) return@ValueRow
            if (client == null) {
                TransientStatus.show(resources.getString(NEED_PROVIDER))
                return@ValueRow
            }
            epgBusy = true
            accScope.launch {
                val ok =
                    suspendRunCatching { EpgSync.refreshIfDue(epgCtx, client, force = true) }
                        .getOrDefault(false)
                epgBusy = false
                epgTick++
                TransientStatus.show(
                    if (ok) {
                        resources.getString(
                            R.string.settings_guide_updated,
                        )
                    } else {
                        resources.getString(R.string.settings_the_guide_could_not_be_updated)
                    },
                )
            }
        }
        val customUrl = remember(epgTick) { AppPreferences.epg.customXmltvUrl }
        ValueRow(
            title = stringResource(R.string.settings_custom_guide_url),
            desc =
                customUrl.ifBlank {
                    stringResource(R.string.settings_using_your_providers_guide)
                },
            value = if (customUrl.isNotBlank()) stringResource(R.string.settings_edit_2) else stringResource(R.string.settings_add),
            focus = null,
        ) {
            TvDialogs.input(
                resources.getString(R.string.settings_custom_xmltv_url),
                initial = customUrl,
                hint = "https://…/guide.xml",
                extraLabel = resources.getString(R.string.settings_use_providers_guide),
                onExtra = {
                    AppPreferences.epg.customXmltvUrl = ""
                    AppPreferences.epg.epgSyncOkMs = 0L
                    epgTick++
                },
            ) { value ->
                val v = value.trim()
                val valid = v.isEmpty() || v.isHttpUrl()
                if (valid) {
                    AppPreferences.epg.customXmltvUrl = v
                    AppPreferences.epg.epgSyncOkMs = 0L
                    epgTick++
                } else {
                    TransientStatus.show(resources.getString(NEED_HTTP_URL))
                }
            }
        }
        ValueRow(
            title = stringResource(SUGGESTED_GUIDES),
            desc = stringResource(R.string.settings_free_guides_by_country_from_epg),
            value = stringResource(R.string.settings_pick),
            focus = null,
        ) {
            val presets = EpgPresets.all
            TvDialogs.menu(resources.getString(SUGGESTED_GUIDES), presets.map { it.label }) { i ->
                AppPreferences.epg.customXmltvUrl = presets[i].url
                AppPreferences.epg.epgSyncOkMs = 0L
                epgTick++
            }
        }
        val extraUrls = remember(epgTick) { AppPreferences.epg.extraGuideUrls }
        Caption(stringResource(R.string.settings_extra_guides_supply_channel_listings_that))
        extraUrls.forEachIndexed { i, u ->
            ValueRow(
                title = "${i + 1}. ${guideLabel(u)}",
                desc = u,
                value = stringResource(R.string.settings_manage),
                focus = null,
            ) { showGuideMenu(epgCtx, accScope, u) { epgTick++ } }
        }
        ValueRow(
            title = stringResource(R.string.settings_add_guide),
            desc = stringResource(R.string.settings_of_extra_guides, extraUrls.size, EpgSync.MAX_SOURCES - 1),
            value = stringResource(R.string.settings_add),
            focus = null,
        ) { showAddGuide(epgCtx, accScope) { epgTick++ } }
        val idExport =
            rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("text/plain"),
            ) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                accScope.launch {
                    val msg =
                        withContext(Dispatchers.IO) {
                            suspendRunCatching {
                                val ids = EpgIndexDatabase.get(epgCtx).providerEpgIds()
                                if (ids.isEmpty()) {
                                    resources.getString(R.string.settings_no_channel_ids_yet_open_live)
                                } else {
                                    val text = EpgIdExport.format(ids)
                                    (
                                        epgCtx.contentResolver.openOutputStream(uri, "wt")
                                            ?: throw IllegalStateException("Could not open output stream")
                                    ).use { it.write(text.toByteArray(Charsets.UTF_8)) }
                                    resources.getString(R.string.settings_saved_channel_ids, EpgIdExport.count(ids))
                                }
                            }.getOrElse { resources.getString(R.string.settings_export_failed) }
                        }
                    TransientStatus.show(msg)
                }
            }
        ValueRow(
            title = stringResource(R.string.settings_export_channel_ids),
            desc = stringResource(R.string.settings_your_channels_guide_ids_in_a),
            value = stringResource(R.string.settings_export),
            focus = null,
        ) {
            suspendRunCatching { idExport.launch("provider_epg_ids.txt") }
                .onFailure { TransientStatus.show(resources.getString(R.string.settings_no_file_picker_available_on_this)) }
        }
        Caption(stringResource(R.string.settings_a_custom_url_replaces_your_providers))
        Section("Simkl")
        var simklTick by remember { mutableIntStateOf(0) }
        var simklMsg by remember { mutableStateOf("") }
        var simklPin by remember { mutableStateOf<SimklClient.PinCode?>(null) }
        val simklConnected = remember(simklTick) { SimklClient.isConnected }
        val simklHasId = remember(simklTick) { SimklClient.isConfigured }
        var simklIdEdit by remember { mutableStateOf(false) }
        ValueRow(
            title = "Simkl",
            desc =
                when {
                    simklConnected -> signedIn(SimklClient.userName)
                    simklHasId -> stringResource(R.string.settings_device_pairing_syncs_continue_watching_and)
                    else -> stringResource(R.string.settings_enter_your_simkl_client_id_or)
                },
            value =
                if (simklConnected) {
                    stringResource(R.string.settings_disconnect)
                } else if (simklHasId) {
                    stringResource(R.string.settings_link)
                } else {
                    stringResource(R.string.settings_client_id)
                },
            focus = null,
        ) {
            when {
                simklConnected -> {
                    SimklClient.signOut()
                    simklTick++
                    simklMsg = resources.getString(R.string.settings_signed_out_of_simkl)
                    simklPin = null
                }

                !simklHasId -> {
                    simklIdEdit = !simklIdEdit
                }

                else -> {
                    accScope.launch(Dispatchers.IO) {
                        suspendRunCatching {
                            val pin = SimklClient.startPairing()
                            simklPin = pin
                            SigninRelay.awaiting("Simkl", pin.userCode, pin.qrUrl, System.currentTimeMillis() + pin.expiresInSec * 1000L)
                            val outcome = SimklClient.pollPairing(pin)
                            if (outcome == SimklClient.PairResult.LINKED) SigninRelay.linked("Simkl") else SigninRelay.failed("Simkl")
                            simklMsg =
                                resources.getString(
                                    when (outcome) {
                                        SimklClient.PairResult.LINKED -> R.string.settings_simkl_connected
                                        SimklClient.PairResult.EXPIRED -> R.string.settings_the_code_expired_try_again
                                        SimklClient.PairResult.INVALID_CLIENT -> R.string.settings_simkl_invalid_client
                                    },
                                )
                            simklPin = null
                            simklTick++
                        }.onFailure {
                            if (it is CancellationException) throw it
                            SigninRelay.failed("Simkl")
                            simklMsg = resources.getString(R.string.settings_simkl_could_not_be_connected)
                            simklPin = null
                        }
                    }
                }
            }
        }
        if (simklHasId && !simklConnected) {
            ValueRow(
                title = stringResource(R.string.settings_simkl_client_id),
                desc = stringResource(R.string.settings_edit_or_remove_the_saved_client),
                value = stringResource(R.string.settings_edit_2),
                focus = null,
            ) { simklIdEdit = !simklIdEdit }
        }
        if (simklIdEdit) {
            var cid by remember { mutableStateOf(AppPreferences.simkl.simklClientId) }
            CompactField(
                value = cid,
                placeholder = stringResource(R.string.settings_simkl_client_id),
                modifier = Modifier.padding(start = RowInset, bottom = ThemeSpec.Space.sm).widthIn(max = 420.dp),
                label = stringResource(R.string.settings_simkl_client_id),
            ) { cid = it }
            Row(
                Modifier.padding(start = RowInset, bottom = ThemeSpec.Space.sm),
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy),
            ) {
                ActionButton(stringResource(R.string.common_save), filled = cid.isNotBlank()) {
                    AppPreferences.simkl.simklClientId = cid
                    simklTick++
                    simklIdEdit = false
                }
                if (simklHasId) {
                    ActionButton(stringResource(R.string.settings_clear), filled = false) {
                        AppPreferences.simkl.simklClientId = ""
                        cid = ""
                        simklTick++
                        simklIdEdit = false
                    }
                }
            }
        }
        simklPin?.let { pin ->
            DeviceCodeCard(
                provider = "Simkl",
                state = DeviceCodeState.Awaiting(pin.userCode, pin.qrUrl, System.currentTimeMillis() + pin.expiresInSec * 1000L),
                modifier = Modifier.padding(start = RowInset, top = ThemeSpec.Space.sm),
            )
        }
        if (simklMsg.isNotBlank() && simklPin == null) Result(simklMsg)

        Section(stringResource(R.string.settings_stremio_cloud))
        var stremioTick by remember { mutableIntStateOf(0) }
        var stremioMsg by remember { mutableStateOf("") }
        var stremioSession by remember { mutableStateOf<StremioAccount.LinkSession?>(null) }
        val stremioConnected = remember(stremioTick) { StremioAccount.isConnected }
        ValueRow(
            title = stringResource(R.string.settings_stremio_account),
            desc = if (stremioConnected) signedIn(StremioAccount.email) else stringResource(R.string.settings_link_with_a_code_from_your),
            value = if (stremioConnected) stringResource(R.string.settings_sync_add_ons) else stringResource(R.string.settings_link),
            focus = null,
        ) {
            if (stremioConnected) {
                accScope.launch(Dispatchers.IO) {
                    val res = StremioAccount.syncAddonsToPreferences()
                    stremioMsg =
                        res.fold(
                            onSuccess = { n -> resources.getString(R.string.settings_synced_new_stremio_add_on_s, n) },
                            onFailure = { resources.getString(R.string.settings_sync_failed) },
                        )
                }
            } else {
                accScope.launch(Dispatchers.IO) {
                    suspendRunCatching {
                        val sess = StremioAccount.startLink()
                        stremioSession = sess
                        // Stremio's link page does not state an expiry; the code lives about ten minutes.
                        SigninRelay.awaiting("Stremio", sess.code, sess.verifyUrl, System.currentTimeMillis() + 10 * 60_000L)
                        val ok = StremioAccount.pollLink(sess)
                        if (ok) SigninRelay.linked("Stremio") else SigninRelay.failed("Stremio")
                        stremioMsg =
                            if (ok) {
                                // Import cloud addons right away so On Demand rows populate without a second tap.
                                val synced = StremioAccount.syncAddonsToPreferences()
                                synced.fold(
                                    onSuccess = { n -> resources.getString(R.string.settings_stremio_linked_imported_add_on_s, n) },
                                    onFailure = { resources.getString(R.string.settings_stremio_linked_but_add_ons_could) },
                                )
                            } else {
                                resources.getString(R.string.settings_the_code_expired_try_again)
                            }
                        stremioSession = null
                        stremioTick++
                    }.onFailure {
                        if (it is CancellationException) throw it
                        SigninRelay.failed("Stremio")
                        stremioMsg = resources.getString(R.string.settings_stremio_could_not_be_linked)
                        stremioSession = null
                    }
                }
            }
        }
        stremioSession?.let { sess ->
            DeviceCodeCard(
                provider = "Stremio",
                state = DeviceCodeState.Awaiting(sess.code, sess.verifyUrl),
                modifier = Modifier.padding(start = RowInset, top = ThemeSpec.Space.sm),
            )
        }
        if (stremioConnected) {
            ValueRow(
                title = stringResource(R.string.settings_unlink_stremio),
                desc = stringResource(R.string.settings_removes_the_saved_stremio_sign_in),
                value = stringResource(R.string.settings_disconnect),
                focus = null,
            ) {
                StremioAccount.signOut()
                stremioTick++
                stremioMsg = resources.getString(R.string.settings_signed_out_of_stremio)
            }
        }
        if (stremioMsg.isNotBlank()) Result(stremioMsg)
    }
}

internal fun deviceCarePage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        val ctx = LocalContext.current
        val resources = LocalResources.current
        var assessing by remember { mutableStateOf(false) }
        var notes by remember { mutableStateOf(AppPreferences.authority.assessmentNotes) }
        val scope2 = rememberCoroutineScope()
        val assessed = notes.isNotBlank()
        ValueRow(
            title =
                if (assessed) {
                    stringResource(
                        R.string.settings_device_check_complete,
                    )
                } else {
                    stringResource(R.string.settings_device_check)
                },
            desc = notes.ifBlank { stringResource(R.string.settings_memory_video_audio_storage) },
            value =
                if (assessing) {
                    stringResource(R.string.settings_running)
                } else if (assessed) {
                    stringResource(R.string.settings_run_again)
                } else {
                    stringResource(R.string.settings_run)
                },
            focus = focus,
        ) {
            if (assessing) return@ValueRow
            assessing = true
            scope2.launch {
                val v =
                    withContext(Dispatchers.IO) {
                        DeviceBudget.probe(ctx)
                    }
                AppPreferences.authority.assessmentNotes = v.summaryAndNotes
                AppPreferences.playback.bufferPreset = v.recommendedPreset
                notes = v.summaryAndNotes
                assessing = false
            }
        }
        if (notes.isNotBlank()) Result(notes)

        val hasPerm = remember { HomeAuthority.canWriteSecure(ctx) }
        val homeState = remember { HomeAuthority.homeSummary(ctx) }
        var resultLine by remember { mutableStateOf<String?>(null) }
        ValueRow(
            title =
                if (hasPerm) {
                    stringResource(
                        R.string.settings_system_permission_granted,
                    )
                } else {
                    stringResource(R.string.settings_system_permission)
                },
            desc = homeState + if (hasPerm) "" else stringResource(R.string.settings_grant_write_secure_settings_via_adb),
            value = if (hasPerm) stringResource(R.string.settings_apply) else stringResource(R.string.settings_info),
            focus = null,
        ) {
            if (!hasPerm) {
                resultLine = "adb shell pm grant com.carteltv.tv android.permission.WRITE_SECURE_SETTINGS"
            } else {
                resultLine = HomeAuthority.registerScreensaver(ctx)
                if (!HomeAuthority.listenerGranted(ctx)) {
                    resultLine += " · " + HomeAuthority.grantRevivalSelf(ctx)
                }
            }
        }
        resultLine?.let { Result(it) }

        val installed = remember { suspendRunCatching { ctx.packageManager.getPackageInfo("com.shielddoctor.tv", 0) }.isSuccess }
        ValueRow(
            title = "Shield Doctor",
            desc =
                if (installed) {
                    stringResource(R.string.settings_storage_background_processes)
                } else {
                    stringResource(R.string.settings_not_installed)
                },
            value = if (installed) stringResource(R.string.settings_open) else stringResource(R.string.settings_unavailable),
            focus = null,
        ) {
            if (installed) {
                suspendRunCatching {
                    ctx.startActivity(
                        Intent()
                            .setClassName("com.shielddoctor.tv", "com.shielddoctor.tv.MainActivity")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        }

        Section(stringResource(R.string.settings_timers))
        var timerLine by remember { mutableStateOf<String?>(null) }
        var sleepDefault by remember { mutableIntStateOf(AppPreferences.general.sleepMinutes) }
        Caption(stringResource(R.string.settings_standby_timer_shows_the_idle_display))
        listOf(15, 30, 45, 60, 90).forEach { m ->
            ValueRow(
                title = stringResource(R.string.settings_standby_min, m),
                desc = stringResource(R.string.settings_shows_the_standby_clock_when_the),
                value =
                    if (sleepDefault ==
                        m
                    ) {
                        stringResource(R.string.settings_default)
                    } else {
                        stringResource(R.string.settings_start)
                    },
                focus = null,
            ) {
                AppPreferences.general.sleepMinutes = m
                sleepDefault = m
                SleepTimerState.armSleep(m)
                timerLine = resources.getString(R.string.settings_standby_timer_set_for) +
                    SimpleDateFormat("HH:mm", Locale.US)
                        .format(Date(SleepTimerState.sleepAtMs))
            }
        }
        Caption(stringResource(R.string.settings_auto_pause_pauses_playback_when_the))
        listOf(30, 60, 120).forEach { m ->
            ValueRow(
                title = stringResource(R.string.settings_auto_pause_min, m),
                desc = stringResource(R.string.settings_applies_to_the_next_video_you),
                value = stringResource(R.string.settings_start),
                focus = null,
            ) {
                SleepTimerState.armMediaStop(m)
                timerLine = resources.getString(R.string.settings_auto_pause_timer_set_for_min, m)
            }
        }
        ValueRow(
            title = stringResource(R.string.settings_clear_auto_pause),
            desc = stringResource(R.string.settings_removes_the_auto_pause_timer),
            value = stringResource(R.string.settings_clear),
            focus = null,
        ) {
            SleepTimerState.clearMedia()
            timerLine = resources.getString(R.string.settings_cleared)
        }
        timerLine?.let { Result(it) }

        Section(stringResource(R.string.settings_notices))
        var noticePopups by remember { mutableStateOf(AppPreferences.general.noticePopups) }
        ValueRow(
            title =
                if (NotificationMirror.connected) {
                    stringResource(R.string.settings_listener_active_queued, NotificationMirror.items.size)
                } else {
                    stringResource(R.string.settings_listener_inactive)
                },
            desc =
                if (NotificationMirror.connected) {
                    stringResource(R.string.settings_the_latest_notices_are_listed_below)
                } else {
                    "adb: cmd notification allow_listener com.carteltv.tv/.guard.NotificationListenerGuard"
                },
            value = if (noticePopups) stringResource(R.string.settings_on) else stringResource(R.string.settings_off_2),
            focus = null,
        ) {
            noticePopups = !noticePopups
            AppPreferences.general.noticePopups = noticePopups
        }
        var gameAlerts by remember { mutableStateOf(AppPreferences.general.gameAlerts) }
        ValueRow(
            title = stringResource(R.string.settings_game_alerts),
            desc = stringResource(R.string.settings_game_alerts_desc),
            value = if (gameAlerts) stringResource(R.string.settings_on) else stringResource(R.string.settings_off_2),
            focus = null,
        ) {
            gameAlerts = !gameAlerts
            AppPreferences.general.gameAlerts = gameAlerts
        }
        var weatherAlerts by remember { mutableStateOf(AppPreferences.general.weatherAlerts) }
        ValueRow(
            title = stringResource(R.string.settings_weather_alerts),
            desc = stringResource(R.string.settings_weather_alerts_desc),
            value = if (weatherAlerts) stringResource(R.string.settings_on) else stringResource(R.string.settings_off_2),
            focus = null,
        ) {
            weatherAlerts = !weatherAlerts
            AppPreferences.general.weatherAlerts = weatherAlerts
        }
        NotificationMirror.items.take(4).forEach { n ->
            ValueRow(
                title = n.title.ifBlank { n.pkg },
                desc = n.text.take(90).ifBlank { " " },
                value = stringResource(R.string.settings_clear),
                focus = null,
            ) { suspendRunCatching { NotificationMirror.items.removeAll { it.key == n.key } } }
        }

        Section(stringResource(R.string.settings_diagnostic_bundle))
        var diagText by remember { mutableStateOf("") }
        ValueRow(
            title = stringResource(R.string.settings_privacy_safe_report),
            desc = stringResource(R.string.settings_removes_tokens_ip_and_mac_addresses),
            value = stringResource(R.string.settings_generate),
            focus = null,
        ) {
            scope2.launch {
                val txt =
                    withContext(Dispatchers.IO) {
                        val snap = DiagnosticsReport.build(ctx)
                        DiagnosticsReport.format(snap)
                    }
                diagText = txt
                val cm = ctx.getSystemService(ClipboardManager::class.java)
                suspendRunCatching { cm?.setPrimaryClip(ClipData.newPlainText("carteltv_diag", txt)) }
            }
        }
        if (diagText.isNotBlank()) Result(diagText.take(420))
        var exportText by remember { mutableStateOf("") }
        val noProvider = stringResource(R.string.settings_no_active_provider)
        val exportFailed = stringResource(R.string.settings_playlist_export_failed)
        ValueRow(
            title = stringResource(R.string.settings_export_channel_playlist),
            desc = stringResource(R.string.settings_writes_every_live_channel_with_the_stream),
            value = stringResource(R.string.settings_generate),
            focus = null,
        ) {
            val client = ProviderSession.current
            if (client == null) {
                exportText = noProvider
            } else {
                scope2.launch {
                    val written =
                        withContext(Dispatchers.IO) {
                            suspendRunCatching { PlaylistExport.write(ctx.cacheDir, client) }
                        }
                    exportText =
                        written.fold(
                            onSuccess = { "${it.name} · ${it.length() / 1024} KB" },
                            onFailure = { exportFailed },
                        )
                }
            }
        }
        if (exportText.isNotBlank()) Result(exportText)
    }
}

internal fun screensaverPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        val ctx = LocalContext.current
        ValueRow(
            title = stringResource(R.string.settings_carteltv_standby_clock),
            desc = stringResource(R.string.settings_open_the_system_screen_saver_settings),
            value = stringResource(R.string.settings_open),
            focus = focus,
        ) {
            suspendRunCatching {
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

internal fun configPage(
    scope: LazyListScope,
    focus: FocusRequester,
    cfg: ConfigState,
) {
    scope.item {
        ValueRow(
            title = stringResource(R.string.settings_export_configuration),
            desc = stringResource(R.string.settings_creates_a_portable_code_passwords_and),
            value = stringResource(R.string.settings_export),
            focus = focus,
        ) {
            cfg.code =
                SetupCodec.encode(SetupCodec.capture())
            cfg.status = ""
        }
        ValueRow(
            title = stringResource(R.string.settings_import_configuration),
            desc = stringResource(R.string.settings_applies_immediately_you_can_revert_to),
            value = stringResource(R.string.settings_import),
            focus = null,
        ) { cfg.import = true }
        val resources = LocalResources.current
        if (cfg.canUndo) {
            ValueRow(
                title = stringResource(R.string.settings_revert_import),
                desc = stringResource(R.string.settings_restore_the_previous_configuration),
                value = stringResource(R.string.settings_revert),
                focus = null,
            ) {
                suspendRunCatching {
                    val snap = cfg.snapshot ?: return@ValueRow
                    SetupCodec.apply(SetupCodec.decode(snap))
                    cfg.canUndo = false
                    cfg.status = resources.getString(R.string.settings_the_previous_configuration_has_been_restored)
                }
            }
        }
        val libCtx = LocalContext.current
        val backupScope = rememberCoroutineScope()
        val libExport =
            rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/json"),
            ) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                backupScope.launch {
                    cfg.status = resources.getString(R.string.settings_saving_library)
                    val result =
                        withContext(Dispatchers.IO) {
                            suspendRunCatching {
                                val text =
                                    LibraryBackup.encode(AppPreferences.library.favIds(), AppPreferences.watchHistory.recents())
                                (
                                    libCtx.contentResolver.openOutputStream(uri, "wt")
                                        ?: throw IllegalStateException("Could not open output stream")
                                ).use { it.write(text.toByteArray(Charsets.UTF_8)) }
                                resources.getString(R.string.settings_library_saved)
                            }.getOrElse { resources.getString(R.string.settings_export_failed) }
                        }
                    cfg.status = result
                }
            }
        val libImport =
            rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                backupScope.launch {
                    cfg.status = resources.getString(R.string.settings_restoring_library)
                    val result =
                        withContext(Dispatchers.IO) {
                            suspendRunCatching {
                                val text =
                                    (
                                        libCtx.contentResolver.openInputStream(uri)
                                            ?: throw IllegalStateException("Could not open input stream")
                                    ).use { it.readBytes().toString(Charsets.UTF_8) }
                                val (favs, recents) =
                                    LibraryBackup.restore(LibraryBackup.decode(text))
                                resources.getString(R.string.settings_library_restored_added_favourites_and_contin, favs, recents)
                            }.getOrElse { resources.getString(R.string.settings_import_failed) }
                        }
                    cfg.status = result
                }
            }
        ValueRow(
            title = stringResource(R.string.settings_export_library),
            desc = stringResource(R.string.settings_save_favourites_and_continue_watching_to),
            value = stringResource(R.string.settings_export),
            focus = null,
        ) {
            suspendRunCatching { libExport.launch("carteltv-library.json") }
                .onFailure { cfg.status = resources.getString(R.string.settings_no_file_picker_available_on_this) }
        }
        ValueRow(
            title = stringResource(R.string.settings_import_library),
            desc = stringResource(R.string.settings_adds_the_contents_of_a_saved),
            value = stringResource(R.string.settings_import),
            focus = null,
        ) {
            suspendRunCatching { libImport.launch(arrayOf("application/json", "text/plain", "*/*")) }
                .onFailure { cfg.status = resources.getString(R.string.settings_no_file_picker_available_on_this) }
        }
        cfg.status.takeIf { it.isNotBlank() }?.let { Result(it) }

        val cfgCtx2 = LocalContext.current
        Section(stringResource(R.string.settings_phone_companion))
        var companionOn by remember { mutableStateOf(PhoneCompanionServer.running) }
        var companionUrl by remember { mutableStateOf(PhoneCompanionServer.activeUrl().orEmpty()) }
        DisposableEffect(Unit) {
            onDispose { PhoneCompanionServer.stop() }
        }
        ToggleRow(
            title = stringResource(R.string.settings_control_from_phone),
            desc =
                if (companionOn && companionUrl.isNotBlank()) {
                    companionUrl
                } else {
                    stringResource(R.string.settings_starts_a_token_protected_web_page)
                },
            value = companionOn,
            focus = null,
        ) {
            if (companionOn) {
                PhoneCompanionServer.stop()
                companionOn = false
                companionUrl = ""
            } else {
                val p = PhoneCompanionServer.start(cfgCtx2)
                companionOn = p != null
                companionUrl = PhoneCompanionServer.activeUrl()
                    ?: if (p !=
                        null
                    ) {
                        resources.getString(R.string.settings_listening_on_port_no_ipv4, p)
                    } else {
                        resources.getString(R.string.settings_no_free_port)
                    }
            }
        }
        if (companionOn && companionUrl.isNotBlank()) {
            Result(stringResource(R.string.settings_on_your_phone_open, companionUrl))
            Spacer(Modifier.height(ThemeSpec.Space.cozy))
            QrCard(text = companionUrl, cellSize = 5.dp)
        }

        Section(stringResource(R.string.settings_sync_between_tvs))
        var peerMain by remember { mutableStateOf(AppPreferences.peerSync.peerSyncRole == "main") }
        var pairCodeShown by remember { mutableStateOf(PeerSync.pairCode) }
        ToggleRow(
            title = stringResource(R.string.settings_use_as_the_main_tv),
            desc = stringResource(R.string.settings_syncs_selected_settings_with_other_tvs),
            value = peerMain,
            focus = null,
        ) {
            peerMain = !peerMain
            if (peerMain) {
                AppPreferences.peerSync.peerSyncRole = "main"
                PeerSync.startMainServer(cfgCtx2)
            } else {
                AppPreferences.peerSync.peerSyncRole = "off"
                PeerSync.stopMainServer()
                pairCodeShown = ""
            }
        }
        if (peerMain) {
            ValueRow(
                title = stringResource(R.string.settings_show_pairing_code),
                desc =
                    if (pairCodeShown.isNotBlank()) {
                        stringResource(R.string.settings_code_port, pairCodeShown, PeerSync.activePort)
                    } else {
                        stringResource(R.string.settings_creates_a_four_digit_code_that)
                    },
                value = stringResource(R.string.settings_show_code),
                focus = null,
            ) {
                pairCodeShown = PeerSync.openPairing()
            }
            if (pairCodeShown.isNotBlank()) Result(stringResource(R.string.settings_pairing_code_valid_for_5_minutes, pairCodeShown))
        }
    }
}

/** A linked account's line: the name it is signed in as, or just that it is linked when the service gave none. */
@Composable
private fun signedIn(name: String?): String =
    if (name.isNullOrBlank()) stringResource(R.string.settings_linked) else stringResource(R.string.settings_signed_in_as, name)
