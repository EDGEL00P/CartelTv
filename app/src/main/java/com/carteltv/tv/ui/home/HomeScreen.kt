@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.carteltv.tv.ui.home
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.LiveChannels
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.VodCatalogCache
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.data.youtube.YouTubeApiClient
import com.carteltv.tv.engine.stability.NotificationMirror
import com.carteltv.tv.nav.AppSection
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.nav.SectionNav
import com.carteltv.tv.ui.catalog.CatalogRow
import com.carteltv.tv.ui.catalog.loadCatalogRows
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableNoIndication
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Listings turn over on the half hour; "on now" is re-read this often, so the shelf stays honest without a request storm. */
private const val GUIDE_SLOT_MS = 10 * 60_000L

private const val HOUR_MS = 3_600_000L

/** "Updated 1:05 PM" in place of the detail line once the reading is old, with the weekday once it is not today's. */
private fun staleNote(
    ctx: Context,
    nowMs: Long,
    fetchedAtMs: Long,
    offsetSec: Int,
): String? {
    if (!weatherIsStale(nowMs, fetchedAtMs, AppPreferences.weatherRefreshMin)) return null
    val offset = ZoneOffset.ofTotalSeconds(offsetSec)
    val fetched = Instant.ofEpochMilli(fetchedAtMs).atOffset(offset)
    val time = VenueWeather.localTime(fetchedAtMs, offsetSec, AppPreferences.clock24)
    val sameDay = fetched.toLocalDate() == Instant.ofEpochMilli(nowMs).atOffset(offset).toLocalDate()
    val day = if (sameDay) "" else fetched.format(DateTimeFormatter.ofPattern("EEE ", Locale.getDefault()))
    return ctx.getString(R.string.home_weather_updated, day + time)
}

/**
 * Day/night at the forecast's location, from its sunrise/sunset rather than the API's `is_day` snapshot.
 * The snapshot is only refreshed on [AppPreferences.weatherRefreshMin], so the widget's sun/moon glyph would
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
    val rise = runCatching { LocalDateTime.parse(sunriseIso.take(16)) }.getOrNull() ?: return null
    val set = runCatching { LocalDateTime.parse(sunsetIso.take(16)) }.getOrNull() ?: return null
    return !localNow.isBefore(rise) && localNow.isBefore(set)
}

@Composable
fun HomeScreen(
    homeResetTick: Int = 0,
    onPlay: (url: String, title: String, refId: String) -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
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
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) recentsHash++
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val recentsV2 = remember(recentsHash) { AppPreferences.recentEntries() }
    val started = rememberAppStarted()
    // Continue-watching entries the player saved without a poster get real artwork here: a
    // Cinemeta→TMDB lookup per title (GuideMetadata caches and gates), silent on a miss.
    var cwArt by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    // Saved titles, plus what Trakt knows: the watchlist and the last week's episodes of the viewer's shows.
    val saved = remember(recentsHash) { AppPreferences.libraryEntries() }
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
    var ytTrending by remember { mutableStateOf(listOf<YouTubeApiClient.YouTubeVideo>()) }
    var recommended by remember { mutableStateOf(listOf<StremioClient.Metum>()) }
    // Until each of these has answered once, an empty Home is still loading rather than empty.
    var catalogSettled by remember { mutableStateOf(false) }
    var librarySettled by remember { mutableStateOf(false) }
    var scoresSettled by remember { mutableStateOf(false) }
    LaunchedEffect(provider) {
        if (provider == null) movieRows = loadCatalogRows("movie", 1) + loadCatalogRows("series", 1)
        catalogSettled = true
    }
    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        ytTrending =
            suspendRunCatching {
                YouTubeApiClient
                    .homeFeed()
                    .firstOrNull()
                    ?.videos
                    .orEmpty()
            }.getOrDefault(emptyList())
    }
    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        val key = AppPreferences.tmdbKey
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
                            imdbRating = c.rating?.let { "%.1f".format(it) },
                        )
                    }
                }.getOrDefault(emptyList())
            }
    }
    var place by remember(AppPreferences.weatherLat, AppPreferences.weatherLon) { mutableStateOf(Place.current()) }
    var forecast by remember(place.lat, place.lon) { mutableStateOf<Forecast?>(null) }
    var fallbackWeather by remember(place.lat, place.lon) { mutableStateOf<WeatherClient.Conditions?>(null) }
    LaunchedEffect(place.lat, place.lon, forecast == null, started) {
        if (!started || forecast != null) {
            fallbackWeather = null
            return@LaunchedEffect
        }
        // Give the richer forecast a head start; only pay for the lightweight fallback when it fails.
        delay(3_000)
        if (forecast == null) fallbackWeather = WeatherClient.cachedCurrent(place.lat, place.lon)
    }
    LaunchedEffect(place.lat, place.lon, started) {
        if (!started) return@LaunchedEffect
        while (true) {
            WeatherService.forecast(place.lat, place.lon)?.let { forecast = it }
            delay(AppPreferences.weatherRefreshMin * 60_000L)
        }
    }
    // Weather follows where the box is: its own Wi-Fi fix, else its IP, unless a city was picked by hand. The
    // country picks the holiday calendar regardless.
    var country by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        val auto = AppPreferences.weatherAuto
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
                AppPreferences.sportsFavoriteLeague,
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
        watchNext = if (AppPreferences.showWatchNext) WatchNextRepository.load(ctx) else emptyList()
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
            suspendRunCatching { LiveChannels.all(c) }.onSuccess { channels = it }
            suspendRunCatching { VodCatalogCache.all(c) }.onSuccess { movies = it }
            librarySettled = true
            delay(10 * 60_000L)
        }
    }
    // The names of the provider's film categories; without them Home falls back to a single Movies row.
    LaunchedEffect(provider) {
        provider?.let { c -> suspendRunCatching { c.movieCategories() }.onSuccess { vodCategories = it } }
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
            maxAge = com.carteltv.tv.data.espn.ScoreRefreshPolicy.SHARE_MS
            delay(
                com.carteltv.tv.data.espn.ScoreRefreshPolicy
                    .nextDelayMs(scores.values.flatten(), System.currentTimeMillis()),
            )
        }
    }
    // The Live now shelf's channels. PIN-locked groups stay off Home, as they stay out of the guide's lists.
    val ownChannels =
        remember(recentsHash, recentsV2) {
            AppPreferences.favIds() + recentsV2.map { it.ref }.filter { it.startsWith("live:") }
        }
    val liveChannels =
        remember(channels, recentsHash, recentsV2) {
            val locked = AppPreferences.channelGroupConfig().locked
            ownChannelsFirst(
                channels.filterNot { it.categoryId in locked },
                favourites = AppPreferences.favIds(),
                recent = recentsV2.map { it.ref },
                limit = LIVE_SHELF_CHANNELS,
            ) { "live:${it.streamId}" }
        }
    // What each of them is airing now.
    var guide by remember { mutableStateOf<Map<Long, NowOn>>(emptyMap()) }
    val guideSlot = now.time / GUIDE_SLOT_MS
    LaunchedEffect(liveChannels, guideSlot) {
        val c = ProviderSession.current ?: return@LaunchedEffect
        val freshGuide =
            coroutineScope {
                liveChannels
                    .map { s ->
                        async {
                            val e = suspendRunCatching { c.shortEpg(s.streamId, 2).firstOrNull() }.getOrNull()
                            val title = e?.title?.takeIf { it.isNotBlank() } ?: return@async null
                            val from = e.startTs?.toLongOrNull()
                            val to = e.stopTs?.toLongOrNull()
                            val nowS = System.currentTimeMillis() / 1000
                            val p =
                                if (from != null && to != null &&
                                    to > from
                                ) {
                                    ((nowS - from).toFloat() / (to - from)).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                            s.streamId to NowOn(GuideModel.cleanTitle(title), p)
                        }
                    }.awaitAll()
                    .filterNotNull()
                    .toMap()
            }
        if (ProviderSession.current === c) guide = freshGuide
    }

    var onboard by remember { mutableStateOf(if (AppPreferences.onboardingDone()) -1 else 0) }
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

    val apps = InstalledAppsCache.apps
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
                        localTime = VenueWeather.localTime(now.time, f.utcOffsetSec, AppPreferences.clock24),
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
                        localTime = VenueWeather.localTime(now.time, w.utcOffsetSec, AppPreferences.clock24),
                        highC = w.highC,
                        lowC = w.lowC,
                        detail =
                            staleNote(ctx, now.time, w.fetchedAtMs, w.utcOffsetSec) ?: resources.getString(R.string.home_humidity, w.humidity),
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
                onEmpty = { SectionNav.go(AppSection.APPS) },
            )
        }
        // Follow and alert changes from the sheet land with the next scores poll; nothing on Home needs them sooner.
        heroGame?.let { (lg, g) ->
            GameSheet(lg, g, onDismiss = { heroGame = null }, onChanged = {})
        }

        val pulseMs = NotificationMirror.lastPulseMs
        var showNotice by remember(pulseMs) {
            mutableStateOf(pulseMs > 0 && System.currentTimeMillis() - pulseMs < 5_000L)
        }
        LaunchedEffect(pulseMs) {
            if (pulseMs > 0) {
                val remaining = 5_000L - (System.currentTimeMillis() - pulseMs)
                if (remaining > 0) {
                    showNotice = true
                    delay(remaining)
                }
                showNotice = false
            }
        }
        // The notice this pulse raised. It outlives the mirror list, so the banner still has one to fade out on.
        val notice = remember(pulseMs) { NotificationMirror.items.firstOrNull() }
        notice?.let { n ->
            // Fades and rises together on the house mid curve instead of popping in and out.
            AnimatedVisibility(
                visible = showNotice,
                enter = fadeIn(ThemeSpec.Motion.tweenMid()) + slideInVertically(ThemeSpec.Motion.tweenMid()) { it / 2 },
                exit = fadeOut(ThemeSpec.Motion.tweenMid()) + slideOutVertically(ThemeSpec.Motion.tweenMid()) { -it / 2 },
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Row(
                        Modifier
                            .padding(top = ThemeSpec.Layout.onboardingTopInset)
                            .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                            .background(
                                Brush.verticalGradient(
                                    listOf(ThemeSemantics.surfaceModal.copy(alpha = 0.98f), ThemeSemantics.surfaceRaised.scaleAlpha(0.96f)),
                                ),
                            ).border(ThemeSpec.Glass.rimWidth, ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.corner))
                            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                n.title.ifBlank { n.pkg },
                                fontSize = ThemeSpec.Type.meta,
                                color = ThemeSemantics.textEmphatic,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 520.dp),
                            )
                            if (n.text.isNotBlank()) {
                                Text(
                                    n.text,
                                    fontSize = ThemeSpec.Type.label,
                                    color = ThemeSemantics.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 520.dp),
                                )
                            }
                        }
                    }
                }
            }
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
                AppPreferences.setOnboardingDone()
                onboard = -1
            }
        }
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
            Triple(
                "01",
                stringResource(R.string.home_lesson_options_title),
                stringResource(R.string.home_lesson_options_body),
            ),
            Triple(
                "02",
                stringResource(R.string.home_lesson_nav_title),
                stringResource(R.string.home_lesson_nav_body),
            ),
            Triple(
                "03",
                stringResource(R.string.home_lesson_settings_title),
                stringResource(R.string.home_lesson_settings_body),
            ),
        )
    val (glyph, head, body) = lessons[step.coerceIn(0, lessons.lastIndex)]
    val ctaReq = remember { FocusRequester() }
    LaunchedEffect(Unit) { suspendRunCatching { ctaReq.awaitFocus() } }
    androidx.activity.compose.BackHandler(enabled = true) { onFinish() }

    Box(
        Modifier
            .fillMaxSize()
            .trapFocus()
            .background(ThemeSemantics.scrimModal)
            .enterScene(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(ThemeSpec.Layout.onboardingWidth).padding(horizontal = ThemeSpec.Space.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                lessons.indices.forEach { i ->
                    Box(
                        Modifier
                            .width(if (i == step) 34.dp else 18.dp)
                            .height(5.dp)
                            .background(
                                if (i ==
                                    step
                                ) {
                                    ThemeSemantics.accent
                                } else {
                                    ThemeSemantics.hairline
                                },
                                RoundedCornerShape(ThemeSpec.Card.cornerSm),
                            ),
                    )
                }
            }
            Spacer(Modifier.height(42.dp))
            // A deco numeral, not a selection: accent stays for the active step marker above it.
            Text(
                glyph,
                fontSize = ThemeSpec.Type.display,
                color = ThemeSemantics.textSecondary,
                fontWeight = FontWeight.Thin,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(ThemeSpec.Space.lg))
            Text(
                head,
                fontSize = ThemeSpec.Type.display,
                fontWeight = FontWeight.Bold,
                color = ThemeSemantics.textEmphatic,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(ThemeSpec.Space.cozy))
            Text(body, fontSize = ThemeSpec.Type.body, color = ThemeSemantics.textPrimary, textAlign = TextAlign.Center, lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.body, 1.4f))
            Spacer(Modifier.height(46.dp))
            var ctaFocused by remember { mutableStateOf(false) }
            val isLast = step == lessons.lastIndex
            Text(
                if (isLast) stringResource(R.string.home_get_started) else stringResource(R.string.home_continue),
                fontSize = ThemeSpec.Type.meta,
                fontWeight = FontWeight.Bold,
                color = if (ctaFocused) ThemeSemantics.textInverse else ThemeSemantics.accent,
                modifier =
                    Modifier
                        .focusRequester(ctaReq)
                        .focusLift(focusScaleState(ctaFocused, ThemeSpec.Focus.liftCompact))
                        .clip(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                        .background(if (ctaFocused) ThemeSemantics.accent else Color.Transparent)
                        .focusRing(ctaFocused, RoundedCornerShape(ThemeSpec.Card.cornerLg))
                        .onFocusChanged { ctaFocused = it.isFocused }
                        .clickableNoIndication { if (isLast) onFinish() else onNext(step + 1) }
                        .padding(horizontal = ThemeSpec.Layout.onboardingButtonPadding, vertical = ThemeSpec.Space.cozy),
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(ThemeSpec.Space.sm))
            Text(
                stringResource(com.carteltv.tv.R.string.home_continue_skip),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}
