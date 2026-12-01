package com.carteltv.tv.alert

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.trakt.TraktAuth
import com.carteltv.tv.data.trakt.TraktClient
import com.carteltv.tv.recording.GameRecordings
import com.carteltv.tv.recording.SeriesRecordings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import com.carteltv.tv.nav.AppLauncher

/**
 * New-episode alerts: a daily scan of the Trakt "my shows" calendar for the coming week; every episode not
 * alerted before folds into one digest notification. The dedupe ledger lives in this module's own
 * SharedPreferences (deliberately outside AppPreferences.kt) and holds only the episodes still in the scanned week.
 */
object EpisodeAlertScheduler {

    const val CHANNEL_ID = "carteltv_episodes"
    private const val PREFS = "carteltv_alerts"
    private const val LEDGER_KEY = "aired_ledger"
    private const val SCAN_HOUR = 10
    private const val SCAN_DAYS = 7
    private const val REQUEST_CODE = 0xE91
    private const val WORK_NAME = "carteltv_episode_scan"

    /**
     * Schedules the daily scan as unique periodic work (survives reboot, Doze and process death).
     * Idempotent: an already-queued job keeps its schedule.
     */
    fun armDaily(ctx: Context) {
        var next = ZonedDateTime.of(LocalDate.now(), LocalTime.of(SCAN_HOUR, 0), ZoneId.systemDefault())
        if (next.toInstant().toEpochMilli() <= System.currentTimeMillis()) next = next.plusDays(1)
        val delay = next.toInstant().toEpochMilli() - System.currentTimeMillis()
        val request = PeriodicWorkRequestBuilder<EpisodeScanWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(ctx.applicationContext)
            .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    class EpisodeScanWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            // The same daily wake books the coming games of teams set to record, and new airings of recorded series.
            GameRecordings.sync(applicationContext)
            SeriesRecordings.sync(applicationContext)
            // A failed scan backs off and retries a few times today instead of waiting a full day.
            if (scanOnce(applicationContext) || runAttemptCount >= MAX_ATTEMPTS) Result.success() else Result.retry()
        }
    }

    private const val MAX_ATTEMPTS = 3

    /** Never throws but cancellation. False means a transient failure (Trakt unreachable, or an unexpected error) worth retrying. */
    private suspend fun scanOnce(ctx: Context): Boolean {
        try {
            // On a quiet week this scan is the only Trakt call, so it renews an expiring token itself.
            TraktAuth.ensureFresh()
            val token = AppPreferences.trakt.traktToken
            if (!TraktClient.isConfigured || token.isBlank()) return true

            val trakt = TraktClient(token)
            val episodes = suspendRunCatching { trakt.myEpisodes(LocalDate.now(), SCAN_DAYS) }.getOrNull() ?: return false

            // An empty week keeps the ledger, so a calendar that briefly comes back empty cannot re-alert the week.
            if (episodes.isEmpty()) return true

            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val alerted = sp.getStringSet(LEDGER_KEY, emptySet()).orEmpty()
            val fresh = episodes.filter { ledgerKey(it) !in alerted }
                .groupBy { it.show }.toList()

            if (fresh.isNotEmpty()) notifyDigest(ctx, fresh.take(4))
            // Episodes that have left the week never come back into it, so the ledger keeps only this week's.
            val week = episodes.mapTo(HashSet(), ::ledgerKey)
            if (week != alerted) sp.edit().putStringSet(LEDGER_KEY, week).apply()
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
    }

    private fun ledgerKey(e: TraktClient.CalendarEpisode) = "${e.show}:${e.season}:${e.episode}"

    private fun notifyDigest(ctx: Context, byShow: List<Pair<String, List<TraktClient.CalendarEpisode>>>) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "New episodes", NotificationManager.IMPORTANCE_DEFAULT))
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val total = byShow.sumOf { it.second.size }
        val text = byShow.joinToString(" · ") { (show, eps) ->
            "$show " + if (eps.size > 1) "(×${eps.size})" else "S${eps[0].season}E${eps[0].episode}"
        }
        val tap = PendingIntent.getActivity(
            ctx, REQUEST_CODE,
            AppLauncher.mainIntent(ctx),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        nm.notify(
            0xE92,
            NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_my_calendar)
                .setContentTitle("$total new episode${if (total != 1) "s" else ""} this week")
                .setContentText(text)
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build(),
        )
    }
}
