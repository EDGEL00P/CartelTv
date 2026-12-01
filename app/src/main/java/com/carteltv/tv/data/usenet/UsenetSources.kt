package com.carteltv.tv.data.usenet

import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.stremio.StremioClient
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.net.URLEncoder

/**
 * Free Usenet search over NZBIndex's public API (no key). Hits become stream rows and resolve
 * through TorBox's Usenet cache (`add_only_if_cached`); a miss is not a download from the picker.
 */
object UsenetSources {
    private val hosts = listOf("https://www.nzbindex.nl", "https://nzbindex.com")

    data class Hit(
        val name: String,
        val sizeBytes: Long,
        val nzbUrl: String,
    )

    suspend fun search(query: String): List<StremioClient.StreamTuple> {
        val q = URLEncoder.encode(query, "UTF-8")
        var failure: Throwable? = null
        val (host, body) =
            hosts.firstNotNullOfOrNull { host ->
                suspendRunCatching {
                    host to
                        HttpSupport.get(
                            "$host/api/search?q=$q&complete=1&max=20&sort=sizedesc",
                            connectMs = 8_000,
                            readMs = 15_000,
                        )
                }.onFailure { failure = it }.getOrNull()
            } ?: throw IOException("NZBIndex unreachable", failure)
        return parse(body, host).map { hit ->
            StremioClient.StreamTuple(
                title = query,
                nzbUrl = hit.nzbUrl,
                name = "Usenet · NZBIndex",
                description = hit.name,
                filename = hit.name.substringAfterLast('/').ifBlank { hit.name },
                addon = "Usenet",
                sizeBytes = hit.sizeBytes.takeIf { it > 0 },
            )
        }
    }

    internal fun parse(
        body: String,
        host: String,
    ): List<Hit> {
        val root =
            runCatching { HttpSupport.lenientJson.parseToJsonElement(body) as? JsonObject }
                .getOrNull() ?: return emptyList()
        val content =
            ((root["data"] as? JsonObject)?.get("content") as? kotlinx.serialization.json.JsonArray)
                .orEmpty()
        return content.filterIsInstance<JsonObject>().mapNotNull { o ->
            val id = (o["id"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val name = (o["name"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val size = (o["size"] as? JsonPrimitive)?.longOrNull ?: 0L
            val complete = (o["complete"] as? JsonPrimitive)?.booleanOrNull ?: false
            if (!complete) return@mapNotNull null
            if (size < 50_000_000L) return@mapNotNull null
            if (isJunk(name)) return@mapNotNull null
            Hit(
                name = name,
                sizeBytes = size,
                nzbUrl = "$host/api/download/$id.nzb",
            )
        }
    }

    private fun isJunk(name: String): Boolean {
        val n = name.lowercase()
        return n.endsWith(".nfo") || n.endsWith(".sfv") || n.endsWith(".jpg") || n.endsWith(".png")
    }
}
