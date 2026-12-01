package com.carteltv.tv.data.xtream

import com.carteltv.tv.AppScope
import com.carteltv.tv.core.suspendRunCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer

/**
 * One shared copy of a provider's on-demand catalogue of one kind — its categories and every title in them — so Home,
 * Search and the On Demand pages never download thousands of rows twice, and coming back to a page costs no request.
 * A catalogue changes slowly and is costly to download, so both lists are also saved to disk and reused across
 * launches.
 *
 * A copy already held is served at once, however old: only a caller with nothing held waits for the network, and it
 * gets the failure when the download fails. A copy past [TTL_MS] starts a download behind its reader instead, which
 * replaces the held copy if the panel's answer differs — a failure there changes nothing. [revision] moves when such
 * a replacement lands, so a page already on screen can draw it without a skeleton and without asking the panel again.
 */
abstract class ProviderCatalogCache<T>(
    titlesFile: String,
    row: KSerializer<T>,
    categoriesFile: String,
) {
    /** Every title of this kind the provider lists, every category in one request. */
    protected abstract suspend fun downloadTitles(client: XtreamClient): List<T>

    protected abstract suspend fun downloadCategories(client: XtreamClient): List<XtreamClient.Category>

    private val bumps = MutableStateFlow(0L)

    /** Bumped when a download replaces the held copy with a different one, never for an identical answer. */
    val revision: StateFlow<Long> = bumps.asStateFlow()

    private val titles = HeldList(titlesFile, row) { bumps.update { it + 1 } }
    private val categories = HeldList(categoriesFile, XtreamClient.Category.serializer()) { bumps.update { it + 1 } }

    suspend fun all(client: XtreamClient): List<T> = titles.get(client) { downloadTitles(it) }

    suspend fun categories(client: XtreamClient): List<XtreamClient.Category> = categories.get(client) { downloadCategories(it) }

    /** One list, in memory and on disk, for the provider account and language choice it was loaded under. */
    private class HeldList<R>(
        file: String,
        row: KSerializer<R>,
        /** Called when a download replaces the held copy with a different one. */
        private val onInstalled: () -> Unit,
    ) {
        private val disk = CatalogDiskCache(file, row)

        /** Guards the copy and what is known about it. Never held across a download. */
        private val held = Mutex()

        /** One download at a time per list, so two screens asking at once cost one request. */
        private val fetch = Mutex()

        @Volatile private var rows: List<R> = emptyList()

        @Volatile private var savedAt = 0L

        @Volatile private var owner: String? = null

        @Volatile private var refreshing = false

        suspend fun get(
            client: XtreamClient,
            download: suspend (XtreamClient) -> List<R>,
        ): List<R> {
            val key = CatalogDiskCache.key(client)
            val (current, at) =
                held.withLock {
                    if (owner != key) {
                        owner = key
                        rows = emptyList()
                        savedAt = 0L
                    }
                    if (rows.isEmpty()) {
                        CatalogDiskCache.dir?.let { dir ->
                            withContext(Dispatchers.IO) { disk.read(dir, key, System.currentTimeMillis()) }?.let {
                                rows = it.streams
                                savedAt = it.savedAt
                            }
                        }
                    }
                    rows to savedAt
                }
            if (current.isEmpty()) return refresh(client, download, key)
            if (System.currentTimeMillis() - at >= TTL_MS) refreshBehind(client, download, key)
            return current
        }

        /**
         * The list after a download. A caller waits for it only when it had nothing held to show; [refreshBehind]
         * runs the same download for a stale copy that is already being drawn.
         */
        private suspend fun refresh(
            client: XtreamClient,
            download: suspend (XtreamClient) -> List<R>,
            key: String,
        ): List<R> =
            fetch.withLock {
                // Another caller may have finished a download while this one waited for the lock.
                if (rows.isNotEmpty() && System.currentTimeMillis() - savedAt < TTL_MS) return@withLock rows
                val outcome = suspendRunCatching { download(client) }
                if (ProviderSession.current !== client) return@withLock emptyList()
                val failure = outcome.exceptionOrNull()
                if (failure != null) return@withLock rows.takeIf { it.isNotEmpty() } ?: throw failure
                val fresh = outcome.getOrThrow()
                if (fresh.isNotEmpty()) {
                    val at = System.currentTimeMillis()
                    // The panel often answers with the catalogue already held; installing it again would rewrite
                    // the disk copy and regroup every page for nothing.
                    val replaced = fresh != rows
                    if (replaced) rows = fresh
                    savedAt = at
                    if (replaced) {
                        // Announced before the disk write, so a page redraws without waiting on I/O.
                        onInstalled()
                        CatalogDiskCache.dir?.let { dir -> withContext(Dispatchers.IO) { disk.write(dir, key, at, fresh) } }
                    }
                }
                rows
            }

        /** Refreshes a stale copy without making its reader wait; a failure leaves the held copy standing. */
        private fun refreshBehind(
            client: XtreamClient,
            download: suspend (XtreamClient) -> List<R>,
            key: String,
        ) {
            if (refreshing) return
            refreshing = true
            AppScope.io.launch {
                try {
                    // A failed download is the held copy's answer; the next caller past TTL_MS tries again.
                    suspendRunCatching { refresh(client, download, key) }
                } finally {
                    refreshing = false
                }
            }
        }
    }

    private companion object {
        const val TTL_MS = 6 * 60 * 60_000L
    }
}

object VodCatalogCache : ProviderCatalogCache<XtreamClient.VodStream>(
    "vod_streams.json",
    XtreamClient.VodStream.serializer(),
    "vod_categories.json",
) {
    override suspend fun downloadTitles(client: XtreamClient) = client.vodStreams(null)

    override suspend fun downloadCategories(client: XtreamClient) = client.movieCategories()
}

object SeriesCatalogCache : ProviderCatalogCache<XtreamClient.Series>(
    "series.json",
    XtreamClient.Series.serializer(),
    "series_categories.json",
) {
    override suspend fun downloadTitles(client: XtreamClient) = client.series(null)

    override suspend fun downloadCategories(client: XtreamClient) = client.seriesCategories()
}
