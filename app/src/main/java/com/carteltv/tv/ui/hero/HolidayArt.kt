package com.carteltv.tv.ui.hero

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.carteltv.tv.R
import com.carteltv.tv.data.events.HolidayKind
import com.carteltv.tv.ui.components.edgeFade
import com.carteltv.tv.ui.theme.glamourAllowed

/** The photograph each holiday stands on (Unsplash License, see docs/photo-credits.md). Holidays that share a scene share the picture. */
internal fun holidayPhoto(kind: HolidayKind): Int = when (kind) {
    HolidayKind.CHRISTMAS -> R.drawable.hl_christmas
    HolidayKind.THANKSGIVING -> R.drawable.hl_thanksgiving
    HolidayKind.HALLOWEEN -> R.drawable.hl_halloween
    HolidayKind.NEW_YEAR, HolidayKind.NEW_YEARS_EVE, HolidayKind.NATIONAL_DAY -> R.drawable.hl_fireworks
    HolidayKind.LUNAR_NEW_YEAR -> R.drawable.theme_lunar_new_year
    HolidayKind.VALENTINE -> R.drawable.hl_valentine
    HolidayKind.ST_PATRICK -> R.drawable.hl_stpatrick
    HolidayKind.EASTER -> R.drawable.hl_easter
    HolidayKind.BONFIRE_NIGHT -> R.drawable.hl_bonfire
    HolidayKind.BOXING_DAY -> R.drawable.hl_boxing
    HolidayKind.REMEMBRANCE -> R.drawable.hl_poppy
}

/**
 * The opt-in glamour photograph for a holiday (Pexels License, see docs/photo-credits.md), cut to the Home widget.
 * Null keeps the scenic photo: Remembrance and national days are never glamourised.
 */
internal fun glamourPhoto(kind: HolidayKind): Int? = when (kind) {
    HolidayKind.CHRISTMAS -> R.drawable.hl_glam_christmas
    HolidayKind.BOXING_DAY -> R.drawable.hl_glam_boxing
    HolidayKind.NEW_YEAR, HolidayKind.NEW_YEARS_EVE -> R.drawable.hl_glam_newyear
    HolidayKind.LUNAR_NEW_YEAR -> R.drawable.hl_glam_lunar_new_year
    HolidayKind.EASTER -> R.drawable.hl_glam_easter
    HolidayKind.HALLOWEEN -> R.drawable.hl_glam_halloween
    HolidayKind.ST_PATRICK -> R.drawable.hl_glam_stpatrick
    HolidayKind.THANKSGIVING -> R.drawable.hl_glam_thanksgiving
    HolidayKind.VALENTINE -> R.drawable.hl_glam_valentine
    HolidayKind.BONFIRE_NIGHT -> R.drawable.hl_glam_bonfire
    HolidayKind.REMEMBRANCE, HolidayKind.NATIONAL_DAY -> null
}

/**
 * The holiday's photograph at full colour; only its foot is shaded, where the name and countdown sit. The glamour
 * files are cut to the widget, while the 16:9 scenic ones lean right, where their subject is.
 */
@Composable
internal fun HolidayBackdrop(kind: HolidayKind) {
    val glamour = glamourPhoto(kind)?.takeIf { glamourAllowed() }
    Box(Modifier.fillMaxSize().edgeFade(end = true).clipToBounds()) {
        Image(
            painterResource(glamour ?: holidayPhoto(kind)),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = if (glamour != null) Alignment.Center else ScenicSlice,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.42f to Color.Transparent, 0.68f to Color.Black.copy(alpha = 0.55f), 1f to Color.Black.copy(alpha = 0.86f)),
            ),
        )
    }
}

private val ScenicSlice = BiasAlignment(0.6f, -0.3f)
