package com.carteltv.tv.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade

/** Where a theme's ambience is drawn: behind a whole screen, as a settings thumbnail, or as the banner's clean photo. */
enum class AmbienceStyle {
    /** A Stage's fallback art: the photo, the neutral knockout and the stage veils. No blur, no glass. */
    STAGE,

    /** A preview: the photo and the theme's overlay, nothing else, decoded at the card's size. */
    CARD,

    /** The banner: the photograph exactly as authored - no overlay, no veils. */
    PHOTO,
}

/**
 * A theme's wallpaper filling [modifier]'s bounds. The photos are cut with the subject on the right, so the left,
 * where content sits, gets the theme's veils: a neutral knockout, then stage gradients that keep the left, the header
 * and the foot readable. The photograph is never blurred; art is the only thing allowed to sit behind content.
 * [photoModifier] moves the photo alone; the veils over it stay put.
 */
@Composable
fun ThemeAmbience(
    theme: SeasonalTheme,
    modifier: Modifier = Modifier,
    style: AmbienceStyle = AmbienceStyle.STAGE,
    photoModifier: Modifier = Modifier,
) {
    // The stage ambience follows the live roles, so the day presentation carries the whole ground; the settings
    // thumbnail keeps the theme's canonical presentation, stable whatever the hour.
    val stage = if (style == AmbienceStyle.STAGE) ThemeManager.currentRoles.stage else theme.roles.stage
    val photo = ThemeManager.wallpaper(theme)
    if (style == AmbienceStyle.PHOTO) {
        if (photo != null) {
            Box(modifier) {
                Box(Modifier.fillMaxSize().then(photoModifier)) {
                    Wallpaper(photo, style)
                }
            }
        }
        return
    }
    Box(modifier.background(stage)) {
        if (photo != null) {
            Box(Modifier.fillMaxSize().then(photoModifier)) {
                Wallpaper(photo, style)
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            // A neutral knockout first: whatever photograph the slot holds - gold ballroom, blue ocean -
            // the ground stays charcoal and colour comes only from artwork and the theme's accents.
            // Warm overlays over warm photos is how a screen turns brown. No theme tint goes over the
            // photo: the viewer asked for the wallpaper clean, and the knockout plus the stage veils
            // already hold the ground for text and cards.
            drawRect(NeutralPrimitives.stageBottom.copy(alpha = 0.42f))
            if (style == AmbienceStyle.STAGE) {
                // The photo lives in the upper right; the content side and the foot anchor to near-opaque
                // stage, so whatever photograph the slot holds, text and cards sit on a reliable dark ground.
                drawRect(
                    Brush.horizontalGradient(
                        0f to stage.copy(alpha = 0.88f),
                        0.55f to stage.copy(alpha = 0.52f),
                        1f to Color.Transparent,
                    ),
                )
                drawRect(
                    Brush.verticalGradient(
                        0f to stage.copy(alpha = 0.42f),
                        0.24f to Color.Transparent,
                        0.55f to Color.Transparent,
                        1f to stage.copy(alpha = 0.88f),
                    ),
                )
            }
        }
    }
}

/**
 * The photo itself. While the next one loads, the last one stays up as the placeholder and the new one crossfades
 * over it, so a slot change never flashes the bare stage.
 */
@Composable
private fun Wallpaper(
    photo: String,
    style: AmbienceStyle,
) {
    var shown by remember { mutableStateOf<String?>(null) }
    AsyncImage(
        model =
            ImageRequest
                .Builder(LocalContext.current)
                .data(photo)
                .memoryCacheKey(cacheKey(style, photo))
                .placeholderMemoryCacheKey(shown?.let { cacheKey(style, it) })
                .crossfade(ThemeSpec.Motion.DUR_SLOW)
                .build(),
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        onSuccess = { shown = photo },
        alignment = Alignment.CenterEnd,
        contentScale = ContentScale.Crop,
    )
}

private fun cacheKey(
    style: AmbienceStyle,
    photo: String,
) = "$WALLPAPER_KEY:${style.name}:$photo"

private const val WALLPAPER_KEY = "wallpaper"
