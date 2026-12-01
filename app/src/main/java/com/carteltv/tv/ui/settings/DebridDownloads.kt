package com.carteltv.tv.ui.settings
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.debrid.RealDebridAuth
import com.carteltv.tv.data.debrid.RealDebridClient
import com.carteltv.tv.data.debrid.TorboxClient
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.FilterChip
import com.carteltv.tv.ui.components.PageError
import com.carteltv.tv.ui.components.PageLoading
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.TvTextField
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.listRow
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.theme.*
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Key entry measure: the dialog width, so the field reads as a form line and not as one grid cell. */
private val TOKEN_FIELD_WIDTH = 680.dp

sealed interface CloudDownloadState {
    data object Empty : CloudDownloadState

    data object Loading : CloudDownloadState

    data class Ready(
        val rows: List<CloudDownloadRow>,
    ) : CloudDownloadState

    data object Failed : CloudDownloadState
}

data class CloudDownloadRow(
    val id: String, // provider-qualified
    val name: String,
    val sizeGb: Double,
    val ready: Boolean,
    val progress: Double,
    val statusLabel: String,
    val play: suspend () -> String?, // returns stream URL
)

@Composable
fun DebridDownloads() {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    var provider by remember { mutableStateOf(if (AppPreferences.debrid.debridProvider == "tb") "tb" else "rd") }
    var usenet by remember { mutableStateOf(AppPreferences.debrid.usenetEnabled) }
    var rdToken by remember { mutableStateOf(AppPreferences.debrid.debridToken) }
    var tbToken by remember { mutableStateOf(AppPreferences.debrid.torboxToken) }
    var tokenRevision by remember { mutableIntStateOf(0) }
    var rdPairing by remember { mutableStateOf(false) }
    var tbPairing by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf<CloudDownloadState>(CloudDownloadState.Empty) }
    var accountLine by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val providerFocus = remember { FocusRequester() }
    val keyFocus = remember { FocusRequester() }
    val providerName = if (provider == "rd") "Real-Debrid" else "Torbox"

    suspend fun loadLocker() {
        state = CloudDownloadState.Loading
        try {
            if (provider == "rd") {
                RealDebridAuth.ensureFreshOrKeep()
                val c = RealDebridClient(AppPreferences.debrid.debridToken)
                val u = c.user()
                accountLine =
                    "${u.username} · ${if (u.isPremium) {
                        resources.getString(
                            R.string.settings_premium,
                        )
                    } else {
                        resources.getString(R.string.settings_standard)
                    }}"
                val ts = c.torrents().sortedByDescending { it.ended ?: "" }
                state =
                    CloudDownloadState.Ready(
                        ts.map { t ->
                            CloudDownloadRow(
                                id = "rd_${t.id}",
                                name = t.name ?: t.filename,
                                sizeGb = t.bytes / 1e9,
                                ready = t.status == "downloaded" && t.links.isNotEmpty(),
                                progress = t.progress,
                                statusLabel = t.status,
                                play = { t.streamLink()?.let { c.unrestrict(it)?.download } },
                            )
                        },
                    )
            } else {
                val c = TorboxClient(AppPreferences.debrid.torboxToken)
                val u = c.user()
                accountLine =
                    listOfNotNull(
                        u.email,
                        resources.getString(if (u.isPremium) R.string.settings_premium else R.string.settings_standard),
                    ).joinToString(" · ")
                val ts = c.myList()
                state =
                    CloudDownloadState.Ready(
                        ts.map { t ->
                            CloudDownloadRow(
                                id = "tb_${t.id}",
                                name = t.name,
                                sizeGb = t.size / 1e9,
                                ready = t.downloadFinished,
                                progress = t.progress,
                                statusLabel = t.downloadState,
                                play = { c.bestLink(t) },
                            )
                        },
                    )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state = CloudDownloadState.Failed
            accountLine = null
        }
    }

    val savedRd = remember(tokenRevision) { AppPreferences.debrid.debridToken }
    val savedTb = remember(tokenRevision) { AppPreferences.debrid.torboxToken }

    LaunchedEffect(provider, savedRd, savedTb) {
        val ok = if (provider == "rd") savedRd.isNotBlank() else savedTb.isNotBlank()
        if (ok) {
            loadLocker()
        } else {
            state = CloudDownloadState.Empty
            accountLine = null
        }
    }
    val hasToken = if (provider == "rd") savedRd.isNotBlank() else savedTb.isNotBlank()
    val linking = (provider == "rd" && rdPairing) || (provider == "tb" && tbPairing)
    // The pairing panel focuses itself; otherwise the key form while there is no key, then the provider row.
    LaunchedEffect(provider, hasToken, linking) {
        when {
            linking -> {}

            hasToken -> {
                providerFocus.awaitFocus()
            }

            else -> {
                focus.awaitFocus()
            }
        }
    }

    // Two-column grid: the downloads are the only list; the switch, token entry and status lines span both columns.
    val fullSpan: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = ThemeSpec.Space.margin, end = ThemeSpec.Safe.horizontal, bottom = ThemeSpec.Space.margin),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        item(span = fullSpan) {
            Row(
                Modifier.padding(vertical = ThemeSpec.Space.md),
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    "Real-Debrid",
                    provider == "rd",
                    modifier = if (provider == "rd") Modifier.focusRequester(providerFocus) else Modifier,
                ) {
                    provider = "rd"
                    AppPreferences.debrid.debridProvider = "rd"
                }
                FilterChip(
                    "Torbox",
                    provider == "tb",
                    modifier = if (provider == "tb") Modifier.focusRequester(providerFocus) else Modifier,
                ) {
                    provider = "tb"
                    AppPreferences.debrid.debridProvider = "tb"
                }
                FilterChip(
                    stringResource(R.string.settings_usenet_search),
                    usenet,
                ) {
                    usenet = !usenet
                    AppPreferences.debrid.usenetEnabled = usenet
                }
                Spacer(Modifier.weight(1f))
                accountLine?.let {
                    Text(
                        it,
                        fontSize = ThemeSpec.Type.meta,
                        color = ThemeSemantics.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(ThemeSpec.Space.md))
                    var autoBusy by remember { mutableStateOf(false) }
                    ActionButton(
                        if (autoBusy) stringResource(R.string.settings_resolving) else stringResource(R.string.settings_play_all),
                        filled = !autoBusy,
                    ) {
                        if (autoBusy) return@ActionButton
                        autoBusy = true
                        scope.launch {
                            val ready = (state as? CloudDownloadState.Ready)?.rows?.filter { it.ready }.orEmpty()
                            // The first ready download that resolves plays; the rest are only tried when it does not.
                            val found =
                                ready.firstNotNullOfOrNull { candidate ->
                                    suspendRunCatching { candidate.play() }.getOrNull()?.let { candidate to it }
                                }
                            when {
                                ready.isEmpty() -> TransientStatus.show(resources.getString(R.string.settings_no_downloads_are_ready_yet))
                                found == null -> TransientStatus.show(resources.getString(R.string.settings_no_source_was_found_for_any))
                                else -> AppLauncher.player(ctx, found.second, found.first.name, "debrid:${found.first.id}")
                            }
                            autoBusy = false
                        }
                    }
                    Spacer(Modifier.width(ThemeSpec.Space.sm))
                    ActionButton(stringResource(R.string.settings_refresh), filled = false) { scope.launch { loadLocker() } }
                    Spacer(Modifier.width(ThemeSpec.Space.sm))
                }
                // A key that no longer loads still has to be removable.
                if (hasToken) {
                    ActionButton(stringResource(R.string.settings_disconnect), filled = false) {
                        if (provider ==
                            "rd"
                        ) {
                            AppPreferences.debrid.debridToken = ""
                            AppPreferences.debrid.debridOauth = null
                            rdToken = ""
                        } else {
                            AppPreferences.debrid.torboxToken =
                                ""
                            tbToken = ""
                        }
                        tokenRevision++
                        state = CloudDownloadState.Empty
                        accountLine = null
                    }
                }
            }
        }

        when {
            (provider == "rd" && savedRd.isBlank()) ||
                (provider == "tb" && savedTb.isBlank()) -> {
                item(span = fullSpan) {
                    Column {
                        Text(
                            if (provider == "rd") {
                                stringResource(R.string.settings_real_debrid_api_key_real_debrid)
                            } else {
                                stringResource(R.string.settings_torbox_api_key_torbox_app_settings)
                            },
                            fontSize = ThemeSpec.Type.meta,
                            color = ThemeSemantics.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(ThemeSpec.Space.cozy))
                        if (provider == "rd" && rdPairing) {
                            RealDebridPairPanel(
                                onLinked = {
                                    rdPairing = false
                                    rdToken = AppPreferences.debrid.debridToken
                                    tokenRevision++
                                },
                                onCancel = { rdPairing = false },
                            )
                            return@Column
                        }
                        if (provider == "tb" && tbPairing) {
                            TorboxPairPanel(
                                onLinked = {
                                    tbPairing = false
                                    tbToken = AppPreferences.debrid.torboxToken
                                    tokenRevision++
                                },
                                onCancel = { tbPairing = false },
                            )
                            return@Column
                        }
                        ActionButton(
                            stringResource(R.string.settings_link_with_phone),
                            filled = true,
                            modifier = Modifier.focusRequester(focus),
                        ) {
                            if (provider == "rd") rdPairing = true else tbPairing = true
                        }
                        Spacer(Modifier.height(ThemeSpec.Space.cozy))
                        Text(
                            stringResource(R.string.settings_or_paste_a_key),
                            fontSize = ThemeSpec.Type.label,
                            color = ThemeSemantics.textSecondary,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(ThemeSpec.Space.xs))
                        val typedKey = if (provider == "rd") rdToken else tbToken
                        TokenField(
                            value = typedKey,
                            phoneLabel =
                                stringResource(
                                    if (provider ==
                                        "rd"
                                    ) {
                                        R.string.phone_real_debrid_key
                                    } else {
                                        R.string.phone_torbox_key
                                    },
                                ),
                            onChange = { if (provider == "rd") rdToken = it else tbToken = it },
                            requester = keyFocus,
                        )
                        Spacer(Modifier.height(ThemeSpec.Space.cozy))
                        // Quiet until a key is typed; pressing it early takes the viewer to the key field.
                        ActionButton(stringResource(R.string.settings_authorize), filled = typedKey.isNotBlank()) {
                            if (typedKey.isBlank()) {
                                keyFocus.requestFocus()
                                return@ActionButton
                            }
                            if (provider == "rd") {
                                AppPreferences.debrid.debridToken = RealDebridClient.normalizeToken(rdToken)
                            } else {
                                AppPreferences.debrid.torboxToken = TorboxClient.normalizeToken(tbToken)
                            }
                            tokenRevision++
                        }
                    }
                }
            }
        }

        when (val s = state) {
            is CloudDownloadState.Loading -> {
                item(span = fullSpan) { PageLoading() }
            }

            is CloudDownloadState.Failed -> {
                item(span = fullSpan) {
                    PageError(stringResource(R.string.debrid_load_failed, providerName)) {
                        // Retry leaves while the list loads, so focus waits on the provider row.
                        providerFocus.tryFocus()
                        scope.launch { loadLocker() }
                    }
                }
            }

            is CloudDownloadState.Ready -> {
                item(span = fullSpan) {
                    Text(
                        stringResource(R.string.settings_downloads, s.rows.size),
                        fontSize = ThemeSpec.Type.meta,
                        color = ThemeSemantics.accent,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = ThemeSpec.Space.cozy, bottom = ThemeSpec.Space.sm),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                items(s.rows.size, key = { s.rows[it].id }, contentType = { "download" }) { idx ->
                    val row = s.rows[idx]
                    val interaction = remember(row.id) { MutableInteractionSource() }
                    val focused by interaction.collectIsFocusedAsState()
                    val pressed by interaction.collectIsPressedAsState()
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 104.dp)
                            .listRow(focused, pressed)
                            // Unfinished downloads stay out of both the D-pad order and pointer interaction.
                            .clickableTv(interactionSource = interaction, enabled = row.ready) {
                                scope.launch {
                                    val url = suspendRunCatching { row.play() }.getOrNull()
                                    if (url != null) {
                                        AppLauncher.player(ctx, url, row.name, "debrid:${row.id}")
                                    } else {
                                        TransientStatus.show(resources.getString(R.string.settings_no_source_is_available_for_this))
                                    }
                                }
                            }.padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            when {
                                row.ready -> stringResource(R.string.settings_ready)
                                row.progress > 0 -> "%.0f%% %s".format(row.progress * 100, row.statusLabel)
                                else -> row.statusLabel
                            },
                            fontSize = ThemeSpec.Type.label,
                            fontWeight = FontWeight.Bold,
                            color =
                                when {
                                    row.ready -> ThemeSemantics.success
                                    row.progress > 0 -> ThemeSemantics.info
                                    else -> ThemeSemantics.textSecondary
                                },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            row.name,
                            fontSize = ThemeSpec.Type.body,
                            color = ThemeSemantics.textEmphatic,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = ThemeSpec.Space.xs),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "%.1f GB".format(row.sizeGb),
                                fontSize = ThemeSpec.Type.label,
                                color = ThemeSemantics.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (focused &&
                                row.ready
                            ) {
                                Text(
                                    stringResource(R.string.debrid_open),
                                    fontSize = ThemeSpec.Type.label,
                                    color = ThemeSemantics.textEmphatic,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (s.rows.isEmpty()) {
                    item(span = fullSpan) {
                        EmptyState(stringResource(R.string.settings_no_downloads_yet))
                    }
                }
            }

            CloudDownloadState.Empty -> {}
        }
    }
}

@Composable
private fun TokenField(
    value: String,
    phoneLabel: String,
    onChange: (String) -> Unit,
    requester: FocusRequester,
) {
    TvTextField(
        rememberStringField(value, onChange),
        Modifier.width(TOKEN_FIELD_WIDTH),
        label = phoneLabel,
        requester = requester,
        phoneLabel = phoneLabel,
    )
}
