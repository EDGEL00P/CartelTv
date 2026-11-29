package com.carteltv.tv.ui.catalog

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.carteltv.tv.R

/** What Discover lists. */
internal enum class CatalogMedia(
    @StringRes val label: Int,
) {
    MIXED(R.string.discover_media_all),
    MOVIES(R.string.discover_media_movies),
    SHOWS(R.string.discover_media_shows),
}

/**
 * The On Demand browse's sort and genre, shared with the top bar: they open beneath the On Demand title after its
 * sections instead of taking rows of the page, so the catalog starts with the billboard.
 */
internal object CatalogNav {
    data class Filter(
        val genre: String? = null,
        val sort: CatalogSort = CatalogSort.NEWEST,
        val media: CatalogMedia = CatalogMedia.MIXED,
    )

    /** Discover's catalog name: it picks a media kind where Movies and Shows pick a sort. */
    const val DISCOVER = "discover"

    /** The catalog on screen ("movie", "series" or [DISCOVER]), or null when no browse page is showing. */
    var active by mutableStateOf<String?>(null)

    /** The genres the catalog on screen offers. The page publishes them; the bar lists them. */
    var genres by mutableStateOf<List<String>>(emptyList())

    /** The page's Surprise me pick, or null while no browse page can offer one. The bar shows the row only then. */
    var surprise: (() -> Unit)? by mutableStateOf(null)

    /** Each catalog keeps its own pick, so a Movies genre never empties the Shows page. */
    var filters by mutableStateOf<Map<String, Filter>>(emptyMap())

    fun filterFor(catalog: String): Filter = filters[catalog] ?: Filter()

    fun update(
        catalog: String,
        change: (Filter) -> Filter,
    ) {
        filters = filters + (catalog to change(filterFor(catalog)))
    }
}
