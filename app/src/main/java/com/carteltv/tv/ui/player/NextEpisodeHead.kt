@file:UnstableApi

package com.carteltv.tv.ui.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * The opening of the next episode, saved while the current one finishes so the swap starts from disk
 * instead of waiting on the provider. It holds one episode's head and nothing else: playback never
 * writes to it, and every other stream reads its provider directly.
 */
internal object NextEpisodeHead {
    private const val HEAD_BYTES = 24L * 1024 * 1024

    /** How close to the end of an episode the next one's head is fetched. */
    private const val LEAD_MS = 60_000L

    /** Keys are digests of the address, which carries the account's sign-in. */
    private val KEYS =
        CacheKeyFactory { spec ->
            MessageDigest.getInstance("SHA-256")
                .digest(spec.uri.toString().toByteArray())
                .joinToString("") { "%02x".format(it) }
        }

    /** The key a url's spans are stored under, so the playing episode's own head can be told from another's. */
    private fun keyOf(url: String): String = KEYS.buildCacheKey(DataSpec(Uri.parse(url)))

    private var cache: SimpleCache? = null

    /** The address whose head is on disk and complete enough to start from. */
    @Volatile private var held: String? = null

    /** The fetch opens a second stream beside the one playing, so it needs a [spareConnection] on the account. */
    fun due(
        spareConnection: Boolean,
        positionMs: Long,
        durationMs: Long,
    ): Boolean = spareConnection && durationMs > 0L && durationMs - positionMs <= LEAD_MS

    @Synchronized
    private fun store(context: Context): SimpleCache =
        cache ?: SimpleCache(
            File(context.cacheDir, "next-episode"),
            LeastRecentlyUsedCacheEvictor(HEAD_BYTES * 2),
            StandaloneDatabaseProvider(context.applicationContext),
        ).also { cache = it }

    /** Saves the first [bytes] of [url]. A failure costs only the head start: playback then reads the provider. */
    suspend fun fetch(
        context: Context,
        url: String,
        upstream: DataSource.Factory,
        /** The episode playing now: its own saved head stays on disk while this one is fetched. */
        keepUrl: String? = null,
        bytes: Long = HEAD_BYTES,
    ) = withContext(Dispatchers.IO) {
        if (held == url) return@withContext
        held = null
        val store = store(context)
        val keep = keepUrl?.takeIf { it.isNotBlank() }?.let(::keyOf)
        store.keys.toList().filter { it != keep }.forEach(store::removeResource)
        val source =
            CacheDataSource
                .Factory()
                .setCache(store)
                .setCacheKeyFactory(KEYS)
                .setUpstreamDataSourceFactory(upstream)
                .createDataSource()
        val job = coroutineContext.job
        var saved = 0L
        var writer: CacheWriter? = null
        // An unbounded request records the file's real length; it is cancelled once the head is in.
        writer =
            CacheWriter(source, DataSpec(Uri.parse(url)), null) { _, cached, _ ->
                saved = cached
                if (cached >= bytes || !job.isActive) writer?.cancel()
            }
        try {
            writer.cache()
            held = url
        } catch (e: IOException) {
            // Cancelling surfaces here too. Only the type is logged: the message can carry the address.
            if (saved >= bytes) held = url else Log.w("CartelPlayer", "Next episode head not saved: ${e.javaClass.simpleName}")
        }
    }

    /** [upstream] reading the saved head first when [url] is the episode it was saved from. */
    fun sourceFor(
        context: Context,
        url: String,
        upstream: DataSource.Factory,
    ): DataSource.Factory =
        if (held != url) {
            upstream
        } else {
            CacheDataSource
                .Factory()
                .setCache(store(context))
                .setCacheKeyFactory(KEYS)
                .setUpstreamDataSourceFactory(upstream)
                .setCacheWriteDataSinkFactory(null)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        }
}
