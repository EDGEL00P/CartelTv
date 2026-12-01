package com.carteltv.tv.data.stremio

import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.isHttpUrl
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.LimitedInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Stremio cloud account integration (SecretVault-backed).
 *
 * Supports phone-code pairing (`link.stremio.com/api/v2/create` & `read`) and one-tap
 * `addonCollectionGet` import into `AppPreferences.addons.urls()`.
 */
object StremioAccount {
    data class LinkSession(
        val code: String,
        val verifyUrl: String,
    )

    private const val MAX_REPLY_BYTES = 2L * 1024 * 1024

    val isConnected: Boolean get() = AppPreferences.stremioAccount.authKey.isNotBlank()
    val email: String get() = AppPreferences.stremioAccount.email

    fun signOut() {
        AppPreferences.stremioAccount.authKey = ""
        AppPreferences.stremioAccount.email = ""
    }

    /**
     * Pure filter for Stremio `addonCollectionGet` JSON responses (kotlinx.serialization — JVM & Android safe).
     * Stremio's protected stock addons are skipped: every account carries Cinemeta, so syncing it would bring back
     * a Cinemeta the user removed here in favour of their own metadata addon.
     */
    fun parseAddonUrls(rawJson: String): List<String> {
        val root =
            HttpSupport.lenientJson.parseToJsonElement(rawJson) as? JsonObject
                ?: return emptyList()
        val result = root["result"] as? JsonObject ?: return emptyList()
        val arr = result["addons"] as? JsonArray ?: return emptyList()
        return arr
            .mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                (obj["transportUrl"] as? JsonPrimitive)?.content?.takeIf { it.isHttpUrl() }
            }.filterNot { u ->
                u.contains("v3-cinemeta") || u.contains("opensubtitles") || u.contains("local.strem.io")
            }.distinct()
    }

    private fun http(
        url: String,
        body: JSONObject? = null,
    ): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = HttpSupport.CONNECT_MS
        conn.readTimeout = HttpSupport.READ_MS
        conn.setRequestProperty("Content-Type", "application/json")
        return try {
            if (body != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            code to
                runCatching {
                    stream?.let {
                        LimitedInputStream(it, MAX_REPLY_BYTES).bufferedReader().use { r ->
                            r.readText()
                        }
                    }
                }.getOrNull().orEmpty()
        } finally {
            conn.disconnect()
        }
    }

    private fun api(
        method: String,
        body: JSONObject,
    ): JSONObject {
        val (code, text) = http("https://api.strem.io/api/$method", body.put("authKey", AppPreferences.stremioAccount.authKey))
        check(code in 200..299) { "Stremio HTTP $code" }
        val o = runCatching { JSONObject(text) }.getOrNull() ?: error("Stremio sent an unreadable reply (HTTP $code)")
        o.optJSONObject("error")?.let { e ->
            if (e.optInt("code") == 1) signOut()
            error(e.optString("message", "Stremio error"))
        }
        return o
    }

    fun startLink(): LinkSession {
        val (code, text) = http("https://link.stremio.com/api/v2/create?type=Create")
        check(code in 200..299) { "Stremio link HTTP $code" }
        val r = runCatching { JSONObject(text).optJSONObject("result") }.getOrNull() ?: error("Stremio sent no link session (HTTP $code)")
        val linkCode = r.optString("code").takeIf { it.isNotBlank() } ?: error("Stremio sent no link code")
        return LinkSession(linkCode, r.optString("link").ifBlank { "https://link.stremio.com/?code=$linkCode" })
    }

    /** Cooperative: cancelling the calling coroutine stops the poll at the next tick. */
    suspend fun pollLink(session: LinkSession): Boolean {
        val deadline = System.currentTimeMillis() + 10 * 60_000L
        while (System.currentTimeMillis() < deadline) {
            delay(3_000L)
            val (code, text) =
                try {
                    http("https://link.stremio.com/api/v2/read?type=Read&code=${session.code}")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    continue
                }
            if (code !in 200..299) continue
            val auth =
                runCatching { JSONObject(text).optJSONObject("result")?.optString("authKey") }
                    .getOrNull()
                    .orEmpty()
            if (auth.isNotBlank()) {
                AppPreferences.stremioAccount.authKey = auth
                runCatching {
                    api("getUser", JSONObject().put("type", "GetUser"))
                        .optJSONObject("result")
                        ?.optString("email")
                }.getOrNull()?.takeIf { it.isNotBlank() }?.let { AppPreferences.stremioAccount.email = it }
                return true
            }
        }
        return false
    }

    /** Pulls installed Stremio cloud addons and merges them into [com.carteltv.tv.data.preferences.AddonPreferences.urls]. Returns count added. */
    fun syncAddonsToPreferences(): Result<Int> =
        runCatching {
            val resp = api("addonCollectionGet", JSONObject().put("type", "AddonCollectionGet").put("update", true))
            val urls = parseAddonUrls(resp.toString())
            var added = 0
            for (url in urls) {
                if (AppPreferences.addons.add(url)) added++
            }
            added
        }
}
