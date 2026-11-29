package com.carteltv.tv.data.weather
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.network.HttpSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Reverse geocode for device/coordinate fixes (BigDataCloud client endpoint, keyless). */
internal suspend fun reverseGeocode(
    lat: Double,
    lon: Double,
): Place =
    withContext(Dispatchers.IO) {
        val fallback = Place("%.4f, %.4f".format(lat, lon), "", "", lat, lon)
        suspendRunCatching {
            val o =
                HttpSupport.json
                    .parseToJsonElement(
                        HttpSupport.get(
                            "https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=$lat&longitude=$lon&localityLanguage=en",
                            connectMs = 6_000,
                            readMs = 8_000,
                        ),
                    ).jsonObject

            fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
            val name = s("locality").ifBlank { s("city") }
            if (name.isBlank()) fallback else Place(name, s("principalSubdivision"), s("countryName"), lat, lon, s("countryCode"))
        }.getOrDefault(fallback)
    }
