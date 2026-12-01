package com.carteltv.tv.data.watch

/**
 * What a source's stream title actually says. Providers and file names carry language tags, release
 * junk and episode codes ("EN - Show (2019) S01E02", "Movie.Name.2023.2160p.WEB-DL.mkv"); the player
 * shows these parts, never the raw string. Matching and history keep the raw title.
 */
data class MediaTitle(
    val name: String,
    val year: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
) {
    /** "S1 · E2 · Episode name", or null for anything that is not an episode. */
    fun episodeLine(onlineEpisodeTitle: String? = null): String? {
        if (season == null || episode == null) return null
        return listOfNotNull("S$season", "E$episode", onlineEpisodeTitle ?: episodeTitle).joinToString(" · ")
    }

    companion object {
        private val EXTENSION = Regex("""(?i)\.(mkv|mp4|m4v|avi|mov|webm|ts)$""")

        // "[Group]", "|EN|", "EN - ", "EN| ", "UK: ", "4K-NF - ". Three letters before a colon stay ("FBI: ...").
        private val SOURCE_TAG = Regex(
            """^\s*(?:\[[^\]]*]|\|[A-Z0-9+ -]{2,10}\||[A-Z]{2}:|(?:4K|[A-Z]{2,3})(?:-[A-Z0-9+]{1,4})?(?:\s*\||\s+-\s))\s*""",
        )
        /**
         * A bare language code some feeds set in front of a title ("EN My Name Is Earl"). Only codes that are never the
         * first word of an English title are listed: "IT Crowd", "NO TIME TO DIE", "US Marshals" and "EL CAMINO" keep theirs.
         */
        private val LANGUAGE_LEAD = Regex("""^(?:AR|BN|CS|EN|ES|FR|HI|HU|JA|KO|NL|PL|PT|RO|RU|SV|TA|TE|TH|TR|UA|UR|VI|ZH)\s+""")
        private val EPISODE = Regex("""(?i)(?<![a-z0-9])S(\d{1,2})\s?E(\d{1,4})(?![a-z0-9])""")
        private val RELEASE = Regex(
            """(?i)[\[(]?(?<![a-z0-9])(2160p|1080p|720p|480p|4k|uhd|fhd|web-?dl|web-?rip|blu-?ray|bdrip|brrip|hdtv|dvdrip|remux|x26[45]|h\.?26[45]|hevc|hdr(?:10)?|proper|repack|multi)(?![a-z0-9]).*$""",
        )
        private val BRACKET_YEAR = Regex("""[\[(]((?:19|20)\d{2})[\])]""")
        private val DASH_YEAR = Regex("""\s-\s((?:19|20)\d{2})\s*$""")
        private val LAST_YEAR = Regex("""(?<=\s)((?:19|20)\d{2})\s*$""")
        private val EMPTY_BRACKETS = Regex("""[\[(]\s*[\])]""")
        private val SPACES = Regex("""\s{2,}""")

        fun parse(raw: String): MediaTitle {
            var s = EXTENSION.replace(raw.trim(), "")
            if (' ' !in s) s = s.replace('.', ' ').replace('_', ' ')
            repeat(2) { s = SOURCE_TAG.replace(s, "") }
            s = LANGUAGE_LEAD.replace(s, "")

            val code = EPISODE.find(s)
            var head = if (code != null) s.substring(0, code.range.first) else s
            val tail = if (code != null) s.substring(code.range.last + 1) else ""

            val releaseName = RELEASE.containsMatchIn(head)
            head = tidy(RELEASE.replace(head, ""))
            // A bare trailing year is only a year in a release name; otherwise it is the title ("Blade Runner 2049").
            val yearMatch =
                BRACKET_YEAR.find(head) ?: DASH_YEAR.find(head) ?: LAST_YEAR.find(head).takeIf { releaseName }
            if (yearMatch != null) head = tidy(head.removeRange(yearMatch.range))
            val name = head.ifBlank { raw.trim() }

            // Providers often repeat the show and code inside the episode name.
            var episodeTitle = tidy(RELEASE.replace(tail, ""))
            EPISODE.findAll(episodeTitle).lastOrNull()?.let { episodeTitle = tidy(episodeTitle.substring(it.range.last + 1)) }

            return MediaTitle(
                name = name,
                year = yearMatch?.groupValues?.get(1),
                season = code?.groupValues?.get(1)?.toInt(),
                episode = code?.groupValues?.get(2)?.toInt(),
                episodeTitle = episodeTitle.takeUnless { it.isBlank() || it.equals(name, ignoreCase = true) },
            )
        }

        private fun tidy(s: String): String =
            SPACES.replace(EMPTY_BRACKETS.replace(s, " "), " ").trim(' ', '-', ':', '|', '.', '_', '–')
    }
}
