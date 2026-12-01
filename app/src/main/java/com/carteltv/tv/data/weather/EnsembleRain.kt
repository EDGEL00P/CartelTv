package com.carteltv.tv.data.weather

import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.arr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Ensemble rain probability from Open-Meteo's ensemble feed: ECMWF IFS runs 50 perturbed members, so the fraction of
 * members that put at least [WET_MM] in an hour is a calibrated chance of rain the single deterministic run cannot
 * give. Keyless, same provider and terms as the forecast, about 16 KB per place.
 */
data class EnsembleRain(
    /** Local ISO hour ("2026-12-01T15:00") to the fraction of members with rain in that hour, 0..1. */
    val probability: Map<String, Double>,
    val members: Int,
    val fetchedAtMs: Long,
) {
    /** The members' chance for the hour this reading belongs to, or null when the hour is outside the run. */
    fun at(iso: String): Double? = probability[iso.take(13) + ":00"]
}

object EnsembleRainService {
    private const val TTL_MS = 30 * 60_000L
    private const val WET_MM = 0.1
    private const val MIN_MEMBERS = 10
    private val cache = ConcurrentHashMap<String, EnsembleRain>()

    suspend fun forPlace(
        lat: Double,
        lon: Double,
        force: Boolean = false,
    ): EnsembleRain? {
        val k = "%.2f,%.2f".format(Locale.ROOT, lat, lon)
        val now = System.currentTimeMillis()
        if (!force) cache[k]?.takeIf { now - it.fetchedAtMs < TTL_MS }?.let { return it }
        val fresh = withContext(Dispatchers.IO) { suspendRunCatching { fetch(lat, lon) }.getOrNull() }
        if (fresh != null) cache[k] = fresh
        return fresh ?: cache[k]
    }

    /** Same shape as the forecast for the same place, so hours join on their ISO string without conversion. */
    internal fun parse(body: String): EnsembleRain? {
        val hourly =
            HttpSupport.json
                .parseToJsonElement(body)
                .jsonObject["hourly"]
                ?.jsonObject ?: return null
        val times = hourly.arr("time")
        val members = hourly.arrs("precipitation_member")
        if (members.size < MIN_MEMBERS) return null
        val probability = HashMap<String, Double>(times.size)
        times.forEachIndexed { i, t ->
            val iso = t.jsonPrimitive.content
            var wet = 0
            var answered = 0
            for (m in members) {
                val mm = (m.getOrNull(i) as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull() ?: continue
                answered++
                if (mm >= WET_MM) wet++
            }
            if (answered >= MIN_MEMBERS) probability[iso.take(13) + ":00"] = wet.toDouble() / answered
        }
        return EnsembleRain(probability, members.size, System.currentTimeMillis())
    }

    private suspend fun fetch(
        lat: Double,
        lon: Double,
    ): EnsembleRain? {
        val url =
            "https://ensemble-api.open-meteo.com/v1/ensemble?latitude=$lat&longitude=$lon" +
                "&hourly=precipitation&models=ecmwf_ifs025&forecast_days=2&timezone=auto"
        return parse(HttpSupport.get(url, connectMs = 8_000, readMs = 15_000))
    }
}

/** Every array under [prefix] (member01, member02, …), in key order. */
private fun JsonObject.arrs(prefix: String) = keys.filter { it.startsWith(prefix) }.sorted().map { arr(it) }
