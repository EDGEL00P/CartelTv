package com.carteltv.tv.alert

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.ScoreboardRepository
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.nav.AppLauncher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Big-game heads-up: games ESPN's editors flag in their notes ("Grand Final", "Game 7", a playoff or
 * championship tag) are announced ~45 minutes before they start, even when nobody follows them. The
 * notification is silent (IMPORTANCE_LOW, no sound, no vibration), so it lights the Home notice banner
 * without waking the room. Each game is said once, remembered across restarts.
 */
object BigGameMonitor {
    private const val CHANNEL = "carteltv_big_games"
    private const val POLL_MS = 15 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun start(ctx: Context) {
        if (!AppPreferences.general.gameAlerts) return
        if (job?.isActive == true) return
        job =
            scope.launch {
                channel(ctx)
                while (isActive) {
                    poll(ctx)
                    delay(POLL_MS)
                }
            }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private fun channel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, ctx.getString(R.string.big_games_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private suspend fun poll(ctx: Context) {
        if (!AppPreferences.general.gameAlerts) return
        val now = System.currentTimeMillis()
        val seen = AppPreferences.weather.announcedBigGames.toMutableSet()
        for ((_, path) in LeagueCatalog.enabled(AppPreferences.player.activeLeagues)) {
            val board = suspendRunCatching { ScoreboardRepository.boardOrNull(path, maxAgeMs = POLL_MS) }.getOrNull() ?: continue
            for (g in board) {
                val tag = g.notes.firstOrNull { isBigGame(it) } ?: continue
                if (g.state != "pre" || g.startMs <= 0) continue
                val lead = g.startMs - now
                if (lead > 60 * 60_000L || lead < 0) continue
                val key = "${g.eventId ?: g.name}|$tag"
                if (!seen.add(key)) continue
                AppPreferences.weather.announcedBigGames = seen.toList().takeLast(40).toSet()
                post(ctx, g, tag)
            }
        }
    }

    private fun isBigGame(note: String): Boolean =
        note.contains("final", ignoreCase = true) ||
            note.contains("playoff", ignoreCase = true) ||
            note.contains("championship", ignoreCase = true) ||
            note.contains("semifinal", ignoreCase = true) ||
            note.contains("cup", ignoreCase = true) ||
            note.contains("derby", ignoreCase = true) ||
            note.contains("series", ignoreCase = true)

    private fun post(
        ctx: Context,
        g: EspnScoreboardClient.Score,
        tag: String,
    ) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val tap =
            PendingIntent.getActivity(
                ctx,
                0,
                AppLauncher.mainIntent(ctx, "scores"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val mins = ((g.startMs - System.currentTimeMillis()) / 60_000L).coerceIn(1, 60)
        nm.notify(
            (g.eventId ?: g.name).hashCode(),
            NotificationCompat
                .Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_recent_history)
                .setContentTitle(ctx.getString(R.string.big_games_title))
                .setContentText("${g.name} · $tag · starts in $mins min")
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build(),
        )
    }
}
