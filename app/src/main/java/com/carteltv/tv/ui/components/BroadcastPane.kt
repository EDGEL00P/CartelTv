package com.carteltv.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

/**
 * The broadcast pane chrome: the header and footer strip dialogs wear, after the multiview channel
 * picker set the pattern. Everything comes from the theme — the only tracked-caps line in the app
 * besides pairing codes and the stage eyebrow — so panes read like a broadcast lower-third instead
 * of a stock modal. A pane whose header or footer has nothing true to say draws neither.
 */

/** The tracked-caps line above a pane title: the channel group, the screen it serves. Null draws nothing. */
@Composable
fun BroadcastEyebrow(
    text: String?,
    modifier: Modifier = Modifier,
) {
    if (text.isNullOrBlank()) return
    Text(
        text,
        fontSize = ThemeSpec.Type.micro,
        fontWeight = FontWeight.Bold,
        letterSpacing = ThemeSpec.Type.trackCaps,
        color = ThemeSemantics.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Eyebrow, broadcast-face title, hairline rule: the top of every pane that carries the skin.
 *  [trailing] holds real metadata (a count, a live mark) on the title's baseline, opposite the title. */
@Composable
fun BroadcastHeader(
    title: String,
    eyebrow: String? = null,
    trailing: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        val eyebrowShown = !eyebrow.isNullOrBlank()
        BroadcastEyebrow(eyebrow)
        if (eyebrowShown) {
            Spacer(Modifier.height(ThemeSpec.Space.xs))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                modifier = Modifier.weight(1f),
                fontSize = ThemeSpec.Type.title,
                fontWeight = FontWeight.Bold,
                fontFamily = ThemeSpec.Font.broadcast,
                color = ThemeSemantics.textEmphatic,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (trailing != null && trailing.isNotBlank()) {
                Spacer(Modifier.width(ThemeSpec.Space.md))
                Text(
                    trailing,
                    fontSize = ThemeSpec.Type.meta,
                    fontWeight = FontWeight.Bold,
                    fontFamily = ThemeSpec.Font.broadcast,
                    color = ThemeSemantics.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(ThemeSpec.Space.sm))
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.cornerXs)))
    }
}

/** The strip under the pane's body: a rule and one line of guidance, the ticker's rhythm. Null draws nothing. */
@Composable
fun BroadcastFooter(
    text: String?,
    modifier: Modifier = Modifier,
) {
    if (text.isNullOrBlank()) return
    Column(modifier.fillMaxWidth()) {
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.cornerXs)))
        Spacer(Modifier.height(ThemeSpec.Space.sm))
        Text(
            text,
            fontSize = ThemeSpec.Type.meta,
            color = ThemeSemantics.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
