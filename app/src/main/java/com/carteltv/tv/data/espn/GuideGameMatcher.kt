package com.carteltv.tv.data.espn

import kotlin.math.abs

/**
 * Scores guide programmes against one fixture. Evidence is tiered, strongest first: a shared provider event id,
 * both participants in the title, both in the sub-title, both in the description, then one participant beside the
 * competition. Inside a tier a competition mention, a fitting time and a live label add; a replay, a highlights
 * programme, a studio show, another sport or another gender/age bracket subtract or reject.
 *
 * A description-only listing binds only when it is the window's one such listing and names the competition too
 * (the "Saturday Night Live" case). Anything that fits but is not certain comes back as ambiguous, so the viewer
 * is asked instead of being sent to the wrong match. Pure logic, no Android types.
 */
object GuideGameMatcher {

    /** One guide programme on one channel, with the fields a sports match reads. */
    data class Listing(
        val streamId: Long,
        val channelName: String,
        val title: String,
        val subtitle: String? = null,
        val description: String? = null,
        val categories: List<String> = emptyList(),
        /** The provider's id for the event, when a guide carries one; null for XMLTV as it is usually served. */
        val eventId: String? = null,
        val startMs: Long,
        val stopMs: Long,
    )

    /** Which evidence bound a listing to the fixture. */
    enum class Tier { EVENT_ID, TITLE, SUBTITLE, DESCRIPTION, FUZZY }

    /** What kind of coverage the listing is, so a replay is never offered as the live match. */
    enum class Kind { LIVE, DELAY, REPLAY, HIGHLIGHTS, STUDIO, UNKNOWN }

    /** How firmly a listing is the fixture; only [CONFIRMED] may be auto-linked. */
    enum class Confidence { CONFIRMED, LIKELY, POSSIBLE }

    data class Candidate(
        val listing: Listing,
        val score: Int,
        val tier: Tier,
        val kind: Kind,
        val confidence: Confidence,
        val reasons: List<String>,
    )

    /** The guide's verdict for a fixture: one broadcast, a choice to offer, or nothing to stand on. */
    sealed interface Resolution {
        data class Linked(val best: Candidate, val others: List<Candidate>) : Resolution
        data class Ambiguous(val candidates: List<Candidate>, val reason: String) : Resolution
        object None : Resolution
    }

    /** The channel resolver's view of one listing the guide confirms. */
    data class Hit(val streamId: Long, val score: Int, val reason: String)

    /** Listings at or above this score count as "the game is on this channel". */
    const val ON_GUIDE = 60

    private const val ID_SCORE = 100
    private const val TITLE_SCORE = 76
    private const val SUBTITLE_SCORE = 70
    private const val DESCRIPTION_SCORE = 50
    private const val FUZZY_SCORE = 38

    private const val VERSUS = 8
    private const val COMPETITION = 7
    private const val ONE_SIDE_IN_TITLE = 12
    private const val TIME_FITS = 16
    private const val TIME_NEAR = -6
    private const val TIME_FAR = -40
    private const val LIVE = 6
    private const val DELAY = -10
    private const val REPLAY = -26
    private const val HIGHLIGHTS = -34
    private const val STUDIO = -38

    private const val LINK = 70
    private const val AMBIGUOUS = 36
    private const val MAX_CANDIDATES = 6
    private const val DESCRIPTION_CHARS = 900

    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE

    private val HIGHLIGHTS_WORDS = Regex(
        "\\b(highlights?|hlts?|best of|top 10|goals of the|as it happened)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val REPLAY_WORDS = Regex(
        "\\b(replay|re-?air|rerun|classic|encore|condensed|recap|archive|rewind|throwback|re-?broadcast|" +
            "full match|full game|rewatch)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val DELAY_WORDS = Regex(
        "\\b(delayed?|tape[- ]delay|as[- ]live|same[- ]day (airing|coverage)|recorded earlier)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val STUDIO_WORDS = Regex(
        "\\b(pre-?game|post-?game|pre-?match|post-?match|countdown|kick-?off show|game ?day live|halftime show|" +
            "gameday|previews?|breakdown|analysis|reaction|studio|build-?up|soccer saturday)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val LIVE_WORDS = Regex("\\b(live|en directo|diretta)\\b", RegexOption.IGNORE_CASE)
    private val VERSUS_TOKENS = setOf("vs", "v", "at", "versus", "x", "@")

    private enum class TimeFit { FITS, NEAR, FAR }

    private fun positions(
        hay: List<String>,
        phrases: List<List<String>>,
    ): List<IntRange> = phrases.mapNotNull { run -> indexOfRun(hay, run)?.let { it until it + run.size } }

    private fun indexOfRun(
        hay: List<String>,
        needle: List<String>,
    ): Int? {
        if (needle.isEmpty() || needle.size > hay.size) return null
        for (i in 0..hay.size - needle.size) {
            if (hay.subList(i, i + needle.size) == needle) return i
        }
        return null
    }

    /** A "vs"/"at"/"@" token sitting between the two sides' mentions, in either order. */
    private fun hasVersusBetween(
        hay: List<String>,
        a: List<IntRange>,
        b: List<IntRange>,
    ): Boolean {
        for (x in a) for (y in b) {
            val (first, second) = if (x.first <= y.first) x to y else y to x
            if (first.last + 1 > second.first) continue
            if ((first.last + 1 until second.first).any { hay[it] in VERSUS_TOKENS }) return true
        }
        return false
    }

    /** What kind of coverage a listing is. Provider categories win over words, and delay is not live. */
    fun kindOf(l: Listing): Kind {
        // Whole category words, not a substring: a "Liverpool" category must not read as "live".
        val words = l.categories.flatMap(FixtureIdentity::tokens).toSet()
        val categoryPhrase = l.categories.joinToString(" ").lowercase()
        val text = listOfNotNull(l.title, l.subtitle).joinToString(" ")
        return when {
            "highlight" in words || "highlights" in words || HIGHLIGHTS_WORDS.containsMatchIn(text) ->
                Kind.HIGHLIGHTS
            "replay" in words || "classic sport event" in categoryPhrase || REPLAY_WORDS.containsMatchIn(text) ->
                Kind.REPLAY
            "delay" in words || "delayed" in words || DELAY_WORDS.containsMatchIn(text) -> Kind.DELAY
            "sports non-event" in categoryPhrase || STUDIO_WORDS.containsMatchIn(text) -> Kind.STUDIO
            "live" in words || LIVE_WORDS.containsMatchIn(text) -> Kind.LIVE
            else -> Kind.UNKNOWN
        }
    }

    /**
     * Whether the listing's slot fits the fixture. A live fixture fits a slot running now; an upcoming or
     * finished one fits any slot that covers its kickoff, or starts within 45 minutes of it, because pre-match
     * coverage and overruns are the norm.
     */
    private fun timeFit(
        fixture: FixtureIdentity.Fixture,
        l: Listing,
        nowMs: Long,
    ): TimeFit {
        val kick = fixture.startMs
        if (fixture.state == "in") {
            return when {
                l.startMs <= nowMs && l.stopMs >= nowMs -> TimeFit.FITS
                l.stopMs >= nowMs - 2 * HOUR && l.startMs <= nowMs + HOUR -> TimeFit.NEAR
                else -> TimeFit.FAR
            }
        }
        if (kick <= 0L) return if (l.stopMs >= nowMs) TimeFit.NEAR else TimeFit.FAR
        if (l.startMs <= kick + 30 * MINUTE && l.stopMs >= kick) return TimeFit.FITS
        val delta = abs(l.startMs - kick)
        return when {
            delta <= 45 * MINUTE -> TimeFit.FITS
            delta <= 3 * HOUR -> TimeFit.NEAR
            else -> TimeFit.FAR
        }
    }

    /** Score one listing against one fixture; null when it cannot be about this fixture at all. */
    fun match(
        fixture: FixtureIdentity.Fixture,
        l: Listing,
        nowMs: Long,
    ): Candidate? {
        val home = fixture.home ?: return null
        val away = fixture.away ?: return null

        val declaredBrackets = FixtureIdentity.categoriesIn(
            listOfNotNull(l.title, l.subtitle, l.description?.take(DESCRIPTION_CHARS)).joinToString(" "),
        )
        // A listing that declares a bracket is a different game from one that declares none: "Arsenal Women"
        // never carries the men's fixture, and a fixture whose own feed declares nothing gets no bracket either.
        if (declaredBrackets.isNotEmpty() &&
            (fixture.category == FixtureIdentity.Category.OPEN ||
                declaredBrackets.none { FixtureIdentity.compatible(fixture.category, it) })
        ) {
            return null
        }
        val declaredSport = FixtureIdentity.declaredSport(
            l.categories.joinToString(" ") + " " + l.title + " " + l.subtitle.orEmpty(),
        )
        if (declaredSport != null && FixtureIdentity.sportsConflict(fixture.sport, declaredSport)) return null

        val title = FixtureIdentity.tokens(l.title)
        val subtitle = FixtureIdentity.tokens(l.subtitle.orEmpty())
        val description = FixtureIdentity.tokens(l.description.orEmpty().take(DESCRIPTION_CHARS))

        val homeTitle = positions(title, home.phrases)
        val awayTitle = positions(title, away.phrases)
        val homeSub = positions(subtitle, home.phrases)
        val awaySub = positions(subtitle, away.phrases)
        val homeDesc = positions(description, home.phrases)
        val awayDesc = positions(description, away.phrases)

        val bothTitle = homeTitle.isNotEmpty() && awayTitle.isNotEmpty()
        val bothSub = homeSub.isNotEmpty() && awaySub.isNotEmpty()
        val bothDesc = homeDesc.isNotEmpty() && awayDesc.isNotEmpty()
        val oneTitle = homeTitle.isNotEmpty() || awayTitle.isNotEmpty()

        // The competition is a hint, never proof: it disambiguates two fixtures of the same sport.
        val competition = fixture.competitionPhrases.any { run ->
            indexOfRun(title, run) != null || indexOfRun(subtitle, run) != null ||
                indexOfRun(description, run) != null ||
                indexOfRun(FixtureIdentity.tokens(l.channelName), run) != null
        }

        val idMatch = fixture.providerEventId != null && l.eventId == fixture.providerEventId

        val tier = when {
            idMatch -> Tier.EVENT_ID
            bothTitle -> Tier.TITLE
            bothSub -> Tier.SUBTITLE
            bothDesc -> Tier.DESCRIPTION
            competition && oneTitle -> Tier.FUZZY
            else -> return null
        }
        // A description or a single side only binds with the competition behind it; without one it could be any
        // show that mentions the teams.
        if ((tier == Tier.DESCRIPTION || tier == Tier.FUZZY) && !competition) return null

        var score = when (tier) {
            Tier.EVENT_ID -> ID_SCORE
            Tier.TITLE -> TITLE_SCORE
            Tier.SUBTITLE -> SUBTITLE_SCORE
            Tier.DESCRIPTION -> DESCRIPTION_SCORE
            Tier.FUZZY -> FUZZY_SCORE
        }
        val reasons = ArrayList<String>(4)
        when (tier) {
            Tier.EVENT_ID -> reasons += "the provider's own event id"
            Tier.TITLE -> reasons += "both sides in the title"
            Tier.SUBTITLE -> reasons += "both sides in the sub-title"
            Tier.DESCRIPTION -> reasons += "both sides in the description"
            Tier.FUZZY -> reasons += "one side and the competition"
        }
        if (bothTitle && hasVersusBetween(title, homeTitle, awayTitle)) {
            score += VERSUS
            reasons += "a vs/at between them"
        }
        if ((tier == Tier.DESCRIPTION || tier == Tier.FUZZY) && oneTitle) {
            score += ONE_SIDE_IN_TITLE
            reasons += "one side in the title"
        }
        if (competition && tier != Tier.FUZZY) {
            score += COMPETITION
            reasons += "the competition"
        }
        when (timeFit(fixture, l, nowMs)) {
            TimeFit.FITS -> {
                score += TIME_FITS
                reasons += "at the fixture's time"
            }

            TimeFit.NEAR -> {
                score += TIME_NEAR
                reasons += "near the fixture's time"
            }

            TimeFit.FAR -> {
                score += TIME_FAR
                reasons += "at another time"
            }
        }
        val kind = kindOf(l)
        when (kind) {
            Kind.LIVE -> {
                score += LIVE
                reasons += "live"
            }

            Kind.DELAY -> {
                score += DELAY
                reasons += "a delayed airing"
            }

            Kind.REPLAY -> {
                score += REPLAY
                reasons += "a replay"
            }

            Kind.HIGHLIGHTS -> {
                score += HIGHLIGHTS
                reasons += "highlights"
            }

            Kind.STUDIO -> {
                score += STUDIO
                reasons += "a studio show"
            }

            Kind.UNKNOWN -> Unit
        }
        if (score < 0) score = 0

        val confidence = when {
            tier == Tier.EVENT_ID -> Confidence.CONFIRMED
            tier == Tier.DESCRIPTION || tier == Tier.FUZZY -> Confidence.POSSIBLE
            kind == Kind.STUDIO || kind == Kind.HIGHLIGHTS || kind == Kind.REPLAY || kind == Kind.DELAY ->
                Confidence.LIKELY

            else -> Confidence.CONFIRMED
        }
        return Candidate(l, score, tier, kind, confidence, reasons)
    }

    /** The guide's verdict for one fixture against the listings that air around it. */
    fun resolve(
        fixture: FixtureIdentity.Fixture,
        listings: List<Listing>,
        nowMs: Long,
    ): Resolution {
        val scored = listings
            .distinctBy { Triple(it.streamId, it.startMs, it.title) }
            .mapNotNull { match(fixture, it, nowMs) }
            .filter { it.score >= AMBIGUOUS }
            .sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.listing.startMs })
        if (scored.isEmpty()) return Resolution.None

        // The unique-description rule: one generic title naming both sides can bind, because there is nothing to
        // choose between. Two of them could be different games, so both stay a question.
        val descriptionOnly = scored.count { it.tier == Tier.DESCRIPTION } == 1
        val ranked = scored.map { candidate ->
            if (candidate.tier == Tier.DESCRIPTION && descriptionOnly) {
                candidate.copy(confidence = Confidence.CONFIRMED)
            } else {
                candidate
            }
        }
        val best = ranked.firstOrNull { it.confidence == Confidence.CONFIRMED && it.score >= LINK }
        return when {
            best != null -> Resolution.Linked(best, ranked.filter { it !== best }.take(MAX_CANDIDATES))
            else -> Resolution.Ambiguous(ranked.take(MAX_CANDIDATES), ambiguityOf(ranked))
        }
    }

    private fun ambiguityOf(ranked: List<Candidate>): String = when {
        ranked.size > 1 && ranked[0].score == ranked[1].score -> "two listings fit equally"
        ranked.first().tier == Tier.DESCRIPTION -> "the guide only names the sides in a description"
        ranked.first().tier == Tier.FUZZY -> "the guide only names one side and the competition"
        else -> "no listing names the fixture firmly"
    }

    /** The confirmed listings as channel matches, best first; an ambiguous fixture yields none. */
    fun rank(
        fixture: FixtureIdentity.Fixture,
        listings: List<Listing>,
        nowMs: Long,
    ): List<Hit> = when (val resolution = resolve(fixture, listings, nowMs)) {
        is Resolution.Linked -> (listOf(resolution.best) + resolution.others)
            .filter { it.score >= ON_GUIDE }
            .map { Hit(it.listing.streamId, it.score, it.reasons.joinToString(", ")) }

        else -> emptyList()
    }
}
