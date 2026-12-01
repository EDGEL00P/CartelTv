package com.carteltv.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.companion.SigninRelay
import com.carteltv.tv.data.debrid.RealDebridAuth
import com.carteltv.tv.data.debrid.TorboxAuth
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Real-Debrid linking without typing a key: the TV shows a short code and a QR to the approval page,
 * the user signs in on their phone, and this panel finishes on its own once Real-Debrid confirms.
 */
@Composable
fun RealDebridPairPanel(
    onLinked: () -> Unit,
    onCancel: () -> Unit,
) {
    DeviceCodePanel(
        provider = "Real-Debrid",
        begin = {
            RealDebridAuth.begin().let {
                DeviceCodeView(it.userCode, it.directVerificationUrl.ifBlank { it.verificationUrl }, it.intervalSec, it.expiresIn) to it
            }
        },
        poll = { RealDebridAuth.poll(it as RealDebridAuth.DeviceCode) },
        onLinked = onLinked,
        onCancel = onCancel,
    )
}

/** Torbox linking: the same code-and-QR screen, finished by the key Torbox hands back after approval. */
@Composable
fun TorboxPairPanel(
    onLinked: () -> Unit,
    onCancel: () -> Unit,
) {
    DeviceCodePanel(
        provider = "Torbox",
        begin = { TorboxAuth.begin().let { DeviceCodeView(it.userCode, it.verificationUrl, it.intervalSec, it.expiresIn) to it } },
        poll = { TorboxAuth.poll(it as TorboxAuth.DeviceCode) },
        onLinked = onLinked,
        onCancel = onCancel,
    )
}

private data class DeviceCodeView(
    val userCode: String,
    val verificationUrl: String,
    val intervalSec: Int,
    val expiresIn: Int,
) {
    /** Epoch ms the code dies at, fixed when the code is issued so the countdown never drifts. */
    val expiresAtMs: Long = System.currentTimeMillis() + expiresIn * 1000L
}

/** How long before a code dies a fresh one takes its place. */
private const val REFRESH_AHEAD_MS = 60_000L

/** How many times a dead code is replaced while the panel stays open (36 x 5 min ≈ 3 h). */
private const val MAX_REFRESHES = 36

@Composable
private fun DeviceCodePanel(
    provider: String,
    begin: suspend () -> Pair<DeviceCodeView, Any>,
    poll: suspend (Any) -> Boolean,
    onLinked: () -> Unit,
    onCancel: () -> Unit,
) {
    val resources = LocalResources.current
    var attempt by remember { mutableIntStateOf(0) }
    var device by remember { mutableStateOf<DeviceCodeView?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val cancel = remember { FocusRequester() }
    val retry = remember { FocusRequester() }

    LaunchedEffect(attempt) {
        try {
            var d: DeviceCodeView
            var handle: Any
            begin().let { (view, h) ->
                d = view
                handle = h
                device = view
                SigninRelay.awaiting(provider, view.userCode, view.verificationUrl, view.expiresAtMs)
            }
            // A fresh code takes over a minute before the current one dies, so a phone is never
            // pointed at a code with seconds left; the card swaps the new code in place.
            var refreshes = 0
            while (true) {
                delay(d.intervalSec * 1000L)
                if (poll(handle)) {
                    SigninRelay.linked(provider)
                    onLinked()
                    return@LaunchedEffect
                }
                if (d.expiresAtMs - System.currentTimeMillis() <= REFRESH_AHEAD_MS) {
                    if (refreshes >= MAX_REFRESHES) {
                        error = resources.getString(R.string.settings_the_code_expired_try_again)
                        SigninRelay.failed(provider)
                        return@LaunchedEffect
                    }
                    refreshes++
                    begin().let { (view, h) ->
                        d = view
                        handle = h
                        device = view
                        SigninRelay.awaiting(provider, view.userCode, view.verificationUrl, view.expiresAtMs)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = resources.getString(R.string.settings_could_not_link, provider)
            SigninRelay.failed(provider)
        }
    }
    DisposableEffect(Unit) { onDispose { SigninRelay.clear() } }
    // The button that opened this panel is gone, so focus lands on Cancel, or on Retry once linking failed.
    LaunchedEffect(error == null) { (if (error == null) cancel else retry).awaitFocus() }

    Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
        // Locals: a delegated property does not smart-cast, and the state reads both.
        val err = error
        val dvc = device
        val state =
            when {
                err != null -> DeviceCodeState.Failed(err)
                dvc != null -> DeviceCodeState.Awaiting(dvc.userCode, dvc.verificationUrl, dvc.expiresAtMs)
                else -> DeviceCodeState.Requesting
            }
        DeviceCodeCard(provider, state)
        err?.let {
            Text(
                it,
                color = ThemeSemantics.danger,
                fontSize = ThemeSpec.Type.meta,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
            if (error != null) {
                ActionButton(stringResource(R.string.catalog_retry), filled = true, modifier = Modifier.focusRequester(retry)) {
                    // Retry leaves with the error, so Cancel holds focus while the new code is fetched.
                    cancel.tryFocus()
                    error = null
                    device = null
                    attempt++
                }
            }
            ActionButton(stringResource(R.string.common_cancel), filled = false, modifier = Modifier.focusRequester(cancel)) { onCancel() }
        }
    }
}
