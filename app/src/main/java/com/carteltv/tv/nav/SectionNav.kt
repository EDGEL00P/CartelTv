package com.carteltv.tv.nav
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.carteltv.tv.R
import com.carteltv.tv.engine.stability.SafeMode
import com.carteltv.tv.ui.components.FocusMemoryStore

/*
 * The dock's registry and shell state. These live in the root nav package, not ui.nav, because
 * data-layer code (AppPreferences, KeyRemapService) persists and dispatches by dock section; ui.nav draws from them.
 */

/** The dock's single registry: every section is one entry naming its label and its shell route. */
enum class AppSection(
    @param:StringRes val label: Int,
    val route: Route,
) {
    HOME(R.string.nav_home, Route.Home),
    LIVE(R.string.nav_live, Route.LiveTv),
    VOD(R.string.nav_vod, Route.ProviderVod),
    GUIDE(R.string.nav_guide, Route.Guide),
    SPORTS(R.string.nav_sports, Route.Scores),
    WEATHER(R.string.nav_weather, Route.Weather),
    MOVIES(R.string.nav_on_demand, Route.Movies),
    TV(R.string.nav_tv_shows, Route.SeriesBrowse),
    LIBRARY(R.string.nav_library, Route.Library),
    DISCOVER(R.string.nav_discover, Route.Discover),
    YOUTUBE(R.string.nav_youtube, Route.YouTube),
    YOUTUBEMUSIC(R.string.nav_music, Route.YouTubeMusic),
    RECENTS(R.string.nav_recents, Route.Recents),
    SEARCH(R.string.nav_search, Route.Search),
    BROWSER(R.string.nav_browser, Route.Browser),
    SETUP(R.string.nav_settings, Route.Settings),
}

/** Single-shell route dispatcher: opens a section's full screen and remembers its place in the dock. */
object SectionNav {
    /** Bumped to open the bar's Apps folder panel (Home's empty state sends users there). */
    var appsMenuTick by mutableIntStateOf(0)
        private set

    fun openAppsMenu() {
        appsMenuTick++
    }

    /** The dock section a route belongs to, or null for full-page routes (details, login, player) that carry no rail. */
    fun tabOf(route: Route): AppSection? = AppSection.entries.firstOrNull { it.route == route }

    fun go(tab: AppSection) {
        // A reduced launch keeps the bar's other sections shut; they read the provider.
        if (SafeMode.active && !tab.route.allowedInReducedMode()) return
        if (tabOf(Nav.current) == tab) return
        Nav.switchTab(tab)
    }
}

/** Bumped whenever Home must reset to its top (Back lock, remote HOME press); HomeScreen rebuilds its shelves. */
object HomeReset {
    var tick by mutableIntStateOf(0)
        private set

    /** Forgets Home's place as well, so a Home composed after this starts at the top too. */
    fun fire() {
        FocusMemoryStore.clear("home")
        tick++
    }
}
