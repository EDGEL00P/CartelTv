package com.carteltv.tv.data.weather
import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.arr
import com.carteltv.tv.data.network.num
import com.carteltv.tv.data.network.str
import com.carteltv.tv.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** A named spot on the map. Persisted by [com.carteltv.tv.data.preferences.WeatherPreferences.weatherPlaces] and mirrored into the legacy city/lat/lon prefs. */
data class Place(
    val name: String,
    val region: String,
    val country: String,
    val lat: Double,
    val lon: Double,
    /** ISO 3166 alpha-2 code when the lookup gave one ("AU"); blank for typed-in and saved places. */
    val countryCode: String = "",
) {
    val label: String get() =
        listOf(name, region.takeIf { it.isNotBlank() && it != name }, country.takeIf { it.isNotBlank() })
            .filterNotNull()
            .joinToString(", ")
    val shortLabel: String get() = if (region.isNotBlank() && region != name) "$name, $region" else name

    fun sameSpot(o: Place) = abs(lat - o.lat) < 0.02 && abs(lon - o.lon) < 0.02

    fun encode(): String = listOf(name, region, country).joinToString("|") { it.replace('|', ' ').replace('\n', ' ') } + "|$lat|$lon"

    companion object {
        fun decode(line: String): Place? {
            val p = line.split("|")
            if (p.size < 5) return null
            val lat = p[3].toDoubleOrNull() ?: return null
            val lon = p[4].toDoubleOrNull() ?: return null
            return Place(p[0], p[1], p[2], lat, lon)
        }

        fun current() = Place(AppPreferences.weather.cityName, "", "", AppPreferences.weather.weatherLat, AppPreferences.weather.weatherLon)
    }
}

enum class Sky(
    @StringRes val labelRes: Int,
) {
    CLEAR(R.string.weather_sky_clear),
    PARTLY(R.string.weather_sky_partly),
    CLOUDY(R.string.weather_sky_overcast),
    FOG(R.string.weather_sky_fog),
    DRIZZLE(R.string.weather_sky_drizzle),
    RAIN(R.string.weather_sky_rain),
    SNOW(R.string.weather_sky_snow),
    STORM(R.string.weather_sky_storm),
    ;

    val wet: Boolean get() = this == DRIZZLE || this == RAIN || this == STORM || this == SNOW

    companion object {
        fun of(code: Int): Sky =
            when (code) {
                0, 1 -> CLEAR
                2 -> PARTLY
                45, 48 -> FOG
                in 51..57 -> DRIZZLE
                in 61..67, in 80..82 -> RAIN
                in 71..77, 85, 86 -> SNOW
                in 95..99 -> STORM
                else -> CLOUDY
            }

        @StringRes
        fun describeRes(code: Int): Int =
            when (code) {
                0 -> R.string.weather_sky_clear_sky
                1 -> R.string.weather_sky_mainly_clear
                2 -> R.string.weather_sky_partly
                3 -> R.string.weather_sky_overcast
                45 -> R.string.weather_sky_fog
                48 -> R.string.weather_sky_depositing_rime_fog
                51 -> R.string.weather_sky_light_drizzle
                53 -> R.string.weather_sky_moderate_drizzle
                55 -> R.string.weather_sky_dense_drizzle
                56, 57 -> R.string.weather_sky_freezing_drizzle
                61 -> R.string.weather_sky_slight_rain
                63 -> R.string.weather_sky_moderate_rain
                65 -> R.string.weather_sky_heavy_rain
                66, 67 -> R.string.weather_sky_freezing_rain
                71 -> R.string.weather_sky_slight_snowfall
                73 -> R.string.weather_sky_moderate_snowfall
                75 -> R.string.weather_sky_heavy_snowfall
                77 -> R.string.weather_sky_snow_grains
                80 -> R.string.weather_sky_slight_rain_showers
                81 -> R.string.weather_sky_moderate_rain_showers
                82 -> R.string.weather_sky_violent_rain_showers
                85 -> R.string.weather_sky_slight_snow_showers
                86 -> R.string.weather_sky_heavy_snow_showers
                95 -> R.string.weather_sky_storm
                96 -> R.string.weather_sky_thunderstorm_slight_hail
                97 -> R.string.weather_sky_heavy_thunderstorm
                99 -> R.string.weather_sky_thunderstorm_heavy_hail
                else -> R.string.weather_sky_unknown
            }

        /**
         * A cloud-cover percentage in words, by the nearest okta and the bands a station report uses (FEW, SCT,
         * BKN, OVC). The cover can be measured while the weather code stays the model's, so it is described on its own.
         */
        @StringRes
        fun coverRes(cloudPct: Int): Int =
            when ((cloudPct * 8 + 50) / 100) {
                0 -> R.string.weather_sky_clear_sky
                1, 2 -> R.string.weather_sky_mainly_clear
                3, 4 -> R.string.weather_sky_partly
                5, 6, 7 -> R.string.weather_sky_mostly_cloudy
                else -> R.string.weather_sky_overcast
            }
    }
}

/** Metric values straight from the API. Conversion happens at display time via [WeatherUnits]. */
data class WeatherNow(
    val time: String,
    val tempC: Double,
    val feelsC: Double,
    val humidity: Int,
    val dewC: Double,
    val pressureHpa: Double,
    val windKmh: Double,
    val gustKmh: Double,
    val windDir: Int,
    val cloud: Int,
    val precipMm: Double,
    val visibilityM: Double,
    val uv: Double,
    val code: Int,
    val isDay: Boolean,
) {
    val sky: Sky get() = Sky.of(code)
}

data class WeatherHour(
    val time: String,
    val tempC: Double,
    val popPct: Int,
    val code: Int,
    val isDay: Boolean,
    val capeJ: Double,
    val liftedIndex: Double,
    val cinJ: Double,
    val gustKmh: Double,
    val precipMm: Double,
    val freezingLevelM: Double,
)

enum class Confidence(
    val label: String,
) {
    HIGH("Models agree"),
    MEDIUM("Some spread"),
    LOW("Uncertain"),
}

data class WeatherDay(
    val date: String,
    val code: Int,
    val maxC: Double,
    val minC: Double,
    val sunrise: String,
    val sunset: String,
    val uvMax: Double,
    val popMax: Int,
    val precipMm: Double,
    val windMaxKmh: Double,
    /** Cross-model check: how many models answered, the widest high-temperature gap, and how many call it wet. */
    val modelCount: Int = 1,
    val maxSpreadC: Double = 0.0,
    val wetModels: Int = 0,
) {
    val confidence: Confidence? get() =
        when {
            modelCount < 2 -> null
            maxSpreadC <= 1.5 && (wetModels == 0 || wetModels == modelCount) -> Confidence.HIGH
            maxSpreadC <= 3.0 && (wetModels <= 1 || wetModels >= modelCount - 1) -> Confidence.MEDIUM
            else -> Confidence.LOW
        }
}

data class Forecast(
    val lat: Double,
    val lon: Double,
    val now: WeatherNow,
    val hours: List<WeatherHour>,
    val days: List<WeatherDay>,
    val fetchedAtMs: Long,
    val utcOffsetSec: Int = 0,
    val elevationM: Double = 0.0,
    /** Precipitation (mm) per 15 minutes, starting now. */
    val nowcast: List<Double> = emptyList(),
) {
    /** UTC epoch of local midnight today at the forecast location. */
    fun localMidnightMs(): Long = dateToUtcMs(now.time.take(10)) - utcOffsetSec * 1000L

    companion object {
        fun dateToUtcMs(date: String): Long =
            SimpleDateFormat(
                "yyyy-MM-dd",
                Locale.US,
            ).apply { timeZone = TimeZone.getTimeZone("UTC") }
                .parse(date)
                ?.time
                ?: 0L
    }
}

enum class WindUnit(
    val label: String,
    val perKmh: Double,
) {
    KMH("km/h", 1.0),
    MPH("mph", 0.621371),
    MS("m/s", 0.277778),
    KN("kn", 0.539957),
    ;

    companion object {
        fun of(name: String) = entries.firstOrNull { it.name == name } ?: KMH
    }
}

/** Display conversions, all driven by the current Weather prefs. */
object WeatherUnits {
    /** Read inside composition by every formatter, so flipping a unit pref repaints whatever shows it. */
    private var version by mutableIntStateOf(0)

    fun changed() {
        version++
    }

    private val windUnit get() = version.let { WindUnit.of(AppPreferences.weather.weatherWindUnit) }
    private val imperial get() = version.let { AppPreferences.weather.weatherFahrenheit }

    fun tempValue(c: Double): Int = (if (imperial) c * 9 / 5 + 32 else c).roundToInt()

    fun temp(c: Double): String = "${tempValue(c)}°"

    /** A temperature *difference* (a spread), which converts without the +32 offset. */
    fun tempDelta(c: Double): Double = if (imperial) c * 9 / 5 else c

    /** Hero-size reading: honours the "one decimal" option. */
    fun tempExact(c: Double): String =
        if (version.let { AppPreferences.weather.weatherDecimals }) "%.1f°".format(if (imperial) c * 9 / 5 + 32 else c) else temp(c)

    val tempSymbol: String get() = if (imperial) "°F" else "°C"

    fun wind(kmh: Double): String = "${(kmh * windUnit.perKmh).roundToInt()} ${windUnit.label}"

    fun windValue(kmh: Double): String = (kmh * windUnit.perKmh).roundToInt().toString()

    fun pressure(hpa: Double): String = if (imperial) "%.2f inHg".format(hpa * 0.02953) else "${hpa.roundToInt()} hPa"

    /** Distances follow the wind unit: whoever reads wind in mph reads miles. */
    private val miles get() = windUnit == WindUnit.MPH

    val distanceSymbol: String get() = if (miles) "mi" else "km"

    /** A distance in the viewer's unit, unformatted, for callers that pick their own rounding (the map scale). */
    fun distanceIn(km: Double): Double = if (miles) km * 0.621371 else km

    fun visibility(m: Double): String = distance(m / 1000.0)

    fun distance(km: Double): String = "%.0f %s".format(distanceIn(km), distanceSymbol)

    fun length(m: Double): String = if (imperial) "%.1f ft".format(m * 3.28084) else "%.1f m".format(m)

    fun altitude(m: Double): String = if (imperial) "%,d ft".format((m * 3.28084).roundToInt()) else "%,d m".format(m.roundToInt())

    fun precip(mm: Double): String =
        if (imperial) {
            "%.2f in".format(mm / 25.4)
        } else if (mm <
            10
        ) {
            "%.1f mm".format(mm)
        } else {
            "${mm.roundToInt()} mm"
        }

    private val points = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")

    fun compass(deg: Int): String = points[(((deg % 360) + 360) % 360 / 22.5 + 0.5).toInt() % 16]

    @StringRes
    fun uvLabelRes(uv: Double): Int =
        when {
            uv < 3 -> R.string.weather_uv_low
            uv < 6 -> R.string.weather_uv_moderate
            uv < 8 -> R.string.weather_uv_high
            uv < 11 -> R.string.weather_uv_very_high
            else -> R.string.weather_uv_extreme
        }
}

/** Open-Meteo forecast + geocoding, and keyless IP geolocation. No API keys anywhere. */
object WeatherService {
    private const val TTL_MS = 10 * 60_000L
    private const val IP_TTL_MS = 6 * 3_600_000L
    private val cache = ConcurrentHashMap<String, Forecast>()
    private val fetchLocks = ConcurrentHashMap<String, Mutex>()

    @Volatile private var ipHit: Pair<Long, Place>? = null

    private fun key(
        lat: Double,
        lon: Double,
    ) = "%.2f,%.2f".format(Locale.ROOT, lat, lon)

    /** Fresh-or-cached forecast; falls back to stale data when offline, null when there is nothing at all.
     *
     * Concurrent callers for the same location share one request: they queue here, then find the
     * freshly cached result instead of issuing a duplicate forecast call.
     */
    suspend fun forecast(
        lat: Double,
        lon: Double,
        force: Boolean = false,
    ): Forecast? {
        val k = key(lat, lon)
        val now = System.currentTimeMillis()
        if (!force) cache[k]?.takeIf { now - it.fetchedAtMs < TTL_MS }?.let { return it }
        return fetchLocks.getOrPut(k) { Mutex() }.withLock {
            if (!force) cache[k]?.takeIf { System.currentTimeMillis() - it.fetchedAtMs < TTL_MS }?.let { return@withLock it }
            val fresh =
                withContext(Dispatchers.IO) {
                    suspendRunCatching { fetch(lat, lon) }
                        .onFailure { Log.w("WeatherService", "forecast fetch failed for $k", it) }
                        .getOrNull()
                }
            if (fresh != null) cache[k] = fresh
            fresh ?: cache[k]
        }
    }

    /**
     * The reading every surface shows: [forecast] with the nearest airport observation blended in when the viewer
     * asked for one. Home, the top bar, the screensaver and the Weather page all read this, so one moment never has
     * two temperatures on screen.
     */
    suspend fun resolved(
        lat: Double,
        lon: Double,
        force: Boolean = false,
    ): Forecast? {
        val f = forecast(lat, lon, force) ?: return null
        // A forecast cached for the place the viewer just left must not take the new place's station reading.
        if (abs(f.lat - lat) >= 0.02 || abs(f.lon - lon) >= 0.02) return f
        if (!AppPreferences.weather.weatherUseStation) return f
        val obs = WeatherObservations.nearest(lat, lon, force) ?: return f
        return f.copy(now = WeatherObservations.blend(f.now, obs))
    }

    /**
     * The lightweight stand-in for [resolved] when the full forecast cannot be fetched: the same station rule over
     * the client's current conditions, so Home's fallback states the temperature the top bar states.
     */
    suspend fun resolvedFallback(
        lat: Double,
        lon: Double,
    ): WeatherClient.Conditions? {
        val reading = WeatherClient.cachedCurrent(lat, lon) ?: return null
        if (!AppPreferences.weather.weatherUseStation) return reading
        val obs = WeatherObservations.nearest(lat, lon) ?: return reading
        val (temp, humidity) = WeatherObservations.measured(obs, reading.tempC, reading.humidity) ?: return reading
        return reading.copy(tempC = temp, humidity = humidity)
    }

    fun cached(
        lat: Double,
        lon: Double,
    ): Forecast? = cache[key(lat, lon)]

    private suspend fun fetch(
        lat: Double,
        lon: Double,
    ): Forecast? {
        val url =
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code," +
                "cloud_cover,pressure_msl,wind_speed_10m,wind_direction_10m,wind_gusts_10m,dew_point_2m,visibility,uv_index" +
                "&hourly=temperature_2m,precipitation_probability,weather_code,is_day,cape,lifted_index," +
                "convective_inhibition,wind_gusts_10m,precipitation,freezing_level_height" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max," +
                "precipitation_probability_max,precipitation_sum,wind_speed_10m_max" +
                "&minutely_15=precipitation&forecast_minutely_15=24" +
                "&timezone=auto&forecast_days=8&wind_speed_unit=kmh"
        val (mainTxt, spreads) =
            coroutineScope {
                // The model comparison is a bonus: it must never delay or fail the forecast itself.
                val spreadJob = async { withTimeoutOrNull(6_000) { suspendRunCatching { modelSpread(lat, lon) }.getOrNull() } }
                HttpSupport.get(url, connectMs = 8_000, readMs = 15_000) to spreadJob.await()
            }
        val root = HttpSupport.json.parseToJsonElement(mainTxt).jsonObject
        val c = root["current"]?.jsonObject ?: return null
        val now =
            WeatherNow(
                time = c.str("time").orEmpty(),
                tempC = c.num("temperature_2m") ?: 0.0,
                feelsC = c.num("apparent_temperature") ?: 0.0,
                humidity = (c.num("relative_humidity_2m") ?: 0.0).roundToInt(),
                dewC = c.num("dew_point_2m") ?: 0.0,
                pressureHpa = c.num("pressure_msl") ?: 0.0,
                windKmh = c.num("wind_speed_10m") ?: 0.0,
                gustKmh = c.num("wind_gusts_10m") ?: 0.0,
                windDir = (c.num("wind_direction_10m") ?: 0.0).roundToInt(),
                cloud = (c.num("cloud_cover") ?: 0.0).roundToInt(),
                precipMm = c.num("precipitation") ?: 0.0,
                visibilityM = c.num("visibility") ?: 0.0,
                uv = c.num("uv_index") ?: 0.0,
                code = (c.num("weather_code") ?: 0.0).roundToInt(),
                isDay = c.num("is_day") ?: 0.0 > 0.5,
            )

        val h = root["hourly"]?.jsonObject ?: return null
        val hTimes = h.arr("time")
        val start = hTimes.indexOfFirst { it.jsonPrimitive.content >= now.time.take(13) + ":00" }.coerceAtLeast(0)
        val hours =
            (start until minOf(hTimes.size, start + 36)).map { i ->
                WeatherHour(
                    time = hTimes[i].jsonPrimitive.content,
                    tempC = h.arr("temperature_2m").dbl(i),
                    popPct = h.arr("precipitation_probability").dbl(i).roundToInt(),
                    code = h.arr("weather_code").dbl(i).roundToInt(),
                    isDay = h.arr("is_day").dbl(i) > 0.5,
                    capeJ = h.arr("cape").dbl(i),
                    liftedIndex = h.arr("lifted_index").dbl(i),
                    cinJ = h.arr("convective_inhibition").dbl(i),
                    gustKmh = h.arr("wind_gusts_10m").dbl(i),
                    precipMm = h.arr("precipitation").dbl(i),
                    freezingLevelM = h.arr("freezing_level_height").dbl(i),
                )
            }

        val d = root["daily"]?.jsonObject ?: return null
        val days =
            d.arr("time").indices.map { i ->
                WeatherDay(
                    date = d.arr("time")[i].jsonPrimitive.content,
                    code = d.arr("weather_code").dbl(i).roundToInt(),
                    maxC = d.arr("temperature_2m_max").dbl(i),
                    minC = d.arr("temperature_2m_min").dbl(i),
                    sunrise = d.arr("sunrise")[i].jsonPrimitive.content,
                    sunset = d.arr("sunset")[i].jsonPrimitive.content,
                    uvMax = d.arr("uv_index_max").dbl(i),
                    popMax = d.arr("precipitation_probability_max").dbl(i).roundToInt(),
                    precipMm = d.arr("precipitation_sum").dbl(i),
                    windMaxKmh = d.arr("wind_speed_10m_max").dbl(i),
                ).let { day ->
                    spreads?.getOrNull(i)?.let { day.copy(modelCount = it.models, maxSpreadC = it.spreadC, wetModels = it.wet) } ?: day
                }
            }
        val nowcast = ((root["minutely_15"] as? JsonObject)?.get("precipitation") as? JsonArray)?.map { it.asDouble() }.orEmpty()
        return Forecast(
            lat,
            lon,
            now,
            hours,
            days,
            System.currentTimeMillis(),
            (root.num("utc_offset_seconds") ?: 0.0).toInt(),
            elevationM = root.num("elevation") ?: 0.0,
            nowcast = nowcast,
        )
    }

    private data class DaySpread(
        val models: Int,
        val spreadC: Double,
        val wet: Int,
    )

    /**
     * Asks five independent models (Open-Meteo's best match, ECMWF IFS, ECMWF's AIFS machine-learning model, GFS and
     * ICON) for the same eight days and measures how far apart their highs are and whether they agree on rain.
     */
    private suspend fun modelSpread(
        lat: Double,
        lon: Double,
    ): List<DaySpread> {
        val url =
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&daily=temperature_2m_max,precipitation_sum&timezone=auto&forecast_days=8" +
                "&models=best_match,ecmwf_ifs025,ecmwf_aifs025,gfs_seamless,icon_seamless"
        val d =
            HttpSupport.json
                .parseToJsonElement(HttpSupport.get(url))
                .jsonObject["daily"]
                ?.jsonObject ?: return emptyList()
        val tempKeys = d.keys.filter { it.startsWith("temperature_2m_max") }
        val rainKeys = d.keys.filter { it.startsWith("precipitation_sum") }
        return d.arr("time").indices.map { i ->
            val t = tempKeys.mapNotNull { d.arr(it).realOrNull(i) }
            val r = rainKeys.mapNotNull { d.arr(it).realOrNull(i) }
            DaySpread(models = t.size, spreadC = (t.maxOrNull() ?: 0.0) - (t.minOrNull() ?: 0.0), wet = r.count { it >= 1.0 })
        }
    }

    /** City search, best match first. */
    suspend fun search(query: String): List<Place> =
        withContext(Dispatchers.IO) {
            val q = query.trim()
            if (q.length < 2) return@withContext emptyList()
            val url =
                "https://geocoding-api.open-meteo.com/v1/search?count=8&language=en&format=json&name=" +
                    URLEncoder.encode(q, "UTF-8")
            suspendRunCatching {
                val results =
                    HttpSupport.json.parseToJsonElement(HttpSupport.get(url)).jsonObject["results"] as? JsonArray
                        ?: return@suspendRunCatching emptyList()
                results.map { it.jsonObject }.map { r ->
                    Place(
                        name = r.str("name").orEmpty(),
                        region = r.str("admin1").orEmpty(),
                        country = r.str("country").orEmpty(),
                        lat = r.num("latitude") ?: 0.0,
                        lon = r.num("longitude") ?: 0.0,
                    )
                }
            }.getOrDefault(emptyList())
        }

    /**
     * Where the device is: its own Wi-Fi/GPS fix when the OS gives one (steady, tens of metres), otherwise the IP
     * location. IP lookups wander between neighbouring towns, so they are only the fallback.
     */
    suspend fun locateAuto(
        ctx: Context,
        force: Boolean = false,
    ): Place? {
        val fix = suspendRunCatching { DeviceLocation.fix(ctx) }.getOrNull()
        if (fix != null) {
            return suspendRunCatching { reverseGeocode(fix.lat, fix.lon) }.getOrNull()
                ?: Place("", "", "", fix.lat, fix.lon)
        }
        return locateByIp(force)
    }

    /** Approximate location from the public IP. TVs have no GPS; this is city-level and cached for hours. */
    suspend fun locateByIp(force: Boolean = false): Place? =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            ipHit?.takeIf { !force && now - it.first < IP_TTL_MS }?.let { return@withContext it.second }
            val primary =
                suspendRunCatching {
                    val o =
                        HttpSupport.json
                            .parseToJsonElement(
                                HttpSupport.get("https://ipwho.is/", connectMs = 6_000, readMs = 8_000),
                            ).jsonObject
                    if (o["success"]?.jsonPrimitive?.booleanOrNull == false) return@suspendRunCatching null
                    Place(
                        o.str("city").orEmpty(),
                        o.str("region").orEmpty(),
                        o.str("country").orEmpty(),
                        o.num("latitude") ?: 0.0,
                        o.num("longitude") ?: 0.0,
                        o.str("country_code").orEmpty(),
                    )
                }.getOrNull()
            val fallback =
                if (primary == null) {
                    suspendRunCatching {
                        val o =
                            HttpSupport.json
                                .parseToJsonElement(
                                    HttpSupport.get("https://get.geojs.io/v1/ip/geo.json", connectMs = 6_000, readMs = 8_000),
                                ).jsonObject
                        Place(
                            o.str("city").orEmpty(),
                            o.str("region").orEmpty(),
                            o.str("country").orEmpty(),
                            o.num("latitude") ?: 0.0,
                            o.num("longitude") ?: 0.0,
                            o.str("country_code").orEmpty(),
                        )
                    }.getOrNull()
                } else {
                    null
                }
            val place = (primary ?: fallback)?.takeIf { it.name.isNotBlank() }
            if (place != null) ipHit = now to place
            place ?: ipHit?.second
        }

    /** Make [p] the active place for the whole app (Weather screen and widgets). */
    fun activate(p: Place) {
        AppPreferences.weather.weatherLat = p.lat
        AppPreferences.weather.weatherLon = p.lon
        AppPreferences.weather.cityName = p.shortLabel
    }
}

private fun JsonArray.dbl(i: Int): Double = getOrNull(i).asDouble()

/** Null for a missing or JSON-null sample, so a model that has no value never reads as "0". */
private fun JsonArray.realOrNull(i: Int): Double? = (getOrNull(i) as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull()

private fun JsonElement?.asDouble(): Double = (this as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
