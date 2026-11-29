package com.carteltv.tv.recording

import android.content.Context
import android.content.SharedPreferences
import com.carteltv.tv.data.espn.EspnDateMapper
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.espn.GameChannelFinder
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.ScoreboardRepository
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.ProviderSession
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException

/**
 * Recording games, one at a time or as a standing "every game of this team" rule. A booked game is an ordinary
 * [RecordingScheduler] job that also names its game.
 */
object GameRecordings {

    enum class Result { SCHEDULED, ALREADY, CONFLICT }

    private const val KEY_TEAMS = "record_teams"

    /** "feed|game|startMs" of every game ever booked, so the team rule does not re-book a cancelled one. */
    private const val KEY_BOOKED = "record_booked"
    private const val HORIZON_MS = 72 * 3600_000L
    private const val KEEP_BOOKED_MS = 7 * 24 * 3600_000L

    private fun sp(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences("carteltv_alerts", Context.MODE_PRIVATE)

    private fun teams(ctx: Context): Set<String> = sp(ctx).getStringSet(KEY_TEAMS, emptySet()).orEmpty()

    private fun booked(ctx: Context): Set<String> = sp(ctx).getStringSet(KEY_BOOKED, emptySet()).orEmpty()

    private fun bookedKey(feed: String, g: EspnScoreboardClient.Score) = "$feed|${g.name}|${g.startMs}"

    fun recordsTeam(ctx: Context, feed: String, team: String): Boolean = "$feed|$team" in teams(ctx)

    /** Turning a rule off leaves games already booked in place. */
    fun toggleTeam(ctx: Context, feed: String, team: String) {
        val next = teams(ctx).toMutableSet()
        if (!next.remove("$feed|$team")) next.add("$feed|$team")
        sp(ctx).edit().putStringSet(KEY_TEAMS, next).apply()
    }

    fun jobFor(feed: String, g: EspnScoreboardClient.Score): RecordingScheduler.Job? =
        RecordingScheduler.all().firstOrNull {
            it.feed == feed && it.game == g.name && GameRecordingPolicy.sameGame(it.startMs, g.startMs)
        }

    @Synchronized
    fun schedule(ctx: Context, feed: String, g: EspnScoreboardClient.Score, url: String, channel: String): Result {
        if (jobFor(feed, g) != null || RecordingService.capturingGame == "$feed|${g.name}") return Result.ALREADY
        val now = System.currentTimeMillis()
        val (start, duration) = GameRecordingPolicy.slot(LeagueCatalog.pathFor(feed), g.startMs, now)
        val end = start + duration
        val clashes = RecordingScheduler.all().any {
            val from = RecordingScheduler.armTime(it)
            GameRecordingPolicy.overlaps(start, end, from, from + RecordingScheduler.captureDuration(it))
        }
        if (clashes || (RecordingService.capturing && start < RecordingService.captureEndsAt)) return Result.CONFLICT
        RecordingScheduler.schedule(ctx, "$channel · ${g.name}", url, start, duration, feed, g.name)
        val kept = booked(ctx).filter { (it.substringAfterLast('|').toLongOrNull() ?: 0L) > now - KEEP_BOOKED_MS }
        sp(ctx).edit().putStringSet(KEY_BOOKED, kept.toSet() + bookedKey(feed, g)).apply()
        return Result.SCHEDULED
    }

    /**
     * Books the coming games of every team with a rule. A game with no matching channel yet, or one that clashes
     * with another recording, is tried again at the next sync.
     */
    suspend fun sync(ctx: Context) {
        val rules = teams(ctx).map { it.substringBefore('|') to it.substringAfter('|') }
        val client = ProviderSession.current
        if (rules.isEmpty() || client == null) return
        // ESPN files games under the US Eastern date.
        val today = LocalDate.now(EspnDateMapper.EASTERN)
        val dates = (0L..2L).map { today.plusDays(it).format(DateTimeFormatter.BASIC_ISO_DATE) }
        try {
            for ((feed, wanted) in rules.groupBy({ it.first }, { it.second })) {
                val games = dates
                    .flatMap { ScoreboardRepository.scoreboard(LeagueCatalog.pathFor(feed), date = it) }
                    .distinctBy { bookedKey(feed, it) }
                    .sortedBy { it.startMs }
                for (g in games) {
                    val now = System.currentTimeMillis()
                    val due = g.state == "in" || (g.state == "pre" && g.startMs - now in 0..HORIZON_MS)
                    if (!due || (g.nameA !in wanted && g.nameB !in wanted) || bookedKey(feed, g) in booked(ctx)) continue
                    val match = GameChannelFinder.best(ctx, g, feed) ?: continue
                    schedule(ctx, feed, g, client.liveUrl(match.stream.streamId), GuideModel.displayName(match.stream.name))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The channel list or guide can be unreachable at launch; the next sync tries again.
            android.util.Log.w("GameRecordings", "sync failed", e)
        }
    }
}
