package com.carteltv.tv.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import com.carteltv.tv.AppScope
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.xtream.LimitedInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * UPDATER (fed-by-URL law):
 * checks a GitHub releases endpoint for a newer versionCode, downloads
 * the APK via DownloadManager, and triggers the system installer.
 *
 * Usage: call [check] periodically or on-demand from Settings.
 * The caller handles UI state (checking/downloading/installed/error).
 */
object ReleaseUpdater {
    private const val PREFS = "updater_download"
    private const val KEY_DL_ID = "dl_id"
    private const val KEY_SHA = "sha256"
    private val ALLOWED_UPDATE_HOSTS = setOf("github.com", "raw.githubusercontent.com", "objects.githubusercontent.com")
    private const val MAX_REDIRECTS = 3
    private const val MAX_FEED_BYTES = 4L * 1024 * 1024

    private fun isAllowedUrl(url: String): Boolean =
        url.startsWith("https://") &&
            runCatching {
                java.net
                    .URI(url)
                    .host
                    ?.lowercase()
            }.getOrNull() in ALLOWED_UPDATE_HOSTS

    data class Release(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val notes: String,
        /** Lower-case hex SHA-256 of the APK from the feed's asset digest; empty if the feed gave none. */
        val sha256: String = "",
    )

    /** One per-ABI APK entry in the feed's `apks` map; keys are ABI names plus "universal". */
    @Serializable
    internal data class ApkEntry(
        val url: String = "",
        val sha256: String = "",
    )

    /**
     * The `update.json` the release workflow publishes: a plain versionCode, so no tag parsing is
     * involved. Top-level `apkUrl`/`sha256` stay for old app builds (they hold the universal APK);
     * newer builds prefer the matching entry from [apks].
     */
    @Serializable
    internal data class UpdateFeed(
        val versionCode: Int = 0,
        val versionName: String = "",
        val apkUrl: String = "",
        val sha256: String = "",
        val apks: Map<String, ApkEntry> = emptyMap(),
    ) {
        /**
         * ABI-matched pick: walk the device's [abis] in preference order and take the first
         * `apks` entry that names it; "universal" covers everything else. Empty [abis] (exotic
         * builds) or a missing map falls back to the universal fields.
         */
        fun toRelease(abis: List<String>): Release {
            val chosen =
                apks.entries.firstOrNull { it.key in abis && it.value.url.startsWith("https://") }?.value
                    ?: apks["universal"]?.takeIf { it.url.startsWith("https://") }
            val url = chosen?.url ?: apkUrl
            val sha = chosen?.sha256 ?: sha256
            val validSha = sha.lowercase().takeIf { SHA256_HEX.matches(it) }.orEmpty()
            return Release(versionCode, versionName.ifBlank { versionCode.toString() }, url, "", validSha)
        }
    }

    /** The feed if [body] has the `update.json` shape (a positive versionCode and an https APK URL), else null. */
    internal fun parseUpdateFeed(body: String): UpdateFeed? =
        runCatching { HttpSupport.json.decodeFromString<UpdateFeed>(body) }
            .getOrNull()
            ?.takeIf { it.versionCode > 0 && it.apkUrl.startsWith("https://") }

    /** Current installed versionCode (from BuildConfig or PackageManager). */
    var installedCode: Int = 0

    /** Latest release found on the feed, or null if none/newer. */
    @Volatile var latest: Release? = null

    /** Human-readable status for the UI row. */
    @Volatile var status: String = ""

    /** True while a download is in progress. */
    @Volatile var downloading = false

    /** SHA-256 the finished download must match before the installer is shown. */
    @Volatile var expectedSha256: String = ""

    /** DownloadManager enqueue ID (for progress/cancellation). */
    @Volatile var dlId: Long = -1L

    /** GitHub releases endpoint (user/repo format). */
    var feedUrl: String = ""

    /** Check the feed for a newer release. */
    suspend fun check(): Release? =
        withContext(Dispatchers.IO) {
            if (feedUrl.isBlank()) {
                status = "No update feed configured"
                return@withContext null
            }
            if (!isAllowedUrl(feedUrl)) {
                status = "Update feed must be HTTPS on a GitHub host"
                return@withContext null
            }
            status = "Checking…"
            runCatching {
                val body = fetchFeed(feedUrl)
                parseUpdateFeed(body)?.let { feed ->
                    if (feed.versionCode > installedCode) {
                        val abis = Build.SUPPORTED_ABIS.toList()
                        return@withContext publish(feed.toRelease(abis))
                    }
                    latest = null
                    status = "Up to date"
                    return@withContext null
                }
                val rel = JSONObject(body)
                val arr = rel.getJSONArray("assets")
                val tag = rel.optString("tag_name", "")
                val code = tag.trimStart('v', 'V').toIntOrNull() ?: 0
                for (i in 0 until arr.length()) {
                    val asset = arr.getJSONObject(i)
                    val name = asset.getString("name")
                    // The updater serves one URL to every device: universal first, per-ABI only as fallback.
                    val wanted =
                        name.endsWith(".apk", ignoreCase = true) &&
                            (
                                name.contains("universal", ignoreCase = true) ||
                                    !arr.let { all ->
                                        (0 until all.length()).any { k: Int ->
                                            all.getJSONObject(k).getString("name").contains("universal", ignoreCase = true)
                                        }
                                    }
                            )
                    if (wanted) {
                        val url = asset.getString("browser_download_url")
                        if (code > installedCode) {
                            val notes = rel.optString("body", "").take(200)
                            val digest = asset.optString("digest", "").removePrefix("sha256:").lowercase()
                            val sha = if (SHA256_HEX.matches(digest)) digest else ""
                            return@withContext publish(Release(code, tag, url, notes, sha))
                        }
                    }
                }
                latest = null
                status = "Up to date"
                null
            }.onFailure {
                // HttpURLConnection reports a 404 as the bare URL, which is not a message.
                val reason = if (it is FileNotFoundException) "no published release found" else it.message
                status = "Check failed: $reason"
            }.getOrNull()
        }

    /** The feed body, following up to [MAX_REDIRECTS] redirects that stay on an allowed host. */
    private fun fetchFeed(
        url: String,
        hops: Int = MAX_REDIRECTS,
    ): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = HttpSupport.CONNECT_MS
        conn.readTimeout = HttpSupport.READ_MS
        conn.instanceFollowRedirects = false
        try {
            val location = conn.getHeaderField("Location")
            if (conn.responseCode in 300..399 && location != null) {
                val next = URL(URL(url), location).toString()
                require(hops > 0 && isAllowedUrl(next)) { "Update redirect left the allowed hosts" }
                return fetchFeed(next, hops - 1)
            }
            return conn.inputStream.use { LimitedInputStream(it, MAX_FEED_BYTES).bufferedReader().readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** Offers [release] only when its APK comes from the same hosts as the feed. */
    private fun publish(release: Release): Release? {
        if (!isAllowedUrl(release.apkUrl)) {
            latest = null
            status = "Update download host not allowed"
            return null
        }
        latest = release
        status = "Update available: ${release.versionName}"
        return release
    }

    /** Download the APK via system DownloadManager. */
    fun download(
        ctx: Context,
        release: Release,
    ): Long {
        if (release.sha256.isEmpty()) {
            status = "Update has no checksum; refusing to download"
            return -1L
        }
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        // Supersede a still-pending earlier download: its completion broadcast would
        // otherwise verify against this release's checksum, or drop this one on the id match.
        if (downloading && dlId >= 0) runCatching { dm.remove(dlId) }
        expectedSha256 = release.sha256
        val req =
            DownloadManager
                .Request(Uri.parse(release.apkUrl))
                .setTitle("CartelTV ${release.versionName}")
                .setDescription("Downloading update…")
                .setDestinationInExternalFilesDir(
                    ctx,
                    Environment.DIRECTORY_DOWNLOADS,
                    "CartelTV-${release.versionName.filter { it.isLetterOrDigit() || it == '.' }}.apk",
                ).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
        req.setRequiresCharging(false)
        dlId = dm.enqueue(req)
        ctx.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_DL_ID, dlId)
            .putString(KEY_SHA, expectedSha256)
            .apply()
        downloading = true
        status = "Downloading ${release.versionName}…"
        trackProgress(ctx.applicationContext, dlId, release.versionName)
        return dlId
    }

    private fun trackProgress(
        ctx: Context,
        id: Long,
        versionName: String,
    ) {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        AppScope.io.launch {
            while (downloading && dlId == id) {
                // -1 status: the download is gone (removed from the Downloads app), which sends no broadcast.
                val snapshot =
                    dm.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
                        if (!cursor.moveToFirst()) {
                            Triple(-1, 0L, 0L)
                        } else {
                            Triple(
                                cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                                cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                                cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),
                            )
                        }
                    }
                if (snapshot != null) {
                    val (state, downloaded, total) = snapshot
                    if (total > 0L) {
                        val percent = (downloaded.coerceIn(0L, total) * 100L / total).toInt()
                        status = "Downloading $versionName · $percent%"
                    }
                    if (state == DownloadManager.STATUS_FAILED || state == -1) {
                        downloading = false
                        dlId = -1L
                        runCatching { dm.remove(id) }
                        ctx
                            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .edit()
                            .clear()
                            .apply()
                        status = "Download failed"
                        break
                    }
                }
                delay(1_000L)
            }
        }
    }

    /** BroadcastReceiver for download completion — triggers install. */
    class InstallReceiver : BroadcastReceiver() {
        override fun onReceive(
            ctx: Context,
            intent: Intent,
        ) {
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
            val appCtx = ctx.applicationContext
            // The process may have died during the download; restore the enqueued id and checksum.
            if (dlId < 0) {
                val p = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                dlId = p.getLong(KEY_DL_ID, -1L)
                expectedSha256 = p.getString(KEY_SHA, "").orEmpty()
            }
            if (id != dlId || id < 0) return
            // Capture before clearing: a download() racing this broadcast must not
            // substitute a newer release's checksum into the verification below.
            val expected = expectedSha256
            downloading = false
            appCtx
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()
            val pending = goAsync()
            Thread {
                try {
                    verifyAndInstall(appCtx, id, expected)
                } finally {
                    pending.finish()
                }
            }.start()
        }

        @Suppress("DEPRECATION")
        private fun verifyAndInstall(
            ctx: Context,
            id: Long,
            expectedSha256: String,
        ) {
            val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val successful =
                dm.query(DownloadManager.Query().setFilterById(id))?.use {
                    it.moveToFirst() &&
                        it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL
                } == true
            val uri = if (successful) dm.getUriForDownloadedFile(id) else null
            if (uri == null) {
                status = "Download failed"
                return
            }
            // One pass over the download: hash it, and keep a copy the package parser can read a signer from.
            val copy = File(ctx.cacheDir, "update-verify.apk")
            val actual =
                runCatching {
                    val digest = MessageDigest.getInstance("SHA-256")
                    dm.openDownloadedFile(id).use { pfd ->
                        FileInputStream(pfd.fileDescriptor).use { input ->
                            FileOutputStream(copy).use { out ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    digest.update(buf, 0, n)
                                    out.write(buf, 0, n)
                                }
                            }
                        }
                    }
                    digest.digest().joinToString("") { "%02x".format(it) }
                }.getOrNull()
            if (expectedSha256.isEmpty() || actual == null || !MessageDigest.isEqual(actual.toByteArray(), expectedSha256.toByteArray())) {
                runCatching { copy.delete() }
                runCatching { dm.remove(id) }
                status = "Update checksum mismatch; discarded"
                return
            }
            // The checksum travels the same channel as the artifact, so a rewritten release would satisfy it. The
            // package must also carry the certificate this install was signed with, or it is not ours to install.
            val signedByUs = runCatching { carriesOurSigner(ctx, copy) }.getOrDefault(false)
            runCatching { copy.delete() }
            if (!signedByUs) {
                runCatching { dm.remove(id) }
                status = "Update signer mismatch; discarded"
                return
            }
            val installIntent =
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                }
            ctx.startActivity(installIntent)
            status = "Install prompt shown"
        }

        /** True when [apk]'s signing certificate is one the installed app was signed with too. */
        private fun carriesOurSigner(
            ctx: Context,
            apk: File,
        ): Boolean {
            val flags = PackageManager.GET_SIGNING_CERTIFICATES
            val theirs =
                ctx.packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
                    ?.signingInfo?.apkContentsSigners
                    .orEmpty()
            val ours =
                ctx.packageManager.getPackageInfo(ctx.packageName, flags)
                    .signingInfo?.apkContentsSigners
                    .orEmpty()
            if (theirs.isEmpty() || ours.isEmpty()) return false
            return theirs.any { candidate -> ours.any { installed -> candidate.toByteArray().contentEquals(installed.toByteArray()) } }
        }
    }
}

private val SHA256_HEX = Regex("[0-9a-f]{64}")
