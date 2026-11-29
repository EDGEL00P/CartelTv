package com.carteltv.tv.data.xtream

import android.content.Context
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.OkHttpTransport
import com.carteltv.tv.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/** When to fetch the provider's XMLTV again. A recent failure backs the retry off, and survives restarts. */
object EpgFreshness {
    const val REFRESH_MS = 6 * 60 * 60_000L
    const val RETRY_MS = 30 * 60_000L

    fun due(nowMs: Long, okMs: Long, failMs: Long): Boolean {
        if (failMs > okMs && nowMs - failMs < RETRY_MS) return false
        return nowMs - okMs >= REFRESH_MS
    }
}

/**
 * Downloads the provider's `xmltv.php`, streams it into a staging table, and only then replaces the programmes
 * of channels the file actually covers. A failed or empty download leaves the existing guide untouched.
 */
object EpgSync {
    private const val PAST_MS = 24 * 60 * 60_000L
    private const val AHEAD_MS = 7 * 24 * 60 * 60_000L
    private val gate = Mutex()

    suspend fun refreshIfDue(ctx: Context, client: XtreamClient, force: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        if (!force && !EpgFreshness.due(now, AppPreferences.epgSyncOkMs, AppPreferences.epgSyncFailMs)) return false
        // A forced run waits for the one in flight, which may have started before the change that forces this one.
        if (force) gate.lock() else if (!gate.tryLock()) return false
        try {
            val ok = withContext(Dispatchers.IO) {
                try { sync(ctx, client, force) }
                catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e }
                catch (_: Exception) { false }
            }
            if (ok) AppPreferences.epgSyncOkMs = System.currentTimeMillis() else AppPreferences.epgSyncFailMs = System.currentTimeMillis()
            return ok
        } finally {
            gate.unlock()
        }
    }

    /** Most guides one sync reads: each extra is a full download and parse on a TV box. */
    const val MAX_SOURCES = 6

    /**
     * The guides to read, in priority order: the provider's (or the custom URL that replaces it) first, then the
     * extra guides. Only valid http(s) links, each once, up to [MAX_SOURCES].
     */
    fun sources(primary: String, extras: List<String>): List<String> =
        (listOf(primary) + extras).map { it.trim() }
            .filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .distinctBy { it.lowercase() }
            .take(MAX_SOURCES)

    /** Raised when the matching rules change, so unchanged guides are still read once more. */
    private const val MATCH_VERSION = 2

    /**
     * Channels still worth name-matching against the next guide: not settled already (viewer override, platform
     * schedule, or an id-grade match with programmes), and not carrying an id an earlier guide had programmes for.
     */
    fun pending(own: List<EpgMatcher.Channel>, matched: Map<Long, String>, seenGuideIds: Set<String>): List<EpgMatcher.Channel> =
        own.filter { ch ->
            ch.streamId !in matched && (ch.epgId.isNullOrBlank() || ch.epgId.trim().lowercase() !in seenGuideIds)
        }

    /**
     * The guide channel to use out of those matched across all guides: only ones that had programmes, strongest
     * evidence first, then the higher score, then the earlier guide.
     */
    fun choose(found: List<EpgMatcher.Match>, servedIds: Set<String>): String? =
        found.filter { it.epgId in servedIds }
            .minWithOrNull(compareBy<EpgMatcher.Match> { it.tier }.thenByDescending { it.score })
            ?.epgId

    private fun matchKey(overrides: Map<Long, String>) = "$MATCH_VERSION:${overrides.toSortedMap()}".hashCode()

    private const val UA = com.carteltv.tv.data.network.OkHttpTransport.USER_AGENT

    /** The validator a server reports for [url] without sending the body, or blank when it offers none. */
    private suspend fun probeValidator(url: String): String {
        val (code, headers, _) = HttpSupport.requestFull(
            url, "HEAD",
            mapOf("User-Agent" to UA),
            connectMs = 8_000, readMs = 10_000,
        )
        return if (code == -1 || code !in 200..299) ""
        else headers["ETag"]?.firstOrNull() ?: headers["Last-Modified"]?.firstOrNull() ?: ""
    }

    /** True when every guide reports the validator it had at the last full read, so a download would change nothing. */
    private suspend fun allUnchanged(urls: List<String>, channels: Int): Boolean {
        if (urls.isEmpty() || channels != AppPreferences.epgSyncChannels) return false
        if (matchKey(AppPreferences.epgOverrides) != AppPreferences.epgSyncMatchKey) return false
        for (url in urls) {
            val known = AppPreferences.epgValidator(url)
            if (known.isBlank()) return false
            val current = try { probeValidator(url) }
            catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e }
            catch (_: Exception) { "" }
            if (current != known) return false
        }
        return true
    }

    private suspend fun sync(ctx: Context, client: XtreamClient, force: Boolean): Boolean {
        val db = EpgIndexDatabase.get(ctx)
        val own = db.channelsForMatching()
        if (db.epgIdIndex().isEmpty() && own.isEmpty()) return false
        val urls = sources(guideUrl(client, AppPreferences.customXmltvUrl), AppPreferences.extraGuideUrls)
        if (!force && allUnchanged(urls, own.size)) return true
        val overrides = AppPreferences.epgOverrides
        val aliases = runCatching { ctx.assets.open(EpgAliases.ASSET).bufferedReader().useLines(EpgAliases::parse) }
            .getOrDefault(EpgAliases.NONE)
        // Idle event slots start on their platform's schedule; a viewer's choice beats everything.
        val fixed = EventSlots.platformAliases(own) + overrides
        val run = Run(own, aliases, fixed, System.currentTimeMillis())
        var kept = 0
        db.openStage().use { stage ->
            for (url in urls) {
                // One guide failing (offline, bad file) never stops the others.
                kept += try { readGuide(url, stage, run) }
                catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e }
                catch (_: Exception) { 0 }
            }
        }
        if (kept == 0) { db.dropStage(); return false }
        db.replaceAliases(run.aliasesToStore())
        db.replaceGuideChannels(run.guideNames)
        db.applyStage(System.currentTimeMillis() - PAST_MS)
        // A guide that failed or reported no validator is cleared, so the next sync reads it again.
        urls.forEach { AppPreferences.setEpgValidator(it, run.validators[it].orEmpty()) }
        AppPreferences.epgSyncChannels = own.size
        AppPreferences.epgSyncMatchKey = matchKey(overrides)
        return true
    }

    /** What one sync has learnt so far, guide by guide. */
    private class Run(
        val own: List<EpgMatcher.Channel>,
        val aliases: EpgAliases,
        val fixed: Map<Long, String>,
        val now: Long,
    ) {
        val validators = HashMap<String, String>()
        val guideNames = LinkedHashMap<String, String>() // every declared guide channel, for the viewer's picker
        val servedIds = HashSet<String>()                // ids that already received programmes: the first guide wins
        val settled = HashMap<Long, String>(fixed)
        private val found = HashMap<Long, MutableList<EpgMatcher.Match>>()
        private val ownIds = own.mapNotNullTo(HashSet()) { it.epgId?.trim()?.lowercase()?.takeIf(String::isNotEmpty) }

        /** Matches one guide's channels and returns every id whose programmes are worth keeping from it. */
        fun match(guide: List<EpgMatcher.MajorEventChannel>): Set<String> {
            guide.forEach { guideNames.putIfAbsent(it.id.lowercase(), it.displayNames.firstOrNull() ?: it.id) }
            val wanted = HashSet<String>(ownIds)
            fixed.values.forEach { wanted += it.lowercase() }
            for ((stream, match) in EpgMatcher.matchDetailed(pending(own, settled, servedIds), guide, aliases)) {
                found.getOrPut(stream) { ArrayList(1) } += match
                wanted += match.epgId
            }
            return wanted
        }

        fun settle() {
            for ((stream, matches) in found) {
                matches.firstOrNull { it.tier <= EpgMatcher.Tier.CALLSIGN && it.epgId in servedIds }
                    ?.let { settled.putIfAbsent(stream, it.epgId) }
            }
        }

        /** One guide channel per stream that is not served by its own id. */
        fun aliasesToStore(): Map<Long, String> {
            val out = HashMap<Long, String>()
            for (ch in own) {
                if (ch.epgId?.trim()?.lowercase() in servedIds) continue
                found[ch.streamId]?.let { choose(it, servedIds) }?.let { out[ch.streamId] = it }
            }
            fixed.forEach { (stream, id) -> out[stream] = id.lowercase() }
            return out
        }
    }

    /** Streams one guide into [stage]; returns the programmes kept. */
    private suspend fun readGuide(url: String, stage: EpgIndexDatabase.Stage, run: Run): Int {
        val stream = try {
            HttpSupport.getStream(url, mapOf("User-Agent" to UA), connectMs = 15_000, readMs = 60_000)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            return 0
        }

        if (stream.code !in 200..299) {
            stream.close()
            return 0
        }
        var kept = 0
        val keptIds = HashSet<String>()
        try {
            stream.use { response ->
                // OkHttp transparently decompresses gzip; the body is already the decoded XML stream.
                val guide = ArrayList<EpgMatcher.MajorEventChannel>()
                var wanted: Set<String>? = null
                XmltvReader.parse(
                    response.body,
                    onChannel = { id, names, icon -> guide += EpgMatcher.MajorEventChannel(id, names, icon) },
                    onProgramme = { pr ->
                        // Guides list every channel ahead of the programmes, so the names are all in by now.
                        val keep = wanted ?: run.match(guide).also { wanted = it }
                        val id = pr.channel.lowercase()
                        if (id in keep && id !in run.servedIds && pr.stopMs > run.now - PAST_MS && pr.startMs < run.now + AHEAD_MS) {
                            stage.add(id, pr.startMs, pr.stopMs, pr.title, pr.desc)
                            keptIds += id
                            kept++
                        }
                    },
                )
            }
        } finally {
            // Also after a read that broke off: a later guide must not stage the same ids a second time.
            run.servedIds += keptIds
            run.settle()
        }
        run.validators[url] = stream.headers["ETag"]?.firstOrNull() ?: stream.headers["Last-Modified"]?.firstOrNull() ?: ""
        return kept
    }

    /** The custom URL when it is a valid http(s) link, otherwise the provider's own XMLTV endpoint. */
    fun guideUrl(client: XtreamClient, custom: String): String {
        if (custom.startsWith("http://", true) || custom.startsWith("https://", true)) return custom
        return client.defaultGuideUrl()
    }
}
