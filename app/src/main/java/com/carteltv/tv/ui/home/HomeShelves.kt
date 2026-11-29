@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.carteltv.tv.ui.home
import android.content.Context
import com.carteltv.tv.data.trakt.TraktClient
import com.carteltv.tv.nav.Route
import com.carteltv.tv.ui.catalog.routeFor
import com.carteltv.tv.ui.catalog.traktRef
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.key
import com.carteltv.tv.R
import com.carteltv.tv.data.apps.LauncherApp
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.stremio.StremioClient
import com.carteltv.tv.data.watch.WatchHistoryStore
import com.carteltv.tv.data.watch.WatchNextItem
import com.carteltv.tv.data.watch.WatchNextRepository
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.data.youtube.YouTubeApiClient
import com.carteltv.tv.ui.catalog.CatalogRow
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.hero.BigEvent
import com.carteltv.tv.ui.live.GuideMetadata
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.ui.nav.HomeMenuSpec
import com.carteltv.tv.ui.nav.HomePinSpec
import com.carteltv.tv.ui.nav.appMenuSpec
import com.carteltv.tv.ui.nav.streamingApps
import kotlinx.coroutines.launch

/** What a channel is airing right now; [progress] is the elapsed share of the programme (0 when unknown). */
internal data class NowOn(
    val title: String,
    val progress: Float,
)

/** One card on a Home shelf. The class says what the card is; [Shelf.face] says how its row lays it out. */
internal sealed interface ShelfEntry {
    /** Stable key for the lazy row. */
    val key: String

    /** What the card is called. */
    val title: String

    /** MENU or hold-OK opens these options; null when the card has none. */
    val menu: (() -> Unit)? get() = null
    val onClick: () -> Unit

    /** A title or programme: artwork, a caption for the hero, and how far in it is. */
    data class Card(
        override val key: String,
        override val title: String,
        override val onClick: () -> Unit,
        val art: String? = null,
        val subtitle: String? = null,
        val progress: Float = 0f,
        /** Landscape art for the stage behind, when [art] is a poster. */
        val backdrop: String? = null,
        override val menu: (() -> Unit)? = null,
        /** OK starts playback rather than opening a page about the title. */
        val plays: Boolean = false,
    ) : ShelfEntry

    /** A game, live or upcoming; the deck words it from [score] at the time it draws. */
    data class Game(
        override val key: String,
        override val title: String,
        override val onClick: () -> Unit,
        val league: String,
        val score: EspnScoreboardClient.Score,
    ) : ShelfEntry

    /** A live channel and what it is airing now, when the listings say. */
    data class Channel(
        override val key: String,
        override val title: String,
        override val onClick: () -> Unit,
        val stream: XtreamClient.LiveStream,
        val onNow: NowOn? = null,
    ) : ShelfEntry

    /** An installed app; hold-OK opens its options. */
    data class App(
        override val key: String,
        override val title: String,
        override val onClick: () -> Unit,
        val app: LauncherApp,
        val locked: Boolean,
        override val menu: () -> Unit,
    ) : ShelfEntry

}

/** How a row lays its cards out. */
internal enum class ShelfFace { CARD, LIVE_GAME, UPCOMING, RESULT, CHANNEL, SERVICE }

/** One row of Home. */
internal data class Shelf(
    val key: String,
    val title: String,
    val face: ShelfFace,
    val entries: List<ShelfEntry>,
)

/** The one option a Continue watching card has: leave the shelf. MENU and hold-OK both land here. */
private fun removeMenu(
    removeLabel: String,
    title: String,
    remove: () -> Unit,
): () -> Unit = { TvDialogs.menu(title, listOf(removeLabel), onPick = { i -> if (i == 0) remove() }) }

// Per-row limits: a shelf is a browse past the catalogue, not the catalogue.
internal const val CARDS_PER_SHELF = 16
private const val GAMES_PER_ROW = 12

/** Provider catalogue rows on Home; the rest stay on the Movies page. */
private const val CATALOG_ROWS = 3

/** Channels the "Live TV" shelf shows and reads now-playing listings for. */
internal const val LIVE_SHELF_CHANNELS = 30

/**
 * The shelves Home shows, built from whatever has loaded: Up Next (what you were watching, here and in other
 * apps), Live Sports and what is Upcoming, Live TV, YouTube Trending, Streaming Apps, the streaming catalogue,
 * then Recommended. A shelf with no data is left out rather than shown empty.
 */
internal fun buildHomeShelves(
    ctx: Context,
    recents: List<AppPreferences.RecentEntry>,
    watchNext: List<WatchNextItem>,
    scores: Map<String, List<EspnScoreboardClient.Score>>,
    bigGames: List<BigEvent>,
    channels: List<XtreamClient.LiveStream>,
    onNow: Map<Long, NowOn>,
    vodCategories: List<XtreamClient.Category>,
    movies: List<XtreamClient.VodStream>,
    cine: List<CatalogRow>,
    apps: List<LauncherApp>,
    cwArt: Map<String, String> = emptyMap(),
    ytTrending: List<YouTubeApiClient.YouTubeVideo> = emptyList(),
    recommended: List<StremioClient.Metum> = emptyList(),
    /** Channel refs the viewer chose or watched; they show even when the listings say nothing. */
    ownChannels: Set<String> = emptySet(),
    listed: List<ListedTitle> = emptyList(),
    episodes: List<TraktClient.CalendarEpisode> = emptyList(),
    followed: (String, EspnScoreboardClient.Score) -> Boolean = { _, _ -> false },
    onOpen: (Route) -> Unit,
    onPlay: (url: String, title: String, refId: String) -> Unit,
    onCine: (StremioClient.Metum) -> Unit,
    onGame: (String, EspnScoreboardClient.Score) -> Unit,
    // A card changed something the shelves are built from (a removal, a hidden app).
    onChanged: () -> Unit,
    onAppMenu: (HomeMenuSpec) -> Unit,
    onAppPin: (HomePinSpec) -> Unit,
): List<Shelf> {
    val client = ProviderSession.current

    // ── Live Sports: today's games, live first, then what is upcoming ──
    // Two games can share a name (a doubleheader), so the feed's own id tells them apart.
    fun gameKey(
        league: String,
        s: EspnScoreboardClient.Score,
    ) = "$league:${s.eventId ?: "${s.name}@${s.startMs}"}"

    fun gameEntry(
        league: String,
        s: EspnScoreboardClient.Score,
    ) = ShelfEntry.Game(
        key = gameKey(league, s),
        title = ctx.getString(R.string.home_matchup, s.nameB ?: s.abbrB ?: "?", s.nameA ?: s.abbrA ?: "?"),
        onClick = { onGame(league, s) },
        league = league,
        score = s,
    )
    val today =
        scores
            .flatMap { (league, list) -> list.map { league to it } }
            .filter { (_, s) -> s.state == "in" || s.state == "pre" }
    // The games worth interrupting the hero for lead the carousel; the rest of the day's follow in feed order.
    val live =
        (bigGames.filter { it.live }.map { it.league to it.game } + today.filter { (_, s) -> s.state == "in" })
            .distinctBy { (league, s) -> gameKey(league, s) }
            .take(GAMES_PER_ROW)
            .map { (league, s) -> gameEntry(league, s) }
    val favouriteLeague = AppPreferences.sportsFavoriteLeague

    fun gameRow(
        games: List<Pair<String, EspnScoreboardClient.Score>>,
        order: Comparator<Pair<String, EspnScoreboardClient.Score>>,
    ) = followedFirst(
        games.distinctBy { (league, s) -> gameKey(league, s) },
        followed = { (league, s) -> followed(league, s) },
        favourite = { (league, _) -> league == favouriteLeague },
        order = order,
    ).take(GAMES_PER_ROW)
        .map { (league, s) -> gameEntry(league, s) }
    val comingUp = gameRow(today.filter { (_, s) -> s.state == "pre" }, compareBy { it.second.startMs })
    val results =
        gameRow(
            scores.flatMap { (league, list) -> list.filter { it.state == "post" }.map { league to it } },
            compareByDescending { it.second.startMs },
        )

    val liveNow =
        client
            ?.let { c ->
                channels.mapNotNull { s ->
                    val nowPlaying = onNow[s.streamId]?.takeIf { it.title.isNotBlank() }
                    if (nowPlaying == null && "live:${s.streamId}" !in ownChannels) return@mapNotNull null
                    ShelfEntry.Channel(
                        key = "live:${s.streamId}",
                        title = nowPlaying?.title ?: s.name,
                        onClick = { onPlay(c.liveUrl(s.streamId), s.name, "live:${s.streamId}") },
                        stream = s,
                        onNow = nowPlaying,
                    )
                }
            }.orEmpty()

    // ── Continue watching: the player's own resume points, then what other apps put in Watch Next ──
    fun norm(t: String) = titleKey(t)
    // One card per show, as the streaming apps have it: the episode played last stands for its show.
    val resumed = resumeRecents(recents, CARDS_PER_SHELF)
    val seenTitles = resumed.flatMap { listOf(norm(it.title), norm(splitTitle(it.title).name)) }.toSet()
    val hidden = AppPreferences.hiddenWatchNext()
    val next =
        watchNext
            .filter { norm(it.title) !in seenTitles && WatchHistoryStore.presentable(it.title) }
            .map { w -> w to "${w.packageName}:${w.title}" }
            .filter { (_, wnKey) -> wnKey !in hidden }
            .distinctBy { (_, wnKey) -> norm(wnKey) }
            .take(CARDS_PER_SHELF)
    val watching =
        resumed.map { e ->
            // The card names the show; where the episode sits goes on the line beneath, as "S1, E2".
            val parts = splitTitle(e.title)
            ShelfEntry.Card(
                key = "r:${e.ref}",
                title = parts.name,
                art = e.poster.ifBlank { null } ?: cwArt[GuideMetadata.cwArtKey(e.title)],
                subtitle = resumeLine(ctx::getString, parts, e.positionMs, e.durationMs),
                progress = if (e.durationMs > 0) (e.positionMs.toFloat() / e.durationMs).coerceIn(0f, 1f) else 0f,
                menu =
                    removeMenu(ctx.getString(R.string.home_remove_continue), parts.name) {
                        AppPreferences.removeRecentByRef(e.ref)
                        onChanged()
                    },
                onClick = { if (e.url.isNotBlank()) onPlay(e.url, e.title, e.ref) },
                plays = e.url.isNotBlank(),
            )
        } +
            next.map { (w, wnKey) ->
                // Rows from other apps can't be deleted, so the card is hidden locally instead.
                ShelfEntry.Card(
                    key = "w:$wnKey",
                    title = w.title,
                    art = w.posterUri,
                    subtitle = ctx.getString(watchNextLine(w.watchNextType)),
                    progress = w.progress,
                    menu =
                        removeMenu(ctx.getString(R.string.home_remove_continue), w.title) {
                            AppPreferences.hideWatchNext(wnKey)
                            onChanged()
                        },
                    onClick = { AppLauncher.openApp(ctx, w.packageName) { WatchNextRepository.launch(ctx, w) } },
                    plays = true,
                )
            }

    val myListShelf =
        listed.mapNotNull { t ->
            val route = routeFor(t.type, t.ref, t.title, t.poster) ?: return@mapNotNull null
            ShelfEntry.Card(
                key = "my:${t.ref}",
                title = t.title,
                art = t.poster ?: cwArt[GuideMetadata.cwArtKey(t.title)],
                backdrop = t.backdrop,
                subtitle = t.year,
                onClick = { onOpen(route) },
            )
        }

    val episodeShelf =
        episodes.take(CARDS_PER_SHELF).mapNotNull { e ->
            val ref = traktRef("series", e.imdb, e.tmdb) ?: return@mapNotNull null
            val route = routeFor("series", ref, e.show, null) ?: return@mapNotNull null
            ShelfEntry.Card(
                key = "ep:$ref",
                title = e.show,
                art = cwArt[GuideMetadata.cwArtKey(e.show)],
                subtitle =
                    listOfNotNull(TitleParts(e.show, e.season, e.episode).episodeLabel, e.title.ifBlank { null })
                        .joinToString(" \u00b7 "),
                onClick = { onOpen(route) },
            )
        }

    val ytShelf =
        ytTrending.take(CARDS_PER_SHELF).map { v ->
            ShelfEntry.Card(
                key = "yt:${v.videoId}",
                title = v.title,
                art = v.thumb,
                subtitle = v.channel,
                onClick = { onPlay("https://www.youtube.com/watch?v=${v.videoId}", v.title, "yt:${v.videoId}") },
                plays = true,
            )
        }

    val pins = AppPreferences.appPins()
    val serviceShortcuts =
        streamingApps(apps)
            .take(12)
            .map { app ->
                val locked = app.packageName in pins
                val launch: () -> Unit = { AppLauncher.openApp(ctx, app.packageName) }
                ShelfEntry.App(
                    key = "svc:${app.packageName}",
                    title = app.label,
                    onClick = launch,
                    app = app,
                    locked = locked,
                    menu = { onAppMenu(appMenuSpec(ctx, app, locked, launch, onAppPin) { onChanged() }) },
                )
            }

    fun vodRow(
        name: String,
        list: List<XtreamClient.VodStream>,
    ): Shelf =
        Shelf(
            "vod:$name",
            name,
            ShelfFace.CARD,
            list.take(CARDS_PER_SHELF).map { m ->
                ShelfEntry.Card(
                    key = "m:${m.streamId}",
                    title = m.name,
                    art = m.icon,
                    subtitle = m.rating?.toFloatOrNull()?.takeIf { it > 0f }?.let { ctx.getString(R.string.home_rated, it) },
                    onClick = { client?.let { c -> onPlay(c.movieUrl(m.streamId, m.ext), m.name, "movie:${m.streamId}") } },
                    plays = true,
                )
            },
        )

    val streamingRows =
        client?.let { c ->
            val byCategory = movies.groupBy { it.categoryId.orEmpty() }
            val named = vodCategories.filter { !byCategory[it.category_id].isNullOrEmpty() }
            val preferred = listOf(
                "new" to ctx.getString(R.string.home_row_new),
                "series" to ctx.getString(R.string.home_row_series),
                "kid" to ctx.getString(R.string.home_row_kids),
            )
            val picked = mutableListOf<Shelf>()
            val used = mutableSetOf<String>()
            preferred.forEach { (hint, label) ->
                val cat = named.firstOrNull { it.category_name.lowercase().contains(hint) && it.category_id !in used }
                if (cat != null) {
                    used += cat.category_id
                    picked += vodRow(label, byCategory[cat.category_id].orEmpty())
                }
            }
            val remaining = named.filter { it.category_id !in used }.take((CATALOG_ROWS - picked.size).coerceAtLeast(0))
            remaining.forEach { cat -> picked += vodRow(cat.category_name.ifBlank { ctx.getString(R.string.nav_on_demand) }, byCategory[cat.category_id].orEmpty()) }
            if (picked.isEmpty() && movies.isNotEmpty()) listOf(vodRow(ctx.getString(R.string.nav_on_demand), movies)) else picked
        } ?: run {
            val rows = cine.filter { it.items.isNotEmpty() }
            if (rows.size > 1) {
                rows.map { row ->
                    Shelf(
                        "cine:${row.title}",
                        row.title,
                        ShelfFace.CARD,
                        row.items.take(CARDS_PER_SHELF).map { m ->
                            ShelfEntry.Card(
                                key = "c:${m.id}",
                                title = m.name,
                                art = m.poster ?: m.background,
                                backdrop = m.background,
                                subtitle = listOfNotNull(m.releaseInfo?.take(4), m.imdbRating).filter { it.isNotBlank() }.joinToString(" \u00b7 ").ifBlank { null },
                                onClick = { onCine(m) },
                            )
                        },
                    )
                }
            } else {
                listOfNotNull(
                    rows.firstOrNull()?.let { row ->
                        Shelf(
                            "popular",
                            ctx.getString(R.string.home_row_popular),
                            ShelfFace.CARD,
                            row.items.take(24).map { m ->
                                ShelfEntry.Card(key = "c:${m.id}", title = m.name, art = m.poster ?: m.background, backdrop = m.background, onClick = { onCine(m) })
                            },
                        )
                    },
                )
            }
        }

    // ── Recommended: nothing a catalogue row above already shows, however it is spelled there ──
    val catalogueTitles = streamingRows.flatMap { it.entries }.map { it.title }
    val recommendedShelf =
        unseenTitles(recommended, catalogueTitles) { it.name }.take(CARDS_PER_SHELF).map { m ->
            ShelfEntry.Card(
                key = "rec:${m.id}",
                title = m.name,
                art = m.poster ?: m.background,
                subtitle = listOfNotNull(m.releaseInfo?.take(4), m.imdbRating).filter { it.isNotBlank() }.joinToString(" \u00b7 ").ifBlank { null },
                onClick = { onCine(m) },
            )
        }

    val shelves = buildList<Shelf> {
        // Games in play lead the page; the labelled continuation shelf follows.
        if (live.isNotEmpty()) add(Shelf("sports", ctx.getString(R.string.home_row_live_sports), ShelfFace.LIVE_GAME, live))
        if (watching.isNotEmpty()) add(Shelf("continue", ctx.getString(R.string.catalog_continue_watching), ShelfFace.CARD, watching))
        if (myListShelf.isNotEmpty()) add(Shelf("mylist", ctx.getString(R.string.home_row_my_list), ShelfFace.CARD, myListShelf))
        if (episodeShelf.isNotEmpty()) add(Shelf("episodes", ctx.getString(R.string.home_row_new_episodes), ShelfFace.CARD, episodeShelf))
        if (comingUp.isNotEmpty()) add(Shelf("sports:upcoming", ctx.getString(R.string.home_row_upcoming), ShelfFace.UPCOMING, comingUp))
        if (results.isNotEmpty()) add(Shelf("sports:results", ctx.getString(R.string.home_row_results), ShelfFace.RESULT, results))
        if (liveNow.isNotEmpty()) add(Shelf("live", ctx.getString(R.string.nav_live), ShelfFace.CHANNEL, liveNow))
        if (ytShelf.isNotEmpty()) add(Shelf("yt-trending", ctx.getString(R.string.home_row_youtube), ShelfFace.CARD, ytShelf))
        if (serviceShortcuts.isNotEmpty()) add(Shelf("streaming-services", ctx.getString(R.string.home_row_streaming), ShelfFace.SERVICE, serviceShortcuts))
        streamingRows.forEach { add(it) }
        if (recommendedShelf.isNotEmpty()) add(Shelf("recommended", ctx.getString(R.string.home_row_cinemas), ShelfFace.CARD, recommendedShelf))
    }.distinctBy { it.key }
    return arrangeRows(shelves, AppPreferences.homeRows(), AppPreferences.hiddenHomeRows()) { it.key }
}
