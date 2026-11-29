package com.carteltv.tv.ui.sports

import androidx.compose.ui.platform.LocalLocale
import com.carteltv.tv.R
import androidx.compose.ui.res.stringResource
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Text
import com.carteltv.tv.data.espn.EspnDateMapper
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.MatchConditions
import com.carteltv.tv.data.espn.MatchConditionsSource
import com.carteltv.tv.data.espn.RacingClient
import com.carteltv.tv.data.espn.ScoreboardModel
import com.carteltv.tv.data.espn.SportsTimeZone
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.components.TeamLogo
import com.carteltv.tv.ui.components.combinedClickableNoIndication
import com.carteltv.tv.ui.components.rememberClock
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.nav.MenuKeyHub
import com.carteltv.tv.ui.nav.ShellStart
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.cardDepth
import com.carteltv.tv.ui.theme.cornerOf
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusScaleState
import com.carteltv.tv.ui.theme.focusSheen
import com.carteltv.tv.ui.theme.glassLight
import com.carteltv.tv.ui.theme.glassPanel
import com.carteltv.tv.ui.theme.glassRimBrush
import com.carteltv.tv.ui.theme.halo
import java.util.Locale

// The board's pieces: the preview window, the picked game's match panel and the rows of score cards.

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
    val title: String,
    val picks: List<BoardPick>,
)

internal fun gameKey(game: Game): String = "${game.first}:${game.second.name}"

private val PreviewWidth = 270.dp
internal val TopPaneHeight = 152.dp
private val CardWidth = 210.dp
private val CardHeight = 118.dp
private val CardShape = RoundedCornerShape(12.dp)
private val PaneShape = RoundedCornerShape(16.dp)

/** The team colours washed in from the sides behind the whole board. */
@Composable
internal fun BoardBackdrop(pick: BoardPick?) {
    val colors = (pick as? BoardPick.Match)?.let { teamColors(it.game.second) } ?: return
    Box(
        Modifier.fillMaxSize().background(
            Brush.horizontalGradient(
                0f to colors.first.copy(alpha = 0.6f),
                0.55f to Color.Transparent,
                1f to colors.second.copy(alpha = 0.6f),
            ),
        ),
    )
}

@Composable
internal fun PreviewWindow(
    player: ExoPlayer?,
    feed: LiveFeed?,
    signedIn: Boolean,
) {
    Box(
        Modifier
            .width(PreviewWidth)
            .height(TopPaneHeight)
            .clip(PaneShape)
            .background(Color.Black.copy(alpha = 0.8f))
            .border(1.dp, Color.White.copy(alpha = 0.35f), PaneShape),
        contentAlignment = Alignment.Center,
    ) {
        if (player != null) FeedPicture(player, Modifier.fillMaxSize())
        val channel =
            feed
                ?.current
                ?.stream
                ?.name
                ?.let { GuideModel.displayName(it) }
        val line =
            when {
                feed != null && feed.exhausted -> stringResource(R.string.sports_no_channel_play)
                channel != null -> stringResource(R.string.sports_channel_fullscreen, channel)
                else -> null
            }
        if (line == null) {
            Muted(
                if (signedIn) stringResource(R.string.sports_preview_hint) else stringResource(R.string.sports_sign_in_preview),
                ThemeSpec.Type.meta,
                Modifier.padding(ThemeSpec.Space.md),
            )
        } else {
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
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                        .padding(horizontal = ThemeSpec.Space.sm, vertical = ThemeSpec.Space.xs),
            )
        }
    }
}

/** Both sides with records and totals, then the status line and what the feeds know about the ground and the broadcast. */
@Composable
internal fun MatchPanel(
    pick: BoardPick?,
    shielded: Boolean,
    followed: Boolean,
    rights: List<String>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.height(TopPaneHeight).glassPanel(PaneShape).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        when (pick) {
            is BoardPick.Match -> GameLines(pick.game, shielded, followed, rights)
            is BoardPick.Event -> EventLines(pick.race)
            null -> Unit
        }
    }
}

@Composable
private fun GameLines(
    game: Game,
    shielded: Boolean,
    followed: Boolean,
    rights: List<String>,
) {
    val (league, g) = game
    val zone = SportsTimeZone.live
    // The countdown runs to the second while the game is in the panel.
    val now = rememberClock(1_000L).time
    val bug = ScoreboardModel.build(g, now, zone, shielded)
    PanelSide(bug.away, bug, away = true)
    PanelSide(bug.home, bug, away = false)
    val whereToWatch =
        bug.networks
            .ifEmpty { rights }
            .take(2)
            .joinToString(" · ")
    Text(
        listOfNotNull(
            LeagueCatalog.displayName(league) + if (followed) " ★" else "",
            if (bug.phase == ScoreboardModel.Phase.UPCOMING && bug.kickoff.isNotBlank()) stringResource(R.string.sports_starts_at, bug.kickoff) else bug.status,
            whereToWatch.ifBlank { null },
            bug.place,
        ).joinToString(" · "),
        fontSize = ThemeSpec.Type.meta,
        fontFamily = ThemeSpec.Font.broadcast,
        color = ThemeSemantics.accentBright,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = ThemeSpec.Space.sm),
    )
    val countdown = bug.status.takeIf { bug.phase == ScoreboardModel.Phase.UPCOMING }
    val extras = listOfNotNull(countdown, groundLine(g, now).ifBlank { null }, bug.odds).joinToString(" · ")
    if (extras.isNotEmpty()) Muted(extras, ThemeSpec.Type.micro)
    if (shielded) Muted(stringResource(R.string.sports_spoiler_scores), ThemeSpec.Type.micro)
}

@Composable
private fun PanelSide(
    side: ScoreboardModel.Side,
    bug: ScoreboardModel.Bug,
    away: Boolean,
) {
    Row(Modifier.height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        Mark(side.abbr, side.logo, 28.dp)
        Spacer(Modifier.width(ThemeSpec.Space.cozy))
        Text(
            side.name,
            fontSize = ThemeSpec.Type.body,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.onMedia,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        side.record?.let { Muted(it, ThemeSpec.Type.micro, Modifier.padding(start = ThemeSpec.Space.sm)) }
        Spacer(Modifier.weight(1f))
        side.score?.let { Total(it, scoreColor(bug, away, ThemeSemantics.accentBright), ThemeSpec.Type.between(22f)) }
    }
}

@Composable
private fun EventLines(race: RacingClient.Race) {
    val now = rememberClock(1_000L).time
    Text(
        race.name,
        fontSize = ThemeSpec.Type.title,
        fontFamily = ThemeSpec.Font.display,
        fontWeight = FontWeight.Bold,
        color = ThemeSemantics.onMedia,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Text(
        eventStatus(race, now, SportsTimeZone.live),
        fontSize = ThemeSpec.Type.meta,
        fontFamily = ThemeSpec.Font.broadcast,
        color = ThemeSemantics.accentBright,
        maxLines = 1,
    )
    Muted(listOfNotNull(race.series.ifBlank { null }, race.circuit).joinToString(" · "), ThemeSpec.Type.micro)
}

/** The rows of cards. [onFocused] keeps the match panel on the card in hand. */
@Composable
internal fun BoardRows(
    rows: List<BoardRow>,
    shielded: Boolean,
    followed: (Game) -> Boolean,
    onChannels: (Game) -> Boolean,
    onFocused: (BoardPick) -> Unit,
    onOpen: (Game) -> Unit,
    onMenu: (Game) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
        items(rows, key = { it.title }) { row ->
            Column {
                Row(Modifier.padding(start = ShellStart, top = ThemeSpec.Space.sm), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        row.title,
                        fontSize = ThemeSpec.Type.body,
                        fontFamily = ThemeSpec.Font.display,
                        fontWeight = FontWeight.Bold,
                        color = ThemeSemantics.textEmphatic,
                    )
                    Muted(row.picks.size.toString(), ThemeSpec.Type.meta, Modifier.padding(start = ThemeSpec.Space.sm))
                }
                LazyRow(
                    Modifier.restoreRowFocus(),
                    contentPadding = PaddingValues(horizontal = ShellStart, vertical = ThemeSpec.Space.sm),
                    horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
                ) {
                    items(row.picks, key = { it.key }) { pick ->
                        when (pick) {
                            is BoardPick.Match -> {
                                ScoreCard(
                                    pick.game,
                                    shielded,
                                    followed(pick.game),
                                    onChannels(pick.game),
                                    onFocused = { onFocused(pick) },
                                    onClick = { onOpen(pick.game) },
                                    onMenu = { onMenu(pick.game) },
                                )
                            }

                            is BoardPick.Event -> {
                                EventCard(pick.race, onFocused = { onFocused(pick) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A card's focus treatment and glass: lift, halo and a white rim over the wash in [fill]. */
@Composable
internal fun BoardCard(
    fill: Brush,
    modifier: Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onMenu: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val glow = ThemeSemantics.accent
    // The remote's menu key opens the same options as a long press.
    DisposableEffect(focused, onMenu) {
        if (focused && onMenu != null) {
            MenuKeyHub.set(
                {
                    onMenu()
                    true
                },
                enabled = true,
            )
        }
        onDispose { if (focused && onMenu != null) MenuKeyHub.set(null, enabled = true) }
    }
    Box(
        modifier
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftPoster, pressed))
            .onFocusChanged { if (it.isFocused) onFocused() }
            .cardDepth(CardShape)
            .drawBehind { if (focused) halo(glow, cornerOf(CardShape)) }
            .clip(CardShape)
            .background(ThemeSemantics.mediaInk.copy(alpha = 0.90f))
            .background(fill)
            .then(
                if (focused) {
                    Modifier.border(ThemeSpec.Focus.ringWidth, ThemeSemantics.focusRing, CardShape)
                } else {
                    Modifier.border(ThemeSpec.Glass.rimWidth, glassRimBrush(), CardShape)
                },
            ).focusSheen(focused)
            .glassLight()
            .combinedClickableNoIndication(interactionSource = interaction, onLongClick = onMenu, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) { content() }
}

internal fun teamWash(colors: Pair<Color, Color>): Brush =
    Brush.linearGradient(
        0f to colors.first.copy(alpha = 0.6f),
        0.55f to Color.Transparent,
        1f to colors.second.copy(alpha = 0.4f),
    )

@Composable
private fun ScoreCard(
    game: Game,
    shielded: Boolean,
    followed: Boolean,
    onChannels: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onMenu: () -> Unit,
) {
    val (league, g) = game
    val zone = SportsTimeZone.live
    val now = rememberClock(60_000L).time
    val bug = ScoreboardModel.build(g, now, zone, shielded)
    BoardCard(teamWash(teamColors(g)), Modifier.size(CardWidth, CardHeight), onFocused, onClick, onMenu) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CardHeading(LeagueCatalog.displayName(league) + if (followed) " ★" else "", Modifier.weight(1f))
                when (bug.phase) {
                    ScoreboardModel.Phase.LIVE -> LiveTag()
                    ScoreboardModel.Phase.UPCOMING -> CardHeading(bug.kickoff)
                    ScoreboardModel.Phase.FINAL -> CardHeading(bug.status)
                }
            }
            Spacer(Modifier.height(ThemeSpec.Space.xs))
            CardSide(bug.away, bug, away = true)
            CardSide(bug.home, bug, away = false)
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Muted(
                    listOfNotNull(bug.status.takeIf { bug.phase == ScoreboardModel.Phase.LIVE }, bug.networks.firstOrNull())
                        .joinToString(" · "),
                    ThemeSpec.Type.between(10f),
                    Modifier.weight(1f),
                )
                if (onChannels) {
                    Text(
                        stringResource(R.string.sports_on_your_channels),
                        fontSize = ThemeSpec.Type.between(10f),
                        fontWeight = FontWeight.SemiBold,
                        color = ThemeSemantics.accentBright,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun CardSide(
    side: ScoreboardModel.Side,
    bug: ScoreboardModel.Bug,
    away: Boolean,
    record: Boolean = true,
) {
    Row(Modifier.fillMaxWidth().height(26.dp), verticalAlignment = Alignment.CenterVertically) {
        Mark(side.abbr, side.logo, 22.dp)
        Spacer(Modifier.width(ThemeSpec.Space.sm))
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
            if (record) side.record?.let { Muted(it, ThemeSpec.Type.between(10f), Modifier.padding(start = ThemeSpec.Space.xs)) }
        }
        side.score?.let { Total(it, scoreColor(bug, away, ThemeSemantics.onMedia), ThemeSpec.Type.between(17f)) }
    }
}

@Composable
private fun EventCard(
    race: RacingClient.Race,
    onFocused: () -> Unit,
) {
    val now = rememberClock(60_000L).time
    val fill = Brush.linearGradient(listOf(ThemeSemantics.accent.copy(alpha = 0.35f), Color.Transparent))
    BoardCard(fill, Modifier.size(CardWidth, CardHeight), onFocused, onClick = {}) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CardHeading(race.series, Modifier.weight(1f))
                if (race.state == "in") LiveTag()
            }
            Text(
                race.name,
                fontSize = ThemeSpec.Type.meta,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = FontWeight.Bold,
                color = ThemeSemantics.onMedia,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            Muted(eventStatus(race, now, SportsTimeZone.live), ThemeSpec.Type.between(10f))
        }
    }
}

@Composable
private fun CardHeading(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text.uppercase(LocalLocale.current.platformLocale),
        fontSize = ThemeSpec.Type.between(10f),
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = FontWeight.Bold,
        letterSpacing = ThemeSpec.Type.trackCaps / 3f,
        color = ThemeSemantics.onMedia,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
internal fun LiveTag() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(ThemeSemantics.accentBright))
        Spacer(Modifier.width(ThemeSpec.Space.xs))
        CardHeading(stringResource(R.string.sports_live))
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
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (logo != null) {
            TeamLogo(logo, Modifier.fillMaxSize())
        } else {
            Text(abbr.take(3), fontSize = ThemeSpec.Type.between(9f), fontWeight = FontWeight.Black, color = ThemeSemantics.onMedia, maxLines = 1)
        }
    }
}

@Composable
private fun eventStatus(
    r: RacingClient.Race,
    nowMs: Long,
    zone: java.time.ZoneId,
): String =
    when (r.state) {
        "in" -> {
            r.detail.ifBlank { null } ?: stringResource(R.string.sports_live_badge)
        }

        "post" -> {
            r.detail.ifBlank { null } ?: stringResource(R.string.sports_final)
        }

        else -> {
            if (r.startMs > 0) {
                stringResource(R.string.sports_starts_in, ScoreboardModel.countdown(r.startMs - nowMs).uppercase(Locale.ROOT), EspnDateMapper.clock(r.startMs, zone))
                    EspnDateMapper.clock(r.startMs, zone)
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
    val zone by produceState<java.time.ZoneId?>(null, g.location) { value = MatchConditionsSource.groundZone(g) }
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
