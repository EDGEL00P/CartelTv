package com.carteltv.tv.data.discovery

import java.util.Locale

/**
 * A title's score out of ten. It names no source: IPTV panels do not say whose score they carry, and add-ons
 * fill Stremio's `imdbRating` with TMDB votes as readily as IMDb's.
 */
@JvmInline
value class Rating private constructor(val value: Double) {
    /** "7.4": one decimal, always a dot, whatever the device's locale. What a saved entry or a meta keeps. */
    val figure: String get() = String.format(Locale.ROOT, "%.1f", value)

    /** "7.4/10", as a card or a title page shows it. */
    val label: String get() = "$figure/10"

    companion object {
        /** A score from a number; null when nobody rated the title (sources send 0 for that). */
        fun of(score: Double?): Rating? = score?.takeIf { it > 0 && it <= 10 }?.let(::Rating)

        /** A score from a listing's text ("7.44", "7,4"); null when it is blank, zero or not a number. */
        fun parse(raw: String?): Rating? = of(raw?.trim()?.replace(',', '.')?.toDoubleOrNull())
    }
}
