package com.carteltv.tv.ui.settings

import android.text.format.DateFormat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.carteltv.tv.BuildConfig
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import com.carteltv.tv.data.espn.SportsTimeZone
import com.carteltv.tv.data.espn.TimeZoneCatalog
import com.carteltv.tv.data.network.PrivateDnsController
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.update.ReleaseUpdater
import com.carteltv.tv.ui.theme.*
import androidx.compose.ui.input.key.key
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.TvDialogs
import java.util.Date
internal fun aboutPage(scope: LazyListScope, focus: FocusRequester) {
    scope.item {
        val ctx = LocalContext.current
        val resources = LocalResources.current
        val ver = BuildConfig.VERSION_NAME
        PlainRow(
            title = stringResource(R.string.settings_carteltv_android_tv),
            desc = stringResource(R.string.settings_version, ver), focus = focus,
        )

        Section(stringResource(R.string.settings_updates))
        var upState by remember { mutableStateOf(ReleaseUpdater.status) }
        var upVer by remember { mutableStateOf(ReleaseUpdater.latest?.versionName.orEmpty()) }
        val upScope = rememberCoroutineScope()
        ValueRow(
            title = stringResource(R.string.settings_check_for_updates),
            desc = upState.ifBlank { stringResource(R.string.settings_current_version, ver) },
            value = if (ReleaseUpdater.downloading) "…" else stringResource(R.string.settings_check),
            focus = null,
        ) {
            ReleaseUpdater.status = resources.getString(R.string.settings_checking)
            upState = resources.getString(R.string.settings_checking)
            upScope.launch(Dispatchers.IO) {
                val r = ReleaseUpdater.check()
                if (r != null) {
                    upVer = r.versionName
                    upState = resources.getString(R.string.settings_update_available, r.versionName)
                } else {
                    upState = ReleaseUpdater.status
                }
            }
        }
        if (upVer.isNotBlank()) {
            ValueRow(
                title = stringResource(R.string.settings_install, upVer),
                desc = stringResource(R.string.settings_download_and_install_the_update),
                value = stringResource(R.string.settings_install_2), focus = null,
            ) {
                ReleaseUpdater.latest?.let {
                    ReleaseUpdater.download(ctx, it)
                }
            }
        }
    }
}

internal fun dnsPage(scope: LazyListScope, focus: FocusRequester) {
    scope.item {
        val ctx = LocalContext.current
        val resources = LocalResources.current
        val dns = remember(ctx) { PrivateDnsController(ctx) }
        val dnsScope = rememberCoroutineScope()
        // The state lives in system settings, so the rows re-read it after every write.
        var revision by remember { mutableIntStateOf(0) }
        var checking by remember { mutableStateOf(false) }
        val provider = remember(revision) { dns.provider }
        val on = remember(revision, checking) { !checking && dns.canControl && dns.isOn }
        val pausedUntil = remember(revision, checking) { dns.resumeAt.takeIf { !checking && it > System.currentTimeMillis() } }

        fun turnOn() {
            checking = true
            dnsScope.launch {
                if (!dns.turnOnSafely()) {
                    TransientStatus.show(resources.getString(R.string.settings_dns_failed, dns.provider.label))
                }
                checking = false
            }
        }
        PlainRow(
            title = stringResource(R.string.settings_status),
            desc = when {
                !dns.canControl -> stringResource(R.string.settings_needs_the_write_secure_settings_permission)
                checking -> stringResource(R.string.settings_dns_checking, provider.label)
                on -> stringResource(R.string.settings_blocking_active)
                pausedUntil != null -> stringResource(
                    R.string.settings_dns_paused_until,
                    DateFormat.getTimeFormat(ctx).format(Date(pausedUntil)),
                )
                else -> stringResource(R.string.settings_off_2)
            },
            focus = focus,
        )
        // NextDNS needs a profile ID, so it is offered only when this TV has one.
        listOfNotNull(
            PrivateDnsController.Provider.ADGUARD,
            PrivateDnsController.Provider.NEXTDNS.takeIf { dns.nextDnsAvailable },
        ).forEach { choice ->
            ChoiceRow(
                title = choice.label,
                selected = provider == choice,
                focus = null,
                onClick = {
                    if (!checking && provider != choice) {
                        val wasOn = on
                        dns.setProvider(choice)
                        revision++
                        if (wasOn) turnOn()
                    }
                },
            )
        }
        // Writes require WRITE_SECURE_SETTINGS; unguarded taps would crash with SecurityException.
        ToggleRow(
            title = stringResource(R.string.settings_enable_blocking),
            desc = if (dns.canControl) null else stringResource(R.string.settings_grant_the_write_secure_settings_permission),
            value = on,
            focus = null,
            onClick = {
                if (!dns.canControl || checking) return@ToggleRow
                if (on) {
                    dns.turnOff()
                    revision++
                } else {
                    turnOn()
                }
            },
        )
        PlainRow(
            title = stringResource(R.string.settings_pause_for_30_minutes),
            desc = stringResource(if (on) R.string.settings_temporarily_turns_blocking_off else R.string.settings_unavailable),
            focus = null,
            onClick = {
                if (on) {
                    dns.pause(30)
                    revision++
                }
            },
        )
    }
}

internal fun sportsPage(scope: LazyListScope, focus: FocusRequester) {
    scope.item {
        var autoPlay by remember { mutableStateOf(AppPreferences.sports.sportsAutoPlay) }
        var hideEmpty by remember { mutableStateOf(AppPreferences.sports.sportsHideEmptyLeagues) }
        var preferQuality by remember { mutableStateOf(AppPreferences.sports.sportsPreferQuality) }
        var favLeague by remember { mutableStateOf(AppPreferences.sports.sportsFavoriteLeague) }
        var scoreDelay by remember { mutableIntStateOf(AppPreferences.sports.scoreDelaySec) }
        var countries by remember { mutableStateOf(AppPreferences.sports.sportsPreferredCountries().joinToString(", ")) }

        Section(stringResource(R.string.settings_section_display))
        ToggleRow(
            title = stringResource(R.string.settings_hide_empty_leagues), desc = stringResource(R.string.settings_show_only_leagues_that_have_games),
            value = hideEmpty, focus = focus,
        ) { AppPreferences.sports.sportsHideEmptyLeagues = !AppPreferences.sports.sportsHideEmptyLeagues; hideEmpty = AppPreferences.sports.sportsHideEmptyLeagues }
        ToggleRow(
            title = stringResource(R.string.settings_prefer_quality), desc = stringResource(R.string.settings_choose_stream_quality_over_speed),
            value = preferQuality, focus = null,
        ) { AppPreferences.sports.sportsPreferQuality = !AppPreferences.sports.sportsPreferQuality; preferQuality = AppPreferences.sports.sportsPreferQuality }

        Section(stringResource(R.string.settings_privacy))
        var shielded by remember { mutableStateOf(AppPreferences.player.spoilerShield) }
        ToggleRow(
            title = stringResource(R.string.settings_spoiler_shield), desc = stringResource(R.string.settings_hide_scores_and_silence_score_alerts),
            value = shielded, focus = null,
        ) { AppPreferences.player.spoilerShield = !AppPreferences.player.spoilerShield; shielded = AppPreferences.player.spoilerShield }

        Section(stringResource(R.string.settings_auto_play))
        ToggleRow(
            title = stringResource(R.string.settings_auto_play_reminders), desc = stringResource(R.string.settings_start_a_reminded_game_on_its),
            value = autoPlay, focus = null,
        ) { AppPreferences.sports.sportsAutoPlay = !AppPreferences.sports.sportsAutoPlay; autoPlay = AppPreferences.sports.sportsAutoPlay }

        Section(stringResource(R.string.settings_time_zone))
        val tzScope = rememberCoroutineScope()
        val resources = LocalResources.current
        var tzTick by remember { mutableIntStateOf(0) }
        val tzDesc = remember(tzTick) { SportsTimeZone.describe() }
        ValueRow(
            title = stringResource(R.string.settings_sports_time_zone), desc = tzDesc,
            value = stringResource(R.string.settings_change), focus = null,
        ) {
            val modes = SportsTimeZone.Mode.entries
            TvDialogs.menu(resources.getString(R.string.settings_sports_time_zone), modes.map { it.label }) { i ->
                when (modes[i]) {
                    SportsTimeZone.Mode.AUTO -> {
                        AppPreferences.sports.sportsZoneMode = modes[i].key
                        SportsTimeZone.reload(); tzTick++
                        tzScope.launch {
                            suspendRunCatching { SportsTimeZone.refreshIfStale(force = true) }
                            SportsTimeZone.reload(); tzTick++
                        }
                    }
                    SportsTimeZone.Mode.DEVICE -> {
                        AppPreferences.sports.sportsZoneMode = modes[i].key
                        SportsTimeZone.reload(); tzTick++
                    }
                    SportsTimeZone.Mode.MANUAL -> {
                        val now = System.currentTimeMillis()
                        val regions = TimeZoneCatalog.REGIONS
                        TvDialogs.menu(resources.getString(R.string.settings_region), regions) { r ->
                            val zones = TimeZoneCatalog.zones(regions[r], now)
                            TvDialogs.menu(regions[r], zones.map { it.label }, cancelLabel = resources.getString(R.string.common_back)) { z ->
                                AppPreferences.sports.sportsZoneManual = zones[z].id
                                AppPreferences.sports.sportsZoneMode = SportsTimeZone.Mode.MANUAL.key
                                SportsTimeZone.reload(); tzTick++
                            }
                        }
                    }
                }
            }
        }
        Caption(stringResource(R.string.settings_sets_today_and_every_kick_off))

        Section(stringResource(R.string.settings_channel_matching))
        ValueRow(
            title = stringResource(R.string.settings_preferred_countries), desc = countries.ifBlank { stringResource(R.string.settings_all_countries) },
            value = if (countries.isNotBlank()) stringResource(R.string.settings_edit_2) else stringResource(R.string.settings_add), focus = null,
        ) {
            TvDialogs.input(resources.getString(R.string.settings_preferred_countries), initial = countries, hint = "US, CA, UK") { value ->
                val raw = value.split(",").map { it.trim() }.filter { it.isNotBlank() }
                AppPreferences.sports.setSportsPreferredCountries(raw)
                countries = raw.joinToString(", ")
            }
        }
        ValueRow(
            title = stringResource(R.string.settings_favourite_league), desc = favLeague.ifBlank { stringResource(R.string.settings_none) },
            value = if (favLeague.isNotBlank()) stringResource(R.string.settings_clear) else stringResource(R.string.settings_set), focus = null,
        ) {
            if (favLeague.isNotBlank()) { AppPreferences.sports.sportsFavoriteLeague = ""; favLeague = "" }
        }

        Section(stringResource(R.string.settings_score_delay))
        listOf(0, 15, 30, 60, 120, 180, 300).forEach { s ->
            val label = when {
                s == 0 -> stringResource(R.string.settings_off_2)
                s < 60 -> pluralStringResource(R.plurals.settings_score_delay_seconds, s, s)
                else -> pluralStringResource(R.plurals.settings_score_delay_minutes, s / 60, s / 60)
            }
            ChoiceRow(title = label, selected = scoreDelay == s, focus = null) {
                AppPreferences.sports.scoreDelaySec = s; scoreDelay = s
            }
        }
        Caption(stringResource(R.string.settings_score_delay_caption))

        Section(stringResource(R.string.settings_channel_picks))
        val picks = AppPreferences.sports.sportsChannelPicks
        ValueRow(
            title = stringResource(R.string.settings_saved_picks), desc = if (picks.isNotBlank()) stringResource(R.string.settings_characters_saved, picks.length) else stringResource(R.string.settings_no_picks_saved),
            value = if (picks.isNotBlank()) stringResource(R.string.settings_clear) else "—", focus = null,
        ) { if (picks.isNotBlank()) { AppPreferences.sports.sportsChannelPicks = "" } }
        Caption(stringResource(R.string.settings_when_you_choose_a_channel_for))
    }
}
