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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.ui.components.DeckEyebrow
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.components.TeamLogo
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

// How a game looks on a deck (the hero matchup and the card face), and the team colours Sports shares.

private val CrestShape = RoundedCornerShape(10.dp)

/** The hero's headline for a game: away crest, [score] (or the start time), home crest. */
@Composable
internal fun Matchup(
    eyebrow: String,
    score: AnnotatedString,
    game: EspnScoreboardClient.Score,
    crest: Dp = 56.dp,
) {
    val (away, home) = teamColors(game)
    Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
        DeckEyebrow(eyebrow)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
            Side(game.abbrB, game.nameB, game.logoB, away, crest)
            Text(
                score,
                // Basketball and cricket totals are twice as long as a football score.
                fontSize = if (score.length > 6) ThemeSpec.Type.between(32f) else ThemeSpec.Type.between(44f),
                lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.between(44f), 1.18f),
                fontFamily = ThemeSpec.Font.display,
                fontWeight = FontWeight.Bold,
                color = ThemeSemantics.onMedia,
                style = TextStyle(fontFeatureSettings = TABULAR),
                maxLines = 1,
            )
            Side(game.abbrA, game.nameA, game.logoA, home, crest)
        }
    }
}

/** A game's card: the two team colours split corner to corner, crests at the sides and [centre] between. */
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
    val centreInk = onColor(lerp(away, home, 0.5f))
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(0.495f to away, 0.505f to home)))
    Row(
        Modifier.fillMaxSize().padding(horizontal = ThemeSpec.Space.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Crest(abbrB, logoB, away, 44.dp, ThemeSpec.Type.between(14f))
        Fact(centre, if (centre.length > 7) ThemeSpec.Type.between(13f) else ThemeSpec.Type.between(18f), color = centreInk)
        Crest(abbrA, logoA, home, 44.dp, ThemeSpec.Type.between(14f))
    }
}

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
        Crest(abbr, logo, color, crest, ThemeSpec.Type.between(18f))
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
        Modifier.size(size).clip(CrestShape).background(Brush.linearGradient(listOf(color, lerp(color, Color.Black, 0.45f)))),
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
                color = onColor(color),
                maxLines = 1,
            )
        }
    }
}

/** Black or white, whichever reads more strongly on a team colour. */
private fun onColor(background: Color): Color = if (background.luminance() > 0.179f) Color.Black else Color.White

/** An abbreviation fits a crest; a fighter's or player's short name ("A. Kabayel") becomes initials. */
private fun crestText(abbr: String?): String {
    val words = abbr.orEmpty().split(' ').filter { it.isNotBlank() }
    return if (words.size > 1) words.take(3).joinToString("") { it.take(1) } else words.firstOrNull().orEmpty()
}

/** One bold tabular line on a card face. */
@Composable
private fun Fact(
    text: AnnotatedString,
    size: TextUnit,
    color: Color = ThemeSemantics.onMedia,
) {
    Text(
        text,
        fontSize = size,
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = FontWeight.Bold,
        color = color,
        style = TextStyle(fontFeatureSettings = TABULAR),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
