package com.carteltv.tv.data.weather
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.network.HttpSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.cos

data class TideSeries(
    val levels: List<Double>,
    val events: List<TideEvent>,
    val stationName: String,
    val distanceKm: Double,
)

/**
 * Harmonic tide predictions from the Open Waters (Slackwater) API: keyless, global, one request per location.
 * The nearest station to the device fix supplies the curve, so Childers resolves to Urangan rather than a
 * generic ocean-model cell. Heights are metres above mean sea level, matching the marine model's datum.
 * Stations further than [MAX_KM] are rejected: the API always answers with *some* station, even inland.
 */
object OpenWatersTides {
    private const val MAX_KM = 50.0
    private const val UA = "CartelTV/1.0 (https://carteltv.tv)"
    private val instantFmt = DateTimeFormatter.ISO_OFFSET_DATE_TIME

    /** [today] is the location's local date (yyyy-MM-dd); [offsetSec] its UTC offset that day. */
    suspend fun forLocation(
        lat: Double,
        lon: Double,
        today: String,
        offsetSec: Int,
    ): TideSeries? =
        withContext(Dispatchers.IO) {
            val localMidnight =
                LocalDate
                    .parse(today)
                    .atStartOfDay()
                    .toInstant(ZoneOffset.ofTotalSeconds(offsetSec))
                    .toEpochMilli()
            val start =
                instantFmt.format(
                    OffsetDateTime.of(LocalDate.parse(today), LocalTime.MIDNIGHT, ZoneOffset.ofTotalSeconds(offsetSec)),
                )
            val end =
                instantFmt.format(
                    OffsetDateTime.of(LocalDate.parse(today).plusDays(3), LocalTime.MIDNIGHT, ZoneOffset.ofTotalSeconds(offsetSec)),
                )
            val url =
                "https://api.openwaters.io/tides/extremes?latitude=$lat&longitude=$lon" +
                    "&start=${enc(start)}&end=${enc(end)}&datum=MSL&units=meters"
            val root =
                suspendRunCatching {
                    HttpSupport.json
                        .parseToJsonElement(
                            HttpSupport.get(url, headers = mapOf("User-Agent" to UA), readMs = 20_000),
                        ).jsonObject
                }.getOrNull() ?: return@withContext null
            val station = root["station"]?.jsonObject ?: return@withContext null
            val km = root["distance"].numOrNull() ?: return@withContext null
            if (km > MAX_KM) return@withContext null

            val events =
                (root["extremes"] as? JsonArray)
                    ?.mapNotNull { p ->
                        val o = p.jsonObject
                        val at = (o["time"] as? JsonPrimitive)?.content?.let(::parseInstant) ?: return@mapNotNull null
                        val level = o["level"].numOrNull() ?: return@mapNotNull null
                        val minute = ((at - localMidnight) / 60_000L).toInt()
                        TideEvent(minute, level, (o["high"] as? JsonPrimitive)?.content == "true")
                    }?.sortedBy { it.minute } ?: return@withContext null

            val levels = hourly(events) ?: return@withContext null
            TideSeries(levels, events.filter { it.minute in 0..72 * 60 }, (station["name"] as? JsonPrimitive)?.content ?: "", km)
        }

    private fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")

    private fun parseInstant(v: String): Long? = runCatching { Instant.parse(v).toEpochMilli() }.getOrNull()

    private fun JsonElement?.numOrNull(): Double? = (this as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull()

    /** Hourly curve through the turning points: tides follow a half-cosine between a high and the next low. */
    internal fun hourly(
        events: List<TideEvent>,
        hours: Int = 72,
    ): List<Double>? {
        if (events.size < 4) return null
        val out = ArrayList<Double>(hours)
        for (h in 0 until hours) {
            val m = h * 60
            val i = events.indexOfLast { it.minute <= m }
            val a = events.getOrNull(i) ?: return null
            val b = events.getOrNull(i + 1) ?: return null
            val f = (m - a.minute).toDouble() / (b.minute - a.minute)
            out += a.levelM + (b.levelM - a.levelM) * (1 - cos(PI * f)) / 2
        }
        return out
    }
}
