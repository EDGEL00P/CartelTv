package com.carteltv.tv.data.badges

/** One matched badge, ready to draw. Colours are ARGB; a null colour is not drawn. */
data class StreamBadge(
    val name: String,
    val imageUrl: String?,
    val fill: Int?,
    val text: Int?,
    val border: Int?,
)

/**
 * The active pack's filters, compiled once. Matching follows Nuvio's reader: each text is matched on its own, so
 * packs' `^(?=…)(?!…)` lookaheads see one release name at a time; every enabled filter that matches shows, in pack
 * order, once per artwork (or per name for text badges).
 */
class BadgeMatcher(
    filters: List<BadgeFilter>,
) {
    private class Rule(
        val groupId: String,
        val regex: Regex,
        val badge: StreamBadge,
    )

    private val rules: List<Rule> =
        filters.filter { it.enabled }.mapNotNull { f ->
            Rule(
                groupId = f.groupId,
                regex = badgeRegex(f.pattern) ?: return@mapNotNull null,
                badge =
                    StreamBadge(
                        name = f.name,
                        imageUrl = f.imageUrl,
                        fill = f.tagColor?.takeIf { f.tagStyle.fills },
                        text = f.textColor,
                        border = f.borderColor?.takeIf { f.tagStyle.borders },
                    ),
            )
        }

    val isEmpty: Boolean get() = rules.isEmpty()

    /** Badges for a source in a list, from everything known about it: see [candidates]. */
    fun forSource(texts: List<String>): List<StreamBadge> {
        if (rules.isEmpty()) return emptyList()
        val candidates = candidates(texts)
        return distinct(rules.filter { rule -> candidates.any(rule.regex::containsMatchIn) })
    }

    /**
     * Badges for the playing source. What the decoder reports ([playback]) decides first; the source's own texts then
     * add only groups the decoder said nothing about, so a multi-track file's name cannot claim a resolution or
     * language that is not playing, while release kinds the decoder cannot know (WEB-DL, REMUX) still show.
     */
    fun forPlayback(
        playback: String,
        texts: List<String>,
    ): List<StreamBadge> {
        if (rules.isEmpty()) return emptyList()
        val decoded = collapse(playback)
        val decoderHits = rules.filterTo(HashSet()) { it.regex.containsMatchIn(decoded) }
        val covered = decoderHits.mapNotNullTo(HashSet()) { it.groupId.takeIf(String::isNotEmpty) }
        val candidates = candidates(texts)
        return distinct(
            rules.filter { rule ->
                rule in decoderHits ||
                    (rule.groupId !in covered && candidates.any(rule.regex::containsMatchIn))
            },
        )
    }

    private fun distinct(hits: List<Rule>): List<StreamBadge> = hits.map { it.badge }.distinctBy { it.imageUrl ?: it.name }

    companion object {
        val EMPTY = BadgeMatcher(emptyList())

        private val WHITESPACE = Regex("\\s+")

        private fun collapse(text: String) = text.replace(WHITESPACE, " ").trim()

        /**
         * Each text with its whitespace collapsed (a description's line breaks would stop `.` in a lookahead), blanks
         * and repeats dropped, and, when there are several, all of them joined as one more text for patterns that
         * need words from two of them.
         */
        fun candidates(texts: List<String>): List<String> {
            val each = texts.map(::collapse).filter(String::isNotEmpty).distinct()
            return if (each.size > 1) each + each.joinToString(" ") else each
        }
    }
}
