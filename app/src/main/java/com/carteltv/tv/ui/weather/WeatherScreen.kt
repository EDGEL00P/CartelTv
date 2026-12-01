package com.carteltv.tv.ui.weather

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.weather.Confidence
import com.carteltv.tv.data.weather.ConvRisk
import com.carteltv.tv.data.weather.DeviceLocation
import com.carteltv.tv.data.weather.EnsembleRain
import com.carteltv.tv.data.weather.EnsembleRainService
import com.carteltv.tv.data.weather.Forecast
import com.carteltv.tv.data.weather.Lightning
import com.carteltv.tv.data.weather.MarineService
import com.carteltv.tv.data.weather.MarineWeather
import com.carteltv.tv.data.weather.OfficialAlert
import com.carteltv.tv.data.weather.OfficialAlerts
import com.carteltv.tv.data.weather.Place
import com.carteltv.tv.data.weather.Sky
import com.carteltv.tv.data.weather.StationObs
import com.carteltv.tv.data.weather.StormReport
import com.carteltv.tv.data.weather.StormTracker
import com.carteltv.tv.data.weather.Threat
import com.carteltv.tv.data.weather.WeatherAlertMonitor
import com.carteltv.tv.data.weather.WeatherDay
import com.carteltv.tv.data.weather.WeatherHour
import com.carteltv.tv.data.weather.WeatherObservations
import com.carteltv.tv.data.weather.WeatherService
import com.carteltv.tv.data.weather.WeatherUnits
import com.carteltv.tv.ui.components.FilterChip
import com.carteltv.tv.ui.components.PageError
import com.carteltv.tv.ui.components.PageLoading
import com.carteltv.tv.ui.components.SectionTitle
import com.carteltv.tv.ui.components.SubNavDivider
import com.carteltv.tv.ui.components.SubNavTab
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.entryFocus
import com.carteltv.tv.ui.components.rememberAppStarted
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.components.scrollEdgeFade
import com.carteltv.tv.ui.nav.PageChipRow
import com.carteltv.tv.ui.nav.PagePadding
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.WeatherInks
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class Mode(
    @StringRes val labelRes: Int,
) {
    FORECAST(R.string.weather_forecast),
    RADAR(R.string.weather_radar),
    STORMS(R.string.weather_storms),
    SKYSEA(R.string.weather_sky_sea),
}

/** Lets a `goto=radar` launch land straight on the radar page. */
object WeatherDeepLink {
    @Volatile var radar = false

    fun consumeRadar(): Boolean = radar.also { radar = false }
}

private enum class Sheet { LOCATION, OPTIONS }

/**
 * Weather, radar, storms, sun/moon and sea. One screen, four pages: the chip row switches pages, the
 * Location sheet picks or auto-detects the place, the Options sheet owns units, refresh and radar behaviour.
 */
@Composable
fun WeatherScreen() {
    // The page stands on a photograph of the sky, so it reads in light ink whatever the weather is.
    val ctx = LocalContext.current
    var place by remember { mutableStateOf(Place.current()) }
    var forecast by remember { mutableStateOf<Forecast?>(null) }
    var ensemble by remember { mutableStateOf<EnsembleRain?>(null) }
    var radarCells by remember { mutableStateOf<RadarCells?>(null) }
    var failed by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var autoTick by remember { mutableIntStateOf(0) }
    var mode by rememberSaveable { mutableStateOf(Mode.FORECAST) }
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    // The radar link is read here rather than in the initializer above: a restored page skips that lambda, which
    // would ignore the request and leave its flag set for a later, unrelated visit.
    LaunchedEffect(Unit) { if (WeatherDeepLink.consumeRadar()) mode = Mode.RADAR }
    var ambient by remember { mutableStateOf(AppPreferences.weather.weatherAmbient) }
    var showBoltPref by remember { mutableStateOf(AppPreferences.weather.radarLightning) }
    var feedOn by remember { mutableStateOf(AppPreferences.weather.lightningFeed) }
    var station by remember { mutableStateOf<StationObs?>(null) }
    var stationTick by remember { mutableIntStateOf(0) }
    val showBolt = showBoltPref && feedOn
    var marine by remember { mutableStateOf<MarineWeather?>(null) }
    var marineLoading by remember { mutableStateOf(false) }
    val started =
        rememberAppStarted()
    var alerts by remember { mutableStateOf<List<OfficialAlert>?>(null) }
    var alertsFailed by remember { mutableStateOf(false) }
    val radar = remember { RadarState().also { it.recenter(place) } }

    val chipFocus = remember { FocusRequester() }
    val locationFocus = remember { FocusRequester() }
    val optionsFocus = remember { FocusRequester() }
    var opener by remember { mutableStateOf<FocusRequester?>(null) }

    LaunchedEffect(autoTick) {
        if (!AppPreferences.weather.weatherAuto) return@LaunchedEffect
        WeatherService.locateAuto(ctx)?.let {
            if (!it.sameSpot(place)) {
                WeatherService.activate(it)
                place = it
            }
        }
    }
    // The device's own fix beats the IP estimate, which for many ISPs lands on a distant gateway city.
    // The first auto-locate asks for the coarse-location permission; the fix replaces the IP place on grant.
    val locationGrant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) autoTick++
        }
    LaunchedEffect(Unit) {
        if (AppPreferences.weather.weatherAuto && !DeviceLocation.hasPermission(ctx)) {
            locationGrant.launch(DeviceLocation.PERMISSION)
        }
    }
    LaunchedEffect(place.lat, place.lon) {
        radar.recenter(place)
        Lightning.watch(place.lat, place.lon)
        if (AppPreferences.general.weatherAlerts) WeatherAlertMonitor.watch(ctx, place.lat, place.lon) else WeatherAlertMonitor.stop()
        alerts = null
        alertsFailed = false
        station = null
        marine = MarineService.cached(place.lat, place.lon)
    }
    DisposableEffect(Unit) { onDispose { WeatherAlertMonitor.stop() } }
    LaunchedEffect(place.lat, place.lon, refreshTick) {
        val f = WeatherService.forecast(place.lat, place.lon, force = refreshTick > 0)
        failed = f == null
        if (f != null) forecast = f
    }
    LaunchedEffect(place.lat, place.lon, refreshTick) {
        ensemble = EnsembleRainService.forPlace(place.lat, place.lon, force = refreshTick > 0)
    }
    LaunchedEffect(place.lat, place.lon, refreshTick, mode == Mode.SKYSEA) {
        if (mode != Mode.SKYSEA) return@LaunchedEffect
        marineLoading = marine == null
        marine = MarineService.get(place.lat, place.lon, force = refreshTick > 0) ?: marine
        marineLoading = false
    }
    LaunchedEffect(place.lat, place.lon, refreshTick, mode == Mode.STORMS) {
        if (mode == Mode.STORMS) {
            val fetched = OfficialAlerts.fetch(place.lat, place.lon)
            alertsFailed = fetched == null && OfficialAlerts.covered(place.lat, place.lon)
            alerts = fetched ?: alerts
        }
    }
    LaunchedEffect(started) {
        if (started) {
            while (true) {
                delay(AppPreferences.weather.weatherRefreshMin * 60_000L)
                refreshTick++
            }
        }
    }
    LaunchedEffect(started, mode == Mode.RADAR, place.lat, place.lon) {
        if (started && mode == Mode.RADAR) {
            radar.load(place.lat, place.lon)
            radar.computeNowcast()
            radarCells = RadarCells.analyse(radar, place.lat, place.lon)
            while (true) {
                delay(4 * 60_000L)
                radar.load(place.lat, place.lon, force = true)
                radar.computeNowcast()
                radarCells = RadarCells.analyse(radar, place.lat, place.lon)
            }
        }
    }
    // The Storms page reads the same radar state; load it there too so the page works without visiting the map first.
    LaunchedEffect(started, mode == Mode.STORMS, place.lat, place.lon) {
        if (started && mode == Mode.STORMS && radar.manifest == null) {
            radar.load(place.lat, place.lon)
            radar.computeNowcast()
            radarCells = RadarCells.analyse(radar, place.lat, place.lon)
        }
    }
    LaunchedEffect(place.lat, place.lon, refreshTick, stationTick) {
        station =
            if (AppPreferences.weather.weatherUseStation) {
                WeatherObservations.nearest(
                    place.lat,
                    place.lon,
                    force = refreshTick > 0,
                )
            } else {
                null
            }
    }
    DisposableEffect(feedOn, started) {
        val live = feedOn && started
        if (live) Lightning.start(place.lat, place.lon)
        onDispose { if (live) Lightning.stop() }
    }

    val nowMs by produceState(System.currentTimeMillis(), started) {
        if (started) {
            while (true) {
                delay(10_000)
                value =
                    System.currentTimeMillis()
            }
        }
    }
    val report =
        remember(Lightning.version, nowMs, place.lat, place.lon, feedOn) {
            StormTracker.analyze(if (feedOn) Lightning.snapshot() else emptyList(), place.lat, place.lon, nowMs)
        }

    val modelForecast = forecast?.takeIf { abs(it.lat - place.lat) < 0.02 && abs(it.lon - place.lon) < 0.02 }
    val blended = modelForecast?.let { m -> station?.let { m.copy(now = WeatherObservations.blend(m.now, it)) } ?: m }
    val f = blended
    val stationUsed = if (modelForecast != null && blended != null && blended.now != modelForecast.now) station else null
    val outlook = f?.let { StormTracker.outlook(it) }
    val stormAttention =
        if (feedOn && report.threat.ordinal >= Threat.WATCH.ordinal) {
            report.threat.color()
        } else if ((outlook?.peakRisk?.level ?: 0) >= ConvRisk.HIGH.level) {
            outlook?.peakRisk?.color()
        } else {
            null
        }

    BackHandler(enabled = mode != Mode.FORECAST) { mode = Mode.FORECAST }
    LaunchedEffect(sheet) { if (sheet == null) opener?.awaitFocus() }

    Box(Modifier.fillMaxSize()) {
        // The radar page is its own full-bleed map under the bar; every other page stands on the live sky.
        ScreenPage(bleedTop = mode == Mode.RADAR, bleedStart = mode == Mode.RADAR) {
            if (ambient && mode != Mode.RADAR && f != null) WeatherStage(f.now.sky, f.now.isDay, f.now.windKmh, f.now.windDir)
            if (mode == Mode.RADAR) {
                RadarPage(radar, place, showBolt, feedOn, onToggleLightning = {
                    showBoltPref = !showBoltPref
                    AppPreferences.weather.radarLightning =
                        showBoltPref
                })
            } else {
                Column(Modifier.fillMaxSize()) {
                    PageChipRow {
                        Mode.entries.forEach { m ->
                            item(key = m.name) {
                                // Forecast is the entry chip: it takes focus on entry and whenever you come back to that page.
                                SubNavTab(
                                    stringResource(m.labelRes),
                                    mode == m,
                                    icon =
                                        if (m == Mode.STORMS &&
                                            stormAttention != null
                                        ) {
                                            R.drawable.ph_lightning
                                        } else {
                                            null
                                        },
                                    modifier =
                                        if (m ==
                                            Mode.FORECAST
                                        ) {
                                            Modifier.entryFocus(enabled = mode == Mode.FORECAST, requester = chipFocus)
                                        } else {
                                            Modifier
                                        },
                                ) { mode = m }
                            }
                        }
                        item(key = "divider") { SubNavDivider() }
                        item(key = "loc") {
                            FilterChip(
                                stringResource(R.string.weather_location),
                                false,
                                modifier = Modifier.focusRequester(locationFocus),
                            ) {
                                opener = locationFocus
                                sheet = Sheet.LOCATION
                            }
                        }
                        item(key = "opt") {
                            FilterChip(
                                stringResource(R.string.weather_options),
                                false,
                                modifier = Modifier.focusRequester(optionsFocus),
                            ) {
                                opener = optionsFocus
                                sheet =
                                    Sheet.OPTIONS
                            }
                        }
                        item(key = "ref") {
                            FilterChip(stringResource(R.string.weather_refresh), false) {
                                refreshTick++
                                autoTick++
                                radar.index = radar.latestIndex
                            }
                        }
                    }

                    when {
                        f == null && failed -> {
                            PageError(
                                stringResource(R.string.weather_lost_desk) + ". " +
                                    stringResource(R.string.weather_lost_desk_hint),
                            ) { refreshTick++ }
                        }

                        f == null -> {
                            PageLoading()
                        }

                        else -> {
                            LazyVerticalGrid(
                                GridCells.Fixed(WX_COLUMNS),
                                Modifier.fillMaxSize().restoreRowFocus().focusGroup(),
                                contentPadding = PagePadding,
                                verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.gutter),
                                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.gutter),
                            ) {
                                when (mode) {
                                    Mode.FORECAST -> {
                                        forecastItems(
                                            f,
                                            place,
                                            if (feedOn) report else null,
                                            outlook?.peakRisk ?: ConvRisk.NONE,
                                            stationUsed,
                                            ensemble,
                                            nowMs,
                                            onRadar = { mode = Mode.RADAR },
                                            onStorms = { mode = Mode.STORMS },
                                        ) { RadarMap(radar, place, Modifier.fillMaxSize(), lightning = showBolt, lightningWindowMin = 30) }
                                    }

                                    Mode.STORMS -> {
                                        stormItems(
                                            radar,
                                            place,
                                            f,
                                            report,
                                            Lightning.link,
                                            alerts,
                                            OfficialAlerts.covered(place.lat, place.lon),
                                            feedOn,
                                            radarCells,
                                            onEnableFeed = {
                                                AppPreferences.weather.lightningFeed = true
                                                feedOn = true
                                            },
                                            alertsFailed = alertsFailed,
                                        )
                                    }

                                    Mode.SKYSEA -> {
                                        skySeaItems(f, place, marine, marineLoading)
                                    }

                                    Mode.RADAR -> {}
                                }
                            }
                        }
                    }
                }
            }
        }
        when (sheet) {
            Sheet.LOCATION -> {
                LocationSheet(place, f?.elevationM, onPlace = { place = it }, onAutoChanged = { autoTick++ }, onDismiss = {
                    sheet =
                        null
                })
            }

            Sheet.OPTIONS -> {
                OptionsSheet(
                    radar,
                    onAmbient = { ambient = it },
                    onLightning = { showBoltPref = it },
                    onFeed = { feedOn = it },
                    onStation = { stationTick++ },
                    onDismiss = { sheet = null },
                )
            }

            null -> {}
        }
    }
}

@Composable
private fun outlookLine(
    f: Forecast,
    ensemble: EnsembleRain?,
): String {
    val next = f.hours.drop(1).take(12)
    val wetNow = f.now.sky.wet
    val chance = { h: WeatherHour -> ensemble?.at(h.time) }
    if (wetNow) {
        val clear =
            next.firstOrNull { h ->
                chance(h)?.let { it < 0.25 } ?: (h.popPct < 30 && !Sky.of(h.code).wet)
            }
        return if (clear != null) {
            stringResource(R.string.weather_outlook_ease, hourLabel(clear.time))
        } else {
            stringResource(R.string.weather_outlook_wet)
        }
    }
    val wet =
        next.firstOrNull { h ->
            chance(h)?.let { it >= 0.5 } ?: (h.popPct >= 50 || Sky.of(h.code).wet)
        }
    return if (wet != null) {
        stringResource(
            R.string.weather_outlook_likely,
            stringResource(if (Sky.of(wet.code) == Sky.SNOW) R.string.weather_snow else R.string.weather_rain),
            hourLabel(wet.time),
        )
    } else {
        stringResource(R.string.weather_outlook_dry)
    }
}

/** Weather pages are a four-column tile grid; headings, rails and wide cards span the full row. */
internal const val WX_COLUMNS = 4
internal val WX_GAP = ThemeSpec.Space.cozy

internal val weatherFullSpan: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

/** Full-span heading. The grid already insets by the gutter, so this adds no horizontal padding. */
internal fun LazyGridScope.weatherSection(
    key: String,
    @StringRes title: Int,
    @StringRes note: Int? = null,
    titleText: (@Composable () -> String)? = null,
    noteText: (@Composable () -> String)? = null,
) {
    item(key = key, span = weatherFullSpan, contentType = "section") {
        SectionTitle(
            titleText?.invoke() ?: stringResource(title),
            Modifier.fillMaxWidth().padding(top = ThemeSpec.Space.cozy),
            note = noteText?.invoke() ?: note?.let { stringResource(it) },
        )
    }
}

internal fun LazyGridScope.forecastItems(
    f: Forecast,
    place: Place,
    liveReport: StormReport?,
    risk: ConvRisk,
    station: StationObs?,
    ensemble: EnsembleRain?,
    nowMs: Long,
    onRadar: () -> Unit,
    onStorms: () -> Unit,
    radarPreview: @Composable BoxScope.() -> Unit,
) {
    val today = f.days.firstOrNull() ?: return
    val report = liveReport ?: StormTracker.analyze(emptyList(), 0.0, 0.0)
    item(key = "now", span = weatherFullSpan, contentType = "hero") {
        Row(Modifier.fillMaxWidth().padding(top = ThemeSpec.Space.xs), verticalAlignment = Alignment.CenterVertically) {
            NowReadout(f, today, place, station, ensemble, nowMs, Modifier.weight(1f))
            Spacer(Modifier.width(ThemeSpec.Space.md))
            WeatherFocusCard(Modifier.width(320.dp).height(186.dp), onClick = onRadar) {
                radarPreview()
                MapBadge(
                    stringResource(R.string.weather_open_radar),
                    Modifier.align(Alignment.BottomStart).padding(ThemeSpec.Space.sm),
                )
            }
        }
    }

    if (report.threat.ordinal >= Threat.WATCH.ordinal ||
        risk.level >= ConvRisk.HIGH.level
    ) {
        item(key = "storm-banner", span = weatherFullSpan, contentType = "banner") {
            val tint = if (report.threat.ordinal >= Threat.WATCH.ordinal) report.threat.color() else risk.color()
            WeatherFocusCard(Modifier.padding(top = ThemeSpec.Space.xs).fillMaxWidth(), onClick = onStorms) {
                Row(
                    Modifier.padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BoltGlyph(tint, Modifier.size(22.dp))
                    Spacer(Modifier.width(ThemeSpec.Space.cozy))
                    Column(Modifier.weight(1f)) {
                        // The threat colour lives on the bolt, not the words: at body size the accent is about 3.3:1 on this panel.
                        if (report.threat.ordinal >= Threat.WATCH.ordinal) {
                            Text(
                                stringResource(report.threat.labelRes),
                                fontSize = ThemeSpec.Type.body,
                                fontWeight = FontWeight.Bold,
                                color = ThemeSemantics.textEmphatic,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val near =
                                report.nearestKm?.let {
                                    stringResource(
                                        R.string.weather_lightning_near,
                                        WeatherUnits.distance(it),
                                        WeatherUnits.compass(report.nearestBearing ?: 0),
                                    )
                                } ?: ""
                            val eta = report.motion?.etaMin?.let { stringResource(R.string.weather_lightning_eta, it) } ?: ""
                            Text(near + eta, fontSize = ThemeSpec.Type.meta, color = ThemeSemantics.textSecondary, maxLines = 1)
                        } else {
                            Text(
                                stringResource(R.string.weather_storm_potential),
                                fontSize = ThemeSpec.Type.body,
                                fontWeight = FontWeight.Bold,
                                color = ThemeSemantics.textEmphatic,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                stringResource(R.string.weather_storm_conditions),
                                fontSize = ThemeSpec.Type.meta,
                                color = ThemeSemantics.textSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.weather_storms_link),
                        fontSize = ThemeSpec.Type.meta,
                        color = ThemeSemantics.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    weatherSection("hourly-title", R.string.weather_hourly, note = R.string.weather_hourly_note)
    // The hourly ribbon is a time selector, so every hour stays a D-pad stop.
    item(key = "hourly", span = weatherFullSpan, contentType = "rail") { HourlyRibbon(f.hours.take(30), ensemble) }

    weatherSection(
        "days-title",
        R.string.weather_next_days,
        note = R.string.weather_next_days_note,
        titleText = { stringResource(R.string.weather_next_days, f.days.size) },
    )
    val wMin = f.days.minOf { it.minC }
    val wMax = f.days.maxOf { it.maxC }
    val span = max(wMax - wMin, 1.0)
    item(key = "days", span = weatherFullSpan, contentType = "days") {
        Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
            f.days.forEachIndexed { i, d -> DayRow(d, i, wMin, span, nowC = if (i == 0) f.now.tempC else null) }
        }
    }

    weatherSection("conditions-title", R.string.weather_conditions)
    item(key = "daylight", span = { GridItemSpan(2) }, contentType = "wide") { DaylightInstrument(f.now.time, today, f.days.getOrNull(1)) }
    item(key = "wind", span = { GridItemSpan(2) }, contentType = "wide") { WindInstrument(f) }
    item(key = "humidity", contentType = "tile") {
        WeatherTile(
            stringResource(R.string.weather_humidity),
            "${f.now.humidity}%",
            sub = stringResource(R.string.weather_relative),
            gauge = f.now.humidity / 100f,
            gaugeColor = WeatherInks.rain,
        )
    }
    item(key = "dew", contentType = "tile") {
        WeatherTile(stringResource(R.string.weather_dew_point), WeatherUnits.temp(f.now.dewC), sub = comfortWord(f.now.dewC))
    }
    item(key = "pressure", contentType = "tile") {
        WeatherTile(
            stringResource(R.string.weather_pressure),
            WeatherUnits.pressure(f.now.pressureHpa),
            sub = stringResource(R.string.weather_sea_level),
            gauge = ((f.now.pressureHpa - PRESSURE_LOW_HPA) / (PRESSURE_HIGH_HPA - PRESSURE_LOW_HPA)).toFloat(),
        )
    }
    item(key = "uv", contentType = "tile") {
        WeatherTile(
            stringResource(R.string.weather_uv_index),
            "%.1f".format(f.now.uv),
            sub =
                stringResource(
                    R.string.weather_uv_sub,
                    stringResource(WeatherUnits.uvLabelRes(f.now.uv)),
                    "%.0f".format(today.uvMax),
                ),
            gauge = (f.now.uv / UV_SCALE_TOP).toFloat(),
            gaugeColor = WeatherInks.uv(f.now.uv),
        )
    }
    item(key = "precip", span = { GridItemSpan(2) }, contentType = "wide") { PrecipInstrument(f, today) }
    item(key = "visibility", contentType = "tile") {
        WeatherTile(
            stringResource(R.string.weather_visibility),
            WeatherUnits.visibility(f.now.visibilityM),
            sub =
                when {
                    f.now.visibilityM >= 10_000 -> stringResource(R.string.weather_visibility_clear)
                    f.now.visibilityM >= 4_000 -> stringResource(R.string.weather_visibility_moderate)
                    else -> stringResource(R.string.weather_visibility_poor)
                },
            gauge = (f.now.visibilityM / 10_000.0).toFloat(),
        )
    }
    item(key = "cloud", contentType = "tile") {
        WeatherTile(
            stringResource(R.string.weather_cloud_cover),
            "${f.now.cloud}%",
            sub = stringResource(Sky.coverRes(f.now.cloud)),
            gauge = f.now.cloud / 100f,
            gaugeColor = ThemeSemantics.textSecondary,
        )
    }
    item(key = "credits", span = weatherFullSpan, contentType = "footer") {
        Text(
            stringResource(R.string.weather_credits, WeatherUnits.altitude(f.elevationM)),
            fontSize = ThemeSpec.Type.label,
            color = ThemeSemantics.textTertiary,
            modifier = Modifier.padding(vertical = ThemeSpec.Space.md),
        )
    }
}

private const val UV_SCALE_TOP = 11.0
private const val PRESSURE_LOW_HPA = 970.0
private const val PRESSURE_HIGH_HPA = 1050.0

/** How the air feels, from the dew point in °C. */
@Composable
internal fun comfortWord(dewC: Double): String =
    stringResource(
        when {
            dewC < 10 -> R.string.weather_comfort_dry
            dewC < 16 -> R.string.weather_comfort_comfortable
            dewC < 19 -> R.string.weather_comfort_sticky
            dewC < 22 -> R.string.weather_comfort_humid
            else -> R.string.weather_comfort_oppressive
        },
    )

// Now

@Composable
private fun NowReadout(
    f: Forecast,
    today: WeatherDay,
    place: Place,
    station: StationObs?,
    ensemble: EnsembleRain?,
    nowMs: Long,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val nowcast = f.nowcastText(context)?.takeIf { f.nowcast.any { mm -> mm >= 0.1 } }
    val ageSec = ((nowMs - f.fetchedAtMs) / 1000).coerceAtLeast(0)
    // A light, oversized numeral: the reading is the page. The face has no thin weights, so size and tight
    // tracking carry it instead. Both the numeral and its tracking follow the viewer's text scale.
    val numeral = ThemeSpec.Type.temperature * 1.4f
    val numeralTracking = ThemeSpec.Type.trackHeadline * 8f
    Column(modifier) {
        InstrumentLabel(stringResource(R.string.weather_updated, place.name, agoText(context, ageSec)))
        Row(verticalAlignment = Alignment.Top) {
            Text(
                WeatherUnits.tempExact(f.now.tempC).removeSuffix("°"),
                fontSize = numeral,
                fontWeight = FontWeight.Normal,
                fontFamily = ThemeSpec.Font.display,
                letterSpacing = numeralTracking,
                color = ThemeSemantics.textEmphatic,
                maxLines = 1,
                style = TextStyle(lineHeight = numeral, fontFeatureSettings = TABULAR),
            )
            Text(
                WeatherUnits.tempSymbol,
                fontSize = ThemeSpec.Type.titleL,
                color = ThemeSemantics.accentBright,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = ThemeSpec.Space.md, start = ThemeSpec.Space.xs),
                maxLines = 1,
            )
            Spacer(Modifier.width(ThemeSpec.Space.md))
            SkyGlyph(f.now.sky, f.now.isDay, Modifier.padding(top = ThemeSpec.Space.sm).size(80.dp))
        }
        Text(
            Sky.describeRes(f.now.code).let { stringResource(it) },
            fontSize = ThemeSpec.Type.titleL,
            color = ThemeSemantics.textEmphatic,
            fontWeight = FontWeight.SemiBold,
            fontFamily = ThemeSpec.Font.display,
            letterSpacing = ThemeSpec.Type.trackHeadline,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(ThemeSpec.Space.xs))
        Text(
            stringResource(
                R.string.weather_feels,
                WeatherUnits.tempExact(f.now.feelsC),
                WeatherUnits.temp(today.maxC),
                WeatherUnits.temp(today.minC),
            ),
            fontSize = ThemeSpec.Type.meta,
            color = ThemeSemantics.textSecondary,
            maxLines = 1,
        )
        Text(nowcast ?: outlookLine(f, ensemble), fontSize = ThemeSpec.Type.meta, color = ThemeSemantics.accentBright, maxLines = 1)
        Text(
            if (station != null) {
                stringResource(
                    R.string.weather_measured_at,
                    station.name,
                    WeatherUnits.distance(station.distanceKm),
                    station.ageMin,
                )
            } else {
                stringResource(R.string.weather_model_estimate)
            },
            fontSize = ThemeSpec.Type.label,
            color = ThemeSemantics.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// Hourly ribbon

private val HourWidth = 64.dp
private val RibbonHeight = 180.dp
private val IconTop = 26.dp
private val CurveTop = 86.dp
private val CurveDepth = 40.dp
private val FillFloor = 134.dp
private val BarFloor = 158.dp
private val BarMax = 20.dp

/**
 * Thirty hours as one continuous temperature trace, with the chance of rain as bars beneath it. Each hour draws its
 * own stretch of the curve (midpoint to midpoint through its reading), so the line joins up across hours while the
 * row stays lazy and every hour is its own focus stop. Midnight gets a hairline and the new day's name.
 */
@Composable
private fun HourlyRibbon(
    hours: List<WeatherHour>,
    ensemble: EnsembleRain?,
) {
    if (hours.isEmpty()) return
    val lo = hours.minOf { it.tempC }
    val span = max(hours.maxOf { it.tempC } - lo, 1.0)
    val level = { i: Int -> ((hours[i.coerceIn(0, hours.lastIndex)].tempC - lo) / span).toFloat() }
    // The members' chance beats the single run's pop wherever the ensemble covers the hour; the bar and the number then
    // always agree with each other and with the outlook line above them.
    val chance = { h: WeatherHour -> ensemble?.at(h.time)?.let { (it * 100).roundToInt() } ?: h.popPct }
    val rowState = rememberLazyListState()
    LazyRow(
        Modifier.scrollEdgeFade(rowState).restoreRowFocus(),
        state = rowState,
        contentPadding = PaddingValues(start = ThemeSpec.Space.margin, end = ThemeSpec.Safe.horizontal),
    ) {
        itemsIndexed(hours, key = { _, h -> h.time }) { i, h ->
            val midnight = i > 0 && h.time.length >= 13 && h.time.substring(11, 13) == "00"
            HourColumn(
                label =
                    if (i == 0) {
                        stringResource(R.string.weather_now)
                    } else if (midnight) {
                        dayAbbrev(h.time)
                    } else {
                        hourLabel(h.time)
                    },
                accentLabel = i == 0 || midnight,
                h = h,
                popPct = chance(h),
                prev = level(i - 1),
                here = level(i),
                next = level(i + 1),
                isNow = i == 0,
                dayBreak = midnight,
            )
        }
    }
}

private val dayAbbrevFmt = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())

private fun dayAbbrev(iso: String): String =
    runCatching {
        LocalDate.parse(iso.take(10)).format(dayAbbrevFmt)
    }.getOrDefault(iso.take(10))

@Composable
private fun HourColumn(
    label: String,
    accentLabel: Boolean,
    h: WeatherHour,
    popPct: Int,
    prev: Float,
    here: Float,
    next: Float,
    isNow: Boolean,
    dayBreak: Boolean,
) {
    var focused by remember { mutableStateOf(false) }
    val accent = ThemeSemantics.accentBright
    val ring = ThemeSemantics.focusRing
    val hair = ThemeSemantics.hairline
    val emphatic = ThemeSemantics.textEmphatic
    Box(
        Modifier
            .width(HourWidth)
            .height(RibbonHeight)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .drawBehind {
                val w = size.width
                val corner = CornerRadius(ThemeSpec.Card.cornerSm.toPx())
                if (focused) {
                    drawRoundRect(emphatic.copy(alpha = 0.12f), cornerRadius = corner)
                    drawRoundRect(ring, cornerRadius = corner, style = Stroke(2.dp.toPx()))
                }
                if (dayBreak) drawLine(hair, Offset(0f, IconTop.toPx()), Offset(0f, BarFloor.toPx()), 1.dp.toPx())
                val top = CurveTop.toPx()
                val depth = CurveDepth.toPx()

                fun y(level: Float) = top + (1f - level) * depth
                val c = Offset(w / 2, y(here))
                val curve =
                    Path().apply {
                        moveTo(0f, (y(prev) + c.y) / 2)
                        quadraticTo(c.x, c.y, w, (c.y + y(next)) / 2)
                    }
                val fill =
                    Path().apply {
                        addPath(curve)
                        lineTo(w, FillFloor.toPx())
                        lineTo(0f, FillFloor.toPx())
                        close()
                    }
                drawPath(
                    fill,
                    Brush.verticalGradient(listOf(accent.copy(alpha = 0.24f), Color.Transparent), startY = top, endY = FillFloor.toPx()),
                )
                drawPath(curve, accent.copy(alpha = 0.28f), style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                drawPath(curve, accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                val marked = focused || isNow
                if (marked) drawCircle(accent.copy(alpha = 0.35f), 8.dp.toPx(), c)
                drawCircle(if (marked) emphatic else accent, (if (marked) 4 else 3).dp.toPx(), c)
                if (popPct > 0) {
                    val bh = max(BarMax.toPx() * popPct / 100f, 2.dp.toPx())
                    val bw = 10.dp.toPx()
                    drawRoundRect(
                        WeatherInks.rain.copy(alpha = 0.35f + 0.55f * popPct / 100f),
                        topLeft = Offset(w / 2 - bw / 2, BarFloor.toPx() - bh),
                        size = Size(bw, bh),
                        cornerRadius = CornerRadius(2.dp.toPx()),
                    )
                }
            },
    ) {
        Text(
            label,
            fontSize = ThemeSpec.Type.label,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            color = if (accentLabel) ThemeSemantics.accentBright else ThemeSemantics.textSecondary,
            maxLines = 1,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = ThemeSpec.Space.xs),
        )
        SkyGlyph(Sky.of(h.code), h.isDay, Modifier.align(Alignment.TopCenter).padding(top = IconTop).size(30.dp))
        Text(
            WeatherUnits.temp(h.tempC),
            fontSize = ThemeSpec.Type.body,
            fontWeight = FontWeight.SemiBold,
            fontFamily = ThemeSpec.Font.broadcast,
            style = TextStyle(fontFeatureSettings = TABULAR),
            color = ThemeSemantics.textEmphatic,
            maxLines = 1,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = CurveTop + CurveDepth * (1f - here) - 30.dp),
        )
        if (popPct >= 20) {
            Text(
                "$popPct%",
                fontSize = ThemeSpec.Type.label,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = TABULAR),
                color = WeatherInks.rain,
                maxLines = 1,
                modifier = Modifier.align(Alignment.TopCenter).offset(y = BarFloor + 2.dp),
            )
        }
    }
}

// Days

@Composable
private fun DayRow(
    d: WeatherDay,
    i: Int,
    wMin: Double,
    span: Double,
    nowC: Double?,
) {
    val context = LocalContext.current
    WeatherFocusCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.width(120.dp)) {
                Text(
                    dayName(context, d.date, i),
                    fontSize = ThemeSpec.Type.body,
                    fontWeight = FontWeight.SemiBold,
                    color = ThemeSemantics.textEmphatic,
                    maxLines = 1,
                )
                Text(
                    if (d.modelCount >= 2 && i > 0) {
                        stringResource(
                            R.string.weather_day_spread,
                            dayShort(d.date),
                            "%.1f".format(WeatherUnits.tempDelta(d.maxSpreadC / 2)),
                        )
                    } else {
                        dayShort(d.date)
                    },
                    fontSize = ThemeSpec.Type.label,
                    color = ThemeSemantics.textTertiary,
                    maxLines = 1,
                )
            }
            WeatherIcon(Sky.of(d.code), Modifier.size(30.dp))
            Text(
                if (d.popMax >= 20) "${d.popMax}%" else "",
                fontSize = ThemeSpec.Type.meta,
                fontFamily = ThemeSpec.Font.broadcast,
                style = TextStyle(fontFeatureSettings = TABULAR),
                color = WeatherInks.rain,
                modifier = Modifier.width(56.dp).padding(start = ThemeSpec.Space.sm),
                maxLines = 1,
            )
            Text(
                WeatherUnits.temp(d.minC),
                fontSize = ThemeSpec.Type.body,
                fontFamily = ThemeSpec.Font.broadcast,
                style = TextStyle(fontFeatureSettings = TABULAR),
                color = ThemeSemantics.textTertiary,
                modifier = Modifier.width(48.dp),
                maxLines = 1,
            )
            RangeBar(d.minC, d.maxC, wMin, span, nowC, Modifier.weight(1f))
            Text(
                WeatherUnits.temp(d.maxC),
                fontSize = ThemeSpec.Type.body,
                fontWeight = FontWeight.Bold,
                fontFamily = ThemeSpec.Font.broadcast,
                style = TextStyle(fontFeatureSettings = TABULAR),
                color = ThemeSemantics.textEmphatic,
                modifier = Modifier.width(52.dp).padding(start = ThemeSpec.Space.sm),
                maxLines = 1,
            )
            val dot =
                when (d.confidence) {
                    Confidence.HIGH -> ThemeSemantics.success
                    Confidence.MEDIUM, Confidence.LOW -> ThemeSemantics.textTertiary
                    null -> Color.Transparent
                }
            Box(
                Modifier
                    .padding(start = ThemeSpec.Space.sm)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dot),
            )
        }
    }
}

/**
 * The day's low-to-high span on the week's scale, coloured by the temperatures it covers. A thin data bar, so near
 * straight ends; today carries a ringed dot at the current reading.
 */
@Composable
private fun RangeBar(
    lo: Double,
    hi: Double,
    wMin: Double,
    span: Double,
    nowC: Double?,
    modifier: Modifier = Modifier,
) {
    val track = ThemeSemantics.hairline
    val emphatic = ThemeSemantics.textEmphatic
    val floor = ThemeSemantics.stage
    Canvas(modifier.height(16.dp)) {
        val h = 6.dp.toPx()
        val top = (size.height - h) / 2
        val r = CornerRadius(2.dp.toPx())

        fun x(c: Double) = ((c - wMin) / span).toFloat().coerceIn(0f, 1f) * size.width
        drawRoundRect(track, Offset(0f, top), Size(size.width, h), r)
        val x0 = x(lo)
        val x1 = max(x(hi), x0 + size.width * 0.03f).coerceAtMost(size.width)
        drawRoundRect(
            Brush.horizontalGradient(listOf(WeatherInks.temperature(lo), WeatherInks.temperature(hi)), startX = x0, endX = x1),
            Offset(x0, top),
            Size(x1 - x0, h),
            r,
        )
        if (nowC != null) {
            val at = Offset(x(nowC).coerceIn(x0, x1), center.y)
            drawCircle(floor, 7.dp.toPx(), at)
            drawCircle(emphatic, 4.dp.toPx(), at)
        }
    }
}

// Wide instruments

/** A two-column instrument: the reading on the left, its picture on the right. The same height as a tile. */
@Composable
private fun WideInstrument(
    label: String,
    value: String,
    sub: String,
    picture: @Composable () -> Unit,
) {
    WeatherFocusCard(Modifier.fillMaxWidth().height(108.dp)) {
        Row(Modifier.fillMaxSize().padding(ThemeSpec.Space.md), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                Column {
                    InstrumentLabel(label)
                    Spacer(Modifier.height(ThemeSpec.Space.xs))
                    Text(
                        value,
                        fontSize = ThemeSpec.Type.title,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = ThemeSpec.Font.broadcast,
                        style = TextStyle(fontFeatureSettings = TABULAR),
                        color = ThemeSemantics.textEmphatic,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    sub,
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(ThemeSpec.Space.xl))
            picture()
        }
    }
}

private fun localTime(iso: String): LocalDateTime? = runCatching { LocalDateTime.parse(iso.take(16)) }.getOrNull()

/** Day length, how much light is left, and the sun on its arc between sunrise and sunset. */
@Composable
private fun DaylightInstrument(
    nowIso: String,
    today: WeatherDay,
    tomorrow: WeatherDay?,
) {
    val now = localTime(nowIso)
    val context = LocalContext.current
    val rise = localTime(today.sunrise)
    val set = localTime(today.sunset)
    val dayMin = if (rise != null && set != null) Duration.between(rise, set).toMinutes().coerceAtLeast(1) else null
    val position =
        if (now != null && rise != null && set != null && dayMin != null && !now.isBefore(rise) && !now.isAfter(set)) {
            Duration.between(rise, now).toMinutes().toFloat() / dayMin
        } else {
            null
        }
    val sub =
        when {
            now == null || rise == null || set == null -> {
                stringResource(R.string.weather_sunrise_sunset, clockText(today.sunrise), clockText(today.sunset))
            }

            now.isBefore(rise) -> {
                stringResource(R.string.weather_sunrise_in, durationText(context, Duration.between(now, rise).toMinutes().toDouble()))
            }

            now.isAfter(set) -> {
                tomorrow?.let { stringResource(R.string.weather_sunrise_tomorrow, clockText(it.sunrise)) }
                    ?: stringResource(R.string.weather_sun_set_at, clockText(today.sunset))
            }

            else -> {
                stringResource(R.string.weather_light_left, durationText(context, Duration.between(now, set).toMinutes().toDouble()))
            }
        }
    WideInstrument(
        stringResource(R.string.weather_daylight),
        dayMin?.let { durationText(context, it.toDouble()) } ?: "—",
        sub,
    ) {
        SunArc(position, clockText(today.sunrise), clockText(today.sunset), Modifier.width(190.dp).fillMaxHeight())
    }
}

@Composable
private fun SunArc(
    position: Float?,
    riseText: String,
    setText: String,
    modifier: Modifier,
) {
    val hair = ThemeSemantics.hairline
    val muted = ThemeSemantics.textTertiary
    Box(modifier) {
        Canvas(Modifier.fillMaxSize().padding(bottom = ThemeSpec.Space.xl)) {
            val horizon = size.height - 2.dp.toPx()
            val left = 10.dp.toPx()
            val right = size.width - 10.dp.toPx()
            val peak = 6.dp.toPx()

            fun point(t: Float): Offset {
                val a = PI * (1 - t)
                return Offset(
                    (left + right) / 2 + (right - left) / 2 * cos(a).toFloat(),
                    horizon - (horizon - peak) * sin(a).toFloat(),
                )
            }

            fun arc(to: Float): Path =
                Path().apply {
                    moveTo(left, horizon)
                    val n = (ARC_STEPS * to).toInt().coerceAtLeast(1)
                    for (s in 1..n) point(to * s / n).let { lineTo(it.x, it.y) }
                }
            drawLine(hair, Offset(0f, horizon), Offset(size.width, horizon), 1.dp.toPx())
            drawPath(
                arc(1f),
                muted,
                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))),
            )
            if (position != null) {
                // Elapsed daylight as a low fill under the travelled arc: the reading, not a decorative wash.
                val fill =
                    Path().apply {
                        addPath(arc(position))
                        lineTo(point(position).x, horizon)
                        lineTo(left, horizon)
                        close()
                    }
                drawPath(fill, WeatherInks.sun.copy(alpha = 0.14f))
                drawPath(arc(position), WeatherInks.sun, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                drawCircle(WeatherInks.sun.copy(alpha = 0.25f), 9.dp.toPx(), point(position))
                drawCircle(WeatherInks.sun, 5.dp.toPx(), point(position))
            }
        }
        Text(
            riseText,
            fontSize = ThemeSpec.Type.micro,
            color = ThemeSemantics.textTertiary,
            maxLines = 1,
            modifier = Modifier.align(Alignment.BottomStart),
        )
        Text(
            setText,
            fontSize = ThemeSpec.Type.micro,
            color = ThemeSemantics.textTertiary,
            maxLines = 1,
            modifier = Modifier.align(Alignment.BottomEnd),
        )
    }
}

private const val ARC_STEPS = 48

/** Wind now, a compass pointing where it blows, and the next 12 hours of gusts. */
@Composable
private fun WindInstrument(f: Forecast) {
    val gusts = f.hours.take(12).map { it.gustKmh }
    WideInstrument(
        stringResource(R.string.weather_wind),
        WeatherUnits.wind(f.now.windKmh),
        stringResource(R.string.weather_wind_from, WeatherUnits.compass(f.now.windDir), WeatherUnits.windValue(f.now.gustKmh)),
    ) {
        if (gusts.isNotEmpty()) {
            MiniBars(
                gusts,
                max(gusts.max(), 20.0),
                ThemeSemantics.accentBright,
                stringResource(R.string.weather_gusts),
                stringResource(R.string.weather_plus_12h),
                Modifier.width(112.dp).fillMaxHeight(),
            )
            Spacer(Modifier.width(ThemeSpec.Space.md))
        }
        CompassArrow(((f.now.windDir + 180) % 360).toFloat(), ThemeSemantics.accentBright, Modifier.size(64.dp))
    }
}

/** Rain now, the nowcast in words, and the next two hours in 15-minute steps (or 12 hours where no nowcast runs). */
@Composable
private fun PrecipInstrument(
    f: Forecast,
    today: WeatherDay,
) {
    val quarter = f.nowcast.size >= 4
    val series = if (quarter) f.nowcast.take(8) else f.hours.take(12).map { it.precipMm }
    val context = LocalContext.current
    WideInstrument(
        stringResource(R.string.weather_precipitation),
        WeatherUnits.precip(f.now.precipMm),
        f.nowcastText(context) ?: stringResource(R.string.weather_today_precip, WeatherUnits.precip(today.precipMm)),
    ) {
        if (series.isNotEmpty()) {
            MiniBars(
                series,
                max(series.max(), if (quarter) 0.5 else 2.0),
                WeatherInks.rain,
                stringResource(R.string.weather_now),
                stringResource(R.string.weather_plus_hours, if (quarter) series.size * 15 / 60 else series.size),
                Modifier.width(190.dp).fillMaxHeight(),
            )
        }
    }
}

/** A small bar chart with its two end labels. A zero still shows as a hairline tick, so a dry spell reads as data. */
@Composable
private fun MiniBars(
    values: List<Double>,
    top: Double,
    color: Color,
    startLabel: String,
    endLabel: String,
    modifier: Modifier,
) {
    val hair = ThemeSemantics.hairline
    Box(modifier) {
        Canvas(Modifier.fillMaxSize().padding(bottom = ThemeSpec.Space.xl)) {
            val slot = size.width / values.size
            val bw = slot * 0.56f
            drawLine(hair, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            values.forEachIndexed { i, v ->
                val frac = (v / top).toFloat().coerceIn(0f, 1f)
                val h = max(frac * size.height, 2.dp.toPx())
                // The leading sample is "now": full ink. The rest ramp with the reading.
                val ink =
                    if (i == 0 && frac > 0f) {
                        color
                    } else {
                        color.copy(alpha = 0.45f + 0.5f * frac)
                    }
                drawRoundRect(
                    if (frac <= 0f) hair else ink,
                    topLeft = Offset(i * slot + (slot - bw) / 2, size.height - h),
                    size = Size(bw, h),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
        }
        Text(
            startLabel,
            fontSize = ThemeSpec.Type.micro,
            color = ThemeSemantics.textTertiary,
            maxLines = 1,
            modifier = Modifier.align(Alignment.BottomStart),
        )
        Text(
            endLabel,
            fontSize = ThemeSpec.Type.micro,
            color = ThemeSemantics.textTertiary,
            maxLines = 1,
            modifier = Modifier.align(Alignment.BottomEnd),
        )
    }
}
