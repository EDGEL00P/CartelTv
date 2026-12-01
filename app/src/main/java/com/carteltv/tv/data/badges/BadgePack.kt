package com.carteltv.tv.data.badges

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * How a pack frames a badge. Nuvio and Fusion packs write "filled", "bordered" or "filled and bordered".
 * A missing or unknown style keeps the outline, because Nuvio draws a set border colour whatever the style says.
 */
@Serializable
enum class TagStyle(
    val fills: Boolean,
    val borders: Boolean,
) {
    FILLED(fills = true, borders = false),
    BORDERED(fills = false, borders = true),
    FILLED_AND_BORDERED(fills = true, borders = true),
    ;

    companion object {
        fun parse(raw: String?): TagStyle =
            when (raw?.trim()?.lowercase()) {
                "filled" -> FILLED
                "filled and bordered" -> FILLED_AND_BORDERED
                else -> BORDERED
            }
    }
}

/** One rule of a pack: when [pattern] finds a match in a stream's text, the stream shows this badge. Colours are ARGB. */
@Serializable
data class BadgeFilter(
    val id: String,
    val groupId: String,
    val name: String,
    val pattern: String,
    val imageUrl: String?,
    val tagColor: Int?,
    val textColor: Int?,
    val borderColor: Int?,
    val tagStyle: TagStyle,
    val enabled: Boolean,
)

/** A badge pack as imported: the link it came from and its filters in the pack's own priority order. */
@Serializable
data class BadgePack(
    val sourceUrl: String,
    val filters: List<BadgeFilter>,
)

/** Reads the community pack format (Nuvio, Fusion): `{ "groups": [...], "filters": [...] }`. */
internal object BadgePackFormat {
    sealed interface Parsed {
        data class Pack(
            val pack: BadgePack,
        ) : Parsed

        data object NotAPack : Parsed

        data object NoFilters : Parsed
    }

    @Serializable
    private data class Payload(
        val filters: List<FilterPayload> = emptyList(),
    )

    @Serializable
    private data class FilterPayload(
        val id: String? = null,
        val groupId: String? = null,
        val name: String? = null,
        val pattern: String? = null,
        val imageURL: String? = null,
        val tagColor: String? = null,
        val textColor: String? = null,
        val borderColor: String? = null,
        val tagStyle: String? = null,
        val isEnabled: Boolean? = null,
    )

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(
        sourceUrl: String,
        body: String,
    ): Parsed {
        val payload =
            try {
                json.decodeFromString<Payload>(body)
            } catch (_: SerializationException) {
                return Parsed.NotAPack
            } catch (_: IllegalArgumentException) {
                return Parsed.NotAPack
            }
        val filters = payload.filters.mapNotNull(::filterOf)
        return if (filters.isEmpty()) Parsed.NoFilters else Parsed.Pack(BadgePack(sourceUrl, filters))
    }

    private fun filterOf(raw: FilterPayload): BadgeFilter? {
        val name = raw.name?.trim().orEmpty()
        val pattern = raw.pattern?.trim().orEmpty()
        if (name.isEmpty() || badgeRegex(pattern) == null) return null
        return BadgeFilter(
            id = raw.id.orEmpty(),
            groupId = raw.groupId.orEmpty(),
            name = name,
            pattern = pattern,
            imageUrl = raw.imageURL?.trim()?.takeIf { it.isNotEmpty() },
            tagColor = colorOf(raw.tagColor),
            textColor = colorOf(raw.textColor),
            borderColor = colorOf(raw.borderColor),
            tagStyle = TagStyle.parse(raw.tagStyle),
            enabled = raw.isEnabled ?: true,
        )
    }

    /** `#RRGGBB` is opaque; `#AARRGGBB` carries its own alpha, as Android colours do. */
    internal fun colorOf(raw: String?): Int? {
        val hex = raw?.trim()?.removePrefix("#") ?: return null
        val argb =
            when (hex.length) {
                RGB_DIGITS -> "FF$hex"
                ARGB_DIGITS -> hex
                else -> return null
            }
        return argb.toLongOrNull(HEX)?.toInt()
    }

    private const val RGB_DIGITS = 6
    private const val ARGB_DIGITS = 8
    private const val HEX = 16
}

private val NESTED_QUANTIFIER = Regex("""\((?:[^()]*\|)*[^()]*[+*{][^()]*\)\s*[+*{]""")

/**
 * A pack's pattern as a rule, or null when it does not compile or quantifies a group that already quantifies
 * (`(.+)+`): those run for minutes on a long name, and a pack is someone else's file.
 */
internal fun badgeRegex(pattern: String): Regex? {
    if (pattern.isEmpty() || NESTED_QUANTIFIER.containsMatchIn(pattern)) return null
    return runCatching { Regex(pattern) }.getOrNull()
}
