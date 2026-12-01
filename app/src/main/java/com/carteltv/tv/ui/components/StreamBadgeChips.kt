package com.carteltv.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.carteltv.tv.data.badges.StreamBadge
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

// Pack artwork is drawn for this frame: a 20dp strip, the art 34 to 92dp wide, as Nuvio lays it out.
private val CHIP_HEIGHT = 20.dp
private val ART_MIN_WIDTH = 34.dp
private val ART_MAX_WIDTH = 92.dp
private val CHIP_SHAPE = RoundedCornerShape(ThemeSpec.Card.cornerSm)
private val BORDER_WIDTH = 1.dp

/** An imported pack's badges for one source, on one line, in the pack's order. */
@Composable
fun StreamBadgeRow(
    badges: List<StreamBadge>,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
    ) {
        badges.forEach { StreamBadgeChip(it) }
    }
}

/** A badge with artwork shows only the artwork; one without draws its name in the pack's colours. */
@Composable
private fun StreamBadgeChip(badge: StreamBadge) {
    val frame =
        Modifier
            .height(CHIP_HEIGHT)
            .clip(CHIP_SHAPE)
            .then(badge.fill?.let { Modifier.background(Color(it), CHIP_SHAPE) } ?: Modifier)
            .then(badge.border?.let { Modifier.border(BORDER_WIDTH, Color(it), CHIP_SHAPE) } ?: Modifier)
    Box(frame.padding(horizontal = ThemeSpec.Space.xs, vertical = ThemeSpec.Space.xs), contentAlignment = Alignment.Center) {
        if (badge.imageUrl != null) {
            AsyncImage(
                model = badge.imageUrl,
                contentDescription = badge.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.widthIn(min = ART_MIN_WIDTH, max = ART_MAX_WIDTH),
            )
        } else {
            Text(
                badge.name,
                fontSize = ThemeSpec.Type.label,
                fontWeight = FontWeight.SemiBold,
                color = badge.text?.let(::Color) ?: ThemeSemantics.textEmphatic,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = ThemeSpec.Space.sm),
            )
        }
    }
}
