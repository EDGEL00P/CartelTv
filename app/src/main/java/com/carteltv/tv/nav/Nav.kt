package com.carteltv.tv.nav

import android.os.Bundle
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.carteltv.tv.engine.stability.SafeMode
import com.carteltv.tv.ui.nav.ShellChrome

/** Type-safe route stack with real Back handling. */
sealed interface Route {
    data object Home : Route

    data object Login : Route

    data object Search : Route

    data object Settings : Route

    data object LiveTv : Route

    data object ProviderVod : Route

    data object Movies : Route

    data object SeriesBrowse : Route

    data object Scores : Route

    data object Weather : Route

    data object Guide : Route

    data object YouTube : Route

    data object YouTubeMusic : Route

    data object Recents : Route

    data object Library : Route

    data object Discover : Route

    data object Browser : Route

    /** [resume] set opens the page with its stream picker already up on that episode (a movie has none). */
    data class Meta(
        val type: String,
        val id: String,
        val title: String,
        val poster: String?,
        val resume: MetaResume? = null,
    ) : Route

    data class Movie(
        val streamId: Long,
        val title: String,
        val ext: String?,
        val icon: String?,
        val rating: String?,
    ) : Route

    data class Series(
        val seriesId: Long,
        val name: String,
        val cover: String?,
        val plot: String?,
    ) : Route

    data class Player(
        val url: String,
        val title: String,
        val refId: String,
    ) : Route
}

/** The pages a reduced launch may open: Home and Settings, the only two that never read the provider. */
internal fun Route.allowedInReducedMode(): Boolean = this == Route.Home || this == Route.Settings

/** Where [Nav.writeTo] puts the stack; a list of per-route bundles. */
private const val NAV_STACK_KEY = "nav.stack"

object Nav {
    val stack: SnapshotStateList<Route> = mutableStateListOf(Route.Home)

    /** Each dock section keeps its own stack while another section is on screen. */
    private val savedStacks = mutableMapOf<AppSection, List<Route>>()

    fun push(r: Route) {
        if (SafeMode.active && !r.allowedInReducedMode()) return
        stack.add(r)
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        // The disposed route's requester must not win over identity restoration in the restored route.
        ShellChrome.lastContentFocus = null
        return true
    }

    fun resetTo(r: Route) {
        savedStacks.clear()
        stack.clear()
        stack.add(r)
        ShellChrome.lastContentFocus = null
    }

    /**
     * Writes the stack into [outState], so a rebuilt process comes back to the page the viewer was on.
     * A [Route.Player] is a command, not a page: it pops itself and launches an activity, and a rebuild must not
     * start playback behind the viewer's back.
     */
    fun writeTo(outState: Bundle) {
        outState.putParcelableArrayList(
            NAV_STACK_KEY,
            ArrayList(stack.filterNot { it is Route.Player }.map(::routeBundle)),
        )
    }

    /**
     * Restores what [writeTo] wrote. False when there is no stack to come back to, so the launch intent still
     * decides where a cold start goes.
     */
    fun restoreFrom(savedState: Bundle?): Boolean {
        val saved = savedState?.routeBundles() ?: return false
        // A stack restored across a reduced launch drops the pages it may not open, so nothing behind those routes
        // reaches the provider either.
        val routes = saved.mapNotNull(::routeFrom).filter { !SafeMode.active || it.allowedInReducedMode() }
        if (routes.isEmpty()) return false
        stack.clear()
        if (routes.first() != Route.Home) stack.add(Route.Home)
        stack.addAll(routes)
        ShellChrome.lastContentFocus = null
        // A stack that is only its root has nothing to come back to: the launch intent still decides.
        return stack.size > 1
    }

    val current: Route get() = stack.last()

    /** The dock section that owns the on-screen stack: the last full-section route in it. */
    private fun owningTab(): AppSection? = stack.lastOrNull { SectionNav.tabOf(it) != null }?.let { SectionNav.tabOf(it) }

    /** The section the top bar marks: a section page's own, a title page's owner, or none (no bar). */
    val barSection: AppSection?
        get() =
            SectionNav.tabOf(current)
                ?: if (current is Route.Meta || current is Route.Movie || current is Route.Series) owningTab() else null

    /**
     * Dock switching: preserve the active section's stack under its own tab and restore
     * the target tab's stack (rooting it at the section route when never visited), so
     * returning to a section resumes where the user left it.
     */
    fun switchTab(tab: AppSection) {
        val target = tab.route
        if (current == target && savedStacks[tab] == null) return
        ShellChrome.lastContentFocus = null
        // Picking the section that already owns the stack (from one of its title pages) goes back to its root.
        owningTab()?.takeIf { it != tab }?.let { savedStacks[it] = stack.toList() }
        val restored = savedStacks.remove(tab)
        stack.clear()
        if (restored != null) {
            stack.addAll(restored)
        } else {
            stack.add(Route.Home)
            if (target != Route.Home) stack.add(target)
        }
    }
}

/** Stable per-route identity used to key saved composition state across tab switches. */
val Route.stateKey: String
    get() =
        when (this) {
            Route.Home -> "home"
            Route.Login -> "login"
            Route.Search -> "search"
            Route.Settings -> "settings"
            Route.LiveTv -> "liveTv"
            Route.ProviderVod -> "providerVod"
            Route.Movies -> "movies"
            Route.Library -> "library"
            Route.Discover -> "discover"
            Route.SeriesBrowse -> "seriesBrowse"
            Route.Scores -> "scores"
            Route.Weather -> "weather"
            Route.Guide -> "guide"
            Route.YouTube -> "youTube"
            Route.YouTubeMusic -> "youTubeMusic"
            Route.Recents -> "recents"
            Route.Browser -> "browser"
            // The media kind is part of the identity: add-ons serve one id as both a film and a show.
            is Route.Meta -> "meta_${type}_$id"
            is Route.Movie -> "movie_$streamId"
            is Route.Series -> "series_$seriesId"
            is Route.Player -> "player_$refId"
        }

/*
 * The route as a bundle, for [Nav.writeTo]. Every argument is written by name, so a route added to [Route]
 * either gains a case here or fails to compile; a kind an older build wrote decodes to null and is dropped.
 */

private const val KIND = "kind"

@Suppress("DEPRECATION")
private fun Bundle.routeBundles(): List<Bundle> = getParcelableArrayList<Bundle>(NAV_STACK_KEY).orEmpty()

private fun routeBundle(r: Route): Bundle =
    Bundle().apply {
        when (r) {
            Route.Home -> putString(KIND, "home")
            Route.Login -> putString(KIND, "login")
            Route.Search -> putString(KIND, "search")
            Route.Settings -> putString(KIND, "settings")
            Route.LiveTv -> putString(KIND, "liveTv")
            Route.ProviderVod -> putString(KIND, "providerVod")
            Route.Movies -> putString(KIND, "movies")
            Route.SeriesBrowse -> putString(KIND, "seriesBrowse")
            Route.Scores -> putString(KIND, "scores")
            Route.Weather -> putString(KIND, "weather")
            Route.Guide -> putString(KIND, "guide")
            Route.YouTube -> putString(KIND, "youTube")
            Route.YouTubeMusic -> putString(KIND, "youTubeMusic")
            Route.Recents -> putString(KIND, "recents")
            Route.Library -> putString(KIND, "library")
            Route.Discover -> putString(KIND, "discover")
            Route.Browser -> putString(KIND, "browser")
            is Route.Meta -> {
                putString(KIND, "meta")
                putString("type", r.type)
                putString("id", r.id)
                putString("title", r.title)
                putString("poster", r.poster)
                r.resume?.let {
                    putInt("season", it.season ?: -1)
                    putInt("episode", it.episode ?: -1)
                }
            }

            is Route.Movie -> {
                putString(KIND, "movie")
                putLong("streamId", r.streamId)
                putString("title", r.title)
                putString("ext", r.ext)
                putString("icon", r.icon)
                putString("rating", r.rating)
            }

            is Route.Series -> {
                putString(KIND, "series")
                putLong("seriesId", r.seriesId)
                putString("name", r.name)
                putString("cover", r.cover)
                putString("plot", r.plot)
            }

            is Route.Player -> {
                putString(KIND, "player")
                putString("url", r.url)
                putString("title", r.title)
                putString("refId", r.refId)
            }
        }
    }

/** Null for a kind this build no longer has, or for a route whose arguments no longer make a page. */
private fun routeFrom(b: Bundle): Route? =
    when (b.getString(KIND)) {
        "home" -> Route.Home
        "login" -> Route.Login
        "search" -> Route.Search
        "settings" -> Route.Settings
        "liveTv" -> Route.LiveTv
        "providerVod" -> Route.ProviderVod
        "movies" -> Route.Movies
        "seriesBrowse" -> Route.SeriesBrowse
        "scores" -> Route.Scores
        "weather" -> Route.Weather
        "guide" -> Route.Guide
        "youTube" -> Route.YouTube
        "youTubeMusic" -> Route.YouTubeMusic
        "recents" -> Route.Recents
        "library" -> Route.Library
        "discover" -> Route.Discover
        "browser" -> Route.Browser
        "meta" ->
            Route
                .Meta(
                    b.getString("type").orEmpty(),
                    b.getString("id").orEmpty(),
                    b.getString("title").orEmpty(),
                    b.getString("poster"),
                    if (b.containsKey("season")) {
                        MetaResume(b.getInt("season").takeIf { it >= 0 }, b.getInt("episode").takeIf { it >= 0 })
                    } else {
                        null
                    },
                ).takeIf { it.id.isNotBlank() && it.type.isNotBlank() }
        "movie" ->
            Route
                .Movie(b.getLong("streamId"), b.getString("title").orEmpty(), b.getString("ext"), b.getString("icon"), b.getString("rating"))
                .takeIf { it.streamId > 0L }
        "series" ->
            Route
                .Series(b.getLong("seriesId"), b.getString("name").orEmpty(), b.getString("cover"), b.getString("plot"))
                .takeIf { it.seriesId > 0L }
        else -> null
    }
