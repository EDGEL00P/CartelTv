package com.carteltv.tv.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** System accessibility settings the theme follows, read once at startup: call [install] from Application.onCreate. */
object ThemeAccessibility {
    var systemAnimationsRemoved: Boolean by mutableStateOf(false)

    fun install(context: Context) {
        systemAnimationsRemoved = animatorScaleDisabled(context)
    }

    /** ANIMATOR_DURATION_SCALE == 0: the user asked for no motion system-wide. */
    private fun animatorScaleDisabled(context: Context): Boolean =
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
}
