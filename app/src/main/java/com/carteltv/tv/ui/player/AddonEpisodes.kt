package com.carteltv.tv.ui.player

import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.stremio.AddonLibrary
import com.carteltv.tv.data.stremio.StremioClient
import com.carteltv.tv.data.stremio.StreamOrdering
import com.carteltv.tv.engine.playback.AlternateSource
import com.carteltv.tv.engine.playback.SourceDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** An add-on ref the player can resolve by itself: the protocol type, the id it answers, and an episode's place. */
internal data class AddonTarget(
    val type: String,
    /** The id the stream resource is asked for: the title's own id, with `:season:episode` appended for an episode. */
    val streamId: String,
    /** The film or series id itself. A metadata id may carry a scheme (`kitsu:123`), so it is never split on `:`. */
    val id: String,
    val season: Int? = null,
    val episode: Int? = null,
)

/** A resolved add-on source, with the copies after it for playback to fall back to. */
internal data class AddonPlay(
    val url: String,
    val details: SourceDetails,
    val alternates: List<AlternateSource>,
)

/** The episode after the one that finished: its ref, its label, and a link already resolved. */
internal data class AddonNextEpisode(
    val url: String,
    val refId: String,
    val title: String,
    val alternates: List<AlternateSource>,
)

/**
 * Resolves an add-on title for the player without opening the picker: the episode that follows a finished one, and a
 * fresh link for a title whose own has expired. Ordering is the picker's own rule ([StreamOrdering] with the viewer's
 * sort and filters), so a chained episode opens on the copy the picker would have offered first.
 */
internal object AddonEpisodes {
    /**
     * Where [refId] points in the protocol, or null for a ref that is not an add-on's. `series:<id>/<s>:<e>` is an
     * add-on episode only when its id is not a number: a numeric one is an Xtream episode with its own resolver.
     */
    fun targetOf(refId: String): AddonTarget? {
        if (refId.startsWith("stremio:")) {
            val id = refId.removePrefix("stremio:").trim()
            return if (id.isEmpty()) null else AddonTarget("movie", id, id)
        }
        if (!refId.startsWith("series:")) return null
        val body = refId.removePrefix("series:")
        val id = body.substringBefore('/').trim()
        if (id.isEmpty() || id.toLongOrNull() != null) return null
        val parts = body.substringAfter('/', "").split(':')
        val season = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val episode = parts.getOrNull(1)?.toIntOrNull() ?: return null
        return AddonTarget("series", "$id:$season:$episode", id, season, episode)
    }

    /** A fresh link for the title on screen. Null when no add-on serves it or nothing resolved. */
    suspend fun resolve(target: AddonTarget): AddonPlay? =
        playable(ordered(suspendRunCatching { streams(target) }.getOrDefault(emptyList())))

    /**
     * The next episode, from the add-on's own numbering: the following entry in season order, so a season finale
     * rolls into the next season instead of stopping the binge. [titleFormat] is `R.string.player_episode_title`.
     */
    suspend fun nextEpisode(
        currentRef: String,
        showName: String,
        titleFormat: String,
    ): AddonNextEpisode? {
        val target = targetOf(currentRef)?.takeIf { it.type == "series" } ?: return null
        val season = target.season ?: return null
        val episode = target.episode ?: return null
        val videos =
            withContext(Dispatchers.IO) {
                suspendRunCatching { AddonLibrary.meta("series", target.id) }
                    .getOrNull()
                    ?.videos
                    .orEmpty()
                    .filter { (it.season ?: 0) > 0 && (it.episode ?: 0) > 0 }
                    .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))
            }
        val at = videos.indexOfFirst { it.season == season && it.episode == episode }
        if (at < 0) return null
        val following = videos.getOrNull(at + 1) ?: return null
        val nextSeason = following.season ?: return null
        val nextEpisode = following.episode ?: return null
        val link =
            resolve(
                AddonTarget(
                    "series",
                    "${target.id}:$nextSeason:$nextEpisode",
                    target.id,
                    nextSeason,
                    nextEpisode,
                ),
            ) ?: return null
        val name = following.title?.trim()?.takeIf { it.isNotBlank() }
        return AddonNextEpisode(
            url = link.url,
            refId = "series:${target.id}/$nextSeason:$nextEpisode",
            // A file the add-on does not name still gets the episode's place, in the same words as the provider path.
            title =
                if (name == null) {
                    "$showName S$nextSeason E$nextEpisode"
                } else {
                    titleFormat.format(showName, nextSeason, nextEpisode, name)
                },
            alternates = link.alternates,
        )
    }

    private suspend fun streams(target: AddonTarget): List<StremioClient.StreamTuple> =
        withContext(Dispatchers.IO) {
            val addons = AddonLibrary.refresh()
            coroutineScope {
                AddonLibrary
                    .serving("stream", target.type, target.streamId, addons)
                    .map { addon ->
                        async {
                            suspendRunCatching {
                                addon.client
                                    .streams(target.type, target.streamId)
                                    .map { it.copy(addon = addon.manifest.name) }
                            }.getOrDefault(emptyList())
                        }
                    }.awaitAll()
                    .flatten()
            }
        }

    private fun ordered(rows: List<StremioClient.StreamTuple>): List<StremioClient.StreamTuple> =
        StreamOrdering.apply(
            rows,
            StreamOrdering.sortOf(AppPreferences.stream.sort),
            StreamOrdering.Filters(
                resolutions = AppPreferences.stream.resolutions,
                hdrOnly = AppPreferences.stream.hdrOnly,
                cachedOnly = AppPreferences.stream.cachedOnly,
                hiddenSources = AppPreferences.stream.hiddenSources,
            ),
        )

    /** The first row that yields a playable link, with the copies after it kept as fallbacks. */
    private suspend fun playable(rows: List<StremioClient.StreamTuple>): AddonPlay? {
        val usable =
            rows.filter {
                it.ytId == null && it.externalUrl == null &&
                    (it.url != null || it.nzbUrl != null || it.infoHash != null)
            }
        usable.forEachIndexed { index, row ->
            val url =
                row.url?.takeIf { it.isNotBlank() }
                    ?: row.nzbUrl?.let { AddonLibrary.resolveNzb(it, row.filename) }
                    ?: row.torrent?.let { AddonLibrary.resolveTorrent(it) }
            if (!url.isNullOrBlank()) {
                val alternates =
                    usable.drop(index + 1).take(MAX_ALTERNATES).map {
                        AlternateSource(it.url, it.torrent, it.nzbUrl, it.filename, it.details)
                    }
                return AddonPlay(url, row.details, alternates)
            }
        }
        return null
    }

    private const val MAX_ALTERNATES = 4
}
