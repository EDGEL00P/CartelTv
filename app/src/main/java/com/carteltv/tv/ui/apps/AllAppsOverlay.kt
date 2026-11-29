@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.carteltv.tv.ui.apps
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.apps.InstalledAppsCache
import com.carteltv.tv.data.apps.LauncherApp
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.ui.components.AutoSizeText
import com.carteltv.tv.ui.components.Chip
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.OverlayCoordinator
import com.carteltv.tv.ui.components.PageLoading
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableNoIndication
import com.carteltv.tv.ui.components.combinedClickableNoIndication
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.rememberAppIcon
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.nav.AppListChanges
import com.carteltv.tv.ui.nav.AppOverlayHost
import com.carteltv.tv.ui.nav.HomeMenuSpec
import com.carteltv.tv.ui.nav.HomePinSpec
import com.carteltv.tv.ui.nav.PagePadding
import com.carteltv.tv.ui.nav.appMenuSpec
import com.carteltv.tv.ui.player.PlayerGlyph
import com.carteltv.tv.ui.player.PlayerGlyphIcon
import com.carteltv.tv.ui.theme.*
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusRing

object AllAppsOverlayState {
    var open by mutableStateOf(false)
        private set

    fun show() {
        if (OverlayCoordinator.canOpenTransient()) open = true
    }

    fun hide() {
        open = false
    }

    fun toggle() {
        if (open) hide() else show()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AllAppsOverlay() {
    if (!AllAppsOverlayState.open) return

    val ctx = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val gridState = rememberLazyGridState()
    val firstItemRef = remember { FocusRequester() }
    val gridRef = remember { FocusRequester() }
    val hiddenChipRef = remember { FocusRequester() }
    var query by remember { mutableStateOf("") }
    var activeMenu by remember { mutableStateOf<HomeMenuSpec?>(null) }
    var activePin by remember { mutableStateOf<HomePinSpec?>(null) }
    var showHidden by remember { mutableStateOf(false) }

    val allApps = InstalledAppsCache.apps
    val hidden = remember(AppListChanges.revision) { AppPreferences.hiddenApps() }
    val hiddenCount = remember(allApps, hidden) { allApps.count { it.packageName in hidden } }
    val filtered =
        remember(allApps, hidden, showHidden, query) {
            val q = query.trim().lowercase()
            allApps
                .filter { (it.packageName in hidden) == showHidden }
                .filter { if (q.isBlank()) true else it.label.lowercase().contains(q) }
                .sortedBy { it.label.lowercase() }
        }
    // The last app came back, so the hidden list has nothing left to show.
    LaunchedEffect(hiddenCount) { if (hiddenCount == 0) showHidden = false }

    BackHandler { if (showHidden) showHidden = false else AllAppsOverlayState.hide() }

    // Back to the grid when a menu or PIN prompt closes, or the list changes under the focused tile.
    // Not keyed on the query: typing must keep the search field focused.
    val prompting = activeMenu != null || activePin != null || AppLauncher.lockedOpen != null
    LaunchedEffect(prompting, showHidden, hidden) {
        if (!prompting) suspendRunCatching { if (!gridRef.awaitFocus()) firstItemRef.awaitFocus() }
    }

    fun open(app: LauncherApp) {
        AppLauncher.openApp(ctx, app.packageName, onOpened = AllAppsOverlayState::hide)
    }

    Box(Modifier.fillMaxSize().trapFocus()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(ThemeSemantics.scrimModal)
                .dismissScrim { AllAppsOverlayState.hide() },
        )

        // Sheet — left-shelved panel, exactly four tiles wide plus the page gutter and the tile gaps.
        val sheetWidth = ThemeSpec.Safe.horizontal * 2 + ThemeSpec.Layout.appOverlaySheetWidth * 4 + ThemeSpec.Space.md * 3
        Column(
            Modifier
                .fillMaxHeight()
                .width(sheetWidth)
                .clip(RoundedCornerShape(topEnd = ThemeSpec.Card.cornerLg, bottomEnd = ThemeSpec.Card.cornerLg))
                .background(ThemeSemantics.surfaceModal.compositeOver(ThemeSemantics.stage))
                .border(
                    1.dp,
                    ThemeSemantics.hairline,
                    RoundedCornerShape(topEnd = ThemeSpec.Card.cornerLg, bottomEnd = ThemeSpec.Card.cornerLg),
                ),
        ) {
            // Header — the masthead treatment, so the sheet reads as the same chrome as the page behind it.
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = ThemeSpec.Space.margin,
                        top = ThemeSpec.Space.md,
                        end = ThemeSpec.Safe.horizontal,
                        bottom = ThemeSpec.Space.md,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AutoSizeText(
                    stringResource(if (showHidden) R.string.apps_hidden_title else R.string.apps_all_title),
                    fontSize = ThemeSpec.Type.titleL,
                    fontWeight = FontWeight.Bold,
                    fontFamily = ThemeSpec.Font.display,
                    color = ThemeSemantics.textEmphatic,
                    letterSpacing = ThemeSpec.Type.trackHeadline,
                )
                Spacer(Modifier.width(ThemeSpec.Space.cozy))
                Box(Modifier.size(6.dp).background(ThemeSemantics.accent, CircleShape))
                Spacer(Modifier.width(ThemeSpec.Space.sm))
                Text(
                    "${filtered.size}",
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.textTertiary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                if (hiddenCount > 0) {
                    Spacer(Modifier.weight(1f))
                    Chip(
                        stringResource(R.string.apps_hidden_count, hiddenCount),
                        selected = showHidden,
                        modifier = Modifier.focusRequester(hiddenChipRef),
                        compact = true,
                    ) { showHidden = !showHidden }
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = ThemeSpec.Space.margin, end = ThemeSpec.Safe.horizontal, bottom = ThemeSpec.Space.cozy)
                    .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                    .background(ThemeSemantics.textEmphatic.copy(alpha = 0.06f))
                    .border(1.dp, ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.corner))
                    .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerGlyphIcon(PlayerGlyph.SEARCH, ThemeSemantics.textSecondary, 22.dp)
                Spacer(Modifier.width(ThemeSpec.Space.sm))
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    // The text field swallows Up, which would strand the chip above it.
                    modifier =
                        Modifier.weight(1f).onPreviewKeyEvent {
                            hiddenCount > 0 && it.type == KeyEventType.KeyDown && it.key == Key.DirectionUp && hiddenChipRef.tryFocus()
                        },
                    singleLine = true,
                    textStyle =
                        androidx.compose.ui.text.TextStyle(
                            fontSize = ThemeSpec.Type.body,
                            color = ThemeSemantics.textEmphatic,
                        ),
                    decorationBox = { innerTextField ->
                        if (query.isEmpty()) {
                            Text(
                                androidx.compose.ui.res
                                    .stringResource(com.carteltv.tv.R.string.apps_search_hint),
                                fontSize = ThemeSpec.Type.body,
                                color = ThemeSemantics.textTertiary,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    },
                )
                if (query.isNotEmpty()) {
                    val clearFocus = remember { MutableInteractionSource() }
                    val clearFocused by clearFocus.collectIsFocusedAsState()
                    Text(
                        stringResource(R.string.apps_clear),
                        fontSize = ThemeSpec.Type.label,
                        fontWeight = FontWeight.Black,
                        color = ThemeSemantics.textSecondary,
                        fontFamily = ThemeSpec.Font.broadcast,
                        letterSpacing = ThemeSpec.Type.trackCaps,
                        modifier =
                            Modifier
                                .focusRing(clearFocused, RoundedCornerShape(ThemeSpec.Card.cornerSm))
                                .clickableNoIndication(clearFocus) { query = "" }
                                .focusable()
                                .padding(ThemeSpec.Space.xs),
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }

            // App grid. Loading and failure stay distinct, so an initial repository failure is retryable.
            if (filtered.isEmpty() && InstalledAppsCache.loadState == InstalledAppsCache.LoadState.LOADING) {
                PageLoading(Modifier.weight(1f))
            } else if (filtered.isEmpty() && InstalledAppsCache.loadState == InstalledAppsCache.LoadState.FAILED) {
                com.carteltv.tv.ui.components.PageError(
                    stringResource(R.string.apps_load_failed),
                    modifier = Modifier.weight(1f),
                    onRetry = { InstalledAppsCache.reload(ctx) },
                )
            } else if (filtered.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    EmptyState(
                        if (query.isNotBlank()) {
                            stringResource(
                                R.string.apps_no_match,
                                query,
                            )
                        } else {
                            stringResource(R.string.apps_none_installed)
                        },
                        hint = if (query.isNotBlank()) stringResource(R.string.apps_try_different_name) else null,
                    )
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(4),
                    contentPadding = PagePadding,
                    horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.gutter),
                    verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.gutter),
                    modifier =
                        Modifier
                            .weight(1f)
                            .focusRequester(gridRef)
                            .focusRestorer(firstItemRef)
                            .focusGroup(),
                ) {
                    items(filtered, key = { it.packageName }) { app ->
                        AppGridTile(
                            app = app,
                            focusRequester = if (app == filtered.firstOrNull()) firstItemRef else null,
                            onClick = { open(app) },
                            onLongClick = {
                                activeMenu =
                                    appMenuSpec(
                                        ctx,
                                        app,
                                        isLocked = app.packageName in AppPreferences.appPins(),
                                        onClick = { open(app) },
                                        onRequestPin = { activePin = it },
                                        onChanged = {},
                                    )
                            },
                        )
                    }
                }
            }

            Text(
                stringResource(R.string.apps_all_footer),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                modifier = Modifier.padding(start = ThemeSpec.Space.margin, top = ThemeSpec.Space.sm, bottom = ThemeSpec.Space.cozy),
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }

    AppOverlayHost(
        menu = activeMenu,
        onMenuDismiss = { activeMenu = null },
        pin = activePin,
        onPinClose = { activePin = null },
        onChanged = {},
    )
}

@Composable
private fun AppGridTile(
    app: LauncherApp,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(ThemeSpec.Card.corner)

    val fm = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier
                .then(fm)
                .width(ThemeSpec.Layout.appOverlaySheetWidth)
                // The card surface, spelled out so the OK-press dip can ride the same lift.
                .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed))
                .glassSurface(focused, shape)
                .combinedClickableNoIndication(
                    interactionSource = interaction,
                    onClickLabel = app.label,
                    onClick = onClick,
                    onLongClick = onLongClick,
                ).padding(vertical = ThemeSpec.Space.cozy, horizontal = ThemeSpec.Space.sm),
    ) {
        val iconBitmap = rememberAppIcon(app)

        Box(
            Modifier
                .size(AppTileSpec.icon)
                .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                .background(ThemeSemantics.textEmphatic.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            if (iconBitmap != null) {
                androidx.compose.foundation.Image(
                    bitmap = iconBitmap,
                    contentDescription = stringResource(R.string.apps_icon_description, app.label),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    app.label.take(1).uppercase(),
                    fontSize = ThemeSpec.Type.title,
                    color = ThemeSemantics.accent,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(ThemeSpec.Space.sm))

        Text(
            app.label,
            fontSize = AppTileSpec.label,
            fontFamily = AppTileSpec.face,
            color = if (focused) ThemeSemantics.textEmphatic else ThemeSemantics.textPrimary,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            lineHeight = ThemeSpec.Type.leading(AppTileSpec.label, 1.29f),
        )
    }
}
