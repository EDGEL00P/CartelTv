package com.carteltv.tv.data.espn

import android.content.Context
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.EpgIndexDatabase
import com.carteltv.tv.data.xtream.LiveChannels
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.engine.stability.BackgroundWorkScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Which of the viewer's own provider channels carries a game: the guide listings that name the teams first, then
 * the channels whose names fit the broadcaster. The sheet that lists every candidate and the hero's one-press
 * Watch both ask here, so they can never disagree about where a game is on.
 */
object GameChannelFinder {
    private class Analysis(
        val matches: List<GameChannelResolver.Match>,
        val resolution: GuideGameMatcher.Resolution,
    )

    private class Entry(val atMs: Long, val analysis: Analysis)

    private val cache = ConcurrentHashMap<String, Entry>()

    // One lock per game: the hero, the sheet and the scores board ask for the same fixture at once.
    private val locks = ConcurrentHashMap<String, Mutex>()
    private const val TTL_MS = 5 * 60_000L
    private const val HOUR = 60 * 60_000L

    /** Every candidate channel, best first; empty with no provider signed in. */
    suspend fun rank(
        ctx: Context,
        game: EspnScoreboardClient.Score,
        league: String,
    ): List<GameChannelResolver.Match> = analyse(ctx, game, league).matches

    /** The channel to tune for [game], or null when nothing in the provider fits. */
    suspend fun best(
        ctx: Context,
        game: EspnScoreboardClient.Score,
        league: String,
    ): GameChannelResolver.Match? = rank(ctx, game, league).firstOrNull()

    /**
     * The guide's verdict for the fixture, including the ambiguous case. A caller that offers a choice asks here
     * instead of guessing, and a caller that reports "find coverage" asks here too.
     */
    suspend fun resolve(
        ctx: Context,
        game: EspnScoreboardClient.Score,
        league: String,
    ): GuideGameMatcher.Resolution = analyse(ctx, game, league).resolution

    private suspend fun analyse(
        ctx: Context,
        game: EspnScoreboardClient.Score,
        league: String,
    ): Analysis {
        val client = ProviderSession.current
            ?: return Analysis(emptyList(), GuideGameMatcher.Resolution.None)
        // Per game, not per network: the guide hits name the teams, so two CBS games rank their channels differently.
        val key = "${client.hashCode()}|$league|${game.leaguePath}|${game.eventId ?: game.name}"
        val now = System.currentTimeMillis()
        cache[key]?.takeIf { now - it.atMs < TTL_MS }?.let { return it.analysis }
        return locks.getOrPut(key) { Mutex() }.withLock {
            cache[key]?.takeIf { System.currentTimeMillis() - it.atMs < TTL_MS }?.let { return@withLock it.analysis }
            runAnalysis(ctx, client, game, league, key, now)
        }
    }

    private suspend fun runAnalysis(
        ctx: Context,
        client: XtreamClient,
        game: EspnScoreboardClient.Score,
        league: String,
        key: String,
        now: Long,
    ): Analysis {
        val fixture = FixtureIdentity.of(game, league)
        // A programme carrying the fixture starts before the kickoff and can run long; six hours back and eight
        // forward covers pre-match blocks, overruns and same-day doubleheaders without walking the whole guide.
        val centre = game.startMs.takeIf { it > 0L } ?: now
        val listings = withContext(BackgroundWorkScheduler.reads) {
            suspendRunCatching {
                val db = EpgIndexDatabase.get(ctx)
                val window = db.programsInWindow(centre - 6 * HOUR, centre + 8 * HOUR).map(::listing)
                // The text index still finds a replay days away that the time window cannot see.
                val terms = GameChannelResolver.searchTerms(game)
                val found =
                    if (terms.size < 2) {
                        emptyList()
                    } else {
                        db.searchPrograms(terms.joinToString(" "), 40).map(::listing)
                    }
                (window + found).distinctBy { Triple(it.streamId, it.startMs, it.title) }
            }.getOrDefault(emptyList())
        }
        val resolution = withContext(Dispatchers.Default) {
            GuideGameMatcher.resolve(fixture, listings, now)
        }
        // Only a confirmed listing becomes a "the game is on this channel" hit; an ambiguous one is withheld.
        val guideHits = when (resolution) {
            is GuideGameMatcher.Resolution.Linked ->
                (listOf(resolution.best) + resolution.others)
                    .filter { it.score >= GuideGameMatcher.ON_GUIDE }
                    .map {
                        GuideGameMatcher.Hit(
                            it.listing.streamId,
                            it.score,
                            it.reasons.joinToString(", "),
                        )
                    }

            else -> emptyList()
        }

        val streams = LiveChannels.all(client)
        // Scoring every channel is real work, so it runs off the main thread.
        val ranked =
            withContext(Dispatchers.Default) {
                GameChannelResolver.rank(
                    game = game,
                    streams = streams,
                    preferredCountries = AppPreferences.sports.sportsPreferredCountries(),
                    preferQuality = AppPreferences.sports.sportsPreferQuality,
                    pickedStreamId = GameChannelResolver.savedPick(AppPreferences.sports.sportsChannelPicks, game),
                    guideHits = guideHits,
                    leagueLabel = league,
                )
            }
        val analysis = Analysis(ranked, resolution)
        // No channels at all is a provider that has not answered, so the next call asks again.
        if (streams.isNotEmpty()) cache[key] = Entry(System.currentTimeMillis(), analysis)
        return analysis
    }

    private fun listing(hit: EpgIndexDatabase.ProgramHit) = GuideGameMatcher.Listing(
        streamId = hit.streamId,
        channelName = hit.channelName,
        title = hit.title,
        subtitle = hit.subtitle,
        description = hit.description,
        categories = hit.category?.split('|')?.filter { it.isNotBlank() }.orEmpty(),
        startMs = hit.startMs,
        stopMs = hit.stopMs,
    )
}
