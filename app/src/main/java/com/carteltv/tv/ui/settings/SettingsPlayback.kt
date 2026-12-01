package com.carteltv.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.apps.IconPackRegistry
import com.carteltv.tv.data.apps.InstalledAppsCache
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.PlaybackPreferences
import com.carteltv.tv.data.preferences.StreamPreferences
import com.carteltv.tv.data.provider.ChannelRepository
import com.carteltv.tv.data.provider.Provider
import com.carteltv.tv.data.provider.ProviderType
import com.carteltv.tv.data.xtream.LanguageFilter
import com.carteltv.tv.data.xtream.LiveChannels
import com.carteltv.tv.data.youtube.YouTubeApiClient
import com.carteltv.tv.data.youtube.YouTubeCategoryPresets
import com.carteltv.tv.data.youtube.YouTubeFeedFilter
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.recording.HlsCapture
import com.carteltv.tv.recording.RecordingScheduler
import com.carteltv.tv.recording.RecordingService
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.theme.*
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import java.text.SimpleDateFormat
import java.util.Date

internal fun playbackPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        Section(
            stringResource(R.string.settings_section_display),
        )
        var thumbsOn by remember { mutableStateOf(AppPreferences.playback.seekThumbs) }
        ToggleRow(
            title =
                stringResource(R.string.settings_seek_previews),
            desc =
                stringResource(R.string.settings_seek_previews_desc),
            value = thumbsOn,
            focus = focus,
        ) {
            AppPreferences.playback.seekThumbs = !AppPreferences.playback.seekThumbs
            thumbsOn = AppPreferences.playback.seekThumbs
        }
        Caption(
            stringResource(R.string.settings_seek_previews_caption),
        )
        var heroPreviews by remember { mutableStateOf(AppPreferences.player.autoTrailers) }
        ToggleRow(
            title =
                stringResource(R.string.settings_hero_previews),
            desc =
                stringResource(R.string.settings_hero_previews_desc),
            value = heroPreviews,
            focus = null,
        ) {
            AppPreferences.player.autoTrailers = !AppPreferences.player.autoTrailers
            heroPreviews = AppPreferences.player.autoTrailers
        }

        Section(stringResource(R.string.settings_stream_lists))
        var autoPlay by remember { mutableStateOf(AppPreferences.stream.autoPlay) }
        listOf(
            StreamPreferences.AutoPlay.MANUAL to stringResource(R.string.settings_manual_always_show_the_list),
            StreamPreferences.AutoPlay.FIRST to stringResource(R.string.settings_auto_play_the_best_source),
            StreamPreferences.AutoPlay.REGEX to stringResource(R.string.settings_auto_play_the_first_name_match),
        ).forEach { (mode, label) ->
            ChoiceRow(title = label, selected = autoPlay == mode, focus = null) {
                autoPlay = mode
                AppPreferences.stream.autoPlay = mode
            }
        }
        Caption(stringResource(R.string.settings_auto_play_still_offers_the_list))
        val resources = LocalResources.current
        ChoiceRow(
            title =
                stringResource(R.string.settings_name_match) +
                    AppPreferences.stream.autoPlayRegex.ifBlank { stringResource(R.string.settings_not_set) },
            selected = false,
            focus = null,
        ) {
            TvDialogs.input(
                resources.getString(R.string.settings_auto_play_name_match),
                initial = AppPreferences.stream.autoPlayRegex,
                hint = "1080p|HEVC|GROUP",
                message = resources.getString(R.string.settings_a_regular_expression_matched_against_the),
                onSubmit = { AppPreferences.stream.autoPlayRegex = it },
            )
        }
        var reuse by remember { mutableStateOf(AppPreferences.stream.reuseLastLink) }
        ToggleRow(
            title = stringResource(R.string.settings_reuse_last_link),
            desc = stringResource(R.string.settings_offers_the_source_this_title_played),
            value = reuse,
            focus = null,
        ) {
            AppPreferences.stream.reuseLastLink = !AppPreferences.stream.reuseLastLink
            reuse = AppPreferences.stream.reuseLastLink
        }
        var cached by remember { mutableStateOf(AppPreferences.stream.cachedOnly) }
        ToggleRow(
            title = stringResource(R.string.settings_cached_sources_only),
            desc = stringResource(R.string.settings_hides_torrents_the_linked_debrid_account),
            value = cached,
            focus = null,
        ) {
            AppPreferences.stream.cachedOnly = !AppPreferences.stream.cachedOnly
            cached = AppPreferences.stream.cachedOnly
        }
        var hdr by remember { mutableStateOf(AppPreferences.stream.hdrOnly) }
        ToggleRow(
            title = stringResource(R.string.settings_hdr_dolby_vision_only),
            desc = stringResource(R.string.settings_keeps_only_copies_tagged_hdr_or),
            value = hdr,
            focus = null,
        ) {
            AppPreferences.stream.hdrOnly = !AppPreferences.stream.hdrOnly
            hdr = AppPreferences.stream.hdrOnly
        }
        Caption(stringResource(R.string.settings_resolution_and_source_picks_live_on))

        Section(
            stringResource(R.string.settings_section_still_watching),
        )
        var passOut by remember { mutableStateOf(AppPreferences.playback.passOutHours) }
        listOf(
            0 to stringResource(R.string.settings_off_2),
            2 to stringResource(R.string.settings_after_2_hours),
            3 to stringResource(R.string.settings_after_3_hours),
            4 to stringResource(R.string.settings_after_4_hours),
            6 to stringResource(R.string.settings_after_6_hours),
        ).forEach { (h, label) ->
            ChoiceRow(title = label, selected = passOut == h, focus = null) {
                passOut = h
                AppPreferences.playback.passOutHours = h
            }
        }
        Caption(
            stringResource(R.string.settings_still_watching_caption),
        )

        Section(
            stringResource(R.string.settings_section_up_next),
        )
        var upNext by remember { mutableStateOf(AppPreferences.playback.upNextMode) }
        listOf(
            "early" to stringResource(R.string.settings_30_seconds_before_the_end),
            "end" to stringResource(R.string.settings_at_the_end_of_the_episode),
            "off" to stringResource(R.string.settings_disabled),
        ).forEach { (mode, label) ->
            ChoiceRow(title = label, selected = upNext == mode, focus = null) {
                AppPreferences.playback.upNextMode = mode
                upNext = mode
            }
        }

        Section(
            stringResource(R.string.settings_section_playback_options),
        )
        var pClock by remember { mutableStateOf(AppPreferences.player.playerClock) }
        ToggleRow(
            title =
                stringResource(R.string.settings_player_clock),
            desc =
                stringResource(R.string.settings_player_clock_desc),
            value = pClock,
            focus = null,
        ) {
            AppPreferences.player.playerClock = !AppPreferences.player.playerClock
            pClock = AppPreferences.player.playerClock
        }
    }
}

internal fun advancedPage(
    scope: LazyListScope,
    focus: FocusRequester,
    onOpen: (SettingsPage) -> Unit,
) {
    scope.item {
        Caption(
            stringResource(R.string.settings_advanced_caption),
        )

        Section(
            stringResource(R.string.settings_section_buffering),
        )
        var buffer by remember { mutableStateOf(AppPreferences.playback.bufferPreset) }
        PlaybackPreferences.BufferPreset.entries.forEachIndexed { idx, bp ->
            ChoiceRow(
                title = bp.label,
                selected = buffer == bp,
                focus = if (idx == 0) focus else null,
            ) {
                buffer = bp
                AppPreferences.playback.bufferPreset = bp
            }
        }
        Caption(
            stringResource(R.string.settings_buffer_caption),
        )

        Section(
            stringResource(R.string.settings_section_display),
        )
        var syncRate by remember { mutableStateOf(AppPreferences.player.refreshSync) }
        ToggleRow(
            title =
                stringResource(R.string.settings_refresh_sync),
            desc =
                stringResource(R.string.settings_refresh_sync_desc),
            value = syncRate,
            focus = null,
        ) {
            AppPreferences.player.refreshSync = !AppPreferences.player.refreshSync
            syncRate = AppPreferences.player.refreshSync
        }
        Caption(
            stringResource(R.string.settings_refresh_sync_caption),
        )

        var tunnelOn by remember { mutableStateOf(AppPreferences.player.tunneling) }
        ToggleRow(
            title =
                stringResource(R.string.settings_tunneled_video),
            desc =
                stringResource(R.string.settings_tunneled_video_desc),
            value = tunnelOn,
            focus = null,
        ) {
            AppPreferences.player.tunneling = !AppPreferences.player.tunneling
            tunnelOn = AppPreferences.player.tunneling
        }
        Caption(
            stringResource(R.string.settings_tunneled_video_caption),
        )

        var offloadOn by remember { mutableStateOf(AppPreferences.player.audioOffload) }
        ToggleRow(
            title =
                stringResource(R.string.settings_audio_offload),
            desc =
                stringResource(R.string.settings_audio_offload_desc),
            value = offloadOn,
            focus = null,
        ) {
            AppPreferences.player.audioOffload = !AppPreferences.player.audioOffload
            offloadOn = AppPreferences.player.audioOffload
        }
        Caption(
            stringResource(R.string.settings_audio_offload_caption),
        )

        var enhanceOn by remember { mutableStateOf(AppPreferences.player.videoEnhance) }
        ToggleRow(
            title =
                stringResource(R.string.settings_video_enhance),
            desc =
                stringResource(R.string.settings_video_enhance_desc),
            value = enhanceOn,
            focus = null,
        ) {
            AppPreferences.player.videoEnhance = !AppPreferences.player.videoEnhance
            enhanceOn = AppPreferences.player.videoEnhance
        }
        Caption(
            stringResource(R.string.settings_video_enhance_caption),
        )

        var lowLatency by remember { mutableStateOf(AppPreferences.player.lowLatencyLive) }
        ToggleRow(
            title =
                stringResource(R.string.settings_faster_live),
            desc =
                stringResource(R.string.settings_faster_live_desc),
            value = lowLatency,
            focus = null,
        ) {
            AppPreferences.player.lowLatencyLive = !AppPreferences.player.lowLatencyLive
            lowLatency = AppPreferences.player.lowLatencyLive
        }
        Caption(
            stringResource(R.string.settings_faster_live_caption),
        )

        var nativeP7 by remember { mutableStateOf(AppPreferences.player.dvNativeProfile7) }
        ToggleRow(
            title =
                stringResource(R.string.settings_dv7),
            desc =
                stringResource(R.string.settings_dv7_desc),
            value = nativeP7,
            focus = null,
        ) {
            AppPreferences.player.dvNativeProfile7 = !AppPreferences.player.dvNativeProfile7
            nativeP7 = AppPreferences.player.dvNativeProfile7
        }
        Caption(
            stringResource(R.string.settings_dv7_caption),
        )

        Section(
            stringResource(R.string.settings_section_audio),
        )
        var matOn by remember { mutableStateOf(AppPreferences.playback.matTrueHd) }
        ToggleRow(
            title =
                stringResource(R.string.settings_truehd),
            desc =
                stringResource(R.string.settings_truehd_desc),
            value = matOn,
            focus = null,
        ) {
            AppPreferences.playback.matTrueHd = !AppPreferences.playback.matTrueHd
            matOn = AppPreferences.playback.matTrueHd
        }
        Caption(
            stringResource(R.string.settings_truehd_caption),
        )

        Section(
            stringResource(R.string.settings_section_tools),
        )
        ValueRow(
            title =
                stringResource(R.string.settings_controls),
            desc =
                stringResource(R.string.settings_controls_desc),
            value =
                stringResource(R.string.settings_open),
            focus = null,
        ) { onOpen(SettingsPage.REMOTE) }
        ValueRow(
            title =
                stringResource(R.string.settings_dns_blocking),
            desc =
                stringResource(R.string.settings_dns_blocking_desc),
            value =
                stringResource(R.string.settings_open),
            focus = null,
        ) { onOpen(SettingsPage.DNS) }
        ValueRow(
            title =
                stringResource(R.string.settings_backup_restore),
            desc =
                stringResource(R.string.settings_backup_restore_desc),
            value =
                stringResource(R.string.settings_open),
            focus = null,
        ) { onOpen(SettingsPage.CONFIG) }
        ValueRow(
            title =
                stringResource(R.string.settings_diagnostics),
            desc =
                stringResource(R.string.settings_diagnostics_desc),
            value =
                stringResource(R.string.settings_open),
            focus = null,
        ) { onOpen(SettingsPage.DEVICE_CARE) }
    }
}

internal fun providerPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        val langCtx = LocalContext.current
        val resources = LocalResources.current
        val provScope = rememberCoroutineScope()
        var credTick by remember { mutableIntStateOf(0) }
        val providers = remember(credTick) { AppPreferences.provider.providers() }
        val activeId = remember(credTick) { AppPreferences.provider.activeProvider()?.id }
        Section(stringResource(R.string.settings_providers, providers.size))
        if (providers.isEmpty()) {
            PlainRow(
                title = stringResource(R.string.settings_no_provider_connected),
                desc = stringResource(R.string.settings_add_one_to_fill_live_tv),
                focus = null,
            )
        }
        providers.forEachIndexed { i, p ->
            ValueRow(
                title = "${AppPreferences.provider.displayName(
                    p,
                    i,
                )}${if (p.id == activeId) stringResource(R.string.settings_active_2) else ""}",
                desc =
                    if (AppPreferences.provider.hideProviderNames) {
                        stringResource(R.string.settings_provider_details_hidden)
                    } else {
                        when (p.kind) {
                            ProviderType.XTREAM -> {
                                stringResource(R.string.settings_xtream, p.host, p.user)
                            }

                            ProviderType.M3U -> {
                                "M3U · ${Provider.hostLabel(
                                    p.host,
                                )}"
                            }

                            ProviderType.STALKER -> {
                                stringResource(
                                    R.string.settings_stalker,
                                    Provider.hostLabel(
                                        p.host,
                                    ),
                                    p.user,
                                )
                            }
                        }
                    },
                value = stringResource(R.string.settings_manage),
                focus = if (i == 0) focus else null,
            ) { showProviderMenu(langCtx, provScope, p) { credTick++ } }
        }
        ValueRow(
            title = stringResource(R.string.settings_add_provider),
            desc = stringResource(R.string.settings_use_an_xtream_login_an_m3u),
            value = stringResource(R.string.settings_add),
            focus = if (providers.isEmpty()) focus else null,
        ) { addProvider(langCtx) }
        if (providers.isNotEmpty()) {
            var failoverOn by remember { mutableStateOf(AppPreferences.provider.providerFailover) }
            ToggleRow(
                title = stringResource(R.string.settings_automatic_failover),
                desc = stringResource(R.string.settings_switch_to_the_next_provider_in),
                value = failoverOn,
                focus = null,
            ) {
                failoverOn = !failoverOn
                AppPreferences.provider.providerFailover = failoverOn
            }
            var deepBuf by remember(credTick) { mutableStateOf(AppPreferences.provider.deepBufferActive) }
            ToggleRow(
                title = stringResource(R.string.settings_deep_buffer),
                desc = stringResource(R.string.settings_hold_a_larger_live_buffer_so),
                value = deepBuf,
                focus = null,
            ) {
                deepBuf = !deepBuf
                AppPreferences.provider.deepBufferActive = deepBuf
            }
            var hideNames by remember(credTick) { mutableStateOf(AppPreferences.provider.hideProviderNames) }
            ToggleRow(
                title = stringResource(R.string.settings_hide_provider_names),
                desc = stringResource(R.string.settings_hide_provider_names_desc),
                value = hideNames,
                focus = null,
            ) {
                hideNames = !hideNames
                AppPreferences.provider.hideProviderNames = hideNames
            }
            ValueRow(
                title = stringResource(R.string.settings_channel_groups),
                desc = stringResource(R.string.settings_hide_rename_and_reorder_the_live),
                value = stringResource(R.string.settings_manage),
                focus = null,
            ) { showGroupManager(langCtx, provScope) }
        }
        var langOn by remember { mutableStateOf(AppPreferences.language.englishOnly) }
        var langs by remember { mutableStateOf(AppPreferences.language.contentLanguages) }
        Section(stringResource(R.string.settings_content_languages))
        ToggleRow(
            title = stringResource(R.string.settings_hide_other_languages),
            desc = stringResource(R.string.settings_hides_live_channels_movies_and_series),
            value = langOn,
            focus = null,
        ) {
            langOn = !langOn
            AppPreferences.language.englishOnly = langOn
            LiveChannels.invalidate()
        }
        ValueRow(
            title = stringResource(R.string.settings_languages_to_keep),
            desc = langs.joinToString(" · ") { it.label },
            value = stringResource(R.string.settings_choose),
            focus = null,
        ) {
            val all = LanguageFilter.Lang.selectable
            TvDialogs.multiChoice(
                resources.getString(R.string.settings_languages_to_keep),
                all.map { it.label },
                selected = all.indices.filter { all[it] in langs }.toSet(),
            ) { picked ->
                val chosen =
                    all
                        .filterIndexed { i, _ -> i in picked }
                        .toSet()
                        .ifEmpty { setOf(LanguageFilter.Lang.EN) }
                AppPreferences.language.contentLanguages = chosen
                langs = chosen
                LiveChannels.invalidate()
            }
        }
        Caption(stringResource(R.string.settings_titles_whose_language_is_unknown_are))
        var hideGenres by remember { mutableStateOf(AppPreferences.general.hideGenres) }
        Section(stringResource(R.string.settings_catalogue))
        ToggleRow(
            title = stringResource(R.string.settings_hide_genres),
            desc = stringResource(R.string.settings_hide_genres_desc),
            value = hideGenres,
            focus = null,
        ) {
            hideGenres = !hideGenres
            AppPreferences.general.hideGenres = hideGenres
        }
    }
}

/**
 * How big the interface's type is. Each choice previews itself at its own size, so the row shows what it does
 * rather than describing it; picking one writes it back and every screen repaints through [ThemeTypography].
 */
@Composable
private fun TypeScaleSelector(focus: FocusRequester) {
    var percent by remember { mutableIntStateOf(AppPreferences.launcher.textScalePercent) }
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = ThemeSpec.Space.xs),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        AppPreferences.launcher.textScaleChoices.forEachIndexed { index, choice ->
            val selected = choice == percent
            var lit by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(ThemeSpec.Card.corner)
            Box(
                Modifier
                    .width(152.dp)
                    .then(if (index == 0) Modifier.focusRequester(focus) else Modifier)
                    .focusLift(focusScaleState(lit, ThemeSpec.Focus.liftCompact))
                    .onFocusChanged { lit = it.isFocused }
                    .clip(shape)
                    .background(if (selected) ThemeSemantics.surfaceRaised else ThemeSemantics.surfaceRest)
                    .focusRing(lit, shape, idle = if (selected) ThemeSemantics.accent else ThemeSemantics.hairline)
                    .clickableTv {
                        percent = choice
                        AppPreferences.launcher.textScalePercent = choice
                        ThemeTypography.setTextScalePercent(choice)
                    }.padding(ThemeSpec.Space.md),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                    Text(
                        "$choice%",
                        fontSize = ThemeSpec.Type.scaled(choice / 20f),
                        fontWeight = FontWeight.Bold,
                        fontFamily = ThemeSpec.Font.display,
                        color = if (selected) ThemeSemantics.textEmphatic else ThemeSemantics.textSecondary,
                        maxLines = 1,
                    )
                    Text(
                        stringResource(R.string.settings_text_scale_sample),
                        fontSize = ThemeSpec.Type.scaled(choice / 20f),
                        color = if (selected) ThemeSemantics.textEmphatic else ThemeSemantics.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Which face carries the interface. The house voice is CTV Sans; the mono option moves numerals (scores,
 * clocks) to CTV Mono, and the accessibility option replaces every face with a hyperlegible one. Each
 * previews in the face it applies to, so the row shows what it does rather than describing it.
 */
@Composable
private fun TypeFaceSelector(focus: FocusRequester) {
    val faces =
        listOf(
            ThemeTypography.FACE_HOUSE to ThemeSpec.Font.display,
            ThemeTypography.FACE_MONO to ThemeSpec.Font.mono,
            ThemeTypography.FACE_ACCESSIBLE to ThemeSpec.Font.dyslexia,
        )
    var face by remember { mutableStateOf(ThemeTypography.face) }
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = ThemeSpec.Space.xs),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        faces.forEachIndexed { index, (id, preview) ->
            val selected = id == face
            var lit by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(ThemeSpec.Card.corner)
            Box(
                Modifier
                    .width(152.dp)
                    .then(if (index == 0) Modifier.focusRequester(focus) else Modifier)
                    .focusLift(focusScaleState(lit, ThemeSpec.Focus.liftCompact))
                    .onFocusChanged { lit = it.isFocused }
                    .clip(shape)
                    .background(if (selected) ThemeSemantics.surfaceRaised else ThemeSemantics.surfaceRest)
                    .focusRing(lit, shape, idle = if (selected) ThemeSemantics.accent else ThemeSemantics.hairline)
                    .clickableTv {
                        face = id
                        AppPreferences.launcher.textFace = id
                        ThemeTypography.setTextFace(id)
                    }.padding(ThemeSpec.Space.md),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                    Text(
                        stringResource(
                            when (id) {
                                ThemeTypography.FACE_MONO -> R.string.settings_text_face_mono
                                ThemeTypography.FACE_ACCESSIBLE -> R.string.settings_text_face_accessible
                                else -> R.string.settings_text_face_house
                            },
                        ),
                        fontSize = ThemeSpec.Type.label,
                        fontFamily = preview,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) ThemeSemantics.textEmphatic else ThemeSemantics.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.settings_text_face_sample),
                        fontSize = ThemeSpec.Type.meta,
                        fontFamily = if (id == ThemeTypography.FACE_MONO) ThemeSpec.Font.display else preview,
                        color = if (selected) ThemeSemantics.textEmphatic else ThemeSemantics.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

internal fun launcherPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        Section(stringResource(R.string.settings_text))
        TypeScaleSelector(focus)
        TypeFaceSelector(focus)

        Section(stringResource(R.string.settings_security))
        var doorTick by remember { mutableIntStateOf(0) }
        val armed = remember(doorTick) { AppPreferences.pin.settingsPinOn && AppPreferences.pin.settingsPinIsSet() }
        ToggleRow(
            title = stringResource(R.string.settings_parent_pin_2),
            desc =
                if (armed) {
                    stringResource(R.string.settings_on_required_to_open_settings_and)
                } else {
                    stringResource(R.string.settings_off_select_to_set_a_pin)
                },
            value = armed,
            focus = null,
        ) {
            when {
                armed -> {
                    AppPreferences.pin.settingsPinOn = false
                    doorTick++
                }

                AppPreferences.pin.settingsPinIsSet() -> {
                    AppPreferences.pin.settingsPinOn = true
                    doorTick++
                }

                else -> {
                    PinRequests.requestSet
                        ?.invoke()
                }
            }
        }
        if (armed) {
            ValueRow(
                title = stringResource(R.string.settings_change_pin),
                desc = stringResource(R.string.settings_replace_the_current_pin),
                value = stringResource(R.string.settings_edit_2),
                focus = null,
            ) {
                PinRequests.requestSet
                    ?.invoke()
            }
            ToggleRow(
                title = stringResource(R.string.settings_remove_pin),
                desc = stringResource(R.string.settings_no_pin_will_be_required_to),
                value = false,
                focus = null,
            ) {
                AppPreferences.pin.settingsPinClear()
                AppPreferences.pin.settingsPinOn = false
                PinLatch.close("settings")
                doorTick++
            }
        }
        Caption(stringResource(R.string.settings_apps_locked_with_a_pin_hold, AppPreferences.pin.appPins().size))

        Section(stringResource(R.string.settings_channels_and_deep_links))
        val layoutCtx = LocalContext.current
        var appChannelsOn by remember { mutableStateOf(AppPreferences.launcher.showAppChannels) }
        ToggleRow(
            title = stringResource(R.string.settings_app_preview_channels),
            desc = stringResource(R.string.settings_show_the_channel_rows_that_installed),
            value = appChannelsOn,
            focus = null,
        ) {
            appChannelsOn = !appChannelsOn
            AppPreferences.launcher.showAppChannels = appChannelsOn
            if (appChannelsOn) {
                ChannelRepository.start(layoutCtx)
            }
        }
        var deepLinkOn by remember { mutableStateOf(AppPreferences.launcher.playInStreamingApp) }
        ToggleRow(
            title = stringResource(R.string.settings_play_in_streaming_apps),
            desc = stringResource(R.string.settings_open_discovery_titles_directly_in_netflix),
            value = deepLinkOn,
            focus = null,
        ) {
            deepLinkOn = !deepLinkOn
            AppPreferences.launcher.playInStreamingApp = deepLinkOn
        }

        Section(stringResource(R.string.settings_icon_pack))
        val packs =
            remember {
                IconPackRegistry.installed(layoutCtx)
            }
        var activePack by remember { mutableStateOf(AppPreferences.launcher.iconPack) }
        ChoiceRow(title = stringResource(R.string.settings_default_icons), selected = activePack.isBlank(), focus = null) {
            AppPreferences.launcher.iconPack = ""
            activePack = ""
            InstalledAppsCache.reload(layoutCtx)
        }
        packs.forEach { pack ->
            ChoiceRow(title = pack.label, selected = activePack == pack.packageName, focus = null) {
                AppPreferences.launcher.iconPack = pack.packageName
                activePack = pack.packageName
                InstalledAppsCache.reload(layoutCtx)
            }
        }
        if (packs.isEmpty()) Caption(stringResource(R.string.settings_install_an_icon_pack_to_change))

        Section(stringResource(R.string.settings_sound))
        var focusSnd by remember { mutableStateOf(AppPreferences.general.focusSounds) }
        ToggleRow(
            title = stringResource(R.string.settings_focus_sounds),
            desc = stringResource(R.string.settings_play_a_soft_click_as_focus),
            value = focusSnd,
            focus = null,
        ) {
            AppPreferences.general.focusSounds = !AppPreferences.general.focusSounds
            focusSnd = AppPreferences.general.focusSounds
        }

        Section(stringResource(R.string.settings_time_format))
        var clock24 by remember { mutableStateOf(AppPreferences.general.clock24) }
        ChoiceRow(title = stringResource(R.string.settings_clock_12h), selected = !clock24, focus = null) {
            AppPreferences.general.clock24 = false
            clock24 = false
        }
        ChoiceRow(title = stringResource(R.string.settings_clock_24h), selected = clock24, focus = null) {
            AppPreferences.general.clock24 = true
            clock24 = true
        }
    }
}

internal fun addonsPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item { ManageAddonsPane(focus) }
    scope.item { BadgePacksPane() }
}

internal fun youtubePage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        var sbOn by remember { mutableStateOf(AppPreferences.youtubeMods.youTubeSponsorBlock) }
        var catIdx by remember { mutableStateOf(AppPreferences.youtubeMods.youTubeCategoryPreset) }
        var qualIdx by remember { mutableStateOf(AppPreferences.youtubeMods.youTubeQuality) }
        var codec by remember { mutableStateOf(AppPreferences.youtubeMods.youTubeCodec) }
        var speed by remember { mutableStateOf(AppPreferences.youtubeMods.youTubeSpeed) }
        var dislikes by remember { mutableStateOf(AppPreferences.youtubeMods.youTubeDislikes) }
        var watched by remember { mutableStateOf(AppPreferences.youtubeMods.youTubeHideWatched) }
        var minSecs by remember { mutableStateOf(AppPreferences.youtubeMods.youTubeMinSeconds) }
        var words by remember { mutableStateOf(AppPreferences.youtubeMods.youTubeBlockWords) }
        var chans by remember { mutableStateOf(AppPreferences.youtubeMods.youTubeBlockChannels) }
        val qualities = listOf(stringResource(R.string.settings_up_to_8k), "720p", stringResource(R.string.settings_360p_single))
        val codecLabels = YouTubeApiClient.CODEC_LABELS
        val minSteps = listOf(0, 61, 180, 300, 600)
        val speedSteps = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
        val blockedWordsTitle = stringResource(R.string.settings_blocked_words_separated_by_commas)
        val blockedChannelsTitle = stringResource(R.string.settings_blocked_channels_exact_names_separated_by)
        val saveLabel = stringResource(R.string.common_save)
        val clearLabel = stringResource(R.string.settings_clear)
        // Blocked lists are an input dialog, not a Page: the 680 pane keeps the one dialog contract and
        // still offers Clear beside Save.
        fun editBlocked(isWords: Boolean) {
            TvDialogs.input(
                title = if (isWords) blockedWordsTitle else blockedChannelsTitle,
                initial = if (isWords) words else chans,
                confirmLabel = saveLabel,
                extraLabel = clearLabel,
                onExtra = {
                    if (isWords) {
                        AppPreferences.youtubeMods.youTubeBlockWords = ""
                        words = ""
                    } else {
                        AppPreferences.youtubeMods.youTubeBlockChannels = ""
                        chans = ""
                    }
                    TvDialogs.close()
                },
                onSubmit = { typed ->
                    if (typed.isNotBlank()) {
                        val clean = YouTubeFeedFilter.parseList(typed).joinToString(", ")
                        if (isWords) {
                            AppPreferences.youtubeMods.youTubeBlockWords = clean
                            words = clean
                        } else {
                            AppPreferences.youtubeMods.youTubeBlockChannels = clean
                            chans = clean
                        }
                    }
                },
            )
        }

        Section(stringResource(R.string.settings_playback))
        ValueRow(
            title = stringResource(R.string.settings_target_resolution),
            desc = stringResource(R.string.settings_preferred_stream_quality),
            value = qualities[qualIdx.coerceIn(0, 2)],
            focus = focus,
        ) {
            AppPreferences.youtubeMods.youTubeQuality = (AppPreferences.youtubeMods.youTubeQuality + 1) % 3
            qualIdx = AppPreferences.youtubeMods.youTubeQuality
        }
        ValueRow(
            title = stringResource(R.string.settings_preferred_codec),
            desc = stringResource(R.string.settings_chooses_between_formats_that_have_the),
            value = codecLabels[codec.coerceIn(0, codecLabels.lastIndex)],
            focus = null,
        ) {
            codec = (codec + 1) % codecLabels.size
            AppPreferences.youtubeMods.youTubeCodec = codec
        }
        ValueRow(
            title = stringResource(R.string.settings_default_speed),
            desc = stringResource(R.string.settings_the_speed_each_video_starts_at),
            value = "${speed}x",
            focus = null,
        ) {
            speed = speedSteps[(speedSteps.indexOfFirst { it >= speed - 0.01f }.coerceAtLeast(0) + 1) % speedSteps.size]
            AppPreferences.youtubeMods.youTubeSpeed = speed
        }
        ToggleRow(
            title = stringResource(R.string.settings_dislike_count),
            desc = stringResource(R.string.settings_show_likes_and_estimated_dislikes_when),
            value = dislikes,
            focus = null,
        ) {
            AppPreferences.youtubeMods.youTubeDislikes = !AppPreferences.youtubeMods.youTubeDislikes
            dislikes = AppPreferences.youtubeMods.youTubeDislikes
        }

        Section(stringResource(R.string.settings_segment_bypass))
        ToggleRow(
            title = stringResource(R.string.settings_segment_bypass),
            desc = stringResource(R.string.settings_skip_known_non_content_segments),
            value = sbOn,
            focus = null,
        ) {
            AppPreferences.youtubeMods.youTubeSponsorBlock = !AppPreferences.youtubeMods.youTubeSponsorBlock
            sbOn = AppPreferences.youtubeMods.youTubeSponsorBlock
        }
        ValueRow(
            title = stringResource(R.string.settings_category_filter),
            desc = stringResource(R.string.settings_the_categories_that_are_skipped),
            value = YouTubeCategoryPresets.label(catIdx),
            focus = null,
        ) {
            AppPreferences.youtubeMods.youTubeCategoryPreset =
                (AppPreferences.youtubeMods.youTubeCategoryPreset + 1) % YouTubeCategoryPresets.size()
            catIdx = AppPreferences.youtubeMods.youTubeCategoryPreset
        }

        Section(stringResource(R.string.settings_feed_filters))
        ToggleRow(
            title = stringResource(R.string.settings_hide_watched_videos),
            desc = stringResource(R.string.settings_remove_videos_you_have_already_watched),
            value = watched,
            focus = null,
        ) {
            AppPreferences.youtubeMods.youTubeHideWatched = !AppPreferences.youtubeMods.youTubeHideWatched
            watched = AppPreferences.youtubeMods.youTubeHideWatched
        }
        ValueRow(
            title = stringResource(R.string.settings_minimum_length),
            desc = stringResource(R.string.settings_hide_videos_shorter_than_this_length),
            value =
                when {
                    minSecs == 0 -> stringResource(R.string.settings_off_2)
                    minSecs < 120 -> stringResource(R.string.settings_1_min)
                    else -> stringResource(R.string.settings_min, minSecs / 60)
                },
            focus = null,
        ) {
            minSecs = minSteps[(minSteps.indexOf(minSecs).coerceAtLeast(0) + 1) % minSteps.size]
            AppPreferences.youtubeMods.youTubeMinSeconds = minSecs
        }
        ValueRow(
            title = stringResource(R.string.settings_blocked_words),
            desc = words.ifBlank { stringResource(R.string.settings_hide_videos_whose_titles_contain_any) },
            value = if (words.isNotBlank()) stringResource(R.string.settings_edit_2) else stringResource(R.string.settings_add),
            focus = null,
        ) { editBlocked(true) }
        ValueRow(
            title = stringResource(R.string.settings_blocked_channels),
            desc = chans.ifBlank { stringResource(R.string.settings_hide_videos_from_these_channels_the) },
            value = if (chans.isNotBlank()) stringResource(R.string.settings_edit_2) else stringResource(R.string.settings_add),
            focus = null,
        ) { editBlocked(false) }
    }
}

internal fun recordingsPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        val ctx = LocalContext.current
        val resources = LocalResources.current
        val locale = LocalConfiguration.current.locales[0]
        var rev by remember { mutableIntStateOf(0) }
        val recs =
            remember(rev) {
                RecordingService.listRecordings(ctx)
            }
        val scheds =
            remember(rev) {
                RecordingScheduler.all()
            }
        val total = remember(recs) { recs.sumOf { it.length() } / 1e6 }
        // Only the rows the list shows are read — each one opens a sidecar — and a failed flush or write is labelled
        // there instead of passing for a clean recording.
        val shown = recs.take(6)
        val incomplete = stringResource(R.string.settings_recording_incomplete)
        val failed = remember(shown) { shown.filterTo(HashSet()) { HlsCapture.endedInError(it) } }
        if (recs.isEmpty()) {
            PlainRow(
                title = stringResource(R.string.settings_recordings),
                desc = stringResource(R.string.settings_no_recordings_yet_start_one_from),
                focus = focus,
            )
        } else {
            Section(stringResource(R.string.settings_recordings_1f_mb, recs.size).format(total))
            shown.forEachIndexed { idx, f ->
                ValueRow(
                    title = f.nameWithoutExtension,
                    desc =
                        "%.1f MB · %s".format(
                            f.length() / 1e6,
                            SimpleDateFormat("MMM d HH:mm", locale).format(Date(f.lastModified())),
                        ) + if (f in failed) " · $incomplete" else "",
                    value = stringResource(R.string.settings_open),
                    focus = if (idx == 0) focus else null,
                ) {
                    // listRecordings only returns files under the provider's Movies/Recordings path, so this cannot throw.
                    val uri = FileProvider.getUriForFile(ctx, "com.carteltv.tv.fileprovider", f)
                    AppLauncher.player(ctx, uri.toString(), f.nameWithoutExtension, "recording:${f.name}")
                }
            }
        }
        if (scheds.isNotEmpty()) {
            Section(stringResource(R.string.settings_scheduled, scheds.size))
            scheds.sortedBy { it.startMs }.take(8).forEach { job ->
                val when_ = SimpleDateFormat("EEE d MMM HH:mm", locale).format(Date(job.startMs))
                ValueRow(
                    title = job.title,
                    desc = stringResource(R.string.settings_0f_min, when_).format(job.durationMs / 60000.0),
                    value = stringResource(R.string.common_cancel),
                    focus = null,
                ) {
                    RecordingScheduler.cancel(ctx, job.id)
                    rev++
                    TransientStatus.show(resources.getString(R.string.settings_cancelled, job.title))
                }
            }
        }
    }
    scope.item {
        val padSteps = intArrayOf(0, 1, 2, 5, 10)
        var padBefore by remember { mutableIntStateOf(AppPreferences.general.recPadBeforeMin) }
        var padAfter by remember { mutableIntStateOf(AppPreferences.general.recPadAfterMin) }

        fun nextPad(current: Int): Int {
            val at = padSteps.indexOf(current).let { if (it < 0) 0 else it }
            return padSteps[(at + 1) % padSteps.size]
        }
        Section(stringResource(R.string.settings_recording_padding))
        ValueRow(
            title = stringResource(R.string.settings_start_earlier),
            desc = stringResource(R.string.settings_start_every_scheduled_recording_this_many),
            value = stringResource(R.string.settings_min, padBefore),
            focus = null,
        ) {
            padBefore = nextPad(padBefore)
            AppPreferences.general.recPadBeforeMin = padBefore
        }
        ValueRow(
            title = stringResource(R.string.settings_end_later),
            desc = stringResource(R.string.settings_keep_recording_this_many_minutes_after),
            value = stringResource(R.string.settings_min, padAfter),
            focus = null,
        ) {
            padAfter = nextPad(padAfter)
            AppPreferences.general.recPadAfterMin = padAfter
        }
    }
}
