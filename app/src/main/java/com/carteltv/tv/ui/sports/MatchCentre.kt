package com.carteltv.tv.ui.sports

import androidx.annotation.StringRes
import com.carteltv.tv.R
import androidx.compose.ui.res.stringResource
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.carteltv.tv.AppScope
import com.carteltv.tv.alert.KickoffAlertScheduler
import com.carteltv.tv.alert.LiveScoreMonitor
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.espn.GameChannelFinder
import com.carteltv.tv.data.espn.GameChannelResolver
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.MatchSummary
import com.carteltv.tv.data.espn.ScoreRefreshPolicy
import com.carteltv.tv.data.espn.ScoreboardModel
import com.carteltv.tv.data.espn.SportsTimeZone
import com.carteltv.tv.data.espn.surfaceForLeague
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.sportsguide.SportsGuideFeedClient
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.recording.GameRecordings
import com.carteltv.tv.recording.RecordingScheduler
import com.carteltv.tv.recording.RecordingService
import com.carteltv.tv.ui.components.FilterChip
import com.carteltv.tv.ui.components.SurfaceBackdrop
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.rememberAppStarted
import com.carteltv.tv.ui.components.rememberClock
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The match centre: one game with its score and actions down the left, and its channels, stats, line-ups and
 * events on the right. A part the feeds do not publish for this game has no tab.
 */

private enum class Part(
    @StringRes val title: Int,
) {
    CHANNELS(R.string.sports_channels_tab),
    STATS(R.string.sports_stats_tab),
    LINEUPS(R.string.sports_lineups_tab),
    EVENTS(R.string.sports_events_tab),
}

private val PanelShape = RoundedCornerShape(20.dp)
private val SideWidth = 280.dp

/** What the viewer can do with one game and everything known about it. */
@Composable
fun GameSheet(
    league: String,
    g: EspnScoreboardClient.Score,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
) {
    val ctx = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val client = ProviderSession.current
    var tick by remember { mutableIntStateOf(0) }
    var matches by remember(g.name) { mutableStateOf<List<GameChannelResolver.Match>?>(null) }
    var rights by remember(g.name, g.startMs) { mutableStateOf<List<String>>(emptyList()) }
    var part by remember(g.name) { mutableStateOf(Part.CHANNELS) }
    val first = remember { FocusRequester() }
    val started = rememberAppStarted()
    val shielded = remember { AppPreferences.spoilerShield }
    val path = g.leaguePath ?: LeagueCatalog.pathFor(league)

    // Nothing to show before the start, and a spoiler-free viewer is shown nothing that gives the game away.
    val summary by produceState<MatchSummary?>(null, g.eventId, started) {
        val id = g.eventId ?: return@produceState
        if (!started) return@produceState
        while (true) {
            MatchSummary.load(path, id)?.let { value = it }
            if (g.state != "in") break
            delay(ScoreRefreshPolicy.SHARE_MS)
        }
    }
    LaunchedEffect(g.name, g.startMs, league) { rights = guideRights(league, g) }
    LaunchedEffect(g.name) { matches = suspendRunCatching { GameChannelFinder.rank(ctx, g, league) }.getOrDefault(emptyList()) }
    // Asked again when the matches arrive, so focus moves to the watch button once there is one.
    LaunchedEffect(matches != null) { suspendRunCatching { first.awaitFocus() } }

    fun watch(m: GameChannelResolver.Match) {
        val c = client ?: return
        AppPreferences.sportsChannelPicks = GameChannelResolver.withPick(AppPreferences.sportsChannelPicks, g, m.stream.streamId)
        AppLauncher.player(ctx, c.liveUrl(m.stream.streamId), m.stream.name, "live:${m.stream.streamId}")
        onDismiss()
    }

    val found = summary
    val hidden = shielded && g.state != "pre"
    val parts =
        listOfNotNull(
            Part.CHANNELS,
            Part.STATS.takeIf { !hidden && found?.stats?.isNotEmpty() == true },
            Part.LINEUPS.takeIf { found != null && (found.away.isNotEmpty() || found.home.isNotEmpty()) },
            Part.EVENTS.takeIf { !hidden && found?.events?.isNotEmpty() == true },
        )
    val shown = part.takeIf { it in parts } ?: Part.CHANNELS
    val now = rememberClock(1_000L).time
    val bug = ScoreboardModel.build(g, now, SportsTimeZone.live, shielded)

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 40.dp, vertical = 24.dp)
                .clip(PanelShape)
                .background(ThemeSemantics.surfaceModal)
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
                    found
                        ?.periods
                        .orEmpty()
                        .takeUnless { hidden }
                        .orEmpty(),
                    path,
                )

                val followed = remember(tick) { LiveScoreMonitor.isFollowed(ctx, league, g.name) }
                val reminded = remember(tick) { KickoffAlertScheduler.hasAlert(ctx, league, g.name) }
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
                    LiveScoreMonitor.toggle(ctx, league, g.name)
                    tick++
                    onChanged()
                }
                if (g.state == "pre") {
                    DialogButton(if (reminded) KickoffAlertScheduler.CANCEL_TEXT else KickoffAlertScheduler.ARM_TEXT) {
                        if (reminded) {
                            KickoffAlertScheduler.cancelAlert(ctx, league, g.name)
                        } else {
                            KickoffAlertScheduler.armAlert(
                                ctx,
                                league,
                                g,
                                top?.let { client?.liveUrl(it.stream.streamId) },
                                top?.stream?.name,
                            )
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
                listOfNotNull(g.nameB, g.nameA).distinct().forEach { team ->
                    val mine = remember(tick, team) { KickoffAlertScheduler.inCrew(ctx, league, team) }
                    DialogButton(if (mine) stringResource(R.string.sports_unfollow_team, team) else stringResource(R.string.sports_follow_team, team)) {
                        KickoffAlertScheduler.toggleCrew(ctx, league, team)
                        tick++
                        onChanged()
                    }
                    val recorded = remember(tick, team) { GameRecordings.recordsTeam(ctx, league, team) }
                    DialogButton(if (recorded) stringResource(R.string.sports_stop_team_recording, team) else stringResource(R.string.sports_record_team, team)) {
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
                        Part.CHANNELS -> Channels(g, client != null, matches, rights, ::watch)
                        Part.STATS -> Stats(league, bug, found?.stats.orEmpty())
                        Part.LINEUPS -> found?.let { Lineups(bug, it) }
                        Part.EVENTS -> Events(bug, found?.events.orEmpty())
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
    periods: List<MatchSummary.Period>,
    path: String,
) {
    Muted(LeagueCatalog.displayName(league), ThemeSpec.Type.meta)
    CardSide(bug.away, bug, away = true)
    CardSide(bug.home, bug, away = false)
    Text(
        if (bug.phase == ScoreboardModel.Phase.UPCOMING && bug.kickoff.isNotBlank()) stringResource(R.string.sports_starts_at, bug.kickoff) else bug.status,
        fontSize = ThemeSpec.Type.meta,
        fontFamily = ThemeSpec.Font.broadcast,
        color = ThemeSemantics.accentBright,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    bug.place?.let { Muted(it, ThemeSpec.Type.micro) }
    if (periods.isNotEmpty()) PeriodTable(bug, periods, periodPrefix(path))
}

private fun periodPrefix(path: String): String =
    when (path.substringBefore('/')) {
        "football", "basketball", "australian-football" -> "Q"
        "hockey" -> "P"
        "soccer", "rugby", "rugby-league" -> "H"
        else -> ""
    }

@Composable
private fun PeriodTable(
    bug: ScoreboardModel.Bug,
    periods: List<MatchSummary.Period>,
    prefix: String,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ThemeSpec.Card.corner))
            .background(ThemeSemantics.surfaceRest)
            .padding(ThemeSpec.Space.sm),
    ) {
        PeriodRow("", periods.indices.map { "$prefix${it + 1}" }, ThemeSemantics.textSecondary)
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
        Cell(team.take(4), color, Modifier.width(40.dp), TextAlign.Start)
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
            .background(if (focused) ThemeSemantics.surfaceSelected else Color.Transparent)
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
) {
    val note =
        when {
            !signedIn -> stringResource(R.string.sports_sign_in_watch)
            matches == null -> stringResource(R.string.sports_finding_broadcast)
            matches.isEmpty() -> stringResource(R.string.sports_no_channel)
            else -> null
        }
    val listed = rights.ifEmpty { (listOfNotNull(g.network) + g.networks).distinct() }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        contentPadding = PaddingValues(bottom = ThemeSpec.Space.lg),
    ) {
        if (note != null) item { Muted(note, ThemeSpec.Type.meta) }
        if (signedIn) {
            items(matches.orEmpty(), key = { it.stream.streamId }) { m ->
                DialogButton(GuideModel.displayName(m.stream.name), matchReasonLabel(m.reason)) { onWatch(m) }
            }
        }
        if (listed.isNotEmpty()) {
            item { Muted(stringResource(R.string.sports_where_to_watch), ThemeSpec.Type.label, Modifier.padding(top = ThemeSpec.Space.sm)) }
            items(listed) { name -> FactRow { Muted(name, ThemeSpec.Type.meta) } }
        }
    }
}

@Composable
private fun SideNames(bug: ScoreboardModel.Bug) {
    Row(Modifier.fillMaxWidth().padding(horizontal = ThemeSpec.Space.md), verticalAlignment = Alignment.CenterVertically) {
        Mark(bug.away.abbr, bug.away.logo, 22.dp)
        Spacer(Modifier.width(ThemeSpec.Space.sm))
        Heading(bug.away.name, Modifier.weight(1f), TextAlign.Start)
        Heading(bug.home.name, Modifier.weight(1f), TextAlign.End)
        Spacer(Modifier.width(ThemeSpec.Space.sm))
        Mark(bug.home.abbr, bug.home.logo, 22.dp)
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

/** Both sides' figures with their shares as a bar, over the game's playing surface. */
@Composable
private fun Stats(
    league: String,
    bug: ScoreboardModel.Bug,
    stats: List<MatchSummary.Stat>,
) {
    Box(Modifier.fillMaxSize()) {
        surfaceForLeague(league)?.let { SurfaceBackdrop(it, Modifier.fillMaxSize().alpha(0.25f)) }
        Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
            SideNames(bug)
            LazyColumn(contentPadding = PaddingValues(bottom = ThemeSpec.Space.lg)) {
                items(stats, key = { it.label }) { stat -> FactRow { StatLine(stat) } }
            }
        }
    }
}

@Composable
private fun StatLine(stat: MatchSummary.Stat) {
    Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Heading(stat.away, Modifier.width(80.dp), TextAlign.Start)
            Text(
                stat.label,
                fontSize = ThemeSpec.Type.meta,
                color = ThemeSemantics.textSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Heading(stat.home, Modifier.width(80.dp), TextAlign.End)
        }
        // Only plain numbers have a share; "5-12" or "31:04" stay as text.
        val away = stat.away.removeSuffix("%").toFloatOrNull()
        val home = stat.home.removeSuffix("%").toFloatOrNull()
        if (away != null && home != null && away >= 0f && home >= 0f && away + home > 0f) {
            Row(Modifier.fillMaxWidth().height(4.dp), horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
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
    Box(modifier.fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(color))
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
        Cell(player.number, color, Modifier.width(28.dp), TextAlign.Start)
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
        items(events) { event ->
            FactRow {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cell(event.time, ThemeSemantics.accentBright, Modifier.width(96.dp), TextAlign.Start)
                    Box(Modifier.width(30.dp)) {
                        event.awaySide?.let { away ->
                            val side = if (away) bug.away else bug.home
                            Mark(side.abbr, side.logo, 20.dp)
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
        runCatching {
            java.time.Instant
                .parse(utc)
                .toEpochMilli()
        }.getOrDefault(0L)
    val sides = listOfNotNull(g.nameA, g.nameB).filter(String::isNotBlank)
    val match =
        SportsGuideFeedClient.gamesForLeague(feed, slug).minByOrNull { game ->
            val at = startMs(game.startUtc)
            val delta = if (g.startMs > 0L && at > 0L) kotlin.math.abs(at - g.startMs) else Long.MAX_VALUE / 2
            if (sides.any { game.title.contains(it, ignoreCase = true) }) delta else delta + 86_400_000L
        } ?: return emptyList()
    val at = startMs(match.startUtc)
    if (g.startMs > 0L && at > 0L && kotlin.math.abs(at - g.startMs) > 3_600_000L) return emptyList()
    return match.rightsCurated.filter(String::isNotBlank).distinct()
}
