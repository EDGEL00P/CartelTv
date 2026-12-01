package com.carteltv.tv.data.espn

import java.text.Normalizer
import java.util.Locale

/**
 * Who plays whom, in the form a guide can be searched with: the token runs each side is named by (full name,
 * nickname, abbreviation), the competition's own names, and the gender/age/reserve bracket that keeps a men's
 * fixture from matching a women's, youth or reserve listing that names the same club.
 *
 * Pure logic; no Android types.
 */
object FixtureIdentity {

    /** The bracket a fixture belongs to. [OPEN] means the feed did not say, never "men's". */
    enum class Category { OPEN, MEN, WOMEN, YOUTH, RESERVE, ESPORTS }

    /** One side: how to look for it, and the bracket it plays in. */
    data class Participant(
        val display: String,
        val phrases: List<List<String>>,
        val category: Category,
    )

    /** A fixture as the guide matcher sees it. */
    data class Fixture(
        /** Stable id for corrections and logs: the provider's event id, else name and kickoff. */
        val key: String,
        /** The sport as the league path names it ("soccer", "basketball"); blank when unknown. */
        val sport: String,
        /** The league label the app already uses ("PremierLeague"). */
        val competition: String,
        /** The competition's names as token runs ("premier league", "epl"). */
        val competitionPhrases: List<List<String>>,
        /** The bracket the fixture itself declares, from its league and its sides. */
        val category: Category,
        val home: Participant?,
        val away: Participant?,
        val startMs: Long,
        /** The feed's state: "pre", "in" or "post". */
        val state: String,
        /** An identifier the guide might genuinely share, when the provider publishes one. */
        val providerEventId: String?,
    ) {
        val participants: List<Participant> get() = listOfNotNull(home, away)
    }

    /** Words that only pad a club name; dropping them lets "FC Barcelona" and "Barcelona" meet. */
    private val FILLER = setOf(
        "fc", "cf", "sc", "afc", "club", "the", "de", "la", "el", "cd", "ac", "bk", "if", "ff", "sk", "fk",
        "ca", "ec", "ss", "ssc", "us", "as", "calcio",
    )

    /** A club's last word that says nothing on its own; a listing naming only "City" identifies no side. */
    private val GENERIC_NICKNAMES = setOf(
        "city", "united", "town", "county", "rovers", "wanderers", "athletic", "albion", "forest", "palace",
        "hotspur", "sporting", "racing", "real", "inter", "olympique", "dynamo", "dinamo", "sport", "sports",
    )

    /** Spellings feeds disagree on. Added as extra search runs; the original name is still searched as it is. */
    private val ALIASES = mapOf(
        "utd" to "united",
        "munchen" to "munich",
        "koln" to "cologne",
        "wien" to "vienna",
    )

    /** A competition's other names, keyed by the league label the app stores. */
    private val COMPETITION_ALIASES = mapOf(
        "PremierLeague" to listOf("premier league", "epl"),
        "ChampionsLeague" to listOf("champions league", "ucl"),
        "EuropaLeague" to listOf("europa league", "uel"),
        "ConferenceLeague" to listOf("conference league", "uecl"),
        "NFL" to listOf("nfl", "national football league"),
        "NBA" to listOf("nba", "national basketball association"),
        "NHL" to listOf("nhl", "national hockey league"),
        "MLB" to listOf("mlb", "major league baseball"),
        "WNBA" to listOf("wnba"),
        "NCAAF" to listOf("ncaa football", "college football"),
        "NCAAB" to listOf("ncaa basketball", "college basketball"),
        "NCAAW" to listOf("women's college basketball", "ncaa women"),
        "MLS" to listOf("mls", "major league soccer"),
        "WSL" to listOf("wsl", "women's super league"),
        "NWSL" to listOf("nwsl", "national women's soccer league"),
        "UFC" to listOf("ufc"),
        "Boxing" to listOf("boxing"),
        "SixNations" to listOf("six nations"),
        "WorldCup" to listOf("world cup", "fifa world cup"),
    )

    private val WOMEN = Regex(
        "\\b(women'?s|womens|women|ladies|damen|feminine|femenino|femminile|dames|wsl|nwsl|wnba|wbb|ncaaw|w-league)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val YOUTH = Regex(
        "\\b(u-?(1[5-9]|2[0-3])|under-?(1[5-9]|2[0-3])|youth|juniors?|academy|colts)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val RESERVE = Regex("\\b(reserves?|b[- ]team|ii|development squad)\\b", RegexOption.IGNORE_CASE)
    private val ESPORTS = Regex("\\b(e-?sports?|esports|gaming)\\b", RegexOption.IGNORE_CASE)
    private val MEN = Regex("\\b(men'?s|mens|men)\\b", RegexOption.IGNORE_CASE)

    /**
     * Sports a guide names outright, mapped to the league path's word for them. Deliberately narrow: a bare
     * "football" is soccer in one country and American football in another, so it never rejects anything.
     */
    private val SPORT_WORDS = mapOf(
        "basketball" to "basketball",
        "baseball" to "baseball",
        "softball" to "softball",
        "ice hockey" to "hockey",
        "hockey" to "hockey",
        "tennis" to "tennis",
        "golf" to "golf",
        "cricket" to "cricket",
        "rugby league" to "rugby-league",
        "rugby union" to "rugby",
        "rugby" to "rugby",
        "boxing" to "boxing",
        "mma" to "mma",
        "ufc" to "mma",
        "motorsport" to "racing",
        "formula 1" to "racing",
        "nascar" to "racing",
        "cycling" to "cycling",
        "darts" to "darts",
        "snooker" to "snooker",
        "netball" to "netball",
        "volleyball" to "volleyball",
        "lacrosse" to "lacrosse",
        "afl" to "australian-football",
        "nrl" to "rugby-league",
    )

    private val nonWord = Regex("[^\\p{L}\\p{Nd}]+")
    private val marks = Regex("\\p{Mn}+")

    /** Lower-case, accent-folded tokens: "München 1860" -> ["munchen", "1860"]. */
    fun tokens(raw: String): List<String> {
        val folded = Normalizer.normalize(raw.lowercase(Locale.ROOT).replace('&', ' '), Normalizer.Form.NFD)
            .replace(marks, "")
        return nonWord.split(folded).filter { it.isNotEmpty() }
    }

    /** Token runs a side can be named by: the full name, the alias-expanded name, the nickname, the abbreviation. */
    fun phrasesFor(full: String?, abbr: String?): List<List<String>> {
        val out = LinkedHashSet<List<String>>()
        val base = full?.let { tokens(it).filterNot { t -> t in FILLER } }.orEmpty()
        if (base.isNotEmpty()) {
            out += base
            val expanded = base.map { ALIASES[it] ?: it }
            if (expanded != base) out += expanded
        }
        // The last word is the distinctive part ("Lakers", "Chelsea"); a generic one ("City") is not evidence.
        base.lastOrNull()?.takeIf { it.length >= 4 && it !in GENERIC_NICKNAMES }?.let { out += listOf(it) }
        abbr?.let { a -> tokens(a).singleOrNull()?.takeIf { it.length >= 3 }?.let { out += listOf(it) } }
        return out.toList()
    }

    /** Every bracket the text declares. A name can be both youth and women's; the caller decides. */
    fun categoriesIn(text: String): Set<Category> {
        if (text.isBlank()) return emptySet()
        val out = LinkedHashSet<Category>()
        if (WOMEN.containsMatchIn(text)) out += Category.WOMEN
        if (YOUTH.containsMatchIn(text)) out += Category.YOUTH
        if (RESERVE.containsMatchIn(text)) out += Category.RESERVE
        if (ESPORTS.containsMatchIn(text)) out += Category.ESPORTS
        if (MEN.containsMatchIn(text)) out += Category.MEN
        return out
    }

    /** The one bracket a name is filed under; a reserve or youth side outranks the gender that also applies. */
    fun categoryOf(text: String): Category {
        val set = categoriesIn(text)
        return when {
            Category.ESPORTS in set -> Category.ESPORTS
            Category.RESERVE in set -> Category.RESERVE
            Category.YOUTH in set -> Category.YOUTH
            Category.WOMEN in set -> Category.WOMEN
            Category.MEN in set -> Category.MEN
            else -> Category.OPEN
        }
    }

    /**
     * Whether a listing's bracket can describe this fixture. [OPEN] is no evidence, not a conflict; two
     * declared but different brackets are a conflict (a men's listing never carries a women's game).
     */
    fun compatible(
        fixture: Category,
        listing: Category,
    ): Boolean = fixture == Category.OPEN || listing == Category.OPEN || fixture == listing

    /** A competition's search runs: its display name, its stored label and its known short names. */
    fun competitionPhrases(label: String): List<List<String>> {
        val out = LinkedHashSet<List<String>>()
        out += tokens(LeagueCatalog.displayName(label))
        out += tokens(label)
        COMPETITION_ALIASES[label]?.forEach { out += tokens(it) }
        return out.filter { it.isNotEmpty() }
    }

    /** The sport a listing names outright ("basketball", "tennis"), or null when it names none. */
    fun declaredSport(text: String): String? {
        val flat = " " + tokens(text).joinToString(" ") + " "
        return SPORT_WORDS.entries.firstOrNull { (word, _) -> flat.contains(" $word ") }?.value
    }

    /** Whether a listing naming [listingSport] cannot describe a fixture in [fixtureSport]. */
    fun sportsConflict(
        fixtureSport: String,
        listingSport: String,
    ): Boolean {
        if (fixtureSport.isBlank()) return false
        fun family(s: String) = when (s) {
            "rugby-league", "rugby" -> "rugby"
            "football" -> "american-football"
            else -> s
        }
        return family(fixtureSport) != family(listingSport)
    }

    /** The fixture for a scoreboard game, with its league's sport and its declared bracket. */
    fun of(
        game: EspnScoreboardClient.Score,
        league: String,
    ): Fixture {
        val path = game.leaguePath ?: LeagueCatalog.pathFor(league)
        val bracket = categoryOf(
            listOfNotNull(LeagueCatalog.displayName(league), game.nameA, game.nameB, game.name).joinToString(" "),
        )
        fun side(
            name: String?,
            abbr: String?,
        ): Participant? {
            if (name.isNullOrBlank()) return null
            val own = categoryOf(name)
            return Participant(name, phrasesFor(name, abbr), if (own == Category.OPEN) bracket else own)
        }
        return Fixture(
            key = game.key,
            sport = path.substringBefore('/'),
            competition = league,
            competitionPhrases = competitionPhrases(league),
            category = bracket,
            home = side(game.nameA, game.abbrA),
            away = side(game.nameB, game.abbrB),
            startMs = game.startMs,
            state = game.state,
            providerEventId = game.eventId,
        )
    }
}
