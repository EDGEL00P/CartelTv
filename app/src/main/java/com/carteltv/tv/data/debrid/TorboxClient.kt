package com.carteltv.tv.data.debrid

import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.isHttpUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import java.net.URLEncoder

/**
 * Torbox.app REST client (api.torbox.app/v1/api) — bearer-token auth.
 * Token from torbox.app/settings → API (paste-once on TV).
 */
class TorboxClient(
    private val token: String,
) {
    private val json get() = HttpSupport.lenientJson
    private val base = "https://api.torbox.app/v1/api"

    @Serializable data class TbUser(
        val email: String? = null,
        @SerialName("is_subscribed") val isSubscribed: Boolean = false,
        val plan: Int = 0,
        @SerialName("is_premium") val isPremiumFlag: Boolean = false,
    ) {
        val isPremium: Boolean get() = isSubscribed || isPremiumFlag || plan > 0
    }

    @Serializable data class TbFile(
        val id: Int = 0,
        val name: String = "",
        val size: Long = 0,
        @SerialName("short_name") val shortName: String? = null,
    )

    @Serializable data class TbTorrent(
        val id: Int = 0,
        val name: String = "",
        val size: Long = 0,
        val progress: Double = 0.0,
        @SerialName("download_state") val downloadState: String = "",
        @SerialName("download_finished") val downloadFinished: Boolean = false,
        @SerialName("download_present") val downloadPresent: Boolean = false,
        val files: List<TbFile> = emptyList(),
    )

    private suspend fun req(
        path: String,
        method: String = "GET",
        body: String? = null,
        form: Boolean = false,
        contentType: String? = null,
    ): Pair<Int, String> =
        HttpSupport.request(
            url = "$base$path",
            method = method,
            headers = mapOf("Authorization" to "Bearer $token"),
            body = body,
            contentType = contentType ?: if (form) "application/x-www-form-urlencoded" else "application/json",
        )

    private fun envelope(body: String): JsonObject? =
        runCatching {
            json.parseToJsonElement(body) as? JsonObject
        }.getOrNull()

    suspend fun user(): TbUser =
        withContext(Dispatchers.IO) {
            val (code, body) = req("/user/me")
            if (code != 200) throw IllegalStateException("Torbox auth failed ($code)")
            val data = envelope(body)?.get("data")
            if (data != null) {
                json.decodeFromJsonElement<TbUser>(data)
            } else {
                throw IllegalStateException("Unexpected Torbox envelope")
            }
        }

    suspend fun myList(): List<TbTorrent> =
        withContext(Dispatchers.IO) {
            val (code, body) = req("/torrents/mylist?bypass_cache=false")
            if (code != 200) return@withContext emptyList()
            val arr = envelope(body)?.get("data") as? JsonArray ?: return@withContext emptyList()
            arr.mapNotNull { el -> runCatching { json.decodeFromJsonElement<TbTorrent>(el) }.getOrNull() }
        }

    /** One torrent, read fresh: the list endpoint is cached for minutes and would not show a torrent added a moment ago. */
    suspend fun torrent(id: Int): TbTorrent? =
        withContext(Dispatchers.IO) {
            val (code, body) = req("/torrents/mylist?id=$id&bypass_cache=true")
            if (code != 200) return@withContext null
            val data = envelope(body)?.get("data")
            val el = (data as? JsonArray)?.firstOrNull() ?: data
            el?.let { runCatching { json.decodeFromJsonElement<TbTorrent>(it) }.getOrNull() }
        }

    /** With [onlyIfCached], TorBox adds nothing unless the torrent is already cached, so this never starts a download. */
    suspend fun addMagnet(
        magnet: String,
        onlyIfCached: Boolean = false,
    ): Int? =
        withContext(Dispatchers.IO) {
            // /torrents/createtorrent requires multipart/form-data (api-docs.torbox.app); the shared
            // transport takes a string body, so build the multipart payload here with a fixed boundary.
            val boundary = "CartelTVBoundary7MA4YWxkTrZu0gW"
            val parts =
                buildList {
                    add("--$boundary\r\nContent-Disposition: form-data; name=\"magnet\"\r\n\r\n$magnet\r\n")
                    add("--$boundary\r\nContent-Disposition: form-data; name=\"seed\"\r\n\r\n3\r\n")
                    add("--$boundary\r\nContent-Disposition: form-data; name=\"allow_zip\"\r\n\r\nfalse\r\n")
                    if (onlyIfCached) {
                        add("--$boundary\r\nContent-Disposition: form-data; name=\"add_only_if_cached\"\r\n\r\ntrue\r\n")
                    }
                }
            val body = parts.joinToString("") + "--$boundary--\r\n"
            val (code, resp) =
                req(
                    "/torrents/createtorrent",
                    "POST",
                    body,
                    contentType = "multipart/form-data; boundary=$boundary",
                )
            if (code != 200) {
                null
            } else {
                envelope(resp)?.let { root ->
                    (root["torrent_id"] as? JsonPrimitive)?.content?.toIntOrNull()
                        ?: ((root["data"] as? JsonObject)?.get("torrent_id") as? JsonPrimitive)?.content?.toIntOrNull()
                }
            }
        }

    /**
     * Adds an NZB by public link. With [onlyIfCached] TorBox refuses (`404 DOWNLOAD_NOT_CACHED`)
     * unless the release is already on its Usenet cache, so this never starts a download.
     */
    suspend fun addNzb(
        link: String,
        onlyIfCached: Boolean = true,
    ): Int? =
        withContext(Dispatchers.IO) {
            val boundary = "CartelTVBoundary7MA4YWxkTrZu0gW"
            val parts =
                buildList {
                    add("--$boundary\r\nContent-Disposition: form-data; name=\"link\"\r\n\r\n$link\r\n")
                    add("--$boundary\r\nContent-Disposition: form-data; name=\"post_processing\"\r\n\r\n-1\r\n")
                    if (onlyIfCached) {
                        add("--$boundary\r\nContent-Disposition: form-data; name=\"add_only_if_cached\"\r\n\r\ntrue\r\n")
                    }
                }
            val body = parts.joinToString("") + "--$boundary--\r\n"
            val (code, resp) =
                req(
                    "/usenet/createusenetdownload",
                    "POST",
                    body,
                    contentType = "multipart/form-data; boundary=$boundary",
                )
            if (code != 200) {
                null
            } else {
                envelope(resp)?.let { root ->
                    (root["usenet_id"] as? JsonPrimitive)?.content?.toIntOrNull()
                        ?: (root["id"] as? JsonPrimitive)?.content?.toIntOrNull()
                        ?: (
                            (root["data"] as? JsonObject)?.let { data ->
                                (data["usenet_id"] as? JsonPrimitive)?.content?.toIntOrNull()
                                    ?: (data["id"] as? JsonPrimitive)?.content?.toIntOrNull()
                            }
                        )
                }
            }
        }

    /** One usenet download, read fresh: the list endpoint is cached and would miss one added a moment ago. */
    suspend fun usenetItem(id: Int): TbTorrent? =
        withContext(Dispatchers.IO) {
            val (code, body) = req("/usenet/mylist?id=$id&bypass_cache=true")
            if (code != 200) return@withContext null
            val data = envelope(body)?.get("data")
            val el = (data as? JsonArray)?.firstOrNull() ?: data
            el?.let { runCatching { json.decodeFromJsonElement<TbTorrent>(it) }.getOrNull() }
        }

    /** Which of [hashes] TorBox already holds, or null when the check itself failed (so "unknown", not "none"). */
    suspend fun cachedHashes(hashes: List<String>): Set<String>? =
        withContext(Dispatchers.IO) {
            if (hashes.isEmpty()) return@withContext emptySet()
            val found = mutableSetOf<String>()
            // checkcached takes about 100 hashes per request (api-docs.torbox.app).
            for (batch in hashes.chunked(100)) {
                val (code, body) = req("/torrents/checkcached?hash=${batch.joinToString(",")}&format=list&list_files=false")
                if (code != 200) return@withContext null
                found += parseCachedHashes(body) ?: return@withContext null
            }
            found
        }

    /**
     * Playable link of a finished torrent: the file named by [filename], else the largest. The CDN URL is fetched once
     * and held until it nears TorBox's 3-hour expiry; every range request then goes straight to the CDN instead of
     * re-hitting `requestdl` (which returns 429 under a stream and adds a round trip per chunk).
     */
    suspend fun bestLink(
        t: TbTorrent,
        filename: String? = null,
    ): String? {
        if (!t.downloadFinished && !t.downloadPresent) return null
        val named = filename?.takeIf { it.isNotBlank() }?.let { wanted -> t.files.firstOrNull { sameFile(it.name, wanted) } }
        val file = named ?: t.files.maxByOrNull { it.size } ?: return null
        return directLink("torrents", t.id, file.id) ?: torrentPermalink(t.id, file.id)
    }

    /** TorBox's CDN URL for one file, cached until shortly before its 3-hour life ends. Null on a failed/limited call. */
    private suspend fun directLink(
        kind: String,
        id: Int,
        fileId: Int,
    ): String? =
        withContext(Dispatchers.IO) {
            val key = "${token.hashCode()}:$kind:$id:$fileId"
            val now = System.currentTimeMillis()
            linkCache[key]?.takeIf { it.expiresAt > now }?.let { return@withContext it.url }
            val tok = URLEncoder.encode(token, "UTF-8")
            val idParam = if (kind == "torrents") "torrent_id" else "usenet_id"
            val (code, body) =
                req("/$kind/requestdl?token=$tok&$idParam=$id&file_id=$fileId&zip_link=false&append_name=true")
            if (code != 200) return@withContext null
            val url =
                (envelope(body)?.get("data") as? JsonPrimitive)?.content?.takeIf { it.isHttpUrl() }
                    ?: return@withContext null
            linkCache[key] = CachedLink(url, now + CDN_LINK_TTL_MS)
            if (linkCache.size > 256) {
                linkCache.entries.removeIf { it.value.expiresAt <= now }
            }
            url
        }

    /** Official permalink (`redirect=true`): no API call; the player follows 307 to the current CDN URL. */
    fun torrentPermalink(
        torrentId: Int,
        fileId: Int,
    ): String =
        "$base/torrents/requestdl?token=${URLEncoder.encode(
            token,
            "UTF-8",
        )}&torrent_id=$torrentId&file_id=$fileId&redirect=true&zip_link=false&append_name=true"

    fun usenetPermalink(
        usenetId: Int,
        fileId: Int,
    ): String =
        "$base/usenet/requestdl?token=${URLEncoder.encode(
            token,
            "UTF-8",
        )}&usenet_id=$usenetId&file_id=$fileId&redirect=true&zip_link=false&append_name=true"

    /** Playable Usenet file: named match, else the largest video, else the largest file. */
    suspend fun bestUsenetLink(
        t: TbTorrent,
        filename: String? = null,
    ): String? {
        if (!t.downloadFinished && !t.downloadPresent) return null
        val named = filename?.takeIf { it.isNotBlank() }?.let { wanted -> t.files.firstOrNull { sameFile(it.name, wanted) } }
        val file =
            named
                ?: t.files
                    .filter { f -> VIDEO_EXT.any { e -> f.name.lowercase().endsWith(e) } }
                    .maxByOrNull { it.size }
                ?: t.files.maxByOrNull { it.size }
                ?: return null
        return directLink("usenet", t.id, file.id) ?: usenetPermalink(t.id, file.id)
    }

    private fun sameFile(
        path: String,
        wanted: String,
    ): Boolean = path.endsWith(wanted) || fileKey(path).endsWith(fileKey(wanted))

    private fun fileKey(name: String): String = name.replace("&", "and").filter(Char::isLetterOrDigit)

    companion object {
        fun normalizeToken(raw: String) = HttpSupport.normalizeBearerToken(raw)

        private data class CachedLink(
            val url: String,
            val expiresAt: Long,
        )

        /** CDN URLs shared by every client instance, so a replay skips the resolve call. */
        private val linkCache = java.util.concurrent.ConcurrentHashMap<String, CachedLink>()

        /** Stop using a CDN URL at 2.5 h, inside TorBox's 3-hour starting window. */
        private const val CDN_LINK_TTL_MS = 150 * 60_000L

        private val VIDEO_EXT =
            listOf(".mkv", ".mp4", ".ts", ".avi", ".m2ts", ".mov", ".wmv", ".mpg", ".mpeg", ".iso", ".webm")

        /** checkcached answers with a list of hashes or of objects carrying one, a hash-keyed object, or null when nothing is cached. */
        internal fun parseCachedHashes(body: String): Set<String>? {
            val root =
                runCatching {
                    HttpSupport.lenientJson
                        .parseToJsonElement(body) as? JsonObject
                }.getOrNull()
                    ?: return null
            if (root["success"]?.let { (it as? JsonPrimitive)?.content } == "false") return null
            return when (val data = root["data"]) {
                is JsonArray -> {
                    data
                        .mapNotNull { el ->
                            (el as? JsonPrimitive)?.takeIf { it.isString }?.content
                                ?: ((el as? JsonObject)?.get("hash") as? JsonPrimitive)?.content
                        }.map { it.lowercase() }
                        .toSet()
                }

                is JsonObject -> {
                    data.keys.map { it.lowercase() }.toSet()
                }

                else -> {
                    emptySet()
                }
            }
        }
    }
}
