package com.carteltv.tv.data.espn

import com.carteltv.tv.data.xtream.XtreamClient

/**
 * Where the action is among the live games, for the switch that cuts to it: a drive inside the 20, a score that just
 * went up, a close finish. Pure state, fed one poll at a time; the player does the tuning.
 */
class GameZone {
    /** In rising order: the switch only moves to a game hotter than the one on screen. */
    enum class Heat { CLOSE, SCORED, SCORING_THREAT, RED_ZONE }

    private var last: Map<String, EspnScoreboardClient.Score> = emptyMap()
    private val scoredAtMs = HashMap<String, Long>()
    private var settledAtMs = 0L

    /** Takes a poll; a score that went up since the last one marks its game as just scored. */
    fun update(
        games: List<LiveGames.Game>,
        nowMs: Long,
    ) {
        for (g in games) {
            if (ScoreDifferential.diff(last[g.key], g.score) == ScoreDifferential.Event.SCORE) scoredAtMs[g.key] = nowMs
        }
        last = games.associate { it.key to it.score }
        scoredAtMs.keys.retainAll(last.keys)
    }

    /** The channel changed, by the viewer or by the switch; the switch stays put for [DWELL_MS] after either. */
    fun settle(nowMs: Long) {
        settledAtMs = nowMs
    }

    fun heat(
        game: LiveGames.Game,
        nowMs: Long,
    ): Heat? {
        val path = game.score.leaguePath ?: LeagueCatalog.pathFor(game.league)
        val sport = LeagueCatalog.sportOf(path)
        val scored = scoredAtMs[game.key]?.let { nowMs - it < SCORED_MS } == true
        val situation = game.score.situation
        return when {
            situation?.redZone == true -> Heat.RED_ZONE
            sport == LeagueCatalog.Sport.BASEBALL && situation?.let { it.onSecond || it.onThird } == true -> Heat.SCORING_THREAT
            sport == LeagueCatalog.Sport.HOCKEY && situation?.isPowerPlay == true -> Heat.SCORING_THREAT
            scored && sport in SCARCE_SCORING -> Heat.SCORED
            ScoreDifferential.moment(path, game.score) != null -> Heat.CLOSE
            else -> null
        }
    }

    /** The game on [streamId]: the one that fits it solidly and better than any other game does, so a shared network shows none. */
    fun onChannel(
        games: List<LiveGames.Game>,
        streamId: Long,
    ): LiveGames.Game? {
        val fits =
            games
                .mapNotNull { g -> g.channels.firstOrNull { it.stream.streamId == streamId }?.let { g to it.fit } }
                .sortedByDescending { it.second }
        val (best, fit) = fits.firstOrNull() ?: return null
        val runnerUp = fits.getOrNull(1)?.second ?: 0
        return best.takeIf { fit >= GameChannelResolver.SOLID_FIT && fit > runnerUp }
    }

    /** [game]'s best channel that shows it and no other game. */
    fun channelFor(
        game: LiveGames.Game,
        games: List<LiveGames.Game>,
    ): XtreamClient.LiveStream? = game.channels.firstOrNull { onChannel(games, it.stream.streamId)?.key == game.key }?.stream

    /** Where to cut to from [streamId], or null to stay: the hottest game, when it is hotter than the one on screen. */
    fun next(
        games: List<LiveGames.Game>,
        streamId: Long?,
        nowMs: Long,
    ): Pair<LiveGames.Game, XtreamClient.LiveStream>? {
        if (nowMs - settledAtMs < DWELL_MS) return null
        val here = streamId?.let { onChannel(games, it) }
        var bar = here?.let { heat(it, nowMs) }
        var pick: Pair<LiveGames.Game, XtreamClient.LiveStream>? = null
        // Games come in catalogue order, so of two equally hot ones the first league wins.
        for (g in games) {
            if (g.key == here?.key) continue
            val h = heat(g, nowMs) ?: continue
            if (bar != null && h <= bar) continue
            val stream = channelFor(g, games) ?: continue
            pick = g to stream
            bar = h
        }
        return pick
    }

    private companion object {
        /** Long enough to see the play out before the switch looks elsewhere. */
        const val DWELL_MS = 60_000L

        /** A score stays news this long: the stream runs behind the feed, so the cut still lands on the replay. */
        const val SCORED_MS = 90_000L

        /** Sports where a score is rare enough to cut to; a basket every few seconds is not news. */
        val SCARCE_SCORING =
            setOf(
                LeagueCatalog.Sport.AMERICAN_FOOTBALL,
                LeagueCatalog.Sport.SOCCER,
                LeagueCatalog.Sport.HOCKEY,
                LeagueCatalog.Sport.BASEBALL,
                LeagueCatalog.Sport.RUGBY_LEAGUE,
                LeagueCatalog.Sport.RUGBY_UNION,
            )
    }
}
