package com.carteltv.tv.ui.youtube

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.carteltv.tv.R

/** The rows of the YouTube title's panel on the top bar. [ACCOUNT] is an action, not a page. */
internal enum class YouTubeSection(
    @StringRes val labelRes: Int,
) {
    HOME(R.string.youtube_nav_home),
    SEARCH(R.string.youtube_nav_search),
    TRENDING(R.string.youtube_nav_trending),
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
