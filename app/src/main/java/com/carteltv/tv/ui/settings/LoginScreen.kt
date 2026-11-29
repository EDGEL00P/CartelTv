package com.carteltv.tv.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.companion.PhoneCompanionServer
import com.carteltv.tv.ui.components.LocalPhonePill
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.provider.Provider
import com.carteltv.tv.data.provider.ProviderEdit
import com.carteltv.tv.data.provider.ProviderType
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.ui.catalog.ActionButton
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableNoIndication
import com.carteltv.tv.ui.nav.ScreenScaffold
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.controlSurface
import com.carteltv.tv.ui.theme.enterScene
import com.carteltv.tv.ui.theme.glassPane
import kotlinx.coroutines.launch

/** One source per step: pick the kind once, then fill in only the fields that kind actually needs. */
enum class LoginStage { CHOOSE_TYPE, FORM, SIGNING_IN }

/** The sign-in fields' own measure (460) plus the pane padding, so fields and the action line up. */
private val FORM_WIDTH = 460.dp + ThemeSpec.Space.xl * 2

// Example endpoints shown as field hints. Kept as one-line constants so the bughunt ignore stays on
// the same line as the literal (a formatter reflows inline comments off a wrapped when-branch otherwise).
private const val HINT_XTREAM = "http://example.com:8080" // bughunt:ignore kt-cleartext-http
private const val HINT_M3U = "http://example.com/playlist.m3u" // bughunt:ignore kt-cleartext-http
private const val HINT_STALKER = "http://example.com/c/" // bughunt:ignore kt-cleartext-http

/** Plain-language explanation of each source, shown on the picker and as field hints. */
@StringRes
private fun ProviderType.pickHint(): Int =
    when (this) {
        ProviderType.XTREAM -> R.string.settings_server_link_username_and_password_from
        ProviderType.M3U -> R.string.settings_a_playlist_link_you_paste_in
        ProviderType.STALKER -> R.string.settings_portal_link_and_the_mac_address
    }

/** The first thing still missing, in the user's words — never a silent greyed-out button. */
@StringRes
internal fun missingField(
    type: ProviderType,
    host: String,
    user: String,
    pass: String,
): Int? =
    when {
        host.isBlank() -> {
            when (type) {
                ProviderType.XTREAM -> R.string.settings_a_server_link
                ProviderType.M3U -> R.string.settings_a_playlist_link
                ProviderType.STALKER -> R.string.settings_a_portal_link
            }
        }

        type == ProviderType.XTREAM && user.isBlank() -> {
            R.string.settings_a_username
        }

        type == ProviderType.XTREAM && pass.isBlank() -> {
            R.string.settings_a_password
        }

        type == ProviderType.STALKER && user.isBlank() -> {
            R.string.settings_the_mac_address
        }

        else -> {
            null
        }
    }

@Composable
fun LoginScreen(onLoggedIn: () -> Unit) {
    val editing = remember { ProviderEdit.targetId?.let { AppPreferences.provider(it) } }
    val saved = remember { AppPreferences.credentials }
    // null means "nobody chose a source yet" — show the picker step. A caller that already picked
    // one (the old provider menu, or a phone hand-off) goes straight to the form with that choice.
    val presetType = remember { ProviderEdit.newType }
    val typeState = remember { mutableStateOf(editing?.kind ?: presetType ?: ProviderType.XTREAM) }
    val type = typeState.value
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var host by remember { mutableStateOf(editing?.host ?: "") }
    var user by remember { mutableStateOf(editing?.user ?: "") }
    var pass by remember { mutableStateOf(editing?.pass ?: "") }
    val ready =
        when (type) {
            ProviderType.XTREAM -> host.isNotBlank() && user.isNotBlank() && pass.isNotBlank()
            ProviderType.M3U -> host.trim().isNotBlank()
            ProviderType.STALKER -> host.isNotBlank() && user.isNotBlank()
        }
    var error by remember { mutableStateOf<String?>(null) }
    var stage by remember {
        mutableStateOf(if (editing == null && presetType == null) LoginStage.CHOOSE_TYPE else LoginStage.FORM)
    }
    val scope = rememberCoroutineScope()
    val firstFocus = remember { FocusRequester() }
    val firstSourceFocus = remember { FocusRequester() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current

    var phoneUrl by remember { mutableStateOf<String?>(null) }

    ScreenScaffold {
        Box(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = ThemeSpec.Safe.horizontal, vertical = ThemeSpec.Safe.vertical),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xl, Alignment.CenterHorizontally),
            ) {
                if (stage == LoginStage.CHOOSE_TYPE) {
                    ChooseSourceCard(
                        modifier = Modifier.enterScene(),
                        firstFocus = firstSourceFocus,
                    ) { chosen ->
                        typeState.value = chosen
                        stage = LoginStage.FORM
                    }
                } else {
                    // The phone panel beside the form is this screen's one QR.
                    CompositionLocalProvider(LocalPhonePill provides false) {
                        LoginFormCard(
                            modifier = Modifier.enterScene(),
                            editingName = editing?.name,
                            stepCaption =
                                when {
                                    editing != null -> stringResource(R.string.settings_change_the_details_of_your_source)
                                    presetType != null -> stringResource(R.string.settings_connect_your_source)
                                    else -> stringResource(R.string.settings_step_2_of_2_sign_in)
                                },
                            type = type,
                            ready = ready,
                            stage = stage,
                            error = error,
                            name = name,
                            host = host,
                            user = user,
                            pass = pass,
                            firstFocus = firstFocus,
                            onBackToTypes = {
                                error = null
                                stage = LoginStage.CHOOSE_TYPE
                            },
                            onName = { name = it },
                            onHost = { host = it },
                            onUser = { user = it },
                            onPass = { pass = it },
                            onConnect = {
                                if (!ready) {
                                    TransientStatus.show(resources.getString(R.string.settings_add_to_connect, missingField(type, host, user, pass)?.let(ctx::getString).orEmpty()))
                                    return@LoginFormCard
                                }
                                stage = LoginStage.SIGNING_IN
                                error = null
                                scope.launch {
                                    try {
                                        val cleanHost = ProviderSession.normalizeHost(host)
                                        val base = editing ?: Provider(Provider.newId(), "", cleanHost, "", "", type.name)
                                        val p =
                                            base.copy(
                                                name = name.trim().ifBlank { Provider.hostLabel(cleanHost) },
                                                host = cleanHost,
                                                user =
                                                    if (type ==
                                                        ProviderType.M3U
                                                    ) {
                                                        ""
                                                    } else {
                                                        user.trim().let {
                                                            if (type ==
                                                                ProviderType.STALKER
                                                            ) {
                                                                it.uppercase()
                                                            } else {
                                                                it
                                                            }
                                                        }
                                                    },
                                                pass = if (type == ProviderType.XTREAM) pass else "",
                                            )
                                        val (client, health) = ProviderSession.verify(p)
                                        AppPreferences.upsertProvider(p)
                                        AppPreferences.setProviderHealth(p.id, health)
                                        if (editing == null) AppPreferences.activeProviderId = p.id
                                        if (AppPreferences.activeProviderId == p.id) ProviderSession.reload()
                                        onLoggedIn()
                                    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                                        throw e
                                    } catch (t: Throwable) {
                                        error = resources.getString(R.string.settings_could_not_sign_in, t.message ?: t.javaClass.simpleName)
                                        stage = LoginStage.FORM
                                    }
                                }
                            },
                        )
                    }
                }
                Column(
                    Modifier.enterScene(delayMs = ThemeSpec.Motion.STAGGER),
                    verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
                ) {
                    BrandLockup()
                    PhonePanel(phoneUrl)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        PhoneCompanionServer.start(ctx)
        repeat(8) {
            phoneUrl = PhoneCompanionServer.activeUrl(ctx)
            if (phoneUrl != null) return@LaunchedEffect
            kotlinx.coroutines.delay(1000)
        }
    }

    // D-pad starts on the first control of whichever step is showing; no pointer or side button needed.
    LaunchedEffect(stage, saved) {
        when (stage) {
            LoginStage.CHOOSE_TYPE -> suspendRunCatching { firstSourceFocus.awaitFocus() }
            LoginStage.FORM -> suspendRunCatching { firstFocus.awaitFocus() }
            LoginStage.SIGNING_IN -> Unit
        }
    }

    LaunchedEffect(stage) {
        if (stage == LoginStage.FORM) {
            kotlinx.coroutines.delay(2000)
            var lastSeen = AppPreferences.credentials
            while (stage == LoginStage.FORM) {
                kotlinx.coroutines.delay(1500)
                // The companion server doesn't have an Xtream endpoint yet, so we check AppPreferences
                val fresh = AppPreferences.credentials
                if (fresh != null && fresh != lastSeen) {
                    lastSeen = fresh
                    PhoneCompanionServer.stop()
                    stage = LoginStage.SIGNING_IN
                    scope.launch {
                        try {
                            ProviderSession.verify(fresh.host, fresh.user, fresh.pass)
                            ProviderSession.reload()
                            onLoggedIn()
                        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            error = resources.getString(R.string.settings_could_not_sign_in, t.message ?: t.javaClass.simpleName)
                            stage = LoginStage.FORM
                        }
                    }
                    break
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            ProviderEdit.clear()
            PhoneCompanionServer.stop()
        }
    }
}

/**
 * Step 1: one vertical list of large, D-pad-first choices. A stacked list keeps focus movement
 * predictable on a minimal remote — down goes to the next source, centre picks it.
 */
@Composable
private fun ChooseSourceCard(
    modifier: Modifier = Modifier,
    firstFocus: FocusRequester,
    onPick: (ProviderType) -> Unit,
) {
    Column(
        modifier
            .width(FORM_WIDTH)
            .glassPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
            .verticalScroll(rememberScrollState())
            .padding(ThemeSpec.Space.xl),
    ) {
        Text(
            stringResource(R.string.settings_set_up_iptv),
            fontSize = ThemeSpec.Type.titleL,
            fontFamily = ThemeSpec.Font.display,
            fontWeight = FontWeight.Bold,
            letterSpacing = ThemeSpec.Type.trackHeadline,
            color = ThemeSemantics.textEmphatic,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(ThemeSpec.Space.xs))
        Text(
            stringResource(R.string.settings_step_1_of_2_choose_your),
            fontSize = ThemeSpec.Type.meta,
            color = ThemeSemantics.textSecondary,
        )
        Spacer(Modifier.height(ThemeSpec.Space.lg))
        ProviderType.entries.forEachIndexed { i, pt ->
            SourceChoiceButton(
                label = pt.label,
                description = stringResource(pt.pickHint()),
                modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
            ) { onPick(pt) }
            Spacer(Modifier.height(ThemeSpec.Space.cozy))
        }
        Spacer(Modifier.height(ThemeSpec.Space.md))
        Text(
            stringResource(R.string.settings_you_can_change_the_source_later),
            fontSize = ThemeSpec.Type.meta,
            color = ThemeSemantics.textSecondary,
        )
    }
}

@Composable
private fun SourceChoiceButton(
    label: String,
    description: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxWidth()
            .controlSurface(focused)
            .onFocusChanged { focused = it.isFocused }
            .clickableNoIndication(onClick = onClick)
            .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.cozy),
    ) {
        Text(
            label,
            fontSize = ThemeSpec.Type.body,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.controlInk(focused, false),
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(ThemeSpec.Space.xs))
        Text(
            description,
            fontSize = ThemeSpec.Type.meta,
            color = ThemeSemantics.textSecondary,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}

/**
 * The sign-in form as a single floating glass pane: a brand lockup, a read-only summary of the
 * chosen source, the fields that source needs and one always-reachable action. The whole column
 * scrolls inside the pane so a four-field Xtream form stays reachable on a 540dp stage.
 */
@Composable
private fun LoginFormCard(
    modifier: Modifier = Modifier,
    editingName: String?,
    stepCaption: String,
    type: ProviderType,
    ready: Boolean,
    stage: LoginStage,
    error: String?,
    name: String,
    host: String,
    user: String,
    pass: String,
    firstFocus: FocusRequester,
    onBackToTypes: () -> Unit,
    onName: (String) -> Unit,
    onHost: (String) -> Unit,
    onUser: (String) -> Unit,
    onPass: (String) -> Unit,
    onConnect: () -> Unit,
) {
    val shape = RoundedCornerShape(ThemeSpec.Card.cornerLg)
    val scroll = rememberScrollState()
    Column(
        modifier
            .width(FORM_WIDTH)
            .glassPane(shape)
            .verticalScroll(scroll)
            .padding(ThemeSpec.Space.xl),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                Text(
                    if (editingName != null) stringResource(R.string.settings_edit, editingName) else stringResource(R.string.settings_add_a_provider),
                    fontSize = ThemeSpec.Type.titleL,
                    fontFamily = ThemeSpec.Font.display,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                    color = ThemeSemantics.textEmphatic,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Text(
                    stepCaption,
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.textSecondary,
                )
            }
            // The source is chosen once on the previous step; "Change source" is the only way back.
            if (stage == LoginStage.FORM) {
                ActionButton(stringResource(R.string.settings_change_source), filled = false) { onBackToTypes() }
            }
        }
        Spacer(Modifier.height(ThemeSpec.Space.sm))
        Text(
            "${type.label} · ${stringResource(type.pickHint())}",
            fontSize = ThemeSpec.Type.meta,
            color = ThemeSemantics.textSecondary,
            maxLines = 2,
        )
        Spacer(Modifier.height(ThemeSpec.Space.md))

        when (stage) {
            LoginStage.CHOOSE_TYPE -> {
                Unit
            }

            // the picker card replaces this one; branch kept for exhaustiveness
            LoginStage.FORM -> {
                CredentialInputField(
                    label =
                        androidx.compose.ui.res
                            .stringResource(com.carteltv.tv.R.string.login_name),
                    value = name,
                    placeholder =
                        androidx.compose.ui.res
                            .stringResource(com.carteltv.tv.R.string.login_name_hint),
                    focusRequester = firstFocus,
                ) { onName(it) }
                Spacer(Modifier.height(ThemeSpec.Space.md))
                CredentialInputField(
                    label =
                        when (type) {
                            ProviderType.XTREAM -> {
                                androidx.compose.ui.res
                                    .stringResource(com.carteltv.tv.R.string.login_server_url)
                            }

                            ProviderType.M3U -> {
                                androidx.compose.ui.res
                                    .stringResource(com.carteltv.tv.R.string.login_playlist_url)
                            }

                            ProviderType.STALKER -> {
                                androidx.compose.ui.res
                                    .stringResource(com.carteltv.tv.R.string.login_portal_url)
                            }
                        },
                    value = host,
                    placeholder =
                        when (type) {
                            ProviderType.XTREAM -> HINT_XTREAM
                            ProviderType.M3U -> HINT_M3U
                            ProviderType.STALKER -> HINT_STALKER
                        },
                ) { onHost(it) }
                if (type == ProviderType.XTREAM) {
                    Spacer(Modifier.height(ThemeSpec.Space.md))
                    Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                        Box(Modifier.weight(1f)) {
                            CredentialInputField(
                                label = stringResource(R.string.login_username),
                                value = user,
                                placeholder = stringResource(R.string.login_username_hint),
                            ) { onUser(it) }
                        }
                        Box(Modifier.weight(1f)) {
                            CredentialInputField(
                                label = stringResource(R.string.login_password),
                                value = pass,
                                placeholder = stringResource(R.string.login_password_hint),
                                password = true,
                            ) { onPass(it) }
                        }
                    }
                }
                if (type == ProviderType.STALKER) {
                    Spacer(Modifier.height(ThemeSpec.Space.md))
                    CredentialInputField(
                        label =
                            androidx.compose.ui.res
                                .stringResource(com.carteltv.tv.R.string.login_mac_address),
                        value = user,
                        placeholder = "00:1A:79:12:34:56",
                    ) { onUser(it) }
                }
                Spacer(Modifier.height(ThemeSpec.Space.lg))

                // Always the filled primary action: a greyed-out CTA reads as broken on a TV remote.
                // If something is missing, pressing it says exactly what — no hidden disabled state.
                ActionButton(stringResource(R.string.settings_test_and_save), filled = true, modifier = Modifier.fillMaxWidth()) { onConnect() }

                val missing = missingField(type, host, user, pass)
                if (missing != null) {
                    Spacer(Modifier.height(ThemeSpec.Space.md))
                    Text(
                        stringResource(R.string.settings_still_needed, stringResource(missing)),
                        color = ThemeSemantics.textSecondary,
                        fontSize = ThemeSpec.Type.meta,
                    )
                }
                error?.let {
                    Spacer(Modifier.height(ThemeSpec.Space.md))
                    Text(it, color = ThemeSemantics.danger, fontSize = ThemeSpec.Type.meta, maxLines = 3)
                }
            }

            LoginStage.SIGNING_IN -> {
                // The phone panel shares this stage and the house six-row skeleton would neither fit under the
                // masthead nor sit clear of it, so the compact loader stays, in the PageStateViews voice.
                Text(
                    androidx.compose.ui.res
                        .stringResource(com.carteltv.tv.R.string.login_signing_in),
                    fontSize = ThemeSpec.Type.body,
                    fontWeight = FontWeight.Bold,
                    color = ThemeSemantics.textEmphatic,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Brand mark + wordmark: an accent glyph tile beside the product name and a one-line promise. */
@Composable
private fun BrandLockup() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                .background(ThemeSemantics.accent),
            contentAlignment = Alignment.Center,
        ) {
            PhosphorIcon(com.carteltv.tv.R.drawable.ph_broadcast, ThemeSemantics.textInverse, 24.dp)
        }
        Spacer(Modifier.width(ThemeSpec.Space.md))
        Column {
            Text(
                "CartelTV",
                fontSize = ThemeSpec.Type.title,
                fontFamily = ThemeSpec.Font.display,
                fontWeight = FontWeight.Bold,
                letterSpacing = ThemeSpec.Type.trackHeadline,
                color = ThemeSemantics.textEmphatic,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.settings_live_tv_films_sports),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

/** The phone panel is sized to its QR code and caption; wider would crowd the sign-in form it sits beside. */
private val PHONE_PANEL_WIDTH = 300.dp

@Composable
private fun PhonePanel(url: String?) {
    Column(
        Modifier
            .width(PHONE_PANEL_WIDTH)
            .glassPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
            .padding(ThemeSpec.Space.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PhosphorIcon(com.carteltv.tv.R.drawable.ph_monitor_play, ThemeSemantics.accent, 20.dp)
            Spacer(Modifier.width(ThemeSpec.Space.sm))
            Text(
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.login_type_from_phone),
                fontSize = ThemeSpec.Type.title,
                color = ThemeSemantics.textEmphatic,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(ThemeSpec.Space.sm))
        Text(
            stringResource(R.string.settings_scan_the_qr_code_with_your),
            fontSize = ThemeSpec.Type.meta,
            color = ThemeSemantics.textSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(ThemeSpec.Space.lg))
        if (url != null) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                    .background(Color.White)
                    .padding(ThemeSpec.Space.sm),
            ) {
                // The panel promises typing, so the scan lands on the page's Type tab.
                QrCode(text = "$url&m=type", cellSize = 5.dp)
            }
            Spacer(Modifier.height(ThemeSpec.Space.md))
            Text(
                url,
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.accent,
                textAlign = TextAlign.Center,
                // Whole, so it can be typed by hand where the code cannot be scanned.
                maxLines = 3,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        } else {
            Text(
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.common_connecting),
                fontSize = ThemeSpec.Type.meta,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}
