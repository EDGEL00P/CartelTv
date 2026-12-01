package com.carteltv.tv.ui.catalog

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.ui.components.AutoSizeText
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.youtube.META_SEPARATOR
import com.carteltv.tv.ui.youtube.YouTubeDeepLink

internal class LeadAction(
    val label: String,
    val onClick: () -> Unit,
)

private val TagShape = ThemeSpec.Card.tagShape
private const val SYNOPSIS_LINES = 3

/**
 * The head of a title page, as data: the one image that carries the page, the four things it says, and its controls.
 * The horizon composition in `HorizonStage` places these blocks; this file draws the copy block, so the typography
 * of a title page lives in one place whichever stage hosts it.
 */
internal class TitleHead(
    val backdrop: String?,
    /** The 2:3 plate that hangs over the seam. Null when the title has no poster, and the header falls back to copy. */
    val poster: String?,
    val title: String,
    val facts: List<String?>,
    val tags: List<String?>,
    val synopsis: String,
    val credits: String,
    val note: String?,
    val actions: List<LeadAction>,
)

/**
 * A title page's head. [facts] are plain words (year, runtime, genre); [tags] are the outlined specs (certificate,
 * picture, sound); [actions] are drawn in order, the first as the primary control.
 */
internal fun titleHead(
    backdrop: String?,
    poster: String?,
    title: String,
    facts: List<String?>,
    synopsis: String,
    actions: List<LeadAction>,
    tags: List<String?> = emptyList(),
    credits: String = "",
    note: String? = null,
): TitleHead =
    TitleHead(
        backdrop = backdrop?.takeIf { it.isNotBlank() },
        poster = poster?.takeIf { it.isNotBlank() },
        title = title,
        facts = facts,
        tags = tags,
        synopsis = synopsis,
        credits = credits,
        note = note,
        actions = actions,
    )

/**
 * The page's copy: name, one facts line with the spec tags after it, the synopsis and the credits. It stands on the
 * floor below the seam, so every ink is a floor role rather than the on-media white the hero needed over artwork.
 */
@Composable
internal fun HorizonCopy(
    head: TitleHead,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        // Fitted like the stage hero's title: a long name wraps to a second line, then shrinks, before it loses its end.
        AutoSizeText(
            head.title,
            fontSize = ThemeSpec.Type.display,
            fontFamily = ThemeSpec.Font.display,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.textEmphatic,
            minScale = 0.7f,
            maxLines = 2,
        )
        Spacer(Modifier.height(ThemeSpec.Space.sm))
        FactLine(head.facts.filterNotBlank(), head.tags.filterNotBlank())
        Spacer(Modifier.height(ThemeSpec.Space.md))
        // The synopsis gives way first: it takes the lines the composition budgets and ellipsizes where that runs out.
        LeadText(head.synopsis, ThemeSpec.Type.meta, ThemeSemantics.textSecondary, maxLines = SYNOPSIS_LINES)
        LeadText(head.credits, ThemeSpec.Type.label, ThemeSemantics.textTertiary)
        head.note?.let { LeadText(it, ThemeSpec.Type.label, ThemeSemantics.textTertiary) }
    }
}

/** Director first: a long cast list is what gets cut off. */
@Composable
internal fun creditLine(
    director: String?,
    cast: String?,
): String =
    listOfNotNull(
        director?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.detail_directed_by, it) },
        cast?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.detail_starring, it) },
    ).joinToString("  ·  ")

/** Plays a title's trailer on the YouTube screen, the one place a watch-page link resolves to streams. */
internal fun openTrailer(
    videoId: String,
    title: String,
) {
    YouTubeDeepLink.post(YouTubeDeepLink.Request(videoId, title))
    if (Nav.current != Route.YouTube) Nav.push(Route.YouTube)
}

private fun List<String?>.filterNotBlank(): List<String> = mapNotNull { it?.takeIf(String::isNotBlank) }

/** The facts joined by the media dot, the tags close together after them; a line that runs out wraps once. */
@Composable
private fun FactLine(
    facts: List<String>,
    tags: List<String>,
) {
    if (facts.isEmpty() && tags.isEmpty()) return
    FlowRow(
        Modifier.widthIn(max = ThemeSpec.Layout.heroWidth),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
        maxLines = 2,
    ) {
        facts.forEachIndexed { index, fact ->
            if (index > 0) LeadText(META_SEPARATOR, ThemeSpec.Type.label, ThemeSemantics.textTertiary, weight = FontWeight.SemiBold)
            LeadText(fact, ThemeSpec.Type.label, ThemeSemantics.textPrimary, weight = FontWeight.SemiBold)
        }
        if (tags.isNotEmpty()) {
            Spacer(Modifier.width(ThemeSpec.Space.xs))
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) { tags.forEach { SpecTag(it) } }
        }
    }
}

/** A spec the title carries (4K, 5.1, PG-13): outlined, tight-cornered, never a capsule. */
@Composable
private fun SpecTag(text: String) {
    Text(
        text,
        fontSize = ThemeSpec.Type.label,
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = FontWeight.SemiBold,
        color = ThemeSemantics.textPrimary,
        maxLines = 1,
        modifier =
            Modifier
                .border(ThemeSpec.Focus.idleWidth, ThemeSemantics.textTertiary, TagShape)
                .padding(horizontal = ThemeSpec.Space.cozy),
    )
}

@Composable
private fun LeadText(
    text: String,
    size: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    weight: FontWeight? = null,
    maxLines: Int = 1,
) {
    if (text.isBlank()) return
    Text(
        text,
        fontSize = size,
        lineHeight = ThemeSpec.Type.leading(size, 1.42f),
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = weight,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}
