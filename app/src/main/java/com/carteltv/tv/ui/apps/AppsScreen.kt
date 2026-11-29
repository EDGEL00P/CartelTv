package com.carteltv.tv.ui.apps

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.apps.InstalledAppsCache
import com.carteltv.tv.data.apps.LauncherApp
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.nav.SectionNav
import com.carteltv.tv.ui.components.DeckCard
import com.carteltv.tv.ui.components.DeckRail
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.DeckStage
import com.carteltv.tv.ui.components.PageError
import com.carteltv.tv.ui.components.PageLoading
import com.carteltv.tv.ui.components.rememberAppIcon
import com.carteltv.tv.ui.nav.AppListChanges
import com.carteltv.tv.ui.nav.AppOverlayHost
import com.carteltv.tv.ui.nav.HomeMenuSpec
import com.carteltv.tv.ui.nav.HomePinSpec
import com.carteltv.tv.ui.nav.OverflowTabs
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.nav.appMenuSpec
import com.carteltv.tv.ui.nav.navIcon
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

/** How the All-apps overlay draws an app: its icon and one line of name. */
internal object AppTileSpec {
    val icon: Dp = 60.dp
    val label: TextUnit = ThemeSpec.Type.label
    val face: FontFamily = ThemeSpec.Font.broadcast
}

@Composable
internal fun AppsScreen() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val recentsHash = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // The bar's old Recents tab lives here now: the launch history RecentsOverlay reads, as a rail.
    var recents by remember { androidx.compose.runtime.mutableStateOf<List<LauncherApp>?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val pkgs =
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.carteltv.tv.data.apps.AppLaunchHistory
                    .recentPackages(ctx)
            }
        val known = InstalledAppsCache.apps.associateBy { it.packageName }
        recents = pkgs.mapNotNull { known[it] }
    }
    val cachedApps = InstalledAppsCache.apps
    val shelfApps =
        remember(cachedApps, recentsHash.value, AppListChanges.revision) {
            val hidden = AppPreferences.hiddenApps()
            val launchCounts = AppPreferences.launchCounts()
            cachedApps
                .filter { it.packageName !in hidden }
                .sortedByDescending { launchCounts[it.packageName] ?: 0 }
        }
    val favourites =
        remember(shelfApps, AppListChanges.revision) {
            val byPackage = shelfApps.associateBy { it.packageName }
            AppPreferences.favouriteApps().mapNotNull(byPackage::get)
        }
    val favouriteKeys = favourites.map { it.packageName }
    // The same launch counts that ordered the shelf also pick the top rail, which is always present:
    // an earned-only rail left a fresh box opening on All apps alone, which read as a missing rail.
    val launchCounts = remember(recentsHash.value) { AppPreferences.launchCounts() }
    val used = shelfApps.filter { (launchCounts[it.packageName] ?: 0) > 0 }
    val earned = used.isNotEmpty()

    /**
     * Top rail, two honest modes:
     * Earned — anything has been launched: "Most used", the top MOST_USED_TILES by count, still
     * subtracted from All apps below, exactly the behavior this page has always had.
     * Borrowed — fresh box, nothing launched: "Recently installed". LauncherApp carries only label,
     * package and icon — no firstInstallTime — and that model is not ours to extend, so real install
     * recency is unreachable here; the pick is the first MOST_USED_TILES of the existing default
     * order (the shelf's curated order: media apps first, clutter last). All apps keeps every
     * non-hidden app in this mode, so those tiles ride in both rails — accepted, because the top
     * rail is a shortcut to what a new owner reaches first, not a filter that hides tiles from
     * All apps.
     */
    val railTitle =
        stringResource(
            if (earned) R.string.apps_most_used else R.string.apps_recently_installed,
        )
    val recentKeys = recents.orEmpty().mapTo(HashSet()) { it.packageName }
    val mostUsed =
        (if (earned) used else shelfApps)
            .filterNot { it.packageName in recentKeys || it.packageName in favouriteKeys }
            .take(MOST_USED_TILES)
    val mostUsedKeys = mostUsed.mapTo(HashSet()) { it.packageName }
    val rest = shelfApps.filter { it.packageName !in recentKeys && it.packageName !in mostUsedKeys && it.packageName !in favouriteKeys }
    val activeMenu = remember { androidx.compose.runtime.mutableStateOf<HomeMenuSpec?>(null) }
    val activePin = remember { androidx.compose.runtime.mutableStateOf<HomePinSpec?>(null) }
    val entry = remember { FocusRequester() }
    val open = stringResource(R.string.settings_open)
    val options = stringResource(R.string.apps_options)
    val pins = remember(recentsHash.value, activePin.value, AppListChanges.revision) { AppPreferences.appPins() }

    val favouritesTitle = stringResource(R.string.apps_favourites_title)
    val pinBadge = stringResource(R.string.apps_pin_badge)

    fun appCard(
        app: LauncherApp,
        movableIn: List<String> = emptyList(),
    ): DeckCard {
        val locked = app.packageName in pins
        val launch: () -> Unit = { AppLauncher.openApp(ctx, app.packageName) }
        val menu: () -> Unit = {
            activeMenu.value =
                appMenuSpec(
                    ctx,
                    app,
                    locked,
                    launch,
                    onRequestPin = { activePin.value = it },
                    onChanged = { recentsHash.value++ },
                    rail = movableIn,
                )
        }
        return DeckCard(
            key = app.packageName,
            title = app.label,
            onClick = launch,
            badge = pinBadge.takeIf { locked },
            menu = menu,
            primaryLabel = open,
            secondaryLabel = options,
            onSecondary = menu,
            face = { AppFace(app) },
        )
    }

    // The app's own sections that have no bar title (the old More folder) lead the page.
    val sections =
        OverflowTabs.map { tab ->
            DeckCard(
                key = tab.name,
                title = stringResource(tab.label),
                onClick = { SectionNav.go(tab) },
                primaryLabel = open,
                face = { focused -> GlyphFace(navIcon(tab), focused) },
            )
        } +
            DeckCard(
                key = "cleaner",
                title = stringResource(R.string.cleaner_title),
                onClick = { CleanerOverlayState.show() },
                primaryLabel = open,
                face = { focused -> GlyphFace(R.drawable.ph_lightning, focused) },
            )
    // The last rail ends where the searchable overlay takes over, for the app no rail reaches.
    val allApps =
        DeckCard(
            key = "all-apps",
            title = stringResource(R.string.apps_all_apps),
            onClick = { AllAppsOverlayState.show() },
            primaryLabel = open,
            face = { focused -> GlyphFace(R.drawable.ph_squares_four, focused) },
        )
    val rails =
        listOf(
            DeckRail("favourites", favouritesTitle, DeckShape.TILE, favourites.map { appCard(it, favouriteKeys) }),
            DeckRail("sections", stringResource(R.string.app_name), DeckShape.TILE, sections),
            DeckRail(
                "recent",
                stringResource(R.string.apps_recent_title),
                DeckShape.TILE,
                recents
                    .orEmpty()
                    .filter { app ->
                        shelfApps.any {
                            it.packageName ==
                                app.packageName
                        }
                    }.map { appCard(it) },
            ),
            DeckRail("most-used", railTitle, DeckShape.TILE, mostUsed.map { appCard(it) }),
            DeckRail("other", stringResource(R.string.apps_other_title), DeckShape.TILE, rest.map { appCard(it) } + allApps),
        ).filter { it.cards.isNotEmpty() }

    Box(Modifier.fillMaxSize()) {
        ScreenPage(bleedTop = true, bleedStart = true) {
            when (InstalledAppsCache.loadState) {
                InstalledAppsCache.LoadState.LOADING -> {
                    PageLoading()
                }

                InstalledAppsCache.LoadState.FAILED -> {
                    PageError(
                        stringResource(R.string.apps_load_failed),
                        onRetry = { InstalledAppsCache.reload(ctx) },
                    )
                }

                InstalledAppsCache.LoadState.READY -> {
                    DeckStage(rails, "apps", entry)
                }
            }
        }
        AppOverlayHost(
            menu = activeMenu.value,
            onMenuDismiss = { activeMenu.value = null },
            pin = activePin.value,
            onPinClose = { activePin.value = null },
            onChanged = { recentsHash.value++ },
        )
    }
}

/** How many apps the top rail carries, earned ("Most used") or borrowed ("Recently installed"): one screenful, so it stays a rail and not a second list. */
private const val MOST_USED_TILES = 8

/** An installed app's card face: its icon, or its initial. Home's cards use it too. */
@Composable
internal fun AppFace(app: LauncherApp) {
    val icon = rememberAppIcon(app)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (icon != null) {
            Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(48.dp))
        } else {
            Text(
                app.label.take(1).uppercase(),
                fontSize = ThemeSpec.Type.titleL,
                color = ThemeSemantics.accent,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** The face of a card that is not an installed app. */
@Composable
private fun GlyphFace(
    @DrawableRes icon: Int,
    focused: Boolean,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        PhosphorIcon(icon, if (focused) ThemeSemantics.accentBright else ThemeSemantics.textSecondary, 36.dp)
    }
}
