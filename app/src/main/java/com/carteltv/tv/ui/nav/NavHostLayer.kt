package com.carteltv.tv.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalContext
import com.carteltv.tv.R
import com.carteltv.tv.data.apps.InstalledAppsCache
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.nav.HomeReset
import com.carteltv.tv.nav.MetaResume
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.nav.stateKey
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.perf.ScreenFrameMonitor
import com.carteltv.tv.ui.browser.BrowserScreen
import com.carteltv.tv.ui.catalog.DiscoverScreen
import com.carteltv.tv.ui.catalog.LibraryScreen
import com.carteltv.tv.ui.catalog.MetaDetailScreen
import com.carteltv.tv.ui.catalog.MovieDetailScreen
import com.carteltv.tv.ui.catalog.MoviesContent
import com.carteltv.tv.ui.catalog.ProviderVodContent
import com.carteltv.tv.ui.catalog.SeriesContent
import com.carteltv.tv.ui.catalog.SeriesDetailScreen
import com.carteltv.tv.ui.home.HomeScreen
import com.carteltv.tv.ui.live.GuideContent
import com.carteltv.tv.ui.live.LiveTvLaunch
import com.carteltv.tv.ui.recents.RecentsOverlay
import com.carteltv.tv.ui.search.SearchScreen
import com.carteltv.tv.ui.settings.LoginScreen
import com.carteltv.tv.ui.settings.SettingsScreen
import com.carteltv.tv.ui.sports.ScoresScreen
import com.carteltv.tv.ui.weather.WeatherScreen
import com.carteltv.tv.ui.youtube.YouTubeMusicScreen
import com.carteltv.tv.ui.youtube.YouTubeScreen

@Composable
fun NavHostLayer() {
    val ctx = LocalContext.current
    // Dock switches swap whole stacks (Nav.switchTab); this keyed holder keeps each route's
    // rememberSaveable state — grid scroll positions, text fields — intact across the switch.
    val stateHolder = rememberSaveableStateHolder()
    val routeKey = Nav.current.stateKey
    LaunchedEffect(routeKey) { ScreenFrameMonitor.onRoute(routeKey) }
    stateHolder.SaveableStateProvider(routeKey) {
        when (val r = Nav.current) {
            is Route.Movie -> {
                MovieDetailScreen(r.streamId, r.title, r.ext, r.icon, r.rating)
            }

            is Route.Series -> {
                SeriesDetailScreen(r.seriesId, r.name, r.cover, r.plot)
            }

            is Route.Player -> {
                LaunchedEffect(r.refId) {
                    // Pop before launching: the YouTube refId path pushes Route.YouTube inside
                    // AppLauncher.player, so popping afterwards would remove that route instead.
                    Nav.pop()
                    // Neither a link nor an add-on ref leaves nothing to open: say so, rather than leaving the
                    // viewer on the page they pressed Play on with no response at all.
                    if (r.url.isBlank() && MetaResume.routeFor(r.refId, r.title) == null) {
                        TransientStatus.show(ctx.getString(R.string.player_open_failed))
                    } else {
                        AppLauncher.resume(ctx, r.url, r.title, r.refId)
                    }
                }
            }

            is Route.Login -> {
                LoginScreen(
                    onLoggedIn = { Nav.resetTo(Route.Home) },
                )
            }

            // Every screen below brings its own ScreenPage; wrapping it here again would double the rail inset and the overscan.
            Route.Search -> {
                SearchScreen(apps = InstalledAppsCache.apps.filter { !it.system })
            }

            Route.Settings -> {
                ScreenScaffold {
                    SettingsScreen()
                }
            }

            Route.LiveTv -> {
                LiveTvLaunch()
            }

            Route.ProviderVod -> {
                ProviderVodContent()
            }

            Route.Movies -> {
                MoviesContent()
            }

            Route.SeriesBrowse -> {
                SeriesContent()
            }

            Route.Scores -> {
                ScoresScreen()
            }

            Route.Weather -> {
                WeatherScreen()
            }

            Route.YouTube -> {
                YouTubeScreen()
            }

            Route.YouTubeMusic -> {
                YouTubeMusicScreen()
            }

            Route.Recents -> {
                RecentsOverlay(onClose = { Nav.pop() })
            }

            Route.Guide -> {
                GuideContent()
            }

            Route.Discover -> {
                DiscoverScreen()
            }

            Route.Library -> {
                LibraryScreen()
            }

            Route.Browser -> {
                BrowserScreen()
            }

            is Route.Meta -> {
                MetaDetailScreen(r.type, r.id, r.title, r.poster, r.resume)
            }

            // Home owns its overscan-safe content margins; its backdrop and shelves use the whole viewport.
            Route.Home -> {
                ScreenScaffold(bleedTop = true, bleedStart = true) {
                    HomeScreen(
                        homeResetTick = HomeReset.tick,
                        onPlay = { url, title, refId -> AppLauncher.resume(ctx, url, title, refId) },
                    )
                }
            }
        }
    }
}
