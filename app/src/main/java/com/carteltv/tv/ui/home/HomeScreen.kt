@file:OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.carteltv.tv.ui.home
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.alert.KickoffAlertScheduler
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.apps.InstalledAppsCache
import com.carteltv.tv.data.discovery.DiscoveryFeeds
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.espn.GameChannelFinder
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.ScoreRefreshPolicy
import com.carteltv.tv.data.espn.ScoreboardRepository
import com.carteltv.tv.data.events.Holidays
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.stremio.StremioClient
import com.carteltv.tv.data.trakt.TraktAuth
import com.carteltv.tv.data.trakt.TraktClient
import com.carteltv.tv.data.watch.WatchNextItem
import com.carteltv.tv.data.watch.WatchNextRepository
import com.carteltv.tv.data.weather.Forecast
import com.carteltv.tv.data.weather.Place
import com.carteltv.tv.data.weather.VenueWeather
import com.carteltv.tv.data.weather.WeatherClient
import com.carteltv.tv.data.weather.WeatherService
import com.carteltv.tv.data.weather.WeatherUnits
import com.carteltv.tv.data.xtream.EpgIndexDatabase
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.LiveChannels
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.VodCatalogCache
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.data.youtube.YouTubeCatalog
import com.carteltv.tv.data.youtube.YouTubeVideo
import com.carteltv.tv.engine.stability.BackgroundWorkScheduler
import com.carteltv.tv.engine.stability.SafeMode
import com.carteltv.tv.engine.stability.NotificationMirror
import com.carteltv.tv.nav.AppSection
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.nav.SectionNav
import com.carteltv.tv.ui.catalog.CatalogRow
import com.carteltv.tv.ui.catalog.loadCatalogRows
import com.carteltv.tv.ui.components.DeckBannerTop
import com.carteltv.tv.ui.components.DeckButton
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.rememberAppStarted
import com.carteltv.tv.ui.components.rememberClock
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.hero.bigEvents
import com.carteltv.tv.ui.hero.showUpcomingHolidays
import com.carteltv.tv.ui.live.GuideMetadata
import com.carteltv.tv.ui.nav.AppListChanges
import com.carteltv.tv.ui.nav.AppOverlayHost
import com.carteltv.tv.ui.nav.HomeMenuSpec
import com.carteltv.tv.ui.nav.HomePinSpec
import com.carteltv.tv.ui.sports.GameSheet
import com.carteltv.tv.ui.theme.*
import com.carteltv.tv.ui.weather.nowcastText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Listings turn over on the half hour; "on now" is re-read this often, so the shelf stays honest without a request storm. */
private const val GUIDE_SLOT_MS = 10 * 60_000L

/** "Updated 1:05 PM" in place of the detail line once the reading is old, with the weekday once it is not today's. */
private fun staleNote(
    ctx: Context,
    nowMs: Long,
    fetchedAtMs: Long,
    offsetSec: Int,
): String? {
    if (!weatherIsStale(nowMs, fetchedAtMs, AppPreferences.weather.weatherRefreshMin)) return null
    val offset = ZoneOffset.ofTotalSeconds(offsetSec)
    val fetched = Instant.ofEpochMilli(fetchedAtMs).atOffset(offset)
    val time = VenueWeather.localTime(fetchedAtMs, offsetSec, AppPreferences.general.clock24)
    val sameDay = fetched.toLocalDate() == Instant.ofEpochMilli(nowMs).atOffset(offset).toLocalDate()
    val day = if (sameDay) "" else fetched.format(DateTimeFormatter.ofPattern("EEE ", Locale.getDefault()))
    return ctx.getString(R.string.home_weather_updated, day + time)
}

/**
 * Day/night at the forecast's location, from its sunrise/sunset rather than the API's `is_day` snapshot.
 * The snapshot is only refreshed on [com.carteltv.tv.data.preferences.WeatherPreferences.weatherRefreshMin], so the widget's sun/moon glyph would
 * otherwise flip late; the Home clock ticks every 10s and rebuilds the glance with this instead.
 */
internal fun isDayAt(
    nowMs: Long,
    forecast: Forecast,
): Boolean {
    val localMs = nowMs + forecast.utcOffsetSec * 1_000L
    val localDate =
        Instant
            .ofEpochMilli(localMs)
            .atOffset(ZoneOffset.UTC)
            .toLocalDate()
            .toString()
    val day = forecast.days.firstOrNull { it.date.take(10) == localDate } ?: return forecast.now.isDay
    return isDayBetween(
        Instant.ofEpochMilli(localMs).atOffset(ZoneOffset.UTC).toLocalDateTime(),
        day.sunrise,
        day.sunset,
    ) ?: forecast.now.isDay
}

/** Null when the feed has no usable sunrise/sunset, e.g. polar day or night. */
internal fun isDayBetween(
    localNow: LocalDateTime,
    sunriseIso: String,
    sunsetIso: String,
): Boolean? {
    val rise = suspendRunCatching { LocalDateTime.parse(sunriseIso.take(16)) }.getOrNull() ?: return null
    val set = suspendRunCatching { LocalDateTime.parse(sunsetIso.take(16)) }.getOrNull() ?: return null
    return !localNow.isBefore(rise) && localNow.isBefore(set)
}

/** [entry] as a shelf card's now line: null when it has no title or has not started yet. */
private fun nowOn(entry: XtreamClient.EpgEntry): NowOn? {
    val title = entry.title?.takeIf { it.isNotBlank() } ?: return null
    val nowS = System.currentTimeMillis() / 1000
    val from = entry.startTs?.toLongOrNull()
    val to = entry.stopTs?.toLongOrNull()
    if (from != null && from > nowS) return null
    return NowOn(GuideModel.cleanTitle(title), from, to)
}

@Composable
fun HomeScreen(
    homeResetTick: Int = 0,
    onPlay: (url: String, title: String, refId: String) -> Unit,
) {
    // A reduced launch composes none of the feed machinery below, so no provider, EPG or vault read can happen here.
    if (SafeMode.active) {
        ReducedHome(homeResetTick)
        return
    }
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val heroFocus = remember { FocusRequester() }
    val homeScope = rememberCoroutineScope()
    // Back on Home asks for its top; the effect further down carries that out, the same way a Home-key reset does.
    var topTick by remember { mutableIntStateOf(0) }
    val now = rememberClock()
    val provider by ProviderSession.currentFlow.collectAsStateWithLifecycle()
    // Keyed on the provider, so one account's lists never stand under another.
    var channels by remember(provider) { mutableStateOf(listOf<XtreamClient.LiveStream>()) }
    var movies by remember(provider) { mutableStateOf(listOf<XtreamClient.VodStream>()) }
    // The provider's film categories, which become Home's catalogue rows.
    var vodCategories by remember(provider) { mutableStateOf(listOf<XtreamClient.Category>()) }
    var scores by remember { mutableStateOf<Map<String, List<EspnScoreboardClient.Score>>>(emptyMap()) }
    var watchNext by remember { mutableStateOf(listOf<WatchNextItem>()) }
    var recentsHash by remember { mutableIntStateOf(0) }
    var activeMenu by remember { mutableStateOf<HomeMenuSpec?>(null) }
    var activePin by remember { mutableStateOf<HomePinSpec?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) recentsHash++
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val recentsV2 = remember(recentsHash) { AppPreferences.watchHistory.recentEntries() }
    val started = rememberAppStarted()
    // Continue-watching entries the player saved without a poster get real artwork here: a
    // Cinemeta→TMDB lookup per title (GuideMetadata caches and gates), silent on a miss.
    var cwArt by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    // Saved titles, plus what Trakt knows: the watchlist and the last week's episodes of the viewer's shows.
    val saved = remember(recentsHash) { AppPreferences.library.entries() }
    var watchlist by remember { mutableStateOf(listOf<TraktClient.WatchlistItem>()) }
    var calendar by remember { mutableStateOf(listOf<TraktClient.CalendarEpisode>()) }
    LaunchedEffect(started, recentsHash) {
        if (!started) return@LaunchedEffect
        if (TraktAuth.client == null) {
            watchlist = emptyList()
            calendar = emptyList()
            return@LaunchedEffect
        }
        suspendRunCatching { TraktAuth.watchlist() }.onSuccess { watchlist = it }
        suspendRunCatching { TraktAuth.recentEpisodes() }.onSuccess { calendar = it }
    }
    val listed = remember(saved, watchlist) { myList(saved, watchlist, CARDS_PER_SHELF) }
    val minuteMs = now.time / 60_000L * 60_000L
    val episodes =
        remember(calendar, minuteMs) {
            airedEpisodes(calendar, minuteMs) { TraktAuth.isEpisodeWatched(it.show, it.season, it.episode) }
        }
    val artless =
        remember(recentsV2, listed, episodes) {
            (
                recentsV2.filter { it.poster.isBlank() }.map { it.title } +
                    listed.filter { it.poster == null }.map { it.title } +
                    episodes.map { it.show }
            ).distinctBy { GuideMetadata.cwArtKey(it) }
        }
    LaunchedEffect(started, artless) {
        if (!started) return@LaunchedEffect
        for (title in artless) {
            val key = GuideMetadata.cwArtKey(title)
            if (cwArt.containsKey(key)) continue
            val res = suspendRunCatching { GuideMetadata.lookup(GuideMetadata.cwLookupTitle(title)) }
            // The frame first: a card is 16:9, and a show's backdrop fills it where its poster would be one cropped slice.
            val art = res.getOrNull()?.let { it.backdrop ?: it.poster } ?: continue
            cwArt = cwArt + (key to art)
        }
    }

    // The game whose options sheet OK opened from the hero; the sheet lives at the root beside StreamPickerHost.
    var heroGame by remember { mutableStateOf<Pair<String, EspnScoreboardClient.Score>?>(null) }
    var movieRows by remember { mutableStateOf<List<CatalogRow>>(emptyList()) }
    var ytTrending by remember { mutableStateOf(listOf<YouTubeVideo>()) }
    var recommended by remember { mutableStateOf(listOf<StremioClient.Metum>()) }
    // Until each of these has answered once, an empty Home is still loading rather than empty.
    var catalogSettled by remember { mutableStateOf(false) }
    var librarySettled by remember { mutableStateOf(false) }
    var scoresSettled by remember { mutableStateOf(false) }
    LaunchedEffect(provider) {
        // Home is one rail per kind among many sources; a kind whose add-ons all failed simply has no rail.
        if (provider == null) {
            movieRows =
                listOf("movie", "series").flatMap { kind ->
                    suspendRunCatching { loadCatalogRows(resources, kind, 1) }.getOrDefault(emptyList())
                }
        }
        catalogSettled = true
    }
    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        ytTrending =
            suspendRunCatching {
                YouTubeCatalog
                    .home()
                    ?.items
                    ?.firstOrNull()
                    ?.videos
                    .orEmpty()
            }.getOrDefault(emptyList())
    }
    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        val key = AppPreferences.debrid.tmdbKey
        recommended =
            if (key.isBlank()) {
                emptyList()
            } else {
                suspendRunCatching {
                    DiscoveryFeeds.row(key, DiscoveryFeeds.Feed.NOW_PLAYING, mixTv = false).map { c ->
                        StremioClient.Metum(
                            id = "tmdb:${c.media}:${c.id}",
                            type = c.media,
                            name = c.title,
                            poster = DiscoveryFeeds.posterUrl(c.poster),
                            background = null,
                            releaseInfo = c.year,
                            imdbRating = c.rating?.figure,
                        )
                    }
                }.getOrDefault(emptyList())
            }
    }
    var place by remember(AppPreferences.weather.weatherLat, AppPreferences.weather.weatherLon) { mutableStateOf(Place.current()) }
    var forecast by remember(place.lat, place.lon) { mutableStateOf<Forecast?>(null) }
    var fallbackWeather by remember(place.lat, place.lon) { mutableStateOf<WeatherClient.Conditions?>(null) }
    LaunchedEffect(place.lat, place.lon, forecast == null, started) {
        if (!started || forecast != null) {
            fallbackWeather = null
            return@LaunchedEffect
        }
        // Give the richer forecast a head start; only pay for the lightweight fallback when it fails.
        delay(3_000)
        if (forecast == null) fallbackWeather = WeatherService.resolvedFallback(place.lat, place.lon)
    }
    LaunchedEffect(place.lat, place.lon, started) {
        if (!started) return@LaunchedEffect
        while (true) {
            WeatherService.resolved(place.lat, place.lon)?.let { forecast = it }
            delay(AppPreferences.weather.weatherRefreshMin * 60_000L)
        }
    }
    // Weather follows where the box is: its own Wi-Fi fix, else its IP, unless a city was picked by hand. The
    // country picks the holiday calendar regardless.
    var country by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        val auto = AppPreferences.weather.weatherAuto
        val here = suspendRunCatching { if (auto) WeatherService.locateAuto(ctx) else WeatherService.locateByIp() }.getOrNull()
        if (auto && here != null && !here.sameSpot(place)) {
            WeatherService.activate(here)
            place = here
        }
        country = here?.countryCode?.ifBlank { null }
            ?: suspendRunCatching { WeatherService.locateByIp() }.getOrNull()?.countryCode?.ifBlank { null }
    }
    val crewTick = KickoffAlertScheduler.version
    val bigGames =
        remember(scores, crewTick, minuteMs) {
            bigEvents(
                scores,
                AppPreferences.sports.sportsFavoriteLeague,
                minuteMs,
                involvesCrew = { league, game -> KickoffAlertScheduler.involvesCrew(ctx, league, game) },
            )
        }
    // Dates and countdowns run on the weather location's clock, so they turn over at its midnight.
    val zone = placeZone(forecast?.utcOffsetSec ?: fallbackWeather?.utcOffsetSec, now.time)
    val today = Instant.ofEpochMilli(now.time).atZone(zone).toLocalDate()
    val holidays = remember(today, country) { Holidays.upcoming(today, Holidays.regionOf(country)) }
    // Re-read on resume (recentsHash bumps), so returning to the launcher is fresh.
    LaunchedEffect(recentsHash) {
        watchNext = if (AppPreferences.general.showWatchNext) WatchNextRepository.load(ctx) else emptyList()
    }
    // Channels and movies: on resume, then on a slow cadence while the launcher is on screen. A failed read keeps
    // what is already shown.
    LaunchedEffect(provider, recentsHash, started) {
        val c = provider
        if (c == null) {
            librarySettled = true
            return@LaunchedEffect
        }
        if (!started) return@LaunchedEffect
        while (true) {
            // Side by side: two separate downloads, and one must not wait out the other. Each list lands as it
            // arrives; librarySettled waits for both.
            coroutineScope {
                launch { suspendRunCatching { LiveChannels.all(c) }.onSuccess { channels = it } }
                launch { suspendRunCatching { VodCatalogCache.all(c) }.onSuccess { movies = it } }
            }
            librarySettled = true
            delay(10 * 60_000L)
        }
    }
    // The names of the provider's film categories; without them Home falls back to a single Movies row. They come
    // from the shared catalogue copy, so the rows Home already downloads are not asked for a second time.
    LaunchedEffect(provider) {
        provider?.let { c -> suspendRunCatching { VodCatalogCache.categories(c) }.onSuccess { vodCategories = it } }
    }
    // The launcher stays composed behind other apps, so polling is tied to the Activity being started.
    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        var maxAge = 45_000L
        while (true) {
            scores =
                coroutineScope {
                    LeagueCatalog.DEFAULT_LEAGUES
                        .map { (l, p) ->
                            async { l to ScoreboardRepository.scoreboard(p, maxAgeMs = maxAge) }
                        }.awaitAll()
                        .toMap()
                }
            scoresSettled = true
            maxAge = ScoreRefreshPolicy.SHARE_MS
            delay(
                ScoreRefreshPolicy.nextDelayMs(scores.values.flatten(), System.currentTimeMillis()),
            )
        }
    }
    // The Live now shelf's channels. PIN-locked groups stay off Home, as they stay out of the guide's lists.
    val ownChannels =
        remember(recentsHash, recentsV2) {
            AppPreferences.library.favIds() + recentsV2.map { it.ref }.filter { it.startsWith("live:") }
        }
    val liveChannels =
        remember(channels, recentsHash, recentsV2) {
            val locked = AppPreferences.provider.channelGroupConfig().locked
            ownChannelsFirst(
                channels.filterNot { it.categoryId in locked },
                favourites = AppPreferences.library.favIds(),
                recent = recentsV2.map { it.ref },
                limit = LIVE_SHELF_CHANNELS,
            ) { "live:${it.streamId}" }
        }
    // What each of them is airing now, from the synced guide. The panel is asked only about channels the guide does
    // not cover, and never while a player is open: Home stays composed behind the player, and a burst of guide calls
    // to the panel that is serving the stream is what IPTV players are told to avoid during playback.
    var guide by remember { mutableStateOf<Map<Long, NowOn>>(emptyMap()) }
    val guideSlot = now.time / GUIDE_SLOT_MS
    LaunchedEffect(liveChannels, guideSlot) {
        val c = ProviderSession.current ?: return@LaunchedEffect
        val stored =
            withContext(Dispatchers.IO) {
                val nowMs = System.currentTimeMillis()
                val db = EpgIndexDatabase.get(ctx)
                liveChannels
                    .mapNotNull { s ->
                        db
                            .programsFor(s.streamId, nowMs)
                            .firstOrNull()
                            ?.let(::nowOn)
                            ?.let { s.streamId to it }
                    }.toMap()
            }
        if (ProviderSession.current === c) guide = stored
        val missing = liveChannels.filter { it.streamId !in stored }
        if (missing.isEmpty()) return@LaunchedEffect
        BackgroundWorkScheduler.awaitNoPlayback()
        val fetched =
            coroutineScope {
                missing
                    .map { s ->
                        async {
                            suspendRunCatching { c.shortEpg(s.streamId, 2).firstOrNull() }
                                .getOrNull()
                                ?.let(::nowOn)
                                ?.let { s.streamId to it }
                        }
                    }.awaitAll()
                    .filterNotNull()
                    .toMap()
            }
        if (ProviderSession.current === c) guide = stored + fetched
    }

    var onboard by remember { mutableStateOf(if (AppPreferences.home.onboardingDone()) -1 else 0) }
    val overlayActive = onboard >= 0 || activeMenu != null || activePin != null
    // Back, and the Home key's reset, return to the top of Home: the list home and the hero holding the floor.
    BackHandler(enabled = !overlayActive) { topTick++ }
    // Composed after a reset, Home already starts at its top; only a later one has anything to do.
    val tickAtEntry = remember { homeResetTick }
    LaunchedEffect(homeResetTick, topTick) {
        if (homeResetTick != tickAtEntry || topTick > 0) {
            heroFocus.awaitFocus()
        }
    }

    val apps = InstalledAppsCache.apps.filter { !it.system }
    val weather =
        remember(place, forecast, fallbackWeather, now) {
            // Weather from the full forecast, or from the lightweight fallback when the forecast failed.
            // The city alone: the region after the comma never fits the widget.
            val placeName =
                place.name
                    .substringBefore(',')
                    .trim()
                    .ifBlank { resources.getString(R.string.home_your_location) }
            val reading =
                forecast?.let { f ->
                    val localNow = Instant.ofEpochMilli(now.time).atOffset(ZoneOffset.ofTotalSeconds(f.utcOffsetSec)).toLocalDateTime()
                    // The day by the location's date: a cached forecast can still start at yesterday.
                    val day = f.days.firstOrNull { it.date.take(10) == localNow.toLocalDate().toString() }
                    val isDay = isDayAt(now.time, f)
                    WeatherNow(
                        tempC = f.now.tempC,
                        code = f.now.code,
                        isDay = isDay,
                        phase = dayPhaseOf(localNow, day?.sunrise, day?.sunset, isDay),
                        place = placeName,
                        localTime = VenueWeather.localTime(now.time, f.utcOffsetSec, AppPreferences.general.clock24),
                        highC = day?.maxC,
                        lowC = day?.minC,
                        detail =
                            staleNote(ctx, now.time, f.fetchedAtMs, f.utcOffsetSec)
                                ?: f.nowcastText(ctx)
                                ?: resources.getString(R.string.home_feels_like, WeatherUnits.temp(f.now.feelsC)),
                    )
                } ?: fallbackWeather?.let { w ->
                    WeatherNow(
                        tempC = w.tempC,
                        code = w.code,
                        isDay = w.isDay,
                        phase = if (w.isDay) DayPhase.DAY else DayPhase.NIGHT,
                        place = placeName,
                        localTime = VenueWeather.localTime(now.time, w.utcOffsetSec, AppPreferences.general.clock24),
                        highC = w.highC,
                        lowC = w.lowC,
                        detail =
                            staleNote(ctx, now.time, w.fetchedAtMs, w.utcOffsetSec)
                                ?: resources.getString(R.string.home_humidity, w.humidity),
                    )
                }
            reading
        }
    // A live game plays on the viewer's own channel that carries it, or opens Sports; any other opens its options.
    val openGame: (String, EspnScoreboardClient.Score) -> Unit = { league, game ->
        if (game.state != "in") {
            heroGame = league to game
        } else {
            homeScope.launch {
                val match = GameChannelFinder.best(ctx, game, league)
                val client = ProviderSession.current
                if (match != null && client != null) {
                    onPlay(client.liveUrl(match.stream.streamId), match.stream.name, "live:${match.stream.streamId}")
                } else {
                    SectionNav.go(AppSection.SPORTS)
                }
            }
        }
    }
    val shelves =
        remember(
            recentsHash,
            recentsV2,
            scores,
            bigGames,
            crewTick,
            liveChannels,
            ownChannels,
            listed,
            episodes,
            movies,
            vodCategories,
            guide,
            watchNext,
            movieRows,
            cwArt,
            apps,
            ytTrending,
            recommended,
            AppListChanges.revision,
        ) {
            buildHomeShelves(
                ctx = ctx,
                recents = recentsV2,
                watchNext = watchNext,
                scores = scores,
                bigGames = bigGames,
                channels = liveChannels,
                ownChannels = ownChannels,
                listed = listed,
                episodes = episodes,
                followed = { league, game -> KickoffAlertScheduler.involvesCrew(ctx, league, game) },
                onOpen = { Nav.push(it) },
                onNow = guide,
                vodCategories = vodCategories,
                movies = movies,
                cine = movieRows,
                apps = apps,
                cwArt = cwArt,
                ytTrending = ytTrending,
                recommended = recommended,
                onPlay = onPlay,
                onCine = { m ->
                    Nav.push(Route.Meta(m.type ?: "movie", m.id, m.name, m.poster))
                },
                onGame = openGame,
                onChanged = { recentsHash++ },
                onAppMenu = { activeMenu = it },
                onAppPin = { activePin = it },
            )
        }

    Box(Modifier.fillMaxSize()) {
        // Nothing of Home composes behind the first-run tour, so no app row shows until it is finished.
        if (onboard < 0) {
            HomeDeck(
                shelves = shelves,
                weather = weather,
                holidays = holidays,
                onHolidays = { showUpcomingHolidays(ctx, today, Holidays.regionOf(country)) },
                zone = zone,
                settled = catalogSettled && librarySettled && scoresSettled,
                nowMs = now.time,
                heroFocus = heroFocus,
                entryEnabled = !overlayActive,
                resetTick = homeResetTick + topTick,
                onGameOptions = { league, game -> heroGame = league to game },
                onEmpty = { SectionNav.openAppsMenu() },
            )
        }
        // Follow and alert changes from the sheet land with the next scores poll; nothing on Home needs them sooner.
        heroGame?.let { (lg, g) ->
            GameSheet(lg, g, onDismiss = { heroGame = null }, onChanged = {})
        }

        val pulseMs = NotificationMirror.lastPulseMs
        val noticeWindowMs = 6_000L
        var showNotice by remember(pulseMs) {
            mutableStateOf(pulseMs > 0 && System.currentTimeMillis() - pulseMs < noticeWindowMs)
        }
        var drain by remember(pulseMs) { mutableFloatStateOf(1f) }
        LaunchedEffect(pulseMs) {
            if (pulseMs <= 0) return@LaunchedEffect
            val start = System.currentTimeMillis()
            showNotice = true
            while (true) {
                val elapsed = System.currentTimeMillis() - start
                if (elapsed >= noticeWindowMs) break
                drain = 1f - elapsed / noticeWindowMs.toFloat()
                delay(50)
            }
            showNotice = false
        }
        // The notice this pulse raised, tracked live in the mirror so an update to the same notification
        // lands in the banner while it shows. The snapshot outlives removal, so there is one to fade out on.
        val pulsed = remember(pulseMs) { NotificationMirror.items.firstOrNull() }
        val notice = pulsed?.let { p -> NotificationMirror.items.firstOrNull { it.key == p.key } ?: p }
        notice?.let { n ->
            NoticeBanner(
                notice = n,
                visible = showNotice,
                drain = { drain },
                nowMs = now.time,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }

        AppOverlayHost(
            menu = activeMenu,
            onMenuDismiss = { activeMenu = null },
            pin = activePin,
            onPinClose = { activePin = null },
            onChanged = { recentsHash++ },
        )

        if (onboard >= 0) {
            OnboardingVeil(step = onboard, onNext = { next -> onboard = next }) {
                AppPreferences.home.setOnboardingDone()
                onboard = -1
            }
        }
    }
}

/**
 * Home on a reduced launch: the installed apps, the bar above it and nothing that needs a provider or the vault.
 * Settings is still one Up away on the bar, as on any Home.
 */
@Composable
private fun ReducedHome(resetTick: Int) {
    val ctx = LocalContext.current
    val heroFocus = remember { FocusRequester() }
    val now = rememberClock()
    var activeMenu by remember { mutableStateOf<HomeMenuSpec?>(null) }
    var activePin by remember { mutableStateOf<HomePinSpec?>(null) }
    val apps = InstalledAppsCache.apps.filter { !it.system }
    val shelf =
        remember(apps) {
            appsShelf(ctx, apps, onAppMenu = { activeMenu = it }, onAppPin = { activePin = it }, onChanged = {})
        }
    Box(Modifier.fillMaxSize()) {
        HomeDeck(
            shelves = listOfNotNull(shelf),
            weather = null,
            holidays = emptyList(),
            onHolidays = {},
            zone = ZoneId.systemDefault(),
            settled = true,
            nowMs = now.time,
            heroFocus = heroFocus,
            entryEnabled = activeMenu == null && activePin == null,
            resetTick = resetTick,
            onGameOptions = { _, _ -> },
            onEmpty = {},
            reduced = true,
        )
        AppOverlayHost(
            menu = activeMenu,
            onMenuDismiss = { activeMenu = null },
            pin = activePin,
            onPinClose = { activePin = null },
            onChanged = {},
        )
        ReducedModeNotice(
            Modifier
                .align(Alignment.TopStart)
                .padding(start = ThemeSpec.Safe.horizontal, top = DeckBannerTop + ThemeSpec.Space.md),
        )
    }
}

/** Why this Home is bare. Not focusable: the remote never lands on a notice. */
@Composable
private fun ReducedModeNotice(modifier: Modifier = Modifier) {
    Column(
        modifier
            .widthIn(max = 460.dp)
            .floatingPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
            .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.md),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
    ) {
        Text(
            stringResource(R.string.home_reduced_title),
            fontSize = ThemeSpec.Type.label,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.SemiBold,
            color = ThemeSemantics.accent,
            maxLines = 1,
        )
        Text(
            stringResource(R.string.home_reduced_notice),
            fontSize = ThemeSpec.Type.meta,
            lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.meta, 1.35f),
            color = ThemeSemantics.textSecondary,
        )
    }
}

@Composable
private fun OnboardingVeil(
    step: Int,
    onNext: (Int) -> Unit,
    onFinish: () -> Unit,
) {
    val lessons =
        listOf(
            stringResource(R.string.home_lesson_options_title) to stringResource(R.string.home_lesson_options_body),
            stringResource(R.string.home_lesson_nav_title) to stringResource(R.string.home_lesson_nav_body),
            stringResource(R.string.home_lesson_settings_title) to stringResource(R.string.home_lesson_settings_body),
        )
    val (head, body) = lessons[step.coerceIn(0, lessons.lastIndex)]
    val ctaReq = remember { FocusRequester() }
    LaunchedEffect(Unit) { suspendRunCatching { ctaReq.awaitFocus() } }
    BackHandler(enabled = true) { onFinish() }

    Box(
        Modifier
            .fillMaxSize()
            .trapFocus()
            .background(ThemeSemantics.scrimModal),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(ThemeSpec.Layout.pageWidth).padding(horizontal = ThemeSpec.Space.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                lessons.indices.forEach { i ->
                    Box(
                        Modifier
                            .width(if (i == step) 34.dp else 18.dp)
                            .height(5.dp)
                            .background(if (i == step) ThemeSemantics.accent else ThemeSemantics.hairline),
                    )
                }
            }
            Spacer(Modifier.height(ThemeSpec.Space.xl * 2))
            Text(
                head,
                fontSize = ThemeSpec.Type.display,
                fontWeight = FontWeight.Bold,
                color = ThemeSemantics.textEmphatic,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(ThemeSpec.Space.cozy))
            Text(
                body,
                fontSize = ThemeSpec.Type.body,
                color = ThemeSemantics.textPrimary,
                textAlign = TextAlign.Center,
                lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.body, 1.4f),
            )
            Spacer(Modifier.height(ThemeSpec.Space.xl * 2))
            val isLast = step == lessons.lastIndex
            DeckButton(
                stringResource(if (isLast) R.string.home_go_home else R.string.home_continue),
                primary = true,
                modifier = Modifier.focusRequester(ctaReq),
            ) { if (isLast) onFinish() else onNext(step + 1) }
            Spacer(Modifier.height(ThemeSpec.Space.sm))
            Text(
                stringResource(R.string.home_continue_skip),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
