package com.carteltv.tv.data.youtube

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.carteltv.tv.data.xtream.LimitedInputStream
import com.carteltv.tv.engine.playback.FailureBreaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** A storyboard sheet is a grid of small JPEG frames; a few MB covers the largest at 1080p. */
private const val MAX_SHEET_BYTES = 8L * 1024 * 1024

/**
 * Seek previews cut from a video's storyboard. One sheet holds a grid of frames, so a download serves every position
 * on it; the last few sheets are kept. After repeated failures the storyboard is left alone.
 */
class YouTubeSeekFrames(
    private val board: YouTubeStoryboard,
) {
    private val sheets = LruCache<String, Bitmap>(SHEETS_KEPT)
    private val breaker = FailureBreaker()

    // One download at a time, so a fast scrub does not queue a sheet per step.
    private val io = Dispatchers.IO.limitedParallelism(1)

    /** Where [positionMs] sits on the storyboard; equal frames are the same picture, so a caller can key on one. */
    fun frameAt(
        positionMs: Long,
        durationMs: Long,
    ): YouTubeStoryboard.Frame = board.frameAt(positionMs, durationMs)

    /** The picture of [frame], or null when its sheet could not be read. */
    suspend fun picture(frame: YouTubeStoryboard.Frame): Bitmap? {
        if (breaker.tripped) return null
        return withContext(io) {
            val sheet = sheets.get(frame.url) ?: fetch(frame.url)?.also { sheets.put(frame.url, it) }
            if (sheet == null) {
                breaker.failure()
                return@withContext null
            }
            breaker.success()
            crop(sheet, frame)
        }
    }

    fun release() {
        sheets.evictAll()
    }

    private fun fetch(url: String): Bitmap? =
        runCatching {
            val call = YouTubeApiClient.client.newCall(Request.Builder().url(url).build())
            call.timeout().timeout(FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            call.execute().use { r ->
                if (!r.isSuccessful) error("storyboard HTTP ${r.code}")
                val bytes =
                    r.body?.let { LimitedInputStream(it.byteStream(), MAX_SHEET_BYTES).readBytes() } ?: error("storyboard: empty body")
                // The sheets are small previews; 16-bit colour halves what the kept sheets hold.
                val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: error("storyboard: undecodable sheet")
            }
        }.onFailure { android.util.Log.w(TAG, "storyboard sheet failed: ${it.message}") }
            .getOrNull()

    // The last sheet of a video can be shorter than the grid, so a frame past its edge reads as none.
    private fun crop(
        sheet: Bitmap,
        frame: YouTubeStoryboard.Frame,
    ): Bitmap? {
        val x = frame.column * board.frameWidth
        val y = frame.row * board.frameHeight
        if (x + board.frameWidth > sheet.width || y + board.frameHeight > sheet.height) return null
        return Bitmap.createBitmap(sheet, x, y, board.frameWidth, board.frameHeight)
    }

    private companion object {
        const val TAG = "CartelTube"
        const val SHEETS_KEPT = 2
        const val FETCH_TIMEOUT_MS = 6_000L
    }
}
