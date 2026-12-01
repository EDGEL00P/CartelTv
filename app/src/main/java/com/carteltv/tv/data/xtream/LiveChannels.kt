package com.carteltv.tv.data.xtream
import com.carteltv.tv.AppScope
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One shared copy of the provider's channel and group lists, so no screen refetches thousands of rows.
 * What callers see has the user's group choices applied (hidden groups, renames, order); [rawGroups] does not.
 *
 * Both lists are saved to disk. The first screen to ask after a cold start gets the saved copy without touching the
 * network: a channel list newer than [FRESH_ON_LAUNCH_MS], and any saved group list, stand for the rest of the
 * launch. An older channel list is served while a download runs behind it, and callers that ask during that download
 * wait for it rather than starting a second. A stale group list is refreshed behind its reader the same way, and
 * only a caller with nothing held waits for the panel.
 */
object LiveChannels {
    private const val TTL_MS = 10 * 60_000L

    private const val FRESH_ON_LAUNCH_MS = 6 * 60 * 60_000L
    private val disk = CatalogDiskCache("live_channels.json", XtreamClient.LiveStream.serializer())

    // Group names are a few hundred rows and change rarely; keeping them means a cold start opens every screen off
    // disk instead of spending a round trip on the panel before it can show a channel.
    private val groupsDisk = CatalogDiskCache("live_groups.json", XtreamClient.Category.serializer())

    private val fetchLock = Mutex()

    private val groupLock = Mutex()

    @Volatile private var streams: List<XtreamClient.LiveStream> = emptyList()

    @Volatile private var groups: List<XtreamClient.Category> = emptyList()

    @Volatile private var streamsAt = 0L

    @Volatile private var groupsAt = 0L

    @Volatile private var owner: String? = null

    /** True when the last refresh could not reach the provider, so an empty list is a failure, not an answer. */
    @Volatile var refreshFailed: Boolean = false
        private set

    // The filtered view is rebuilt only when the list or the user's choices change.
    @Volatile private var viewSrc: List<XtreamClient.LiveStream>? = null

    @Volatile private var viewConfig: ChannelGroupConfig? = null

    @Volatile private var viewGroups: List<XtreamClient.Category>? = null

    @Volatile private var view: List<XtreamClient.LiveStream> = emptyList()

    private fun claim(client: XtreamClient) {
        val id = "${client.baseUrl}|${client.username}"
        if (owner != id) {
            owner = id
            streams = emptyList()
            groups = emptyList()
            streamsAt = 0L
            groupsAt = 0L
        }
    }

    suspend fun all(
        client: XtreamClient,
        force: Boolean = false,
    ): List<XtreamClient.LiveStream> {
        claim(client)
        // The category names are half the language evidence; without them whole foreign groups slip through.
        rawGroups(client)
        val now = System.currentTimeMillis()
        if (!force && streams.isNotEmpty() && now - streamsAt < TTL_MS) return cached()
        val dir = CatalogDiskCache.dir
        if (!force && streams.isEmpty() && dir != null) {
            val saved = withContext(Dispatchers.IO) { disk.read(dir, CatalogDiskCache.key(client), now) }
            if (saved != null && streams.isEmpty()) {
                streams = saved.streams
                if (now - saved.savedAt < FRESH_ON_LAUNCH_MS) {
                    // Recent enough to stand, so launch is not spent downloading; refreshed once TTL_MS passes.
                    streamsAt = now
                } else {
                    streamsAt = 0L // stale on purpose: the next caller refreshes
                    AppScope.io.launch { refresh(client) }
                }
                return cached()
            }
        }
        return refresh(client)
    }

    private suspend fun refresh(client: XtreamClient): List<XtreamClient.LiveStream> =
        fetchLock.withLock {
            val now = System.currentTimeMillis()
            // Someone else finished a download while this caller waited for the lock.
            if (streams.isNotEmpty() && streamsAt != 0L && now - streamsAt < TTL_MS) return@withLock cached()
            val fresh =
                withContext(Dispatchers.IO) {
                    suspendRunCatching { client.liveStreams(null) }
                }
            if (ProviderSession.current !== client) return@withLock cached()
            // A dead provider and an empty playlist must not read the same to the viewer.
            refreshFailed = fresh.isFailure
            val list = fresh.getOrDefault(emptyList())
            if (list.isNotEmpty()) {
                streams = list
                streamsAt = System.currentTimeMillis()
                CatalogDiskCache.dir?.let { dir ->
                    withContext(Dispatchers.IO) { disk.write(dir, CatalogDiskCache.key(client), streamsAt, list) }
                }
            }
            cached()
        }

    /** The provider's groups as the user arranged them. */
    suspend fun groups(client: XtreamClient): List<XtreamClient.Category> =
        ChannelGroups.apply(rawGroups(client), AppPreferences.provider.channelGroupConfig())

    /** Every group the provider has, untouched: what the group manager lists. */
    suspend fun rawGroups(client: XtreamClient): List<XtreamClient.Category> {
        claim(client)
        val now = System.currentTimeMillis()
        if (groups.isNotEmpty() && now - groupsAt < TTL_MS) return groups
        if (groups.isEmpty()) {
            CatalogDiskCache.dir?.let { dir ->
                val saved = withContext(Dispatchers.IO) { groupsDisk.read(dir, CatalogDiskCache.key(client), now) }
                if (saved != null && groups.isEmpty()) {
                    groups = saved.streams
                    // A saved set stands for the rest of the launch, like the saved channel list: the next screen that
                    // asks (the guide opening after Home) reads it instead of waiting on its own round trip.
                    groupsAt = now
                    // An old set is refreshed behind the caller, never in front of the next one.
                    if (now - saved.savedAt >= TTL_MS) AppScope.io.launch { refreshGroups(client) }
                    return groups
                }
            }
        }
        return refreshGroups(client)
    }

    private suspend fun refreshGroups(client: XtreamClient): List<XtreamClient.Category> =
        groupLock.withLock {
            val now = System.currentTimeMillis()
            // A download that finished while this caller waited for the lock is good enough, so the saved set's
            // background refresh does not repeat one a foreground caller already made.
            if (groups.isNotEmpty() && now - groupsAt < TTL_MS) return@withLock groups
            val fresh =
                withContext(Dispatchers.IO) {
                    suspendRunCatching { client.liveCategories() }.getOrDefault(emptyList())
                }
            if (ProviderSession.current !== client) return@withLock groups
            if (fresh.isNotEmpty()) {
                val at = System.currentTimeMillis()
                groups = fresh
                groupsAt = at
                CatalogDiskCache.dir?.let { dir ->
                    withContext(Dispatchers.IO) { groupsDisk.write(dir, CatalogDiskCache.key(client), at, fresh) }
                }
            }
            groups
        }

    /** Forgets the cached lists so the next screen reloads them, e.g. after the language selection changed. */
    fun invalidate() {
        streamsAt = 0L
        groupsAt = 0L
    }

    /** The already-loaded list, never a network call. Empty until a screen has loaded it. */
    fun cached(): List<XtreamClient.LiveStream> {
        val src = streams
        val cats = groups
        val config = AppPreferences.provider.channelGroupConfig()
        // Inherit the global language filter when englishOnly is on; otherwise null means “all languages”.
        val inheritedLanguages = if (AppPreferences.language.englishOnly) AppPreferences.language.contentLanguages else null
        if (viewSrc !== src || viewGroups !== cats || viewConfig != config) {
            view = ChannelGroups.visible(src, config, cats, inheritedLanguages)
            viewSrc = src
            viewGroups = cats
            viewConfig = config
        }
        return view
    }

    /** Looks up a channel even when its group is hidden, so a saved link or a recent still plays. */
    fun byId(id: Long): XtreamClient.LiveStream? {
        val src = streams
        if (idSource !== src) {
            val index =
                buildMap {
                    src.forEach { s -> putIfAbsent(s.streamId, s) }
                }
            idIndex = index
            idSource = src
        }
        return idIndex[id]
    }

    @Volatile private var idSource: List<XtreamClient.LiveStream>? = null

    @Volatile private var idIndex: Map<Long, XtreamClient.LiveStream> = emptyMap()
}
