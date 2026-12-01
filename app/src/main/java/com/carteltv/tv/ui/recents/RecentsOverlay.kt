package com.carteltv.tv.ui.recents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.apps.AppLaunchHistory
import com.carteltv.tv.data.apps.InstalledAppsCache
import com.carteltv.tv.data.apps.LauncherApp
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.PageLoading
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.entryFocus
import com.carteltv.tv.ui.components.keyFocusTarget
import com.carteltv.tv.ui.components.scrollEdgeFade
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.components.railWrapItem
import com.carteltv.tv.ui.components.railWrapToStart
import com.carteltv.tv.ui.components.rememberAppIcon
import com.carteltv.tv.ui.components.rememberKeyFocusRegistry
import com.carteltv.tv.ui.components.rememberRailWrapState
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.ui.nav.PagePadding
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.nav.cardSurface
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Native TV Recent Apps Switcher.
 *
 * Shows recently foregrounded apps as large cards side-by-side:
 *  - OK launches the app and dismisses the switcher
 *  - DPAD UP closes the app's background process and removes the card
 *  - BACK dismisses
 */
@Composable
fun RecentsOverlay(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val firstCard = remember { FocusRequester() }
    var items by remember { mutableStateOf<List<LauncherApp>?>(null) }
    val dismissed = remember { mutableStateListOf<String>() }
    val cardFocus = rememberKeyFocusRegistry()
    // A dismissed card whose neighbour sat past the row's edge: the neighbour takes focus once it slides into its place.
    var focusNext by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(focusNext) {
        val next = focusNext ?: return@LaunchedEffect
        withFrameNanos { }
        cardFocus[next]?.awaitFocus()
        focusNext = null
    }

    BackHandler { onClose() }

    LaunchedEffect(Unit) {
        val pkgs = withContext(Dispatchers.IO) { AppLaunchHistory.recentPackages(ctx) }
        val known = InstalledAppsCache.apps.associateBy { it.packageName }
        items = pkgs.mapNotNull { known[it] }
    }

    val visible = items.orEmpty().filter { it.packageName !in dismissed }

    ScreenPage(
        modifier =
            Modifier
                .onPreviewKeyEvent { ev ->
                    // BACK goes through BackHandler; ESCAPE closes here. One path per key.
                    if (ev.type == KeyEventType.KeyUp && ev.key == Key.Escape) {
                        onClose()
                        true
                    } else {
                        false
                    }
                }.trapFocus(),
    ) {
        // A switcher holds a handful of cards, so they sit in the middle of the page instead of at its top.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when {
                // The skeleton starts at the top of the page, so its last rows bleed off screen like any list.
                items == null -> {
                    PageLoading(Modifier.fillMaxSize())
                }

                visible.isEmpty() -> {
                    EmptyState(
                        stringResource(R.string.recents_empty),
                        hint = stringResource(R.string.recents_empty_hint),
                        actionLabel = stringResource(R.string.common_back),
                        onAction = onClose,
                    )
                }

                // One rail that wraps its height, so the centring Box puts the cards mid-page like the stock TV switcher.
                else -> {
                    val rowState = rememberLazyListState()
                    val wrapState = rememberRailWrapState()
                    LazyRow(
                        state = rowState,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(top = ThemeSpec.Space.md)
                                .scrollEdgeFade(rowState)
                                .railWrapToStart(wrapState, rowState, visible.size, firstCard)
                                .restoreRowFocus(),
                        contentPadding = PagePadding,
                        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.gutter),
                    ) {
                        itemsIndexed(visible, key = { _, app -> app.packageName }) { idx, app ->
                            RecentAppCard(
                                app = app,
                                modifier =
                                    Modifier
                                        .railWrapItem(wrapState, idx)
                                        .keyFocusTarget(cardFocus, RECENTS_ZONE, app.packageName)
                                        .then(
                                            if (idx == 0) {
                                                Modifier.entryFocus(requester = firstCard)
                                            } else {
                                                Modifier
                                            },
                                        ),
                                onOpen = { AppLauncher.openApp(ctx, app.packageName, onOpened = onClose) },
                                onDismissApp = {
                                    // The card leaves while it holds focus, so the next card takes it, or the one
                                    // before when it was the last; never the first card of the row.
                                    val next = (visible.getOrNull(idx + 1) ?: visible.getOrNull(idx - 1))?.packageName
                                    if (next != null && cardFocus[next]?.tryFocus() != true) focusNext = next
                                    dismissed.add(app.packageName)
                                    AppLaunchHistory.closeApp(ctx, app.packageName)
                                    if (visible.size <= 1) onClose()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Focus memory zone of the switcher's cards, keyed by package. */
private const val RECENTS_ZONE = "recents"

/** Rail width for a recent-app card: icon and label beside each other, with the focused card's hint below. */
private val RecentCardW = 220.dp

private val RecentIconSize = 44.dp

@Composable
private fun RecentAppCard(
    app: LauncherApp,
    modifier: Modifier,
    onOpen: () -> Unit,
    onDismissApp: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val iconBmp = rememberAppIcon(app)

    Column(
        modifier =
            modifier
                .width(RecentCardW)
                .aspectRatio(16f / 9f)
                .cardSurface(focused, ThemeSpec.Focus.liftCompact)
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                        onDismissApp()
                        true
                    } else {
                        false
                    }
                }.clickableTv(interaction, onClick = onOpen)
                .padding(ThemeSpec.Space.md),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (iconBmp != null) {
                Image(
                    bitmap = iconBmp,
                    contentDescription = null,
                    modifier = Modifier.size(RecentIconSize).clip(RoundedCornerShape(ThemeSpec.Card.corner)),
                )
                Spacer(Modifier.width(ThemeSpec.Space.cozy))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    app.label,
                    fontSize = ThemeSpec.Type.body,
                    fontWeight = FontWeight.SemiBold,
                    color = ThemeSemantics.textEmphatic,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // The history cannot tell a running app from one used earlier, so the card states no status; the focused
        // card says what its keys do.
        if (focused) {
            Text(
                stringResource(R.string.recents_hint),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                fontFamily = ThemeSpec.Font.broadcast,
                letterSpacing = TextUnit.Unspecified,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
