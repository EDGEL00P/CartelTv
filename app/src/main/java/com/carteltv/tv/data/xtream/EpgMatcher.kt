package com.carteltv.tv.data.xtream

import com.carteltv.tv.util.TextRegex
import java.text.Normalizer
import java.util.Locale

/**
 * Finds the guide channel for provider channels whose own `epg_channel_id` is missing or names nothing in the
 * guide file. A direct id that exists in the guide always wins and is never touched. The leftovers go through
 * these tiers, strongest evidence first, and the first tier that answers decides:
 *
 * 1. [Tier.ID_STEM]    the provider id and a guide id agree once country and quality tags are dropped.
 * 2. [Tier.CALLSIGN]   both name the same US station callsign ("KNXV" = "KNXV-DT").
 * 3. [Tier.EXACT_NAME] the cleaned channel name equals a guide display-name or id stem.
 * 4. [Tier.ALIAS]      another name the channel is known by ([EpgAliases]) equals one.
 * 5. [Tier.FUZZY]      the best-scoring guide channel by token overlap and trigram similarity, accepted only when
 *                      it clears [FUZZY_MIN], beats the runner-up by [FUZZY_MARGIN], and passes the guards below.
 *
 * A shared logo file only separates candidates that would otherwise be ambiguous. Viewer overrides are applied
 * by [EpgSync], ahead of all of this.
 *
 * Guards that apply to every name-based tier:
 * - Countries: refused when both sides name a country and they differ ("US|Discovery" never takes another
 *   country's schedule). A name must be unambiguous among the guides left after country filtering, even when
 *   their ids carry no country tag.
 * - Numbers: "TSN 1" is never "TSN 2", "CTV +1" is never "CTV". Number words count as digits ("BBC One" = "BBC 1").
 * - Time-zone feeds: "CTV East" is never "CTV West". An untagged name or guide is the main (East) schedule, so a
 *   fuzzy match crosses tagged and untagged for East only; ambiguity (both East and West) is refused by the margin.
 * - Stations: a name carrying a US callsign never takes a guide channel carrying a different one.
 */
object EpgMatcher {
    data class Channel(
        val streamId: Long,
        val name: String,
        val epgId: String?,
        val icon: String? = null,
    )

    data class MajorEventChannel(
        val id: String,
        val displayNames: List<String>,
        val icon: String? = null,
    )

    enum class Tier { ID_STEM, CALLSIGN, EXACT_NAME, ALIAS, FUZZY }

    /** A guide channel for a stream, how it was found, and (for [Tier.FUZZY]) how confident the score was. */
    data class Match(
        val epgId: String,
        val tier: Tier,
        val score: Double = 1.0,
    )

    const val FUZZY_MIN = 0.86
    const val FUZZY_MARGIN = 0.07

    /** Set overlap alone cannot tell "News Sports" from "Sports News" or a word said twice; see [jaroWinkler]. */
    private const val ORDER_MIN = 0.90
    private const val QUALIFIER_PENALTY = 0.08
    private const val COUNTRY_BONUS = 0.04
    private const val MAX_CANDIDATES = 300
    private const val COMMON_TOKEN = 500

    // The last token of a guide id: "us", "us2", "us_locals1".
    private val COUNTRY_TOKEN = Regex("^[a-z]{2}(?:_[a-z]+)?\\d?$")
    private val QUALITY_TOKENS = setOf("hd", "sd", "fhd", "uhd", "4k")

    /** Words that carry no identity: "Discovery Channel" and "Discovery" are one name. */
    private val FILLER = setOf("tv", "television", "channel", "network", "the", "hd", "sd", "fhd", "uhd", "4k", "hevc")
    private val NUMBER_WORDS =
        mapOf(
            "one" to "1",
            "two" to "2",
            "three" to "3",
            "four" to "4",
            "five" to "5",
            "six" to "6",
            "seven" to "7",
            "eight" to "8",
            "nine" to "9",
            "ten" to "10",
        )

    // Only words that never double as part of a channel's own name. "Central" ("Comedy Central"), "North" and
    // "South" are left out: reading them as feed tags would split a name from itself.
    private val FEED_WORDS =
        mapOf(
            "east" to "east",
            "eastern" to "east",
            "west" to "west",
            "western" to "west",
            "pacific" to "pacific",
            "atlantic" to "atlantic",
        )
    private val PLUS_NUMBER = Regex("\\+\\s*(\\d)")
    private val LETTER_DIGIT = Regex("(?<=\\p{L})(?=\\d)|(?<=\\d)(?=\\p{L})")
    private val NUMERIC = Regex("^(?:\\d+|plus\\d+)$")

    /** Prefixes providers use for something else, though they are also country codes (Tuvalu, Sudan). */
    private val NOT_COUNTRIES = setOf("tv", "sd")
    private val ISO_COUNTRIES = Locale.getISOCountries().map { it.lowercase(Locale.ROOT) }
    private val COUNTRIES = ISO_COUNTRIES.toHashSet() - NOT_COUNTRIES
    private val ISO3_TO_ISO2 =
        ISO_COUNTRIES
            .mapNotNull { two ->
                runCatching { Locale("", two).isO3Country.lowercase(Locale.ROOT) to two }.getOrNull()
            }.toMap()
    private val COUNTRY_SYNONYMS = mapOf("uk" to "uk", "gb" to "uk", "gbr" to "uk", "eng" to "uk")

    // A callsign counts when written as one ("(KNXV)", "KNXV-DT"); a bare one only beside a US network name.
    private val CALL_MARKED =
        Regex(
            "\\(\\s*([KW][A-Z]{2,3})(?:-(?:DT|TV|CD|LD|HD)(\\d?))?\\s*\\)" +
                "|(?<![A-Za-z0-9])([KW][A-Z]{2,3})-(?:DT|TV|CD|LD)(\\d?)(?![A-Za-z0-9])",
        )
    private val CALL_SUFFIX = Regex("(?<![A-Za-z0-9])[KW][A-Z]{2,3}-(DT|CD|LD)")
    private val CALL_BARE = Regex("(?<![A-Za-z0-9])[KW][A-Z]{3}(?![A-Za-z0-9])")
    private val US_NETWORK = Regex("(?i)(?<![a-z])(abc|cbs|nbc|fox|pbs|cw|mynetwork)(?![a-z])")
    private val NOT_CALLSIGNS = setOf("WEST", "KIDS", "WILD", "WEEK", "WINE")

    private val GENERIC_LOGOS = setOf("channel", "default", "image", "noimage", "nologo", "tvlogo")

    /** Guide id without its country suffix and quality tokens: "cnn.hd.us2" and "cnn.us" both give "cnn". */
    internal fun stem(id: String): String {
        val parts =
            id
                .lowercase()
                .trim()
                .split('.')
                .filter { it.isNotEmpty() }
                .toMutableList()
        if (parts.size > 1 && COUNTRY_TOKEN.matches(parts.last())) parts.removeAt(parts.lastIndex)
        return alnum(parts.filter { it !in QUALITY_TOKENS }.joinToString(""))
    }

    /** Two-letter country carried by a guide id's last dotted token, if any. */
    internal fun countryOfId(id: String): String? {
        val parts = id.lowercase().trim().split('.')
        val last = parts.lastOrNull() ?: return null
        return if (parts.size > 1 && COUNTRY_TOKEN.matches(last)) last.take(2) else null
    }

    internal fun nameKey(name: String): String = alnum(GuideModel.cleanName(name))

    private fun alnum(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** A two-letter country ("uk" for Britain), or null for a tag that is not one ("VIP", "PPV", "NBA"). */
    internal fun normCountry(c: String?): String? {
        val x = c?.lowercase(Locale.ROOT)?.trim() ?: return null
        COUNTRY_SYNONYMS[x]?.let { return it }
        val two = if (x.length == 3) ISO3_TO_ISO2[x] else x
        return two?.takeIf { it in COUNTRIES }?.let { COUNTRY_SYNONYMS[it] ?: it }
    }

    /** The US station callsign a name or id carries, with its subchannel when past the first ("knxv", "knxv2"). */
    internal fun callsign(name: String): String? {
        CALL_MARKED.find(name)?.let { m ->
            val (a, subA, b, subB) = m.destructured
            val call = a.ifEmpty { b }
            if (call !in NOT_CALLSIGNS) {
                return call.lowercase(Locale.ROOT) + subA.ifEmpty { subB }.takeIf { it != "1" }.orEmpty()
            }
        }
        if (!US_NETWORK.containsMatchIn(name)) return null
        return CALL_BARE
            .findAll(name)
            .map { it.value }
            .lastOrNull { it !in NOT_CALLSIGNS }
            ?.lowercase(Locale.ROOT)
    }

    private fun callsigns(g: MajorEventChannel): Set<String> = (g.displayNames + g.id).mapNotNullTo(HashSet(), ::callsign)

    private fun callSuffix(name: String): String? = CALL_SUFFIX.find(name)?.groupValues?.get(1)

    /**
     * One callsign can name a full-power station ("-DT") and a separate low-power one ("-CD", "-LD"). Keeps the
     * guides of the kind [name] writes; a bare or "-TV" callsign prefers the full-power station.
     */
    private fun sameService(
        candidates: List<MajorEventChannel>,
        name: String,
    ): List<MajorEventChannel> {
        val written = callSuffix(name)
        val lowPower = written == "CD" || written == "LD"
        return candidates
            .filter { callSuffix(it.id) == written }
            .ifEmpty { candidates.filter { (callSuffix(it.id) in setOf("CD", "LD")) == lowPower } }
            .ifEmpty { if (written == null) candidates else emptyList() }
    }

    /** The logo's file name, which survives different hosts; null when too generic to identify a channel. */
    private fun logoKey(url: String?): String? {
        val file = url?.substringBefore('?')?.substringAfterLast('/')?.substringBeforeLast('.') ?: return null
        val key = alnum(file)
        return key.takeIf { it.length >= 5 && it !in GENERIC_LOGOS && !it.startsWith("logo") && it.any(Char::isLetter) }
    }

    /**
     * Identity tokens of a channel name: accents folded, "&" read as "and", "+1" as "plus1", letters and digits
     * split apart ("TSN1" = "TSN 1"), number words as digits, filler words dropped.
     */
    internal fun tokens(name: String): List<String> {
        val folded =
            TextRegex.MARKS
                .replace(Normalizer.normalize(GuideModel.cleanName(name), Normalizer.Form.NFD), "")
                .lowercase()
                .replace("&", " and ")
        // Split letters from digits first, so the "plus1" built next is not torn apart again.
        val split = LETTER_DIGIT.replace(folded, " ")
        val plus = PLUS_NUMBER.replace(split) { "plus${it.groupValues[1]}" }.replace("+", " plus ")
        return plus
            .split(TextRegex.NON_ALNUM)
            .filter { it.isNotEmpty() }
            .map { NUMBER_WORDS[it] ?: FEED_WORDS[it] ?: it }
            .filter { it !in FILLER }
    }

    private class Profile(
        val tokens: List<String>,
    ) {
        val feeds = tokens.filterTo(HashSet()) { it in FEED_WORDS.values }
        val numeric = tokens.filterTo(HashSet()) { NUMERIC.matches(it) }

        /** The name without feed tags: a feed tag is judged on its own, not as part of the name's similarity. */
        val core = tokens.filter { it !in FEED_WORDS.values }
        val set = core.toSet()
        val text = core.joinToString(" ")
        val grams = trigrams(text)
    }

    private fun trigrams(s: String): Set<String> {
        val p = " $s "
        if (p.length < 3) return emptySet()
        return (0..p.length - 3).mapTo(HashSet()) { p.substring(it, it + 3) }
    }

    private fun dice(
        a: Set<String>,
        b: Set<String>,
    ): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.count { it in b }
        return 2.0 * inter / (a.size + b.size)
    }

    /**
     * Jaro-Winkler similarity of two token sequences. Jaccard works on sets and trigram Dice on unordered
     * substrings, so both read "News Sports" and "Sports News" as the same name; this second signal rejects
     * reordered and repeated words instead of relying on set overlap alone.
     */
    private fun jaroWinkler(
        a: String,
        b: String,
    ): Double {
        if (a == b) return 1.0
        val window = maxOf(a.length, b.length) / 2 - 1
        if (window < 0) return 0.0
        val aHit = BooleanArray(a.length)
        val bHit = BooleanArray(b.length)
        var hits = 0
        for (i in a.indices) {
            val from = maxOf(0, i - window)
            val to = minOf(i + window + 1, b.length)
            for (j in from until to) {
                if (bHit[j] || a[i] != b[j]) continue
                aHit[i] = true
                bHit[j] = true
                hits++
                break
            }
        }
        if (hits == 0) return 0.0
        var transposed = 0
        var j = 0
        for (i in a.indices) {
            if (!aHit[i]) continue
            while (!bHit[j]) j++
            if (a[i] != b[j]) transposed++
            j++
        }
        val jaro =
            (hits / a.length.toDouble() + hits / b.length.toDouble() + (hits - transposed / 2.0) / hits) / 3.0
        var prefix = 0
        while (prefix < minOf(4, minOf(a.length, b.length)) && a[prefix] == b[prefix]) prefix++
        return jaro + prefix * 0.1 * (1.0 - jaro)
    }

    /** Similarity of two name profiles in 0..1, or null when a guard forbids the pairing outright. */
    private fun similarity(
        a: Profile,
        b: Profile,
    ): Double? {
        if (a.set.isEmpty() || b.set.isEmpty()) return null
        if (a.numeric != b.numeric) return null
        var penalty = 0.0
        if (a.feeds != b.feeds) {
            if (a.feeds.isNotEmpty() && b.feeds.isNotEmpty()) return null
            penalty = QUALIFIER_PENALTY
        }
        if (jaroWinkler(a.text, b.text) < ORDER_MIN) return null
        val union = (a.set + b.set).size
        val jaccard = a.set.count { it in b.set }.toDouble() / union
        return 0.55 * jaccard + 0.45 * dice(a.grams, b.grams) - penalty
    }

    private class GuideEntry(
        val channel: MajorEventChannel,
        val country: String?,
        val profiles: List<Profile>,
        val calls: Set<String>,
    ) {
        val feeds = profiles.flatMapTo(HashSet()) { it.feeds }
    }

    /** Stream id to guide channel id, for the channels that needed (and found) a match. */
    fun match(
        channels: List<Channel>,
        guide: List<MajorEventChannel>,
        aliases: EpgAliases = EpgAliases.NONE,
    ): Map<Long, String> = matchDetailed(channels, guide, aliases).mapValues { it.value.epgId }

    /** As [match], with the tier and score behind each pairing. */
    fun matchDetailed(
        channels: List<Channel>,
        guide: List<MajorEventChannel>,
        aliases: EpgAliases = EpgAliases.NONE,
    ): Map<Long, Match> {
        if (channels.isEmpty() || guide.isEmpty()) return emptyMap()
        val guideIds = guide.mapTo(HashSet()) { it.id.lowercase() }
        val byStem = HashMap<String, MutableList<MajorEventChannel>>()
        val byName = HashMap<String, MutableList<MajorEventChannel>>()
        val byCall = HashMap<String, MutableList<MajorEventChannel>>()
        for (g in guide) {
            byStem.getOrPut(stem(g.id)) { ArrayList() } += g
            val keys = (g.displayNames + g.id.substringBeforeLast('.', g.id)).map(::nameKey).filter { it.isNotEmpty() }.toSet()
            for (k in keys) byName.getOrPut(k) { ArrayList() } += g
            for (call in callsigns(g)) byCall.getOrPut(call) { ArrayList() } += g
        }
        val fuzzy by lazy(LazyThreadSafetyMode.NONE) { buildFuzzyIndex(guide) }

        fun resolve(ch: Channel): Match? {
            val own = ch.epgId?.trim().orEmpty()
            if (own.isNotEmpty() && own.lowercase() in guideIds) return null
            val country = normCountry(GuideModel.countryTag(ch.name))
            val logo = logoKey(ch.icon)

            fun found(
                g: MajorEventChannel,
                tier: Tier,
            ) = Match(g.id.lowercase(), tier)
            byIdStem(own, country, logo, byStem)?.let { return found(it, Tier.ID_STEM) }
            val callSource = if (callsign(ch.name) != null) ch.name else own
            val call = callsign(callSource)
            if (call != null && (country == null || country == "us")) {
                pick(sameService(byCall[call].orEmpty(), callSource), "us", logo)?.let { return found(it, Tier.CALLSIGN) }
            }

            // A different station is never a match, however its names read.
            fun sameStation(candidates: List<MajorEventChannel>) =
                if (call == null) candidates else candidates.filter { g -> callsigns(g).let { it.isEmpty() || call in it } }
            val key = nameKey(ch.name)
            if (key.isNotEmpty()) {
                pick(sameStation(byName[key].orEmpty()), country, logo)?.let { return found(it, Tier.EXACT_NAME) }
                // Without a country, a name the guide itself holds several times stays ambiguous.
                val group = if (country != null || key !in byName) aliases.find(key, country) else null
                if (group != null) {
                    val named = group.keys.flatMap { byName[it].orEmpty() }.distinct()
                    pick(sameStation(named), country ?: group.country, logo)?.let { return found(it, Tier.ALIAS) }
                }
            }
            return fuzzyMatch(ch.name, country, call, logo, fuzzy)
        }

        val out = HashMap<Long, Match>()
        for (ch in channels) resolve(ch)?.let { out[ch.streamId] = it }
        return out
    }

    private class FuzzyIndex(
        val entries: List<GuideEntry>,
        val postings: Map<String, List<Int>>,
    )

    private fun buildFuzzyIndex(guide: List<MajorEventChannel>): FuzzyIndex {
        val entries =
            guide.map { g ->
                val names = (g.displayNames + g.id.substringBeforeLast('.', g.id)).filter { it.isNotBlank() }
                GuideEntry(
                    g,
                    normCountry(countryOfId(g.id)),
                    names.map { Profile(tokens(it)) }.filter { it.set.isNotEmpty() }.distinctBy { it.tokens },
                    callsigns(g),
                )
            }
        val postings = HashMap<String, MutableList<Int>>()
        entries.forEachIndexed { i, e ->
            e.profiles
                .flatMap { it.set }
                .toSet()
                .forEach { postings.getOrPut(it) { ArrayList() } += i }
        }
        return FuzzyIndex(entries, postings)
    }

    private fun fuzzyMatch(
        name: String,
        country: String?,
        call: String?,
        logo: String?,
        index: FuzzyIndex,
    ): Match? {
        val query = Profile(tokens(name))
        // A bare number ("Channel One" without its filler words) identifies nothing.
        if (query.set.all { NUMERIC.matches(it) }) return null
        // Candidates share a token with the name; very common tokens ("sports", "news") only count when
        // the name has nothing rarer to go on.
        val rare = query.set.filter { (index.postings[it]?.size ?: 0) <= COMMON_TOKEN }
        val usable = rare.ifEmpty { query.set.toList() }
        val hits = HashMap<Int, Int>()
        for (t in usable) index.postings[t]?.forEach { hits.merge(it, 1, Int::plus) }
        val candidates =
            hits.entries
                .sortedByDescending { it.value }
                .take(MAX_CANDIDATES)
                .map { it.key }

        val scored = ArrayList<Pair<GuideEntry, Double>>()
        for (i in candidates) {
            val e = index.entries[i]
            if (country != null && e.country != null && e.country != country) continue
            // A different station is never a near miss: another city's "ABC 15" is not this one.
            if (call != null && e.calls.isNotEmpty() && call !in e.calls) continue
            val base = e.profiles.mapNotNull { similarity(query, it) }.maxOrNull() ?: continue
            scored += e to base + if (country != null && e.country == country) COUNTRY_BONUS else 0.0
        }
        val top = scored.maxOfOrNull { it.second } ?: return null
        if (top < FUZZY_MIN) return null
        val close = scored.filter { top - it.second < FUZZY_MARGIN }
        val (entry, score) =
            close.singleOrNull()
                ?: close
                    .singleOrNull { logo != null && logoKey(it.first.channel.icon) == logo }
                    ?.takeIf { it.second >= FUZZY_MIN }
                ?: return null
        // Checked on the winner only, so that an East/West pair still counts as ambiguous above.
        if (query.feeds != entry.feeds && query.feeds + entry.feeds != setOf("east")) return null
        return Match(entry.channel.id.lowercase(), Tier.FUZZY, score)
    }

    private fun pick(
        candidates: List<MajorEventChannel>?,
        country: String?,
        logo: String?,
    ): MajorEventChannel? {
        if (candidates.isNullOrEmpty()) return null
        val allowed =
            candidates.filter { c ->
                val g = normCountry(countryOfId(c.id))
                country == null || g == null || g == country
            }
        if (country != null) {
            allowed.firstOrNull { normCountry(countryOfId(it.id)) == country }?.let { return it }
        }
        // Several remaining guides (e.g. country-less ids sharing a name) are ambiguous: never guess the first.
        return allowed.singleOrNull() ?: allowed.singleOrNull { logo != null && logoKey(it.icon) == logo }
    }

    private fun byIdStem(
        epgId: String,
        country: String?,
        logo: String?,
        byStem: Map<String, List<MajorEventChannel>>,
    ): MajorEventChannel? {
        if (epgId.isEmpty()) return null
        val idCountry = normCountry(countryOfId(epgId)) ?: country
        return pick(byStem[stem(epgId)], idCountry, logo)
    }
}
