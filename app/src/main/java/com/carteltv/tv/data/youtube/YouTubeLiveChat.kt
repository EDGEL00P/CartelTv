package com.carteltv.tv.data.youtube

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonPrimitive
import kotlin.random.Random

/** What a live chat shows as it runs: new messages, then how it stopped. */
sealed interface YouTubeChatEvent {
    data class Messages(
        val messages: List<YouTubeChatMessage>,
    ) : YouTubeChatEvent

    /** YouTube closed the chat: the stream ended or chat was turned off. */
    data object Ended : YouTubeChatEvent

    /** YouTube stopped answering. */
    data object Unavailable : YouTubeChatEvent
}

/** A live stream's chat, polled at the pace YouTube asks for. */
object YouTubeLiveChat {
    private const val ROUTE = "live_chat/get_live_chat"
    private const val MAX_FAILURES = 4
    private const val BACKOFF_BASE_MS = 2_000L
    private const val BACKOFF_JITTER_MS = 1_000L

    // YouTube sometimes asks for an immediate poll; this keeps a chat that never pauses from spinning.
    private const val MIN_WAIT_MS = 1_000L

    /** Messages from a watch page's [YouTubeWatchPage.liveChatToken] until the chat ends or stops answering. */
    fun events(token: String): Flow<YouTubeChatEvent> =
        flow {
            var next = token
            var failures = 0
            while (true) {
                val answer =
                    YouTubeApiClient.post(
                        ROUTE,
                        "\"continuation\":${JsonPrimitive(next)}",
                        YouTubeApiClient.CLIENT_WEB,
                        vd = YouTubeApiClient.ensureVisitorData(),
                    )
                if (answer == null) {
                    failures++
                    if (failures >= MAX_FAILURES) {
                        emit(YouTubeChatEvent.Unavailable)
                        return@flow
                    }
                    delay((BACKOFF_BASE_MS shl (failures - 1)) + Random.nextLong(BACKOFF_JITTER_MS))
                    continue
                }
                failures = 0
                val batch = YouTubeRenderers.chat(answer)
                if (batch != null && batch.messages.isNotEmpty()) emit(YouTubeChatEvent.Messages(batch.messages))
                next = batch?.next ?: break
                delay(batch.waitMs.coerceAtLeast(MIN_WAIT_MS))
            }
            emit(YouTubeChatEvent.Ended)
        }
}
