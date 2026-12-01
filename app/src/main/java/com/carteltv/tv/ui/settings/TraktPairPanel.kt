package com.carteltv.tv.ui.settings
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.trakt.TraktAuth
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

@Composable
fun TraktPairPanel(onDone: () -> Unit) {
    val pairCtx = LocalContext.current
    val pairing =
        remember {
            TraktPairing(
                // An account Trakt has stopped renewing cannot be managed, only linked again, so it opens on a new code.
                PairState(if (TraktAuth.client != null && !TraktAuth.needsReconnect) PairStage.LINKED else PairStage.REQUESTING),
                pairCtx::getString,
            )
        }
    val ui by pairing.state.collectAsStateWithLifecycle()
    val stage = ui.stage
    val device = ui.device
    val focus = remember { FocusRequester() }

    // Each stage puts [focus] on its own first control: Cancel, Retry or Done.
    LaunchedEffect(stage) {
        focus.awaitFocus()
        when (stage) {
            PairStage.REQUESTING -> {
                pairing.request()
            }

            PairStage.AWAITING_CODE -> {
                pairing.awaitConfirmation()
            }

            PairStage.LINKED, PairStage.FAILED -> {}
        }
    }

    Column(
        Modifier.fillMaxWidth().padding(ThemeSpec.Space.margin),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (stage) {
            PairStage.AWAITING_CODE, PairStage.REQUESTING -> {
                DeviceCodeCard(
                    provider = "Trakt",
                    state =
                        device?.let { d ->
                            // The expiry is fixed when the code arrives, so the countdown never restarts on a redraw.
                            val expiresAt = remember(d) { System.currentTimeMillis() + d.expiresIn * 1000L }
                            DeviceCodeState.Awaiting(d.userCode, d.verificationUrl, expiresAt)
                        } ?: DeviceCodeState.Requesting,
                )
                Text(
                    stringResource(R.string.trakt_awaiting),
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(ThemeSpec.Space.md))
                ActionButton(stringResource(R.string.common_cancel), filled = false, modifier = Modifier.focusRequester(focus)) { onDone() }
            }

            PairStage.FAILED -> {
                ui.error?.let { Text(it, color = ThemeSemantics.danger, fontSize = ThemeSpec.Type.meta, maxLines = 3) }
                Spacer(Modifier.height(ThemeSpec.Space.md))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
                    ActionButton(
                        stringResource(R.string.catalog_retry),
                        filled = true,
                        modifier = Modifier.focusRequester(focus),
                    ) { pairing.authorize() }
                    ActionButton(stringResource(R.string.common_cancel), filled = false) { onDone() }
                }
            }

            PairStage.LINKED -> {
                Text(
                    stringResource(R.string.trakt_linked),
                    fontSize = ThemeSpec.Type.title,
                    color = ThemeSemantics.success,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                (ui.user ?: TraktAuth.userName)?.let {
                    Spacer(Modifier.height(ThemeSpec.Space.sm))
                    Text(
                        stringResource(R.string.settings_signed_in_as, it),
                        fontSize = ThemeSpec.Type.meta,
                        color = ThemeSemantics.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(ThemeSpec.Space.md))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
                    ActionButton(
                        stringResource(R.string.settings_done),
                        filled = true,
                        modifier = Modifier.focusRequester(focus),
                    ) { onDone() }
                    ActionButton(stringResource(R.string.settings_disconnect), filled = false) {
                        TraktAuth.unpair()
                        onDone()
                    }
                }
            }
        }
    }
}
