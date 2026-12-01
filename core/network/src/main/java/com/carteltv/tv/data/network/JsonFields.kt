package com.carteltv.tv.data.network

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Lenient field readers for third-party JSON: a field that is missing, JSON null or of another type reads as
// absent, so a parser never throws on a feed that changed shape.

/** The object at [key], or null. */
fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject

/** The array at [key]; empty when there is none. */
fun JsonObject?.arr(key: String): JsonArray = this?.get(key) as? JsonArray ?: EMPTY_ARRAY

/** The text at [key] without surrounding whitespace; null when there is none or it is blank. */
fun JsonObject?.str(key: String): String? =
    (this?.get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

/** The number at [key], or null when there is none or it does not parse. */
fun JsonObject?.num(key: String): Double? = (this?.get(key) as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()

private val EMPTY_ARRAY = JsonArray(emptyList())
