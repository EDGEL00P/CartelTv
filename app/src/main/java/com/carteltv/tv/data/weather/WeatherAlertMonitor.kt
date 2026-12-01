package com.carteltv.tv.data.weather

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Xml
import androidx.core.app.NotificationCompat
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.weather.DeviceLocation
import com.carteltv.tv.nav.AppLauncher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser

/**
 * Severe-weather alerts for the device's own place. The US National Weather Service feed covers the
 * US; Australia uses the Bureau of Meteorology's per-state warning XML, with the state read from the
 * fix's coordinates. A new severe or extreme warning posts a system notification, so it reaches the
 * Home notice banner through the listener and survives the app closing. Each alert is said once,
 * remembered across restarts by id.
 */
object WeatherAlertMonitor {
    private const val CHANNEL = "carteltv_weather_alerts"
    private const val POLL_MS = 10 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    @Volatile private var fallbackLat = 0.0

    @Volatile private var fallbackLon = 0.0

    /** Watches the device's own fix, falling back to [fallbackLat]/[fallbackLon] while the OS gives none. */
    fun watch(
        ctx: Context,
        fallbackLat: Double,
        fallbackLon: Double,
    ) {
        if (!AppPreferences.general.weatherAlerts) return
        this.fallbackLat = fallbackLat
        this.fallbackLon = fallbackLon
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
                NotificationChannel(CHANNEL, ctx.getString(R.string.weather_alerts_channel), NotificationManager.IMPORTANCE_HIGH),
            )
        }
    }

    private suspend fun poll(ctx: Context) {
        val fix = suspendRunCatching { DeviceLocation.fix(ctx) }.getOrNull()
        val alerts = suspendRunCatching { fetch(fix?.lat ?: fallbackLat, fix?.lon ?: fallbackLon) }.getOrNull() ?: return
        val seen = AppPreferences.weather.alertedWeatherIds
        val fresh = alerts.filter { it.id !in seen }.distinctBy { it.id }
        if (fresh.isEmpty()) return
        // Remember everything seen this cycle, not only what was posted, so older alerts never resurface.
        AppPreferences.weather.alertedWeatherIds = (seen + alerts.map { it.id }).toList().takeLast(30).toSet()
        fresh.forEach { post(ctx, it) }
    }

    private suspend fun fetch(
        lat: Double,
        lon: Double,
    ): List<Alert> {
        OfficialAlerts.fetch(lat, lon)?.let { list ->
            return list
                .filter { it.severity in setOf("Severe", "Extreme") }
                .map { Alert(it.event + "|" + it.headline.hashCode(), it.event, it.headline) }
        }
        BomAlerts.fetch(lat, lon)?.let { return it }
        return emptyList()
    }

    data class Alert(
        val id: String,
        val event: String,
        val headline: String,
    )

    /** The Bureau of Meteorology's state warning feeds; the state is approximated from the coordinates. */
    private object BomAlerts {
        private const val BASE = "https://www.bom.gov.au/fwo/IDZ00060.warnings_"

        private fun state(
            lat: Double,
            lon: Double,
        ): String? =
            when {
                lat in -44.0..-40.5 && lon in 144.5..148.5 -> "tas"
                lat in -39.2..-34.0 && lon in 141.0..150.2 -> "vic"
                lat in -37.5..-28.0 && lon in 141.0..153.9 -> "nsw"
                lat in -29.0..-10.0 && lon in 138.0..153.6 -> "qld"
                lat in -38.1..-26.0 && lon in 129.0..141.5 -> "sa"
                lat in -35.2..-13.7 && lon in 113.0..129.1 -> "wa"
                lat in -26.0..-10.7 && lon in 129.0..138.0 -> "nt"
                else -> null
            }

        suspend fun fetch(
            lat: Double,
            lon: Double,
        ): List<Alert>? {
            val st = state(lat, lon) ?: return null
            return withContext(Dispatchers.IO) {
                val txt = HttpSupport.get("$BASE$st.xml", mapOf("User-Agent" to com.carteltv.tv.data.network.OkHttpTransport.USER_AGENT))
                val parser = Xml.newPullParser()
                parser.setInput(txt.reader())
                val out = ArrayList<Alert>()
                var inItem = false
                var tag = ""
                var title = ""
                while (parser.next() != XmlPullParser.END_DOCUMENT) {
                    when (parser.eventType) {
                        XmlPullParser.START_TAG -> {
                            tag = parser.name
                            if (parser.name == "warning" || parser.name == "item") {
                                inItem = true
                                title = ""
                            }
                        }

                        XmlPullParser.TEXT -> {
                            if (inItem && (tag == "title" || tag == "headline")) title += parser.text
                        }

                        XmlPullParser.END_TAG -> {
                            if (parser.name == "warning" || parser.name == "item") {
                                inItem = false
                                val t = title.trim()
                                if (t.contains("Warning", ignoreCase = true) || t.contains("Cyclone", ignoreCase = true)) {
                                    out.add(Alert(t.hashCode().toString(), st.uppercase(), t))
                                }
                            }
                        }
                    }
                }
                out
            }
        }
    }

    private fun post(
        ctx: Context,
        a: Alert,
    ) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val tap =
            PendingIntent.getActivity(
                ctx,
                0,
                AppLauncher.mainIntent(ctx, "weather"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        nm.notify(
            a.id.hashCode(),
            NotificationCompat
                .Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle(ctx.getString(R.string.weather_alerts_title, a.event))
                .setContentText(a.headline)
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build(),
        )
    }
}
