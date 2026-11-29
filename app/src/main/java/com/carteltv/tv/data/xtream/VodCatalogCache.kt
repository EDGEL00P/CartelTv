package com.carteltv.tv.data.xtream

import com.carteltv.tv.core.suspendRunCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One shared in-memory copy of the provider's VOD/movie list, so Home and Search do not each
 * download thousands of rows. A film catalogue changes slowly and is costly to download and filter, so
 * the list is also saved to disk and reused across launches for [TTL_MS]. Falls back to the previous
 * snapshot on failure.
 */
object VodCatalogCache {
    private const val TTL_MS = 6 * 60 * 60_000L
    private val disk = CatalogDiskCache("vod_streams.json", XtreamClient.VodStream.serializer())

    @Volatile private var streams: List<XtreamClient.VodStream> = emptyList()
    @Volatile private var streamsAt = 0L
    @Volatile private var owner: String? = null
    private val fetchLock = Mutex()

    private fun claim(client: XtreamClient) {
        val id = CatalogDiskCache.key(client)
        if (owner != id) { owner = id; streams = emptyList(); streamsAt = 0L }
    }

    suspend fun all(client: XtreamClient, force: Boolean = false): List<XtreamClient.VodStream> = fetchLock.withLock {
        claim(client)
        val now = System.currentTimeMillis()
        val dir = CatalogDiskCache.dir
        if (!force && streams.isEmpty() && dir != null) {
            withContext(Dispatchers.IO) { disk.read(dir, CatalogDiskCache.key(client), now) }?.let {
                streams = it.streams
                streamsAt = it.savedAt
            }
        }
        if (!force && streams.isNotEmpty() && now - streamsAt < TTL_MS) return@withLock streams
        val fresh = suspendRunCatching { client.vodStreams(null) }.getOrDefault(emptyList())
        if (ProviderSession.current !== client) return@withLock emptyList()
        if (fresh.isNotEmpty()) {
            streams = fresh
            streamsAt = System.currentTimeMillis()
            if (dir != null) withContext(Dispatchers.IO) { disk.write(dir, CatalogDiskCache.key(client), streamsAt, fresh) }
        }
        if (streams.isNotEmpty()) streams else fresh
    }

    /** Forgets the cached list so the next screen reloads it. */
    fun invalidate() { streamsAt = 0L }

    /** The already-loaded list, never a network call. Empty until a screen has loaded it. */
    fun cached(): List<XtreamClient.VodStream> = streams
}