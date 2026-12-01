package com.carteltv.tv.nav

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.carteltv.tv.MainActivity
import com.carteltv.tv.PlayerHostActivity
import com.carteltv.tv.data.apps.AppsRepository
import com.carteltv.tv.data.apps.InstalledAppsCache
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.engine.playback.AlternateSource
import com.carteltv.tv.engine.playback.AlternateSourceSelector
import com.carteltv.tv.engine.playback.SourceDetails
import com.carteltv.tv.ui.youtube.YouTubeDeepLink

/** Activity and package launchers for TV (leanback-first) and full-screen media playback. */
object AppLauncher {
    fun mainIntent(
        ctx: Context,
        goto: String? = null,
    ): Intent =
        Intent(ctx, MainActivity::class.java).apply {
            if (!goto.isNullOrBlank() && goto != "home") putExtra("goto", goto)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        }

    /** A PIN-locked app waiting on its code; the shell's LockedAppGate asks for it. */
    var lockedOpen by mutableStateOf<LockedOpen?>(null)
        private set

    /**
     * The one way to open another app, so a PIN lock holds from every screen. [start] does the launch;
     * [onOpened] runs only once it has succeeded, after the PIN when there is one.
     */
    fun openApp(
        ctx: Context,
        packageName: String,
        onOpened: () -> Unit = {},
        start: () -> Boolean = { AppsRepository.launchApp(ctx, packageName) },
    ): AppOpen {
        val proceed = { start().also { if (it) onOpened() } }
        if (packageName !in AppPreferences.pin.appPins()) return if (proceed()) AppOpen.STARTED else AppOpen.FAILED
        val label = InstalledAppsCache.apps.firstOrNull { it.packageName == packageName }?.label ?: packageName
        lockedOpen = LockedOpen(packageName, label) { proceed() }
        return AppOpen.LOCKED
    }

    fun dismissLockedOpen() {
        lockedOpen = null
    }

    fun player(
        ctx: Context,
        url: String,
        title: String,
        refId: String,
        alternates: List<AlternateSource> = emptyList(),
        source: SourceDetails =
            SourceDetails(),
    ) {
        YouTubeDeepLink.requestFor(refId, title)?.let {
            YouTubeDeepLink.post(it)
            // Single top, as every other YouTube entry point does: a second identical route would make Back look
            // like it did nothing, since both entries render the same saved page.
            if (Nav.current != Route.YouTube) Nav.push(Route.YouTube)
            return
        }
        // A `yt:` ref that names no video has nothing to open: the watch link beside it is a web page, and the
        // player answers that with a decode error rather than a reason.
        if (refId.startsWith("yt:")) return
        val intent =
            Intent(ctx, PlayerHostActivity::class.java)
                .putExtra("url", url)
                .putExtra("title", title)
                .putExtra("refId", refId)
                .putExtra("alternates", AlternateSourceSelector.encode(alternates))
                .putExtra("source", AlternateSourceSelector.encodeDetails(source))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (url.startsWith("content://")) {
            intent.data = Uri.parse(url)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(intent)
    }

    /**
     * Opens an add-on `externalUrl` with the system viewer (browser, usually). False when the
     * link is not http(s) or nothing can open it, so the picker can say so instead of dying quietly.
     */
    fun external(
        ctx: Context,
        url: String,
    ): Boolean {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) return false
        return runCatching {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        }.getOrDefault(false)
    }

    /**
     * Plays a title again from history. Add-on plays were saved with a debrid CDN link that expires within
     * hours, so those reopen their title page with the stream picker up for a fresh link (the player still
     * resumes by [refId]); provider links are stable and play straight away.
     */
    fun resume(
        ctx: Context,
        url: String,
        title: String,
        refId: String,
    ) {
        val addon = MetaResume.routeFor(refId, title)
        when {
            addon != null -> Nav.push(addon)
            url.isNotBlank() -> player(ctx, url, title, refId)
        }
    }
}

enum class AppOpen { STARTED, LOCKED, FAILED }

class LockedOpen(
    val packageName: String,
    val label: String,
    val proceed: () -> Unit,
)

/** The episode an add-on title page reopens its picker on; both null for a film. */
data class MetaResume(
    val season: Int?,
    val episode: Int?,
) {
    companion object {
        /**
         * The title page an add-on history ref came from: `stremio:<id>` for a film, `series:<id>/<s>:<e>`
         * for an episode. Provider refs (`movie:<n>`, `series:<n>…`, live, debrid) are not add-on plays: null.
         */
        fun routeFor(
            ref: String,
            title: String,
        ): Route.Meta? {
            if (ref.startsWith("stremio:")) {
                val id = ref.removePrefix("stremio:").ifBlank { return null }
                return Route.Meta("movie", id, title, null, MetaResume(null, null))
            }
            if (!ref.startsWith("series:")) return null
            val body = ref.removePrefix("series:")
            val id = body.substringBefore('/')
            if (id.isBlank() || id.toLongOrNull() != null) return null
            val (season, episode) =
                body.substringAfter('/', "").split(':').let {
                    it.getOrNull(0)?.toIntOrNull() to
                        it.getOrNull(1)?.toIntOrNull()
                }
            return Route.Meta("series", id, title, null, MetaResume(season, episode))
        }
    }
}
