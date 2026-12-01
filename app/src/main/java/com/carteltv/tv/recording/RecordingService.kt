package com.carteltv.tv.recording

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.ScoreboardRepository
import com.carteltv.tv.nav.AppLauncher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

/**
 * M7 — Recording foreground service. One capture per start; stopSelf when capture ends.
 * Writes to app-external-files (no storage permission needed). Notification has STOP action.
 */
class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var capture: HlsCapture? = null

    /** The newest start id, so the end of a capture also covers a STOP that came after its own start. */
    @Volatile private var lastStartId = 0
    private lateinit var nm: NotificationManager

    companion object {
        const val CH_ID = "carteltv_recordings"
        const val NOTIF_ID_BASE = 0xC171
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_DURATION_MS = "duration_ms"
        const val EXTRA_MAX_BYTES = "max_bytes"
        const val EXTRA_DEST = "dest" // "smb://..." for SMB target; default device
        private const val EXTRA_FEED = "feed"
        private const val EXTRA_GAME = "game"
        private const val EXTRA_GAME_START = "game_start"
        private const val OVERTIME_POLL_MS = 60_000L
        const val ACTION_STOP = "com.carteltv.tv.recording.STOP"
        const val STOP_EXTRA_ID = "notif_id"

        fun start(
            ctx: Context,
            url: String,
            title: String,
            durationMs: Long = 60_000L,
        ) = launch(ctx, request(ctx, url, title, durationMs))

        /**
         * Starts a scheduled job for what is left of its window, so a late start still ends on time. A game job
         * carries its game, so the capture can run into overtime.
         */
        fun start(
            ctx: Context,
            job: RecordingScheduler.Job,
        ) {
            val i =
                request(ctx, job.url, job.title, RecordingScheduler.endTime(job) - System.currentTimeMillis())
                    .putExtra(EXTRA_MAX_BYTES, job.maxBytes)
                    .putExtra(EXTRA_FEED, job.feed)
                    .putExtra(EXTRA_GAME, job.game)
                    .putExtra(EXTRA_GAME_START, job.startMs)
            job.dest?.let { i.putExtra(EXTRA_DEST, it) }
            launch(ctx, i)
        }

        private fun request(
            ctx: Context,
            url: String,
            title: String,
            durationMs: Long,
        ): Intent =
            Intent(ctx, RecordingService::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_DURATION_MS, durationMs)

        private fun launch(
            ctx: Context,
            i: Intent,
        ) {
            // startForegroundService for reliable background record
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        @Volatile var capturing: Boolean = false
            private set

        /** When the running capture is due to end; meaningful only while [capturing]. */
        @Volatile var captureEndsAt = 0L
            private set

        @Volatile private var gameKey: String? = null

        /** "feed|game" of the running capture; null when it is not a game or nothing is recording. */
        val capturingGame: String? get() = gameKey.takeIf { capturing }

        @Volatile private var captureUrl: String? = null

        /** The stream the running capture reads, so the connection it holds is counted against its account. */
        val capturingUrl: String? get() = captureUrl.takeIf { capturing }

        fun stopCapture(ctx: Context) {
            val i = Intent(ctx, RecordingService::class.java).setAction(ACTION_STOP)
            // The service may not be running (capture already ended); a refused
            // foreground start throws on API 31+ and must not crash the caller.
            suspendRunCatching {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            }
        }

        fun recordingsDir(ctx: Context): File = File(ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "Recordings").apply { mkdirs() }

        fun listRecordings(ctx: Context): List<File> =
            recordingsDir(ctx).listFiles { f -> f.extension == "ts" }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        // FGS law: promote FIRST, decide after — an early return below must
        // never owe the system a startForeground it never gave (remote-
        // startable service ⇒ ForegroundServiceDidNotStartInTime crash).
        nm =
            getSystemService(NotificationManager::class.java).apply {
                createNotificationChannel(NotificationChannel(CH_ID, "Recordings", NotificationManager.IMPORTANCE_LOW))
            }
        lastStartId = startId
        val notifId = (NOTIF_ID_BASE + startId)
        startForeground(notifId, buildNotification(intent?.getStringExtra(EXTRA_TITLE), notifId))

        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            // A running capture closes its file, posts where it went and then stops the service itself.
            val running = capture?.takeIf { capturing }
            if (running != null) running.stop() else stopSelf(startId)
            return START_NOT_STICKY
        }
        val url =
            intent?.getStringExtra(EXTRA_URL) ?: run {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
                return START_NOT_STICKY
            }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Recording"
        val durMs = intent.getLongExtra(EXTRA_DURATION_MS, 60_000L)
        val maxBytes = intent.getLongExtra(EXTRA_MAX_BYTES, 0L)

        val tsFmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        val safeName = title.replace(Regex("[^A-Za-z0-9_-]+"), "_").take(40)
        val requestedDest = intent.getStringExtra(EXTRA_DEST)
        val sink: CaptureSink =
            when {
                requestedDest == null -> {
                    LocalCaptureSink(File(recordingsDir(this), "${safeName}_${tsFmt.format(Date())}.ts"))
                }

                requestedDest.startsWith("smb://") -> {
                    SmbCaptureSink(requestedDest)
                }

                requestedDest.startsWith("content://") -> {
                    SafCaptureSink(this, requestedDest, "${safeName}_${tsFmt.format(Date())}.ts")
                }

                else -> {
                    LocalCaptureSink(File(recordingsDir(this), "${safeName}_${tsFmt.format(Date())}.ts"))
                }
            }

        startForeground(notifId, buildNotification(title, notifId))

        // One-capture law: a second start supersedes — stop the previous
        // capture first so its STOP button / onDestroy never orphan it.
        capture?.stop()
        val c = HlsCapture(url, sink) { LocalCaptureSink(File(recordingsDir(this), "${safeName}_${tsFmt.format(Date())}.ts")) }
        capture = c
        captureUrl = url
        capturing = true
        val scheduledEnd = System.currentTimeMillis() + durMs
        captureEndsAt = scheduledEnd
        val feed = intent.getStringExtra(EXTRA_FEED)
        val game = intent.getStringExtra(EXTRA_GAME)
        gameKey = if (feed != null && game != null) "$feed|$game" else null
        val overtime =
            if (feed != null && game != null) {
                val gameStart = intent.getLongExtra(EXTRA_GAME_START, 0L)
                scope.launch { followGame(c, feed, game, gameStart, scheduledEnd, durMs) }
            } else {
                null
            }
        scope.launch {
            val end =
                try {
                    c.run(maxDurationMs = durMs, maxBytes = maxBytes)
                } catch (e: CancellationException) {
                    // The service is being destroyed; the capture has closed its file, so still say where it went.
                    notifyEnd(c, title, CaptureEnd.Stopped, notifId + 9000)
                    throw e
                } finally {
                    overtime?.cancel()
                    if (capture === c) capturing = false
                }
            notifyEnd(c, title, end, notifId + 9000)
            // A superseded capture must not demote or stop the service its successor is running in.
            if (capture === c) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(lastStartId)
            }
        }
        return START_REDELIVER_INTENT
    }

    /** Keeps [c] running while its game is still being played; with no scoreboard the scheduled end stands. */
    private suspend fun followGame(
        c: HlsCapture,
        feed: String,
        game: String,
        gameStart: Long,
        scheduledEnd: Long,
        durMs: Long,
    ) {
        var end = scheduledEnd
        delay((scheduledEnd - GameRecordingPolicy.WATCH_BEFORE_END_MS - System.currentTimeMillis()).coerceAtLeast(0L))
        while (scope.isActive && capture === c) {
            // Read straight from the source: the shared cache answers a failed fetch with the last board.
            val state =
                suspendRunCatching {
                    ScoreboardRepository.source.scoreboardOrNull(LeagueCatalog.pathFor(feed), null)
                }.getOrNull()
                    ?.firstOrNull { it.name == game && GameRecordingPolicy.sameGame(it.startMs, gameStart) }
                    ?.state
            val next = GameRecordingPolicy.endAt(scheduledEnd, end, System.currentTimeMillis(), state)
            if (next > end && capture === c) {
                c.extendTo(durMs + (next - scheduledEnd))
                end = next
                captureEndsAt = next
            }
            delay(OVERTIME_POLL_MS)
        }
    }

    // Android 15+ ends a dataSync service after 6 h in 24 h and crashes the app if it does not stop within seconds.
    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        capture?.stop()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        capture?.stop()
        capturing = false
        scope.cancel()
        super.onDestroy()
    }

    private fun notifyEnd(
        c: HlsCapture,
        title: String,
        end: CaptureEnd,
        id: Int,
    ) {
        val shown =
            if (end == CaptureEnd.NetworkFallback || c.fellBack) {
                "$title (on device — network folder unreachable)"
            } else {
                title
            }
        suspendRunCatching { nm.notify(id, finalNotification(shown, end, id, c.flushFailed)) }
    }

    private fun recordingsIntent(notifId: Int): PendingIntent =
        PendingIntent.getActivity(
            this,
            notifId,
            AppLauncher.mainIntent(this, "recordings"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun buildNotification(
        title: String?,
        notifId: Int,
    ): Notification {
        val stopIntent =
            PendingIntent.getService(
                this,
                notifId,
                Intent(this, RecordingService::class.java).setAction(ACTION_STOP).putExtra(STOP_EXTRA_ID, notifId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat
            .Builder(this, CH_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title?.let { "Recording $it" } ?: "Recording")
            .setContentText("Select Stop to save")
            .setContentIntent(recordingsIntent(notifId))
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopIntent)
            .setOngoing(true)
            .build()
    }

    private fun finalNotification(
        title: String,
        end: CaptureEnd,
        notifId: Int,
        flushFailed: String?,
    ): Notification {
        val desc =
            when (end) {
                is CaptureEnd.Finished -> {
                    "Saved. ${"%.1f".format(end.bytes / 1e6)} MB in ${end.segments} " +
                        if (end.segments == 1) "segment." else "segments."
                }

                CaptureEnd.StreamLost -> {
                    "Source interrupted. Partial file kept."
                }

                CaptureEnd.StorageFull -> {
                    "Storage almost full. Recording stopped."
                }

                CaptureEnd.SizeCapped -> {
                    "Size limit reached. Recording stopped."
                }

                CaptureEnd.NetworkFallback -> {
                    "Network folder unavailable. Saved on this device."
                }

                CaptureEnd.Stopped -> {
                    "Stopped. File saved."
                }

                is CaptureEnd.WriteError -> {
                    "Write error: ${end.message}"
                }
            }
        // A failed teardown flush means the tail never reached the disk. Say that outright instead of leading with
        // "Saved." and warning afterwards, which reads as a clean save.
        val text =
            if (flushFailed != null && end !is CaptureEnd.WriteError) {
                "The tail of this recording was lost ($flushFailed)."
            } else {
                desc
            }
        return NotificationCompat
            .Builder(this, CH_ID)
            .setSmallIcon(android.R.drawable.ic_menu_save)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(recordingsIntent(notifId))
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
    }
}
