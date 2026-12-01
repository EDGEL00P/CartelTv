package com.carteltv.tv.ui.hero

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.carteltv.tv.R
import com.carteltv.tv.data.events.HolidayKind
import com.carteltv.tv.ui.components.edgeFade
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.glamourAllowed

/** The photograph each holiday stands on (Unsplash License, see docs/photo-credits.md), cut to the widget's 2.24:1. */
internal fun holidayPhoto(kind: HolidayKind): Int =
    when (kind) {
        HolidayKind.NEW_YEAR -> R.drawable.hl_new_year
        HolidayKind.LUNAR_NEW_YEAR -> R.drawable.hl_lunar_new_year
        HolidayKind.VALENTINE -> R.drawable.hl_valentine
        HolidayKind.ST_PATRICK -> R.drawable.hl_st_patrick
        HolidayKind.EASTER -> R.drawable.hl_easter
        HolidayKind.NATIONAL_DAY -> R.drawable.hl_national_day
        HolidayKind.HALLOWEEN -> R.drawable.hl_halloween
        HolidayKind.THANKSGIVING -> R.drawable.hl_thanksgiving
        HolidayKind.CHRISTMAS -> R.drawable.hl_christmas
        HolidayKind.NEW_YEARS_EVE -> R.drawable.hl_new_years_eve
        HolidayKind.BONFIRE_NIGHT -> R.drawable.hl_bonfire_night
        HolidayKind.BOXING_DAY -> R.drawable.hl_boxing_day
        HolidayKind.REMEMBRANCE -> R.drawable.hl_remembrance
    }

/** The model dressed for the holiday (Pexels License, see docs/photo-credits.md); null where the day has none. */
private fun glamourPhoto(kind: HolidayKind): Int? =
    when (kind) {
        HolidayKind.NEW_YEAR -> R.drawable.hl_glam_new_year

        HolidayKind.VALENTINE -> R.drawable.hl_glam_valentine

        HolidayKind.ST_PATRICK -> R.drawable.hl_glam_st_patrick

        HolidayKind.EASTER -> R.drawable.hl_glam_easter

        HolidayKind.HALLOWEEN -> R.drawable.hl_glam_halloween

        HolidayKind.CHRISTMAS -> R.drawable.hl_glam_christmas

        HolidayKind.NEW_YEARS_EVE -> R.drawable.hl_glam_new_years_eve

        HolidayKind.BONFIRE_NIGHT -> R.drawable.hl_glam_bonfire_night

        HolidayKind.BOXING_DAY -> R.drawable.hl_glam_boxing_day

        HolidayKind.LUNAR_NEW_YEAR -> R.drawable.hl_glam_lunar_new_year

        HolidayKind.NATIONAL_DAY,
        HolidayKind.THANKSGIVING,
        HolidayKind.REMEMBRANCE,
        -> null
    }

/**
 * The same model shots over the network: the full frame, not the one fixed 2.24:1 strip, so the widget crops
 * what it needs at its own size and stays sharp on a 4K panel. Coil keeps them in its disk and memory caches,
 * and the bundled file above is the placeholder and the offline fallback, so a feed outage never bares the band.
 */
private fun glamourArt(kind: HolidayKind): String? =
    when (kind) {
        HolidayKind.NEW_YEAR -> pexels(5454902)

        HolidayKind.VALENTINE -> pexels(12995317)

        HolidayKind.ST_PATRICK -> pexels(15854447)

        HolidayKind.EASTER -> pexels(6554175)

        HolidayKind.HALLOWEEN -> pexels(40225378)

        HolidayKind.CHRISTMAS -> pexels(6243427)

        HolidayKind.NEW_YEARS_EVE -> pexels(6405831)

        HolidayKind.BONFIRE_NIGHT -> pexels(29289732)

        HolidayKind.BOXING_DAY -> pexels(1128258)

        HolidayKind.LUNAR_NEW_YEAR -> pexels(30534182)

        HolidayKind.NATIONAL_DAY,
        HolidayKind.THANKSGIVING,
        HolidayKind.REMEMBRANCE,
        -> null
    }

private fun pexels(photo: Int) = "https://images.pexels.com/photos/$photo/pexels-photo-$photo.jpeg?auto=compress&cs=tinysrgb&w=1920"

/** The holiday's photograph at full colour. [footShade] shades the foot where on-photo copy sits; the
 *  banner draws with `footShade = false`, the photograph exactly as authored. */
@Composable
internal fun HolidayBackdrop(
    kind: HolidayKind,
    footShade: Boolean = true,
) {
    val context = LocalContext.current
    val glamour = glamourAllowed()
    val art = if (glamour) glamourArt(kind) else null
    val fallback = if (glamour) glamourPhoto(kind) ?: holidayPhoto(kind) else holidayPhoto(kind)
    val request =
        remember(context, art, kind, glamour) {
            art?.let {
                ImageRequest
                    .Builder(context)
                    .data(it)
                    // Keyed by holiday and set, so a slide that comes back round reads from memory in one
                    // frame instead of re-fetching while Coil revalidates the network copy.
                    .memoryCacheKey("holiday:${kind.name}:${if (glamour) "glamour" else "scene"}")
                    .crossfade(ThemeSpec.Motion.DUR_SLOW)
                    .build()
            }
        }
    Box(Modifier.fillMaxSize().edgeFade(end = true).clipToBounds()) {
        // The band is far wider than the photographs, so the crop window is a vertical slice of them;
        // bias it toward the top, where the faces live, and keep the subject to the right of the frame.
        val bias = BiasAlignment(1f, 0.30f)
        // The bundled frame paints at once and stays as the fallback under the network copy, so a slow or
        // failed fetch never bares the band.
        AsyncImage(
            model = fallback,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = bias,
            modifier = Modifier.fillMaxSize(),
        )
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = bias,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (footShade) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.42f to Color.Transparent,
                        0.68f to Color.Black.copy(alpha = 0.55f),
                        1f to Color.Black.copy(alpha = 0.86f),
                    ),
                ),
            )
        }
    }
}
