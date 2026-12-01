package com.carteltv.tv.data.youtube

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

// Lenient readers for InnerTube's JSON: every renderer field is optional, so a missing or mistyped one reads as null.

internal fun JsonElement.obj(): JsonObject? = this as? JsonObject

internal fun JsonElement.obj(k: String): JsonObject? = (this as? JsonObject)?.get(k) as? JsonObject

internal fun JsonElement.arr(k: String): List<JsonElement>? = (this as? JsonObject)?.get(k) as? JsonArray

internal fun JsonElement.str(k: String): String? = ((this as? JsonObject)?.get(k) as? JsonPrimitive)?.contentOrNull

internal fun JsonElement.long(k: String): Long? = ((this as? JsonObject)?.get(k) as? JsonPrimitive)?.longOrNull

internal fun JsonElement.bool(k: String): Boolean? = ((this as? JsonObject)?.get(k) as? JsonPrimitive)?.booleanOrNull

/** The words of a text node, in either of InnerTube's shapes: `simpleText`, or `runs` joined. */
internal fun JsonObject?.text(): String? {
    this ?: return null
    str("simpleText")?.takeIf { it.isNotBlank() }?.let { return it }
    return arr("runs")
        ?.mapNotNull { it.str("text") }
        ?.joinToString("")
        ?.takeIf { it.isNotBlank() }
}

/** The last (largest) url of a `thumbnails` or `sources` list; channel art comes protocol-relative. */
internal fun List<JsonElement>?.largestUrl(): String? =
    this
        ?.mapNotNull { it.str("url")?.takeIf(String::isNotBlank) }
        ?.lastOrNull()
        ?.let { if (it.startsWith("//")) "https:$it" else it }

/** The first object under [key] anywhere below this node, depth first; for renderers whose nesting varies by client. */
internal fun JsonElement.find(key: String): JsonObject? {
    when (this) {
        is JsonObject -> {
            (get(key) as? JsonObject)?.let { return it }
            for (child in values) child.find(key)?.let { return it }
        }

        is JsonArray -> {
            for (child in this) child.find(key)?.let { return it }
        }

        else -> {}
    }
    return null
}
