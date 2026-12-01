package com.carteltv.tv.ui.screensaver

import android.content.Context
import androidx.annotation.StringRes
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.DiscoveryFeeds
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.watch.WatchHistoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One picture the screensaver shows, with what its caption says about it. */
internal data class Slide(
    val art: String,
    val title: String,
    val detail: String?,
    @StringRes val source: Int,
)

/**
 * The viewer's own continue-watching first, then what is trending on TMDB when a key is set. A title is shown once,
 * and one with no backdrop is left out: the screensaver is pictures.
 */
internal suspend fun loadSlides(context: Context): List<Slide> =
    withContext(Dispatchers.IO) {
        val watching =
            WatchHistoryStore.items(context).mapNotNull { item ->
                val art = item.backdrop?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Slide(art, item.title, item.subtitle ?: item.appName, R.string.catalog_continue_watching)
            }
        val key = AppPreferences.debrid.tmdbKey
        val trending =
            if (key.isBlank()) {
                emptyList()
            } else {
                // Trending only adds to the reel: without it the viewer's own titles, or the empty stage, still stand.
                suspendRunCatching { DiscoveryFeeds.row(key, DiscoveryFeeds.Feed.TRENDING, mixTv = true) }
                    .getOrDefault(emptyList())
                    .mapNotNull { card ->
                        val art = DiscoveryFeeds.fullScreenBackdropUrl(card.backdrop) ?: return@mapNotNull null
                        val detail = listOfNotNull(card.year, card.rating?.label).joinToString(" · ").ifEmpty { null }
                        Slide(art, card.title, detail, R.string.catalog_feed_trending)
                    }
            }
        (watching + trending).distinctBy { it.title.lowercase() }
    }
