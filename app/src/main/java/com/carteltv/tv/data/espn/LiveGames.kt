package com.carteltv.tv.data.espn

import android.content.Context
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** The games under way in the viewer's leagues that the viewer's provider carries, each with its channels best first. */
object LiveGames {
    class Game(
        val league: String,
        val score: EspnScoreboardClient.Score,
        val channels: List<GameChannelResolver.Match>,
    ) {
        val key: String = "$league:${score.key}"
    }

    /**
     * Boards older than [maxAgeMs] are fetched again; in catalogue order, games without a channel left out.
     * [delayMs] overrides the score delay for a caller that knows the picture's own lag.
     */
    suspend fun now(
        ctx: Context,
        maxAgeMs: Long,
        delayMs: Long? = null,
    ): List<Game> {
        val nowMs = System.currentTimeMillis()
        // ESPN files games under the US Eastern date, so the viewer's day can span two of its boards. Yesterday's is
        // read too: a game that started before local midnight is still being played after it.
        val dates =
            (
                EspnDateMapper.espnDates(EspnDateMapper.window(SportsTimeZone.live, -1, nowMs)) +
                    EspnDateMapper.espnDates(EspnDateMapper.window(SportsTimeZone.live, 0, nowMs))
            ).distinct()
        val live =
            coroutineScope {
                LeagueCatalog
                    .enabled(AppPreferences.player.activeLeagues)
                    .map { (label, path) ->
                        async {
                            val boards =
                                dates.map { d ->
                                    ScoreboardRepository.scoreboard(path, date = d, maxAgeMs = maxAgeMs, delayMs = delayMs)
                                }
                            EspnDateMapper.merge(boards).filter { it.state == "in" }.map { label to it }
                        }
                    }.awaitAll()
                    .flatten()
            }
        // One game at a time: the finder scores every provider channel per game, and this runs during playback.
        return live.mapNotNull { (league, score) ->
            val channels = suspendRunCatching { GameChannelFinder.rank(ctx, score, league) }.getOrDefault(emptyList())
            channels.takeIf { it.isNotEmpty() }?.let { Game(league, score, it) }
        }
    }
}
