@file:UnstableApi

package com.carteltv.tv.engine.captions

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.carteltv.tv.R

/**
 * The look of text subtitles (SRT, WebVTT, TTML, CEA-608/708). Image subtitles (PGS, VobSub) and
 * libass-rendered ASS carry their own look and are not touched.
 *
 * The app owns this look, as the major streaming apps do: white text in the app's own sans (CTV Sans,
 * medium weight) over a soft drop shadow, with no box behind it, per published caption guidance (white
 * text, the lightest backing that stays legible). The system caption setting still decides whether
 * subtitles start on, their language and their size, but not their colours.
 */
object SubtitleLook {

    /** Shadow colour: near-black, so white text holds up on bright scenes without a box. */
    private const val SHADOW = 0xE6000000.toInt()

    @Volatile private var typeface: Typeface? = null

    /** Styles [view] at [scale] times the default text size. */
    fun apply(view: SubtitleView, scale: Float) {
        view.setStyle(
            CaptionStyleCompat(
                Color.WHITE,
                Color.TRANSPARENT,
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                SHADOW,
                typeface(view.context),
            ),
        )
        view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * scale)
    }

    /** CTV Sans at the text optical size; bold spans pick the 700 cut instead of a synthetic bold. */
    private fun typeface(context: Context): Typeface =
        typeface ?: run {
            val res = context.applicationContext.resources
            fun cut(weight: Int): Font =
                Font.Builder(res, R.font.sans_flex)
                    .setWeight(weight)
                    .setFontVariationSettings("'wght' $weight, 'opsz' 18")
                    .build()
            Typeface.CustomFallbackBuilder(FontFamily.Builder(cut(500)).addFont(cut(700)).build())
                .setStyle(FontStyle(500, FontStyle.FONT_SLANT_UPRIGHT))
                .setSystemFallback("sans-serif")
                .build()
        }.also { typeface = it }
}
