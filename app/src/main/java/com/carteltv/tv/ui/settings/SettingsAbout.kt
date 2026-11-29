package com.carteltv.tv.ui.settings

import androidx.compose.ui.res.stringResource
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.update.ReleaseUpdater
import com.carteltv.tv.ui.theme.*
import androidx.compose.ui.input.key.key
import kotlinx.coroutines.launch
import com.carteltv.tv.ui.components.TvDialogs
internal fun aboutPage(scope: LazyListScope, focus: FocusRequester) {
    scope.item {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val resources = androidx.compose.ui.platform.LocalResources.current
        val ver = remember {
            runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }
                .getOrNull() ?: "0.7.0"
        }
        PlainRow(
            title = stringResource(R.string.settings_carteltv_android_tv),
            desc = stringResource(R.string.settings_v_kotlin_compose_tv_media3, ver), focus = focus,
        )

        /* ── UPDATER (fed-by-URL law) ── */
        Section(stringResource(R.string.settings_updates))
        var upState by remember { mutableStateOf(com.carteltv.tv.update.ReleaseUpdater.status) }
        var upVer by remember { mutableStateOf(com.carteltv.tv.update.ReleaseUpdater.latest?.versionName.orEmpty()) }
        val upScope = rememberCoroutineScope()
        ValueRow(
            title = stringResource(R.string.settings_check_for_updates),
            desc = upState.ifBlank { stringResource(R.string.settings_current_version, ver) },
            value = if (com.carteltv.tv.update.ReleaseUpdater.downloading) "…" else stringResource(R.string.settings_check),
            focus = null,
        ) {
            com.carteltv.tv.update.ReleaseUpdater.status = resources.getString(R.string.settings_checking)
            upState = resources.getString(R.string.settings_checking)
            upScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val r = com.carteltv.tv.update.ReleaseUpdater.check()
                if (r != null) {
                    upVer = r.versionName
                    upState = resources.getString(R.string.settings_update_available, r.versionName)
                } else {
                    upState = com.carteltv.tv.update.ReleaseUpdater.status
                }
            }
        }
        if (upVer.isNotBlank()) {
            ValueRow(
                title = stringResource(R.string.settings_install, upVer),
                desc = stringResource(R.string.settings_download_and_install_the_update),
                value = stringResource(R.string.settings_install_2), focus = null,
            ) {
                com.carteltv.tv.update.ReleaseUpdater.latest?.let {
                    com.carteltv.tv.update.ReleaseUpdater.download(ctx, it)
                }
            }
        }
    }
}

internal fun dnsPage(scope: LazyListScope, focus: FocusRequester) {
    scope.item {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val dns = remember(ctx) { com.carteltv.tv.data.network.PrivateDnsController(ctx) }
        val dnsScope = rememberCoroutineScope()
        PlainRow(
            title = stringResource(R.string.settings_status),
            desc = if (!dns.canControl) stringResource(R.string.settings_needs_the_write_secure_settings_permission)
            else if (dns.isOn) stringResource(R.string.settings_blocking_active) else stringResource(R.string.settings_off_2),
            focus = focus,
        )
        ChoiceRow(
            title = stringResource(R.string.settings_adguard_dns),
            selected = dns.provider == com.carteltv.tv.data.network.PrivateDnsController.Provider.ADGUARD,
            focus = null,
            onClick = { dns.setProvider(com.carteltv.tv.data.network.PrivateDnsController.Provider.ADGUARD) },
        )
        ChoiceRow(
            title = "NextDNS",
            selected = dns.provider == com.carteltv.tv.data.network.PrivateDnsController.Provider.NEXTDNS,
            focus = null,
            onClick = { dns.setProvider(com.carteltv.tv.data.network.PrivateDnsController.Provider.NEXTDNS) },
        )
        // Writes require WRITE_SECURE_SETTINGS; unguarded taps would crash with SecurityException.
        ToggleRow(
            title = stringResource(R.string.settings_enable_blocking),
            desc = if (dns.canControl) null else stringResource(R.string.settings_grant_the_write_secure_settings_permission),
            value = dns.canControl && dns.isOn,
            focus = null,
            onClick = {
                if (!dns.canControl) return@ToggleRow
                if (dns.isOn) dns.turnOff() else {
                    dnsScope.launch { dns.turnOnSafely() }
                }
            },
        )
        PlainRow(
            title = stringResource(R.string.settings_pause_for_30_minutes),
            desc = if (dns.canControl && dns.isOn) stringResource(R.string.settings_temporarily_turns_blocking_off) else stringResource(R.string.settings_unavailable),
            focus = null,
            onClick = { if (dns.canControl && dns.isOn) dns.pause(30) },
        )
    }
}

internal fun sportsPage(scope: LazyListScope, focus: FocusRequester) {
    scope.item {
        var autoPlay by remember { mutableStateOf(AppPreferences.sportsAutoPlay) }
        var hideEmpty by remember { mutableStateOf(AppPreferences.sportsHideEmptyLeagues) }
        var preferQuality by remember { mutableStateOf(AppPreferences.sportsPreferQuality) }
        var favLeague by remember { mutableStateOf(AppPreferences.sportsFavoriteLeague) }
        var goalDelay by remember { mutableIntStateOf(AppPreferences.goalAlertDelay) }
        var countries by remember { mutableStateOf(AppPreferences.sportsPreferredCountries().joinToString(", ")) }

        Section(stringResource(R.string.settings_section_display))
        ToggleRow(
            title = stringResource(R.string.settings_hide_empty_leagues), desc = stringResource(R.string.settings_show_only_leagues_that_have_games),
            value = hideEmpty, focus = focus,
        ) { AppPreferences.sportsHideEmptyLeagues = !AppPreferences.sportsHideEmptyLeagues; hideEmpty = AppPreferences.sportsHideEmptyLeagues }
        ToggleRow(
            title = stringResource(R.string.settings_prefer_quality), desc = stringResource(R.string.settings_choose_stream_quality_over_speed),
            value = preferQuality, focus = null,
        ) { AppPreferences.sportsPreferQuality = !AppPreferences.sportsPreferQuality; preferQuality = AppPreferences.sportsPreferQuality }

        Section(stringResource(R.string.settings_privacy))
        var shielded by remember { mutableStateOf(AppPreferences.spoilerShield) }
        ToggleRow(
            title = stringResource(R.string.settings_spoiler_shield), desc = stringResource(R.string.settings_blur_scores_and_delay_goal_alerts),
            value = shielded, focus = null,
        ) { AppPreferences.spoilerShield = !AppPreferences.spoilerShield; shielded = AppPreferences.spoilerShield }

        Section(stringResource(R.string.settings_auto_play))
        ToggleRow(
            title = stringResource(R.string.settings_auto_play_reminders), desc = stringResource(R.string.settings_start_a_reminded_game_on_its),
            value = autoPlay, focus = null,
        ) { AppPreferences.sportsAutoPlay = !AppPreferences.sportsAutoPlay; autoPlay = AppPreferences.sportsAutoPlay }

        Section(stringResource(R.string.settings_time_zone))
        val tzScope = androidx.compose.runtime.rememberCoroutineScope()
        val tzCtx = androidx.compose.ui.platform.LocalContext.current
        val resources = androidx.compose.ui.platform.LocalResources.current
        var tzTick by remember { mutableIntStateOf(0) }
        val tzDesc = remember(tzTick) { com.carteltv.tv.data.espn.SportsTimeZone.describe() }
        ValueRow(
            title = stringResource(R.string.settings_sports_time_zone), desc = tzDesc,
            value = stringResource(R.string.settings_change), focus = null,
        ) {
            val modes = com.carteltv.tv.data.espn.SportsTimeZone.Mode.entries
            TvDialogs.menu(resources.getString(R.string.settings_sports_time_zone), modes.map { it.label }) { i ->
                when (modes[i]) {
                    com.carteltv.tv.data.espn.SportsTimeZone.Mode.AUTO -> {
                        AppPreferences.sportsZoneMode = modes[i].key
                        com.carteltv.tv.data.espn.SportsTimeZone.reload(); tzTick++
                        tzScope.launch {
                            suspendRunCatching { com.carteltv.tv.data.espn.SportsTimeZone.refreshIfStale(force = true) }
                            com.carteltv.tv.data.espn.SportsTimeZone.reload(); tzTick++
                        }
                    }
                    com.carteltv.tv.data.espn.SportsTimeZone.Mode.DEVICE -> {
                        AppPreferences.sportsZoneMode = modes[i].key
                        com.carteltv.tv.data.espn.SportsTimeZone.reload(); tzTick++
                    }
                    com.carteltv.tv.data.espn.SportsTimeZone.Mode.MANUAL -> {
                        val now = System.currentTimeMillis()
                        val regions = com.carteltv.tv.data.espn.TimeZoneCatalog.REGIONS
                        TvDialogs.menu(resources.getString(R.string.settings_region), regions) { r ->
                            val zones = com.carteltv.tv.data.espn.TimeZoneCatalog.zones(regions[r], now)
                            TvDialogs.menu(regions[r], zones.map { it.label }, cancelLabel = resources.getString(R.string.common_back)) { z ->
                                AppPreferences.sportsZoneManual = zones[z].id
                                AppPreferences.sportsZoneMode = com.carteltv.tv.data.espn.SportsTimeZone.Mode.MANUAL.key
                                com.carteltv.tv.data.espn.SportsTimeZone.reload(); tzTick++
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
                AppPreferences.setSportsPreferredCountries(raw)
                countries = raw.joinToString(", ")
            }
        }
        ValueRow(
            title = stringResource(R.string.settings_favourite_league), desc = favLeague.ifBlank { stringResource(R.string.settings_none) },
            value = if (favLeague.isNotBlank()) stringResource(R.string.settings_clear) else stringResource(R.string.settings_set), focus = null,
        ) {
            if (favLeague.isNotBlank()) { AppPreferences.sportsFavoriteLeague = ""; favLeague = "" }
        }

        Section(stringResource(R.string.settings_goal_alerts))
        val delayLabels = listOf(0 to stringResource(R.string.settings_instant), 10 to "10 s", 20 to "20 s", 30 to "30 s", 45 to "45 s", 60 to "60 s")
        delayLabels.forEach { (s, label) ->
            ChoiceRow(title = stringResource(R.string.settings_delay, label), selected = goalDelay == s, focus = null) {
                AppPreferences.goalAlertDelay = s; goalDelay = s
            }
        }
        Caption(stringResource(R.string.settings_a_delay_avoids_spoilers_when_the))

        Section(stringResource(R.string.settings_channel_picks))
        val picks = AppPreferences.sportsChannelPicks
        ValueRow(
            title = stringResource(R.string.settings_saved_picks), desc = if (picks.isNotBlank()) stringResource(R.string.settings_characters_saved, picks.length) else stringResource(R.string.settings_no_picks_saved),
            value = if (picks.isNotBlank()) stringResource(R.string.settings_clear) else "—", focus = null,
        ) { if (picks.isNotBlank()) { AppPreferences.sportsChannelPicks = "" } }
        Caption(stringResource(R.string.settings_when_you_choose_a_channel_for))
    }
}
