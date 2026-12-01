package com.carteltv.tv.alert

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import com.carteltv.tv.AppScope
import com.carteltv.tv.PlayerHostActivity
import com.carteltv.tv.R
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.ScoreboardRepository
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.engine.stability.ExactAlarms
import com.carteltv.tv.nav.AppLauncher
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * The viewer's crew (followed teams and leagues) and start alerts for the Sports screen. Both are per profile: the
 * household shares a box, not a taste in teams. An alert is an exact alarm that fires [LEAD_MS] before kickoff and
 * survives reboot via [rearmAll].
 */
object KickoffAlertScheduler {
    const val CHANNEL_START_ALERTS = "carteltv_start_alerts"

    /** The shared menu wording for both alert entry points (the game sheet and the live guide), so the two never drift apart. */
    const val ARM_TEXT = "Alert me at the start"
    const val CANCEL_TEXT = "Cancel start alert"

    private const val LEAD_MS = 5 * 60_000L
    private const val AUTO_ARM_HORIZON_MS = 48 * 3600_000L
    /** The crew as it was stored before it was kept per profile; read once, to seed the first profile. */
    private const val KEY_CREW = "crew"
    private const val KEY_ALERTS = "start_alerts"

    @Serializable
    data class StartAlert(
        val feed: String,
        val game: String,
        val startMs: Long,
        val network: String? = null,
        /** Channel chosen for this game; lets the alert open the stream directly. */
        val url: String? = null,
        val channelName: String? = null,
        /** What tells the game from another with the same name (a doubleheader); null for a programme. */
        val gameKey: String? = null,
        /** The profile that armed it; null for one armed before profiles were kept, which stands for anyone. */
        val profile: String? = null,
        /**
         * Following armed it, so unfollowing may drop it. An alert set by hand from the match centre is the viewer's
         * own request for that game and outlives the teams they follow.
         */
        val byFollow: Boolean = false,
    ) {
        val id: String get() = "$feed|${gameKey ?: game}"
    }

    /** Bumps on every change; snapshot state, so a screen that reads it refreshes its stars and buttons. */
    var version: Int by mutableIntStateOf(0)
        private set

    private fun sp(ctx: Context): SharedPreferences = ctx.getSharedPreferences("carteltv_alerts", Context.MODE_PRIVATE)

    private fun crewKey(ctx: Context): String = "${KEY_CREW}_${AppPreferences.general.activeProfileId}"

    private fun leaguesKey(ctx: Context): String = "leagues_${AppPreferences.general.activeProfileId}"

    /** The active profile's followed teams; a crew stored before profiles were per-person seeds the first of them. */
    private fun crew(ctx: Context): Set<String> {
        val key = crewKey(ctx)
        sp(ctx).getStringSet(key, null)?.let { return it }
        val legacy = sp(ctx).getStringSet(KEY_CREW, emptySet()).orEmpty()
        if (legacy.isNotEmpty()) sp(ctx).edit().putStringSet(key, legacy).remove(KEY_CREW).apply()
        return legacy
    }

    fun teams(ctx: Context): Set<String> = crew(ctx)

    /** The active profile's followed leagues, keyed the way callers pass a feed. */
    fun followedLeagues(ctx: Context): Set<String> = sp(ctx).getStringSet(leaguesKey(ctx), emptySet()).orEmpty()

    fun inLeague(
        ctx: Context,
        feed: String,
    ): Boolean = feed in followedLeagues(ctx)

    fun toggleLeague(
        ctx: Context,
        feed: String,
    ) {
        val cur = followedLeagues(ctx).toMutableSet()
        if (!cur.remove(feed)) cur.add(feed)
        sp(ctx).edit().putStringSet(leaguesKey(ctx), cur).apply()
        version++
    }

    private fun teamKey(
        feed: String,
        team: String,
    ) = "$feed|$team"

    fun inCrew(
        ctx: Context,
        feed: String,
        team: String?,
        teamId: String? = null,
    ): Boolean {
        if (team == null && teamId == null) return false
        val keys = crew(ctx)
        val fed = "$feed|"
        // A club followed before ids were kept matches by name; an id match wins for a renamed club.
        return keys.contains(teamKey(feed, teamId ?: team.orEmpty())) || keys.any { it.startsWith(fed) && it.removePrefix(fed) == team }
    }

    /** Followed per league; the club's id keys it so a rename does not lose the club. */
    fun toggleCrew(
        ctx: Context,
        feed: String,
        team: String,
        teamId: String? = null,
    ) {
        val cur = crew(ctx).toMutableSet()
        val k = teamKey(feed, teamId ?: team)
        if (!cur.remove(k)) cur.add(k)
        sp(ctx).edit().putStringSet(crewKey(ctx), cur).apply()
        version++
    }

    fun involvesCrew(
        ctx: Context,
        feed: String,
        g: EspnScoreboardClient.Score,
    ): Boolean = inLeague(ctx, feed) || inCrew(ctx, feed, g.nameA, g.idA) || inCrew(ctx, feed, g.nameB, g.idB)

    /** An alert this profile holds: its own, or one from before profiles were kept, which stands for whoever watches. */
    private fun StartAlert.isMine(me: String): Boolean = profile == null || profile == me

    /**
     * The active profile changed: alarms the profile that left had armed are cancelled, the ones this profile already
     * holds are armed again, and [version] bumps so the stars and follow buttons redraw against the new crew.
     */
    fun switchedProfile(ctx: Context) {
        val me = AppPreferences.general.activeProfileId
        val all = alerts(ctx)
        val theirs = all.filterNot { it.isMine(me) }
        theirs.forEach { runCatching { alarmManager(ctx).cancel(pi(ctx, it)) } }
        val mine = all - theirs.toSet()
        mine.filter { it.startMs > System.currentTimeMillis() }.forEach { runCatching { arm(ctx, it) } }
        if (theirs.isNotEmpty()) write(ctx, mine)
        version++
        // Goal follows belong to a person too: the one that left keeps its set stored but unread, and the monitor is
        // pointed at whoever just arrived rather than after its next poll.
        runCatching { LiveScoreMonitor.followActiveProfile(ctx.applicationContext) }
        // The new profile's alerts are armed now rather than at the next poll, and the ones for games it does not
        // follow go with the profile that armed them. A switch happens on the main thread; this is not its work.
        AppScope.io.launch { runCatching { syncFollows(ctx.applicationContext) } }
    }

    /** Arms this profile's followed games from the boards already in hand, then drops the alerts it no longer follows. */
    private fun syncFollows(ctx: Context) {
        val boards =
            LeagueCatalog.enabled(AppPreferences.player.activeLeagues)
                .associate { (label, path) -> label to ScoreboardRepository.knownBoards(path) }
                .filterValues { it.isNotEmpty() }
        boards.forEach { (label, games) -> runCatching { autoArm(ctx, label, games) } }
        pruneUnfollowed(ctx, boards)
    }

    /**
     * Alerts following created for games this profile no longer follows. Only those are judged: an alert set by hand
     * is the viewer's own request, a programme alert has no game to judge, and a game the feed no longer lists has
     * nothing here that can speak for it.
     */
    @Synchronized
    private fun pruneUnfollowed(
        ctx: Context,
        boards: Map<String, List<EspnScoreboardClient.Score>>,
    ) {
        val me = AppPreferences.general.activeProfileId
        val cur = alerts(ctx)
        val gone =
            cur.filter { alert ->
                // Another profile's alarm is its own; it is cancelled at the switch, not judged by this crew.
                if (!alert.isMine(me)) return@filter false
                if (!alert.byFollow) return@filter false
                val key = alert.gameKey ?: return@filter false
                val game = boards[alert.feed]?.firstOrNull { it.key == key } ?: return@filter false
                !involvesCrew(ctx, alert.feed, game)
            }
        if (gone.isEmpty()) return
        gone.forEach { runCatching { alarmManager(ctx).cancel(pi(ctx, it)) } }
        write(ctx, cur - gone.toSet())
    }

    fun alerts(ctx: Context): List<StartAlert> =
        sp(ctx)
            .getString(KEY_ALERTS, null)
            ?.let { raw ->
                runCatching { HttpSupport.json.decodeFromString<List<StartAlert>>(raw) }.getOrNull()
            }.orEmpty()

    /** One writer at a time: a profile switch cancels on the main thread while the follows sync arms on another. */
    @Synchronized
    private fun write(
        ctx: Context,
        list: List<StartAlert>,
    ) {
        sp(ctx).edit().putString(KEY_ALERTS, HttpSupport.json.encodeToString(list)).apply()
        version++
    }

    fun hasAlert(
        ctx: Context,
        feed: String,
        game: String,
        gameKey: String? = null,
    ): Boolean {
        val me = AppPreferences.general.activeProfileId
        return alerts(ctx).any { it.id == "$feed|${gameKey ?: game}" && it.isMine(me) }
    }

    private fun alarmManager(ctx: Context) = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun pi(
        ctx: Context,
        r: StartAlert,
    ): PendingIntent {
        val i =
            Intent(ctx, StartAlertReceiver::class.java)
                .setAction("com.carteltv.tv.alert.START_ALERT")
                .putExtra("alert", HttpSupport.json.encodeToString(r))
        return PendingIntent.getBroadcast(
            ctx,
            r.id.hashCode(),
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun fireAt(r: StartAlert): Long = r.startMs - LEAD_MS

    private fun arm(
        ctx: Context,
        r: StartAlert,
    ) {
        // A kickoff already inside the lead window still gets its alert: AlarmManager fires a past trigger time at once.
        ExactAlarms.set(ctx, fireAt(r), pi(ctx, r))
    }

    /** Sets a start alert for [g]. Returns false when kickoff is already too close or past. */
    fun armAlert(
        ctx: Context,
        feed: String,
        g: EspnScoreboardClient.Score,
        url: String? = null,
        channelName: String? = null,
        byFollow: Boolean = false,
    ): Boolean = armAlert(ctx, feed, g.name, g.startMs, g.network, url, channelName, g.key, byFollow)

    /** Sets a start alert for any programme: a game, a show or a film on a live channel. */
    @Synchronized
    fun armAlert(
        ctx: Context,
        feed: String,
        title: String,
        startMs: Long,
        network: String? = null,
        url: String? = null,
        channelName: String? = null,
        gameKey: String? = null,
        byFollow: Boolean = false,
    ): Boolean {
        if (startMs <= System.currentTimeMillis() + 30_000L) return false
        val r =
            StartAlert(
                feed,
                title,
                startMs,
                network,
                url,
                channelName,
                gameKey,
                AppPreferences.general.activeProfileId,
                byFollow,
            )
        val rest = alerts(ctx).filterNot { it.id == r.id }
        write(ctx, rest + r)
        arm(ctx, r)
        return true
    }

    @Synchronized
    fun cancelAlert(
        ctx: Context,
        feed: String,
        game: String,
        gameKey: String? = null,
    ) {
        val cur = alerts(ctx)
        val victim = cur.firstOrNull { it.id == "$feed|${gameKey ?: game}" } ?: return
        alarmManager(ctx).cancel(pi(ctx, victim))
        write(ctx, cur - victim)
    }

    /** After a reboot: arm what this profile holds, so a household's other crews are not all scheduled at once. */
    fun rearmAll(ctx: Context) {
        val now = System.currentTimeMillis()
        val me = AppPreferences.general.activeProfileId
        val stored = alerts(ctx)
        val live = stored.filter { it.startMs > now }
        if (live.size != stored.size) write(ctx, live)
        live.filter { it.isMine(me) }.forEach { runCatching { arm(ctx, it) } }
    }

    /** For every upcoming game of a followed team: arm a start alert and follow it for goal alerts. */
    fun autoArm(
        ctx: Context,
        feed: String,
        games: List<EspnScoreboardClient.Score>,
    ) {
        val now = System.currentTimeMillis()
        for (g in games) {
            if (!involvesCrew(ctx, feed, g)) continue
            // A game called off keeps its original start in the feed, so its alert would fire for a game that is not on.
            if (g.calledOff) {
                cancelAlert(ctx, feed, g.name, g.key)
                continue
            }
            if (g.state != "pre" || g.startMs <= now || g.startMs - now > AUTO_ARM_HORIZON_MS) continue
            if (!hasAlert(ctx, feed, g.name, g.key)) armAlert(ctx, feed, g, byFollow = true)
            LiveScoreMonitor.ensureFollowed(ctx, feed, g.key)
        }
    }

    class StartAlertReceiver : BroadcastReceiver() {
        override fun onReceive(
            ctx: Context,
            intent: Intent,
        ) {
            val raw = intent.getStringExtra("alert") ?: return
            val r = runCatching { HttpSupport.json.decodeFromString<StartAlert>(raw) }.getOrNull() ?: return
            val app = ctx.applicationContext
            write(app, alerts(app).filterNot { it.id == r.id })

            val nm = app.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL_START_ALERTS) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_START_ALERTS, "Start alerts", NotificationManager.IMPORTANCE_HIGH),
                )
            }

            val onAir = r.channelName?.let(GuideModel::displayName) ?: r.network
            val watch: Intent? =
                r.url?.let {
                    Intent(app, PlayerHostActivity::class.java)
                        .putExtra("url", it)
                        .putExtra("title", onAir ?: r.game)
                        .putExtra("refId", "live:sports")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            val tapIntent = watch ?: AppLauncher.mainIntent(app, "scores")
            val tap =
                PendingIntent.getActivity(
                    app,
                    r.id.hashCode(),
                    tapIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            val mins = ((r.startMs - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(0)
            nm.notify(
                r.id.hashCode(),
                NotificationCompat
                    .Builder(app, CHANNEL_START_ALERTS)
                    .setSmallIcon(R.drawable.ph_broadcast)
                    .setContentTitle("${r.game} starts ${if (mins <= 1) "now" else "in $mins min"}")
                    .setContentText(listOfNotNull(onAir?.let { "On $it." }, "Press to tune in.".takeIf { watch != null }).joinToString(" "))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .setContentIntent(tap)
                    .build(),
            )

            // Starting an activity from the background is only honoured while the app is in the foreground,
            // so this is best effort; the notification above is the dependable path.
            if (watch != null && AppPreferences.sports.sportsAutoPlay) runCatching { app.startActivity(watch) }
        }
    }
}
