package com.carteltv.tv.data.espn

import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.EventSlots
import com.carteltv.tv.data.xtream.NoticeChannels
import com.carteltv.tv.data.xtream.XtreamClient

/**
 * The channels the leagues run themselves (NFL Network, NBA TV) and the whip-around channels that cut between the
 * games under way (NFL RedZone, MLB Strike Zone), as the viewer's provider carries them: the best copy of each.
 */
object LeagueChannels {
    /** In the order they are listed. [names] are the spellings providers file each one under. */
    enum class Channel(names: List<String>) {
        RED_ZONE(listOf("nfl redzone", "nfl red zone", "redzone", "red zone")),
        NFL_NETWORK(listOf("nfl network")),
        NBA_TV(listOf("nba tv")),
        NHL_NETWORK(listOf("nhl network")),
        MLB_NETWORK(listOf("mlb network")),
        STRIKE_ZONE(listOf("mlb strike zone", "mlb network strike zone", "strike zone")),
        BIG_TEN_NETWORK(listOf("big ten network")),
        SEC_NETWORK(listOf("sec network")),
        ACC_NETWORK(listOf("acc network")),
        FOX_FOOTY(listOf("fox footy")),
        FOX_LEAGUE(listOf("fox league")),
        ;

        internal val words: List<List<String>> = names.map(GameChannelResolver::core)
    }

    class Found(val channel: Channel, val stream: XtreamClient.LiveStream)

    /** Every spelling's first word: a name with none of them cannot fit, so most of a long list is passed over unscored. */
    private val LEADS: Set<String> = Channel.entries.flatMap { c -> c.words.mapNotNull { it.firstOrNull() } }.toSet()

    private class Answer(
        val streams: List<XtreamClient.LiveStream>,
        val countries: List<String>,
        val preferQuality: Boolean,
        val found: List<Found>,
    )

    // The guide row, its RedZone chip and the player's rail all ask about the same provider list; the last answer
    // is kept for as long as that list and the viewer's preferences are the ones asked about.
    @Volatile private var last: Answer? = null

    /** The best copy of each league channel in [streams], in [Channel] order; the channels the provider lacks are left out. */
    fun find(streams: List<XtreamClient.LiveStream>): List<Found> {
        val countries = AppPreferences.sports.sportsPreferredCountries()
        val preferQuality = AppPreferences.sports.sportsPreferQuality
        last?.takeIf { it.streams === streams && it.countries == countries && it.preferQuality == preferQuality }?.let { return it.found }
        val best = HashMap<Channel, Pair<XtreamClient.LiveStream, Int>>()
        for (stream in streams) {
            val words = GameChannelResolver.core(stream.name)
            if (words.none { it in LEADS } || EventSlots.isEmpty(stream.name) || NoticeChannels.isNotice(stream.name)) continue
            // A name that fits two channels ("MLB Network Strike Zone") belongs to the one it fits closest.
            val (channel, fit) =
                Channel.entries
                    .map { c -> c to c.words.maxOf { GameChannelResolver.networkFit(words, it) } }
                    .maxBy { it.second }
            if (fit < GameChannelResolver.SOLID_FIT) continue
            val rank = fit + GameChannelResolver.preferenceBonus(stream.name, countries, preferQuality)
            val held = best[channel]
            if (held == null || rank > held.second || (rank == held.second && stream.name.length < held.first.name.length)) {
                best[channel] = stream to rank
            }
        }
        val found = Channel.entries.mapNotNull { c -> best[c]?.let { Found(c, it.first) } }
        last = Answer(streams, countries, preferQuality, found)
        return found
    }
}
