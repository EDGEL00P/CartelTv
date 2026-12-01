package com.carteltv.tv.ui.youtube

import android.app.Activity
import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.youtube.YouTubeApiClient
import com.carteltv.tv.data.youtube.YouTubeApiClient.LoginPoll
import com.carteltv.tv.data.youtube.YouTubeSession
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.settings.QrCard
import com.carteltv.tv.ui.settings.QrCode
import com.carteltv.tv.ui.sports.DialogFrame
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.delay

/** Where the device sign-in stands. */
private sealed interface SignInStep {
    data object Requesting : SignInStep

    data class Waiting(
        val code: YouTubeApiClient.DeviceCode,
    ) : SignInStep

    data class Failed(
        @param:StringRes val message: Int,
    ) : SignInStep
}

/**
 * Signs the TV in with Google's device flow: the viewer opens the address on a phone (or scans the code)
 * and types the code shown here, while this dialog polls until Google answers. [onSignedIn] runs once the
 * session is stored; the host closes the dialog then and says so.
 */
@Composable
internal fun YouTubeSignInDialog(
    onDismiss: () -> Unit,
    onSignedIn: () -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var step by remember { mutableStateOf<SignInStep>(SignInStep.Requesting) }
    val signedIn by rememberUpdatedState(onSignedIn)
    // The viewer reads the code off this screen while using a phone, so it must not sleep mid-flow.
    val context = LocalContext.current
    DisposableEffect(context) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    LaunchedEffect(attempt) {
        step = SignInStep.Requesting
        val code = YouTubeApiClient.beginLogin()
        if (code == null) {
            step = SignInStep.Failed(R.string.youtube_connect_failed)
            return@LaunchedEffect
        }
        step = SignInStep.Waiting(code)
        var interval = code.intervalSec.coerceAtLeast(MIN_POLL_SEC) * 1_000L
        // Poll for the code's whole life (Google keeps it about 30 minutes): the viewer may still be typing it.
        val deadline = System.currentTimeMillis() + code.expiresInSec * 1_000L
        while (System.currentTimeMillis() < deadline) {
            when (val answer = YouTubeApiClient.pollLogin(code.deviceCode)) {
                is LoginPoll.Granted -> {
                    if (YouTubeSession.granted(answer.refreshToken)) {
                        signedIn()
                    } else {
                        step = SignInStep.Failed(R.string.youtube_credentials_failed)
                    }
                    return@LaunchedEffect
                }

                LoginPoll.Denied -> {
                    step = SignInStep.Failed(R.string.youtube_sign_in_incomplete)
                    return@LaunchedEffect
                }

                LoginPoll.NoClient -> {
                    step = SignInStep.Failed(R.string.youtube_credentials_failed)
                    return@LaunchedEffect
                }

                LoginPoll.Rejected -> {
                    step = SignInStep.Failed(R.string.youtube_verify_failed)
                    return@LaunchedEffect
                }

                LoginPoll.SlowDown -> {
                    interval += SLOW_DOWN_STEP_MS
                    delay(interval)
                }

                LoginPoll.Pending, LoginPoll.Retry -> {
                    delay(interval)
                }
            }
        }
        step = SignInStep.Failed(R.string.youtube_request_expired)
    }

    val action = remember { FocusRequester() }
    // A failure swaps the buttons, so focus is placed again whenever the step changes kind.
    LaunchedEffect(step::class) { suspendRunCatching { action.awaitFocus() } }
    val current = step
    DialogFrame(
        title = stringResource(R.string.youtube_sign_in_title),
        subtitle = null,
        onDismiss = onDismiss,
    ) {
        when (current) {
            SignInStep.Requesting -> {
                CodeSteps(null)
            }

            is SignInStep.Waiting -> {
                CodeSteps(current.code)
            }

            is SignInStep.Failed -> {
                Text(
                    stringResource(current.message),
                    fontSize = ThemeSpec.Type.body,
                    color = ThemeSemantics.textSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy),
            modifier = Modifier.padding(top = ThemeSpec.Space.md),
        ) {
            if (current is SignInStep.Failed) {
                ActionButton(
                    stringResource(R.string.catalog_retry),
                    filled = true,
                    modifier = Modifier.focusRequester(action),
                ) { attempt++ }
                ActionButton(stringResource(R.string.common_cancel), filled = false) { onDismiss() }
            } else {
                ActionButton(
                    stringResource(R.string.common_cancel),
                    filled = false,
                    modifier = Modifier.focusRequester(action),
                ) { onDismiss() }
            }
        }
    }
}

/** The two steps beside the QR code. Before the code arrives the same layout holds, so nothing jumps. */
@Composable
private fun CodeSteps(code: YouTubeApiClient.DeviceCode?) {
    Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xl), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg)) {
            Step(1, stringResource(R.string.youtube_sign_in_visit)) {
                Text(
                    code?.verifyUrl?.removePrefix("https://")?.removePrefix("www.") ?: stringResource(R.string.youtube_requesting_code),
                    fontSize = if (code == null) ThemeSpec.Type.meta else ThemeSpec.Type.title,
                    fontWeight = FontWeight.SemiBold,
                    color = if (code == null) ThemeSemantics.textTertiary else ThemeSemantics.textEmphatic,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Step(2, stringResource(R.string.youtube_sign_in_enter_code)) {
                Box(Modifier.heightIn(min = CodeLineHeight), contentAlignment = Alignment.CenterStart) {
                    code?.let {
                        Text(
                            it.userCode,
                            fontSize = ThemeSpec.Type.display,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = CodeTracking,
                            color = ThemeSemantics.textEmphatic,
                            maxLines = 1,
                        )
                    }
                }
            }
            Text(
                stringResource(R.string.youtube_device_hint),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textTertiary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
            QrCard(text = code?.scanUrl, cellSize = 4.dp, caption = stringResource(R.string.youtube_sign_in_scan))
        }
    }
}

/** A numbered instruction with what it asks for under it; the number hangs in its own column. */
@Composable
private fun Step(
    number: Int,
    instruction: String,
    content: @Composable () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
        Text(
            number.toString(),
            fontSize = ThemeSpec.Type.title,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.textTertiary,
            modifier = Modifier.width(StepColumn),
        )
        Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
            Text(
                instruction,
                fontSize = ThemeSpec.Type.meta,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            content()
        }
    }
}

/** Google asks for at least five seconds between polls; faster answers slow_down. */
private const val MIN_POLL_SEC = 5L

/** RFC 8628: on slow_down the poll interval grows by five seconds. */
private const val SLOW_DOWN_STEP_MS = 5_000L

private val StepColumn = 20.dp
private val CodeLineHeight = 52.dp
private val CodeTracking get() = ThemeSpec.Type.trackCaps
