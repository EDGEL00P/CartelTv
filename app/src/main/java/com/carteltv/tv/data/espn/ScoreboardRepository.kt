package com.carteltv.tv.data.espn

import com.carteltv.tv.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The single entry point for scoreboards. Home, Scores and the goal monitor all read through it, so
 * one request serves them all. It owns the in-memory cache (the source of truth while the app runs), the on-disk
 * snapshot used for a fast cold start, and the rules for how long a board stays fresh. Every board it hands out
 * runs the viewer's score delay ([ScoreDelay]).
 */
object ScoreboardRepository {
    private const val DEFAULT_TTL_MS = 45_000L
    private const val QUIET_TTL_MS = 5 * 60_000L
    private const val QUIET_SOON_MS = 20 * 60_000L
    private const val JUST_STARTED_MS = 10 * 60_000L
    private const val MAX_CONCURRENT_FETCHES = 8

    private class Entry(val fetchedAtMs: Long, val games: List<EspnScoreboardClient.Score>)

    private val cache = ConcurrentHashMap<String, Entry>()
    private val fetchLocks = ConcurrentHashMap<String, Mutex>()

    // 16 leagues over two dates is 32 requests; capping them keeps the TV's connection and CPU from saturating.
    private val fetchGate = Semaphore(MAX_CONCURRENT_FETCHES)

    /** Where scoreboards come from, undelayed: for code that must know the real state, such as when a recording ends. */
    val source: ScoreboardSource = CompositeScoreboardSource.default

    /** Survives restarts; installed at launch, so a read before then falls back to the network. */
    @Volatile private var snapshots: ScoreboardSnapshotStore? = null

    fun installSnapshots(dir: File) { snapshots = ScoreboardSnapshotStore(dir) }

    /** No game in progress, none starting within 20 minutes (or just past its start), none with an unknown start. */
    private fun isQuiet(games: List<EspnScoreboardClient.Score>, nowMs: Long): Boolean = games.none { g ->
        g.state == "in" || (g.state == "pre" && (g.startMs <= 0L || g.startMs - nowMs in -JUST_STARTED_MS..QUIET_SOON_MS))
    }

    /**
     * A scoreboard from the shared cache, fetched again once it is older than [maxAgeMs] (or when [force]).
     * Callers that poll pass a short [maxAgeMs], so two of them asking within moments share one request.
     * A fetch that fails returns the last good board instead of an empty one: a dropped connection must not
     * wipe the scores on screen.
     */
    /**
     * [delayMs] overrides the viewer's spoiler delay for this read, for a caller that knows how far the picture on
     * screen lags the feed. Null uses the setting.
     */
    suspend fun scoreboard(
        sportPath: String, force: Boolean = false, date: String? = null, maxAgeMs: Long = DEFAULT_TTL_MS,
        delayMs: Long? = null,
    ): List<EspnScoreboardClient.Score> = boardOrNull(sportPath, force, date, maxAgeMs, delayMs) ?: emptyList()

    /** As [scoreboard], but null when the fetch failed and no board was known before: a failure, not an empty day. */
    suspend fun boardOrNull(
        sportPath: String, force: Boolean = false, date: String? = null, maxAgeMs: Long = DEFAULT_TTL_MS,
        delayMs: Long? = null,
    ): List<EspnScoreboardClient.Score>? {
        val key = keyOf(sportPath, date)
        val entry = (if (force) null else freshEntry(key, maxAgeMs))
            // Concurrent callers for one board queue here, then find it fresh: one request serves them all.
            ?: fetchLocks.getOrPut(key) { Mutex() }.withLock {
                (if (force) null else freshEntry(key, maxAgeMs)) ?: fetch(key, sportPath, date) ?: cache[key]
            }
        return entry?.let { delayed(key, it.games, it.fetchedAtMs, delayMs) }
    }

    /**
     * The last board known for a league and day, from memory or from disk, with no network. It lets a cold start
     * paint real games at once while the fresh pull runs; an old snapshot is dropped, never shown as today's.
     */
    fun lastKnown(sportPath: String, date: String? = null): List<EspnScoreboardClient.Score>? {
        val key = keyOf(sportPath, date)
        cache[key]?.let { return delayed(key, it.games, it.fetchedAtMs) }
        // A snapshot's fetch time is not kept; dated at 0 it is the oldest version, so it never holds back a fresh board.
        return snapshots?.read(key)?.let { delayed(key, it, 0L) }
    }

    /**
     * Every board known for a league, whatever day it was filed under and with no network: what a follows sync reads
     * when it has to arm or drop alerts the moment a profile changes.
     */
    fun knownBoards(sportPath: String): List<EspnScoreboardClient.Score> =
        cache.entries
            .filter { it.key.startsWith("$sportPath|") }
            .flatMap { it.value.games }

    /**
     * How long ago the board for a league and day was fetched, from memory or from disk: what an "as of" note
     * reports. Null when nothing is known for it.
     */
    fun lastKnownAgeMs(sportPath: String, date: String? = null): Long? {
        val key = keyOf(sportPath, date)
        val memory = cache[key]?.let { System.currentTimeMillis() - it.fetchedAtMs }
        return memory ?: snapshots?.ageMs(key)
    }

    /** When a change the score delay is holding back on this board is due to show; null when none is waiting. */
    fun nextChangeMs(sportPath: String, date: String? = null): Long? = ScoreDelay.nextDueMs(keyOf(sportPath, date))

    private suspend fun fetch(key: String, sportPath: String, date: String?): Entry? = withContext(Dispatchers.IO) {
        val result = fetchGate.withPermit { source.scoreboardOrNull(sportPath, date) } ?: return@withContext null
        val before = cache[key]
        val forward = before?.let { guardBackwards(it.games, result) } ?: result
        snapshots?.write(key, forward)
        // The table is built from results. A final whistle, or a result corrected after review, makes the cached
        // one wrong, so it is dropped rather than served for the rest of the hour.
        if (before != null && resultsChanged(before.games, forward)) LeagueStandings.invalidate(sportPath)
        // The block's value is the entry, so it stays last.
        Entry(System.currentTimeMillis(), forward).also { cache[key] = it }
    }

    /**
     * Keeps a score from walking backwards when a poll arrives out of order. A stale response carries an *older*
     * clock than the frame already held, which is what separates it from a real revision: a disallowed goal, a VAR
     * overturn or a reviewed result all arrive with the game further along, so they pass through untouched.
     */
    private fun guardBackwards(
        before: List<EspnScoreboardClient.Score>,
        after: List<EspnScoreboardClient.Score>,
    ): List<EspnScoreboardClient.Score> {
        val held = before.associateBy { it.key }
        return after.map { game ->
            val old = held[game.key] ?: return@map game
            val dropped = lowered(old.scoreA, game.scoreA) || lowered(old.scoreB, game.scoreB)
            if (!dropped || game.calledOff || !behindInTime(old, game)) {
                game
            } else {
                game.copy(scoreA = old.scoreA, scoreB = old.scoreB)
            }
        }
    }

    /** Whether [game]'s clock or period is earlier than [old]'s: the signature of a response that arrived late. */
    private fun behindInTime(
        old: EspnScoreboardClient.Score,
        game: EspnScoreboardClient.Score,
    ): Boolean {
        if (game.period < old.period) return true
        if (game.period != old.period) return false
        val was = old.clockSeconds ?: return false
        val now = game.clockSeconds ?: return false
        // Soccer's clock runs up and every other sport's runs down, so the same drop means opposite things.
        return if (old.leaguePath?.substringBefore('/') == "soccer") now < was else now > was
    }

    /** Whether [new] is a lower number than [old]; text scores (cricket innings) are not comparable and pass. */
    private fun lowered(
        old: String?,
        new: String?,
    ): Boolean {
        val was = old?.toIntOrNull() ?: return false
        val now = new?.toIntOrNull() ?: return false
        return now < was
    }

    /** Whether any game's state or score differs between two boards of one league. */
    private fun resultsChanged(
        before: List<EspnScoreboardClient.Score>,
        after: List<EspnScoreboardClient.Score>,
    ): Boolean {
        val was = before.associateBy { it.key }
        return after.any { g ->
            val old = was[g.key] ?: return@any false
            old.state != g.state || old.scoreA != g.scoreA || old.scoreB != g.scoreB
        }
    }

    private fun delayed(
        key: String,
        games: List<EspnScoreboardClient.Score>,
        fetchedAtMs: Long,
        delayMs: Long? = null,
    ) = ScoreDelay.shown(
        key,
        games,
        fetchedAtMs,
        System.currentTimeMillis(),
        delayMs ?: AppPreferences.sports.scoreDelaySec * 1000L,
    )

    private fun freshEntry(key: String, maxAgeMs: Long): Entry? {
        val entry = cache[key] ?: return null
        val now = System.currentTimeMillis()
        // A board with nothing live and nothing about to start cannot change soon, so it is kept longer.
        val ttl = if (isQuiet(entry.games, now)) maxOf(maxAgeMs, QUIET_TTL_MS) else maxAgeMs
        return entry.takeIf { now - it.fetchedAtMs < ttl }
    }

    private fun keyOf(sportPath: String, date: String?) = "$sportPath|${date.orEmpty()}"
}
