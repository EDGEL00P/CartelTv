package com.carteltv.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.clickableNoIndication
import com.carteltv.tv.ui.theme.*
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

internal fun assistantPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val resources = androidx.compose.ui.platform.LocalResources.current
        val held =
            com.carteltv.tv.voice.AssistantRole
                .isAssistant(ctx)
        var note by remember { mutableStateOf("") }

        Section(stringResource(R.string.settings_assistant))
        ValueRow(
            title = if (held) stringResource(R.string.settings_cartel_is_the_tv_assistant) else stringResource(R.string.settings_use_the_remote_mic_button_with),
            desc = stringResource(R.string.settings_the_mic_button_on_the_shield),
            value = "",
            onClick = {},
        )
        ValueRow(
            title = if (held) stringResource(R.string.settings_set_up_the_assistant_again) else stringResource(R.string.settings_set_cartel_as_the_assistant),
            desc =
                if (held) {
                    stringResource(R.string.settings_cartel_is_already_the_assistant_select)
                } else {
                    note.ifBlank {
                        stringResource(R.string.settings_shows_the_system_confirmation_dialog)
                    }
                },
            value = "",
            focus = focus,
            onClick = {
                val activity = ctx as? android.app.Activity
                note =
                    if (activity != null) {
                        com.carteltv.tv.voice.AssistantRole
                            .claim(activity)
                    } else {
                        resources.getString(R.string.settings_this_option_is_not_available_here)
                    }
            },
        )
        val homeHeld =
            com.carteltv.tv.system.HomeRole
                .isHome(ctx)
        ValueRow(
            title = if (homeHeld) stringResource(R.string.settings_cartel_is_the_home_app) else stringResource(R.string.settings_set_cartel_as_the_home_app),
            desc = if (homeHeld) stringResource(R.string.settings_android_opens_cartel_when_you_press) else stringResource(R.string.settings_uses_androids_home_role_confirmation_instead),
            value = "",
            onClick = {
                val activity = ctx as? android.app.Activity
                note =
                    if (activity != null) {
                        com.carteltv.tv.system.HomeRole
                            .claim(activity)
                    } else {
                        resources.getString(R.string.settings_this_option_is_not_available_here)
                    }
            },
        )
        if (note.isNotBlank()) Caption(note)
        Caption(
            stringResource(R.string.settings_voice_works_with),
        )

        androidx.compose.runtime.LaunchedEffect(Unit) {
            com.carteltv.tv.voice.VoskModelManager
                .refresh(ctx)
        }
        val modelState = com.carteltv.tv.voice.VoskModelManager.state
        val modelProgress = com.carteltv.tv.voice.VoskModelManager.progress
        val modelDetail = com.carteltv.tv.voice.VoskModelManager.detail

        Section(stringResource(R.string.settings_offline_voice_recognition))
        Caption(stringResource(R.string.settings_fully_free_local_speech_to_text))
        ValueRow(
            title =
                when (modelState) {
                    com.carteltv.tv.voice.VoskModelManager.State.READY -> com.carteltv.tv.voice.VoskModelManager.INSTALLED_DETAIL
                    com.carteltv.tv.voice.VoskModelManager.State.DOWNLOADING -> stringResource(R.string.settings_downloading_offline_voice_model)
                    com.carteltv.tv.voice.VoskModelManager.State.ERROR -> stringResource(R.string.settings_offline_voice_model_error)
                    com.carteltv.tv.voice.VoskModelManager.State.NOT_INSTALLED -> stringResource(R.string.settings_download_offline_voice_model)
                },
            desc =
                when (modelState) {
                    com.carteltv.tv.voice.VoskModelManager.State.DOWNLOADING -> {
                        "${(modelProgress * 100).toInt()}% · ${modelDetail.ifBlank {
                            stringResource(R.string.settings_downloading, com.carteltv.tv.voice.VoskModelManager.MODEL_NAME)
                        }}"
                    }

                    com.carteltv.tv.voice.VoskModelManager.State.READY -> {
                        modelDetail.ifBlank {
                            stringResource(R.string.settings_english_model, com.carteltv.tv.voice.VoskModelManager.MODEL_NAME)
                        }
                    }

                    com.carteltv.tv.voice.VoskModelManager.State.ERROR -> {
                        modelDetail.ifBlank { stringResource(R.string.settings_download_failed) }
                    }

                    com.carteltv.tv.voice.VoskModelManager.State.NOT_INSTALLED -> {
                        stringResource(R.string.settings_downloads_40_mb_from_alphacephei_com, com.carteltv.tv.voice.VoskModelManager.MODEL_NAME)
                    }
                },
            value =
                when (modelState) {
                    com.carteltv.tv.voice.VoskModelManager.State.READY -> stringResource(R.string.settings_installed)
                    com.carteltv.tv.voice.VoskModelManager.State.DOWNLOADING -> "${(modelProgress * 100).toInt()}%"
                    com.carteltv.tv.voice.VoskModelManager.State.ERROR -> stringResource(R.string.catalog_retry)
                    com.carteltv.tv.voice.VoskModelManager.State.NOT_INSTALLED -> stringResource(R.string.settings_download)
                },
            onClick = {
                when (modelState) {
                    com.carteltv.tv.voice.VoskModelManager.State.DOWNLOADING -> {
                        com.carteltv.tv.voice.VoskModelManager
                            .cancelDownload(ctx)
                    }

                    com.carteltv.tv.voice.VoskModelManager.State.READY -> {
                        com.carteltv.tv.voice.VoskModelManager
                            .remove(ctx)
                    }

                    com.carteltv.tv.voice.VoskModelManager.State.ERROR,
                    com.carteltv.tv.voice.VoskModelManager.State.NOT_INSTALLED,
                    -> {
                        com.carteltv.tv.voice.VoskModelManager
                            .download(ctx)
                    }
                }
            },
        )
        if (modelState == com.carteltv.tv.voice.VoskModelManager.State.DOWNLOADING) {
            Caption(stringResource(R.string.settings_select_to_cancel_download))
        } else if (modelState == com.carteltv.tv.voice.VoskModelManager.State.READY) {
            Caption(stringResource(R.string.settings_select_to_remove_the_offline_model))
        }
    }
}

internal fun profilesPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        val faces = com.carteltv.tv.data.preferences.Profiles.state.value
        val profileCtx = androidx.compose.ui.platform.LocalContext.current
        val resources = androidx.compose.ui.platform.LocalResources.current
        var askOnBoot by remember { mutableStateOf(AppPreferences.askProfileOnBoot) }

        Section(stringResource(R.string.nav_profiles))
        if (faces.isEmpty()) {
            Caption(stringResource(R.string.settings_no_profiles_yet))
        }
        faces.forEach { p ->
            val isActive = p.id == com.carteltv.tv.data.preferences.Profiles.activeId
            ValueRow(
                title = "${p.name}${if (isActive) stringResource(R.string.settings_active_2) else ""}",
                desc =
                    listOfNotNull(
                        if (p.kids) stringResource(R.string.settings_restricted) else null,
                        if (p.dailyMinutes > 0) stringResource(R.string.settings_min_per_day, p.dailyMinutes) else null,
                        if (p.bedtimeStartMin >= 0) {
                            stringResource(R.string.settings_bedtime_02d_02d).format(p.bedtimeStartMin / 60, p.bedtimeStartMin % 60)
                        } else {
                            null
                        },
                        if (p.pinSha.isNotBlank()) stringResource(R.string.settings_locked) else null,
                    ).joinToString(" · ").ifBlank { stringResource(R.string.settings_no_restrictions) },
                value = if (isActive) stringResource(R.string.settings_active) else stringResource(R.string.settings_switch),
                focus = null,
            ) {
                if (!isActive) {
                    com.carteltv.tv.data.preferences.Profiles
                        .switch(p.id)
                }
            }
        }
        ValueRow(
            title = stringResource(R.string.settings_add_profile),
            desc = stringResource(R.string.settings_create_a_new_profile),
            value = stringResource(R.string.settings_add),
            focus = focus,
        ) {
            val n = faces.size + 1
            com.carteltv.tv.data.preferences.Profiles.add(
                resources.getString(R.string.settings_profile, n),
                com.carteltv.tv.data.preferences.Profiles.FACES[n % com.carteltv.tv.data.preferences.Profiles.FACES.size],
                kids = false,
            )
        }

        Section(stringResource(R.string.settings_startup))
        ToggleRow(
            title = stringResource(R.string.settings_prompt_at_startup),
            desc = stringResource(R.string.settings_show_the_profile_picker_when_the),
            value = askOnBoot,
            focus = null,
        ) {
            askOnBoot = !askOnBoot
            AppPreferences.askProfileOnBoot = askOnBoot
        }

        if (faces.isNotEmpty()) Section(stringResource(R.string.settings_profile_rules))
        faces.forEach { p ->
            Caption(p.name)
            val cur =
                com.carteltv.tv.data.preferences.Profiles
                    .byId(p.id) ?: return@forEach

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 34.dp, bottom = ThemeSpec.Space.xs),
            ) {
                com.carteltv.tv.data.preferences.Profiles.FACES.take(6).forEachIndexed { idx, e ->
                    val sel = cur.emoji == e
                    var focused by remember { mutableStateOf(false) }
                    val shape = RoundedCornerShape(ThemeSpec.Card.cornerSm)
                    Box(
                        modifier =
                            Modifier
                                .padding(end = ThemeSpec.Space.xs)
                                .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftIcon))
                                .clip(shape)
                                .background(
                                    when {
                                        sel -> ThemeSemantics.accent.copy(alpha = 0.24f)
                                        focused -> ThemeSemantics.surfaceFocus
                                        else -> ThemeSemantics.surfaceRest
                                    },
                                ).glassLight()
                                .focusRing(focused, shape, idle = if (sel) ThemeSemantics.accent else ThemeSemantics.hairline)
                                .onFocusChanged { focused = it.isFocused }
                                .clickableNoIndication {
                                    com.carteltv.tv.data.preferences.Profiles
                                        .update(cur.copy(emoji = e))
                                }.padding(horizontal = ThemeSpec.Space.sm, vertical = ThemeSpec.Space.xs),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            (idx + 1).toString(),
                            fontSize = ThemeSpec.Type.meta,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = ThemeSpec.Font.broadcast,
                            color = if (sel || focused) ThemeSemantics.textEmphatic else ThemeSemantics.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
            ValueRow(
                title = stringResource(R.string.settings_rename_profile),
                desc = cur.name,
                value = stringResource(R.string.settings_rename),
                focus = null,
            ) {
                TvDialogs.input(resources.getString(R.string.settings_rename_profile), initial = cur.name) { value ->
                    val n = value.trim()
                    if (n.isNotEmpty()) {
                        com.carteltv.tv.data.preferences.Profiles
                            .update(cur.copy(name = n))
                    }
                }
            }
            ToggleRow(
                title = stringResource(R.string.settings_restricted_profile),
                desc = stringResource(R.string.settings_applies_a_daily_time_limit_and),
                value = cur.kids,
                focus = null,
            ) {
                com.carteltv.tv.data.preferences.Profiles
                    .update(cur.copy(kids = !cur.kids))
            }
            if (cur.kids) {
                Caption(stringResource(R.string.settings_daily_time_limit))
                listOf(0 to stringResource(R.string.settings_unlimited), 30 to stringResource(R.string.settings_30_min), 60 to stringResource(R.string.settings_60_min), 90 to stringResource(R.string.settings_90_min), 120 to stringResource(R.string.settings_120_min)).forEach { (m, lbl) ->
                    ChoiceRow(
                        title = lbl,
                        selected = cur.dailyMinutes == m,
                        focus = null,
                    ) {
                        com.carteltv.tv.data.preferences.Profiles
                            .update(cur.copy(dailyMinutes = m))
                    }
                }
                Caption(stringResource(R.string.settings_bedtime))
                listOf(-1 to stringResource(R.string.settings_off_2), 1200 to "20:00", 1260 to "21:00", 1320 to "22:00", 1380 to "23:00").forEach { (mins, lbl) ->
                    ChoiceRow(
                        title = lbl,
                        selected = cur.bedtimeStartMin == mins,
                        focus = null,
                    ) {
                        com.carteltv.tv.data.preferences.Profiles
                            .update(cur.copy(bedtimeStartMin = mins))
                    }
                }
            }
            ToggleRow(
                title = stringResource(R.string.settings_profile_pin),
                desc =
                    if (cur.pinSha.isNotBlank()) {
                        stringResource(R.string.settings_a_pin_is_required_to_open)
                    } else {
                        stringResource(R.string.settings_no_pin_is_required_to_open)
                    },
                value = cur.pinSha.isNotBlank(),
                focus = null,
            ) {
                if (cur.pinSha.isNotBlank()) {
                    com.carteltv.tv.data.preferences.Profiles
                        .pinClear(cur.id)
                } else {
                    com.carteltv.tv.ui.settings.ProfilePinLatch.setId = cur.id
                }
            }
            val removeCtx = androidx.compose.ui.platform.LocalContext.current
            val resources = androidx.compose.ui.platform.LocalResources.current
            ValueRow(
                title = stringResource(R.string.settings_remove_profile),
                desc = stringResource(R.string.settings_delete_this_profile_and_its_usage),
                value = stringResource(R.string.settings_remove_2),
                focus = null,
            ) {
                TvDialogs.confirm(
                    resources.getString(R.string.settings_remove, cur.name),
                    message = resources.getString(R.string.settings_this_deletes_the_profile_and_its),
                    confirmLabel = resources.getString(R.string.settings_remove_2),
                    destructive = true,
                ) {
                    com.carteltv.tv.data.preferences.Profiles
                        .remove(cur.id)
                }
            }
        }
    }
}
