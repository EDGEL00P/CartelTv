package com.carteltv.tv.data.debrid

import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URL
import java.net.URLEncoder

/**
 * Real-Debrid REST client (api.real-debrid.com) — token auth.
 * Token comes from real-debrid.com/apitoken (paste-once on TV).
 */
class RealDebridClient(
    private var token: String,
) {
    private val json get() = HttpSupport.lenientJson
    private val base = "https://api.real-debrid.com/rest/1.0"

    @Serializable data class RdUser(
        val username: String = "",
        val email: String? = null,
        val type: String = "",
        val premium: Long = 0,
        @SerialName("is_premium") val isPremiumFlag: Boolean = false,
        @SerialName("expiration") val expiration: String? = null,
        val points: Int = 0,
    ) {
        val isPremium: Boolean get() = isPremiumFlag || type.equals("premium", ignoreCase = true) || premium > 0
    }

    @Serializable data class Torrent(
        val id: String = "",
        val filename: String = "",
        val name: String? = null,
        val status: String = "", // downloading / downloaded / ready / …
        val hash: String? = null,
        val progress: Double = 0.0,
        val bytes: Long = 0,
        val links: List<String> = emptyList(),
        val ended: String? = null,
        val host: String? = null,
        /** Only `/torrents/info` lists the files; a `/torrents` list entry leaves this empty. */
        val files: List<TorrentFile> = emptyList(),
    ) {
        /**
         * The direct-download link to unrestrict once the torrent has finished: file [fileId] when it is selected,
         * else the largest selected file. [links] follow the selected files in order; without a file list (a list
         * entry) the first link is the only one that can be told apart.
         */
        fun streamLink(fileId: Int? = null): String? {
            if (status != "downloaded" || links.isEmpty()) return null
            if (links.size == 1) return links.first()
            val selected = files.filter { it.selected == 1 }
            val target =
                selected.firstOrNull { it.id == fileId } ?: selected.maxByOrNull { it.bytes } ?: return links.first()
            return links.getOrNull(selected.indexOf(target))
        }
    }

    /** A file inside a torrent: [id] counts the torrent's files from 1, in the torrent's order; [selected] is 1 or 0. */
    @Serializable data class TorrentFile(
        val id: Int = 0,
        val path: String = "",
        val bytes: Long = 0,
        val selected: Int = 0,
    )

    @Serializable data class Unrestricted(
        val download: String = "",
        val filename: String = "",
        val host: String? = null,
    )

    // Real-Debrid allows 250 requests/min and counts refused calls, so a 429 gets one pause-and-retry, not a loop.
    private suspend fun req(
        path: String,
        method: String = "GET",
        body: String? = null,
        form: Boolean = false,
    ): Pair<Int, String> {
        suspend fun once(bearer: String) =
            HttpSupport.request(
                url = "$base$path",
                method = method,
                headers = mapOf("Authorization" to "Bearer $bearer"),
                body = body,
                contentType = if (form) "application/x-www-form-urlencoded" else "application/json",
            )
        val first = once(token)
        // A lapsed access token refreshes once and retries; a hand-pasted key has no refresh token and stands.
        val afterAuth = if (first.first == 401 && renewToken()) once(token) else first
        if (afterAuth.first != 429) return afterAuth
        delay(3_000)
        return once(token)
    }

    private suspend fun renewToken(): Boolean {
        val stale = token
        RealDebridAuth.ensureFreshOrKeep()
        val renewed = AppPreferences.debrid.debridToken
        if (renewed.isBlank() || renewed == stale) return false
        token = renewed
        return true
    }

    suspend fun user(): RdUser =
        withContext(Dispatchers.IO) {
            val (code, body) = req("/user")
            if (code != 200) throw IllegalStateException("RD auth failed ($code)")
            json.decodeFromString<RdUser>(body)
        }

    /** One page of the account's torrents; a refusal is an error, not an empty locker. */
    suspend fun torrents(
        page: Int = 1,
        limit: Int = 50,
    ): List<Torrent> =
        withContext(Dispatchers.IO) {
            val (code, body) = req("/torrents?page=$page&limit=$limit")
            if (code != 200) throw IllegalStateException("RD torrents failed ($code)")
            json.decodeFromString<List<Torrent>>(body)
        }

    /** Adds a magnet and returns its torrent id. */
    suspend fun addMagnet(magnetUri: String): String? =
        withContext(Dispatchers.IO) {
            val (_, body) =
                req(
                    "/torrents/addMagnet",
                    method = "POST",
                    body = "magnet=${URLEncoder.encode(magnetUri, "UTF-8")}",
                    form = true,
                )
            runCatching {
                (json.parseToJsonElement(body) as? JsonObject)?.get("id")?.jsonPrimitive?.content
            }.getOrNull()
        }

    /** Chooses what the torrent downloads: only [fileId] when given, else every file. */
    suspend fun selectFiles(
        torrentId: String,
        fileId: Int? = null,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val (code, _) = req("/torrents/selectFiles/$torrentId", method = "POST", body = "files=${fileId ?: "all"}", form = true)
            code == 201 || code == 204 || code == 200
        }

    suspend fun torrentInfo(torrentId: String): Torrent? =
        withContext(Dispatchers.IO) {
            val (code, body) = req("/torrents/info/$torrentId")
            if (code != 200) null else runCatching { json.decodeFromString<Torrent>(body) }.getOrNull()
        }

    /** Which of [hashes] RD's cloud can serve instantly, or null when the check itself failed (so "unknown", not "none").
     *  204 means nothing in that batch is cached, which is a valid empty answer. */
    suspend fun instantHashes(hashes: List<String>): Set<String>? =
        withContext(Dispatchers.IO) {
            if (hashes.isEmpty()) return@withContext emptySet()
            val found = mutableSetOf<String>()
            for (batch in hashes.chunked(20)) {
                val (code, body) = req("/torrents/instantavailability/${batch.joinToString("/")}")
                if (code == 204) continue
                if (code != 200) return@withContext null
                val parsed =
                    runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                        ?: return@withContext null
                // RD disabled this endpoint in 2026 (error_code 37): any error body means
                // "unknown", not a per-hash "none", so bail instead of looping every batch.
                if (parsed.containsKey("error_code") || parsed.containsKey("error")) return@withContext null
                parsed.keys.forEach { found += it.lowercase() }
            }
            found
        }

    /** Turns an rd-hosted link into a direct https download/stream URL. */
    suspend fun unrestrict(link: String): Unrestricted? =
        withContext(Dispatchers.IO) {
            val (_, body) = req("/unrestrict/link", method = "POST", body = "link=${URLEncoder.encode(link, "UTF-8")}", form = true)
            runCatching { json.decodeFromString<Unrestricted>(body) }.getOrNull()
        }

    companion object {
        fun normalizeToken(raw: String) = HttpSupport.normalizeBearerToken(raw)
    }
}
