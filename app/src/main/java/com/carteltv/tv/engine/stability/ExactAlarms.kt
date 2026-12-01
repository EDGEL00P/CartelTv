package com.carteltv.tv.engine.stability

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * The exact-alarm grant. Since Android 14 it is denied to new installs, and an inexact alarm is
 * delivered at least ten minutes late, so a recording or start alert armed without it misses its start.
 */
object ExactAlarms {
    /** False on Android 12+ until the viewer allows "Alarms & reminders" for the app. */
    fun allowed(ctx: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager(ctx).canScheduleExactAlarms()

    /** Fires at [atMs]; inexact, so late, while [allowed] is false. */
    fun set(
        ctx: Context,
        atMs: Long,
        pi: PendingIntent,
    ) {
        val am = alarmManager(ctx)
        val exact =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                (
                    am.canScheduleExactAlarms() &&
                        try {
                            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
                            true
                        } catch (_: SecurityException) {
                            // The grant can be revoked between the check and the call.
                            false
                        }
                )
        if (!exact) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
    }

    /** Opens the system page where the viewer allows exact alarms; false when this Android has no such page. */
    fun request(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                true
            }.getOrDefault(false)

    /** True for the broadcast Android sends when the grant is given or taken away. */
    fun isGrantChanged(intent: Intent): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            intent.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED

    private fun alarmManager(ctx: Context) = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
}
