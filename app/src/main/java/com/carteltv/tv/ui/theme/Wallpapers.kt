package com.carteltv.tv.ui.theme

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.Profiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** A scene photo dresses every theme; a glamour photo is a model dressed for it, shown only when the viewer opts in. */
enum class WallpaperKind(
    val folder: String,
) {
    SCENE("scene"),
    GLAMOUR("glamour"),
}

enum class WallpaperOrder(
    @param:StringRes val label: Int,
) {
    SHUFFLE(R.string.wallpaper_order_shuffle),
    IN_ORDER(R.string.wallpaper_order_in_order),
}

/**
 * Every theme's photos: the bundled set in `assets/wallpapers/<theme id>/<kind>/`, then any the viewer has copied to
 * the same layout under the app's external files folder (adb push works there without a storage permission).
 * Files are listed once at start and on a rescan; Coil reads them only when one is on screen.
 */
object WallpaperLibrary {
    private const val ROOT = "wallpapers"
    private val photoExtensions = setOf("jpg", "jpeg", "png", "webp")

    private var photos by mutableStateOf(emptyMap<Pair<SeasonalTheme, WallpaperKind>, List<String>>())

    /** Where local packs go, or null when external storage is unavailable. */
    var localFolder: File? by mutableStateOf(null)
        private set

    var localCount by mutableIntStateOf(0)
        private set

    fun photos(
        theme: SeasonalTheme,
        kind: WallpaperKind,
    ): List<String> = photos[theme to kind].orEmpty()

    suspend fun scan(context: Context) {
        val local = context.getExternalFilesDir(null)?.resolve(ROOT)
        var added = 0
        val found =
            withContext(Dispatchers.IO) {
                local?.let(::layOut)
                SeasonalTheme.entries
                    .flatMap { theme -> WallpaperKind.entries.map { kind -> theme to kind } }
                    .associateWith { (theme, kind) ->
                        val own = local?.let { localIn(it, theme, kind) }.orEmpty()
                        added += own.size
                        bundled(context, theme, kind) + own
                    }
            }
        photos = found
        localFolder = local
        localCount = added
    }

    /** Deletes every photo the viewer added and keeps the empty folders, so the layout to copy into stays visible. */
    suspend fun removeLocal(context: Context) {
        withContext(Dispatchers.IO) {
            context.getExternalFilesDir(null)?.resolve(ROOT)?.walkBottomUp()?.filter { it.isFile }?.forEach(File::delete)
        }
        scan(context)
    }

    private fun bundled(
        context: Context,
        theme: SeasonalTheme,
        kind: WallpaperKind,
    ): List<String> {
        val folder = "$ROOT/${theme.wallpaperFolder}/${kind.folder}"
        return context.assets.list(folder).orEmpty().filter(::isPhoto).sorted().map { "$ASSET_PREFIX$folder/$it" }
    }

    private fun localIn(
        root: File,
        theme: SeasonalTheme,
        kind: WallpaperKind,
    ): List<String> =
        root.resolve("${theme.wallpaperFolder}/${kind.folder}")
            .listFiles { file -> file.isFile && isPhoto(file.name) }
            .orEmpty()
            .sortedBy { it.name }
            .map { Uri.fromFile(it).toString() }

    private fun layOut(root: File) {
        SeasonalTheme.entries.forEach { theme -> WallpaperKind.entries.forEach { root.resolve("${theme.wallpaperFolder}/${it.folder}").mkdirs() } }
    }

    private fun isPhoto(name: String) = name.substringAfterLast('.', "").lowercase() in photoExtensions

    private const val ASSET_PREFIX = "file:///android_asset/"
}

/** SharedPreferences is not observable, so the toggle bumps this to redraw the backdrops. */
private val glamourRevision = mutableIntStateOf(0)

internal fun setGlamourPhotos(on: Boolean) {
    AppPreferences.launcher.glamourHolidayPhotos = on
    glamourRevision.intValue++
}

/** Glamour photos need the setting on and never show on a restricted profile. */
internal fun glamourAllowed(): Boolean {
    glamourRevision.intValue
    return AppPreferences.launcher.glamourHolidayPhotos && Profiles.active()?.kids != true
}
