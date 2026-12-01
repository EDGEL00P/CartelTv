package com.carteltv.tv.alert
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.carteltv.tv.data.espn.EspnDateMapper
import com.carteltv.tv.data.espn.CricketScore
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.ScoreDifferential
import com.carteltv.tv.data.espn.ScoreboardRepository
import com.carteltv.tv.data.espn.SportsTimeZone
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.system.ImmersiveModeController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Sports goal monitor (poll-diff service):
 * a single-instance foreground monitor that follows games picked on the
 * Scores screen and pushes score-change notifications while the app is NOT
 * on screen ("alerts suspended while scores are visible" coherence, honored
 * here by suppressing alerts while foreground instead of refusing to start —
 * steadier than a refuse-and-retire approach).
 *
 * State telemetry uses these terminal states:
 * not_started / running / user_stop / paused_foreground / os_timeout / final.
 *
 * All state lives in THIS module's own prefs (carteltv_alerts) — AppPreferences.kt is
 * deliberately untouched. Zero new dependencies: ESPN public board via the
 * existing EspnScoreboardClient, AlarmManager law via an exact-armed none (monitor is
 * service-poll based, boot re-arm only re-arms the SERVICE when follows exist).
 */
object LiveScoreMonitor {
    /**
     * Rows of "feed|gameKey|ts", one set per profile. Every profile's set is kept: only the active one is read, and
     * the bare key is the set from before follows were per-person.
     */
    private const val KEY_FOLLOWS = "followed_games"
    private const val POLL_MS = 45_000L
    private const val MIN_WAIT_MS = 1_000L
    private const val MAX_RUN_MS = 3 * 60 * 60 * 1000L // hard cap: self-extinguish
    private const val WAKE_BUDGET_MS = 60_000L // one poll cycle; the device sleeps between them
    private const val STATUS_NOTIF_ID = 0x6341
    const val ACTION_STOP = "com.carteltv.tv.alert.GOAL_TRACK_STOP"
    const val CHANNEL_STATUS = "carteltv_goal_tracking"
    const val CHANNEL_ALERTS = "carteltv_goal_alerts"

    private val followLock = Any()

    private fun sp(ctx: Context): SharedPreferences = ctx.getSharedPreferences("carteltv_alerts", Context.MODE_PRIVATE)

    private fun followsKey(ctx: Context): String = "${KEY_FOLLOWS}_${AppPreferences.general.activeProfileId}"

    /** The active profile's rows; a ledger from before follows were per-person seeds the first profile that reads it. */
    private fun rows(ctx: Context): Set<String> {
        val key = followsKey(ctx)
        sp(ctx).getStringSet(key, null)?.let { return it }
        val legacy = sp(ctx).getStringSet(KEY_FOLLOWS, emptySet()).orEmpty()
        if (legacy.isNotEmpty()) sp(ctx).edit().putStringSet(key, legacy).remove(KEY_FOLLOWS).apply()
        return legacy
    }

    /**
     * Points the monitor at the active profile: it runs while this one follows games, and stops when it does not —
     * every other profile keeps its follows stored and unread, ready for when that person switches back.
     */
    fun followActiveProfile(ctx: Context) {
        if (follows(ctx).isNotEmpty()) {
            startIfFollowing(ctx)
            return
        }
        if (!ScoreMonitorService.alive) return
        // A background stop can throw on API 26+; the loop also stops itself once it reads an empty ledger.
        runCatching { ctx.startService(Intent(ctx, ScoreMonitorService::class.java).setAction(ACTION_STOP)) }
    }

    /** The one way the ledger changes: the UI and the monitor's loop both edit it, so a read and its write are never split. */
    private fun editFollows(
        ctx: Context,
        edit: (MutableSet<String>) -> Unit,
    ): Set<String> =
        synchronized(followLock) {
            val cur = rows(ctx).toMutableSet()
            edit(cur)
            sp(ctx).edit().putStringSet(followsKey(ctx), cur.toSet()).apply()
            cur
        }

    /** Current follows as (feed, gameName). */
    fun follows(ctx: Context): List<Pair<String, String>> =
        rows(ctx)
            .mapNotNull { row ->
                val p = row.split('|')
                if (p.size >= 2) p[0] to p[1] else null
            }

    fun isFollowed(
        ctx: Context,
        feed: String,
        game: String,
    ): Boolean = follows(ctx).any { it.first == feed && it.second == game }

    /** Follow + kick the monitor. Unfollow + stop-if-empty. */
    fun toggle(
        ctx: Context,
        feed: String,
        game: String,
    ) {
        val key = "$feed|$game|${System.currentTimeMillis()}"
        val cur =
            editFollows(ctx) { rows ->
                val existing = rows.firstOrNull { it.startsWith("$feed|$game|") }
                if (existing != null) rows.remove(existing) else rows.add(key)
            }

        if (cur.isEmpty()) {
            // Unfollow from a background context can throw on API 26+; the ScoreMonitorService
            // stops itself after its loop sees the empty ledger anyway.
            runCatching { ctx.startService(Intent(ctx, ScoreMonitorService::class.java).setAction(ACTION_STOP)) }
        } else {
            // Guarded like the stop path above: a background-context FGS start can throw.
            val i = Intent(ctx, ScoreMonitorService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            }
        }
    }

    /** Follows a game if it isn't followed yet; never unfollows. */
    fun ensureFollowed(
        ctx: Context,
        feed: String,
        game: String,
    ) {
        if (!isFollowed(ctx, feed, game)) toggle(ctx, feed, game)
    }

    /** Drop follows whose game vanished from every followed feed's board for 24 h+. */
    private fun pruneDead(
        ctx: Context,
        boards: Map<String, List<EspnScoreboardClient.Score>>,
    ) {
        val now = System.currentTimeMillis()
        editFollows(ctx) { rows ->
            if (rows.isEmpty()) return@editFollows
            rows.retainAll { row ->
                val p = row.split('|')
                // A feed whose fetch failed this cycle proves nothing, so its follows are never pruned.
                val board = boards[p.firstOrNull()] ?: return@retainAll true
                p.size < 3 ||
                    !((p[2].toLongOrNull() ?: 0L) < now - 24 * 3600_000L && board.none { it.key == p.getOrNull(1) })
            }
        }
    }

    /** Drops the follows of [games], given as (feed, gameName). */
    private fun unfollow(
        ctx: Context,
        games: Collection<Pair<String, String>>,
    ) {
        val prefixes = games.map { (feed, game) -> "$feed|$game|" }
        editFollows(ctx) { rows -> rows.removeAll { row -> prefixes.any(row::startsWith) } }
    }

    /** Sport-flavored exclamation — small delight, matches genre. */
    private fun scoringPlay(feed: String): String =
        when {
            feed.contains("football", true) -> "Touchdown"
            feed.contains("basketball", true) -> "Bucket"
            feed.contains("baseball", true) -> "Run scored"
            else -> "Goal"
        }

    private fun momentTitle(
        feed: String,
        moment: ScoreDifferential.Moment,
    ): String =
        when {
            moment == ScoreDifferential.Moment.CLOSE -> "Close game"
            LeagueCatalog.pathFor(feed).startsWith("baseball/") -> "Extra innings"
            else -> "Overtime"
        }

    // Cricket's score carries its overs and target in brackets; a notification line has room for the innings only.
    private fun scoreLine(s: EspnScoreboardClient.Score): String =
        "${s.abbrB ?: "?"} ${CricketScore.display(s.scoreB) ?: s.scoreB ?: "-"} — " +
            "${CricketScore.display(s.scoreA) ?: s.scoreA ?: "-"} ${s.abbrA ?: "?"}"

    /** The poll-host service. Single instance. */
    class ScoreMonitorService : Service() {
        companion object {
            /** True from the first start command until the service is destroyed. */
            @Volatile var alive = false
        }

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var wake: PowerManager.WakeLock? = null
        private lateinit var nm: NotificationManager

        /** Guards the single poll loop: a re-start supersedes, never doubles. */
        private var loopJob: Job? = null

        /** What a loop compares each board against. Owned by the service, so a re-start does not turn a blind eye to a change. */
        private class AlertState {
            val last = HashMap<String, EspnScoreboardClient.Score>() // "feed|game" → last seen
            val lastPing = HashMap<String, Long>() // alert cooldowns
            val alerted = HashMap<String, EspnScoreboardClient.Score>() // baseline each alert is compared with
            val announced = HashSet<String>() // "feed|game|moment" or "pre|feed|game", each said once

            /** A game no longer followed starts clean when it is followed again. */
            fun keepFollowing(followed: Set<String>) {
                last.keys.retainAll(followed)
                lastPing.keys.retainAll(followed)
                alerted.keys.retainAll(followed)
                announced.retainAll { said ->
                    followed.any { k -> said == k || said.startsWith("$k|") || said == "pre|$k" }
                }
            }
        }

        private val alertState = AlertState()

        private fun statusNotification(
            nGames: Int,
            note: String,
        ): Notification {
            val stopPi =
                PendingIntent.getService(
                    this,
                    0,
                    Intent(this, ScoreMonitorService::class.java).setAction(ACTION_STOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            val tap =
                PendingIntent.getActivity(
                    this,
                    0,
                    AppLauncher.mainIntent(this, "scores"),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            return NotificationCompat
                .Builder(this, CHANNEL_STATUS)
                .setSmallIcon(android.R.drawable.stat_notify_more)
                .setContentTitle("Tracking $nGames game${if (nGames != 1) "s" else ""}")
                .setContentText(note)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop tracking", stopPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(tap)
                .build()
        }

        override fun onBind(intent: Intent?): IBinder? = null

        override fun onStartCommand(
            intent: Intent?,
            flags: Int,
            startId: Int,
        ): Int {
            alive = true
            nm = getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26) {
                if (nm.getNotificationChannel(CHANNEL_STATUS) == null) {
                    nm.createNotificationChannel(NotificationChannel(CHANNEL_STATUS, "Game tracking", NotificationManager.IMPORTANCE_LOW))
                }
                if (nm.getNotificationChannel(CHANNEL_ALERTS) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(CHANNEL_ALERTS, "Score alerts", NotificationManager.IMPORTANCE_DEFAULT),
                    )
                }
            }

            // Law: ALWAYS promote to foreground first — even a start that turns
            // out to be a stop (empty follows) owes the system its foreground
            // promotion inside the FGS grace window.
            startForeground(STATUS_NOTIF_ID, statusNotification(0, "Checking the board…"))

            if (intent?.action == ACTION_STOP) {
                // Stop means unfollow everything: with the follows kept, the next app start would resume tracking.
                synchronized(followLock) { sp(this).edit().remove(followsKey(this)).apply() }
                loopJob?.cancel()
                finish()
                return START_NOT_STICKY
            }

            val followsAll = follows(this)
            if (followsAll.isEmpty()) {
                runCatching { finish() }
                return START_NOT_STICKY
            }

            wake?.let { runCatching { it.release() } }
            wake =
                (getSystemService(POWER_SERVICE) as PowerManager)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CartelTV:goal-monitor")
                    .apply { setReferenceCounted(false) }

            // Single-loop law: cancel any predecessor, then start the one true loop. Re-follow mid-track ≠ second poller.
            // What the predecessor compared against stays in [alertState] for the loop that takes over.
            loopJob?.cancel()
            loopJob = scope.launch { loop() }
            return START_NOT_STICKY
        }

        private suspend fun loop() {
            val started = System.currentTimeMillis()
            val last = alertState.last
            val lastPing = alertState.lastPing
            val alerted = alertState.alerted
            val announced = alertState.announced
            var lastStatus: Notification? = null
            try {
                while (scope.isActive && !Thread.currentThread().isInterrupted) {
                    wake?.let { runCatching { it.acquire(WAKE_BUDGET_MS) } }
                    val ctx = this@ScoreMonitorService
                    val followsNow = follows(ctx)
                    if (followsNow.isEmpty()) {
                        finish()
                        return
                    }
                    alertState.keepFollowing(followsNow.map { "${it.first}|${it.second}" }.toSet())
                    if (System.currentTimeMillis() - started > MAX_RUN_MS) {
                        finish()
                        return
                    }

                    val byFeed = followsNow.groupBy({ it.first }, { it.second })
                    // One read per feed per cycle, shared by pruning and alert detection; a failed feed skips this cycle only.
                    // The boards run the viewer's score delay, so an alert never lands before the goal is on screen.
                    // ESPN files a game under the US Eastern date it starts on, so both dates the viewer's day
                    // touches are read: asking for an undated board misses a game the Scores screen already shows.
                    val dates = monitorDates()
                    val boards = HashMap<String, List<EspnScoreboardClient.Score>>()
                    for (feed in byFeed.keys) {
                        val path = LeagueCatalog.pathFor(feed)
                        val dated =
                            dates.mapNotNull { d ->
                                ScoreboardRepository.boardOrNull(path, date = d, maxAgeMs = POLL_MS)
                            }
                        if (dated.isNotEmpty()) boards[feed] = EspnDateMapper.merge(dated)
                    }
                    pruneDead(ctx, boards)

                    var anyLive = false
                    for ((feed, games) in byFeed) {
                        val board = boards[feed] ?: continue
                        for (g in games) {
                            val s = board.firstOrNull { it.key == g } ?: continue
                            if (s.state == "in") anyLive = true
                            val k = "$feed|$g"
                            last[k] = s
                            // Compare with the last snapshot that was alerted on or skipped as clock-only, so a change
                            // that lands inside the cooldown is delayed to the next poll, not lost.
                            val base = alerted[k]
                            if (base == null) alerted[k] = s
                            if (base != null && s != base) {
                                val event = ScoreDifferential.diff(base, s)
                                val moment =
                                    ScoreDifferential
                                        .moment(LeagueCatalog.pathFor(feed), s)
                                        ?.takeIf { "$k|$it" !in announced }
                                val headline =
                                    if (moment != null) {
                                        "${momentTitle(feed, moment)} in ${s.name}"
                                    } else {
                                        when (event) {
                                            ScoreDifferential.Event.KICKOFF -> "${s.name} has started"
                                            ScoreDifferential.Event.FINAL -> "${s.name} has finished"
                                            ScoreDifferential.Event.SCORE -> "${scoringPlay(feed)} in ${s.name}"
                                            ScoreDifferential.Event.CORRECTION -> "${s.name} result corrected"
                                            null -> null
                                        }
                                    }
                                val nowMs = System.currentTimeMillis()
                                if (headline == null) {
                                    // Clock or detail changed, nothing to say: move the baseline and keep the cooldown unspent.
                                    alerted[k] = s
                                } else if (nowMs - (lastPing[k] ?: 0) > 20_000) {
                                    lastPing[k] = nowMs
                                    alerted[k] = s
                                    if (moment != null) announced.add("$k|$moment")
                                    // App on screen or scores hidden = alerts silenced
                                    if (AppPreferences.general.gameAlerts &&
                                        !ImmersiveModeController.anyVisible &&
                                        !AppPreferences.player.spoilerShield
                                    ) {
                                        val text = scoreLine(s) + if (s.detail.isNotBlank()) " · ${s.detail}" else ""
                                        nm.notify(
                                            k.hashCode(),
                                            NotificationCompat
                                                .Builder(ctx, CHANNEL_ALERTS)
                                                .setSmallIcon(android.R.drawable.stat_notify_chat)
                                                .setContentTitle(headline)
                                                .setContentText(text)
                                                .setAutoCancel(true)
                                                .build(),
                                        )
                                    }
                                }
                            }
                            // A followed game that starts soon is said once, so a forgotten follow still gets its heads-up.
                            if (s.state == "pre" && s.startMs > 0 &&
                                s.startMs - System.currentTimeMillis() in 0..15 * 60_000L &&
                                "pre|$k" !in announced &&
                                AppPreferences.general.gameAlerts
                            ) {
                                announced.add("pre|$k")
                                val mins = ((s.startMs - System.currentTimeMillis()) / 60_000L).coerceIn(1, 15)
                                nm.notify(
                                    ("pre|$k").hashCode(),
                                    NotificationCompat
                                        .Builder(ctx, CHANNEL_ALERTS)
                                        .setSmallIcon(android.R.drawable.ic_menu_recent_history)
                                        .setContentTitle("${s.name} starts in $mins minutes")
                                        .setContentText(scoreLine(s))
                                        .setAutoCancel(true)
                                        .build(),
                                )
                            }
                        }
                    }

                    // everyone finished (none live/pre among followed) → done, self-extinguish
                    val statesLeft =
                        byFeed.flatMap { (feed, games) ->
                            // cheap re-check straight from the last snapshot map
                            games.mapNotNull { g -> last["$feed|$g"]?.state }
                        }
                    if (statesLeft.isNotEmpty() && statesLeft.none { it == "in" || it == "pre" }) {
                        // Finished games are unfollowed, so the next start of the monitor does not announce them again.
                        unfollow(ctx, byFeed.flatMap { (feed, games) -> games.filter { "$feed|$it" in last }.map { feed to it } })
                        nm.notify(
                            STATUS_NOTIF_ID + 1,
                            NotificationCompat
                                .Builder(ctx, CHANNEL_STATUS)
                                .setSmallIcon(android.R.drawable.ic_menu_today)
                                .setContentTitle("All tracked games finished")
                                .setAutoCancel(true)
                                .build(),
                        )
                        // A start handled while this pass ran owns the service now; ending here would take its loop down.
                        currentCoroutineContext().ensureActive()
                        finish()
                        return
                    }

                    val status = statusNotification(followsNow.size, scoreTicker(byFeed, last))
                    if (status != lastStatus) {
                        lastStatus = status
                        nm.notify(STATUS_NOTIF_ID, status)
                    }
                    wake?.let { runCatching { it.release() } }

                    // A change the score delay is holding back is read again when it is due, not up to a poll later.
                    val nowMs = System.currentTimeMillis()
                    val due =
                        byFeed.keys
                            .flatMap { f ->
                                dates.mapNotNull { d ->
                                    ScoreboardRepository.nextChangeMs(LeagueCatalog.pathFor(f), d)
                                }
                            }.minOrNull()
                    delay(due?.let { (it - nowMs).coerceIn(MIN_WAIT_MS, POLL_MS) } ?: POLL_MS)
                }
            } catch (e: CancellationException) {
                // A superseding start cancels this loop; finishing here would tear down the successor's wake lock and service.
                throw e
            } catch (_: Exception) {
                // A transient feed/parse failure skips this cycle; polling continues until follows end or MAX_RUN_MS.
                delay(POLL_MS)
            }
        }

        /** The ESPN dates a followed game can be filed under: the viewer's today, and yesterday for an overrun. */
        private fun monitorDates(): List<String> {
            val now = System.currentTimeMillis()
            return (
                EspnDateMapper.espnDates(EspnDateMapper.window(SportsTimeZone.live, -1, now)) +
                    EspnDateMapper.espnDates(EspnDateMapper.window(SportsTimeZone.live, 0, now))
            ).distinct()
        }

        private fun scoreTicker(
            byFeed: Map<String, List<String>>,
            last: Map<String, EspnScoreboardClient.Score>,
        ): String =
            byFeed.entries.take(3).joinToString(" · ") { (feed, games) ->
                games.firstNotNullOfOrNull { g -> last["$feed|$g"] }?.let {
                    "${it.abbrB} ${CricketScore.display(it.scoreB) ?: it.scoreB}-${CricketScore.display(it.scoreA) ?: it.scoreA} ${it.abbrA}"
                } ?: feed
            }

        private fun finish() {
            wake?.let { runCatching { it.release() } }
            wake = null
            nm.cancel(STATUS_NOTIF_ID)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }

        // Android 15+ ends a dataSync service after 6 h in 24 h and crashes the app if it does not stop within seconds.
        override fun onTimeout(
            startId: Int,
            fgsType: Int,
        ) {
            loopJob?.cancel()
            finish()
        }

        override fun onDestroy() {
            alive = false
            wake?.let { runCatching { it.release() } }
            wake = null
            scope.cancel()
            super.onDestroy()
        }
    }

    /**
     * Re-arms the foreground monitor after reboot when followed games exist. Apps targeting Android 15 or later
     * cannot start a dataSync service from BOOT_COMPLETED, so there [startIfFollowing] picks it up when the launcher
     * is next on screen.
     */
    fun rearmOnBoot(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 35) return
        startIfFollowing(ctx)
    }

    /** Starts the monitor when games are followed and it is not already running. Call it while the app is visible. */
    fun startIfFollowing(ctx: Context) {
        val appCtx = ctx.applicationContext
        if (ScoreMonitorService.alive || follows(appCtx).isEmpty()) return
        val i = Intent(appCtx, ScoreMonitorService::class.java)
        // Boot re-arm can race FGS start restrictions; failure just means the next visible start picks it up.
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) appCtx.startForegroundService(i) else appCtx.startService(i)
        }
    }
}
