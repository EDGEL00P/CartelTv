package com.carteltv.tv.recording

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.carteltv.tv.alert.KickoffAlertScheduler
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.engine.stability.ExactAlarms
import com.carteltv.tv.engine.stability.SecretVault
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * Scheduled recordings: persisted (SecretVault-encrypted), triggered by exact
 * AlarmManager alarms, reboot-survivable via BOOT_COMPLETED re-arm.
 */
object RecordingScheduler {
    @Serializable
    data class Job(
        val id: String,
        val title: String,
        val url: String,
        val startMs: Long,
        val durationMs: Long = 60_000L,
        val maxBytes: Long = 0L,
        /** "smb://…" recording target; null = device storage. */
        val dest: String? = null,
        /** DVR padding: capture starts this much earlier than startMs. */
        val padBeforeMs: Long = 0L,
        /** DVR padding: capture runs this much past the program end. */
        val padAfterMs: Long = 0L,
        /** The league and scoreboard name of the game being recorded; null for an ordinary programme. */
        val feed: String? = null,
        val game: String? = null,
        /** The [SeriesRecordings] series this airing was booked for; null for a one-off. */
        val series: String? = null,
    )

    /** Alarm time: program start pulled forward by the before-padding. */
    fun armTime(job: Job): Long = job.startMs - job.padBeforeMs.coerceAtLeast(0L)

    /** Capture length: program length plus both paddings. */
    fun captureDuration(job: Job): Long = job.durationMs + job.padBeforeMs.coerceAtLeast(0L) + job.padAfterMs.coerceAtLeast(0L)

    private val json get() = HttpSupport.json

    // All ledger read-modify-writes share this lock: schedule (UI), prune (IO catch-up),
    // and TriggerReceiver (main) would otherwise lose one side's update.
    private val ledgerLock = Any()

    fun all(): List<Job> =
        SecretVault.decrypt(AppPreferences.general.scheduledJobsRaw, "sched_jobs")?.let { raw ->
            runCatching { json.decodeFromString<List<Job>>(raw) }.getOrDefault(emptyList())
        } ?: emptyList()

    private fun write(jobs: List<Job>) {
        // Encrypt may fail (null): skip the write rather than blank the ledger.
        val cipher = SecretVault.encrypt(json.encodeToString(jobs), "sched_jobs") ?: return
        AppPreferences.general.scheduledJobsRaw = cipher
    }

    /** One arming law: exact when permitted, inexact-while-idle otherwise (mirrors schedule()). */
    private fun arm(
        ctx: Context,
        startMs: Long,
        pi: PendingIntent,
    ) {
        runCatching { ExactAlarms.set(ctx, startMs, pi) }.onFailure { Log.w(TAG, "alarm not armed", it) }
    }

    private const val TAG = "RecordingScheduler"

    private fun alarmManager(ctx: Context) = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun pi(
        ctx: Context,
        job: Job,
    ): PendingIntent {
        val i =
            Intent(ctx, TriggerReceiver::class.java)
                .setAction("com.carteltv.tv.recording.TRIGGER")
                .putExtra("job", json.encodeToString(job))
        // Id-distinct request code: two jobs hashing alike must not share a
        // PendingIntent (the later arm would silently erase the earlier).
        val requestCode = (job.id.hashCode() * 31 + job.startMs.hashCode())
        return PendingIntent.getBroadcast(
            ctx,
            requestCode,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** Schedules a capture to device storage, padded by the user's DVR padding preferences. */
    fun schedule(
        ctx: Context,
        title: String,
        url: String,
        startMs: Long,
        durationMs: Long,
        feed: String? = null,
        game: String? = null,
        series: String? = null,
    ): Job {
        val job =
            Job(
                id = "sched_${System.currentTimeMillis()}",
                title = title,
                url = url,
                startMs = startMs,
                durationMs = durationMs,
                padBeforeMs = (AppPreferences.general.recPadBeforeMin * 60_000L).coerceAtLeast(0L),
                padAfterMs = (AppPreferences.general.recPadAfterMin * 60_000L).coerceAtLeast(0L),
                feed = feed,
                game = game,
                series = series,
            )
        synchronized(ledgerLock) { write(all() + job) }

        arm(ctx, armTime(job), pi(ctx, job))
        return job
    }

    fun cancel(
        ctx: Context,
        jobId: String,
    ): Boolean =
        synchronized(ledgerLock) {
            val jobs = all()
            val victim = jobs.firstOrNull { it.id == jobId } ?: return false
            alarmManager(ctx).cancel(pi(ctx, victim))
            write(jobs.filterNot { it.id == jobId })
            return true
        }

    /** When the padded capture window closes. */
    fun endTime(job: Job): Long = armTime(job) + captureDuration(job)

    /** Whether a capture over [fromMs] to [untilMs] would cut into a booked or running one: one capture runs at a time. */
    fun clashes(
        fromMs: Long,
        untilMs: Long,
    ): Boolean =
        all().any { fromMs < endTime(it) && armTime(it) < untilMs } ||
            (RecordingService.capturing && fromMs < RecordingService.captureEndsAt)

    /** Fires every job whose alarm time has passed, for a process that died or was off when an alarm was due. */
    fun fireDue(ctx: Context) {
        val now = System.currentTimeMillis()
        all().filter { armTime(it) <= now }.forEach { fire(ctx, it) }
    }

    /**
     * Starts [job] for what is left of its window and drops it from the ledger. One lock covers the check, the
     * start and the drop, so the alarm and the app-start catch-up never both start it. A job whose window has
     * closed is dropped unstarted; a refused background start (API 31+) keeps the job and retries shortly.
     */
    private fun fire(
        ctx: Context,
        job: Job,
    ) {
        synchronized(ledgerLock) {
            val jobs = all()
            if (jobs.none { it.id == job.id }) return
            if (endTime(job) > System.currentTimeMillis()) {
                try {
                    RecordingService.start(ctx, job)
                } catch (_: IllegalStateException) {
                    retrySoon(ctx, job)
                    return
                }
            }
            write(jobs.filterNot { it.id == job.id })
        }
    }

    private fun retrySoon(
        ctx: Context,
        job: Job,
    ) {
        arm(ctx, System.currentTimeMillis() + RETRY_MS, pi(ctx, job))
    }

    private const val RETRY_MS = 2 * 60_000L

    /** Re-arms every future job after a reboot or a change to the exact-alarm grant. */
    fun rearmAll(ctx: Context) {
        val now = System.currentTimeMillis()
        all().filter { armTime(it) > now }.forEach { job -> arm(ctx, armTime(job), pi(ctx, job)) }
    }

    /** Arms every pending job the moment the viewer allows exact alarms, so none stays on its inexact alarm. */
    class ExactAlarmReceiver : BroadcastReceiver() {
        override fun onReceive(
            ctx: Context,
            intent: Intent,
        ) {
            if (!ExactAlarms.isGrantChanged(intent) || !ExactAlarms.allowed(ctx)) return
            rearmAll(ctx.applicationContext)
            KickoffAlertScheduler.rearmAll(ctx.applicationContext)
        }
    }

    /** Alarm receiver: fires the job at its alarm time. */
    class TriggerReceiver : BroadcastReceiver() {
        override fun onReceive(
            ctx: Context,
            intent: Intent,
        ) {
            val jobJson = intent.getStringExtra("job") ?: return
            val job = runCatching { json.decodeFromString<Job>(jobJson) }.getOrNull() ?: return
            fire(ctx.applicationContext, job)
        }
    }
}
