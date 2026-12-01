package com.carteltv.tv.ui.sports
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.carteltv.tv.R
import com.carteltv.tv.alert.KickoffAlertScheduler
import com.carteltv.tv.alert.LiveScoreMonitor
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.espn.EspnDateMapper
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.espn.GameChannelFinder
import com.carteltv.tv.data.espn.GameChannelResolver
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.RacingClient
import com.carteltv.tv.data.espn.ScoreRefreshPolicy
import com.carteltv.tv.data.espn.ScoreboardRepository
import com.carteltv.tv.data.espn.SportsTimeZone
import com.carteltv.tv.data.espn.TennisScoreboardClient
import com.carteltv.tv.data.network.Connectivity
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.sportsguide.SportsGuideFeedClient
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.LiveChannels
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.FilterChip
import com.carteltv.tv.ui.components.PageError
import com.carteltv.tv.ui.components.SubNavTab
import com.carteltv.tv.ui.components.entryFocus
import com.carteltv.tv.ui.components.rememberAppStarted
import com.carteltv.tv.ui.components.shimmer
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.live.providerUnreachableMessage
import com.carteltv.tv.ui.nav.PageChipRow
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.nav.ShellStart
import com.carteltv.tv.ui.nav.ShellTop
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.weather.agoText
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
/*
 * Sports: the scores pull, its filters and the board. OK on a live game with a channel previews it, OK again opens
 * the game view; any other game, a long press or the menu key opens its sheet. Followed games carry a star.
 */

internal typealias Game = Pair<String, EspnScoreboardClient.Score>

/** One scoreboard pull: the day's games by league, and whether "nothing" came from the network rather than the calendar. */
private class Pull(
    val byLeague: Map<String, List<EspnScoreboardClient.Score>>,
    val failed: Boolean,
)

// Days and kickoff times use the sports zone (from the viewer's IP, or the one they chose), not the TV's own
// setting, which is often wrong. Reading SportsTimeZone.live in a composable recomposes it when the zone changes.
private fun dayLabel(offset: Int): String = EspnDateMapper.label(offset, SportsTimeZone.live, System.currentTimeMillis())

/** Older than this and the board is said to be old: a live score that lags the feed by minutes is not live. */
private const val STALE_AFTER_MS = 5 * 60_000L

@Composable
fun ScoresScreen() {
    val ctx = LocalContext.current
    // Saved with the route: a dock switch keeps the day the viewer was on, as it keeps the tab beside it.
    var day by rememberSaveable { mutableIntStateOf(0) }
    // The league filter is the top bar's too: it lists the leagues under the Sports title.
    var league: String? by SportsNav::league
    var data by remember { mutableStateOf<Map<String, List<EspnScoreboardClient.Score>>>(emptyMap()) }
    // How old the boards painted from disk were; null once a fresh pull lands, or when what was painted was current.
    var boardAgeMs by remember { mutableStateOf<Long?>(null) }
    var loading by remember { mutableStateOf(true) }
    // A pull that could not reach the feeds. Kept apart from an empty day, which is not an error.
    var loadFailed by remember { mutableStateOf(false) }
    var retryTick by remember { mutableIntStateOf(0) }
    var followTick by remember { mutableIntStateOf(0) }
    var leaguesTick by remember { mutableIntStateOf(0) }
    var shielded by remember { mutableStateOf(AppPreferences.player.spoilerShield) }
    var openGame by remember { mutableStateOf<Game?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(TAB_SCORES) }
    var sport by rememberSaveable { mutableStateOf<LeagueCatalog.Sport?>(null) }
    var channels by remember { mutableStateOf<Map<String, List<GameChannelResolver.Match>>>(emptyMap()) }
    var feed by remember { mutableStateOf<LiveFeed?>(null) }
    var watching by remember { mutableStateOf(false) }
    var managingLeagues by remember { mutableStateOf(false) }
    var races by remember { mutableStateOf<List<RacingClient.Race>>(emptyList()) }
    var guideBySlug by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }

    val started = rememberAppStarted()
    val zone = SportsTimeZone.live
    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        // Look up the viewer's zone from their IP (cached for half a day), then apply it.
        suspendRunCatching {
            SportsTimeZone.refreshIfStale()
        }
        SportsTimeZone.reload()
    }
    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        val feed = SportsGuideFeedClient.cached() ?: return@LaunchedEffect
        guideBySlug =
            feed.leagues
                .associate { it.slug.lowercase() to it.rightsCurated.filter(String::isNotBlank) }
                .filterValues { it.isNotEmpty() }
    }
    LaunchedEffect(day, leaguesTick, started, zone.id, retryTick) {
        if (!started) return@LaunchedEffect

        suspend fun pull(
            maxAgeMs: Long,
            onLeague: ((String, List<EspnScoreboardClient.Score>) -> Unit)? = null,
        ): Pull =
            coroutineScope {
                // ESPN files games under the US Eastern date, so a local day can touch two of its dates: fetch each,
                // then keep only the games that really start inside this day in the viewer's zone.
                val now = System.currentTimeMillis()
                val window = EspnDateMapper.window(zone, day, now)
                val dates = EspnDateMapper.espnDates(window)
                val feeds = LeagueCatalog.enabled(AppPreferences.player.activeLeagues)
                // A feed that cannot be reached hands back an empty board exactly like a day with nothing on, so an empty
                // pull is only a failure when a feed, asked directly, cannot be read either. That check runs alongside the
                // boards when the link is already known to be down (no extra wait), and otherwise only when the pull is empty.
                val probe =
                    async(start = if (Connectivity.isOnline) CoroutineStart.LAZY else CoroutineStart.DEFAULT) {
                        suspendRunCatching {
                            ScoreboardRepository.source.scoreboardOrNull(
                                feeds.first().second,
                                dates.first(),
                            )
                        }.getOrNull() ==
                            null
                    }
                val byLeague =
                    feeds
                        .map { (label, path) ->
                            async {
                                val boards =
                                    dates
                                        .map { d ->
                                            async { ScoreboardRepository.scoreboard(path, date = d, maxAgeMs = maxAgeMs) }
                                        }.awaitAll()
                                val games =
                                    EspnDateMapper.merge(boards).filter {
                                        EspnDateMapper.belongs(it, window, now)
                                    }
                                onLeague?.invoke(label, games)
                                label to games
                            }
                        }.awaitAll()
                        .toMap()
                val failed = byLeague.values.all { it.isEmpty() } && probe.await()
                Pull(byLeague, failed)
            }
        loading = true
        // Last-known boards paint straight away; the pull below replaces them within moments.
        if (data.isEmpty()) {
            val now = System.currentTimeMillis()
            val window = EspnDateMapper.window(zone, day, now)
            val dates = EspnDateMapper.espnDates(window)
            // The oldest board painted sets the note: one screen, one age.
            val ages = ArrayList<Long>()
            val seen =
                withContext(Dispatchers.IO) {
                    LeagueCatalog.enabled(AppPreferences.player.activeLeagues).associate { (label, path) ->
                        val boards =
                            dates.mapNotNull { date ->
                                ScoreboardRepository.lastKnownAgeMs(path, date)?.let(ages::add)
                                ScoreboardRepository.lastKnown(path, date)
                            }
                        label to
                            EspnDateMapper
                                .merge(
                                    boards,
                                ).filter {
                                    EspnDateMapper.belongs(it, window, now)
                                }
                    }
                }
            if (seen.values.any { it.isNotEmpty() }) {
                data = seen
                loading = false
                boardAgeMs = ages.maxOrNull()
            }
        }
        // A pull that throws is a failure too; it used to take the whole poll down with it.
        // Leagues appear as they arrive instead of the screen waiting on the slowest feed.
        val partial = LinkedHashMap<String, List<EspnScoreboardClient.Score>>()
        val first =
            suspendRunCatching {
                pull(45_000L) { label, games ->
                    partial[label] = games
                    if (games.isNotEmpty()) {
                        data = LinkedHashMap(partial)
                        loading = false
                        boardAgeMs = null
                    }
                }
            }.getOrNull()
        loading = false
        if (first == null) {
            loadFailed = true
        } else {
            loadFailed = first.failed
            data = first.byLeague
            if (day == 0) data.forEach { (lg, list) -> KickoffAlertScheduler.autoArm(ctx, lg, list) }
        }
        while (true) {
            // Every 15 s while a game is live, rarely when nothing is on. A failed fetch keeps the last scores.
            delay(
                ScoreRefreshPolicy.nextDelayMs(data.values.flatten(), System.currentTimeMillis()),
            )
            suspendRunCatching { pull(ScoreRefreshPolicy.SHARE_MS) }.getOrNull()?.let {
                data = it.byLeague
                loadFailed = it.failed
            }
        }
    }
    LaunchedEffect(leaguesTick) {
        val fav = AppPreferences.sports.sportsFavoriteLeague
        if (league == null && fav.isNotBlank() &&
            LeagueCatalog.enabled(AppPreferences.player.activeLeagues).any { it.first == fav }
        ) {
            league = fav
        }
    }
    LaunchedEffect(day, started) {
        if (!started) return@LaunchedEffect
        // Race weekends share the game window; the series list is tiny, so one fetch per date is cheap.
        val now = System.currentTimeMillis()
        val window = EspnDateMapper.window(zone, day, now)
        val inWindow = { startMs: Long, state: String ->
            startMs > 0 && startMs in window.startMs until window.endMs || state == "in"
        }
        val field =
            coroutineScope {
                RacingClient.SERIES
                    .map { (label, path) ->
                        async {
                            suspendRunCatching {
                                RacingClient.cached(
                                    label,
                                    path,
                                    maxAgeMs = 600_000L,
                                )
                            }.getOrDefault(emptyList())
                        }
                    }.awaitAll()
                    .flatten()
                    .filter { inWindow(it.startMs, it.state) }
            }
        val tennis =
            coroutineScope {
                TennisScoreboardClient.SERIES
                    .map { (label, path) ->
                        async {
                            suspendRunCatching {
                                TennisScoreboardClient.cached(
                                    label,
                                    path,
                                    maxAgeMs = 600_000L,
                                )
                            }.getOrDefault(emptyList())
                        }
                    }.awaitAll()
                    .flatten()
                    .filter { inWindow(it.startMs, it.state) }
                    .map {
                        RacingClient.Race(
                            it.name,
                            it.tournament.ifBlank { it.tour },
                            null,
                            it.startMs,
                            it.state,
                            it.detail,
                        )
                    }
            }
        // The feeds take no date, so the same event can arrive twice; lazy keys must be unique.
        races = (field + tennis).distinctBy { "${it.name}_${it.startMs}" }.sortedBy { it.startMs }
    }

    val crewTick = KickoffAlertScheduler.version
    val catalogOrder = remember { LeagueCatalog.ALL_LEAGUES.mapIndexed { i, l -> l.first to i }.toMap() }
    // Feeds land in whatever order they answer, so the chips and the boards follow the catalogue's order instead.
    val ordered = data.entries.sortedBy { catalogOrder[it.key] ?: Int.MAX_VALUE }.associate { it.key to it.value }
    val games: List<Game> = ordered.flatMap { (lg, list) -> list.map { lg to it } }
    val leagues = if (AppPreferences.sports.sportsHideEmptyLeagues) ordered.filterValues { it.isNotEmpty() } else ordered
    val shown = games.filter { league == null || it.first == league }
    val mine = remember(crewTick, shown, followTick) { shown.filter { KickoffAlertScheduler.involvesCrew(ctx, it.first, it.second) } }
    val live = shown.filter { it.second.state == "in" }
    val upcoming = shown.filter { it.second.state == "pre" }.sortedBy { it.second.startMs }
    val golfTitle = stringResource(R.string.sports_racing_golf_tennis)
    val navLeagues =
        leagues.map { (lg, list) -> SportsNav.League(lg, LeagueCatalog.displayName(lg), list.firstOrNull()?.leagueLogo) } +
            listOfNotNull(races.takeIf { it.isNotEmpty() }?.let { SportsNav.League(SportsNav.FIELD, golfTitle, null) })
    LaunchedEffect(navLeagues) { SportsNav.leagues = navLeagues }
    // The days belong to a picked league; the whole board is always today.
    LaunchedEffect(league) { if (league == null) day = 0 }
    LaunchedEffect(SportsNav.manageRequested) {
        if (SportsNav.manageRequested) {
            managingLeagues = true
            SportsNav.manageRequested = false
        }
    }
    val showRaces = races.isNotEmpty() && sport == null && (league == null || league == SportsNav.FIELD)

    fun sportOfGame(game: Game) = LeagueCatalog.sportOf(game.second.leaguePath ?: LeagueCatalog.pathFor(game.first))

    // A picked league is one sport already, so the sport filter only narrows the whole board.
    val sportShown = sport.takeIf { league == null }
    val sports = shown.map(::sportOfGame).distinct().sorted()

    fun List<Game>.ofSport() = distinctBy(::gameKey).filter { sportShown == null || sportOfGame(it) == sportShown }

    val client by ProviderSession.currentFlow.collectAsStateWithLifecycle()
    val tunable = (live + upcoming).distinctBy(::gameKey)
    var channelTick by remember { mutableIntStateOf(0) }
    // Which games the viewer's provider carries, live ones first. The finder caches, so a poll costs nothing.
    LaunchedEffect(client, started, tunable.map(::gameKey), channelTick) {
        if (client == null) {
            channels = emptyMap()
            feed = null
            watching = false
            return@LaunchedEffect
        }
        if (!started) return@LaunchedEffect
        for (game in tunable) {
            val found = suspendRunCatching { GameChannelFinder.rank(ctx, game.second, game.first) }.getOrDefault(emptyList())
            channels = channels + (gameKey(game) to found)
            // A provider that has not answered would be asked again for every game.
            if (found.isEmpty() && LiveChannels.refreshFailed && LiveChannels.cached().isEmpty()) break
        }
    }
    // The channels tab has its own wait and failure: the boards can be loaded while the provider is not.
    val onChannelsTab = tab == TAB_CHANNELS && client != null && tunable.isNotEmpty()
    val unreachable = onChannelsTab && channels.isNotEmpty() && LiveChannels.refreshFailed && LiveChannels.cached().isEmpty()
    val matching = onChannelsTab && !unreachable && tunable.any { gameKey(it) !in channels }

    fun onChannels(game: Game) = game.second.state != "post" && !channels[gameKey(game)].isNullOrEmpty()

    fun matches(
        key: String,
        title: String,
        list: List<Game>,
    ) = BoardRow(key, title, list.ofSport().map { BoardPick.Match(it) })

    // A game in progress leads its competition, then what is next, then what has finished: the state column
    // already says which is which, so one league's day reads top to bottom without a second grouping.
    fun List<Game>.byState() =
        distinctBy(::gameKey).sortedWith(
            compareBy({ stateRank(it.second.state) }, { it.second.startMs.takeIf { ms -> ms > 0 } ?: Long.MAX_VALUE }),
        )

    val rows =
        when (tab) {
            TAB_TEAMS -> {
                listOf(matches("mine", stringResource(R.string.sports_your_teams), mine))
            }

            TAB_CHANNELS -> {
                listOf(matches("channels", stringResource(R.string.sports_on_your_channels), (live + upcoming).filter(::onChannels)))
            }

            // The Scores board is grouped by competition, not by state: a head names one league and wears its badge, so
            // two leagues never share a group and the badge always belongs to the games under it in.
            else -> {
                val byLeague =
                    ordered
                        .filterKeys { league == null || it == league }
                        .mapNotNull { (lg, list) ->
                            val games = list.map { lg to it }.ofSport().byState()
                            BoardRow(
                                key = lg,
                                title = LeagueCatalog.displayName(lg),
                                picks = games.map { BoardPick.Match(it) },
                                logo = list.firstOrNull()?.leagueLogo,
                                live = games.any { it.second.state == "in" },
                            ).takeIf { games.isNotEmpty() }
                        }
                val field =
                    BoardRow(
                        "field",
                        stringResource(R.string.sports_racing_golf_tennis_board),
                        if (showRaces) {
                            races.map {
                                BoardPick.Event(it)
                            }
                        } else {
                            emptyList()
                        },
                        live = races.any { it.state == "in" },
                    )
                // Anything live leads the board: every competition with a game in progress comes before the ones that
                // are not playing, and the stable sort keeps the catalogue's own order inside each run.
                (byLeague + field).sortedBy { if (it.live) 0 else 1 }
            }
        }.filter { it.picks.isNotEmpty() }
    val picks = rows.flatMap { it.picks }
    val starred =
        remember(followTick, crewTick, picks.map { it.key }) {
            picks
                .filterIsInstance<BoardPick.Match>()
                .filter { LiveScoreMonitor.isFollowed(ctx, it.game.first, it.game.second.key) }
                .mapTo(HashSet()) { it.key }
        }

    fun toggleShield() {
        shielded = !shielded
        AppPreferences.player.spoilerShield = shielded
    }

    val player = rememberFeedPlayer(feed)
    LaunchedEffect(player, watching) { player?.volume = if (watching) 1f else 0f }

    fun preview(game: Game): Boolean {
        val found = channels[gameKey(game)].orEmpty()
        if (game.second.state != "in" || found.isEmpty()) return false
        feed = LiveFeed(gameKey(game), found)
        return true
    }

    fun open(game: Game) {
        when {
            feed?.gameKey == gameKey(game) && game.second.state == "in" -> watching = true
            !preview(game) -> openGame = game
        }
    }

    val entry = remember { FocusRequester() }
    BackHandler(enabled = league != null) { league = null }
    // Once focus has been on the page, a filter that empties the board leaves it where the viewer has it.
    var entered by remember { mutableStateOf(false) }
    ScreenPage(bleedTop = true, bleedStart = true) {
        // The page is a box so the preview can sit over the board's top-right corner.
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().padding(start = ShellStart, end = ShellStart, top = ShellTop),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    listOf(
                        stringResource(R.string.sports_scores_tab),
                        stringResource(R.string.sports_teams_tab),
                        stringResource(R.string.sports_channels_tab),
                    ).forEachIndexed {
                        i,
                        label,
                        ->
                        // With no row to take it, the page's entry focus is the picked tab.
                        val first =
                            if (i == tab && rows.isEmpty() &&
                                !loading
                            ) {
                                Modifier.entryFocus(enabled = !entered, requester = entry)
                            } else {
                                Modifier
                            }
                        SubNavTab(label, i == tab, first) { tab = i }
                    }
                    // The filters have their own line; the shield keeps this one to itself at the end.
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        FilterChip(spoilerLabel(shielded), shielded, onClick = ::toggleShield)
                    }
                }
                // The leagues live under the Sports title in the top bar; a picked league swaps the sports for its days.
                // Full width: sharing the tabs' line crowded the last chips against the shield on the 1080p screen.
                PageChipRow(Modifier.fillMaxWidth(), gutter = 0.dp) {
                    if (league == null) {
                        item(key = "all") { FilterChip(stringResource(R.string.sports_all), sport == null) { sport = null } }
                        items(sports, key = { it.name }) { s -> FilterChip(s.title, sport == s) { sport = s } }
                    } else {
                        items((-1..6).toList(), key = { it }) { off -> SubNavTab(dayLabel(off), day == off) { day = off } }
                    }
                }
                // A board that came off disk is dated on screen, rather than drawn as if the games were on now.
                boardAgeMs?.takeIf { it > STALE_AFTER_MS }?.let { age ->
                    Muted(stringResource(R.string.sports_scores_as_of, agoText(ctx, age / 1_000L)), ThemeSpec.Type.micro)
                }
                if (rows.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        when {
                            loading || matching -> {
                                Column(
                                    Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.hair),
                                ) {
                                    repeat(6) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(ThemeSpec.Layout.scoreRow)
                                                .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                                                .background(ThemeSemantics.surfaceRest)
                                                .shimmer(),
                                        )
                                    }
                                }
                            }

                            // A pull that failed gets its own line and a way to try again.
                            loadFailed -> {
                                PageError(
                                    stringResource(R.string.sports_load_failed),
                                    onRetry = {
                                        // The button leaves while the boards load, so focus moves to the tab first.
                                        entry.tryFocus()
                                        retryTick++
                                    },
                                )
                            }

                            unreachable -> {
                                PageError(
                                    providerUnreachableMessage(),
                                    onRetry = {
                                        entry.tryFocus()
                                        channels = emptyMap()
                                        channelTick++
                                    },
                                )
                            }

                            else -> {
                                EmptyState(
                                    stringResource(R.string.sports_no_games),
                                    hint =
                                        if (tab == TAB_CHANNELS && client == null) {
                                            stringResource(R.string.sports_sign_in_provider)
                                        } else {
                                            stringResource(R.string.sports_pick_another)
                                        },
                                )
                            }
                        }
                    }
                } else {
                    // The board owns its readout and its rows: one line naming the focused game, then the games by group.
                    ScoreBoard(
                        rows = rows,
                        zone = "sports",
                        entry = entry,
                        entryEnabled = !entered,
                        shielded = shielded,
                        followed = starred,
                        rights = { guideBySlug[slugOf(it.first)].orEmpty() },
                        channel = { g ->
                            channels[gameKey(g)]?.firstOrNull()?.stream?.name?.let { GuideModel.displayName(it) }
                        },
                        onChannels = ::onChannels,
                        onOpen = ::open,
                        onMenu = { openGame = it },
                        onLeagues = { managingLeagues = true },
                        modifier = Modifier.weight(1f).fillMaxWidth().onFocusChanged { if (it.hasFocus) entered = true },
                    )
                }
            }
            // The game view takes the picture over, so only one surface ever holds the player.
            feed?.let {
                PreviewWindow(
                    player.takeUnless { watching },
                    it,
                    Modifier.align(Alignment.TopEnd).padding(top = ShellTop + HeaderHeight + ThemeSpec.Space.sm, end = ShellStart),
                )
            }
        }
    }

    val shownFeed = feed
    val watched = shownFeed?.let { f -> games.firstOrNull { gameKey(it) == f.gameKey } }
    if (watching && shownFeed != null && watched != null) {
        GameView(
            watched,
            shownFeed,
            player,
            others = games.filter { it.second.state == "in" && gameKey(it) != shownFeed.gameKey && onChannels(it) }.distinctBy(::gameKey),
            shielded = shielded,
            onShield = ::toggleShield,
            onSwitch = { preview(it) },
            onPick = { at ->
                shownFeed.pick(at)
                shownFeed.current?.let {
                    AppPreferences.sports.sportsChannelPicks =
                        GameChannelResolver.withPick(AppPreferences.sports.sportsChannelPicks, watched.second, it.stream.streamId)
                }
            },
            onFullScreen = {
                val c = client
                val match = shownFeed.current
                if (c != null && match != null) {
                    // The full player takes the provider connection, so the preview lets go of it first.
                    watching = false
                    feed = null
                    AppLauncher.player(ctx, c.liveUrl(match.stream.streamId), match.stream.name, "live:${match.stream.streamId}")
                }
            },
            onDismiss = { watching = false },
        )
    }

    openGame?.let { opened ->
        val (lg, g) = games.firstOrNull { gameKey(it) == gameKey(opened) } ?: opened
        GameSheet(lg, g, onDismiss = { openGame = null }, onChanged = { followTick++ })
    }
    if (managingLeagues) {
        LeaguePicker(onDismiss = { managingLeagues = false }, onChanged = { leaguesTick++ })
    }
}

/** The row of tabs and filters over the deck. */
// Two lines now: the page tabs (48dp target) and the filter chips (48dp target plus the chip row's own padding).
private val HeaderHeight = ThemeSpec.Layout.target * 2 + ThemeSpec.Space.xs + ThemeSpec.Space.cozy

private const val TAB_SCORES = 0
private const val TAB_TEAMS = 1
private const val TAB_CHANNELS = 2

/** A game's order inside its competition: in progress, then upcoming, then finished. */
private fun stateRank(state: String): Int =
    when (state) {
        "in" -> 0
        "pre" -> 1
        "post" -> 2
        else -> 3
    }

private fun slugOf(league: String): String =
    LeagueCatalog.ALL_LEAGUES
        .firstOrNull { it.first.equals(league, ignoreCase = true) }
        ?.second
        ?.substringAfterLast('/')
        ?.lowercase()
        .orEmpty()
