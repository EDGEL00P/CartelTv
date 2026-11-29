package com.carteltv.tv.ui.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.ui.components.DeckButton
import com.carteltv.tv.ui.components.DeckEyebrow
import com.carteltv.tv.ui.components.DeckLead
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

internal class LeadAction(
    val label: String,
    val onClick: () -> Unit,
)

private val TextWidth = 560.dp

/**
 * The head of every title page: kind, name, facts, synopsis, credits, then the buttons. The first action
 * takes the page's focus and is drawn as the primary one.
 */
internal fun titleLead(
    backdrop: String?,
    eyebrow: String,
    title: String,
    facts: List<String?>,
    synopsis: String,
    actions: List<LeadAction>,
    credits: String = "",
    note: String? = null,
) = DeckLead(backdrop?.takeIf { it.isNotBlank() }) { primary, others ->
    Column(Modifier.width(TextWidth)) {
        DeckEyebrow(eyebrow)
        val titleSize = if (title.length > 26) ThemeSpec.Type.between(28f) else ThemeSpec.Type.display
        Text(
            title,
            fontSize = titleSize,
            lineHeight = ThemeSpec.Type.leading(titleSize, 1.17f),
            fontFamily = ThemeSpec.Font.display,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.onMedia,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(ThemeSpec.Space.xs))
        LeadLine(facts.filterNot { it.isNullOrBlank() }.joinToString("  ·  "), strong = true)
        Spacer(Modifier.height(ThemeSpec.Space.xs))
        LeadLine(synopsis, strong = true, maxLines = 3)
        LeadLine(credits, strong = false)
        note?.let { LeadLine(it, strong = false) }
    }
    Spacer(Modifier.height(ThemeSpec.Space.cozy))
    Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
        actions.forEachIndexed { index, action ->
            DeckButton(action.label, primary = index == 0, modifier = if (index == 0) primary else others, onClick = action.onClick)
        }
    }
}

@Composable
private fun LeadLine(
    text: String,
    strong: Boolean,
    maxLines: Int = 1,
) {
    if (text.isBlank()) return
    val size = ThemeSpec.Type.micro
    Text(
        text,
        fontSize = size,
        lineHeight = ThemeSpec.Type.leading(size, 1.42f),
        fontFamily = ThemeSpec.Font.broadcast,
        color = if (strong) ThemeSemantics.onMedia else ThemeSemantics.onMediaMuted,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}
