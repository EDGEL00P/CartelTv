package com.carteltv.tv.ui.settings

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.Profiles
import com.carteltv.tv.system.HomeRole
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.TvTextField
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.theme.*
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.voice.AssistantRole

/** Face chips sit under the row text column, not the pane edge. */
private val FaceRowInset = 34.dp

internal fun assistantPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        val ctx = LocalContext.current
        val resources = LocalResources.current
        val held = AssistantRole.isAssistant(ctx)
        var note by remember { mutableStateOf("") }

        Section(stringResource(R.string.settings_assistant))
        ValueRow(
            title =
                if (held) {
                    stringResource(
                        R.string.settings_cartel_is_the_tv_assistant,
                    )
                } else {
                    stringResource(R.string.settings_use_the_remote_mic_button_with)
                },
            desc = stringResource(R.string.settings_the_mic_button_on_the_shield),
            value = "",
            onClick = {},
        )
        ValueRow(
            title =
                if (held) {
                    stringResource(
                        R.string.settings_set_up_the_assistant_again,
                    )
                } else {
                    stringResource(R.string.settings_set_cartel_as_the_assistant)
                },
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
                val activity = ctx as? Activity
                note =
                    if (activity != null) {
                        AssistantRole.claim(activity)
                    } else {
                        resources.getString(R.string.settings_this_option_is_not_available_here)
                    }
            },
        )
        var aiOpen by remember { mutableStateOf(false) }
        var aiTick by remember { mutableIntStateOf(0) }
        val hasAiKey = remember(aiTick) { AppPreferences.general.aiKey.isNotBlank() }
        ValueRow(
            title = stringResource(R.string.settings_google_ai_key),
            desc = stringResource(R.string.settings_gemini_answers_questions_leave_empty_for_the_free_keyless_models),
            value = if (hasAiKey) stringResource(R.string.settings_edit_2) else stringResource(R.string.settings_add),
            focus = null,
        ) { aiOpen = !aiOpen }
        if (aiOpen) {
            val key = rememberTextFieldState(AppPreferences.general.aiKey)
            val field = remember { FocusRequester() }
            LaunchedEffect(Unit) { field.tryFocus() }
            TvTextField(
                state = key,
                modifier =
                    Modifier
                        .padding(start = FaceRowInset, bottom = ThemeSpec.Space.sm)
                        .widthIn(max = 420.dp),
                requester = field,
                label = stringResource(R.string.settings_google_ai_key),
                phoneLabel = stringResource(R.string.settings_google_ai_key),
            )
            Row(
                Modifier.padding(start = FaceRowInset, bottom = ThemeSpec.Space.sm),
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy),
            ) {
                ActionButton(stringResource(R.string.common_save), filled = key.text.isNotBlank()) {
                    AppPreferences.general.aiKey = key.text.toString()
                    aiTick++
                    aiOpen = false
                }
                if (hasAiKey) {
                    ActionButton(stringResource(R.string.settings_clear), filled = false) {
                        AppPreferences.general.aiKey = ""
                        key.clearText()
                        aiTick++
                    }
                }
            }
        }
        val homeHeld = HomeRole.isHome(ctx)
        ValueRow(
            title =
                if (homeHeld) {
                    stringResource(
                        R.string.settings_cartel_is_the_home_app,
                    )
                } else {
                    stringResource(R.string.settings_set_cartel_as_the_home_app)
                },
            desc =
                if (homeHeld) {
                    stringResource(
                        R.string.settings_android_opens_cartel_when_you_press,
                    )
                } else {
                    stringResource(R.string.settings_uses_androids_home_role_confirmation_instead)
                },
            value = "",
            onClick = {
                val activity = ctx as? Activity
                note =
                    if (activity != null) {
                        HomeRole.claim(activity)
                    } else {
                        resources.getString(R.string.settings_this_option_is_not_available_here)
                    }
            },
        )
        if (note.isNotBlank()) Caption(note)
        Caption(
            stringResource(R.string.settings_voice_works_with),
        )
    }
}

internal fun profilesPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        val faces = Profiles.state.value
        val resources = LocalResources.current
        var askOnBoot by remember { mutableStateOf(AppPreferences.general.askProfileOnBoot) }

        Section(stringResource(R.string.nav_profiles))
        if (faces.isEmpty()) {
            Caption(stringResource(R.string.settings_no_profiles_yet))
        }
        faces.forEach { p ->
            val isActive = p.id == Profiles.activeId
            ValueRow(
                title = p.name,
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
                    Profiles.switch(p.id)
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
            Profiles.add(
                resources.getString(R.string.settings_profile, n),
                Profiles.FACES[n % Profiles.FACES.size],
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
            AppPreferences.general.askProfileOnBoot = askOnBoot
        }

        if (faces.isNotEmpty()) Section(stringResource(R.string.settings_profile_rules))
        faces.forEach { p ->
            Caption(p.name)
            val cur = Profiles.byId(p.id) ?: return@forEach

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = FaceRowInset, bottom = ThemeSpec.Space.xs),
            ) {
                Profiles.FACES.take(6).forEachIndexed { idx, e ->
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
                                ).focusRing(focused, shape, idle = if (sel) ThemeSemantics.accent else ThemeSemantics.hairline)
                                .onFocusChanged { focused = it.isFocused }
                                .clickableTv {
                                    Profiles.update(cur.copy(emoji = e))
                                }.padding(horizontal = ThemeSpec.Space.sm, vertical = ThemeSpec.Space.xs),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            e,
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
                        Profiles.update(cur.copy(name = n))
                    }
                }
            }
            ToggleRow(
                title = stringResource(R.string.settings_restricted_profile),
                desc = stringResource(R.string.settings_applies_a_daily_time_limit_and),
                value = cur.kids,
                focus = null,
            ) {
                Profiles.update(cur.copy(kids = !cur.kids))
            }
            if (cur.kids) {
                Caption(stringResource(R.string.settings_daily_time_limit))
                listOf(
                    0 to stringResource(R.string.settings_unlimited),
                    30 to stringResource(R.string.settings_30_min),
                    60 to stringResource(R.string.settings_60_min),
                    90 to stringResource(R.string.settings_90_min),
                    120 to stringResource(R.string.settings_120_min),
                ).forEach { (m, lbl) ->
                    ChoiceRow(
                        title = lbl,
                        selected = cur.dailyMinutes == m,
                        focus = null,
                    ) {
                        Profiles.update(cur.copy(dailyMinutes = m))
                    }
                }
                Caption(stringResource(R.string.settings_bedtime))
                listOf(
                    -1 to stringResource(R.string.settings_off_2),
                    1200 to "20:00",
                    1260 to "21:00",
                    1320 to "22:00",
                    1380 to "23:00",
                ).forEach { (mins, lbl) ->
                    ChoiceRow(
                        title = lbl,
                        selected = cur.bedtimeStartMin == mins,
                        focus = null,
                    ) {
                        Profiles.update(cur.copy(bedtimeStartMin = mins))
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
                    Profiles.pinClear(cur.id)
                } else {
                    ProfilePinLatch.setId = cur.id
                }
            }
            val resources = LocalResources.current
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
                    Profiles.remove(cur.id)
                }
            }
        }
    }
}
