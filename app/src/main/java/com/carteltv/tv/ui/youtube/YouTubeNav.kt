package com.carteltv.tv.ui.youtube

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.carteltv.tv.R
import com.carteltv.tv.data.youtube.YouTubeTopic

/** The rows of the YouTube title's panel on the top bar. [ACCOUNT] is an action, not a page. */
internal enum class YouTubeSection(
    @StringRes val labelRes: Int,
) {
    HOME(R.string.youtube_nav_home),
    SEARCH(R.string.youtube_nav_search),
    EXPLORE(R.string.youtube_nav_explore),
    SUBS(R.string.youtube_nav_subscriptions),
    LIBRARY(R.string.youtube_nav_library),
    HISTORY(R.string.youtube_history),
    ACCOUNT(R.string.youtube_sign_in),
}

/** What the top bar and the YouTube page share: the page being shown, and the row just picked on the bar. */
internal object YouTubeNav {
    var current by mutableStateOf(YouTubeSection.HOME)
    var request by mutableStateOf<YouTubeSection?>(null)
    var unseenSubs by mutableIntStateOf(0)
}

/**
 * Whether the next YouTube page may restart the video it was showing. A rebuilt process comes back to it, since
 * there is no other way back; leaving the section with the dock does not, because that press was not a play command.
 */
internal object YouTubeResume {
    /** Set by the shell only when the page it rebuilt onto was this one. */
    @Volatile var afterRebuild = false

    fun consumeAfterRebuild(): Boolean = afterRebuild.also { afterRebuild = false }
}

/** One page of the YouTube screen. A channel or playlist opens on top of the page it was opened from. */
internal sealed interface YouTubeView {
    /** The bar row the page belongs to. */
    val section: YouTubeSection

    /** Where the page's focus is remembered. */
    val zone: String

    data object Home : YouTubeView {
        override val section = YouTubeSection.HOME
        override val zone = "youtube:home"
    }

    data object Search : YouTubeView {
        override val section = YouTubeSection.SEARCH
        override val zone = "youtube:search"
    }

    data class Explore(
        val topic: YouTubeTopic,
    ) : YouTubeView {
        override val section = YouTubeSection.EXPLORE
        override val zone = "youtube:explore:${topic.name}"
    }

    data object Subscriptions : YouTubeView {
        override val section = YouTubeSection.SUBS
        override val zone = "youtube:subs"
    }

    data object Library : YouTubeView {
        override val section = YouTubeSection.LIBRARY
        override val zone = "youtube:library"
    }

    data object History : YouTubeView {
        override val section = YouTubeSection.HISTORY
        override val zone = "youtube:history"
    }

    data class Channel(
        val id: String,
        val name: String,
    ) : YouTubeView {
        override val section = YouTubeSection.SUBS
        override val zone = "youtube:channel:$id"
    }

    data class Playlist(
        val id: String,
        val title: String,
    ) : YouTubeView {
        override val section = YouTubeSection.LIBRARY
        override val zone = "youtube:playlist:$id"
    }
}

/** The page a bar row opens; null for [YouTubeSection.ACCOUNT], which is an action. */
internal fun YouTubeSection.root(): YouTubeView? =
    when (this) {
        YouTubeSection.HOME -> YouTubeView.Home
        YouTubeSection.SEARCH -> YouTubeView.Search
        YouTubeSection.EXPLORE -> YouTubeView.Explore(YouTubeTopic.entries.first())
        YouTubeSection.SUBS -> YouTubeView.Subscriptions
        YouTubeSection.LIBRARY -> YouTubeView.Library
        YouTubeSection.HISTORY -> YouTubeView.History
        YouTubeSection.ACCOUNT -> null
    }

/** The pages the viewer went through to reach the one shown; Back walks down it. Never empty. */
internal class YouTubeViewStack(
    views: List<YouTubeView>,
) {
    private val views = mutableStateListOf<YouTubeView>().apply { addAll(views.ifEmpty { listOf(YouTubeView.Home) }) }

    val top: YouTubeView get() = views.last()

    /** True when Back has a page to go to: one below this one, or Home from another section. */
    val canGoBack: Boolean get() = views.size > 1 || top != YouTubeView.Home

    fun push(view: YouTubeView) {
        if (view != top) views.add(view)
    }

    /** Swaps the page shown for another of the same kind, such as the next Explore topic, without a Back step. */
    fun replaceTop(view: YouTubeView) {
        views[views.lastIndex] = view
    }

    /** A pick on the bar starts that section afresh. */
    fun reset(view: YouTubeView) {
        views.clear()
        views.add(view)
    }

    fun back() {
        if (views.size > 1) views.removeAt(views.lastIndex) else reset(YouTubeView.Home)
    }

    companion object {
        val Saver =
            listSaver<YouTubeViewStack, List<String>>(
                save = { stack -> stack.views.map(::encode) },
                restore = { saved -> YouTubeViewStack(saved.mapNotNull(::decode)) },
            )
    }
}

@Composable
internal fun rememberYouTubeViewStack(): YouTubeViewStack = rememberSaveable(saver = YouTubeViewStack.Saver) { YouTubeViewStack(emptyList()) }

/** How a page is written down for the saved state: its kind, then its arguments. */
private enum class ViewKind {
    HOME,
    SEARCH,
    EXPLORE,
    SUBSCRIPTIONS,
    LIBRARY,
    HISTORY,
    CHANNEL,
    PLAYLIST,
}

private fun encode(view: YouTubeView): List<String> =
    when (view) {
        YouTubeView.Home -> listOf(ViewKind.HOME.name)
        YouTubeView.Search -> listOf(ViewKind.SEARCH.name)
        is YouTubeView.Explore -> listOf(ViewKind.EXPLORE.name, view.topic.name)
        YouTubeView.Subscriptions -> listOf(ViewKind.SUBSCRIPTIONS.name)
        YouTubeView.Library -> listOf(ViewKind.LIBRARY.name)
        YouTubeView.History -> listOf(ViewKind.HISTORY.name)
        is YouTubeView.Channel -> listOf(ViewKind.CHANNEL.name, view.id, view.name)
        is YouTubeView.Playlist -> listOf(ViewKind.PLAYLIST.name, view.id, view.title)
    }

/** Null for a page written by a build that no longer has it. */
private fun decode(parts: List<String>): YouTubeView? {
    val kind = ViewKind.entries.firstOrNull { it.name == parts.firstOrNull() } ?: return null
    return when (kind) {
        ViewKind.HOME -> YouTubeView.Home
        ViewKind.SEARCH -> YouTubeView.Search
        ViewKind.EXPLORE -> YouTubeTopic.entries.firstOrNull { it.name == parts.getOrNull(1) }?.let(YouTubeView::Explore)
        ViewKind.SUBSCRIPTIONS -> YouTubeView.Subscriptions
        ViewKind.LIBRARY -> YouTubeView.Library
        ViewKind.HISTORY -> YouTubeView.History
        ViewKind.CHANNEL -> if (parts.size == 3) YouTubeView.Channel(parts[1], parts[2]) else null
        ViewKind.PLAYLIST -> if (parts.size == 3) YouTubeView.Playlist(parts[1], parts[2]) else null
    }
}
