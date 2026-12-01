package com.carteltv.tv.data.preferences

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.carteltv.tv.ui.theme.LabourDay
import com.carteltv.tv.ui.theme.SeasonalTheme
import com.carteltv.tv.ui.theme.WallpaperOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** What the viewer chose: the calendar's theme, or one theme held until automatic switching is turned back on. */
data class SeasonalThemeSettings(
    val auto: Boolean = true,
    val manual: SeasonalTheme = SeasonalTheme.EVERGREEN,
    val order: WallpaperOrder = WallpaperOrder.SHUFFLE,
    val labourDay: LabourDay = LabourDay.DEFAULT,
)

// A corrupt file is replaced with the defaults: the theme is a preference, not data worth failing launch over.
private val Context.seasonalThemeDataStore by preferencesDataStore(
    name = "seasonal_theme",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

object SeasonalThemePreferences {
    private val autoSwitch = booleanPreferencesKey("auto_switch")
    private val manualTheme = stringPreferencesKey("manual_theme")
    private val wallpaperOrder = stringPreferencesKey("wallpaper_order")
    private val labourDay = stringPreferencesKey("labour_day")

    private val defaults = SeasonalThemeSettings()

    fun settings(context: Context): Flow<SeasonalThemeSettings> =
        store(context)
            .data
            .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map { it.toSettings() }

    /** Holds [theme] and turns automatic switching off in the same write, so the two never disagree. */
    suspend fun hold(
        context: Context,
        theme: SeasonalTheme,
    ) {
        store(context).edit {
            it[manualTheme] = theme.id
            it[autoSwitch] = false
        }
    }

    suspend fun setAuto(
        context: Context,
        on: Boolean,
    ) {
        store(context).edit { it[autoSwitch] = on }
    }

    suspend fun setOrder(
        context: Context,
        order: WallpaperOrder,
    ) {
        store(context).edit { it[wallpaperOrder] = order.name }
    }

    suspend fun setLabourDay(
        context: Context,
        day: LabourDay,
    ) {
        store(context).edit { it[labourDay] = day.name }
    }

    private fun store(context: Context) = context.applicationContext.seasonalThemeDataStore

    private fun Preferences.toSettings() =
        SeasonalThemeSettings(
            auto = this[autoSwitch] ?: defaults.auto,
            manual = SeasonalTheme.fromId(this[manualTheme]) ?: defaults.manual,
            order = WallpaperOrder.entries.firstOrNull { it.name == this[wallpaperOrder] } ?: defaults.order,
            labourDay = LabourDay.entries.firstOrNull { it.name == this[labourDay] } ?: defaults.labourDay,
        )
}
