package com.carteltv.tv.engine.playback

import com.carteltv.tv.data.stremio.TorrentRef
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** What the player keeps about an add-on source besides its link: its texts for badge packs, the headers its server wants, and any subtitles the stream shipped. */
@Serializable
data class SourceDetails(
    val texts: List<String> = emptyList(),
    val requestHeaders: Map<String, String> = emptyMap(),
    /** Subtitles the add-on embedded on this stream, not from the `subtitles` resource. */
    val subtitles: List<SideSubtitle> = emptyList(),
)

/** One stream-embedded subtitle, as the protocol's subtitle object names it. */
@Serializable
data class SideSubtitle(
    val url: String,
    val lang: String = "",
    val name: String? = null,
)

/** Another way to play the same title, tried when the one on screen dies: a direct link, an NZB, or a torrent for the debrid bridge. */
@Serializable
data class AlternateSource(
    val url: String? = null,
    val torrent: TorrentRef? = null,
    val nzbUrl: String? = null,
    val filename: String? = null,
    val details: SourceDetails = SourceDetails(),
)

/** A link the player can open, and what is known about the source it came from. */
data class PlayableSource(
    val url: String,
    val details: SourceDetails,
)

object AlternateSourceSelector {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(AlternateSource.serializer())

    fun encode(list: List<AlternateSource>): String = json.encodeToString(serializer, list)

    fun decode(raw: String?): List<AlternateSource> =
        if (raw.isNullOrBlank()) emptyList() else runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())

    fun encodeDetails(details: SourceDetails): String = json.encodeToString(SourceDetails.serializer(), details)

    fun decodeDetails(raw: String?): SourceDetails =
        if (raw.isNullOrBlank()) {
            SourceDetails()
        } else {
            runCatching {
                json.decodeFromString(SourceDetails.serializer(), raw)
            }.getOrDefault(SourceDetails())
        }

    /**
     * Walks [remaining] until one yields a playable link, resolving NZB/torrent sources with [resolve]. Returns that
     * source and what is left after it, so a source that fails is never tried twice. Unresolvable sources are skipped.
     */
    suspend fun firstPlayable(
        remaining: List<AlternateSource>,
        resolve: suspend (AlternateSource) -> String?,
    ): Pair<PlayableSource?, List<AlternateSource>> {
        var rest = remaining
        while (rest.isNotEmpty()) {
            val candidate = rest.first()
            rest = rest.drop(1)
            val link =
                candidate.url?.takeIf { it.isNotBlank() }
                    ?: resolve(candidate)
            if (!link.isNullOrBlank()) return PlayableSource(link, candidate.details) to rest
        }
        return null to rest
    }
}
