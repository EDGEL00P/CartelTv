package com.carteltv.tv.ui.theme

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.Profiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * The photograph behind every screen. A scrim in the scheme's ground colour keeps the left side, the header and the foot
 * dark for content. With glamour photos on (never on a kids profile) the photo is a model dressed for the season or
 * holiday instead of a scene.
 */

private class ThemePhotos(
    @DrawableRes val day: Int,
    @DrawableRes val night: Int,
    @DrawableRes val glamour: Int,
)

private fun holidayPhotos(
    @DrawableRes scene: Int,
    @DrawableRes glamour: Int,
) = ThemePhotos(scene, scene, glamour)

private val themePhotos = mapOf(
    BroadcastThemes.SPRING.id to ThemePhotos(R.drawable.theme_spring_day, R.drawable.theme_spring_night, R.drawable.theme_spring_glam),
    BroadcastThemes.SUMMER.id to ThemePhotos(R.drawable.theme_summer_day, R.drawable.theme_summer_night, R.drawable.theme_summer_glam),
    BroadcastThemes.AUTUMN.id to ThemePhotos(R.drawable.theme_autumn_day, R.drawable.theme_autumn_night, R.drawable.theme_autumn_glam),
    BroadcastThemes.WINTER.id to ThemePhotos(R.drawable.theme_winter_day, R.drawable.theme_winter_night, R.drawable.theme_winter_glam),
    BroadcastThemes.LUNAR_NEW_YEAR.id to holidayPhotos(R.drawable.theme_lunar_new_year, R.drawable.theme_lunar_new_year_glam),
    BroadcastThemes.VALENTINES.id to holidayPhotos(R.drawable.theme_valentines, R.drawable.theme_valentines_glam),
    BroadcastThemes.ST_PATRICKS.id to holidayPhotos(R.drawable.theme_st_patricks, R.drawable.theme_st_patricks_glam),
    BroadcastThemes.EASTER.id to holidayPhotos(R.drawable.theme_easter, R.drawable.theme_easter_glam),
    BroadcastThemes.HALLOWEEN.id to holidayPhotos(R.drawable.theme_halloween, R.drawable.theme_halloween_glam),
    BroadcastThemes.THANKSGIVING.id to holidayPhotos(R.drawable.theme_thanksgiving, R.drawable.theme_thanksgiving_glam),
    BroadcastThemes.CHRISTMAS.id to holidayPhotos(R.drawable.theme_christmas, R.drawable.theme_christmas_glam),
    BroadcastThemes.FIREWORKS.id to holidayPhotos(R.drawable.theme_fireworks, R.drawable.theme_fireworks_glam),
)

/** SharedPreferences is not observable, so the toggle bumps this to redraw the backdrops. */
private val glamourRevision = mutableIntStateOf(0)

internal fun setGlamourPhotos(on: Boolean) {
    AppPreferences.glamourHolidayPhotos = on
    glamourRevision.intValue++
}

/** Glamour photos need the setting on and never show on a restricted profile. Holiday art asks here too. */
internal fun glamourAllowed(): Boolean {
    glamourRevision.intValue
    return AppPreferences.glamourHolidayPhotos && Profiles.active()?.kids != true
}

/**
 * The scheme's photo, filling [modifier]'s bounds.
 * [card] is the picker's small preview: a quarter-size decode and no stage scrim.
 * [photoModifier] moves the photo alone; the scrim over it stays put.
 */
@Composable
fun ThemeAmbience(theme: BroadcastTheme, modifier: Modifier = Modifier, card: Boolean = false, photoModifier: Modifier = Modifier) {
    val photos = themePhotos.getValue(theme.id)
    val glamour = glamourAllowed()
    val res = when {
        glamour -> photos.glamour
        theme.isDay -> photos.day
        else -> photos.night
    }
    val photo = rememberThemePhoto(res, sample = if (card) 4 else 1)
    if (!card) {
        LaunchedEffect(res) {
            BroadcastThemes.matchPhoto(theme.id, withContext(Dispatchers.Default) { leadingColor(photo.thumbnailPixels()) })
        }
    }
    val stage = theme.canvasPrimary
    // A glamour photo is one shot for both times of day, so night turns it down.
    val dim = if (glamour && !theme.isDay) NIGHT_DIM else null
    Box(modifier) {
        Canvas(Modifier.fillMaxSize().then(photoModifier)) { drawCover(photo, dim) }
        Canvas(Modifier.fillMaxSize()) {
            if (!card) {
                drawRect(Brush.horizontalGradient(0f to stage.copy(alpha = 0.92f), 0.45f to stage.copy(alpha = 0.66f), 1f to stage.copy(alpha = 0.36f)))
                drawRect(Brush.verticalGradient(0f to stage.copy(alpha = 0.62f), 0.22f to Color.Transparent, 0.6f to Color.Transparent, 1f to stage.copy(alpha = 0.85f)))
            }
            stageLight(theme.accentPrimary)
        }
    }
}

private val NIGHT_DIM = ColorFilter.tint(Color.Black.copy(alpha = 0.35f), BlendMode.SrcAtop)

/*
 * The look's accent lights the stage from under the content: an additive glow rising from the foot on the left, its
 * centre off screen so only the falloff shows. The strength is a ceiling, not a taste setting: the accents are picked
 * at a lightness where 0.30 still leaves accentBright text 4.5:1 and an accent fill readable where the first rail
 * sits. Above it, accent marks sink into their own glow. A second light on the photo side was tried and read as haze.
 */
private const val STAGE_LIGHT = 0.30f

private fun DrawScope.stageLight(accent: Color) {
    drawRect(
        Brush.radialGradient(
            0f to accent.copy(alpha = STAGE_LIGHT),
            0.5f to accent.copy(alpha = STAGE_LIGHT * 0.35f),
            1f to Color.Transparent,
            center = Offset(size.width * 0.08f, size.height * 1.10f),
            radius = size.width * 0.80f,
        ),
        blendMode = BlendMode.Plus,
    )
}

/** Decoded photos, shared by every screen's backdrop so a navigation never decodes the same JPEG twice. */
private val photoCache = object : LruCache<Long, ImageBitmap>(PHOTO_CACHE_BYTES) {
    override fun sizeOf(key: Long, value: ImageBitmap): Int = value.width * value.height * 4
}

@Composable
private fun rememberThemePhoto(@DrawableRes res: Int, sample: Int): ImageBitmap {
    val resources = LocalContext.current.resources
    return remember(res, sample) { cachedPhoto(resources, res, sample) }
}

private fun cachedPhoto(resources: Resources, @DrawableRes res: Int, sample: Int): ImageBitmap {
    val key = (res.toLong() shl 8) or sample.toLong()
    photoCache.get(key)?.let { return it }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeResource(resources, res, options).asImageBitmap().also { photoCache.put(key, it) }
}

/** The photo shrunk to about a thousand pixels, enough to read its leading colour. */
private fun ImageBitmap.thumbnailPixels(): IntArray {
    val small = Bitmap.createScaledBitmap(asAndroidBitmap(), THUMB_WIDTH, THUMB_HEIGHT, true)
    return IntArray(THUMB_WIDTH * THUMB_HEIGHT).also { small.getPixels(it, 0, THUMB_WIDTH, 0, 0, THUMB_WIDTH, THUMB_HEIGHT) }
}

private const val THUMB_WIDTH = 48
private const val THUMB_HEIGHT = 27

/** The photo scaled to cover, anchored right: the files are cut with the subject on the right, clear of content. */
private fun DrawScope.drawCover(photo: ImageBitmap, filter: ColorFilter?) {
    val scale = max(size.width / photo.width, size.height / photo.height)
    val srcWidth = (size.width / scale).roundToInt().coerceIn(1, photo.width)
    val srcHeight = (size.height / scale).roundToInt().coerceIn(1, photo.height)
    drawImage(
        photo,
        srcOffset = IntOffset(photo.width - srcWidth, (photo.height - srcHeight) / 2),
        srcSize = IntSize(srcWidth, srcHeight),
        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        colorFilter = filter,
        filterQuality = FilterQuality.Medium,
    )
}

/** One full-screen photo plus a quarter-size preview for every picker card. */
private const val PHOTO_CACHE_BYTES = 24 * 1024 * 1024
