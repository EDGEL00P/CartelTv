package com.carteltv.tv.data.xtream

import com.carteltv.tv.data.youtube.YouTubeVideoId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What a member has to look like for a model to read it. A missing value (JSON null) fits every shape. */
internal enum class JsonShape {
    TEXT,
    NUMBER,
    OBJECT,
    LIST,
    ;

    fun fits(value: JsonElement): Boolean =
        value is JsonNull ||
            when (this) {
                TEXT -> value is JsonPrimitive
                NUMBER -> value is JsonPrimitive && value.content.toDoubleOrNull() != null
                OBJECT -> value is JsonObject
                LIST -> value is JsonArray
            }
}

/**
 * [el] without the members whose shape its model cannot read. Panels disagree on shapes — PHP sends an empty list
 * where an object belongs, a string where a list belongs, "" where a number belongs — and one odd member must not
 * cost the whole title its details: the member goes missing instead, as an unknown one would.
 */
internal fun readable(
    el: JsonElement,
    shapes: Map<String, JsonShape>,
): JsonElement {
    val obj = el as? JsonObject ?: return el
    val kept = obj.filter { (key, value) -> shapes[key]?.fits(value) ?: true }
    return if (kept.size == obj.size) obj else JsonObject(kept)
}

internal val VOD_INFO_SHAPES =
    mapOf(
        "name" to JsonShape.TEXT,
        "plot" to JsonShape.TEXT,
        "cast" to JsonShape.TEXT,
        "director" to JsonShape.TEXT,
        "genre" to JsonShape.TEXT,
        "duration" to JsonShape.TEXT,
        "releasedate" to JsonShape.TEXT,
        "youtube_trailer" to JsonShape.TEXT,
        "duration_secs" to JsonShape.TEXT,
        "backdrop_path" to JsonShape.LIST,
        "video" to JsonShape.OBJECT,
        "audio" to JsonShape.OBJECT,
    )

internal val SERIES_INFO_SHAPES =
    mapOf(
        "series_id" to JsonShape.NUMBER,
        "name" to JsonShape.TEXT,
        "cover" to JsonShape.TEXT,
        "plot" to JsonShape.TEXT,
        "cast" to JsonShape.TEXT,
        "director" to JsonShape.TEXT,
        "genre" to JsonShape.TEXT,
        "releaseDate" to JsonShape.TEXT,
        "last_modified" to JsonShape.TEXT,
        "rating" to JsonShape.TEXT,
        "rating_5based" to JsonShape.NUMBER,
        "backdrop_path" to JsonShape.LIST,
        "youtube_trailer" to JsonShape.TEXT,
        "episode_run_time" to JsonShape.TEXT,
        "category_id" to JsonShape.TEXT,
    )

/** Some panels send the episode's `info` as a bare string, some send the art mirrors as non-strings. */
internal val EPISODE_SHAPES =
    mapOf(
        "info" to JsonShape.OBJECT,
        "movie_image" to JsonShape.TEXT,
        "cover_big" to JsonShape.TEXT,
    )

internal val EPISODE_INFO_SHAPES =
    mapOf(
        "movie_image" to JsonShape.TEXT,
        "plot" to JsonShape.TEXT,
        "duration" to JsonShape.TEXT,
        "duration_secs" to JsonShape.TEXT,
    )

/** The first web link in a panel's list of pictures; panels pad the list with blanks and bare file names. */
internal fun firstLink(links: List<String>?): String? = links?.firstOrNull { it.startsWith("http://") || it.startsWith("https://") }

/** The YouTube video id a panel's trailer field names: a bare id, or a watch, short, live or embed link. */
internal fun youTubeKey(raw: String?): String? = YouTubeVideoId.normalize(raw)

/** A title's running time in whole minutes: from its length in seconds, else from its "01:52:10" or "112" duration. */
internal fun runtimeMinutes(
    seconds: String?,
    duration: String?,
): Int? {
    seconds?.trim()?.toIntOrNull()?.takeIf { it > 0 }?.let { return (it + SECONDS_PER_MINUTE / 2) / SECONDS_PER_MINUTE }
    val parts = duration?.trim()?.split(':')?.map { it.toIntOrNull() ?: return null } ?: return null
    val minutes =
        when (parts.size) {
            1 -> parts[0]
            3 -> parts[0] * MINUTES_PER_HOUR + parts[1] + if (parts[2] >= SECONDS_PER_MINUTE / 2) 1 else 0
            else -> return null
        }
    return minutes.takeIf { it > 0 }
}

private const val SECONDS_PER_MINUTE = 60
private const val MINUTES_PER_HOUR = 60
