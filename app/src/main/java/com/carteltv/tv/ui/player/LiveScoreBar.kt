package com.carteltv.tv.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.LiveGames
import com.carteltv.tv.data.espn.ScoreboardModel
import com.carteltv.tv.data.espn.SportsTimeZone
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.ui.sports.Mark
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

private val TeamMark = 28.dp
private val BallMark = 14.dp
private val BugShape =
    androidx.compose.foundation.shape
        .RoundedCornerShape(ThemeSpec.Card.cornerSm)

/**
 * The score of the game on the channel playing, over the picture's top-left corner: both sides away first, the clock
 * and, in American football, the down, the ball and the red zone called out. The spoiler shield hides the scores here
 * too. It stays up for the whole game, so it wears the player's solid sheet: white type on a bare bright frame loses
 * the clock and the figures.
 */
@Composable
internal fun LiveScoreBar(
    game: LiveGames.Game,
    nowMs: Long,
    modifier: Modifier = Modifier,
) {
    val g = game.score
    val bug = ScoreboardModel.build(g, nowMs, SportsTimeZone.live, AppPreferences.player.spoilerShield)
    val sport = LeagueCatalog.sportOf(g.leaguePath ?: LeagueCatalog.pathFor(game.league))
    val possessionIcon = possessionIconFor(sport)
    val situation = g.situation
    Column(
        modifier
            .clip(BugShape)
            .background(PlayerChrome.sheet.copy(alpha = 0.80f))
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.sm),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScoreSide(
                bug.away,
                hasBall = situation?.possession.let { it == g.idB || it == g.abbrB },
                possessionIcon = possessionIcon,
            )
            Spacer(Modifier.width(ThemeSpec.Space.xl))
            ScoreSide(
                bug.home,
                hasBall = situation?.possession.let { it == g.idA || it == g.abbrA },
                possessionIcon = possessionIcon,
            )
            Spacer(Modifier.width(ThemeSpec.Space.xl))
            Text(
                bug.status,
                fontSize = ThemeSpec.Type.meta,
                fontWeight = FontWeight.SemiBold,
                color = PlayerChrome.inkMuted,
                style = PlayerTabular.copy(shadow = PlayerChrome.textLift),
                maxLines = 1,
            )
        }
        when (sport) {
            LeagueCatalog.Sport.AMERICAN_FOOTBALL -> situation?.let { BallLine(it) }
            LeagueCatalog.Sport.BASEBALL -> situation?.let { BaseballLine(it) }
            LeagueCatalog.Sport.HOCKEY -> situation?.takeIf { it.isPowerPlay }?.let { PowerPlayLine() }
            else -> Unit
        }
    }
}

@Composable
private fun ScoreSide(
    side: ScoreboardModel.Side,
    hasBall: Boolean,
    possessionIcon: Int?,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Mark(side.abbr, side.logo, TeamMark)
        Spacer(Modifier.width(ThemeSpec.Space.md))
        Text(
            side.abbr,
            fontSize = ThemeSpec.Type.body,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            color = PlayerChrome.ink,
            style = TextStyle(shadow = PlayerChrome.textLift),
            maxLines = 1,
        )
        side.score?.let {
            Spacer(Modifier.width(ThemeSpec.Space.md))
            Text(
                it,
                fontSize = ThemeSpec.Type.title,
                fontWeight = FontWeight.Bold,
                color = PlayerChrome.ink,
                style = PlayerTabular.copy(shadow = PlayerChrome.textLift),
                maxLines = 1,
            )
        }
        if (possessionIcon != null) {
            // The ball keeps its place when the other side has it, so the scores never shift as possession changes.
            Spacer(Modifier.width(ThemeSpec.Space.sm))
            Box(Modifier.size(BallMark).alpha(if (hasBall) 1f else 0f)) {
                PhosphorIcon(possessionIcon, PlayerChrome.ink, BallMark)
            }
        }
    }
}

/** "2nd & 7 at KC 35", with the red zone called out in words as well as colour. */
@Composable
private fun BallLine(situation: EspnScoreboardClient.Situation) {
    val down = situation.downDistance ?: return
    // The yard line reads best; the distance to the end zone stands in when the feed gives only that.
    val spot = situation.spot
    val yards = situation.yardsToEndZone
    val ball =
        when {
            spot != null -> stringResource(R.string.player_ball_at, down, spot)
            yards != null -> listOf(down, stringResource(R.string.sports_yards_to_end_zone, yards)).joinToString(" \u00b7 ")
            else -> down
        }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            ball,
            fontSize = ThemeSpec.Type.label,
            fontFamily = ThemeSpec.Font.broadcast,
            color = PlayerChrome.inkMuted,
            style = TextStyle(shadow = PlayerChrome.textLift),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (situation.redZone) {
            Spacer(Modifier.width(ThemeSpec.Space.md))
            RedZoneTag()
        }
    }
}

private fun possessionIconFor(sport: LeagueCatalog.Sport): Int? =
    when (sport) {
        LeagueCatalog.Sport.AMERICAN_FOOTBALL -> R.drawable.ph_football
        LeagueCatalog.Sport.BASKETBALL -> R.drawable.ph_basketball
        else -> null
    }

/** Baseball count, outs and runners in scoring position. */
@Composable
private fun BaseballLine(situation: EspnScoreboardClient.Situation) {
    val balls = situation.balls
    val strikes = situation.strikes
    val outs = situation.outs
    val count =
        if (balls != null && strikes != null && outs != null) {
            if (outs == 1) {
                stringResource(R.string.player_baseball_count, balls, strikes, outs)
            } else {
                stringResource(R.string.player_baseball_count_outs, balls, strikes, outs)
            }
        } else {
            null
        }
    val tag =
        when {
            situation.onFirst && situation.onSecond && situation.onThird -> stringResource(R.string.player_bases_loaded_tag)
            situation.onSecond || situation.onThird -> stringResource(R.string.player_risp_tag)
            else -> null
        }
    if (count == null && tag == null) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (count != null) {
            Text(
                count,
                fontSize = ThemeSpec.Type.label,
                fontFamily = ThemeSpec.Font.broadcast,
                color = PlayerChrome.inkMuted,
                style = TextStyle(shadow = PlayerChrome.textLift),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        if (tag != null) {
            if (count != null) Spacer(Modifier.width(ThemeSpec.Space.md))
            SituationTag(tag)
        }
    }
}

@Composable
private fun PowerPlayLine() {
    SituationTag(stringResource(R.string.player_power_play_tag))
}

@Composable
private fun SituationTag(text: String) {
    Text(
        text,
        fontSize = ThemeSpec.Type.micro,
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = FontWeight.Bold,
        color = ThemeSemantics.danger,
        maxLines = 1,
        modifier =
            Modifier
                .clip(ThemeSpec.Card.tagShape)
                .background(ThemeSemantics.danger.copy(alpha = 0.18f))
                .padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.xs),
    )
}

@Composable
internal fun RedZoneTag() {
    SituationTag(stringResource(R.string.player_red_zone_tag))
}
