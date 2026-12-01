package com.carteltv.tv

import android.Manifest
import android.annotation.SuppressLint
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import com.carteltv.tv.alert.LiveScoreMonitor
import com.carteltv.tv.companion.PhoneKeys
import com.carteltv.tv.data.discovery.MetaSummary
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.Profiles
import com.carteltv.tv.data.provider.ChannelRepository
import com.carteltv.tv.data.tif.HomeChannels
import com.carteltv.tv.data.watch.WatchNextPublisher
import com.carteltv.tv.data.watch.WatchNextRepository
import com.carteltv.tv.engine.stability.BackgroundWorkScheduler
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.nav.HomeReset
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.nav.SectionNav
import com.carteltv.tv.system.HomeRole
import com.carteltv.tv.system.PackageChangedReceiver
import com.carteltv.tv.ui.apps.CleanerOverlay
import com.carteltv.tv.ui.components.DpadKeys
import com.carteltv.tv.ui.components.FocusAudit
import com.carteltv.tv.ui.components.OverlayCoordinator
import com.carteltv.tv.ui.components.PhoneTypePill
import com.carteltv.tv.ui.components.StatusMessageHost
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.debug.FocusDiagnostics
import com.carteltv.tv.ui.debug.FocusDiagnosticsLayer
import com.carteltv.tv.ui.components.TvDialogHost
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.nav.LockedAppGate
import com.carteltv.tv.ui.nav.MenuKeyHub
import com.carteltv.tv.ui.nav.NavHostLayer
import com.carteltv.tv.ui.nav.ShellChrome
import com.carteltv.tv.ui.nav.TopBar
import com.carteltv.tv.ui.nav.barDrawn
import com.carteltv.tv.ui.player.PlayerRemote
import com.carteltv.tv.ui.settings.CompanionOverlay
import com.carteltv.tv.ui.settings.KidsVeil
import com.carteltv.tv.ui.settings.MoreTimeApproval
import com.carteltv.tv.ui.settings.PendingFaceGate
import com.carteltv.tv.ui.settings.PinGate
import com.carteltv.tv.ui.settings.ProfilePickerOverlay
import com.carteltv.tv.ui.settings.SettingsDeepLink
import com.carteltv.tv.ui.theme.CartelTheme
import com.carteltv.tv.ui.theme.ThemeAccessibility
import com.carteltv.tv.ui.theme.ThemeManager
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.weather.WeatherDeepLink
import com.carteltv.tv.ui.youtube.YouTubeResume
import com.carteltv.tv.voice.AssistantRole
import com.carteltv.tv.voice.VoiceEngine
import com.carteltv.tv.voice.VoicePhase
import com.carteltv.tv.voice.VoicePipeline
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Single-shell TV launcher host. Every top-level section renders as a [Route]
 * inside this window with unified top-bar navigation, profile enforcement, and
 * deterministic key handling.
 */
@OptIn(ExperimentalComposeUiApi::class)
class MainActivity : ComponentActivity() {
    private var tick by mutableIntStateOf(0)
    private var voiceStartPending = false
    private val pkgReceiver = PackageChangedReceiver()
    private var pkgReceiverRegistered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching {
            ContextCompat.registerReceiver(
                this,
                pkgReceiver,
                PackageChangedReceiver.intentFilter(),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            pkgReceiverRegistered = true
        }
        if (savedInstanceState == null && AppPreferences.general.askProfileOnBoot && Profiles.state.value.size >= 2) {
            Profiles.pickerShown = true
        }
        // Android 13+ gates every notification (episode digest, recordings, score alerts) behind the
        // runtime POST_NOTIFICATIONS grant, so stock Google TV / Fire OS boxes show none without this
        // one-time ask; the install-granted helper only covers sideloads via adb.
        if (Build.VERSION.SDK_INT >= 33 && !AppPreferences.general.notifPromptDone && AppPreferences.provider.providers().isNotEmpty()) {
            AppPreferences.general.notifPromptDone = true
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQ_NOTIF,
            )
        }
        // A rebuilt process comes back to the page it was on, so only a cold start reads the launch intent as a
        // destination; otherwise a restored title page would be pushed a second time on top of itself.
        val restored = Nav.restoreFrom(savedInstanceState)
        if (!restored) {
            if (!handleWatchLink(intent)) intent.getStringExtra("goto")?.let { pushRoute(it) }
            handleOpenTitle(intent)
        }
        handleAssistIntent(intent)
        // A video the viewer was part way through reopens itself only when the rebuild landed back on this page;
        // leaving the section with the dock is not a play command, and neither is returning to it.
        if (savedInstanceState != null && Nav.current == Route.YouTube) YouTubeResume.afterRebuild = true

        setContent {
            CartelTheme {
                // Back-button lock: at the root Home surface, never exit back to the stock launcher.
                BackHandler(enabled = AppPreferences.general.overrideBackButton && Nav.stack.size <= 1) {
                    HomeReset.fire()
                }
                BackHandler(enabled = Nav.stack.size > 1 && !OverlayCoordinator.locked) {
                    Nav.pop()
                }

                // Marks time-to-fully-drawn for startup tracing once the first frames have landed.
                LaunchedEffect(Unit) {
                    repeat(3) { withFrameNanos { } }
                    reportFullyDrawn()
                }

                // Re-evaluate kids bedtime / daily allowance once per minute.
                var clockMinute by remember { mutableIntStateOf(0) }
                LaunchedEffect(Unit) {
                    while (true) {
                        delay(60_000)
                        clockMinute++
                    }
                }
                val activeProfile = Profiles.active()
                val usageSnapshot = Profiles.usage
                val kidsBlock =
                    remember(activeProfile, usageSnapshot, clockMinute) {
                        Profiles.evaluate(activeProfile, Calendar.getInstance())
                    }

                val locked = kidsBlock != null || Profiles.pickerShown || MoreTimeApproval.ask
                LaunchedEffect(locked) {
                    OverlayCoordinator.locked = locked
                    if (locked) {
                        OverlayCoordinator.closeTransient()
                    }
                }

                val focusManager = LocalFocusManager.current
                // True while anything under the shell holds focus. A closing overlay usually hands focus straight back
                // through the restorer below; the search here is only for when it left nothing focused.
                var shellFocused by remember { mutableStateOf(false) }
                LaunchedEffect(OverlayCoordinator.restoreTick) {
                    if (OverlayCoordinator.restoreTick == 0) return@LaunchedEffect
                    repeat(3) { withFrameNanos { } }
                    if (!OverlayCoordinator.anyOpen() && !shellFocused) {
                        if (ShellChrome.lastContentFocus?.awaitFocus() == true) return@LaunchedEffect
                        // Identity restoration may have attached and focused the remembered item while we waited.
                        if (!OverlayCoordinator.anyOpen() && !shellFocused) {
                            listOf(FocusDirection.Enter, FocusDirection.Next, FocusDirection.Down)
                                .firstOrNull { focusManager.moveFocus(it) }
                        }
                    }
                }

                Box(
                    Modifier
                        .fillMaxSize()
                        .onFocusChanged {
                            FocusAudit.log("shell focus=${it.hasFocus}")
                            shellFocused = it.hasFocus
                            if (FocusDiagnostics.available) FocusDiagnostics.onShellFocus(it.hasFocus)
                        },
                ) {
                    // focusRestorer: when a dialog or overlay closes, focus returns to the item that opened it.
                    // With nothing to restore the restorer would take the first stop in the tree;
                    // Home's banner is where the shell wants focus. The restorer must precede focusGroup(): placed
                    // after it, it binds to every child group instead, and each move between bar and page snapped back.
                    Box(Modifier.fillMaxSize().focusRestorer { ShellChrome.lastContentFocus ?: FocusRequester.Default }.focusGroup()) {
                        NavHostLayer()
                        val barTab = Nav.barSection
                        if (barTab != null && barDrawn) {
                            TopBar(current = barTab, onGo = SectionNav::go)
                        }
                    }
                    FocusDiagnosticsLayer()
                    CleanerOverlay()
                    CompanionOverlay()
                    LockedAppGate()
                    StatusMessageHost()

                    if (kidsBlock != null) {
                        val parentPinArmed = AppPreferences.pin.settingsPinOn && AppPreferences.pin.settingsPinIsSet()
                        KidsVeil(
                            block = kidsBlock,
                            parentPinArmed = parentPinArmed,
                            onSwitchFaces = { Profiles.pickerShown = true },
                        )
                    }
                    if (MoreTimeApproval.ask) {
                        PinGate(
                            title = stringResource(R.string.settings_parent_pin_2),
                            onOk = { code ->
                                if (AppPreferences.pin.settingsPinVerify(code)) {
                                    Profiles.grantMore(15)
                                    MoreTimeApproval.ask = false
                                    true
                                } else {
                                    false
                                }
                            },
                            onCancel = { MoreTimeApproval.ask = false },
                        )
                    }
                    if (Profiles.pickerShown && Profiles.state.value.isNotEmpty()) {
                        ProfilePickerOverlay(
                            onClose = if (kidsBlock == null) ({ Profiles.pickerShown = false }) else null,
                        )
                    }
                    PendingFaceGate()
                    TvDialogHost()
                    PhoneTypePill(
                        Modifier
                            .fillMaxSize()
                            .padding(
                                end = ThemeSpec.Safe.horizontal,
                                top = ThemeSpec.Safe.vertical + ThemeSpec.Space.lg,
                                bottom = ThemeSpec.Safe.vertical + ThemeSpec.Space.lg,
                            ),
                    )
                }

                @Suppress("UNUSED_EXPRESSION")
                tick
            }
        }
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            BackgroundWorkScheduler.onNavigation()
        }
        // Remote mic / assistant / search keys start the on-device voice command.
        if (event.keyCode == KeyEvent.KEYCODE_VOICE_ASSIST || event.keyCode == KeyEvent.KEYCODE_ASSIST ||
            event.keyCode == KeyEvent.KEYCODE_SEARCH
        ) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !OverlayCoordinator.locked) {
                VoiceEngine.toggle(this)
            }
            return true
        }
        if (DpadKeys.isStaleRepeat(event)) return true
        // Stamped for the screens: Home's slide show must tell a deliberate Up from its own auto-advance.
        if (event.action == KeyEvent.ACTION_DOWN) ShellChrome.lastKeyAt = android.os.SystemClock.uptimeMillis()
        val dialog = TvDialogs.current
        // TV navigation owns Up/Down at the shell boundary. This avoids screen-local preview handlers
        // swallowing the only route between content and the top bar.
        if (!OverlayCoordinator.locked && dialog == null) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        FocusAudit.log(
                            "shell UP barFocused=${ShellChrome.barFocused} barDrawn=$barDrawn " +
                                "content=${ShellChrome.lastContentFocus != null}",
                        )
                        // Content moves up stop by stop first; only an Up nothing consumed falls through to the bar.
                        if (ShellChrome.barFocused) return super.dispatchKeyEvent(event)
                        if (super.dispatchKeyEvent(event)) return true
                        val toBar = barDrawn && ShellChrome.barFocus.tryFocus()
                        FocusAudit.log("shell UP unconsumed, moved to bar=$toBar")
                        if (toBar) return true
                        // Already offered to the view once. Falling through would dispatch the same
                        // DOWN again, moving focus twice on slower remotes.
                        return false
                    }

                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        FocusAudit.log(
                            "shell DOWN barFocused=${ShellChrome.barFocused} " +
                                "content=${ShellChrome.lastContentFocus != null}",
                        )
                        // A page that runs under the bar (Home's hero) may sit nowhere "below" a title
                        // geometrically, so a Down the bar did not consume returns to the last content stop.
                        if (ShellChrome.barFocused) {
                            if (super.dispatchKeyEvent(event)) return true
                            if (ShellChrome.lastContentFocus?.tryFocus() == true) return true
                            return false
                        }
                    }
                }
            }
        }
        // Menus use selection-driven keys; input and multi-choice dialogs keep Compose's native traversal.
        if (dialog != null) {
            if (event.action == KeyEvent.ACTION_DOWN &&
                TvDialogs.dispatchKey(event.keyCode)
            ) {
                return true
            }
            if (!DpadKeys.usesNativeDialogTraversal(dialog) && event.keyCode != KeyEvent.KEYCODE_BACK) return true
        }
        // Consume MENU before PhoneWindow turns it into the legacy options panel.
        // Player and focused-item handlers own it first; an unhandled press stays in context.
        if (event.keyCode == KeyEvent.KEYCODE_MENU) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !OverlayCoordinator.locked) {
                if (!PlayerRemote
                        .toggleActiveDeck()
                ) {
                    MenuKeyHub.tryHandle()
                }
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        // Before super, which runs ImmersiveModeController's resume callback that paints the bars from the theme.
        ThemeManager.refresh()
        super.onResume()
        ThemeAccessibility.install(this)
        PhoneKeys.sink = { ev -> runOnUiThread { dispatchKeyEvent(ev) } }
        // Invalidate the Watch Next cache whenever returning from a launched app.
        WatchNextRepository.invalidate()
        ChannelRepository.start(this)
        // CartelTV's own channel on the Android TV home screen (events on now + the league channels).
        HomeChannels.start(this)
        // On Android 15+ the boot path cannot start the game monitor, but a visible activity can.
        if (Build.VERSION.SDK_INT >= 35) {
            runCatching {
                LiveScoreMonitor.startIfFollowing(this)
            }
        }
    }

    override fun onStop() {
        // An open mic and recognizer must not outlive the screen.
        if (VoicePipeline.phase == VoicePhase.LISTENING) {
            VoiceEngine.stop()
        }
        PhoneKeys.sink = null
        super.onStop()
    }

    override fun onDestroy() {
        if (pkgReceiverRegistered) {
            runCatching { unregisterReceiver(pkgReceiver) }
            pkgReceiverRegistered = false
        }
        super.onDestroy()
    }

    private fun pushRoute(name: String) {
        if (blockingSurface()) return
        val r =
            when (name) {
                "live", "livetv" -> {
                    Route.LiveTv
                }

                "movies" -> {
                    Route.Movies
                }

                "vod", "providerVod" -> {
                    Route.ProviderVod
                }

                "series" -> {
                    Route.SeriesBrowse
                }

                "scores", "sports" -> {
                    Route.Scores
                }

                "weather" -> {
                    Route.Weather
                }

                "radar" -> {
                    WeatherDeepLink.radar = true
                    Route.Weather
                }

                "guide" -> {
                    Route.Guide
                }

                "addons" -> {
                    SettingsDeepLink.addons = true
                    Route.Settings
                }

                "rec", "recordings" -> {
                    SettingsDeepLink.recordings = true
                    Route.Settings
                }

                "youtube" -> {
                    Route.YouTube
                }

                "music", "youtubemusic" -> {
                    Route.YouTubeMusic
                }

                "search" -> {
                    Route.Search
                }

                "settings" -> {
                    Route.Settings
                }

                "recents" -> {
                    Route.Recents
                }

                "browser", "web" -> {
                    Route.Browser
                }

                else -> {
                    return
                }
            }
        // The link starts the stack over, so nothing opened on the old one may stay over the new route.
        OverlayCoordinator.closeTransient()
        Nav.resetTo(Route.Home)
        Nav.push(r)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        Nav.writeTo(outState)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        val message =
            when (requestCode) {
                AssistantRole.REQUEST_CODE -> {
                    AssistantRole.resultMessage(this, resultCode)
                }

                HomeRole.REQUEST_CODE -> {
                    HomeRole.resultMessage(this, resultCode)
                }

                else -> {
                    return
                }
            }
        TransientStatus.show(message)
        tick++
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        VoiceEngine.onPermissionResult(this, requestCode, grantResults)
        if (voiceStartPending) {
            voiceStartPending = false
            VoiceEngine.toggle(this)
        }
    }

    /**
     * Blocking surfaces (kids veil, profile picker, PIN gate) as they stand now. `OverlayCoordinator.locked`
     * is one composition late, and a cold start handles its intent before the first frame.
     */
    private fun blockingSurface(): Boolean =
        OverlayCoordinator.locked || Profiles.pickerShown || MoreTimeApproval.ask ||
            Profiles.evaluate(Profiles.active(), Calendar.getInstance()) != null

    private fun handleAssistIntent(i: Intent?) {
        val action = i?.action
        // Cartel is the default assist app: the remote mic button opens our own listening mic.
        if (action == Intent.ACTION_ASSIST || action == Intent.ACTION_VOICE_COMMAND) {
            if (!blockingSurface()) {
                // Android 11 denies mic access until the activity is resumed, and the assistant
                // session starts us from another app, so the cold path waits for onResume.
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    VoiceEngine.toggle(this)
                } else {
                    voiceStartPending = true
                }
            }
            return
        }
        val query =
            when (action) {
                "android.media.action.MEDIA_PLAY_FROM_SEARCH", Intent.ACTION_SEARCH -> i.getStringExtra(SearchManager.QUERY)
                Intent.ACTION_VIEW -> i.data?.takeIf { it.scheme == "carteltv" && it.host == "say" }?.getQueryParameter("q")
                else -> null
            }?.takeIf { it.isNotBlank() } ?: return
        if (blockingSurface()) return
        AppScope.io.launch {
            VoicePipeline.submit(
                applicationContext,
                query.take(300),
                searchFallback = true,
                external = true,
                browsable =
                    action == Intent.ACTION_VIEW,
            )
        }
    }

    /**
     * Self deep link from our published Watch Next rows: `carteltv://watch?ref=<local ref>`.
     * The ref is resolved against local recents only — any caller-supplied stream URL is ignored.
     * Unresolvable refs land on the Recents screen instead of failing. True when the intent was ours.
     */
    private fun handleWatchLink(i: Intent?): Boolean {
        val raw = i?.data?.toString() ?: return false
        val ref = WatchNextPublisher.refFromDeepLink(raw) ?: return false
        if (blockingSurface()) return true
        val entry = WatchNextPublisher.resolve(AppPreferences.watchHistory.recentEntries(), ref)
        if (entry != null) {
            AppLauncher.resume(this, entry.url, entry.title, ref)
        } else {
            Nav.resetTo(Route.Home)
            Nav.push(Route.Recents)
        }
        return true
    }

    /** The player asking for a title's detail page; read once, so a recreation does not push it again. */
    private fun handleOpenTitle(i: Intent?): Boolean {
        val id = i?.getStringExtra(EXTRA_OPEN_ID) ?: return false
        i.removeExtra(EXTRA_OPEN_ID)
        // A title page needs both halves of its ref. Without the media kind it can only fail to load, and its error
        // page would offer a retry that cannot succeed, so the request is dropped instead.
        val type = i.getStringExtra(EXTRA_OPEN_TYPE).orEmpty()
        if (blockingSurface() || type.isBlank() || id.isBlank()) return true
        // This activity is exported (it is the HOME surface), so these extras are input from any installed app, not
        // instructions from the player: only a media kind an add-on serves and a ref of that shape become a page.
        if (!OPEN_TYPE.matches(type) || !OPEN_ID.matches(id)) return true
        Nav.push(
            Route.Meta(
                type,
                id,
                i.getStringExtra(EXTRA_OPEN_NAME).orEmpty().take(OPEN_NAME_MAX),
                // The poster paints over the page, so only a web link of a URL's length is accepted as art.
                i.getStringExtra(EXTRA_OPEN_POSTER)
                    ?.takeIf { it.length <= OPEN_POSTER_MAX && (it.startsWith("https://") || it.startsWith("http://")) },
            ),
        )
        return true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAssistIntent(intent)
        if (handleWatchLink(intent) || handleOpenTitle(intent)) return
        val goto = intent.getStringExtra("goto")
        if (goto != null) {
            pushRoute(goto)
            return
        }
        // SingleTask HOME reset: pressing Home always dismisses transient overlays and returns to root Home.
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            OverlayCoordinator.closeTransient()
            MoreTimeApproval.ask = false
            Nav.resetTo(Route.Home)
            HomeReset.fire()
        }
    }

    companion object {
        private const val REQ_NOTIF = 50_001
        private const val EXTRA_OPEN_ID = "open_id"
        private const val EXTRA_OPEN_TYPE = "open_type"
        private const val EXTRA_OPEN_NAME = "open_name"
        private const val EXTRA_OPEN_POSTER = "open_poster"
        private const val OPEN_NAME_MAX = 200
        private const val OPEN_POSTER_MAX = 2048

        /** A media kind as add-ons tag them (movie, series, tv): one lowercase word, never markup or a path. */
        private val OPEN_TYPE = Regex("[a-z]{2,12}")

        /** A catalogue ref as the add-ons write them: `tt0903747`, `tmdb:movie:603`, `kitsu:123`. */
        private val OPEN_ID = Regex("[A-Za-z0-9:._~#/%-]{1,128}")

        fun titleIntent(
            context: Context,
            title: MetaSummary,
        ): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_ID, title.refId.removePrefix("stremio:"))
                .putExtra(EXTRA_OPEN_TYPE, title.type)
                .putExtra(EXTRA_OPEN_NAME, title.name)
                .putExtra(EXTRA_OPEN_POSTER, title.poster)
    }
}
