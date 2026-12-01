package com.carteltv.tv.ui.weather

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.weather.Forecast
import com.carteltv.tv.data.weather.Lightning
import com.carteltv.tv.data.weather.OfficialAlert
import com.carteltv.tv.data.weather.Place
import com.carteltv.tv.data.weather.StormReport
import com.carteltv.tv.data.weather.StormTracker
import com.carteltv.tv.data.weather.WeatherUnits
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.ClockFormat
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlin.math.roundToInt

@Composable
private fun capeWord(c: Double): String =
    when {
        c < 300 -> stringResource(R.string.storm_cape_weak)
        c < 1000 -> stringResource(R.string.storm_cape_moderate)
        c < 2500 -> stringResource(R.string.storm_cape_strong)
        c < 4000 -> stringResource(R.string.storm_cape_very_strong)
        else -> stringResource(R.string.storm_cape_extreme)
    }

@Composable
private fun liftedWord(li: Double): String =
    when {
        li > 0 -> stringResource(R.string.storm_lifted_stable)
        li > -3 -> stringResource(R.string.storm_lifted_marginal)
        li > -6 -> stringResource(R.string.storm_lifted_unstable)
        else -> stringResource(R.string.storm_lifted_very_unstable)
    }

@Composable
private fun untilText(ms: Long?): String? =
    ms?.let {
        stringResource(R.string.weather_until, ClockFormat.dayTime(it, AppPreferences.general.clock24))
    }

/** The storm tracker, as sections of the screen-owned tile grid so the whole weather screen scrolls as one. */
fun LazyGridScope.stormItems(
    radar: RadarState,
    place: Place,
    f: Forecast,
    report: StormReport,
    link: Lightning.Link,
    alerts: List<OfficialAlert>?,
    alertsCovered: Boolean,
    feedOn: Boolean,
    cells: RadarCells?,
    onEnableFeed: () -> Unit,
    alertsFailed: Boolean = false,
) {
    val outlook = StormTracker.outlook(f)
    val peak = outlook.peak ?: f.hours.firstOrNull()

    item(key = "map", span = weatherFullSpan, contentType = "hero") {
        Row(
            Modifier.fillMaxWidth().padding(top = ThemeSpec.Space.xs).height(250.dp),
            horizontalArrangement = Arrangement.spacedBy(WX_GAP),
        ) {
            Box(
                Modifier
                    .weight(1.35f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                    .border(ThemeSpec.Focus.idleWidth, ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.cornerLg)),
            ) {
                RadarMap(
                    radar,
                    place,
                    Modifier.fillMaxSize(),
                    lightning = feedOn,
                    lightningWindowMin = 60,
                    rings = feedOn,
                    animate = false,
                    zoomOverride = 7,
                    staticLatest = true,
                )
                MapBadge(
                    if (feedOn) stringResource(R.string.storm_strikes_60) else stringResource(R.string.storm_latest_radar),
                    Modifier.align(Alignment.TopStart).padding(ThemeSpec.Space.sm),
                    dot = if (feedOn) ThemeSemantics.accentBright else ThemeSemantics.live,
                )
                Text(
                    if (feedOn) stringResource(R.string.storm_lightning_credit) else stringResource(R.string.storm_radar_credit),
                    fontSize = ThemeSpec.Type.label,
                    color = ThemeSemantics.textTertiary,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomStart).padding(ThemeSpec.Space.sm),
                )
            }
            if (feedOn) {
                WeatherFocusCard(Modifier.weight(1f).fillMaxHeight()) { ThreatCard(report, link) }
            } else {
                WeatherFocusCard(Modifier.weight(1f).fillMaxHeight()) { FeedOffCard(onEnableFeed) }
            }
        }
    }

    if (feedOn) {
        weatherSection(
            "rings-title",
            R.string.storm_strikes_distance,
            note = R.string.storm_last_15_min,
        )
    }
    if (feedOn) {
        StormTracker.rings.forEach { km ->
            val n = report.within[km] ?: 0
            item(key = "ring-$km", contentType = "tile") {
                WeatherTile(
                    stringResource(R.string.storm_within, WeatherUnits.distance(km.toDouble())),
                    n.toString(),
                    sub =
                        if (n ==
                            0
                        ) {
                            stringResource(R.string.storm_none_detected)
                        } else if (n == 1) {
                            stringResource(R.string.storm_one_strike)
                        } else {
                            stringResource(R.string.storm_n_strikes, n)
                        },
                    valueColor = if (n > 0) ThemeSemantics.accentBright else ThemeSemantics.textEmphatic,
                )
            }
        }
    }

    weatherSection("tracker-title", R.string.storm_tracker)
    val mo = report.motion
    if (feedOn) {
        item(key = "motion", contentType = "tile") {
            WeatherTile(
                stringResource(R.string.storm_motion),
                mo?.let { WeatherUnits.wind(it.speedKmh.toDouble()) } ?: stringResource(R.string.weather_unknown_dash),
                sub =
                    when {
                        mo == null -> stringResource(R.string.storm_not_enough_data)
                        mo.etaMin != null -> stringResource(R.string.storm_overhead_in, mo.etaMin)
                        else -> stringResource(R.string.storm_not_approaching)
                    },
                visual = mo?.let { { CompassArrow(it.bearingDeg.toFloat(), ThemeSemantics.accentBright) } },
            )
        }
    }
    item(key = "cells", contentType = "tile") {
        WeatherTile(
            stringResource(R.string.storm_cells),
            cells?.count?.toString() ?: stringResource(R.string.weather_unknown_dash),
            sub =
                when {
                    cells == null -> {
                        stringResource(R.string.storm_not_enough_data)
                    }

                    cells.count == 0 -> {
                        stringResource(R.string.storm_cells_none)
                    }

                    cells.speedKmh != null && cells.bearing != null -> {
                        stringResource(
                            R.string.storm_cells_moving,
                            WeatherUnits.wind(cells.speedKmh),
                            WeatherUnits.compass(cells.bearing),
                        )
                    }

                    else -> {
                        stringResource(R.string.storm_not_approaching)
                    }
                },
            visual =
                cells?.takeIf { it.count > 0 && it.bearing != null }?.let {
                    { CompassArrow(it.bearing!!.toFloat(), ThemeSemantics.accentBright) }
                },
        )
    }
    item(key = "potential", contentType = "tile") {
        WeatherTile(
            stringResource(R.string.storm_potential_24h),
            stringResource(outlook.peakRisk.labelRes),
            valueColor = outlook.peakRisk.color(),
            sub =
                if (peak != null && outlook.peakRisk.level > 0) {
                    stringResource(R.string.storm_peaks_at, hourLabel(peak.time))
                } else {
                    stringResource(R.string.storm_no_instability)
                },
        )
    }
    item(key = "gusts", contentType = "tile") {
        WeatherTile(
            stringResource(R.string.storm_peak_gusts),
            WeatherUnits.wind(outlook.maxGustKmh),
            sub = stringResource(R.string.storm_next_24h),
        )
    }
    item(key = "rain24", contentType = "tile") {
        WeatherTile(
            stringResource(R.string.storm_rain_24h),
            WeatherUnits.precip(outlook.totalMm),
            sub = stringResource(R.string.storm_up_to_chance, outlook.maxPop),
        )
    }

    weatherSection("outlook-title", R.string.storm_convective_outlook, note = R.string.storm_cape_by_hour)
    // The CAPE-by-hour strip is a time selector, so it stays a rail.
    item(key = "outlook", span = weatherFullSpan, contentType = "rail") {
        LazyRow(
            Modifier.restoreRowFocus(),
            contentPadding =
                PaddingValues(
                    start = ThemeSpec.Safe.horizontal,
                    end = ThemeSpec.Safe.horizontal,
                ),
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        ) {
            itemsIndexed(f.hours.take(24)) { _, h ->
                val risk = StormTracker.risk(h)
                WeatherFocusCard(Modifier.width(60.dp)) {
                    Column(
                        Modifier.padding(vertical = ThemeSpec.Space.sm).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(hourLabel(h.time), fontSize = ThemeSpec.Type.label, color = ThemeSemantics.textSecondary, maxLines = 1)
                        Spacer(Modifier.height(ThemeSpec.Space.sm))
                        Box(Modifier.height(64.dp).width(16.dp), contentAlignment = Alignment.BottomCenter) {
                            // The CAPE bar is a thin data bar: straight ends.
                            Box(Modifier.fillMaxWidth().height((64 * (h.capeJ / 3500.0).coerceIn(0.05, 1.0)).dp).background(risk.color()))
                        }
                        Spacer(Modifier.height(ThemeSpec.Space.sm))
                        Text(
                            if (h.capeJ >=
                                1000
                            ) {
                                "%.1fk".format(h.capeJ / 1000)
                            } else {
                                h.capeJ.roundToInt().toString()
                            },
                            fontSize = ThemeSpec.Type.meta,
                            color = ThemeSemantics.textEmphatic,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Text(
                            WeatherUnits.windValue(h.gustKmh),
                            fontSize = ThemeSpec.Type.label,
                            color = ThemeSemantics.textTertiary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    if (peak != null) {
        weatherSection(
            "peak-title",
            if (outlook.peakRisk.level > 0) R.string.storm_conditions_peak else R.string.storm_conditions_now,
            noteText = { hourLabel(peak.time) },
        )
        item(
            key = "cape",
            contentType = "tile",
        ) {
            WeatherTile(
                stringResource(R.string.storm_cape),
                stringResource(R.string.storm_j_kg, peak.capeJ.roundToInt()),
                sub = capeWord(peak.capeJ),
            )
        }
        item(key = "lifted", contentType = "tile") {
            WeatherTile(stringResource(R.string.storm_lifted_index), "%.1f".format(peak.liftedIndex), sub = liftedWord(peak.liftedIndex))
        }
        item(key = "cin", contentType = "tile") {
            WeatherTile(
                stringResource(R.string.storm_inhibition),
                stringResource(R.string.storm_j_kg_signed, peak.cinJ.roundToInt()),
                sub =
                    if (peak.cinJ <=
                        -200
                    ) {
                        stringResource(R.string.storm_strong)
                    } else if (peak.cinJ <= -50) {
                        stringResource(R.string.storm_moderate)
                    } else {
                        stringResource(R.string.storm_minimal)
                    },
            )
        }
        item(key = "freezing", contentType = "tile") {
            WeatherTile(
                stringResource(R.string.storm_freezing_level),
                WeatherUnits.altitude(peak.freezingLevelM),
                sub =
                    if (peak.freezingLevelM <
                        2500
                    ) {
                        stringResource(R.string.storm_low_hail_less)
                    } else {
                        stringResource(R.string.storm_high_hail_more)
                    },
            )
        }
    }

    weatherSection("warnings-title", R.string.storm_official_warnings)
    when {
        !alertsCovered -> {
            notice("warnings-none", R.string.storm_warnings_unavailable)
        }

        alertsFailed && alerts.isNullOrEmpty() -> {
            notice("warnings-failed", R.string.storm_warnings_failed)
        }

        alerts == null -> {
            notice("warnings-loading", R.string.storm_warnings_loading)
        }

        alerts.isEmpty() -> {
            notice("warnings-clear", R.string.storm_warnings_clear)
        }

        else -> {
            itemsIndexed(alerts.take(5), key = {
                i,
                a,
                ->
                "alert-$i-${a.event}"
            }, span = { _, _ -> GridItemSpan(2) }, contentType = { _, _ -> "alert" }) { _, a ->
                WeatherFocusCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(ThemeSpec.Space.cozy)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                a.event,
                                fontSize = ThemeSpec.Type.body,
                                fontWeight = FontWeight.Bold,
                                color = ThemeSemantics.textEmphatic,
                                modifier = Modifier.weight(1f, fill = false),
                                maxLines = 1,
                            )
                            Spacer(Modifier.width(ThemeSpec.Space.sm))
                            WeatherPill(
                                a.severity.ifBlank { stringResource(R.string.storm_alert) },
                                if (a.severity == "Extreme" ||
                                    a.severity == "Severe"
                                ) {
                                    ThemeSemantics.danger
                                } else {
                                    ThemeSemantics.accent
                                },
                            )
                        }
                        Spacer(Modifier.height(ThemeSpec.Space.xs))
                        Text(
                            a.headline,
                            fontSize = ThemeSpec.Type.meta,
                            color = ThemeSemantics.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        untilText(a.endsMs)?.let {
                            Text(
                                it,
                                fontSize = ThemeSpec.Type.label,
                                color = ThemeSemantics.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    item(key = "disclaimer", span = weatherFullSpan, contentType = "footer") {
        Text(
            (if (feedOn) stringResource(R.string.storm_lightning_disclaimer) else "") +
                stringResource(R.string.storm_potential_disclaimer),
            fontSize = ThemeSpec.Type.label,
            color = ThemeSemantics.textTertiary,
            modifier = Modifier.padding(vertical = ThemeSpec.Space.md),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun LazyGridScope.notice(
    key: String,
    @StringRes text: Int,
) {
    item(key = key, span = weatherFullSpan, contentType = "notice") { NoticeCard(stringResource(text)) }
}

@Composable
private fun NoticeCard(text: String) {
    WeatherFocusCard(Modifier.fillMaxWidth()) {
        Text(text, fontSize = ThemeSpec.Type.meta, color = ThemeSemantics.textSecondary, modifier = Modifier.padding(ThemeSpec.Space.cozy))
    }
}

@Composable
private fun ThreatCard(
    report: StormReport,
    link: Lightning.Link,
) {
    val c = report.threat.color()
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(ThemeSpec.Space.md), verticalArrangement = Arrangement.SpaceBetween) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BoltGlyph(c, Modifier.size(20.dp))
                Spacer(Modifier.width(ThemeSpec.Space.sm))
                Text(
                    stringResource(R.string.storm_lightning_threat),
                    fontSize = ThemeSpec.Type.label,
                    color = ThemeSemantics.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(ThemeSpec.Space.sm))
            Text(
                stringResource(report.threat.labelRes),
                fontSize = ThemeSpec.Type.titleL,
                fontWeight = FontWeight.Bold,
                fontFamily = ThemeSpec.Font.display,
                color = c,
                maxLines = 1,
            )
            Spacer(Modifier.height(ThemeSpec.Space.xs))
            Text(
                stringResource(report.threat.adviceRes),
                fontSize = ThemeSpec.Type.meta,
                color = ThemeSemantics.textSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
            StatLine(
                stringResource(R.string.storm_nearest),
                report.nearestKm?.let { "${WeatherUnits.distance(it)} ${WeatherUnits.compass(report.nearestBearing ?: 0)}" }
                    ?: stringResource(R.string.storm_none_30_min),
            )
            StatLine(
                stringResource(R.string.storm_last_strike),
                report.lastStrikeAgoSec?.let { agoText(context, it) } ?: stringResource(R.string.storm_none_60_min),
            )
            StatLine(
                stringResource(R.string.storm_rate),
                if (report.perMinute >
                    0
                ) {
                    stringResource(R.string.storm_rate_per_min, report.perMinute, WeatherUnits.distance(100.0))
                } else {
                    stringResource(R.string.storm_rate_zero)
                },
            )
            StatLine(stringResource(R.string.storm_last_hour), stringResource(R.string.storm_n_strikes_short, report.total60))
            Spacer(Modifier.height(ThemeSpec.Space.xs))
            val rate = Lightning.feedPerMin()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(7.dp).clip(CircleShape).background(
                        if (link ==
                            Lightning.Link.LIVE
                        ) {
                            ThemeSemantics.success
                        } else {
                            ThemeSemantics.textTertiary
                        },
                    ),
                )
                Spacer(Modifier.width(ThemeSpec.Space.sm))
                Text(
                    when (link) {
                        Lightning.Link.LIVE -> {
                            if (rate < 60) stringResource(R.string.storm_live_partial, rate) else stringResource(R.string.storm_live, rate)
                        }

                        Lightning.Link.CONNECTING -> {
                            stringResource(R.string.storm_connecting)
                        }

                        Lightning.Link.RECONNECTING -> {
                            stringResource(R.string.storm_reconnecting)
                        }

                        Lightning.Link.OFF -> {
                            stringResource(R.string.storm_not_connected)
                        }
                    },
                    fontSize = ThemeSpec.Type.label,
                    color = ThemeSemantics.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun FeedOffCard(onEnable: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(ThemeSpec.Space.md), verticalArrangement = Arrangement.SpaceBetween) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BoltGlyph(ThemeSemantics.textTertiary, Modifier.size(20.dp))
                Spacer(Modifier.width(ThemeSpec.Space.sm))
                Text(
                    stringResource(R.string.storm_live_lightning),
                    fontSize = ThemeSpec.Type.label,
                    color = ThemeSemantics.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(ThemeSpec.Space.sm))
            Text(
                stringResource(R.string.storm_off),
                fontSize = ThemeSpec.Type.titleL,
                fontWeight = FontWeight.Bold,
                fontFamily = ThemeSpec.Font.display,
                fontStyle = FontStyle.Italic,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(ThemeSpec.Space.sm))
            Text(
                stringResource(R.string.storm_feed_source),
                fontSize = ThemeSpec.Type.meta,
                color = ThemeSemantics.textSecondary,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ActionButton(stringResource(R.string.storm_turn_on), filled = false, onClick = onEnable)
    }
}

@Composable
private fun StatLine(
    label: String,
    value: String,
) {
    Row {
        Text(label, fontSize = ThemeSpec.Type.meta, color = ThemeSemantics.textTertiary, modifier = Modifier.width(78.dp), maxLines = 1)
        Text(
            value,
            fontSize = ThemeSpec.Type.meta,
            color = ThemeSemantics.textEmphatic,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
