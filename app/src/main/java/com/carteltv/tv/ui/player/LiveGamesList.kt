package com.carteltv.tv.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.espn.LiveGames
import com.carteltv.tv.data.espn.ScoreboardModel
import com.carteltv.tv.data.espn.SportsTimeZone
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.ui.sports.Mark
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

private val RowMark = 24.dp

/** The switches above the games: the list's first rows, so the panel can open on them while the games load. */
internal const val GAMES_LEAD_ROWS = 2

/**
 * The games under way that the viewer's channels carry, each on its best channel, under the two switches that act
 * on them. OK on a game tunes it, and channel up/down then walks the games.
 */
@Composable
internal fun LiveGamesList(
    sports: LiveSports,
    playingId: Long?,
    nowMs: Long,
    state: LazyListState,
    entry: FocusRequester,
    entryRow: Int,
    onFocusedStream: (Long) -> Unit,
    onWatch: (LiveGames.Game) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        state = state,
        modifier = modifier.fillMaxWidth().focusRestorer(entry),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
    ) {
        item(key = "auto") {
            PanelRow(
                selected = false,
                modifier = if (entryRow == 0) Modifier.focusRequester(entry) else Modifier,
                onClick = { sports.autoSwitch = !sports.autoSwitch },
            ) { ink, _ ->
                SwitchRowContent(stringResource(R.string.player_auto_switch), stringResource(R.string.player_auto_switch_detail), sports.autoSwitch, ink)
            }
        }
        item(key = "bar") {
            PanelRow(selected = false, onClick = sports::toggleScoreBar) { ink, _ ->
                SwitchRowContent(stringResource(R.string.player_score_bar), stringResource(R.string.player_score_bar_detail), sports.scoreBar, ink)
            }
        }
        if (sports.games.isEmpty()) {
            item(key = "state") {
                Text(
                    stringResource(if (sports.loaded) R.string.player_no_games_on else R.string.player_finding_games),
                    fontSize = ThemeSpec.Type.label,
                    color = PlayerChrome.inkDim,
                    modifier = Modifier.padding(ThemeSpec.Space.md),
                )
            }
        }
        itemsIndexed(sports.games, key = { _, g -> g.key }) { index, game ->
            val stream = game.channels.first().stream
            PanelRow(
                selected = stream.streamId == playingId,
                modifier = if (entryRow == GAMES_LEAD_ROWS + index) Modifier.focusRequester(entry) else Modifier,
                onFocused = { onFocusedStream(stream.streamId) },
                onClick = { onWatch(game) },
            ) { ink, focused ->
                GameRowContent(game, nowMs, playing = stream.streamId == playingId, focused = focused, ink = ink)
            }
        }
    }
}

@Composable
private fun SwitchRowContent(
    label: String,
    detail: String,
    on: Boolean,
    ink: Color,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = ThemeSpec.Type.meta, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1)
            Text(
                detail,
                fontSize = ThemeSpec.Type.label,
                color = ink.copy(alpha = 0.66f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(ThemeSpec.Space.lg))
        Text(
            stringResource(if (on) R.string.player_switch_on else R.string.player_switch_off),
            fontSize = ThemeSpec.Type.meta,
            fontWeight = FontWeight.Bold,
            color = if (on) ink else ink.copy(alpha = 0.66f),
            maxLines = 1,
        )
    }
}

@Composable
private fun GameRowContent(
    game: LiveGames.Game,
    nowMs: Long,
    playing: Boolean,
    focused: Boolean,
    ink: Color,
) {
    val muted = ink.copy(alpha = 0.66f)
    val bug = ScoreboardModel.build(game.score, nowMs, SportsTimeZone.live, AppPreferences.player.spoilerShield)
    val situation = game.score.situation
    Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TeamScore(bug.away, ink)
            Spacer(Modifier.width(ThemeSpec.Space.lg))
            TeamScore(bug.home, ink)
            Spacer(Modifier.weight(1f))
            if (playing) {
                LiveDot(color = if (focused) ink else ThemeSemantics.live)
                Spacer(Modifier.width(ThemeSpec.Space.md))
            }
            Text(bug.status, fontSize = ThemeSpec.Type.label, fontWeight = FontWeight.SemiBold, color = muted, style = PlayerTabular, maxLines = 1)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val channel = GuideModel.displayName(game.channels.first().stream.name)
            val ball = situation?.downDistance?.let { down -> situation.spot?.let { stringResource(R.string.player_ball_at, down, it) } ?: down }
            Text(
                ball?.let { stringResource(R.string.player_game_line, channel, it) } ?: channel,
                modifier = Modifier.weight(1f, fill = false),
                fontSize = ThemeSpec.Type.label,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (situation?.redZone == true) {
                Spacer(Modifier.width(ThemeSpec.Space.md))
                RedZoneTag()
            }
        }
    }
}

@Composable
private fun TeamScore(
    side: ScoreboardModel.Side,
    ink: Color,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Mark(side.abbr, side.logo, RowMark)
        Spacer(Modifier.width(ThemeSpec.Space.cozy))
        Text(side.abbr, fontSize = ThemeSpec.Type.meta, fontFamily = ThemeSpec.Font.broadcast, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1)
        side.score?.let {
            Spacer(Modifier.width(ThemeSpec.Space.cozy))
            Text(it, fontSize = ThemeSpec.Type.meta, fontWeight = FontWeight.Bold, color = ink, style = PlayerTabular, maxLines = 1)
        }
    }
}
