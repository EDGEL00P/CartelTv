package com.carteltv.tv.ui.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import com.carteltv.tv.ui.components.RailFocusLine
import com.carteltv.tv.ui.components.dismissScrim
import com.carteltv.tv.ui.components.scrollEdgeFade
import com.carteltv.tv.ui.components.trapFocus
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.floatingPane

/** Where a sheet's copy starts and ends. The sheet opens from the screen edge, so it pays the whole safe margin itself. */
internal val SheetEdge = ThemeSpec.Safe.horizontal

/** Four app tiles and the gutters between them, inside the safe margins. */
private val SheetWidth = SheetEdge * 2 + ThemeSpec.Layout.appOverlaySheetWidth * 4 + ThemeSpec.Space.gutter * 3

private val SheetShape = RoundedCornerShape(topEnd = ThemeSpec.Card.cornerLg, bottomEnd = ThemeSpec.Card.cornerLg)

/** Feathers a sheet's list or grid where it scrolls under the header and the hint. */
internal fun Modifier.sheetListFade(state: ScrollableState): Modifier = scrollEdgeFade(state, Orientation.Vertical)

/**
 * The left-shelved panel both Apps-page overlays open as, over the dialog veil: [content] from the top safe line down,
 * and the [hint] on the bottom one. Pressing the veil closes it through [onDismiss]. The focused row of a scrolling
 * list parks mid-sheet, so it never sits in the list's faded edge ([sheetListFade]).
 */
@Composable
internal fun AppsSheet(
    hint: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().trapFocus()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(ThemeSemantics.scrimModal)
                .dismissScrim(onDismiss),
        )
        Column(
            Modifier
                .fillMaxHeight()
                .width(SheetWidth)
                .floatingPane(SheetShape)
                .padding(top = ThemeSpec.Safe.vertical),
        ) {
            RailFocusLine(parentFraction = 0.5f, childFraction = 0.5f) { content() }
            Text(
                hint,
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                modifier = Modifier.padding(start = SheetEdge, end = SheetEdge, top = ThemeSpec.Space.sm, bottom = ThemeSpec.Safe.vertical),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
