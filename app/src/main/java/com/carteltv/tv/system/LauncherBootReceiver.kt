package com.carteltv.tv.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.carteltv.tv.AppScope
import com.carteltv.tv.MainActivity
import com.carteltv.tv.alert.EpisodeAlertScheduler
import com.carteltv.tv.alert.KickoffAlertScheduler
import com.carteltv.tv.alert.LiveScoreMonitor
import com.carteltv.tv.data.network.PrivateDnsController
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.remap.HomeOverride
import com.carteltv.tv.recording.RecordingScheduler
import kotlinx.coroutines.launch

/**
 * Single boot coordinator: re-arms scheduled DVR jobs, episode alerts, and live
 * game tracking on BOOT_COMPLETED, and relaunches CartelTV when [com.carteltv.tv.data.preferences.GeneralPreferences.startOnBoot] is enabled.
 *
 * A moved clock or zone re-arms the same schedules: an alarm is an absolute instant, so after a DST shift or a manual
 * time/zone change every recording and alert stays on the old wall-clock time until something puts it back.
 */
class LauncherBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val boot = action == Intent.ACTION_BOOT_COMPLETED || action == ACTION_QUICKBOOT_POWERON
        val clockMoved = action == Intent.ACTION_TIME_CHANGED || action == Intent.ACTION_TIMEZONE_CHANGED
        if (!boot && !clockMoved) return
        val appCtx = context.applicationContext
        AppPreferences.init(appCtx)

        // Re-arming does disk and alarm work; keep it off the main thread without letting the process die mid-way.
        val pending = goAsync()
        AppScope.io.launch {
            try {
                if (boot) runCatching { PrivateDnsController(appCtx).reconcilePause() }
                // The schedules are wall-clock instants, so a clock or zone change re-arms them exactly as boot does.
                runCatching { RecordingScheduler.rearmAll(appCtx) }
                runCatching { EpisodeAlertScheduler.armDaily(appCtx) }
                runCatching { KickoffAlertScheduler.rearmAll(appCtx) }
                if (boot) runCatching { LiveScoreMonitor.rearmOnBoot(appCtx) }
                if (boot && AppPreferences.general.startOnBoot) launchHome(appCtx)
            } finally {
                pending.finish()
            }
        }
    }

    private fun launchHome(ctx: Context) {
        runCatching {
            val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                ?: Intent(ctx, MainActivity::class.java).apply {
                    setAction(Intent.ACTION_MAIN)
                    addCategory(Intent.CATEGORY_HOME)
                }
            launch.addFlags(HomeOverride.BOOT_LAUNCH_FLAGS)
            ctx.startActivity(launch)
        }.onFailure { e ->
            Log.e(TAG, "Failed to launch CartelTV on boot: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "LauncherBootReceiver"

        /** Fire TV and some boxes announce their quick boot with this instead of BOOT_COMPLETED. */
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
    }
}
