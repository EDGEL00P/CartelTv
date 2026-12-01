package com.carteltv.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.badges.BadgeImport
import com.carteltv.tv.data.badges.BadgePack
import com.carteltv.tv.data.badges.BadgePacks
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.TvTextField
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.contentFocus
import com.carteltv.tv.ui.nav.cardSurface
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.launch

/** Import and manage Nuvio/Fusion badge packs: their badges show on the source list and in the player. */
@Composable
internal fun BadgePacksPane() {
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val shelf by BadgePacks.shelf.collectAsStateWithLifecycle()
    val url = rememberTextFieldState()
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<BadgeImport.Reason?>(null) }
    val fieldFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) { BadgePacks.current() }

    Column(Modifier.fillMaxWidth().padding(bottom = ThemeSpec.Space.lg)) {
        Text(
            stringResource(R.string.badge_packs_title, shelf.packs.size, BadgePacks.LIMIT),
            fontSize = ThemeSpec.Type.meta,
            color = ThemeSemantics.accent,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            stringResource(R.string.badge_packs_hint),
            fontSize = ThemeSpec.Type.meta,
            color = ThemeSemantics.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = ThemeSpec.Space.xs),
        )
        Spacer(Modifier.height(ThemeSpec.Space.md))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.cozy)) {
            TvTextField(
                state = url,
                hint = "https://…/badges.json",
                modifier = Modifier.weight(1f),
                requester = fieldFocus,
                label = stringResource(R.string.phone_badge_pack_link),
                phoneLabel = stringResource(R.string.phone_badge_pack_link),
            )
            ActionButton(
                if (busy) stringResource(R.string.settings_checking) else stringResource(R.string.badge_pack_import),
                filled = url.text.isNotBlank() && !busy,
            ) {
                // The label already says a check is running; a second OK must not start a rival download.
                if (busy) return@ActionButton
                if (url.text.isBlank()) {
                    fieldFocus.requestFocus()
                    return@ActionButton
                }
                busy = true
                failure = null
                scope.launch {
                    when (val result = BadgePacks.import(url.text.toString())) {
                        is BadgeImport.Imported -> url.clearText()
                        is BadgeImport.Failed -> failure = result.reason
                    }
                    busy = false
                }
            }
        }
        failure?.let { reason ->
            Text(
                failureText(reason),
                color = ThemeSemantics.danger,
                fontSize = ThemeSpec.Type.meta,
                modifier = Modifier.padding(top = ThemeSpec.Space.sm),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(ThemeSpec.Space.md))
        shelf.packs.forEach { pack ->
            key(pack.sourceUrl) {
                val active = pack.sourceUrl == shelf.active?.sourceUrl
                BadgePackCard(pack, active) {
                    val use = resources.getString(R.string.badge_pack_use)
                    val remove = resources.getString(R.string.badge_pack_remove)
                    val items = if (active) listOf(remove) else listOf(use, remove)
                    TvDialogs.menu(packName(pack), items, message = pack.sourceUrl) { picked ->
                        scope.launch {
                            if (items[picked] == use) {
                                BadgePacks.activate(pack.sourceUrl)
                            } else {
                                BadgePacks.remove(pack.sourceUrl)
                                // The focused card is gone; the import field is the one control that is always there.
                                fieldFocus.awaitFocus()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BadgePackCard(
    pack: BadgePack,
    active: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = ThemeSpec.Space.xs)
            .cardSurface(focused)
            .contentFocus()
            .onFocusChanged { focused = it.isFocused }
            .clickableTv(onClick = onClick)
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                packName(pack),
                fontSize = ThemeSpec.Type.body,
                color = ThemeSemantics.textEmphatic,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                pluralStringResource(R.plurals.badge_pack_filters, pack.filters.size, pack.filters.size) + " · " + pack.sourceUrl,
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val pill =
            when {
                active -> stringResource(R.string.badge_pack_in_use)
                focused -> stringResource(R.string.badge_pack_press_ok)
                else -> null
            }
        pill?.let {
            val tint = if (active) ThemeSemantics.accent else ThemeSemantics.textSecondary
            Text(
                it,
                fontSize = ThemeSpec.Type.label,
                color = tint,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                        .background(tint.copy(alpha = 0.14f))
                        .padding(horizontal = ThemeSpec.Space.sm, vertical = ThemeSpec.Space.xs),
            )
        }
    }
}

/** Packs carry no name of their own; the file name in the link is what their authors publish them as. */
private fun packName(pack: BadgePack): String =
    pack.sourceUrl
        .substringBefore('?')
        .trimEnd('/')
        .substringAfterLast('/')
        .removeSuffix(".json")
        .ifBlank { pack.sourceUrl }

@Composable
private fun failureText(reason: BadgeImport.Reason): String =
    when (reason) {
        BadgeImport.Reason.NOT_A_LINK -> stringResource(R.string.badge_pack_failed_not_a_link)
        BadgeImport.Reason.UNREACHABLE -> stringResource(R.string.badge_pack_failed_unreachable)
        BadgeImport.Reason.NOT_A_PACK -> stringResource(R.string.badge_pack_failed_not_a_pack)
        BadgeImport.Reason.NO_FILTERS -> stringResource(R.string.badge_pack_failed_no_filters)
        BadgeImport.Reason.LIMIT_REACHED -> stringResource(R.string.badge_pack_failed_limit, BadgePacks.LIMIT)
        BadgeImport.Reason.NOT_SAVED -> stringResource(R.string.badge_pack_failed_not_saved)
    }
