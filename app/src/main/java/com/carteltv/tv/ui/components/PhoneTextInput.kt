package com.carteltv.tv.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.companion.CompanionBus
import com.carteltv.tv.companion.PhoneCompanionServer
import com.carteltv.tv.ui.settings.QrCode
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.floatingPane
import kotlinx.coroutines.delay

/**
 * Which text field asked for phone typing. A [TvTextField]'s phone button reports here, so one pill can offer
 * "type this from your phone" for every field in the app without each screen wiring it up.
 */
object PhoneTyping {
    var label by mutableStateOf<String?>(null)
        private set

    /** The live text of the field being typed into, mirrored to the phone page in real time. */
    var text by mutableStateOf("")
        private set

    /** The field sits in the lower half of the screen, so the pill docks at the top, clear of it. */
    var fieldLow by mutableStateOf(false)
        private set
    private var owner by mutableStateOf<Any?>(null)

    fun shownFor(who: Any): Boolean = owner === who

    fun enter(
        who: Any,
        label: String,
        low: Boolean,
    ) {
        owner = who
        this.label = label
        fieldLow = low
        CompanionBus.bump()
    }

    /** The field's text changed; mirrored while this field owns the session, so the phone sees it as it lands. */
    fun update(
        who: Any,
        value: String,
    ) {
        if (owner === who && text != value) {
            text = value
            CompanionBus.bump()
        }
    }

    /** The field scrolled; only the one holding the pill moves it. */
    fun move(
        who: Any,
        low: Boolean,
    ) {
        if (owner === who) fieldLow = low
    }

    /** Only the field that last took the pill may clear it, so focus moving between fields does not flicker. */
    fun leave(who: Any) {
        if (owner === who) {
            owner = null
            label = null
            text = ""
            CompanionBus.bump()
        }
    }
}

/** False under a screen that shows its own phone QR, so its fields do not summon a second one. */
val LocalPhonePill = compositionLocalOf { true }

private const val LINGER_MS = 20_000L

/**
 * QR for the phone's "Type on TV" page, shown once a field's phone button asks for it, docked at the end of [modifier]'s area on
 * the half away from the field. The LAN server is started for it and stopped shortly after the field loses focus,
 * unless Settings or the login screen already runs it, in which case it is left alone.
 */
@Composable
fun PhoneTypePill(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val label = PhoneTyping.label
    val shown = label != null
    var url by remember { mutableStateOf<String?>(null) }
    var owned by remember { mutableStateOf(false) }
    // Ticked, not remembered: a phone that stops talking brings the QR back, a live one keeps it away.
    var phoneLive by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            phoneLive = PhoneCompanionServer.phoneSeenRecently()
            delay(1_000)
        }
    }

    LaunchedEffect(shown) {
        if (shown) {
            if (PhoneCompanionServer.isSessionExpired()) {
                PhoneCompanionServer.stop()
                owned = false
            }
            if (!PhoneCompanionServer.running && PhoneCompanionServer.start(ctx) != null) owned = true
            url = PhoneCompanionServer.activeUrl()?.let { "$it&m=type" }
        } else {
            delay(LINGER_MS)
            if (owned) {
                PhoneCompanionServer.stop()
                owned = false
            }
            url = null
        }
    }
    DisposableEffect(Unit) { onDispose { if (owned) PhoneCompanionServer.stop() } }

    val link = url
    // A phone already talking to the TV needs no QR: it is on the Type tab and its keys land here.
    if (label == null || link == null || phoneLive) return
    Box(modifier) {
        PillCard(link, label, Modifier.align(if (PhoneTyping.fieldLow) Alignment.TopEnd else Alignment.BottomEnd))
    }
}

@Composable
private fun PillCard(
    link: String,
    label: String,
    modifier: Modifier,
) {
    Row(
        modifier
            .floatingPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
            .padding(ThemeSpec.Space.md),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QrCode(text = link, cellSize = 4.dp)
        Column(Modifier.width(190.dp), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
            Text(
                stringResource(R.string.phone_type_title),
                fontSize = ThemeSpec.Type.meta,
                fontWeight = FontWeight.SemiBold,
                color = ThemeSemantics.textEmphatic,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.phone_type_hint, label),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
