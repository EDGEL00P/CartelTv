package com.carteltv.tv.ui.sports

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.carteltv.tv.AppScope
import com.carteltv.tv.R
import com.carteltv.tv.alert.KickoffAlertScheduler
import com.carteltv.tv.alert.LiveScoreMonitor
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.espn.GameChannelFinder
import com.carteltv.tv.data.espn.GameChannelResolver
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.LeagueStandings
import com.carteltv.tv.data.espn.MatchSummary
import com.carteltv.tv.data.espn.ScoreDifferential
import com.carteltv.tv.data.espn.ScoreRefreshPolicy
import com.carteltv.tv.data.espn.ScoreboardModel
import com.carteltv.tv.data.espn.SportsTimeZone
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.sportsguide.SportsGuideFeedClient
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.LiveChannels
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.engine.stability.ExactAlarms
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.recording.GameRecordings
import com.carteltv.tv.recording.RecordingScheduler
import com.carteltv.tv.recording.RecordingService
import com.carteltv.tv.ui.components.FilterChip
import com.carteltv.tv.ui.components.TeamLogo
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.rememberAppStarted
import com.carteltv.tv.ui.components.rememberClock
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.live.providerUnreachableMessage
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.floatingPane
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * The match centre: one game with its score and actions down the left, and its channels, stats, line-ups, events
 * and league table on the right. A part the feeds do not publish for this game has no tab.
 */

/**
 * A game's summary as fetched, and the version the score delay allows. Line-ups and injuries give nothing away,
 * so they come from [latest]; the score, stats and plays come from [shown].
 */
private class Loaded(
    val latest: MatchSummary,
    val shown: MatchSummary?,
)

private enum class Part(
    @StringRes val title: Int,
) {
    CHANNELS(R.string.sports_channels_tab),
    STATS(R.string.sports_stats_tab),
    WIN_PROB(R.string.sports_win_probability_tab),
    LINEUPS(R.string.sports_lineups_tab),
    EVENTS(R.string.sports_events_tab),
    TABLE(R.string.sports_table_tab),
    INJURIES(R.string.sports_injuries_tab),
    LEADERS(R.string.sports_leaders_tab),
}

private val PanelShape = RoundedCornerShape(ThemeSpec.Card.cornerLg)
private val SideWidth = 280.dp
private val TeamColumnWidth = 40.dp
private val MarkSize = 22.dp
private val StatColumnWidth = 80.dp
private val StatBarHeight = 4.dp
private val WinProbHeight = 132.dp
private val PlotMidline = 1.dp
private val PlotStroke = 2.dp
private val PlotDot = 3.dp
private val NumberColumnWidth = 28.dp
private val EventTimeWidth = 96.dp
private val EventMarkWidth = 30.dp
private val EventMarkSize = 20.dp
private val EndColumnWidth = 60.dp

/** What the viewer can do with one game and everything known about it. */
@Composable
fun GameSheet(
    league: String,
    g: EspnScoreboardClient.Score,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val client = ProviderSession.current
    var tick by remember { mutableIntStateOf(0) }
    // Keyed by the feed's own id: two games of a doubleheader share a name, and must not share each other's state.
    var matches by remember(g.key) { mutableStateOf<List<GameChannelResolver.Match>?>(null) }
    var matchAttempt by remember(g.key) { mutableIntStateOf(0) }
    var rights by remember(g.key) { mutableStateOf<List<String>>(emptyList()) }
    var part by remember(g.key) { mutableStateOf(Part.CHANNELS) }
    val first = remember { FocusRequester() }
    val started = rememberAppStarted()
    val shielded = remember { AppPreferences.player.spoilerShield }
    val path = g.leaguePath ?: LeagueCatalog.pathFor(league)

    // Nothing to show before the start, and a spoiler-free viewer is shown nothing that gives the game away.
    // During a live game the score delay holds the score, stats and plays back as it does the scores; line-ups,
    // the table and the injury list give nothing away, so they are shown as soon as they arrive.
    val summary by produceState<Loaded?>(null, g.eventId, g.state, started) {
        val id = g.eventId ?: return@produceState
        if (!started) return@produceState
        val delayMs = if (g.state == "in") AppPreferences.sports.scoreDelaySec * 1000L else 0L
        val versions = ArrayDeque<Pair<Long, MatchSummary>>()
        while (true) {
            val fetched = MatchSummary.load(path, id)
            if (fetched != null) {
                val cutoff = System.currentTimeMillis() - delayMs
                versions.addLast(System.currentTimeMillis() to fetched)
                while (versions.size > 1 && versions[1].first <= cutoff) versions.removeFirst()
                value = Loaded(fetched, versions.lastOrNull { it.first <= cutoff }?.second)
            }
            if (g.state != "in") break
            delay(ScoreRefreshPolicy.SHARE_MS)
        }
    }
    val sides = remember(g.idA, g.idB) { setOfNotNull(g.idA, g.idB) }
    val table by produceState<LeagueStandings?>(null, path) { value = LeagueStandings.load(path) }
    val groups = remember(table, sides) { table?.groupsWith(sides).orEmpty() }
    LaunchedEffect(g.name, g.startMs, league) { rights = guideRights(league, g) }
    LaunchedEffect(g.name, matchAttempt) {
        matches = null
        matches = suspendRunCatching { GameChannelFinder.rank(ctx, g, league) }.getOrDefault(emptyList())
    }
    // Asked again when the matches arrive, so focus moves to the watch button once there is one.
    LaunchedEffect(matches != null) { suspendRunCatching { first.awaitFocus() } }

    fun watch(m: GameChannelResolver.Match) {
        val c = client ?: return
        AppPreferences.sports.sportsChannelPicks =
            GameChannelResolver.withPick(AppPreferences.sports.sportsChannelPicks, g, m.stream.streamId)
        AppLauncher.player(ctx, c.liveUrl(m.stream.streamId), m.stream.name, "live:${m.stream.streamId}")
        onDismiss()
    }

    val latest = summary?.latest
    val found = summary?.shown
    val hidden = shielded && g.state != "pre"
    val parts =
        listOfNotNull(
            Part.CHANNELS,
            Part.STATS.takeIf { !hidden && found?.stats?.isNotEmpty() == true },
            Part.WIN_PROB.takeIf { !hidden && (found?.winProbability?.isNotEmpty() == true || found?.prediction != null) },
            Part.LINEUPS.takeIf { latest != null && (latest.away.isNotEmpty() || latest.home.isNotEmpty()) },
            Part.EVENTS.takeIf { !hidden && found?.events?.isNotEmpty() == true },
            Part.TABLE.takeIf { !hidden && groups.isNotEmpty() },
            Part.INJURIES.takeIf { !hidden && latest?.injuries?.isNotEmpty() == true },
            Part.LEADERS.takeIf { !hidden && latest?.leaders?.isNotEmpty() == true },
        )
    val shown = part.takeIf { it in parts } ?: Part.CHANNELS
    val now = rememberClock(1_000L).time
    val bug = ScoreboardModel.build(g, now, SportsTimeZone.live, shielded)

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = ThemeSpec.Safe.horizontal, vertical = ThemeSpec.Safe.vertical)
                .floatingPane(PanelShape)
                .padding(ThemeSpec.Space.lg),
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg),
        ) {
            Column(
                Modifier.width(SideWidth).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
            ) {
                Scoreboard(
                    league,
                    bug,
                    g,
                    found
                        ?.periods
                        .orEmpty()
                        .takeUnless { hidden }
                        .orEmpty(),
                    path,
                )

                val followed = remember(tick) { LiveScoreMonitor.isFollowed(ctx, league, g.key) }
                val reminded = remember(tick) { KickoffAlertScheduler.hasAlert(ctx, league, g.name, g.key) }
                val top = matches?.firstOrNull()
                if (top != null && client != null) {
                    DialogButton(
                        stringResource(R.string.sports_watch),
                        GuideModel.displayName(top.stream.name),
                        Modifier.focusRequester(first),
                    ) { watch(top) }
                }
                DialogButton(
                    if (followed) stringResource(R.string.sports_stop_tracking) else stringResource(R.string.sports_track_game),
                    modifier = if (top == null || client == null) Modifier.focusRequester(first) else Modifier,
                ) {
                    LiveScoreMonitor.toggle(ctx, league, g.key)
                    tick++
                    onChanged()
                }
                if (g.state == "pre") {
                    DialogButton(if (reminded) KickoffAlertScheduler.CANCEL_TEXT else KickoffAlertScheduler.ARM_TEXT) {
                        if (reminded) {
                            KickoffAlertScheduler.cancelAlert(ctx, league, g.name, g.key)
                        } else {
                            KickoffAlertScheduler.armAlert(
                                ctx,
                                league,
                                g,
                                top?.let { client?.liveUrl(it.stream.streamId) },
                                top?.stream?.name,
                            )
                            if (!ExactAlarms.allowed(ctx)) {
                                TransientStatus.show(resources.getString(R.string.exact_alarm_denied))
                                ExactAlarms.request(ctx)
                            }
                        }
                        tick++
                        onChanged()
                    }
                }
                if (g.state != "post") {
                    val job = remember(tick) { GameRecordings.jobFor(league, g) }
                    if (RecordingService.capturingGame == "$league|${g.name}") {
                        DialogButton(stringResource(R.string.sports_stop_recording)) {
                            RecordingService.stopCapture(ctx.applicationContext)
                            onDismiss()
                        }
                    } else if (job != null) {
                        DialogButton(stringResource(R.string.sports_cancel_recording)) {
                            RecordingScheduler.cancel(ctx, job.id)
                            tick++
                        }
                    } else if (top != null && client != null) {
                        DialogButton(stringResource(R.string.sports_record_game)) {
                            val result =
                                GameRecordings.schedule(
                                    ctx.applicationContext,
                                    league,
                                    g,
                                    client.liveUrl(top.stream.streamId),
                                    GuideModel.displayName(top.stream.name),
                                )
                            TransientStatus.show(
                                when (result) {
                                    GameRecordings.Result.SCHEDULED -> resources.getString(R.string.sports_recording_set, g.name)
                                    GameRecordings.Result.ALREADY -> resources.getString(R.string.sports_already_set)
                                    GameRecordings.Result.CONFLICT -> resources.getString(R.string.sports_recording_conflict)
                                },
                            )
                            tick++
                        }
                    }
                }
                // A followed league puts every one of its games on this profile's rails and arms its kickoffs.
                DialogButton(
                    if (remember(tick, league) { KickoffAlertScheduler.inLeague(ctx, league) }) {
                        stringResource(R.string.sports_unfollow_league, LeagueCatalog.displayName(league))
                    } else {
                        stringResource(R.string.sports_follow_league, LeagueCatalog.displayName(league))
                    },
                ) {
                    KickoffAlertScheduler.toggleLeague(ctx, league)
                    tick++
                    onChanged()
                }
                listOfNotNull(g.nameB?.let { it to g.idB }, g.nameA?.let { it to g.idA })
                    .distinct()
                    .forEach { (team, teamId) ->
                        val mine = remember(tick, team) { KickoffAlertScheduler.inCrew(ctx, league, team, teamId) }
                        DialogButton(
                            if (mine) {
                                stringResource(
                                    R.string.sports_unfollow_team,
                                    team,
                                )
                            } else {
                                stringResource(R.string.sports_follow_team, team)
                            },
                        ) {
                            KickoffAlertScheduler.toggleCrew(ctx, league, team, teamId)
                            tick++
                            onChanged()
                        }
                        val recorded = remember(tick, team) { GameRecordings.recordsTeam(ctx, league, team) }
                        DialogButton(
                            if (recorded) {
                                stringResource(
                                    R.string.sports_stop_team_recording,
                                    team,
                                )
                            } else {
                                stringResource(R.string.sports_record_team, team)
                            },
                        ) {
                            GameRecordings.toggleTeam(ctx, league, team)
                            if (!recorded) {
                                val app = ctx.applicationContext
                                AppScope.io.launch { GameRecordings.sync(app) }
                                TransientStatus.show(resources.getString(R.string.sports_team_recording_will_start, team))
                            }
                            tick++
                        }
                    }
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                    parts.forEach { p -> FilterChip(stringResource(p.title), p == shown) { part = p } }
                }
                if (hidden) {
                    Muted(
                        stringResource(R.string.sports_spoiler_match),
                        ThemeSpec.Type.micro,
                        Modifier.padding(top = ThemeSpec.Space.xs),
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(top = ThemeSpec.Space.md)) {
                    when (shown) {
                        Part.CHANNELS -> {
                            Channels(g, client != null, matches, rights, ::watch, onRetry = {
                                // The button leaves while the search runs, so focus moves to the side column first.
                                first.tryFocus()
                                matchAttempt++
                            })
                        }

                        Part.STATS -> {
                            Stats(bug, found?.stats.orEmpty())
                        }

                        Part.WIN_PROB -> {
                            Probability(bug, found)
                        }

                        Part.LINEUPS -> {
                            latest?.let { Lineups(bug, it) }
                        }

                        Part.EVENTS -> {
                            Events(bug, found?.events.orEmpty())
                        }

                        Part.TABLE -> {
                            table?.let { Table(it.columns, groups, sides) }
                        }

                        Part.INJURIES -> {
                            latest?.let { Injuries(it) }
                        }

                        Part.LEADERS -> {
                            latest?.let { Leaders(it) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Scoreboard(
    league: String,
    bug: ScoreboardModel.Bug,
    g: EspnScoreboardClient.Score,
    periods: List<MatchSummary.Period>,
    path: String,
) {
    // The sheet's one scoreboard: the competition and its mark over the two sides, each edged in its own colour,
    // with the clock under them. It is the same plate the board's rows come from, raised once at the sheet's head.
    val colors = teamColors(g)
    Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                .background(ThemeSemantics.surfaceRest)
                .padding(ThemeSpec.Space.lg),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
            ) {
                g.leagueLogo?.let { TeamLogo(it, Modifier.height(18.dp), contentDescription = null) }
                Text(
                    LeagueCatalog.displayName(league),
                    modifier = Modifier.weight(1f),
                    fontSize = ThemeSpec.Type.label,
                    fontFamily = ThemeSpec.Font.broadcast,
                    fontWeight = FontWeight.ExtraBold,
                    color = ThemeSemantics.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (bug.phase == ScoreboardModel.Phase.LIVE) {
                    Text(
                        stringResource(R.string.common_live),
                        modifier =
                            Modifier
                                .clip(ThemeSpec.Card.tagShape)
                                .background(ThemeSemantics.accent)
                                .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.xs),
                        fontSize = ThemeSpec.Type.label,
                        fontFamily = ThemeSpec.Font.broadcast,
                        fontWeight = FontWeight.ExtraBold,
                        color = ThemeSemantics.textInverse,
                        maxLines = 1,
                    )
                }
            }
            CardSide(bug.away, bug, away = true, color = colors.first)
            CardSide(bug.home, bug, away = false, color = colors.second)
            Text(
                if (bug.phase == ScoreboardModel.Phase.UPCOMING &&
                    bug.kickoff.isNotBlank()
                ) {
                    stringResource(R.string.sports_starts_at, bug.kickoff)
                } else {
                    bug.status
                },
                fontSize = ThemeSpec.Type.meta,
                fontFamily = ThemeSpec.Font.broadcast,
                color = ThemeSemantics.accentBright,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        bug.place?.let { Muted(it, ThemeSpec.Type.micro) }
        ballLine(g.situation)?.let { Muted(it, ThemeSpec.Type.micro) }
        oddsFact(g, bug)?.let { Muted(it, ThemeSpec.Type.micro) }
        if (periods.isNotEmpty()) PeriodTable(bug, periods, periodLabels(path, periods.size))
    }
}

/**
 * "DraftKings \u00b7 CIN -6.5 \u00b7 O/U 45.5 \u00b7 BAL +190 / CIN -220": the book, the line and both prices, as the
 * feed publishes them. Null when the feed names no active book.
 */
@Composable
private fun oddsFact(
    g: EspnScoreboardClient.Score,
    bug: ScoreboardModel.Bug,
): String? {
    val odds = g.odds ?: return null
    val prices =
        listOfNotNull(
            odds.awayMoneyLine?.let { "${bug.away.abbr} $it" },
            odds.homeMoneyLine?.let { "${bug.home.abbr} $it" },
        ).joinToString(" / ")
    return listOfNotNull(odds.book, odds.spread, odds.total, prices.ifBlank { null })
        .joinToString(" \u00b7 ")
        .ifBlank { null }
}

/**
 * Column headings for a line score, in the sport's own period names: "Q1"…"Q4" then "OT"/"OT2"; hockey's
 * "P1"…"P3" then "OT" and "SO"; soccer's "H1"/"H2" then "ET1"/"ET2" and "PEN"; baseball's innings then
 * "E1"… for extra innings. A sport with no period count of its own numbers them as the feed lists them.
 */
private fun periodLabels(
    path: String,
    count: Int,
): List<String> {
    val sport = path.substringBefore('/')
    val regulation = ScoreDifferential.regulationPeriods(path)
    val prefix =
        when (sport) {
            "football", "basketball", "australian-football" -> "Q"
            "hockey" -> "P"
            "soccer", "rugby", "rugby-league" -> "H"
            else -> ""
        }
    return (1..count).map { n ->
        when {
            regulation <= 0 || n <= regulation -> "$prefix$n"
            sport == "hockey" -> if (n == regulation + 1) "OT" else "SO"
            sport == "soccer" -> if (n <= regulation + 2) "ET${n - regulation}" else "PEN"
            sport == "baseball" -> "E${n - regulation}"
            n - regulation == 1 -> "OT"
            else -> "OT${n - regulation}"
        }
    }
}

@Composable
private fun PeriodTable(
    bug: ScoreboardModel.Bug,
    periods: List<MatchSummary.Period>,
    labels: List<String>,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ThemeSpec.Card.corner))
            .background(ThemeSemantics.surfaceRest)
            .padding(ThemeSpec.Space.sm),
    ) {
        PeriodRow("", labels, ThemeSemantics.textSecondary)
        PeriodRow(bug.away.abbr, periods.map { it.away }, ThemeSemantics.textEmphatic)
        PeriodRow(bug.home.abbr, periods.map { it.home }, ThemeSemantics.textEmphatic)
    }
}

@Composable
private fun PeriodRow(
    team: String,
    values: List<String>,
    color: Color,
) {
    Row(Modifier.fillMaxWidth()) {
        Cell(team.take(4), color, Modifier.width(TeamColumnWidth), TextAlign.Start)
        values.forEach { Cell(it, color, Modifier.weight(1f)) }
    }
}

@Composable
private fun Cell(
    text: String,
    color: Color,
    modifier: Modifier,
    align: TextAlign = TextAlign.Center,
) {
    Text(
        text,
        fontSize = ThemeSpec.Type.micro,
        fontFamily = ThemeSpec.Font.broadcast,
        color = color,
        textAlign = align,
        style = TextStyle(fontFeatureSettings = TABULAR),
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
    )
}

/** A row the remote can rest on, so a list of plain facts scrolls. */
@Composable
private fun FactRow(content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ThemeSpec.Card.corner))
            .background(if (focused) ThemeSemantics.surfaceFocus else Color.Transparent)
            .focusable(interactionSource = interaction)
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.xs),
    ) { content() }
}

@Composable
private fun Channels(
    g: EspnScoreboardClient.Score,
    signedIn: Boolean,
    matches: List<GameChannelResolver.Match>?,
    rights: List<String>,
    onWatch: (GameChannelResolver.Match) -> Unit,
    onRetry: () -> Unit,
) {
    val unreachable = signedIn && matches?.isEmpty() == true && LiveChannels.refreshFailed && LiveChannels.cached().isEmpty()
    val note =
        when {
            !signedIn -> stringResource(R.string.sports_sign_in_watch)
            matches == null -> stringResource(R.string.sports_finding_broadcast)
            unreachable -> providerUnreachableMessage()
            matches.isEmpty() -> stringResource(R.string.sports_no_channel)
            else -> null
        }
    val listed = rights.ifEmpty { (listOfNotNull(g.network) + g.networks).distinct() }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        contentPadding = PaddingValues(bottom = ThemeSpec.Space.lg),
    ) {
        if (note != null) item { Muted(note, ThemeSpec.Type.meta) }
        if (unreachable) item { DialogButton(stringResource(R.string.catalog_retry), onClick = onRetry) }
        if (signedIn) {
            items(matches.orEmpty(), key = { it.stream.streamId }) { m ->
                DialogButton(GuideModel.displayName(m.stream.name), matchReasonLabel(m.reason)) { onWatch(m) }
            }
        }
        if (listed.isNotEmpty()) {
            item { Muted(stringResource(R.string.sports_where_to_watch), ThemeSpec.Type.label, Modifier.padding(top = ThemeSpec.Space.sm)) }
            items(listed, contentType = { "where" }) { name -> FactRow { Muted(name, ThemeSpec.Type.meta) } }
        }
    }
}

@Composable
private fun SideNames(bug: ScoreboardModel.Bug) {
    Row(Modifier.fillMaxWidth().padding(horizontal = ThemeSpec.Space.md), verticalAlignment = Alignment.CenterVertically) {
        Mark(bug.away.abbr, bug.away.logo, MarkSize)
        Spacer(Modifier.width(ThemeSpec.Space.sm))
        Heading(bug.away.name, Modifier.weight(1f), TextAlign.Start)
        Heading(bug.home.name, Modifier.weight(1f), TextAlign.End)
        Spacer(Modifier.width(ThemeSpec.Space.sm))
        Mark(bug.home.abbr, bug.home.logo, MarkSize)
    }
}

@Composable
private fun Heading(
    text: String,
    modifier: Modifier,
    align: TextAlign,
) {
    Text(
        text,
        fontSize = ThemeSpec.Type.label,
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = FontWeight.Bold,
        color = ThemeSemantics.textEmphatic,
        textAlign = align,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Both sides' figures with their shares as a bar. */
@Composable
private fun Stats(
    bug: ScoreboardModel.Bug,
    stats: List<MatchSummary.Stat>,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
        SideNames(bug)
        LazyColumn(contentPadding = PaddingValues(bottom = ThemeSpec.Space.lg)) {
            items(stats, key = { it.label }) { stat -> FactRow { StatLine(stat) } }
        }
    }
}

/**
 * The home side's win chance across the game, with ESPN's pre-match projection under it. The midline is a coin
 * flip, so the plot reads at a glance; the last point is the chance now, and that is the number in the heading.
 */
@Composable
private fun Probability(
    bug: ScoreboardModel.Bug,
    summary: MatchSummary?,
) {
    val series = summary?.winProbability.orEmpty()
    val prediction = summary?.prediction
    val home = bug.home.abbr
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
        SideNames(bug)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Heading(stringResource(R.string.sports_win_probability_for, home), Modifier.weight(1f), TextAlign.Start)
            series.lastOrNull()?.let {
                Heading("${it.homeWinPercentage.roundToInt()}%", Modifier, TextAlign.End)
            }
        }
        if (series.size > 1) ProbabilityPlot(series)
        prediction?.let {
            Text(
                stringResource(R.string.sports_win_probability_before, home, it.homeWinPercentage.roundToInt()),
                fontSize = ThemeSpec.Type.meta,
                color = ThemeSemantics.textTertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** One line, no axis chrome: the midline is 50%, the fill marks the home side's side of it. */
@Composable
private fun ProbabilityPlot(series: List<MatchSummary.WinProb>) {
    val line = ThemeSemantics.accentBright
    val midline = ThemeSemantics.hairline
    Canvas(Modifier.fillMaxWidth().height(WinProbHeight)) {
        val mid = size.height / 2f
        drawLine(midline, Offset(0f, mid), Offset(size.width, mid), strokeWidth = PlotMidline.toPx())
        val step = size.width / (series.size - 1)
        val points =
            series.mapIndexed { index, point ->
                Offset(index * step, size.height * (1f - (point.homeWinPercentage / 100.0).toFloat().coerceIn(0f, 1f)))
            }
        val area =
            Path().apply {
                moveTo(points.first().x, mid)
                points.forEach { lineTo(it.x, it.y) }
                lineTo(points.last().x, mid)
                close()
            }
        drawPath(area, line.copy(alpha = 0.16f))
        val path =
            Path().apply {
                moveTo(points.first().x, points.first().y)
                points.forEach { lineTo(it.x, it.y) }
            }
        drawPath(path, line, style = Stroke(width = PlotStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(line, radius = PlotDot.toPx(), center = points.last())
    }
}

@Composable
private fun StatLine(stat: MatchSummary.Stat) {
    Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Heading(stat.away, Modifier.width(StatColumnWidth), TextAlign.Start)
            Text(
                stat.label,
                fontSize = ThemeSpec.Type.meta,
                color = ThemeSemantics.textSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Heading(stat.home, Modifier.width(StatColumnWidth), TextAlign.End)
        }
        // Only plain numbers have a share; "5-12" or "31:04" stay as text.
        val away = stat.away.removeSuffix("%").toFloatOrNull()
        val home = stat.home.removeSuffix("%").toFloatOrNull()
        if (away != null && home != null && away >= 0f && home >= 0f && away + home > 0f) {
            Row(Modifier.fillMaxWidth().height(StatBarHeight), horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                if (away > 0f) Bar(ThemeSemantics.accentBright, Modifier.weight(away))
                if (home > 0f) Bar(ThemeSemantics.textSecondary.copy(alpha = 0.55f), Modifier.weight(home))
            }
        }
    }
}

@Composable
private fun Bar(
    color: Color,
    modifier: Modifier,
) {
    Box(modifier.fillMaxHeight().background(color))
}

@Composable
private fun Lineups(
    bug: ScoreboardModel.Bug,
    summary: MatchSummary,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
        SideNames(bug)
        val rows = maxOf(summary.away.size, summary.home.size)
        LazyColumn(contentPadding = PaddingValues(bottom = ThemeSpec.Space.lg)) {
            itemsIndexed(List(rows) { it }) { i, _ ->
                val away = summary.away.getOrNull(i)
                val home = summary.home.getOrNull(i)
                FactRow {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                        PlayerCell(away, Modifier.weight(1f))
                        PlayerCell(home, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** Starters in full strength, the bench dimmed below them. */
@Composable
private fun PlayerCell(
    player: MatchSummary.Player?,
    modifier: Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (player == null) return@Row
        val color = if (player.starter) ThemeSemantics.textEmphatic else ThemeSemantics.textTertiary
        Cell(player.number, color, Modifier.width(NumberColumnWidth), TextAlign.Start)
        Text(
            player.name,
            fontSize = ThemeSpec.Type.meta,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Cell(player.position, ThemeSemantics.textTertiary, Modifier.padding(start = ThemeSpec.Space.xs), TextAlign.End)
    }
}

@Composable
private fun Events(
    bug: ScoreboardModel.Bug,
    events: List<MatchSummary.Event>,
) {
    LazyColumn(contentPadding = PaddingValues(bottom = ThemeSpec.Space.lg)) {
        items(events, contentType = { "event" }) { event ->
            FactRow {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cell(event.time, ThemeSemantics.accentBright, Modifier.width(EventTimeWidth), TextAlign.Start)
                    Box(Modifier.width(EventMarkWidth)) {
                        event.awaySide?.let { away ->
                            val side = if (away) bug.away else bug.home
                            Mark(side.abbr, side.logo, EventMarkSize)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            event.title,
                            fontSize = ThemeSpec.Type.meta,
                            fontWeight = FontWeight.SemiBold,
                            color = ThemeSemantics.textEmphatic,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (event.detail.isNotEmpty()) {
                            val size = ThemeSpec.Type.micro
                            Text(
                                event.detail,
                                fontSize = size,
                                lineHeight = ThemeSpec.Type.leading(size, 1.25f),
                                color = ThemeSemantics.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Injuries(summary: MatchSummary) {
    LazyColumn(contentPadding = PaddingValues(bottom = ThemeSpec.Space.lg)) {
        items(summary.injuries, contentType = { "injury" }) { injury ->
            FactRow {
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            injury.player,
                            fontSize = ThemeSpec.Type.meta,
                            fontWeight = FontWeight.SemiBold,
                            color = ThemeSemantics.textEmphatic,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (injury.detail.isNotEmpty()) {
                            Text(
                                injury.detail,
                                fontSize = ThemeSpec.Type.micro,
                                color = ThemeSemantics.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Cell(injury.status, ThemeSemantics.accentBright, Modifier.width(EndColumnWidth), TextAlign.End)
                }
            }
        }
    }
}

@Composable
private fun Leaders(summary: MatchSummary) {
    LazyColumn(contentPadding = PaddingValues(bottom = ThemeSpec.Space.lg)) {
        items(summary.leaders, contentType = { "leader" }) { leader ->
            FactRow {
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        leader.category,
                        fontSize = ThemeSpec.Type.meta,
                        fontWeight = FontWeight.SemiBold,
                        color = ThemeSemantics.textEmphatic,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        leader.player,
                        fontSize = ThemeSpec.Type.meta,
                        color = ThemeSemantics.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Cell(leader.displayValue, ThemeSemantics.accentBright, Modifier.width(EndColumnWidth), TextAlign.End)
                }
            }
        }
    }
}

private val FigureWidth = 44.dp

/** Rows of the table kept above the first side's row when it opens. */
private const val TABLE_LEAD_ROWS = 3

/** The groups either side is in: the sides in full strength, the rest of the table dimmed. */
@Composable
private fun Table(
    columns: List<LeagueStandings.Column>,
    groups: List<LeagueStandings.Group>,
    sides: Set<String>,
) {
    // A long table opens just above the first side, so the game's place in it is on screen.
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (firstSideIndex(groups, sides) - TABLE_LEAD_ROWS).coerceAtLeast(0))
    LazyColumn(state = state, contentPadding = PaddingValues(bottom = ThemeSpec.Space.lg)) {
        groups.forEachIndexed { gi, group ->
            item(key = "group:$gi") { TableHead(group.name, columns) }
            items(group.rows, key = { "$gi:${it.teamId}" }) { row -> FactRow { TableRow(row, columns, row.teamId in sides) } }
        }
    }
}

/** The list index of the first side's row: each group is its heading followed by its rows. */
private fun firstSideIndex(
    groups: List<LeagueStandings.Group>,
    sides: Set<String>,
): Int {
    var index = 0
    for (group in groups) {
        val at = group.rows.indexOfFirst { it.teamId in sides }
        if (at >= 0) return index + 1 + at
        index += 1 + group.rows.size
    }
    return 0
}

@Composable
private fun TableHead(
    name: String,
    columns: List<LeagueStandings.Column>,
) {
    Row(
        Modifier.fillMaxWidth().padding(
            start = ThemeSpec.Space.md,
            end = ThemeSpec.Space.md,
            top = ThemeSpec.Space.sm,
            bottom = ThemeSpec.Space.xs,
        ),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            name,
            fontSize = ThemeSpec.Type.label,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        columns.forEach { Cell(stringResource(it.label), ThemeSemantics.textTertiary, Modifier.width(FigureWidth)) }
    }
}

@Composable
private fun TableRow(
    row: LeagueStandings.Row,
    columns: List<LeagueStandings.Column>,
    side: Boolean,
) {
    val color = if (side) ThemeSemantics.textEmphatic else ThemeSemantics.textSecondary
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Cell(row.place.toString(), color, Modifier.width(NumberColumnWidth), TextAlign.Start)
        Mark(row.abbr, row.logo, EventMarkSize)
        Spacer(Modifier.width(ThemeSpec.Space.sm))
        Text(
            row.name,
            fontSize = ThemeSpec.Type.meta,
            fontWeight = if (side) FontWeight.Bold else FontWeight.Normal,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        columns.forEach { c -> Cell(row.values[c] ?: "–", color, Modifier.width(FigureWidth)) }
    }
}

/** The broadcasters the sports guide lists for this game: the guide game nearest in time that names a side. */
private suspend fun guideRights(
    league: String,
    g: EspnScoreboardClient.Score,
): List<String> {
    val feed = SportsGuideFeedClient.cached() ?: return emptyList()
    val slug =
        LeagueCatalog.ALL_LEAGUES
            .firstOrNull { it.first.equals(league, ignoreCase = true) }
            ?.second
            ?.substringAfterLast('/') ?: league.lowercase()

    fun startMs(utc: String) =
        suspendRunCatching {
            Instant.parse(utc).toEpochMilli()
        }.getOrDefault(0L)
    val sides = listOfNotNull(g.nameA, g.nameB).filter(String::isNotBlank)
    val match =
        SportsGuideFeedClient.gamesForLeague(feed, slug).minByOrNull { game ->
            val at = startMs(game.startUtc)
            val delta = if (g.startMs > 0L && at > 0L) abs(at - g.startMs) else Long.MAX_VALUE / 2
            if (sides.any { game.title.contains(it, ignoreCase = true) }) delta else delta + 86_400_000L
        } ?: return emptyList()
    val at = startMs(match.startUtc)
    if (g.startMs > 0L && at > 0L && abs(at - g.startMs) > 3_600_000L) return emptyList()
    return match.rightsCurated.filter(String::isNotBlank).distinct()
}
