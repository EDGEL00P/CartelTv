package com.carteltv.tv.data.discovery

import androidx.annotation.StringRes
import com.carteltv.tv.R

/**
 * CartelTV's own first-party theme collections — ours, not an add-on's or Nuvio's. A theme is a named,
 * curated view over real TMDB metadata rendered as its own Section. It adds no media of its own; it only
 * arranges real titles, like Nuvio's vibe/mood rows, but the taxonomy and curation are ours.
 */
data class CollectionTheme(
    val key: String,
    @StringRes val title: Int,
    /** TMDB genre names to require (matched per media kind, case-insensitive); empty = no genre constraint. */
    val genreNames: List<String> = emptyList(),
    /** Extra raw TMDB discover query params, e.g. "&vote_average.gte=7.5&vote_count.gte=100". */
    val extraQuery: String = "",
    val sortBy: String = "popularity.desc",
)

object CollectionThemes {
    /** The house theme set. Genre names resolve against TMDB's real list per kind; unresolvable ones are dropped. */
    val THEMES: List<CollectionTheme> =
        listOf(
            CollectionTheme("feel-good", R.string.catalog_theme_feel_good, listOf("Comedy", "Family")),
            CollectionTheme("date-night", R.string.catalog_theme_date_night, listOf("Romance", "Comedy")),
            CollectionTheme("family-night", R.string.catalog_theme_family_night, listOf("Animation", "Family")),
            CollectionTheme("edge-of-seat", R.string.catalog_theme_edge_of_seat, listOf("Thriller", "Mystery")),
            CollectionTheme("slow-burn", R.string.catalog_theme_slow_burn, listOf("Drama", "Mystery")),
            CollectionTheme("action-night", R.string.catalog_theme_action_night, listOf("Action", "Adventure")),
            CollectionTheme("laugh", R.string.catalog_theme_laugh_out_loud, listOf("Comedy")),
            CollectionTheme("true-stories", R.string.catalog_theme_true_stories, listOf("Documentary")),
            CollectionTheme("other-world", R.string.catalog_theme_other_world, listOf("Science Fiction", "Fantasy")),
            CollectionTheme("after-dark", R.string.catalog_theme_after_dark, listOf("Horror")),
            CollectionTheme("whodunnit", R.string.catalog_theme_whodunnit, listOf("Crime", "Mystery")),
            CollectionTheme(
                key = "underrated",
                title = R.string.catalog_theme_underrated,
                extraQuery = "&vote_average.gte=7.5&vote_count.gte=100&popularity.lte=100",
                sortBy = "vote_average.desc",
            ),
        )
}
