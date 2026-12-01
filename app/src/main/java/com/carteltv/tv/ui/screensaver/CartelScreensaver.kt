package com.carteltv.tv.ui.screensaver

import android.service.dreams.DreamService
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.carteltv.tv.ui.theme.CartelTheme
import com.carteltv.tv.ui.theme.ThemeAccessibility

/**
 * The house screensaver. A DreamService is no LifecycleOwner, so it is its own: a ComposeView needs a lifecycle and
 * a saved-state registry in its view tree, and the dream's started and stopped calls drive both.
 */
class CartelScreensaver :
    DreamService(),
    LifecycleOwner,
    SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        // A dream starts fresh every time: there is no earlier state to restore.
        savedState.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        // The process can outlive a change to the system animation scale; the dream reads it again as it opens.
        ThemeAccessibility.install(this)
        val scene =
            ComposeView(this).apply {
                setViewTreeLifecycleOwner(this@CartelScreensaver)
                setViewTreeSavedStateRegistryOwner(this@CartelScreensaver)
                setContent { CartelTheme { ScreensaverScene() } }
            }
        setContentView(scene, FrameLayout.LayoutParams(-1, -1))
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    override fun onDreamingStopped() {
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        super.onDreamingStopped()
    }

    override fun onDestroy() {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }
}
