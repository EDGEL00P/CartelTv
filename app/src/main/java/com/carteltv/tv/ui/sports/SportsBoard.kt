package com.carteltv.tv.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.espn.EspnDateMapper
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.MatchConditions
import com.carteltv.tv.data.espn.MatchConditionsSource
import com.carteltv.tv.data.espn.RacingClient
import com.carteltv.tv.data.espn.ScoreboardModel
import com.carteltv.tv.data.espn.SportsTimeZone
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.ui.components.BoardReadout
import com.carteltv.tv.ui.components.EdgeLight
import com.carteltv.tv.ui.components.FocusMemoryStore
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.components.TeamLogo
import com.carteltv.tv.ui.components.combinedClickableNoIndication
import com.carteltv.tv.ui.components.entryFocus
import com.carteltv.tv.ui.components.keyFocusTarget
import com.carteltv.tv.ui.components.rememberClock
import com.carteltv.tv.ui.components.rememberKeyFocusRegistry
import com.carteltv.tv.ui.components.restoreKeyFocus
import com.carteltv.tv.ui.nav.ShellChrome
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.focusSurface
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.boardRow
import com.carteltv.tv.ui.theme.floatingPane
import com.carteltv.tv.ui.theme.focusElevation
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusScaleState
import java.time.ZoneId

// The board's pieces: the preview window, the deck cards for games and events, and the card the game view shares.

/** One card on the board. Racing, golf and tennis are events with no two sides to score. */
internal sealed interface BoardPick {
    val key: String

    class Match(
        val game: Game,
    ) : BoardPick {
        override val key = gameKey(game)
    }

    class Event(
        val race: RacingClient.Race,
    ) : BoardPick {
        override val key = "event:${race.name}_${race.startMs}"
    }
}

internal class BoardRow(
    val key: String,
    val title: String,
    val picks: List<BoardPick>,
    /** The competition's own badge, so a group head is named by its mark as well as by its name. */
    val logo: String? = null,
    /** Whether a game in this group is being played now: the group leads the board and its head says so. */
    val live: Boolean = false,
)

/** The feed's own id separates a doubleheader, where both games share a name and a day. */
internal fun gameKey(game: Game): String = "${game.first}:${game.second.eventId ?: "${game.second.name}@${game.second.startMs}"}"

private val PreviewWidth = ThemeSpec.Layout.boardPreviewWidth
private val PreviewHeight = ThemeSpec.Layout.boardPreviewHeight
private val CardShape = RoundedCornerShape(ThemeSpec.Card.corner)
private val PaneShape = RoundedCornerShape(ThemeSpec.Card.cornerLg)

@Composable
internal fun PreviewWindow(
    player: ExoPlayer?,
    feed: LiveFeed,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .width(PreviewWidth)
            .height(PreviewHeight)
            // A plate, not a pane: the preview holds content, so it is opaque over the deck's art.
            .floatingPane(PaneShape, fill = ThemeSemantics.surfaceRest),
        contentAlignment = Alignment.Center,
    ) {
        if (player != null) FeedPicture(player, Modifier.fillMaxSize())
        val channel =
            feed.current
                ?.stream
                ?.name
                ?.let { GuideModel.displayName(it) }
        val line =
            when {
                feed.exhausted -> stringResource(R.string.sports_no_channel_play)
                channel != null -> stringResource(R.string.sports_channel_fullscreen, channel)
                else -> return@Box
            }
        Text(
            line,
            fontSize = ThemeSpec.Type.micro,
            color = ThemeSemantics.onMedia,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, ThemeSemantics.scrimModal)))
                    .padding(horizontal = ThemeSpec.Space.sm, vertical = ThemeSpec.Space.xs),
        )
    }
}

/** One line of the board: the feature, a group's heading, or a game or an event. */
private sealed interface ScoreItem {
    val key: String

    /** The live game the page leads with, at feature size. */
    class Feature(
        val pick: BoardPick.Match,
    ) : ScoreItem {
        override val key = "feature:${pick.key}"
    }

    class Head(
        val row: BoardRow,
    ) : ScoreItem {
        override val key = "head:${row.key}"
    }

    class Pick(
        val pick: BoardPick,
    ) : ScoreItem {
        override val key = pick.key
    }
}

/** What the board says about the line in focus: the readout above the rows. */
private data class ScoreReading(
    val label: String,
    val facts: String?,
    val action: String,
    val state: String? = null,
)

private val ScoreShape: Shape = RoundedCornerShape(ThemeSpec.Card.cornerSm)

/** The state column: a kickoff, a quarter clock or a result, right-aligned so every row starts level. */
private val STATE_WIDTH = 96.dp

/** The networks column, so the board says where a game can be watched. */
private val NETWORK_WIDTH = 132.dp

/** The provider-channel chip's slot; it reserves its room on every row so the score column stays put. */
private val CHANNEL_WIDTH = 148.dp

/**
 * The scores board: the live game at feature size on its own plate, then the day's remaining games grouped by
 * competition — the state at the left, the two sides stacked on their colour plates, every score in one ruled
 * tabular column at the right — under a single readout naming the line in focus. Up and down walk the lines, OK
 * opens the game, a long press opens its options.
 */
@Composable
internal fun ScoreBoard(
    rows: List<BoardRow>,
    zone: String,
    entry: FocusRequester,
    entryEnabled: Boolean,
    shielded: Boolean,
    followed: Set<String>,
    rights: (Game) -> List<String>,
    /** The provider's channel for a game the viewer can watch now; null for one they cannot. */
    channel: (Game) -> String?,
    onChannels: (Game) -> Boolean,
    onOpen: (Game) -> Unit,
    onMenu: (Game) -> Unit,
    onLeagues: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val now = rememberClock(15_000L).time
    // The one live game leads the page at feature size, and its row is left out of the list below, so a live game
    // is never shown twice and the first thing on the board is always what is being played.
    val featured =
        remember(rows) {
            rows.asSequence()
                .flatMap { it.picks.asSequence() }
                .filterIsInstance<BoardPick.Match>()
                .firstOrNull { it.game.second.state == "in" }
        }
    val items =
        remember(rows, featured) {
            buildList {
                featured?.let { add(ScoreItem.Feature(it)) }
                rows.forEach { row ->
                    add(ScoreItem.Head(row))
                    row.picks.forEach { if (it.key != featured?.key) add(ScoreItem.Pick(it)) }
                }
            }
        }
    val keys = remember(items) { items.map { it.key } }
    val firstPick = remember(items) { items.indexOfFirst { it is ScoreItem.Pick || it is ScoreItem.Feature } }
    val listState = rememberLazyListState()
    val registry = rememberKeyFocusRegistry()
    val hasRestorableFocus = FocusMemoryStore.peek(zone) in keys
    LaunchedEffect(zone) { restoreKeyFocus(zone, keys, registry) { listState.scrollToItem(it) } }
    // The bar's Down returns to the row the viewer was on, as it did over the deck.
    DisposableEffect(Unit) {
        ShellChrome.lastContentFocus = entry
        onDispose { if (ShellChrome.lastContentFocus === entry) ShellChrome.lastContentFocus = null }
    }

    val watch = stringResource(R.string.home_watch_now)
    val options = stringResource(R.string.home_game_options)
    val liveLabel = stringResource(R.string.sports_live)
    val following = stringResource(R.string.sports_following)
    val leagues = stringResource(R.string.sports_leagues)
    val scope = stringResource(R.string.sports_board_count, rows.sumOf { it.picks.size })
    var reading by remember { mutableStateOf<ScoreReading?>(null) }

    Column(modifier) {
        BoardReadout(
            label = reading?.label ?: stringResource(R.string.sports_scores_tab),
            facts = reading?.facts ?: scope,
            action = reading?.action ?: "",
            state = reading?.state,
        )
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = ThemeSpec.Space.sm),
            // Rows stack with no gap: each row's own foot rule is the seam, so the board reads as one table.
            verticalArrangement = Arrangement.Top,
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
                when (item) {
                    is ScoreItem.Feature -> {
                        val game = item.pick.game
                        val bug = ScoreboardModel.build(game.second, now, SportsTimeZone.live, shielded)
                        val live = bug.phase == ScoreboardModel.Phase.LIVE
                        val networks = bug.networks.ifEmpty { rights(game) }
                        val label = stringResource(R.string.sports_matchup, bug.away.name, bug.home.name)
                        val facts =
                            listOfNotNull(
                                LeagueCatalog.displayName(game.first),
                                bug.place,
                                networks.take(2).joinToString(" \u00b7 ").ifEmpty { null },
                                following.takeIf { item.pick.key in followed },
                            ).joinToString(" \u00b7 ")
                        ScoreFeature(
                            bug = bug,
                            colors = teamColors(game.second),
                            league = LeagueCatalog.displayName(game.first),
                            place = bug.place,
                            networks = networks,
                            channel = channel(game),
                            focus =
                                Modifier
                                    .keyFocusTarget(registry, zone, item.key)
                                    .then(
                                        if (index == firstPick) {
                                            Modifier.entryFocus(key = zone, enabled = entryEnabled && !hasRestorableFocus, requester = entry)
                                        } else {
                                            Modifier
                                        },
                                    ),
                            onFocused = {
                                reading =
                                    ScoreReading(
                                        label,
                                        facts,
                                        if (live && onChannels(game)) watch else options,
                                        liveLabel.takeIf { live },
                                    )
                            },
                            onOpen = { onOpen(game) },
                            onMenu = { onMenu(game) },
                        )
                    }

                    is ScoreItem.Head -> {
                        ScoreHead(item.row)
                    }

                    is ScoreItem.Pick -> {
                        val focus =
                            Modifier
                                .keyFocusTarget(registry, zone, item.key)
                                .then(
                                    if (index == firstPick) {
                                        Modifier.entryFocus(key = zone, enabled = entryEnabled && !hasRestorableFocus, requester = entry)
                                    } else {
                                        Modifier
                                    },
                                )
                        when (val pick = item.pick) {
                            is BoardPick.Match -> {
                                val bug = ScoreboardModel.build(pick.game.second, now, SportsTimeZone.live, shielded)
                                val live = bug.phase == ScoreboardModel.Phase.LIVE
                                val label = stringResource(R.string.sports_matchup, bug.away.name, bug.home.name)
                                val facts =
                                    listOfNotNull(
                                        LeagueCatalog.displayName(pick.game.first),
                                        bug.place,
                                        bug.networks
                                            .ifEmpty { rights(pick.game) }
                                            .take(2)
                                            .joinToString(" \u00b7 ")
                                            .ifEmpty { null },
                                        following.takeIf { pick.key in followed },
                                    ).joinToString(" \u00b7 ")
                                val action = if (live && onChannels(pick.game)) watch else options
                                ScoreMatchRow(
                                    bug = bug,
                                    colors = teamColors(pick.game.second),
                                    focus = focus,
                                    networks = bug.networks.ifEmpty { rights(pick.game) },
                                    channel = channel(pick.game),
                                    onFocused = {
                                        reading = ScoreReading(label, facts, action, liveLabel.takeIf { live })
                                    },
                                    onOpen = { onOpen(pick.game) },
                                    onMenu = { onMenu(pick.game) },
                                )
                            }

                            is BoardPick.Event -> {
                                val race = pick.race
                                val live = race.state == "in"
                                val where = listOfNotNull(race.series.ifBlank { null }, race.circuit).joinToString(" \u00b7 ")
                                ScoreEventRow(
                                    race = race,
                                    nowMs = now,
                                    focus = focus,
                                    onFocused = {
                                        reading = ScoreReading(race.name, where.ifEmpty { null }, leagues, liveLabel.takeIf { live })
                                    },
                                    onOpen = onLeagues,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The board's feature: the live game at the top of the page, at the size a broadcast front page gives it. The sides'
 * own colours rule the plate's top edge and sit behind their marks, the scores take the tallest figures on the screen,
 * the clock runs between them, and the league, ground and network close it along the foot. It is the live game's own
 * entry, so it opens and holds options like any row, and its row is left out of the list below.
 */
@Composable
private fun ScoreFeature(
    bug: ScoreboardModel.Bug,
    colors: Pair<Color, Color>,
    league: String,
    place: String?,
    networks: List<String>,
    channel: String?,
    focus: Modifier,
    onFocused: () -> Unit,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(ThemeSpec.Card.corner)
    Box(
        focus
            .fillMaxWidth()
            .height(ThemeSpec.Layout.scoreFeature)
            .focusSurface(focused, shape)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }.combinedClickableNoIndication(onClick = onOpen, onLongClick = onMenu),
    ) {
        // The sides' own colours along the top edge, the bar a broadcast hangs its lower third from.
        Row(Modifier.fillMaxWidth().height(3.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().background(colors.first))
            Box(Modifier.weight(1f).fillMaxHeight().background(colors.second))
        }
        Row(
            Modifier.fillMaxSize().padding(horizontal = ThemeSpec.Space.xl, vertical = ThemeSpec.Space.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xl),
        ) {
            FeatureSide(bug.away, colors.first, away = true, modifier = Modifier.weight(1f))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg),
                ) {
                    FeatureScore(bug.away.score, bug, away = true)
                    FeatureScore(bug.home.score, bug, away = false)
                }
                FeatureState(bug)
            }
            FeatureSide(bug.home, colors.second, away = false, modifier = Modifier.weight(1f))
        }
        val facts =
            listOfNotNull(league, place, networks.joinToString(" \u00b7 ").ifEmpty { null }, channel)
                .joinToString("  \u00b7  ")
        Text(
            facts,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = ThemeSpec.Space.xl, vertical = ThemeSpec.Space.md),
            fontSize = ThemeSpec.Type.micro,
            fontFamily = ThemeSpec.Font.broadcast,
            color = ThemeSemantics.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** One side of the feature: its mark on its own colour, its name and record beside it, mirrored for the home side. */
@Composable
private fun FeatureSide(
    side: ScoreboardModel.Side,
    plate: Color,
    away: Boolean,
    modifier: Modifier,
) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md, if (away) Alignment.Start else Alignment.End),
    ) {
        if (!away) FeatureName(side, Alignment.End, Modifier.weight(1f))
        Box(
            Modifier.size(ThemeSpec.Layout.scoreFeatureMark).clip(RoundedCornerShape(ThemeSpec.Card.cornerXs)).background(plate),
            contentAlignment = Alignment.Center,
        ) {
            Mark(side.abbr, side.logo, ThemeSpec.Layout.scoreFeatureCrest)
        }
        if (away) FeatureName(side, Alignment.Start, Modifier.weight(1f))
    }
}

@Composable
private fun FeatureName(
    side: ScoreboardModel.Side,
    align: Alignment.Horizontal,
    modifier: Modifier,
) {
    Column(modifier, horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
        Text(
            side.name,
            modifier = Modifier.fillMaxWidth(),
            fontSize = ThemeSpec.Type.cardTitle,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.textEmphatic,
            textAlign = if (align == Alignment.Start) TextAlign.Start else TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        side.record?.let {
            Text(
                it,
                fontFamily = ThemeSpec.Font.broadcast,
                fontSize = ThemeSpec.Type.micro,
                color = ThemeSemantics.textTertiary,
                style = TextStyle(fontFeatureSettings = TABULAR),
                maxLines = 1,
            )
        }
    }
}

/** The feature's own figures: the largest numerals on the page, in the winner's colour once a game is done. */
@Composable
private fun FeatureScore(
    score: String?,
    bug: ScoreboardModel.Bug,
    away: Boolean,
) {
    Text(
        score ?: "\u2013",
        fontSize = ThemeSpec.Type.display,
        fontFamily = ThemeSpec.Font.display,
        fontWeight = FontWeight.Bold,
        color = scoreColor(bug, away, ThemeSemantics.textEmphatic),
        style = TextStyle(fontFeatureSettings = TABULAR),
        maxLines = 1,
    )
}

/** The feature's clock: the accent tag while it runs, the result once it stops, the kickoff before it starts. */
@Composable
private fun FeatureState(bug: ScoreboardModel.Bug) {
    val live = bug.phase == ScoreboardModel.Phase.LIVE
    val text =
        when (bug.phase) {
            ScoreboardModel.Phase.UPCOMING -> bug.kickoff.ifBlank { bug.status }
            else -> bug.status
        }
    if (live) {
        Text(
            text,
            modifier =
                Modifier
                    .clip(ThemeSpec.Card.tagShape)
                    .background(ThemeSemantics.accent)
                    .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.xs),
            fontSize = ThemeSpec.Type.label,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.ExtraBold,
            color = ThemeSemantics.textInverse,
            maxLines = 1,
        )
    } else {
        Text(
            text,
            modifier =
                Modifier
                    .clip(ThemeSpec.Card.tagShape)
                    .background(ThemeSemantics.surfaceRaised)
                    .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.xs),
            fontSize = ThemeSpec.Type.label,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.SemiBold,
            color = ThemeSemantics.textSecondary,
            maxLines = 1,
        )
    }
}

/**
 * A competition's head: its own badge and name over a hairline, so the day's groups read as blocks rather than one
 * long list. It is quiet on purpose: the scores below it are the hero, and a head that shouted would flatten them.
 * A group with a game in progress wears the accent tag, so a live competition is found before its first row is read.
 */
@Composable
private fun ScoreHead(row: BoardRow) {
    Column(Modifier.fillMaxWidth().padding(top = ThemeSpec.Space.xl)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = ThemeSpec.Layout.boardReadout).padding(horizontal = ThemeSpec.Space.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
        ) {
            row.logo?.let { TeamLogo(it, Modifier.height(24.dp), contentDescription = null) }
            Text(
                row.title,
                modifier = Modifier.weight(1f),
                fontSize = ThemeSpec.Type.cell,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = FontWeight.Bold,
                color = ThemeSemantics.textEmphatic,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // The group's size, so a long league is known before it is walked.
            Text(
                stringResource(R.string.sports_board_count, row.picks.size),
                fontSize = ThemeSpec.Type.micro,
                fontFamily = ThemeSpec.Font.broadcast,
                color = ThemeSemantics.textTertiary,
                style = TextStyle(fontFeatureSettings = TABULAR),
                maxLines = 1,
            )
            if (row.live) {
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
        Box(Modifier.fillMaxWidth().height(ThemeSpec.Space.hair).background(ThemeSemantics.hairline))
    }
}

/** One game: its state, the two sides with their marks and records, where to watch it, and the score column. */
@Composable
private fun ScoreMatchRow(
    bug: ScoreboardModel.Bug,
    colors: Pair<Color, Color>,
    focus: Modifier,
    networks: List<String>,
    channel: String?,
    onFocused: () -> Unit,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val live = bug.phase == ScoreboardModel.Phase.LIVE
    val status = if (bug.phase == ScoreboardModel.Phase.UPCOMING) bug.kickoff else bug.status
    Row(
        focus
            .fillMaxWidth()
            .height(ThemeSpec.Layout.scoreRow)
            // A table line, not a card: the floor under a foot rule, the accent along a live row's leading edge.
            .boardRow(focused, ScoreShape, live = live)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }.combinedClickableNoIndication(onClick = onOpen, onLongClick = onMenu),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            status,
            modifier = Modifier.width(STATE_WIDTH).padding(horizontal = ThemeSpec.Space.md),
            fontSize = ThemeSpec.Type.cell,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = if (live) FontWeight.Bold else FontWeight.Normal,
            color =
                when {
                    live -> ThemeSemantics.accent
                    bug.phase == ScoreboardModel.Phase.UPCOMING -> ThemeSemantics.textSecondary
                    else -> ThemeSemantics.textTertiary
                },
            style = TextStyle(fontFeatureSettings = TABULAR),
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Column(Modifier.weight(1f)) {
            ScoreSideLine(bug.away, bug, away = true, color = colors.first)
            ScoreSideLine(bug.home, bug, away = false, color = colors.second)
        }
        Box(Modifier.width(NETWORK_WIDTH).padding(end = ThemeSpec.Space.md), contentAlignment = Alignment.CenterEnd) {
            Text(
                networks.firstOrNull().orEmpty(),
                fontSize = ThemeSpec.Type.micro,
                fontFamily = ThemeSpec.Font.broadcast,
                color = ThemeSemantics.textTertiary,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // The chip names the provider's channel on a game the viewer can open now, so "watchable" is legible without
        // focusing the row. It holds its slot when a game has none, so the score column never moves.
        Box(Modifier.width(CHANNEL_WIDTH).padding(end = ThemeSpec.Space.md), contentAlignment = Alignment.CenterEnd) {
            if (channel != null) {
                Row(
                    Modifier
                        .height(ThemeSpec.Layout.boardReadout)
                        .clip(ScoreShape)
                        .background(ThemeSemantics.surfaceRaised)
                        .padding(horizontal = ThemeSpec.Space.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
                ) {
                    Text(
                        channel,
                        fontSize = ThemeSpec.Type.micro,
                        fontFamily = ThemeSpec.Font.broadcast,
                        fontWeight = FontWeight.SemiBold,
                        color = if (live) ThemeSemantics.accent else ThemeSemantics.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        // A hairline rules the score column off from the names, so the figures read as the table's own column.
        Box(
            Modifier
                .width(1.dp)
                .height(ThemeSpec.Layout.scoreRow / 2)
                .background(ThemeSemantics.hairline),
        )
        // The column takes its numerals' width, so a two-figure score cannot be cut at 140% text.
        Column(
            Modifier
                .widthIn(min = ThemeSpec.Layout.scoreColumn)
                .padding(start = ThemeSpec.Space.md, end = ThemeSpec.Space.lg),
        ) {
            ScoreFigure(bug.away.score, bug, away = true)
            ScoreFigure(bug.home.score, bug, away = false)
        }
    }
}

/**
 * One side of a game: its mark, its name, its record. The score sits in the column beside it, on the row's line,
 * and the team's own colour runs down the line's leading edge, the broadcast cue for which side this is.
 */
@Composable
private fun ScoreSideLine(
    side: ScoreboardModel.Side,
    bug: ScoreboardModel.Bug,
    away: Boolean,
    color: Color,
) {
    Row(
        Modifier.fillMaxWidth().height(ThemeSpec.Layout.scoreRow / 2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The mark on the side's own colour: a club is recognised by its badge before its name is read.
        Box(
            Modifier.size(ThemeSpec.Layout.scorePlate).clip(RoundedCornerShape(ThemeSpec.Card.cornerXs)).background(color).padding(ThemeSpec.Space.sm),
            contentAlignment = Alignment.Center,
        ) {
            Mark(side.abbr, side.logo, ThemeSpec.Layout.scorePlateCrest)
        }
        Spacer(Modifier.width(ThemeSpec.Space.md))
        Text(
            side.name,
            modifier = Modifier.weight(1f),
            fontSize = ThemeSpec.Type.cardTitle,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.SemiBold,
            color = sideInk(bug, away),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        side.record?.let {
            Spacer(Modifier.width(ThemeSpec.Space.md))
            Text(
                it,
                fontSize = ThemeSpec.Type.micro,
                fontFamily = ThemeSpec.Font.broadcast,
                color = ThemeSemantics.textTertiary,
                style = TextStyle(fontFeatureSettings = TABULAR),
                maxLines = 1,
            )
        }
    }
}

/**
 * A score at the scoreboard numeral the theme keeps for it: tabular and right-aligned, one width for every figure, so
 * the column never reflows as games tick and the eye can run straight down it.
 */
@Composable
private fun ScoreFigure(
    score: String?,
    bug: ScoreboardModel.Bug,
    away: Boolean,
) {
    Box(Modifier.fillMaxWidth().height(ThemeSpec.Layout.scoreRow / 2), contentAlignment = Alignment.CenterEnd) {
        Text(
            // A four-character score (a cricket innings, a long shootout) steps down a rung rather than clip: the
            // column keeps its width, so the board still reads straight down.
            score.orEmpty(),
            fontSize = if ((score?.length ?: 0) > 3) ThemeSpec.Type.title else ThemeSpec.Type.score,
            fontFamily = ThemeSpec.Font.display,
            fontWeight = FontWeight.Bold,
            color = sideInk(bug, away),
            style = TextStyle(fontFeatureSettings = TABULAR),
            textAlign = TextAlign.End,
            maxLines = 1,
        )
    }
}

/** A settled result shows the winner in the win colour beside the dimmed loser; otherwise both take the plain ink. */
@Composable
private fun sideInk(
    bug: ScoreboardModel.Bug,
    away: Boolean,
): Color {
    val open = ThemeSemantics.textEmphatic
    val a = bug.away.score?.toIntOrNull()
    val h = bug.home.score?.toIntOrNull()
    if (bug.phase != ScoreboardModel.Phase.FINAL || a == null || h == null || a == h) return open
    return if ((a > h) == away) ThemeSemantics.win else ThemeSemantics.textTertiary
}

/** A racing, golf or tennis event: it has no two sides, so the row carries the event and its state instead. */
@Composable
private fun ScoreEventRow(
    race: RacingClient.Race,
    nowMs: Long,
    focus: Modifier,
    onFocused: () -> Unit,
    onOpen: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val live = race.state == "in"
    Row(
        focus
            .fillMaxWidth()
            .height(ThemeSpec.Layout.scoreRow)
            .boardRow(focused, ScoreShape, live = live)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }.combinedClickableNoIndication(onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(start = ThemeSpec.Space.lg, end = ThemeSpec.Space.md)) {
            Text(
                race.name,
                fontSize = ThemeSpec.Type.meta,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = FontWeight.SemiBold,
                color = ThemeSemantics.textEmphatic,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(race.series.ifBlank { null }, race.circuit).joinToString(" \u00b7 "),
                fontSize = ThemeSpec.Type.micro,
                fontFamily = ThemeSpec.Font.broadcast,
                color = ThemeSemantics.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.width(STATE_WIDTH + NETWORK_WIDTH + ThemeSpec.Layout.scoreColumn).padding(end = ThemeSpec.Space.lg), contentAlignment = Alignment.CenterEnd) {
            Text(
                eventStatus(race, nowMs, SportsTimeZone.live),
                fontSize = ThemeSpec.Type.micro,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = if (live) FontWeight.Bold else FontWeight.Normal,
                color = if (live) ThemeSemantics.accent else ThemeSemantics.textSecondary,
                style = TextStyle(fontFeatureSettings = TABULAR),
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The score, away first, or the local start time before the game. A game that is not being played says why instead
 * of showing a score. A spoiler-shielded score is already dots.
 */
private fun scoreText(
    bug: ScoreboardModel.Bug,
    dash: String,
): AnnotatedString =
    AnnotatedString(
        when (bug.phase) {
            ScoreboardModel.Phase.UPCOMING -> bug.kickoff
            ScoreboardModel.Phase.POSTPONED, ScoreboardModel.Phase.SUSPENDED -> bug.status
            else -> listOfNotNull(bug.away.score, bug.home.score).joinToString(dash)
        },
    )

/**
 * "2nd & 7 at KC 35 \u00b7 Red zone": the ball line a viewer reads first, from the feed's own down and spot.
 * Yards to the end zone stand in for the spot when the feed names the distance but not the yard line.
 */
@Composable
internal fun ballLine(situation: EspnScoreboardClient.Situation?): String? {
    if (situation == null) return null
    val down = situation.downDistance
    val spot = situation.spot
    val ball =
        when {
            down != null && spot != null -> stringResource(R.string.player_ball_at, down, spot)
            else -> down
        }
    // The yard line and the distance to the end zone are alternatives, not a pair: "at CIN 34" already says it.
    val distance = if (spot == null) situation.yardsToEndZone?.let { stringResource(R.string.sports_yards_to_end_zone, it) } else null
    return listOfNotNull(ball, distance, stringResource(R.string.player_red_zone_tag).takeIf { situation.redZone })
        .joinToString(" \u00b7 ")
        .ifBlank { null }
}

/** A card's focus treatment: lift, shadow and the focus ring over the media ground, washed with [fill] when given. */
@Composable
internal fun BoardCard(
    modifier: Modifier,
    onClick: () -> Unit,
    fill: Brush? = null,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftPoster, pressed))
            .focusElevation(focused, CardShape)
            .clip(CardShape)
            .background(ThemeSemantics.mediaInk.copy(alpha = 0.90f))
            .then(fill?.let { Modifier.background(it) } ?: Modifier)
            .then(
                if (focused) {
                    Modifier.border(ThemeSpec.Focus.ringWidth, ThemeSemantics.focusRing, CardShape)
                } else {
                    Modifier.border(ThemeSpec.Focus.idleWidth, ThemeSemantics.hairline, CardShape)
                },
            ).combinedClickableNoIndication(interactionSource = interaction, onClick = onClick)
            .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.md),
    ) {
        EdgeLight(focused)
        content()
    }
}

internal fun teamWash(colors: Pair<Color, Color>): Brush =
    Brush.linearGradient(
        0f to colors.first.copy(alpha = 0.6f),
        0.55f to Color.Transparent,
        1f to colors.second.copy(alpha = 0.4f),
    )

@Composable
internal fun CardSide(
    side: ScoreboardModel.Side,
    bug: ScoreboardModel.Bug,
    away: Boolean,
    record: Boolean = true,
    color: Color? = null,
) {
    // A line that grows with the text setting, so neither the name nor the record can be cut off at 140%.
    Row(
        Modifier.fillMaxWidth().heightIn(min = 26.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (color != null) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(ThemeSpec.Card.cornerXs)).background(color).padding(ThemeSpec.Space.xs),
                contentAlignment = Alignment.Center,
            ) {
                Mark(side.abbr, side.logo, 28.dp)
            }
        } else {
            Mark(side.abbr, side.logo, 22.dp)
        }
        Spacer(Modifier.width(ThemeSpec.Space.md))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                side.name,
                fontSize = ThemeSpec.Type.label,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = FontWeight.SemiBold,
                color = ThemeSemantics.onMedia,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (record) side.record?.let { Muted(it, ThemeSpec.Type.micro, Modifier.padding(start = ThemeSpec.Space.xs)) }
        }
        side.score?.let { Total(it, scoreColor(bug, away, ThemeSemantics.onMedia), ThemeSpec.Type.cell) }
    }
}

@Composable
internal fun Muted(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        fontSize = size,
        fontFamily = ThemeSpec.Font.broadcast,
        color = ThemeSemantics.onMediaMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun Total(
    score: String,
    color: Color,
    size: TextUnit,
) {
    Text(
        score,
        fontSize = size,
        fontFamily = ThemeSpec.Font.display,
        fontWeight = FontWeight.Bold,
        color = color,
        style = TextStyle(fontFeatureSettings = TABULAR),
        maxLines = 1,
        modifier = Modifier.padding(start = ThemeSpec.Space.sm),
    )
}

/** A settled result shows the winner in the win colour beside the dimmed loser; otherwise both take [open]. */
@Composable
private fun scoreColor(
    bug: ScoreboardModel.Bug,
    away: Boolean,
    open: Color,
): Color {
    val a = bug.away.score?.toIntOrNull()
    val h = bug.home.score?.toIntOrNull()
    if (bug.phase != ScoreboardModel.Phase.FINAL || a == null || h == null || a == h) return open
    return if ((a > h) == away) ThemeSemantics.win else ThemeSemantics.onMediaMuted
}

/** The team's mark, or its short name when the feed has no logo. */
@Composable
internal fun Mark(
    abbr: String,
    logo: String?,
    size: Dp,
) {
    if (logo != null) {
        TeamLogo(logo, Modifier.size(size))
    } else {
        // The short name keeps the smallest readable size and widens its slot rather than shrink below it.
        Box(Modifier.height(size).widthIn(min = size), contentAlignment = Alignment.Center) {
            Text(abbr.take(3), fontSize = ThemeSpec.Type.micro, fontWeight = FontWeight.Black, color = ThemeSemantics.onMedia, maxLines = 1)
        }
    }
}

@Composable
private fun eventStatus(
    r: RacingClient.Race,
    nowMs: Long,
    zone: ZoneId,
): String =
    when (r.state) {
        "in" -> {
            r.detail.ifBlank { null } ?: stringResource(R.string.common_live)
        }

        "post" -> {
            r.detail.ifBlank { null } ?: stringResource(R.string.sports_final)
        }

        else -> {
            if (r.startMs > 0) {
                stringResource(
                    R.string.sports_starts_in,
                    ScoreboardModel.countdown(r.startMs - nowMs),
                    EspnDateMapper.clock(r.startMs, zone),
                )
            } else {
                stringResource(R.string.sports_upcoming)
            }
        }
    }

/**
 * The ground's side of a game: its local clock (kick-off for an upcoming game, the time there now for a live one),
 * shown only when it differs from the viewer's, then the weather at the ground. Blank until the lookups answer,
 * and for finished games.
 */
@Composable
private fun groundLine(
    g: EspnScoreboardClient.Score,
    nowMs: Long,
): String {
    if (g.state == "post") return ""
    val zone by produceState<ZoneId?>(null, g.location) { value = MatchConditionsSource.groundZone(g) }
    val weather by produceState<MatchConditions?>(null, g.name, g.startMs, g.location, g.state) {
        value = MatchConditionsSource.load(g)
    }
    val there = stringResource(R.string.sports_there, "%s")
    val local = stringResource(R.string.sports_local, "%s")
    val clock =
        if (g.state == "in") {
            ScoreboardModel.venueTime(nowMs, zone, SportsTimeZone.live)?.let { there.format(it) }
        } else {
            ScoreboardModel.venueTime(g.startMs, zone, SportsTimeZone.live)?.let { local.format(it) }
        }
    val degrees = stringResource(R.string.sports_temp)
    val speed = stringResource(R.string.sports_wind)
    return listOfNotNull(
        clock,
        weather?.let { w -> MatchConditionsSource.summary(w, { degrees.format(it) }, { speed.format(it) }) },
    ).joinToString(" · ")
}
