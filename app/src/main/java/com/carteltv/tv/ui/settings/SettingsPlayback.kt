package com.carteltv.tv.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.BroadcastThemePreferences
import com.carteltv.tv.data.preferences.Profiles
import com.carteltv.tv.data.youtube.YouTubeCategoryPresets
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.clickableNoIndication
import com.carteltv.tv.ui.theme.*
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.launch

internal fun playbackPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        Section(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_section_display),
        )
        var thumbsOn by remember { mutableStateOf(AppPreferences.seekThumbs) }
        ToggleRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_seek_previews),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_seek_previews_desc),
            value = thumbsOn,
            focus = focus,
        ) {
            AppPreferences.seekThumbs = !AppPreferences.seekThumbs
            thumbsOn = AppPreferences.seekThumbs
        }
        Caption(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_seek_previews_caption),
        )
        var heroPreviews by remember { mutableStateOf(AppPreferences.autoTrailers) }
        ToggleRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_hero_previews),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_hero_previews_desc),
            value = heroPreviews,
            focus = null,
        ) {
            AppPreferences.autoTrailers = !AppPreferences.autoTrailers
            heroPreviews = AppPreferences.autoTrailers
        }

        Section(stringResource(R.string.settings_stream_lists))
        var autoPlay by remember { mutableStateOf(AppPreferences.streamAutoPlay) }
        listOf(
            com.carteltv.tv.data.preferences.StreamPreferences.AutoPlay.MANUAL to stringResource(R.string.settings_manual_always_show_the_list),
            com.carteltv.tv.data.preferences.StreamPreferences.AutoPlay.FIRST to stringResource(R.string.settings_auto_play_the_best_source),
            com.carteltv.tv.data.preferences.StreamPreferences.AutoPlay.REGEX to stringResource(R.string.settings_auto_play_the_first_name_match),
        ).forEach { (mode, label) ->
            ChoiceRow(title = label, selected = autoPlay == mode, focus = null) {
                autoPlay = mode
                AppPreferences.streamAutoPlay = mode
            }
        }
        Caption(stringResource(R.string.settings_auto_play_still_offers_the_list))
        val matchCtx = androidx.compose.ui.platform.LocalContext.current
        val resources = LocalResources.current
        ChoiceRow(
            title = stringResource(R.string.settings_name_match) + AppPreferences.streamAutoPlayRegex.ifBlank { stringResource(R.string.settings_not_set) },
            selected = false,
            focus = null,
        ) {
            TvDialogs.input(
                resources.getString(R.string.settings_auto_play_name_match),
                initial = AppPreferences.streamAutoPlayRegex,
                hint = "1080p|HEVC|GROUP",
                message = resources.getString(R.string.settings_a_regular_expression_matched_against_the),
                onSubmit = { AppPreferences.streamAutoPlayRegex = it },
            )
        }
        var reuse by remember { mutableStateOf(AppPreferences.streamReuseLastLink) }
        ToggleRow(
            title = stringResource(R.string.settings_reuse_last_link),
            desc = stringResource(R.string.settings_offers_the_source_this_title_played),
            value = reuse,
            focus = null,
        ) {
            AppPreferences.streamReuseLastLink = !AppPreferences.streamReuseLastLink
            reuse = AppPreferences.streamReuseLastLink
        }
        var cached by remember { mutableStateOf(AppPreferences.streamCachedOnly) }
        ToggleRow(
            title = stringResource(R.string.settings_cached_sources_only),
            desc = stringResource(R.string.settings_hides_torrents_the_linked_debrid_account),
            value = cached,
            focus = null,
        ) {
            AppPreferences.streamCachedOnly = !AppPreferences.streamCachedOnly
            cached = AppPreferences.streamCachedOnly
        }
        var hdr by remember { mutableStateOf(AppPreferences.streamHdrOnly) }
        ToggleRow(title = stringResource(R.string.settings_hdr_dolby_vision_only), desc = stringResource(R.string.settings_keeps_only_copies_tagged_hdr_or), value = hdr, focus = null) {
            AppPreferences.streamHdrOnly = !AppPreferences.streamHdrOnly
            hdr = AppPreferences.streamHdrOnly
        }
        Caption(stringResource(R.string.settings_resolution_and_source_picks_live_on))

        Section(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_section_still_watching),
        )
        var passOut by remember { mutableStateOf(AppPreferences.passOutHours) }
        listOf(0 to stringResource(R.string.settings_off_2), 2 to stringResource(R.string.settings_after_2_hours), 3 to stringResource(R.string.settings_after_3_hours), 4 to stringResource(R.string.settings_after_4_hours), 6 to stringResource(R.string.settings_after_6_hours)).forEach { (h, label) ->
            ChoiceRow(title = label, selected = passOut == h, focus = null) {
                passOut = h
                AppPreferences.passOutHours = h
            }
        }
        Caption(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_still_watching_caption),
        )

        Section(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_section_up_next),
        )
        var upNext by remember { mutableStateOf(AppPreferences.upNextMode) }
        listOf("early" to stringResource(R.string.settings_30_seconds_before_the_end), "end" to stringResource(R.string.settings_at_the_end_of_the_episode), "off" to stringResource(R.string.settings_disabled)).forEach { (mode, label) ->
            ChoiceRow(title = label, selected = upNext == mode, focus = null) {
                AppPreferences.upNextMode = mode
                upNext = mode
            }
        }

        Section(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_section_playback_options),
        )
        var pClock by remember { mutableStateOf(AppPreferences.playerClock) }
        ToggleRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_player_clock),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_player_clock_desc),
            value = pClock,
            focus = null,
        ) {
            AppPreferences.playerClock = !AppPreferences.playerClock
            pClock = AppPreferences.playerClock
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
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_advanced_caption),
        )

        Section(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_section_buffering),
        )
        var buffer by remember { mutableStateOf(AppPreferences.bufferPreset) }
        AppPreferences.BufferPreset.entries.forEachIndexed { idx, bp ->
            ChoiceRow(
                title = bp.label,
                selected = buffer == bp,
                focus = if (idx == 0) focus else null,
            ) {
                buffer = bp
                AppPreferences.bufferPreset = bp
            }
        }
        Caption(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_buffer_caption),
        )

        Section(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_section_display),
        )
        var syncRate by remember { mutableStateOf(AppPreferences.refreshSync) }
        ToggleRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_refresh_sync),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_refresh_sync_desc),
            value = syncRate,
            focus = null,
        ) {
            AppPreferences.refreshSync = !AppPreferences.refreshSync
            syncRate = AppPreferences.refreshSync
        }
        Caption(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_refresh_sync_caption),
        )

        var tunnelOn by remember { mutableStateOf(AppPreferences.tunneling) }
        ToggleRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_tunneled_video),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_tunneled_video_desc),
            value = tunnelOn,
            focus = null,
        ) {
            AppPreferences.tunneling = !AppPreferences.tunneling
            tunnelOn = AppPreferences.tunneling
        }
        Caption(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_tunneled_video_caption),
        )

        var offloadOn by remember { mutableStateOf(AppPreferences.audioOffload) }
        ToggleRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_audio_offload),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_audio_offload_desc),
            value = offloadOn,
            focus = null,
        ) {
            AppPreferences.audioOffload = !AppPreferences.audioOffload
            offloadOn = AppPreferences.audioOffload
        }
        Caption(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_audio_offload_caption),
        )

        var enhanceOn by remember { mutableStateOf(AppPreferences.videoEnhance) }
        ToggleRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_video_enhance),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_video_enhance_desc),
            value = enhanceOn,
            focus = null,
        ) {
            AppPreferences.videoEnhance = !AppPreferences.videoEnhance
            enhanceOn = AppPreferences.videoEnhance
        }
        Caption(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_video_enhance_caption),
        )

        var lowLatency by remember { mutableStateOf(AppPreferences.lowLatencyLive) }
        ToggleRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_faster_live),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_faster_live_desc),
            value = lowLatency,
            focus = null,
        ) {
            AppPreferences.lowLatencyLive = !AppPreferences.lowLatencyLive
            lowLatency = AppPreferences.lowLatencyLive
        }
        Caption(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_faster_live_caption),
        )

        var nativeP7 by remember { mutableStateOf(AppPreferences.dvNativeProfile7) }
        ToggleRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_dv7),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_dv7_desc),
            value = nativeP7,
            focus = null,
        ) {
            AppPreferences.dvNativeProfile7 = !AppPreferences.dvNativeProfile7
            nativeP7 = AppPreferences.dvNativeProfile7
        }
        Caption(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_dv7_caption),
        )

        Section(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_section_audio),
        )
        var matOn by remember { mutableStateOf(AppPreferences.matTrueHd) }
        ToggleRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_truehd),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_truehd_desc),
            value = matOn,
            focus = null,
        ) {
            AppPreferences.matTrueHd = !AppPreferences.matTrueHd
            matOn = AppPreferences.matTrueHd
        }
        Caption(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_truehd_caption),
        )

        Section(
            androidx.compose.ui.res
                .stringResource(com.carteltv.tv.R.string.settings_section_tools),
        )
        ValueRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_controls),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_controls_desc),
            value =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_open),
            focus = null,
        ) { onOpen(SettingsPage.REMOTE) }
        ValueRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_dns_blocking),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_dns_blocking_desc),
            value =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_open),
            focus = null,
        ) { onOpen(SettingsPage.DNS) }
        ValueRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_backup_restore),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_backup_restore_desc),
            value =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_open),
            focus = null,
        ) { onOpen(SettingsPage.CONFIG) }
        ValueRow(
            title =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_diagnostics),
            desc =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_diagnostics_desc),
            value =
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.settings_open),
            focus = null,
        ) { onOpen(SettingsPage.DEVICE_CARE) }
    }
}

internal fun providerPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        val langCtx = androidx.compose.ui.platform.LocalContext.current
        val resources = LocalResources.current
        val provScope = rememberCoroutineScope()
        var credTick by remember { mutableIntStateOf(0) }
        val providers = remember(credTick) { AppPreferences.providers() }
        val activeId = remember(credTick) { AppPreferences.activeProvider()?.id }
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
                title = "${p.name}${if (p.id == activeId) stringResource(R.string.settings_active_2) else ""}",
                desc =
                    when (p.kind) {
                        com.carteltv.tv.data.provider.ProviderType.XTREAM -> stringResource(R.string.settings_xtream, p.host, p.user)

                        com.carteltv.tv.data.provider.ProviderType.M3U -> "M3U · ${com.carteltv.tv.data.provider.Provider.hostLabel(
                            p.host,
                        )}"

                        com.carteltv.tv.data.provider.ProviderType.STALKER -> stringResource(R.string.settings_stalker, com.carteltv.tv.data.provider.Provider.hostLabel(
                            p.host,
                        ), p.user)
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
            var failoverOn by remember { mutableStateOf(AppPreferences.providerFailover) }
            ToggleRow(
                title = stringResource(R.string.settings_automatic_failover),
                desc = stringResource(R.string.settings_switch_to_the_next_provider_in),
                value = failoverOn,
                focus = null,
            ) {
                failoverOn = !failoverOn
                AppPreferences.providerFailover = failoverOn
            }
            var deepBuf by remember(credTick) { mutableStateOf(AppPreferences.deepBufferActive) }
            ToggleRow(
                title = stringResource(R.string.settings_deep_buffer),
                desc = stringResource(R.string.settings_hold_a_larger_live_buffer_so),
                value = deepBuf,
                focus = null,
            ) {
                deepBuf = !deepBuf
                AppPreferences.deepBufferActive = deepBuf
            }
            ValueRow(
                title = stringResource(R.string.settings_channel_groups),
                desc = stringResource(R.string.settings_hide_rename_and_reorder_the_live),
                value = stringResource(R.string.settings_manage),
                focus = null,
            ) { showGroupManager(langCtx, provScope) }
        }
        var langOn by remember { mutableStateOf(AppPreferences.englishOnly) }
        var langs by remember { mutableStateOf(AppPreferences.contentLanguages) }
        Section(stringResource(R.string.settings_content_languages))
        ToggleRow(
            title = stringResource(R.string.settings_hide_other_languages),
            desc = stringResource(R.string.settings_hides_live_channels_movies_and_series),
            value = langOn,
            focus = null,
        ) {
            langOn = !langOn
            AppPreferences.englishOnly = langOn
            com.carteltv.tv.data.xtream.LiveChannels
                .invalidate()
        }
        ValueRow(
            title = stringResource(R.string.settings_languages_to_keep),
            desc = langs.joinToString(" · ") { it.label },
            value = stringResource(R.string.settings_choose),
            focus = null,
        ) {
            val all = com.carteltv.tv.data.xtream.LanguageFilter.Lang.selectable
            TvDialogs.multiChoice(
                resources.getString(R.string.settings_languages_to_keep),
                all.map { it.label },
                selected = all.indices.filter { all[it] in langs }.toSet(),
            ) { picked ->
                val chosen =
                    all
                        .filterIndexed { i, _ -> i in picked }
                        .toSet()
                        .ifEmpty { setOf(com.carteltv.tv.data.xtream.LanguageFilter.Lang.EN) }
                AppPreferences.contentLanguages = chosen
                langs = chosen
                com.carteltv.tv.data.xtream.LiveChannels
                    .invalidate()
            }
        }
        Caption(stringResource(R.string.settings_titles_whose_language_is_unknown_are))
    }
}

@Composable
private fun BroadcastThemeSelector(focus: FocusRequester) {
    val context = LocalContext.current.applicationContext
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val selectedId = BroadcastThemes.chosen.value
    val moment = remember(BroadcastThemes.current.value) { deviceMoment() }

    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        BroadcastThemes.choices.forEachIndexed { index, choice ->
            val theme = BroadcastThemes.themeFor(choice, moment)
            val selected = selectedId == choice
            var focused by remember(choice) { mutableStateOf(false) }
            val shape = RoundedCornerShape(ThemeSpec.Card.cornerSm)
            Column(
                Modifier
                    .width(152.dp)
                    .then(if (index == 0) Modifier.focusRequester(focus) else Modifier)
                    .onFocusChanged { focused = it.isFocused }
                    .clip(shape)
                    .background(if (selected) ThemeSemantics.surfaceSelected else ThemeSemantics.surfaceRest)
                    .border(
                        if (focused) 2.dp else 1.dp,
                        when {
                            focused -> theme.focusRingTint
                            selected -> theme.accentPrimary
                            else -> ThemeSemantics.hairline
                        },
                        shape,
                    ).clickableNoIndication {
                        BroadcastThemes.select(choice)
                        scope.launch {
                            try {
                                BroadcastThemePreferences.setSelectedId(context, choice)
                            } catch (_: java.io.IOException) {
                                TransientStatus.show(resources.getString(R.string.settings_theme_is_active_but_could_not))
                            }
                        }
                    }.padding(ThemeSpec.Space.sm),
                verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
            ) {
                BroadcastThemePreview(theme)
                Text(
                    if (choice == BroadcastThemes.SEASONAL) "Auto · ${theme.label}" else theme.label,
                    fontSize = ThemeSpec.Type.label,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) ThemeSemantics.textEmphatic else ThemeSemantics.textSecondary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The scheme as it will look: its photo over its ground, with the accent and secondary it brings. */
@Composable
private fun BroadcastThemePreview(theme: BroadcastTheme) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
            .background(Brush.linearGradient(listOf(theme.signature, theme.canvasPrimary))),
    ) {
        ThemeAmbience(theme, Modifier.matchParentSize(), card = true)
        Row(
            Modifier.align(Alignment.BottomStart).padding(ThemeSpec.Space.xs),
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
        ) {
            listOf(theme.accentPrimary, theme.secondary).forEach { Box(Modifier.size(10.dp).background(it, CircleShape)) }
        }
    }
}

/**
 * How big the interface's type is. Each choice previews itself at its own size, so the row shows what it does
 * rather than describing it; picking one writes it back and every screen repaints through [ThemeTypography].
 */
@Composable
private fun TypeScaleSelector(focus: FocusRequester) {
    var percent by remember { mutableIntStateOf(AppPreferences.textScalePercent) }
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = ThemeSpec.Space.xs),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        AppPreferences.launcherTextScaleChoices().forEachIndexed { index, choice ->
            val selected = choice == percent
            var lit by remember { mutableStateOf(false) }
            Box(
                Modifier
                    .width(152.dp)
                    .then(if (index == 0) Modifier.focusRequester(focus) else Modifier)
                    .onFocusChanged { lit = it.isFocused }
                    .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                    .background(if (selected) ThemeSemantics.surfaceSelected else ThemeSemantics.surfaceRest)
                    .border(
                        if (lit) 2.dp else 1.dp,
                        when {
                            lit -> ThemeSemantics.focusRing
                            selected -> ThemeSemantics.accent
                            else -> ThemeSemantics.hairline
                        },
                        RoundedCornerShape(ThemeSpec.Card.corner),
                    ).clickableNoIndication {
                        percent = choice
                        AppPreferences.textScalePercent = choice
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
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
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
            Box(
                Modifier
                    .width(152.dp)
                    .then(if (index == 0) Modifier.focusRequester(focus) else Modifier)
                    .onFocusChanged { lit = it.isFocused }
                    .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                    .background(if (selected) ThemeSemantics.surfaceSelected else ThemeSemantics.surfaceRest)
                    .border(
                        if (lit) 2.dp else 1.dp,
                        when {
                            lit -> ThemeSemantics.focusRing
                            selected -> ThemeSemantics.accent
                            else -> ThemeSemantics.hairline
                        },
                        RoundedCornerShape(ThemeSpec.Card.corner),
                    ).clickableNoIndication {
                        face = id
                        AppPreferences.textFace = id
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
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.settings_text_face_sample),
                        fontSize = ThemeSpec.Type.meta,
                        fontFamily = if (id == ThemeTypography.FACE_MONO) ThemeSpec.Font.display else preview,
                        color = if (selected) ThemeSemantics.textEmphatic else ThemeSemantics.textSecondary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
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
        Section(stringResource(R.string.settings_color_theme))
        BroadcastThemeSelector(focus)
        if (Profiles.active()?.kids != true) {
            var glamour by remember { mutableStateOf(AppPreferences.glamourHolidayPhotos) }
            ToggleRow(
                title = stringResource(R.string.settings_glamour_photos),
                desc = stringResource(R.string.settings_glamour_photos_desc),
                value = glamour,
                focus = null,
            ) {
                glamour = !glamour
                setGlamourPhotos(glamour)
            }
        }

        Section(stringResource(R.string.settings_text))
        TypeScaleSelector(focus)
        TypeFaceSelector(focus)

        Section(stringResource(R.string.settings_glass))
        var solidGlass by remember { mutableStateOf(AppPreferences.reduceTransparency) }
        val systemHighContrast = ThemeAccessibility.systemHighContrast
        ToggleRow(
            title = stringResource(R.string.settings_reduce_transparency),
            desc = if (systemHighContrast) stringResource(R.string.settings_required_by_android_high_text_contrast) else stringResource(R.string.settings_use_mostly_solid_charcoal_surfaces_for),
            value = ThemeAccessibility.reduceTransparency,
            focus = null,
            enabled = !systemHighContrast,
        ) {
            solidGlass = !solidGlass
            AppPreferences.reduceTransparency = solidGlass
            ThemeAccessibility.reduceTransparency = solidGlass
        }

        Section(stringResource(R.string.settings_security))
        var doorTick by remember { mutableIntStateOf(0) }
        val armed = remember(doorTick) { AppPreferences.settingsPinOn && AppPreferences.settingsPinIsSet() }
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
                    AppPreferences.settingsPinOn = false
                    doorTick++
                }

                AppPreferences.settingsPinIsSet() -> {
                    AppPreferences.settingsPinOn = true
                    doorTick++
                }

                else -> {
                    com.carteltv.tv.ui.settings.PinRequests.requestSet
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
                com.carteltv.tv.ui.settings.PinRequests.requestSet
                    ?.invoke()
            }
            ToggleRow(
                title = stringResource(R.string.settings_remove_pin),
                desc = stringResource(R.string.settings_no_pin_will_be_required_to),
                value = false,
                focus = null,
            ) {
                AppPreferences.settingsPinClear()
                AppPreferences.settingsPinOn = false
                com.carteltv.tv.ui.settings.PinLatch
                    .close("settings")
                doorTick++
            }
        }
        Caption(stringResource(R.string.settings_apps_locked_with_a_pin_hold, AppPreferences.appPins().size))

        Section(stringResource(R.string.settings_channels_and_deep_links))
        val layoutCtx = androidx.compose.ui.platform.LocalContext.current
        var appChannelsOn by remember { mutableStateOf(AppPreferences.showAppChannels) }
        ToggleRow(
            title = stringResource(R.string.settings_app_preview_channels),
            desc = stringResource(R.string.settings_show_the_channel_rows_that_installed),
            value = appChannelsOn,
            focus = null,
        ) {
            appChannelsOn = !appChannelsOn
            AppPreferences.showAppChannels = appChannelsOn
            if (appChannelsOn) {
                com.carteltv.tv.data.provider.ChannelRepository
                    .start(layoutCtx)
            }
        }
        var deepLinkOn by remember { mutableStateOf(AppPreferences.playInStreamingApp) }
        ToggleRow(
            title = stringResource(R.string.settings_play_in_streaming_apps),
            desc = stringResource(R.string.settings_open_discovery_titles_directly_in_netflix),
            value = deepLinkOn,
            focus = null,
        ) {
            deepLinkOn = !deepLinkOn
            AppPreferences.playInStreamingApp = deepLinkOn
        }

        Section(stringResource(R.string.settings_icon_pack))
        val packs =
            remember {
                com.carteltv.tv.data.apps.IconPackRegistry
                    .installed(layoutCtx)
            }
        var activePack by remember { mutableStateOf(AppPreferences.iconPack) }
        ChoiceRow(title = stringResource(R.string.settings_default_icons), selected = activePack.isBlank(), focus = null) {
            AppPreferences.iconPack = ""
            activePack = ""
            com.carteltv.tv.data.apps.InstalledAppsCache
                .reload(layoutCtx)
        }
        packs.forEach { pack ->
            ChoiceRow(title = pack.label, selected = activePack == pack.packageName, focus = null) {
                AppPreferences.iconPack = pack.packageName
                activePack = pack.packageName
                com.carteltv.tv.data.apps.InstalledAppsCache
                    .reload(layoutCtx)
            }
        }
        if (packs.isEmpty()) Caption(stringResource(R.string.settings_install_an_icon_pack_to_change))

        Section(stringResource(R.string.settings_sound))
        var focusSnd by remember { mutableStateOf(AppPreferences.focusSounds) }
        ToggleRow(
            title = stringResource(R.string.settings_focus_sounds),
            desc = stringResource(R.string.settings_play_a_soft_click_as_focus),
            value = focusSnd,
            focus = null,
        ) {
            AppPreferences.focusSounds = !AppPreferences.focusSounds
            focusSnd = AppPreferences.focusSounds
        }

        Section(stringResource(R.string.settings_time_format))
        var clock24 by remember { mutableStateOf(AppPreferences.clock24) }
        ChoiceRow(title = stringResource(R.string.settings_clock_12h), selected = !clock24, focus = null) {
            AppPreferences.clock24 = false
            clock24 = false
        }
        ChoiceRow(title = stringResource(R.string.settings_clock_24h), selected = clock24, focus = null) {
            AppPreferences.clock24 = true
            clock24 = true
        }
    }
}

internal fun addonsPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item { ManageAddonsPane(focus) }
}

internal fun youtubePage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        var sbOn by remember { mutableStateOf(AppPreferences.youTubeSponsorBlock) }
        var catIdx by remember { mutableStateOf(AppPreferences.youTubeCategoryPreset) }
        var qualIdx by remember { mutableStateOf(AppPreferences.youTubeQuality) }
        var codec by remember { mutableStateOf(AppPreferences.youTubeCodec) }
        var speed by remember { mutableStateOf(AppPreferences.youTubeSpeed) }
        var dislikes by remember { mutableStateOf(AppPreferences.youTubeDislikes) }
        var watched by remember { mutableStateOf(AppPreferences.youTubeHideWatched) }
        var minSecs by remember { mutableStateOf(AppPreferences.youTubeMinSeconds) }
        var words by remember { mutableStateOf(AppPreferences.youTubeBlockWords) }
        var chans by remember { mutableStateOf(AppPreferences.youTubeBlockChannels) }
        var editing by remember { mutableStateOf(0) }
        val qualities = listOf(stringResource(R.string.settings_up_to_8k), "720p", stringResource(R.string.settings_360p_single))
        val codecLabels = com.carteltv.tv.data.youtube.YouTubeApiClient.CODEC_LABELS
        val minSteps = listOf(0, 61, 180, 300, 600)
        val speedSteps = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

        Section(stringResource(R.string.settings_playback))
        ValueRow(
            title = stringResource(R.string.settings_target_resolution),
            desc = stringResource(R.string.settings_preferred_stream_quality),
            value = qualities[qualIdx.coerceIn(0, 2)],
            focus = focus,
        ) {
            AppPreferences.youTubeQuality = (AppPreferences.youTubeQuality + 1) % 3
            qualIdx = AppPreferences.youTubeQuality
        }
        ValueRow(
            title = stringResource(R.string.settings_preferred_codec),
            desc = stringResource(R.string.settings_chooses_between_formats_that_have_the),
            value = codecLabels[codec.coerceIn(0, codecLabels.lastIndex)],
            focus = null,
        ) {
            codec = (codec + 1) % codecLabels.size
            AppPreferences.youTubeCodec = codec
        }
        ValueRow(
            title = stringResource(R.string.settings_default_speed),
            desc = stringResource(R.string.settings_the_speed_each_video_starts_at),
            value = "${speed}x",
            focus = null,
        ) {
            speed = speedSteps[(speedSteps.indexOfFirst { it >= speed - 0.01f }.coerceAtLeast(0) + 1) % speedSteps.size]
            AppPreferences.youTubeSpeed = speed
        }
        ToggleRow(
            title = stringResource(R.string.settings_dislike_count),
            desc = stringResource(R.string.settings_show_likes_and_estimated_dislikes_when),
            value = dislikes,
            focus = null,
        ) {
            AppPreferences.youTubeDislikes = !AppPreferences.youTubeDislikes
            dislikes = AppPreferences.youTubeDislikes
        }

        Section(stringResource(R.string.settings_segment_bypass))
        ToggleRow(
            title = stringResource(R.string.settings_segment_bypass),
            desc = stringResource(R.string.settings_skip_known_non_content_segments),
            value = sbOn,
            focus = null,
        ) {
            AppPreferences.youTubeSponsorBlock = !AppPreferences.youTubeSponsorBlock
            sbOn = AppPreferences.youTubeSponsorBlock
        }
        ValueRow(
            title = stringResource(R.string.settings_category_filter),
            desc = stringResource(R.string.settings_the_categories_that_are_skipped),
            value = YouTubeCategoryPresets.label(catIdx),
            focus = null,
        ) {
            AppPreferences.youTubeCategoryPreset = (AppPreferences.youTubeCategoryPreset + 1) % YouTubeCategoryPresets.size()
            catIdx = AppPreferences.youTubeCategoryPreset
        }

        Section(stringResource(R.string.settings_feed_filters))
        ToggleRow(
            title = stringResource(R.string.settings_hide_watched_videos),
            desc = stringResource(R.string.settings_remove_videos_you_have_already_watched),
            value = watched,
            focus = null,
        ) {
            AppPreferences.youTubeHideWatched = !AppPreferences.youTubeHideWatched
            watched = AppPreferences.youTubeHideWatched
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
            AppPreferences.youTubeMinSeconds = minSecs
        }
        ValueRow(
            title = stringResource(R.string.settings_blocked_words),
            desc = words.ifBlank { stringResource(R.string.settings_hide_videos_whose_titles_contain_any) },
            value = if (words.isNotBlank()) stringResource(R.string.settings_edit_2) else stringResource(R.string.settings_add),
            focus = null,
        ) { editing = 1 }
        ValueRow(
            title = stringResource(R.string.settings_blocked_channels),
            desc = chans.ifBlank { stringResource(R.string.settings_hide_videos_from_these_channels_the) },
            value = if (chans.isNotBlank()) stringResource(R.string.settings_edit_2) else stringResource(R.string.settings_add),
            focus = null,
        ) { editing = 2 }
        if (editing != 0) {
            val isWords = editing == 1
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { editing = 0 },
                properties =
                    androidx.compose.ui.window
                        .DialogProperties(usePlatformDefaultWidth = false),
            ) {
                SettingsCodeDialog(
                    heading = if (isWords) stringResource(R.string.settings_blocked_words_separated_by_commas) else stringResource(R.string.settings_blocked_channels_exact_names_separated_by),
                    initial = if (isWords) words else chans,
                    readOnly = false,
                    primary = stringResource(R.string.common_save),
                    onClear = {
                        if (isWords) {
                            AppPreferences.youTubeBlockWords = ""
                            words = ""
                        } else {
                            AppPreferences.youTubeBlockChannels = ""
                            chans =
                                ""
                        }
                        editing = 0
                    },
                ) { typed ->
                    if (typed.isNotBlank()) {
                        val clean =
                            com.carteltv.tv.data.youtube.YouTubeFeedFilter
                                .parseList(typed)
                                .joinToString(", ")
                        if (isWords) {
                            AppPreferences.youTubeBlockWords = clean
                            words = clean
                        } else {
                            AppPreferences.youTubeBlockChannels =
                                clean
                            chans = clean
                        }
                    }
                    editing = 0
                }
            }
        }
    }
}

internal fun recordingsPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val resources = LocalResources.current
        val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
        var rev by remember { mutableIntStateOf(0) }
        val recs =
            remember(rev) {
                com.carteltv.tv.recording.RecordingService
                    .listRecordings(ctx)
            }
        val scheds =
            remember(rev) {
                com.carteltv.tv.recording.RecordingScheduler
                    .all()
            }
        val total = remember(recs) { recs.sumOf { it.length() } / 1e6 }
        if (recs.isEmpty()) {
            PlainRow(title = stringResource(R.string.settings_recordings), desc = stringResource(R.string.settings_no_recordings_yet_start_one_from), focus = focus)
        } else {
            Section(stringResource(R.string.settings_recordings_1f_mb, recs.size).format(total))
            recs.take(6).forEachIndexed { idx, f ->
                ValueRow(
                    title = f.nameWithoutExtension,
                    desc =
                        "%.1f MB · %s".format(
                            f.length() / 1e6,
                            java.text.SimpleDateFormat("MMM d HH:mm", locale).format(java.util.Date(f.lastModified())),
                        ),
                    value = stringResource(R.string.settings_open),
                    focus = if (idx == 0) focus else null,
                ) {
                    runCatching {
                        val uri =
                            androidx.core.content.FileProvider.getUriForFile(
                                ctx,
                                "com.carteltv.tv.fileprovider",
                                f,
                            )
                        AppLauncher.player(ctx, uri.toString(), f.nameWithoutExtension, "recording:${f.name}")
                    }
                }
            }
        }
        if (scheds.isNotEmpty()) {
            Section(stringResource(R.string.settings_scheduled, scheds.size))
            scheds.sortedBy { it.startMs }.take(8).forEach { job ->
                val when_ = java.text.SimpleDateFormat("EEE d MMM HH:mm", locale).format(java.util.Date(job.startMs))
                ValueRow(
                    title = job.title,
                    desc = stringResource(R.string.settings_0f_min, when_).format(job.durationMs / 60000.0),
                    value = stringResource(R.string.common_cancel),
                    focus = null,
                ) {
                    com.carteltv.tv.recording.RecordingScheduler
                        .cancel(ctx, job.id)
                    rev++
                    TransientStatus.show(resources.getString(R.string.settings_cancelled, job.title))
                }
            }
        }
    }
    scope.item {
        val padSteps = intArrayOf(0, 1, 2, 5, 10)
        var padBefore by remember { mutableIntStateOf(AppPreferences.recPadBeforeMin) }
        var padAfter by remember { mutableIntStateOf(AppPreferences.recPadAfterMin) }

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
            AppPreferences.recPadBeforeMin = padBefore
        }
        ValueRow(
            title = stringResource(R.string.settings_end_later),
            desc = stringResource(R.string.settings_keep_recording_this_many_minutes_after),
            value = stringResource(R.string.settings_min, padAfter),
            focus = null,
        ) {
            padAfter = nextPad(padAfter)
            AppPreferences.recPadAfterMin = padAfter
        }
    }
}
