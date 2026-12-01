package com.carteltv.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.components.shimmer
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale

/** Where a device-code pairing stands; [DeviceCodeBody] lays out each of them without jumping. */
sealed interface DeviceCodeState {
    data object Requesting : DeviceCodeState

    data class Awaiting(
        val userCode: String,
        val verificationUrl: String,
        /** Epoch ms when the code dies; null when the provider does not say. */
        val expiresAtMs: Long? = null,
    ) : DeviceCodeState

    data class Failed(
        val message: String,
    ) : DeviceCodeState
}

/**
 * The QR as the panels show it: real white under the modules (phone cameras need the contrast), the
 * card scale's corners, an even frame and a hairline so the card reads as one object on dark glass.
 * A null [text] holds the empty card so the layout never jumps while the code is fetched.
 */
@Composable
fun QrCard(
    text: String?,
    modifier: Modifier = Modifier,
    cellSize: Dp = 5.dp,
    caption: String? = null,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                .background(ThemeSemantics.qrPaper)
                .border(
                    ThemeSpec.Focus.idleWidth,
                    ThemeSemantics.onMediaMuted.copy(alpha = 0.25f),
                    RoundedCornerShape(ThemeSpec.Card.corner),
                ).padding(ThemeSpec.Space.md),
            contentAlignment = Alignment.Center,
        ) {
            if (text != null) {
                QrCode(text = text, cellSize = cellSize)
            } else {
                // Requesting: a well the size of the code, so the pane does not sit as a blank white hole.
                Box(
                    Modifier
                        .size(168.dp)
                        .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                        .background(ThemeSemantics.surfaceRest)
                        .shimmer(),
                )
            }
        }
        if (caption != null) {
            Text(
                caption,
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = ThemeSpec.Space.sm),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The steps beside a device-code QR: open the link, enter the code, how long it has left. Every state
 * keeps the same rows so switching between Requesting, Awaiting and Failed moves nothing.
 */
@Composable
fun DeviceCodeBody(
    provider: String,
    state: DeviceCodeState,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg)) {
        Text(
            when (state) {
                is DeviceCodeState.Awaiting -> {
                    resources.getString(
                        R.string.settings_scan_or_enter,
                        state.verificationUrl.removePrefix("https://").removePrefix("www."),
                    )
                }

                else -> {
                    resources.getString(R.string.settings_contacting, provider)
                }
            },
            fontSize = ThemeSpec.Type.body,
            color = ThemeSemantics.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.heightIn(min = 56.dp), contentAlignment = Alignment.CenterStart) {
            val code = (state as? DeviceCodeState.Awaiting)?.userCode
            if (code != null) {
                Text(
                    code,
                    fontSize = ThemeSpec.Type.display,
                    fontWeight = FontWeight.Bold,
                    color = ThemeSemantics.accentBright,
                    fontFamily = ThemeSpec.Font.broadcast,
                    letterSpacing = ThemeSpec.Type.trackCaps,
                    style = TextStyle(fontFeatureSettings = TABULAR),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                            .background(ThemeSemantics.surfaceRaised)
                            .border(
                                ThemeSpec.Focus.idleWidth,
                                ThemeSemantics.accent.copy(alpha = 0.5f),
                                RoundedCornerShape(ThemeSpec.Card.cornerLg),
                            ).padding(horizontal = ThemeSpec.Space.xl, vertical = ThemeSpec.Space.md),
                )
            }
        }
        val expiresAtMs = (state as? DeviceCodeState.Awaiting)?.expiresAtMs
        if (expiresAtMs != null) {
            // The drain is measured from the first frame this code was on screen, so a refresh-ahead
            // issue does not restart the bar.
            val issuedAtMs = remember(expiresAtMs) { System.currentTimeMillis() }
            val totalMs = (expiresAtMs - issuedAtMs).coerceAtLeast(1_000L)
            val remaining =
                produceState<Long?>(null, expiresAtMs) {
                    while (isActive) {
                        value = (expiresAtMs - System.currentTimeMillis()).coerceAtLeast(0)
                        if (value == 0L) break
                        delay(1_000)
                    }
                }
            remaining.value?.let { leftMs ->
                val left = leftMs / 1000L
                val frac = (leftMs.toFloat() / totalMs).coerceIn(0f, 1f)
                val ink = if (left <= 30) ThemeSemantics.danger else ThemeSemantics.accent
                Column {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.cornerXs)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(frac)
                                .height(2.dp)
                                .background(ink, RoundedCornerShape(ThemeSpec.Card.cornerXs)),
                        )
                    }
                    Text(
                        resources.getString(R.string.settings_code_expires_in, formatCountdown(left)),
                        fontSize = ThemeSpec.Type.label,
                        color = if (left <= 30) ThemeSemantics.danger else ThemeSemantics.textSecondary,
                        style = TextStyle(fontFeatureSettings = TABULAR),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = ThemeSpec.Space.sm),
                    )
                }
            }
        }
    }
}

/** m:ss, tabular so the countdown does not wobble. */
private fun formatCountdown(totalSeconds: Long): String {
    val m = totalSeconds / 60
    val s = totalSeconds % 60
    return String.format(Locale.ROOT, "%d:%02d", m, s)
}

/** QR card + steps, the shape every device-code sign-in shares. Nothing when [state] is [DeviceCodeState.Failed]:
 * the caller renders the failure and the way out. */
@Composable
fun DeviceCodeCard(
    provider: String,
    state: DeviceCodeState,
    modifier: Modifier = Modifier,
) {
    if (state is DeviceCodeState.Failed) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xl), verticalAlignment = Alignment.CenterVertically) {
        QrCard(text = (state as? DeviceCodeState.Awaiting)?.verificationUrl, modifier = Modifier.widthIn(min = 200.dp))
        DeviceCodeBody(provider, state, Modifier.weight(1f))
    }
}
