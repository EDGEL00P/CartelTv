package com.carteltv.tv.system

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.Window
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.carteltv.tv.ui.theme.ThemeManager

/**
 * ImmersionMarshal — one law for every activity in the court:
 * lean-back sticky immersion. Invoked from CartelApp's
 * activity-lifecycle callbacks, so all seven hosts (and any
 * future screen) obey without per-activity boilerplate.
 *
 * Why: the fullscreen theme only hides the bar at inflation;
 * dialogs, overscroll top-glows and dream exits re-summon it,
 * and on pre-14 TVs it then STAYS. Re-asserting at onResume
 * pins it. Behavior flags are also set defensively so the
 * bar cannot linger during transition frames.
 */
object ImmersiveModeController : Application.ActivityLifecycleCallbacks {

    /** Visible-activity count — LiveScoreMonitor silences score alerts while > 0. */
    @Volatile var anyVisible: Boolean = false; private set
    private var visibleCount = 0

    override fun onActivityResumed(activity: Activity) {
        val window = activity.window
        WindowCompat.setDecorFitsSystemWindows(window, true)
        val controller = WindowInsetsControllerCompat(window, window.decorView)

        // Sticky immersive: swipe/summons collapse again automatically
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars())
        paintBars(window, controller)
    }

    /** The bars wear the theme on screen; a light bar gets dark icons. */
    private fun paintBars(
        window: Window,
        controller: WindowInsetsControllerCompat,
    ) {
        val palette = ThemeManager.current.palette
        // The bar colours only draw on API 30-34: targetSdk 36 makes every window edge-to-edge on 35 and up.
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = palette.statusBar.toArgb()
            window.navigationBarColor = palette.navigationBar.toArgb()
        }
        controller.isAppearanceLightStatusBars = palette.statusBar.luminance() > LIGHT_BAR_LUMINANCE
        controller.isAppearanceLightNavigationBars = palette.navigationBar.luminance() > LIGHT_BAR_LUMINANCE
    }

    private const val LIGHT_BAR_LUMINANCE = 0.5f

    /* no-op observers — the law only needs resume (plus the visibility
       counter LiveScoreMonitor uses for its "quiet while app is open" law) */
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityStarted(activity: Activity) {
        synchronized(this) { visibleCount++; anyVisible = true }
    }
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {
        synchronized(this) {
            if (visibleCount > 0) visibleCount--
            anyVisible = visibleCount > 0
        }
    }
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
