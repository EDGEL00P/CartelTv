package com.carteltv.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.ThemeTypography

/**
 * A Board's one readout, the scorebug line every board shares: the focused thing at the left, its facts
 * beside it, what OK does at the right, closed by a hairline so the board underneath reads as the field
 * under a broadcast bar.
 *
 * It is one reserved line in the header and never focusable, so focus moving across the board never
 * reflows it. [state] is the one semantic word a board may say ("Live", "Replay"); it wears the accent
 * and the spec-tag shape, and the word is always present, so the state never relies on colour alone.
 * The height steps up with the text setting so the label cannot clip at 140%.
 */
@Composable
fun BoardReadout(
    label: String,
    facts: String?,
    action: String,
    modifier: Modifier = Modifier,
    state: String? = null,
) {
    // The app's own text setting, not the system font scale: the sizes here come from ThemeSpec and are scaled by
    // ThemeTypography, so this is the only scale that predicts how tall the line really is.
    val tall = ThemeTypography.scale > 1.15f || LocalDensity.current.fontScale > 1.15f
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(if (tall) ThemeSpec.Layout.boardReadoutLarge else ThemeSpec.Layout.boardReadout),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!state.isNullOrBlank()) {
                Box(
                    Modifier
                        .clip(ThemeSpec.Card.tagShape)
                        .background(ThemeSemantics.accent)
                        .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.xs),
                ) {
                    Text(
                        state,
                        fontSize = ThemeSpec.Type.label,
                        fontFamily = ThemeSpec.Font.broadcast,
                        fontWeight = FontWeight.ExtraBold,
                        color = ThemeSemantics.textInverse,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(ThemeSpec.Space.md))
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label,
                    modifier = Modifier.weight(1f, fill = false),
                    fontSize = ThemeSpec.Type.cardTitle,
                    fontFamily = ThemeSpec.Font.display,
                    fontWeight = FontWeight.SemiBold,
                    color = ThemeSemantics.textEmphatic,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!facts.isNullOrBlank()) {
                    Spacer(Modifier.width(ThemeSpec.Space.md))
                    Text(
                        facts,
                        modifier = Modifier.weight(1f, fill = false),
                        fontSize = ThemeSpec.Type.meta,
                        fontFamily = ThemeSpec.Font.body,
                        color = ThemeSemantics.textSecondary,
                        style = TextStyle(fontFeatureSettings = TABULAR),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (action.isNotBlank()) {
                Spacer(Modifier.width(ThemeSpec.Space.xl))
                Text(
                    action,
                    fontSize = ThemeSpec.Type.label,
                    fontFamily = ThemeSpec.Font.broadcast,
                    color = ThemeSemantics.textTertiary,
                    maxLines = 1,
                )
            }
        }
        // The rule belongs to the header, not to the rows: one line closes the scorebug on every board.
        Box(Modifier.fillMaxWidth().height(ThemeSpec.Space.hair).background(ThemeSemantics.hairline))
    }
}

/** The hairline between two groups of board rows, the seam under a programme lane or a competition. */
@Composable
fun BoardRule(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(ThemeSpec.Space.hair).background(ThemeSemantics.hairline))
}
