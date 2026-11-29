package com.carteltv.tv.ui.catalog
import androidx.annotation.StringRes
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.CollectionThemes
import com.carteltv.tv.data.discovery.DiscoveryFeeds
import com.carteltv.tv.data.stremio.StremioAddons
import com.carteltv.tv.data.stremio.StremioClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

private const val MAX_ROWS = 12
private const val MAX_CATALOG_ITEMS = 100
private const val MAX_CATALOG_PAGES = 10

internal data class CatalogRow(
    val title: String,
    val items: List<StremioClient.Metum>,
    /** First-party rails name themselves from resources; add-on and shelf rails carry their source's [title]. */
    @StringRes val titleRes: Int? = null,
)

/** One row per installed-add-on catalog of [type] that needs no required extra (e.g. search). */
internal suspend fun loadCatalogRows(
    type: String,
    maxRows: Int = MAX_ROWS,
): List<CatalogRow> = loadCatalogRows(StremioAddons.refresh(), type, maxRows)

internal suspend fun loadCatalogRows(
    addons: List<StremioAddons.Loaded>,
    type: String,
    maxRows: Int = MAX_ROWS,
): List<CatalogRow> {
    val label = if (type == "series") "Series" else "Movies"
    val rows =
        coroutineScope {
            catalogSources(addons, type)
                .flatMap { (addon, decls) ->
                    decls
                        .map { cd ->
                            async {
                                val items = addon.catalogItems(type, cd.id)
                                val base = (cd.name ?: cd.id).trim()
                                val title = if (base.contains(label, ignoreCase = true)) base else "$base $label"
                                CatalogRow(title, items)
                            }
                        }
                }.take(maxRows)
                .awaitAll()
        }
    return mergeCatalogRows(rows)
}

/**
 * The house's own content Sections: trending, popular, top rated, coming soon and in cinemas, fed by real TMDB
 * metadata. One rail per feed; the page's media kind picks the movie or series leg of each.
 */
internal suspend fun loadContentRows(
    apiKey: String,
    media: String,
): List<CatalogRow> =
    DiscoveryFeeds.content(apiKey, media).map { row ->
        CatalogRow("", row.cards.map { c -> tmdbMetum(media, c) }, row.titleRes)
    }

/** Every TMDB genre for the media kind ("movie"/"tv") as its own first-party rail; empty feeds drop silently. */
internal suspend fun loadGenreRows(
    apiKey: String,
    kind: String,
    genres: List<DiscoveryFeeds.Genre>,
): List<CatalogRow> =
    genres.mapNotNull { genre ->
        val cards = suspendRunCatching { DiscoveryFeeds.discover(apiKey, kind, genre.id) }.getOrDefault(emptyList())
        if (cards.isEmpty()) null else CatalogRow(genre.name, cards.map { c -> tmdbMetum(kind, c) })
    }

/** CartelTV's own theme Sections, resolved against TMDB's real per-kind genres; unresolvable themes drop silently. */
internal suspend fun loadThemeRows(
    apiKey: String,
    kind: String,
    genres: List<DiscoveryFeeds.Genre>,
): List<CatalogRow> =
    CollectionThemes.THEMES.mapNotNull { theme ->
        val ids = theme.genreNames.mapNotNull { name -> matchGenre(genres, name) }
        if (theme.genreNames.isNotEmpty() && ids.isEmpty()) return@mapNotNull null
        val query =
            buildString {
                append("discover/").append(kind).append("?sort_by=").append(theme.sortBy)
                if (ids.isNotEmpty()) append("&with_genres=").append(ids.joinToString("|"))
                append(theme.extraQuery)
            }
        val cards = DiscoveryFeeds.path(apiKey, query)
        if (cards.isEmpty()) null else CatalogRow(theme.key, cards.map { c -> tmdbMetum(kind, c) }, theme.title)
    }

private fun matchGenre(
    genres: List<DiscoveryFeeds.Genre>,
    name: String,
): Int? =
    genres.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
        ?: genres.firstOrNull { it.name.contains(name, ignoreCase = true) }?.id

/** Real-metadata title → house tile: TMDB id namespaced by kind, correct series/movie type, art + rating. */
private fun tmdbMetum(
    media: String,
    c: DiscoveryFeeds.Card,
): StremioClient.Metum =
    StremioClient.Metum(
        id = "tmdb:${if (media == "tv") "tv" else "movie"}:${c.id}",
        type = if (media == "tv") "series" else "movie",
        name = c.title,
        poster = DiscoveryFeeds.posterUrl(c.poster),
        releaseInfo = c.year,
        imdbRating = c.rating?.let { "%.1f".format(it) },
    )

private suspend fun StremioAddons.Loaded.catalogItems(
    type: String,
    catalogId: String,
): List<StremioClient.Metum> {
    val items = mutableListOf<StremioClient.Metum>()
    val seenIds = mutableSetOf<String>()
    var skip = 0
    var pages = 0
    while (pages < MAX_CATALOG_PAGES && items.size < MAX_CATALOG_ITEMS) {
        val batch =
            try {
                client.catalog(type, catalogId, skip = skip)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                break
            }
        if (batch.isEmpty()) break
        var added = 0
        batch.forEach { metum ->
            if (seenIds.add(metum.id)) {
                items += metum
                added += 1
            }
        }
        if (added == 0) break
        skip += batch.size
        pages += 1
    }
    return items.take(MAX_CATALOG_ITEMS)
}

/**
 * The browsable catalogs of [type] per add-on (no required extra such as search). Cinemeta's stock lists are only
 * the fallback: AIOMetadata, AIOStreams and similar all-in-one add-ons re-serve the same Popular/Featured lists, so
 * keeping both showed every rail twice. Metadata is unaffected: it comes from whichever installed addon serves meta.
 */
internal fun catalogSources(
    addons: List<StremioAddons.Loaded>,
    type: String,
): List<Pair<StremioAddons.Loaded, List<StremioClient.Manifest.CatalogDecl>>> {
    val browsable =
        addons
            .map { a -> a to a.manifest.catalogs.filter { it.type == type && it.extra.none { e -> e.isRequired } } }
            .filter { it.second.isNotEmpty() }
    val others = browsable.filterNot { StremioAddons.isCinemeta(it.first) }
    return others.ifEmpty { browsable }
}

/** One rail per list name: two add-ons serving "Popular Movies" become one rail, each title once, first source first. */
internal fun mergeCatalogRows(rows: List<CatalogRow>): List<CatalogRow> =
    rows
        .groupBy { r -> r.title.lowercase().filter { it.isLetterOrDigit() } }
        .values
        .map { same -> CatalogRow(same.first().title, same.flatMap { it.items }.distinctBy { it.id }) }
        .filter { it.items.isNotEmpty() }
