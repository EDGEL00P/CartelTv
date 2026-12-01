package com.carteltv.tv.ui.components
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.apps.AppIconLoader
import com.carteltv.tv.data.apps.LauncherApp
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.controlSurface
import com.carteltv.tv.ui.theme.focusElevation
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusScaleState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The one chip: filters, toggles and actions use it, in the house control language
 * ([controlSurface]): focus is the white key light, selected is the accent fill, rest is the resting surface with a hairline.
 * [leading] reads its ink from [LocalContentColor] so an icon follows the label through every state.
 * [compact] tightens the chip for dense strips (the A–Z line) without touching that language.
 */
@Composable
fun Chip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    dot: Color? = null,
    leading: (@Composable () -> Unit)? = null,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val ink = ThemeSemantics.controlInk(focused, selected)
    Row(
        modifier
            .widthIn(max = 300.dp)
            // A short label is still the house 48dp target once the remote lands on it.
            .heightIn(min = ThemeSpec.Layout.target)
            .controlSurface(focused, selected, pressed)
            .onFocusChanged { focused = it.isFocused }
            // Selection is a state, not only a fill: the screen reader says "selected".
            .semantics {
                this.selected = selected
                role = Role.Button
            }
            .clickableTv(interaction, onClick = onClick)
            .padding(horizontal = if (compact) ThemeSpec.Space.sm else ControlInset, vertical = ThemeSpec.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        if (leading != null) CompositionLocalProvider(LocalContentColor provides ink, content = leading)
        AutoSizeText(
            label,
            fontSize = ThemeSpec.Type.meta,
            minScale = 0.8f,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.SemiBold,
            color = ink,
            textAlign = TextAlign.Start,
        )
        if (dot != null) Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
    }
}

/**
 * How far a control's label sits inside its surface. Rows start this far before the page gutter so the labels, not the
 * surfaces, land on it: the text lines up with the titles and posters below, and the focused surface opens into the
 * margin.
 */
internal val ControlInset = ThemeSpec.Space.lg

/** The selected tab's accent rule, the same mark the artless key art carries (see [CardArtwork]). */
private val TabRule = 3.dp

private val TabShape = RoundedCornerShape(ThemeSpec.Card.cornerSm)

/**
 * A section tab: the bar-indicator tab Android TV uses inside a content area, since the top bar already marks the
 * page. At rest it is bare type in the quiet ink with no container, so the row reads as one line of labels;
 * selected, the label turns emphatic over an accent rule its own width; focus is the house white key light, with the
 * rule kept so you can see the focused tab is also the selected one. Actions stay [FilterChip]s beside the tabs.
 * [icon] is the tab's optional Phosphor glyph, in the label's ink. The rule draws out from the label's centre as the
 * selection lands.
 */
@Composable
fun SubNavTab(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val ink =
        when {
            focused -> ThemeSemantics.stage
            selected -> ThemeSemantics.textEmphatic
            else -> ThemeSemantics.textSecondary
        }
    Column(
        modifier
            .widthIn(max = 300.dp)
            // The label and its rule sit centred in the same 48dp target the buttons wear.
            .heightIn(min = ThemeSpec.Layout.target)
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed))
            .focusElevation(focused, TabShape)
            .clip(TabShape)
            .background(if (focused) ThemeSemantics.textEmphatic else Color.Transparent)
            .onFocusChanged { focused = it.isFocused }
            .semantics {
                this.selected = selected
                role = Role.Tab
            }
            .clickableTv(interaction, onClick = onClick)
            .padding(horizontal = ControlInset, vertical = ThemeSpec.Space.sm)
            .width(IntrinsicSize.Max),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val rule = animateFloatAsState(if (selected) 1f else 0f, ThemeSpec.Motion.focusSpring(), label = "tabRule")
        val accent = ThemeSemantics.accent
        // The rule's room is kept above the label as well, so the label stays centred and on the baseline of any
        // chip in the same row.
        Spacer(Modifier.height(TabRule + ThemeSpec.Space.xs))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
            if (icon != null) PhosphorIcon(icon, ink, 16.dp)
            Text(
                label,
                fontSize = ThemeSpec.Type.meta,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.SemiBold,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(ThemeSpec.Space.xs))
        Box(
            Modifier.fillMaxWidth().height(TabRule).drawBehind {
                drawRect(accent, size = Size(size.width * rule.value, size.height))
            },
        )
    }
}

/** Separates a row's tabs from the actions that follow them: a short hairline, set like a column rule. */
@Composable
fun SubNavDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .padding(horizontal = ThemeSpec.Space.sm)
            .width(1.dp)
            .height(ThemeSpec.Space.xl)
            .background(ThemeSemantics.hairline),
    )
}

/** A shelf heading: red tag, tracked display caps and a rule. One note in the quiet colour at the right. */
@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    note: String? = null,
    fontSize: androidx.compose.ui.unit.TextUnit = ThemeSpec.Type.title,
) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AutoSizeText(
                title,
                fontSize = fontSize,
                fontWeight = FontWeight.Bold,
                fontFamily = ThemeSpec.Font.display,
                color = ThemeSemantics.textEmphatic,
                letterSpacing = ThemeSpec.Type.trackHeadline,
                modifier = Modifier.weight(1f, fill = false),
                textAlign = TextAlign.Start,
                minScale = 0.6f,
            )
            if (note != null) {
                Spacer(Modifier.width(ThemeSpec.Space.cozy))
                Text(
                    note,
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.textTertiary,
                    fontFamily = ThemeSpec.Font.broadcast,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Nothing to show: an optional vector icon, a short statement, a hint beneath and, when there is somewhere to go, one action. */
@Composable
fun EmptyState(
    title: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    @DrawableRes icon: Int? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    PageStateContent(title = title, modifier = modifier, hint = hint, icon = icon, retryLabel = actionLabel, onRetry = onAction)
}

/** Decodes a launcher icon off the main thread; the byte-budgeted [AppIconLoader] cache makes repeats free. */
@Composable
fun rememberAppIcon(app: LauncherApp): ImageBitmap? {
    val icon by produceState<ImageBitmap?>(null, app.packageName, app.iconPng.size) {
        value = withContext(Dispatchers.IO) { suspendRunCatching { AppIconLoader.get(app) }.getOrNull() }
    }
    return icon
}

/** An installed app's card face: its icon, or the app-grid glyph when the launcher has none. Home's cards use it too. */
@Composable
internal fun AppFace(app: LauncherApp) {
    val icon = rememberAppIcon(app)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (icon != null) {
            Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(48.dp))
        } else {
            PhosphorIcon(R.drawable.ph_squares_four, ThemeSemantics.accent, 48.dp)
        }
    }
}
