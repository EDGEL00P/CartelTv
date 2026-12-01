package com.carteltv.tv

import android.app.ActivityManager
import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.os.StrictMode
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.svg.SvgDecoder
import com.carteltv.tv.alert.BigGameMonitor
import com.carteltv.tv.alert.EpisodeAlertScheduler
import com.carteltv.tv.alert.KickoffAlertScheduler
import com.carteltv.tv.alert.LiveScoreMonitor
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.apps.InstalledAppsCache
import com.carteltv.tv.data.badges.BadgePacks
import com.carteltv.tv.data.espn.LeagueConfig
import com.carteltv.tv.data.espn.ScoreboardRepository
import com.carteltv.tv.data.network.Connectivity
import com.carteltv.tv.data.network.OkHttpTransport
import com.carteltv.tv.data.network.PrivateDnsController
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.Profiles
import com.carteltv.tv.data.provider.ChannelRepository
import com.carteltv.tv.data.provider.ProviderFailover
import com.carteltv.tv.data.sync.PeerSync
import com.carteltv.tv.data.trakt.TraktAuth
import com.carteltv.tv.data.watch.WatchNextPublisher
import com.carteltv.tv.data.weather.TileCache
import com.carteltv.tv.data.xtream.CatalogDiskCache
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.engine.stability.CrashWatchdog
import com.carteltv.tv.engine.stability.DeviceBudget
import com.carteltv.tv.engine.stability.HomeAuthority
import com.carteltv.tv.engine.stability.SafeMode
import com.carteltv.tv.recording.GameRecordings
import com.carteltv.tv.recording.RecordingScheduler
import com.carteltv.tv.recording.SeriesRecordings
import com.carteltv.tv.system.ImmersiveModeController
import com.carteltv.tv.system.SleepTimerState
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.theme.ThemeAccessibility
import com.carteltv.tv.ui.theme.ThemeManager
import com.carteltv.tv.ui.theme.ThemeTypography
import com.carteltv.tv.update.ReleaseUpdater
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath
import java.io.File

class CartelApp :
    Application(),
    SingletonImageLoader.Factory {
    private val appScope get() = AppScope.io

    override fun onCreate() {
        super.onCreate()
        // Before anything that can throw. A crash during startup is the one the viewer cannot get past, and an
        // unrecorded one can never be recognised as the loop it is.
        CrashWatchdog.install(this)
        // Past the loop's threshold this launch keeps off the provider, the vault and the feeds; see SafeMode.
        SafeMode.adopt(this)
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy
                    .Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .build(),
            )
        }
        AppPreferences.init(this)
        ThemeManager.start(this)
        ThemeAccessibility.install(this)
        // The viewer's type settings are read once here, then written straight back by the settings rows.
        ThemeTypography.setTextScalePercent(AppPreferences.launcher.textScalePercent)
        ThemeTypography.setTextFace(AppPreferences.launcher.textFace)
        CatalogDiskCache.dir = cacheDir
        BadgePacks.dir = filesDir
        OkHttpTransport.cacheDir = cacheDir
        OkHttpTransport.logMetrics = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        Connectivity.start(this)
        // The session's provider client is built from the vault; a reduced launch leaves it unread.
        if (!SafeMode.active) ProviderSession.restoreActive()
        appScope.launch {
            // Trakt's tokens are the vault's other reader, so a reduced launch skips them too.
            if (!SafeMode.active) {
                TraktAuth.bootstrap()
                // bootstrap must finish before refreshAccount reads TraktAuth.client; don't block the rest of init on network.
                launch { suspendRunCatching { TraktAuth.refreshAccount() } }
            }
            InstalledAppsCache.preload(this@CartelApp)
            Profiles.load()
            Profiles.attach(this@CartelApp)
            // Google TV Watch Next: reconcile self rows with the active profile's recents
            // (publish, prune stale rows, drop completed). Same coroutine as Profiles so the
            // active profile is settled before recents are read.
            WatchNextPublisher.reconcile(this@CartelApp, AppPreferences.watchHistory.recentEntries())
            SleepTimerState.start(this@CartelApp)
            BigGameMonitor.start(this@CartelApp)
            // Resuming an expired pause reads the NextDNS profile, which is a vault read; the alarm it set at pause
            // time still fires, so a reduced launch only leaves that one corner to the next normal launch.
            if (!SafeMode.active) suspendRunCatching { PrivateDnsController(this@CartelApp).reconcilePause() }
            ReleaseUpdater.installedCode =
                suspendRunCatching {
                    packageManager.getPackageInfo(packageName, 0).longVersionCode.toInt()
                }.getOrDefault(1)
            ReleaseUpdater.feedUrl = AppPreferences.general.updaterFeedUrl
            ScoreboardRepository.installSnapshots(File(cacheDir, "scoreboards"))
            // The catalogue ships inside the APK, so a structural fault in it is a build defect: it throws here
            // rather than letting every screen poll a league list that quietly lost entries.
            LeagueConfig.install(this@CartelApp)
        }
        if (!SafeMode.active) appScope.launch {
            delay(8_000)
            while (true) {
                suspendRunCatching { ProviderFailover.check() }.getOrNull()?.let { p ->
                    Handler(Looper.getMainLooper()).post {
                        val idx =
                            AppPreferences.provider
                                .providers()
                                .indexOfFirst { it.id == p.id }
                                .coerceAtLeast(0)
                        TransientStatus.show("Provider unreachable: switched to ${AppPreferences.provider.displayName(p, idx)}")
                    }
                }
                delay(30 * 60_000L)
            }
        }
        appScope.launch {
            delay(20_000)
            while (true) {
                suspendRunCatching { ReleaseUpdater.check() }
                delay(24 * 60 * 60_000L)
            }
        }
        // Nothing below is needed for the first frame, so it runs off the main thread, in order. A reduced launch
        // skips it: the schedules are vault-encrypted and the recordings resolve through the provider.
        if (!SafeMode.active) appScope.launch {
            // Android TV app channels + LAN PeerSync main
            ChannelRepository.start(this@CartelApp)
            if (AppPreferences.peerSync.peerSyncRole == "main") {
                PeerSync.startMainServer(this@CartelApp)
            }
            // M8: rearm scheduled recordings after process/boot death
            RecordingScheduler.rearmAll(this@CartelApp)
            // Daily new-episode alert scan (boot twin lives in alert/)
            EpisodeAlertScheduler.armDaily(this@CartelApp)
            // fire anything already due (e.g., process died during a scheduled window)
            RecordingScheduler.fireDue(this@CartelApp)
            // Crew start alerts and followed-game monitors had only a boot twin — after any
            // crash/updater/swipe-away restart they stayed dead until a full reboot.
            KickoffAlertScheduler.rearmAll(this@CartelApp)
            LiveScoreMonitor.rearmOnBoot(this@CartelApp)
            GameRecordings.sync(this@CartelApp)
            SeriesRecordings.sync(this@CartelApp)
        }
        // Phase-2a: auto-tune buffer once from real device capabilities.
        appScope.launch {
            val v = DeviceBudget.probe(this@CartelApp)
            AppPreferences.authority.assessmentNotes = v.summaryAndNotes
            DeviceBudget.autoTuneOnce(this@CartelApp)
        }
        // Always verify notification listener state on startup when elevated permission is held.
        if (HomeAuthority.canWriteSecure(this)) {
            if (!HomeAuthority.listenerGranted(this)) {
                suspendRunCatching { HomeAuthority.grantRevivalSelf(this) }
            }
            AppPreferences.authority.revivalGranted = true
        }
        // Immersion law: every activity re-asserts sticky lean-back at resume —
        // the status bar may be summoned by dialogs/overscroll but never stays.
        registerActivityLifecycleCallbacks(ImmersiveModeController)
    }

    // Coil builds this on first image request instead of during process start. Capped memory cache:
    // the default 25%-of-heap policy would consume hundreds of MB on TV boxes.
    override fun newImageLoader(context: PlatformContext): ImageLoader = buildImageLoader(this)

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            TileCache.trim(critical = level >= TRIM_MEMORY_RUNNING_CRITICAL)
        }
        if (level >= TRIM_MEMORY_UI_HIDDEN || level == TRIM_MEMORY_RUNNING_CRITICAL) {
            suspendRunCatching {
                SingletonImageLoader.get(this).memoryCache?.clear()
            }
        }
    }
}

/** Coil ImageLoader with a bounded memory cache (128 MB or 15% of heap, whichever is smaller). */
private fun buildImageLoader(ctx: Application): ImageLoader {
    val am = ctx.getSystemService(ActivityManager::class.java)
    val heapBytes = am?.memoryClass?.times(1024L * 1024L) ?: 256L * 1024 * 1024
    val maxBytes = minOf(128L * 1024 * 1024, (heapBytes * 0.15).toLong())
    return ImageLoader
        .Builder(ctx)
        // Coil 3 ignores Cache-Control by default, which suits posters and logos: origins often send no-cache and would force refetches.
        // SVG logos decode in place like any other art; without this decoder they fail silently.
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { OkHttpTransport.imageClient() }))
            add(SvgDecoder.Factory())
        }.diskCache {
            DiskCache
                .Builder()
                .directory(ctx.cacheDir.resolve("images").toOkioPath())
                .maxSizeBytes(256L * 1024 * 1024)
                .build()
        }.memoryCache {
            MemoryCache
                .Builder()
                .maxSizeBytes(maxBytes)
                .build()
        }.build()
}
