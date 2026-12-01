package com.carteltv.tv.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.data.espn.CricketScore
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.ui.components.DeckEyebrow
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.components.TeamLogo
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.inkOn

// How a game looks on a deck (the hero matchup and the card face), and the team colours Sports shares.

private val CrestShape = RoundedCornerShape(ThemeSpec.Card.cornerSm)

/**
 * The hero's headline for a game: away crest, [score] (or the start time), home crest. [eyebrow] is a real
 * state only (live, final); the league, network and kickoff time belong in [facts], on the meta line.
 */
@Composable
internal fun Matchup(
    eyebrow: String,
    score: AnnotatedString,
    game: EspnScoreboardClient.Score,
    crest: Dp = 56.dp,
    facts: String? = null,
) {
    val (away, home) = teamColors(game)
    val size =
        ThemeSpec.Type.between(
            when {
                score.length > 18 -> 18f
                score.length > 6 -> 32f
                else -> 44f
            },
        )
    Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
        if (eyebrow.isNotBlank()) DeckEyebrow(eyebrow)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
            Side(game.abbrB, game.nameB, game.logoB, away, crest)
            Text(
                score,
                // The crests keep their room; a cricket score with its overs takes a second line.
                modifier = Modifier.weight(1f, fill = false),
                textAlign = TextAlign.Center,
                // Basketball and cricket totals are twice as long as a football score.
                fontSize = size,
                lineHeight = ThemeSpec.Type.leading(size, 1.18f),
                fontFamily = ThemeSpec.Font.display,
                fontWeight = FontWeight.Bold,
                color = ThemeSemantics.onMedia,
                style = TextStyle(fontFeatureSettings = TABULAR),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Side(game.abbrA, game.nameA, game.logoA, home, crest)
        }
        facts?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                fontSize = ThemeSpec.Type.meta,
                fontFamily = ThemeSpec.Font.broadcast,
                color = ThemeSemantics.onMediaMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * A game's card: the two team colours split corner to corner, crests at the sides and [centre] between. The centre crosses
 * the split, so when the two colours want different inks it stands on the media ink instead of failing on one half.
 */
@Composable
internal fun GameFace(
    abbrB: String?,
    logoB: String?,
    abbrA: String?,
    logoA: String?,
    colors: Pair<Color, Color>,
    centre: AnnotatedString,
) {
    val (away, home) = colors
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(0.495f to away, 0.505f to home)))
    Row(
        Modifier.fillMaxSize().padding(horizontal = ThemeSpec.Space.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Crest(abbrB, logoB, away, 44.dp, ThemeSpec.Type.label)
        Fact(
            centre,
            if (centre.length > 7) ThemeSpec.Type.label else ThemeSpec.Type.cardTitle,
            // The centre crosses both team colours, so it always stands on the same dark plate: contrast holds on
            // any pairing, and every card in the shelf reads the same way.
            modifier =
                Modifier
                    .weight(1f, fill = false)
                    .clip(CrestShape)
                    .background(ThemeSemantics.mediaInk)
                    .padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.xs),
        )
        Crest(abbrA, logoA, home, 44.dp, ThemeSpec.Type.label)
    }
}

/** A card has room for each side's current innings only: a Test score "246 & 115/1" shows as "115/1". */
internal fun currentInnings(score: String): String =
    CricketScore.display(score.substringAfterLast(" & ")) ?: score

/** Away and home plate colours, with the theme's corner colours for a team that has none. */
@Composable
internal fun teamColors(
    colorB: String?,
    altColorB: String?,
    colorA: String?,
    altColorA: String?,
): Pair<Color, Color> =
    plateColors(colorB, altColorB, ThemeSemantics.cornerRed).outer to plateColors(colorA, altColorA, ThemeSemantics.cornerBlue).outer

@Composable
internal fun teamColors(game: EspnScoreboardClient.Score): Pair<Color, Color> =
    teamColors(game.colorB, game.altColorB, game.colorA, game.altColorA)

@Composable
private fun Side(
    abbr: String?,
    name: String?,
    logo: String?,
    color: Color,
    crest: Dp,
) {
    Column(
        Modifier.width(112.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
    ) {
        Crest(abbr, logo, color, crest, ThemeSpec.Type.cardTitle)
        Text(
            name ?: abbr.orEmpty(),
            fontSize = ThemeSpec.Type.label,
            lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.label, 1.21f),
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.onMedia,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Crest(
    abbr: String?,
    logo: String?,
    color: Color,
    size: Dp,
    fontSize: TextUnit,
) {
    Box(
        Modifier.size(size).clip(CrestShape).background(color),
        contentAlignment = Alignment.Center,
    ) {
        if (logo != null) {
            TeamLogo(logo, Modifier.fillMaxSize().padding(size / 8))
        } else {
            Text(
                crestText(abbr),
                fontSize = fontSize,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = FontWeight.Black,
                color = inkOn(color),
                maxLines = 1,
            )
        }
    }
}

/** An abbreviation fits a crest; a fighter's or player's short name ("A. Kabayel") becomes initials. */
private fun crestText(abbr: String?): String {
    val words = abbr.orEmpty().split(' ').filter { it.isNotBlank() }
    val text = if (words.size > 1) words.take(3).joinToString("") { it.take(1) } else words.firstOrNull().orEmpty()
    // The NRL sends "ST." and rugby sends "SOU": punctuation goes and three characters is the ceiling, or the
    // crest reflows per league.
    return text.filter { it.isLetterOrDigit() }.take(3)
}

/** One bold tabular line on a card face. */
@Composable
private fun Fact(
    text: AnnotatedString,
    size: TextUnit,
    color: Color = ThemeSemantics.onMedia,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier = modifier,
        textAlign = TextAlign.Center,
        fontSize = size,
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = FontWeight.Bold,
        color = color,
        style = TextStyle(fontFeatureSettings = TABULAR),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}
