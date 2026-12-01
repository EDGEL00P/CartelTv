@file:OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.carteltv.tv.ui.home
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.key
import com.carteltv.tv.R
import com.carteltv.tv.data.apps.LauncherApp
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.preferences.WatchHistoryPreferences
import com.carteltv.tv.data.stremio.StremioClient
import com.carteltv.tv.data.trakt.TraktClient
import com.carteltv.tv.data.watch.WatchHistoryStore
import com.carteltv.tv.data.watch.WatchNextItem
import com.carteltv.tv.data.watch.WatchNextRepository
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.data.youtube.YouTubeVideo
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.nav.Route
import com.carteltv.tv.ui.catalog.CatalogRow
import com.carteltv.tv.ui.catalog.genreOf
import com.carteltv.tv.ui.catalog.isAdultCategory
import com.carteltv.tv.ui.catalog.routeFor
import com.carteltv.tv.ui.catalog.traktRef
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.hero.BigEvent
import com.carteltv.tv.ui.live.GuideMetadata
import com.carteltv.tv.ui.nav.HomeMenuSpec
import com.carteltv.tv.ui.nav.HomePinSpec
import com.carteltv.tv.ui.nav.appMenuSpec
import com.carteltv.tv.ui.nav.streamingApps
import kotlinx.coroutines.launch

/** What a channel is airing right now, with its slot so the card can show the elapsed share as the clock runs. */
internal data class NowOn(
    val title: String,
    val startSec: Long?,
    val stopSec: Long?,
) {
    /** The elapsed share of the programme at [nowMs]; 0 when the guide gave no usable slot. */
    fun progressAt(nowMs: Long): Float {
        val from = startSec ?: return 0f
        val to = stopSec ?: return 0f
        if (to <= from) return 0f
        return ((nowMs / 1000 - from).toFloat() / (to - from)).coerceIn(0f, 1f)
    }
}

/** One card on a Home shelf. The class says what the card is; [Shelf.shape] says how its row lays it out. */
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
        /** The hero's synopsis from the listing; [DeckStage] leaves out one that is blank. */
        val overview: String? = null,
        /** Finds the hero's synopsis from the provider when the listing carried none. */
        val loadOverview: (suspend () -> String?)? = null,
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

/** One row of Home. */
internal data class Shelf(
    val key: String,
    val title: String,
    /** Posters for titles, wide frames for games, channels and the 16:9 stills of videos and resume points. */
    val shape: DeckShape,
    val entries: List<ShelfEntry>,
)

/** The one option a Continue watching card has: leave the shelf. MENU and hold-OK both land here. */
private fun removeMenu(
    removeLabel: String,
    title: String,
    remove: () -> Unit,
): () -> Unit = { TvDialogs.menu(title, listOf(removeLabel), onPick = { i -> if (i == 0) remove() }) }

/** One installed app as a card: launch on OK, its options on hold-OK, pinned apps still gated. */
private fun appEntry(
    ctx: Context,
    app: LauncherApp,
    pins: Map<String, String>,
    onAppMenu: (HomeMenuSpec) -> Unit,
    onAppPin: (HomePinSpec) -> Unit,
    onChanged: () -> Unit,
): ShelfEntry.App {
    val locked = app.packageName in pins
    val launch: () -> Unit = { AppLauncher.openApp(ctx, app.packageName) }
    return ShelfEntry.App(
        key = "app:${app.packageName}",
        title = app.label,
        onClick = launch,
        app = app,
        locked = locked,
        menu = { onAppMenu(appMenuSpec(ctx, app, locked, launch, onAppPin) { onChanged() }) },
    )
}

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
    recents: List<WatchHistoryPreferences.RecentEntry>,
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
    ytTrending: List<YouTubeVideo> = emptyList(),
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

    // Live Sports: today's games, live first, then what is upcoming.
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
    val favouriteLeague = AppPreferences.sports.sportsFavoriteLeague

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
            scores.flatMap { (league, list) -> list.filter { it.state == "post" && !it.calledOff }.map { league to it } },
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
                        title = nowPlaying?.title ?: GuideModel.displayName(s.name),
                        onClick = { onPlay(c.liveUrl(s.streamId), s.name, "live:${s.streamId}") },
                        stream = s,
                        onNow = nowPlaying,
                    )
                }
            }.orEmpty()

    // Continue watching: the player's own resume points, then what other apps put in Watch Next.
    fun norm(t: String) = titleKey(t)
    // One card per show, as the streaming apps have it: the episode played last stands for its show.
    val resumed = resumeRecents(recents, CARDS_PER_SHELF)
    val seenTitles = resumed.flatMap { listOf(norm(it.title), norm(splitTitle(it.title).name)) }.toSet()
    val hidden = AppPreferences.watchHistory.hiddenWatchNext()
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
                        AppPreferences.watchHistory.removeRecentByRef(e.ref)
                        onChanged()
                    },
                onClick = { onPlay(e.url, e.title, e.ref) },
                plays = true,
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
                            AppPreferences.watchHistory.hideWatchNext(wnKey)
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

    val pins = AppPreferences.pin.appPins()
    val serviceShortcuts =
        streamingApps(apps)
            .take(12)
            .map { app -> appEntry(ctx, app, pins, onAppMenu, onAppPin, onChanged) }

    fun vodRow(
        name: String,
        list: List<XtreamClient.VodStream>,
    ): Shelf =
        Shelf(
            "vod:$name",
            name,
            DeckShape.POSTER,
            list.take(CARDS_PER_SHELF).map { m ->
                ShelfEntry.Card(
                    key = "m:${m.streamId}",
                    title = m.title.name,
                    art = m.icon,
                    subtitle = m.score?.label,
                    // A panel lists a title without its plot; the hero asks for it once the card is picked.
                    loadOverview = client?.let { c -> { c.vodInfo(m.streamId)?.plot } },
                    onClick = { client?.let { c -> onPlay(c.movieUrl(m.streamId, m.ext), m.name, "movie:${m.streamId}") } },
                    plays = true,
                )
            },
        )

    val streamingRows =
        client?.let { c ->
            val byCategory = movies.groupBy { it.categoryId.orEmpty() }
            val named = vodCategories.filter { !byCategory[it.category_id].isNullOrEmpty() && !isAdultCategory(it) }
            val preferred =
                listOf(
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
            remaining.forEach { cat ->
                picked +=
                    vodRow(genreOf(cat).ifBlank { ctx.getString(R.string.nav_on_demand) }, byCategory[cat.category_id].orEmpty())
            }
            if (picked.isEmpty() && movies.isNotEmpty()) listOf(vodRow(ctx.getString(R.string.nav_on_demand), movies)) else picked
        } ?: run {
            val rows = cine.filter { it.items.isNotEmpty() }
            if (rows.size > 1) {
                rows.map { row ->
                    Shelf(
                        "cine:${row.title}",
                        row.title,
                        DeckShape.POSTER,
                        row.items.take(CARDS_PER_SHELF).map { m ->
                            ShelfEntry.Card(
                                key = "c:${m.id}",
                                title = m.name,
                                art = m.poster ?: m.background,
                                backdrop = m.background,
                                subtitle =
                                    listOfNotNull(
                                        m.releaseInfo?.take(4),
                                        m.score?.label,
                                    ).filter { it.isNotBlank() }.joinToString(" \u00b7 ").ifBlank { null },
                                overview = m.description,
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
                            DeckShape.POSTER,
                            row.items.take(24).map { m ->
                                ShelfEntry.Card(
                                    key = "c:${m.id}",
                                    title = m.name,
                                    art = m.poster ?: m.background,
                                    backdrop = m.background,
                                    overview = m.description,
                                onClick = { onCine(m) },
                                )
                            },
                        )
                    },
                )
            }
        }

    // Recommended: nothing a catalogue row above already shows, however it is spelled there.
    val catalogueTitles = streamingRows.flatMap { it.entries }.map { it.title }
    val recommendedShelf =
        unseenTitles(recommended, catalogueTitles) { it.name }.take(CARDS_PER_SHELF).map { m ->
            ShelfEntry.Card(
                key = "rec:${m.id}",
                title = m.name,
                art = m.poster ?: m.background,
                subtitle =
                    listOfNotNull(
                        m.releaseInfo?.take(4),
                        m.score?.label,
                    ).filter { it.isNotBlank() }.joinToString(" \u00b7 ").ifBlank { null },
                overview = m.description,
                onClick = { onCine(m) },
            )
        }

    val shelves =
        buildList<Shelf> {
            // Games in play lead the page; the labelled continuation shelf follows.
            if (live.isNotEmpty()) add(Shelf("sports", ctx.getString(R.string.home_row_live_sports), DeckShape.WIDE, live))
            if (watching.isNotEmpty()) add(Shelf("continue", ctx.getString(R.string.catalog_continue_watching), DeckShape.WIDE, watching))
            if (myListShelf.isNotEmpty()) add(Shelf("mylist", ctx.getString(R.string.home_row_my_list), DeckShape.POSTER, myListShelf))
            if (episodeShelf.isNotEmpty()) {
                add(
                    Shelf("episodes", ctx.getString(R.string.home_row_new_episodes), DeckShape.WIDE, episodeShelf),
                )
            }
            if (comingUp.isNotEmpty()) add(Shelf("sports:upcoming", ctx.getString(R.string.home_row_upcoming), DeckShape.WIDE, comingUp))
            if (results.isNotEmpty()) add(Shelf("sports:results", ctx.getString(R.string.home_row_results), DeckShape.WIDE, results))
            if (liveNow.isNotEmpty()) add(Shelf("live", ctx.getString(R.string.nav_live), DeckShape.WIDE, liveNow))
            if (ytShelf.isNotEmpty()) add(Shelf("yt-trending", ctx.getString(R.string.home_row_youtube), DeckShape.WIDE, ytShelf))
            if (serviceShortcuts.isNotEmpty()) {
                add(
                    Shelf("streaming-services", ctx.getString(R.string.home_row_streaming), DeckShape.TILE, serviceShortcuts),
                )
            }
            streamingRows.forEach { add(it) }
            if (recommendedShelf.isNotEmpty()) {
                add(
                    Shelf("recommended", ctx.getString(R.string.home_row_cinemas), DeckShape.POSTER, recommendedShelf),
                )
            }
        }.distinctBy { it.key }
    return arrangeRows(shelves, AppPreferences.home.homeRows(), AppPreferences.home.hiddenHomeRows()) { it.key }
}

/**
 * Every installed app as one rail, for the reduced launch: the deck still has something to offer and nothing on
 * it needs a provider or the vault. Null when the TV lists no apps, so Home falls back to its own empty pane.
 */
internal fun appsShelf(
    ctx: Context,
    apps: List<LauncherApp>,
    onAppMenu: (HomeMenuSpec) -> Unit,
    onAppPin: (HomePinSpec) -> Unit,
    onChanged: () -> Unit,
): Shelf? {
    if (apps.isEmpty()) return null
    val pins = AppPreferences.pin.appPins()
    return Shelf(
        "apps",
        ctx.getString(R.string.nav_apps),
        DeckShape.TILE,
        apps.map { app -> appEntry(ctx, app, pins, onAppMenu, onAppPin, onChanged) },
    )
}
