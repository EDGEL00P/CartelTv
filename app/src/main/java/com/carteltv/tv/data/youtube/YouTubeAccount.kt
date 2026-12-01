package com.carteltv.tv.data.youtube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

/**
 * The signed-in account: its own lists, and the actions that change it. Every call goes on the ANDROID client, the one
 * here that takes a plain Bearer token, and answers null (lists) or false (actions) when signed out or when YouTube
 * refuses.
 */
object YouTubeAccount {
    private const val TAG = "CartelTube"
    private const val SUBSCRIPTIONS = "FEsubscriptions"
    private const val LIKED = "VLLL"
    private const val WATCH_LATER = "VLWL"
    private const val PLAYLISTS = "FEplaylist_aggregation"

    // The params YouTube's own clients send with a subscribe and an unsubscribe.
    private const val SUBSCRIBE_PARAMS = "EgIIAhgA"
    private const val UNSUBSCRIBE_PARAMS = "CgIIAhgA"

    // History pings name the watch page as where the video played, or YouTube files the watch under Shorts.
    private const val PING_VERSION = "2"
    private const val PING_ORIGIN = "detailpage"

    // ── Lists ──

    /** The account's subscription feed, newest first as YouTube orders it. */
    suspend fun subscriptionsFeed(): List<YouTubeVideo>? = videos(SUBSCRIPTIONS)

    suspend fun likedVideos(): List<YouTubeVideo>? = videos(LIKED)

    suspend fun watchLater(): List<YouTubeVideo>? = videos(WATCH_LATER)

    /** The playlists the account made or saved. */
    suspend fun playlists(): List<YouTubePlaylist>? = items(PLAYLISTS)?.filterIsInstance<YouTubePlaylist>()

    // ── Actions ──

    suspend fun rate(
        videoId: String,
        rating: YouTubeRating,
    ): Boolean {
        val route =
            when (rating) {
                YouTubeRating.LIKE -> "like/like"
                YouTubeRating.DISLIKE -> "like/dislike"
                YouTubeRating.NONE -> "like/removelike"
            }
        return post(route, "\"target\":{\"videoId\":${quoted(videoId)}}") != null
    }

    suspend fun subscribe(channelId: String): Boolean =
        post("subscription/subscribe", "\"channelIds\":[${quoted(channelId)}],\"params\":\"$SUBSCRIBE_PARAMS\"") != null

    suspend fun unsubscribe(channelId: String): Boolean =
        post("subscription/unsubscribe", "\"channelIds\":[${quoted(channelId)}],\"params\":\"$UNSUBSCRIBE_PARAMS\"") != null

    /** Sends a listing's [YouTubeVideo.notInterestedToken], so the account's recommendations drop the video. */
    suspend fun notInterested(token: String): Boolean =
        post("feedback", "\"feedbackTokens\":[${quoted(token)}],\"isFeedbackTokenUnencrypted\":false,\"shouldMerge\":false") != null

    /**
     * Files a watch in the account's YouTube history: the two pings YouTube's own player sends, a playback start and a
     * watch-time span over the whole video, from the tracking urls of the account's player answer.
     */
    suspend fun markWatched(videoId: String): Boolean {
        val answer = post("player", "\"videoId\":${quoted(videoId)}") ?: return false
        val tracking = answer.obj("playbackTracking") ?: return false
        val playback = tracking.obj("videostatsPlaybackUrl")?.str("baseUrl")?.toHttpUrlOrNull() ?: return false
        val watchtime = tracking.obj("videostatsWatchtimeUrl")?.str("baseUrl")?.toHttpUrlOrNull() ?: return false
        // The last second, as YouTube's player reports it; a video without a length reports none watched.
        val lastSecond = ((answer.obj("videoDetails")?.str("lengthSeconds")?.toLongOrNull() ?: 1L) - 1L).coerceAtLeast(0L).toString()
        val cpn = YouTubeApiClient.generateCpn()
        val started = ping(playbackPing(playback, cpn, lastSecond))
        return started && ping(watchtimePing(watchtime, cpn, lastSecond))
    }

    // ── Requests ──

    private suspend fun videos(browseId: String): List<YouTubeVideo>? = items(browseId)?.filterIsInstance<YouTubeVideo>()

    private suspend fun items(browseId: String): List<YouTubeItem>? =
        post("browse", "\"browseId\":${quoted(browseId)}")
            ?.let(YouTubeRenderers::shelves)
            ?.items
            ?.flatMap { it.items }
            ?.distinctBy { it.key }

    private suspend fun post(
        route: String,
        body: String,
    ): JsonObject? {
        if (!YouTubeSession.signedIn()) return null
        return YouTubeApiClient.post(
            route,
            body,
            YouTubeApiClient.CLIENT_ANDROID,
            attachAuth = true,
            vd = YouTubeApiClient.currentVisitorData(),
        )
    }

    private fun playbackPing(
        url: HttpUrl,
        cpn: String,
        lastSecond: String,
    ): HttpUrl =
        url
            .newBuilder()
            .setQueryParameter("ver", PING_VERSION)
            .setQueryParameter("cpn", cpn)
            .setQueryParameter("cmt", lastSecond)
            .setQueryParameter("el", PING_ORIGIN)
            .build()

    private fun watchtimePing(
        url: HttpUrl,
        cpn: String,
        lastSecond: String,
    ): HttpUrl =
        playbackPing(url, cpn, lastSecond)
            .newBuilder()
            .setQueryParameter("st", "0")
            .setQueryParameter("et", lastSecond)
            .build()

    private suspend fun ping(url: HttpUrl): Boolean =
        withContext(Dispatchers.IO) {
            val token = YouTubeSession.accessOrRefresh() ?: return@withContext false
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("User-Agent", YouTubeApiClient.CLIENT_ANDROID.ua)
                    .header("Authorization", "Bearer $token")
                    .build()
            runCatching { YouTubeApiClient.client.newCall(request).execute().use { it.isSuccessful } }
                .onFailure { android.util.Log.w(TAG, "history ping failed: ${it.message}") }
                .getOrDefault(false)
        }

    private fun quoted(value: String): String = JsonPrimitive(value).toString()
}
