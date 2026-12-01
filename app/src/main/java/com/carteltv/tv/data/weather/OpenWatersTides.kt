package com.carteltv.tv.data.weather
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.network.HttpSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

data class TideSeries(
    val levels: List<Double>,
    val events: List<TideEvent>,
    val stationName: String,
    val distanceKm: Double,
)

/**
 * Harmonic tide predictions from the Open Waters (Slackwater) API: keyless, global, two requests per location.
 * The nearest station to the device fix supplies the curve, so Childers resolves to Urangan rather than a
 * generic ocean-model cell. Heights are metres above mean sea level, matching the marine model's datum.
 * Stations further than [MAX_KM] are rejected: the API always answers with *some* station, even inland.
 */
object OpenWatersTides {
    private const val MAX_KM = 50.0
    private const val HOURS = 72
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
            val zone = ZoneOffset.ofTotalSeconds(offsetSec)
            val day = LocalDate.parse(today)
            val localMidnight = day.atStartOfDay().toInstant(zone).toEpochMilli()
            val start = instantFmt.format(OffsetDateTime.of(day, LocalTime.MIDNIGHT, zone))
            val end = instantFmt.format(OffsetDateTime.of(day.plusDays(3), LocalTime.MIDNIGHT, zone))

            // Two endpoints: the station's own curve supplies the levels, its turning points supply the labels.
            val (turns, curve) =
                coroutineScope {
                    val turnsJob = async { fetchExtremes(lat, lon, start, end, localMidnight) }
                    val curveJob = async { fetchTimeline(lat, lon, start, end, localMidnight) }
                    turnsJob.await() to curveJob.await()
                }
            val t = turns ?: return@withContext null
            if (t.distanceKm > MAX_KM) return@withContext null
            val levels = curve ?: hourly(t.events) ?: return@withContext null
            TideSeries(levels, t.events.filter { it.minute in 0..HOURS * 60 }, t.stationName, t.distanceKm)
        }

    private class Extremes(
        val stationName: String,
        val distanceKm: Double,
        val events: List<TideEvent>,
    )

    /** Turning points from the nearest station, with the station and its distance for attribution. */
    private suspend fun fetchExtremes(
        lat: Double,
        lon: Double,
        start: String,
        end: String,
        localMidnight: Long,
    ): Extremes? {
        val url =
            "https://api.openwaters.io/tides/extremes?latitude=$lat&longitude=$lon" +
                "&start=${enc(start)}&end=${enc(end)}&datum=MSL&units=meters"
        val root = getJson(url) ?: return null
        val station = root["station"]?.jsonObject ?: return null
        val km = root["distance"].numOrNull() ?: return null
        val events =
            (root["extremes"] as? JsonArray)
                ?.mapNotNull { p ->
                    val o = p.jsonObject
                    val at = (o["time"] as? JsonPrimitive)?.content?.let(::parseInstant) ?: return@mapNotNull null
                    val level = o["level"].numOrNull() ?: return@mapNotNull null
                    TideEvent(((at - localMidnight) / 60_000L).toInt(), level, (o["high"] as? JsonPrimitive)?.content == "true")
                }?.sortedBy { it.minute } ?: return null
        return Extremes((station["name"] as? JsonPrimitive)?.content ?: "", km, events)
    }

    /**
     * The station's predicted water level every 10 minutes, folded onto the hourly axis the marine model uses
     * (index 0 = local midnight). Empty or too sparse a response is rejected so the caller can interpolate.
     */
    private suspend fun fetchTimeline(
        lat: Double,
        lon: Double,
        start: String,
        end: String,
        localMidnight: Long,
    ): List<Double>? {
        val url =
            "https://api.openwaters.io/tides/timeline?latitude=$lat&longitude=$lon" +
                "&start=${enc(start)}&end=${enc(end)}&datum=MSL&units=meters"
        val points = getJson(url)?.get("timeline") as? JsonArray ?: return null
        val out = DoubleArray(HOURS) { Double.NaN }
        val nearest = DoubleArray(HOURS) { Double.MAX_VALUE }
        points.forEach { p ->
            val o = p.jsonObject
            val at = (o["time"] as? JsonPrimitive)?.content?.let(::parseInstant) ?: return@forEach
            val level = o["level"].numOrNull() ?: return@forEach
            val hour = (at - localMidnight) / 3_600_000.0
            val slot = hour.roundToInt()
            if (slot in out.indices && abs(hour - slot) < nearest[slot]) {
                nearest[slot] = abs(hour - slot)
                out[slot] = level
            }
        }
        if (out.count { !it.isNaN() } < HOURS / 3) return null
        var held = out.first { !it.isNaN() }
        for (i in out.indices) {
            held = if (out[i].isNaN()) held else out[i]
            out[i] = held
        }
        return out.toList()
    }

    private suspend fun getJson(url: String): JsonObject? =
        suspendRunCatching {
            HttpSupport.json
                .parseToJsonElement(HttpSupport.get(url, headers = mapOf("User-Agent" to UA), readMs = 20_000))
                .jsonObject
        }.getOrNull()

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8")

    private fun parseInstant(v: String): Long? = suspendRunCatching { Instant.parse(v).toEpochMilli() }.getOrNull()

    private fun JsonElement?.numOrNull(): Double? = (this as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull()

    /** Fallback curve through the turning points: tides follow a half-cosine between a high and the next low. */
    internal fun hourly(
        events: List<TideEvent>,
        hours: Int = HOURS,
    ): List<Double>? {
        if (events.size < 4) return null
        val out = ArrayList<Double>(hours)
        for (h in 0 until hours) {
            val m = h * 60
            // Before the first turning point (an early-morning start) the first segment is mirrored backwards: the
            // half-cosine is symmetric, so a negative fraction still gives the tide's shape up to that extreme.
            val i = events.indexOfLast { it.minute <= m }.coerceAtLeast(0)
            val a = events[i]
            val b = events.drop(i + 1).firstOrNull { it.minute > a.minute } ?: return null
            val f = (m - a.minute).toDouble() / (b.minute - a.minute)
            out += a.levelM + (b.levelM - a.levelM) * (1 - cos(PI * f)) / 2
        }
        return out
    }
}
