package com.carteltv.tv.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.carteltv.tv.ui.nav.cardSurface
import com.carteltv.tv.ui.theme.*
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.util.TextRegex
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/** Quiet pointer precursor to D-pad focus. The animated value is read only in the draw layer. */
private fun Modifier.pointerHoverLift(
    source: MutableInteractionSource,
    lift: Float,
): Modifier =
    composed {
        val hovered by source.collectIsHoveredAsState()
        val focused by source.collectIsFocusedAsState()
        val scale =
            animateFloatAsState(
                targetValue = if (hovered && !focused) lift else 1f,
                animationSpec = ThemeSpec.Motion.focusSpring(),
                label = "pointerHoverLift",
            )
        graphicsLayer {
            val s = scale.value
            scaleX = s
            scaleY = s
        }
    }

/** House clickable: no touch ripple, a hand cursor and a restrained hover lift for pointer users. */
fun Modifier.clickableTv(
    interactionSource: MutableInteractionSource? = null,
    hoverEffect: Boolean = true,
    hoverLift: Float = ThemeSpec.Focus.liftHero,
    enabled: Boolean = true,
    showHand: Boolean = true,
    onClick: () -> Unit,
): Modifier =
    composed {
        val source = interactionSource ?: remember { MutableInteractionSource() }
        this
            .then(if (hoverEffect) Modifier.pointerHoverLift(source, hoverLift) else Modifier)
            .then(if (enabled && showHand) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
    }

/** Long-press cards use the same hover language as ordinary controls. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.combinedClickableNoIndication(
    interactionSource: MutableInteractionSource? = null,
    hoverLift: Float = ThemeSpec.Focus.liftHero,
    onClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier =
    composed {
        val source = interactionSource ?: remember { MutableInteractionSource() }
        this
            .pointerHoverLift(source, hoverLift)
            .pointerHoverIcon(PointerIcon.Hand)
            .combinedClickable(
                interactionSource = source,
                indication = null,
                onClickLabel = onClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
    }

/** Shared clock ticker used across Home, Dock, Widgets, and SleepTimer. */
@Composable
fun rememberClock(periodMs: Long = 10_000L): Date {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(periodMs) {
        while (true) {
            now = Date()
            // Land on the period's boundary, so the minute turns when the clock does, not up to a period late.
            delay(if (periodMs > 0) periodMs - (System.currentTimeMillis() % periodMs) else periodMs)
        }
    }
    return now
}

/**
 * Shared time-of-day formatting in the device's zone. Formatters are immutable, so one set serves every thread;
 * they are held per locale and rebuilt when the viewer's language changes, since the previous language's AM/PM and
 * weekday names would otherwise outlive it for the life of the process.
 */
object ClockFormat {
    private class Formats(
        val time24: DateTimeFormatter,
        val time12: DateTimeFormatter,
        val hour12: DateTimeFormatter,
        val dayTime24: DateTimeFormatter,
        val dayTime12: DateTimeFormatter,
        val dateMedium: DateTimeFormatter,
    )

    private val formats = java.util.concurrent.ConcurrentHashMap<Locale, Formats>()

    private fun formats(): Formats {
        val locale = Locale.getDefault()
        return formats.getOrPut(locale) {
            fun pattern(p: String) = DateTimeFormatter.ofPattern(p, locale)
            Formats(
                time24 = pattern("HH:mm"),
                time12 = pattern("h:mm a"),
                hour12 = pattern("h a"),
                dayTime24 = pattern("EEE HH:mm"),
                dayTime12 = pattern("EEE h:mm a"),
                dateMedium = pattern("EEE d MMM"),
            )
        }
    }

    private fun DateTimeFormatter.at(ms: Long): String = format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    fun time(
        ms: Long,
        clock24: Boolean,
    ): String {
        val f = formats()
        return (if (clock24) f.time24 else f.time12).at(ms)
    }

    /** Hour-only label — "15:00" / "3 PM" — for a column of hours. */
    fun hour(
        ms: Long,
        clock24: Boolean,
    ): String {
        val f = formats()
        return (if (clock24) f.time24 else f.hour12).at(ms)
    }

    fun dayTime(
        ms: Long,
        clock24: Boolean,
    ): String {
        val f = formats()
        return (if (clock24) f.dayTime24 else f.dayTime12).at(ms)
    }

    fun dateMedium(ms: Long): String = formats().dateMedium.at(ms)
}

/**
 * Card artwork on a quiet ground, with a crossfade when the picture arrives. The ground is all that shows while
 * loading and when art is missing or the source fails: it stands in for the art, not the caption, so a caller
 * whose tile is art alone writes the title itself when [onFailed] fires or [url] is blank.
 * Fills its parent; call from a clipped Box.
 */
@Composable
fun CardArtwork(
    url: String?,
    title: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    onFailed: () -> Unit = {},
    alignment: Alignment = Alignment.Center,
    /** Spoken name for the art; null where the tile already renders [title] as text, so it is not read twice. */
    contentDescription: String? = title,
) {
    Box(modifier.background(ThemeSemantics.mediaInk)) {
        if (!url.isNullOrBlank()) {
            val context = LocalContext.current
            // Keyed to url: recomposition must not rebuild the request and restart the load/crossfade.
            val request =
                remember(url) {
                    ImageRequest
                        .Builder(context)
                        .data(url)
                        .crossfade(220)
                        .build()
                }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = contentScale,
                alignment = alignment,
                onState = { state -> if (state is AsyncImagePainter.State.Error) onFailed() },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * The one title tile used by every row and grid. Artwork only at rest; on focus it lifts, takes a
 * white ring and reveals title + subtitle. `progress` draws a resume bar, `badge` a callout chip.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    width: Dp,
    height: Dp,
    imageUrl: String?,
    title: String,
    subtitle: String? = null,
    progress: Float = 0f,
    badge: String? = null,
    modifier: Modifier = Modifier,
    captionOnFocus: Boolean = true,
    /** The card's focus lift; the default is the compact row lift, browse rails pass the poster's. */
    lift: Float = ThemeSpec.Focus.liftCompact,
    /** False where the caller writes the title beneath the tile, so it is not said twice. */
    titled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    // One focus timeline drives the caption's depth and its title step-up. Read only in the draw layer, so
    // moving focus repaints the tile instead of recomposing it every frame.
    val focusT = animateFloatAsState(if (focused) 1f else 0f, ThemeSpec.Motion.tweenMid(), label = "cardFocus")
    val clickMod =
        if (onLongClick != null) {
            Modifier.combinedClickableNoIndication(
                interactionSource = interaction,
                onLongClick = onLongClick,
                onClick = onClick,
            )
        } else {
            Modifier.clickableTv(interaction, onClick = onClick)
        }

    Box(
        modifier =
            modifier
                .width(width)
                .height(height)
                .cardSurface(focused, lift = lift, pressed = pressed)
                .focusZLift(focused)
                .then(clickMod),
    ) {
        CardArtwork(imageUrl, title, Modifier.fillMaxSize(), contentDescription = if (titled) null else title)
        // Unfocused art recedes so the focused tile reads as the decision; the dim lifts with focus.
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(ThemeSemantics.stage.copy(alpha = 0.10f * (1f - focusT.value))) },
        )
        EdgeLight(focused)
        badge?.takeIf { it.isNotBlank() }?.let { TileBadge(it, Modifier.align(Alignment.TopStart)) }
        // Titles are visible at rest, Kayo-style: the metadata line is the focus-only reveal. On focus the
        // scrim deepens and the title steps up a rung, so the focused tile reads louder than its row.
        if (titled) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomStart)
                    .drawBehind {
                        val t = focusT.value
                        drawRect(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, ThemeSemantics.scrimDeep.copy(alpha = 0.45f + 0.25f * t)),
                            ),
                        )
                    }.padding(
                        start = ThemeSpec.Space.sm,
                        end = ThemeSpec.Space.sm,
                        top = ThemeSpec.Space.lg,
                        bottom = ThemeSpec.Space.sm,
                    ),
            ) {
                Text(
                    title,
                    fontSize = ThemeSpec.Type.cardTitle,
                    color = ThemeSemantics.onMedia,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier.graphicsLayer {
                            val t = focusT.value
                            scaleX = 1f + 0.06f * t
                            scaleY = 1f + 0.06f * t
                            transformOrigin = TransformOrigin(0f, 1f)
                        },
                )
                if (focused && captionOnFocus) {
                    subtitle?.let {
                        Text(
                            it,
                            fontSize = ThemeSpec.Type.label,
                            color = ThemeSemantics.onMediaMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (progress > 0f) TileProgress(progress, Modifier.align(Alignment.BottomStart))
    }
}

/**
 * The boxed classic catalog tile, after Android TV's classic card: one framed box whose head is
 * the 16:9 artwork and whose foot is a raised content block carrying title and subtitle inside
 * the frame. The caption never floats free of the box, so a rail reads as a row of boxes; on
 * focus the whole box lifts, rings and rises above its siblings.
 */
@Composable
fun GridPoster(
    imageUrl: String?,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badge: String? = null,
    /** Stands in the frame in place of [imageUrl]'s artwork, for a tile whose picture is not a link (an app's icon). */
    face: (@Composable BoxScope.() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val focusT = animateFloatAsState(if (focused) 1f else 0f, ThemeSpec.Motion.tweenMid(), label = "gridFocus")
    Box(
        modifier
            .focusZLift(focused)
            .cardSurface(focused, lift = ThemeSpec.Focus.liftPoster, pressed = pressed)
            .clickableTv(interaction, onClick = onClick),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                // The block below always names the tile, so the art stays out of the accessibility tree.
                if (face != null) face() else CardArtwork(imageUrl, title, Modifier.fillMaxSize(), contentDescription = null)
                Box(Modifier.fillMaxSize().drawBehind { drawRect(ThemeSemantics.stage.copy(alpha = 0.08f * (1f - focusT.value))) })
                EdgeLight(focused)
                badge?.takeIf { it.isNotBlank() }?.let { TileBadge(it, Modifier.align(Alignment.TopStart)) }
            }
            // The classic content block: a raised plate inside the frame, in place of a scrim caption, lit from
            // above at rest. On focus the plate brightens with the lift, so the whole box reads as one seated, lit card.
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (focused) {
                            Modifier.background(ThemeSemantics.surfaceFocus)
                        } else {
                            Modifier
                                .background(Brush.verticalGradient(listOf(ThemeSemantics.surfaceRaisedLit, ThemeSemantics.surfaceRaised)))
                                .specularTopEdge()
                        },
                    ).padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.cozy),
                verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
            ) {
                Text(
                    title,
                    fontSize = ThemeSpec.Type.cardTitle,
                    fontFamily = ThemeSpec.Font.broadcast,
                    fontWeight = FontWeight.SemiBold,
                    color = if (focused) ThemeSemantics.textEmphatic else ThemeSemantics.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                subtitle?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        fontSize = ThemeSpec.Type.label,
                        fontFamily = ThemeSpec.Font.body,
                        color = ThemeSemantics.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Shared filter/category chip used across Search, Scores, Sections, Detail, and Debrid; see [Chip].
 *  [onClick] is last so call sites can use trailing-lambda syntax; [compact] and [icon] stay named-arg only.
 *  [icon] is a real vector drawable (Phosphor), tinted with the chip's ink so it follows focus and selection. */
@Composable
fun FilterChip(
    label: String,
    selected: Boolean,
    compact: Boolean = false,
    @DrawableRes icon: Int? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) = Chip(
    label,
    selected,
    modifier = modifier,
    compact = compact,
    leading =
        icon?.let { id ->
            {
                PhosphorIcon(id, LocalContentColor.current, if (compact) 14.dp else 16.dp)
            }
        },
    onClick = onClick,
)

/**
 * The browse-row poster: portrait 2:3 art with the title baked into the artwork, so the
 * tile is art alone at rest unless it has no picture. Focus is the drama — the poster looms over its row at
 * [ThemeSpec.Focus.liftPoster] — and the caption reveals beneath the focused tile only, as a
 * bold title over a metadata line. Resume progress and a badge ride the artwork as always.
 */
@Composable
fun PosterTile(
    imageUrl: String?,
    title: String,
    meta: String? = null,
    modifier: Modifier = Modifier,
    width: Dp = 160.dp,
    progress: Float = 0f,
    badge: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val focusT = animateFloatAsState(if (focused) 1f else 0f, ThemeSpec.Motion.tweenMid(), label = "posterFocus")
    var artMissing by remember(imageUrl) { mutableStateOf(imageUrl.isNullOrBlank()) }
    Column(modifier.width(width)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .focusZLift(focused)
                .cardSurface(focused, lift = ThemeSpec.Focus.liftPoster, pressed = pressed)
                .then(
                    // A tile with a long-press (Continue watching's remove) keeps the same surface, lift and ring.
                    if (onLongClick != null) {
                        Modifier.combinedClickableNoIndication(
                            interactionSource = interaction,
                            onLongClick = onLongClick,
                            onClick = onClick,
                        )
                    } else {
                        Modifier.clickableTv(interaction, onClick = onClick)
                    },
                ),
        ) {
            CardArtwork(
                imageUrl,
                title,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onFailed = { artMissing = true },
                // The reveal caption names the tile whenever it is on screen; at rest the art speaks for it.
                contentDescription = if (focused || artMissing) null else title,
            )
            Box(Modifier.fillMaxSize().drawBehind { drawRect(ThemeSemantics.stage.copy(alpha = 0.10f * (1f - focusT.value))) })
            EdgeLight(focused)
            badge?.takeIf { it.isNotBlank() }?.let { TileBadge(it, Modifier.align(Alignment.TopStart)) }
            if (progress > 0f) TileProgress(progress, Modifier.align(Alignment.BottomStart))
        }
        // The reveal: the focused-card caption. Only the focused tile names itself, so a row at rest is pure
        // poster art; a tile with no picture names itself at rest too, since nothing else says what it is.
        androidx.compose.animation.AnimatedVisibility(
            visible = focused || artMissing,
            enter =
                androidx.compose.animation.expandVertically(ThemeSpec.Motion.tweenMid()) +
                    androidx.compose.animation.fadeIn(ThemeSpec.Motion.tweenMid()),
            exit =
                androidx.compose.animation.shrinkVertically(ThemeSpec.Motion.tweenFast()) +
                    androidx.compose.animation.fadeOut(ThemeSpec.Motion.tweenFast()),
        ) {
            Column(
                Modifier.padding(top = ThemeSpec.Space.cozy),
                verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
            ) {
                Text(
                    title,
                    fontSize = ThemeSpec.Type.cardTitle,
                    fontFamily = ThemeSpec.Font.broadcast,
                    fontWeight = FontWeight.Bold,
                    color = ThemeSemantics.textEmphatic,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                meta?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        fontSize = ThemeSpec.Type.label,
                        fontFamily = ThemeSpec.Font.broadcast,
                        color = ThemeSemantics.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** The badge's broadcast-tag shape: square with one cut corner, so it reads as a spec tag, not a pill. */
internal val BadgeShape = ThemeSpec.Card.tagShape

/** The accent tag a tile's art carries in its top corner (a rating, a kind). */
@Composable
internal fun TileBadge(
    text: String,
    modifier: Modifier,
) {
    Text(
        text,
        fontSize = ThemeSpec.Type.label,
        fontWeight = FontWeight.SemiBold,
        fontFamily = ThemeSpec.Font.broadcast,
        color = ThemeSemantics.textInverse,
        modifier =
            modifier
                .padding(ThemeSpec.Space.sm)
                .clip(BadgeShape)
                .background(ThemeSemantics.accent)
                .padding(horizontal = ThemeSpec.Space.sm, vertical = ThemeSpec.Space.xs),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Resume progress along the foot of a tile's art: a 4dp bar whose bright head marks the playhead. */
@Composable
internal fun TileProgress(
    progress: Float,
    modifier: Modifier,
) {
    Box(modifier.fillMaxWidth().height(4.dp).background(ThemeSemantics.progressTrack)) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp).background(ThemeSemantics.accent)) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .size(6.dp)
                    .background(ThemeSpec.Focus.ring),
            )
        }
    }
}

/** The focused tile's edge light: a thin luminance wash along the top edge that seats the lift. */
@Composable
internal fun EdgeLight(focused: Boolean) {
    val t = animateFloatAsState(if (focused) 1f else 0f, ThemeSpec.Motion.tweenMid(), label = "edgeLight")
    // Recompute only when the light appears or is gone; the fade itself is read in the draw layer.
    val lit by remember { derivedStateOf { t.value > 0f } }
    if (lit) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .graphicsLayer { alpha = t.value }
                .background(
                    Brush.verticalGradient(listOf(ThemeSpec.Focus.ring.copy(alpha = 0.16f), Color.Transparent)),
                ),
        )
    }
}

/** Provider names arrive as "[EN] DISNEY HD" or "EN| DISNEY": drop the tags and quality suffix, then sentence-case. */
internal fun tidyRailTitle(raw: String): String {
    var t =
        raw
            .replace(LEADING_BRACKET_TAG, "")
            .replace(TextRegex.WHITESPACE, " ")
            .trim()
            .ifEmpty { raw }
    repeat(2) { t = TRAILING_QUALITY.replace(t, "").trim() }
    if (t.isBlank()) return raw.trim()
    if (t.any { it.isLowerCase() }) return t
    // Sentence case for the words, but a name that is an acronym keeps the provider's capitals: "UFC", not "Ufc".
    return t.split(' ').joinToString(" ") { w ->
        if (w in RailAcronyms) w else w.lowercase().replaceFirstChar { it.uppercase() }
    }
}

/** Broadcast and sport names that are acronyms rather than words to be sentence-cased. */
private val RailAcronyms =
    setOf(
        "ABC",
        "AMC",
        "ATP",
        "BBC",
        "CBS",
        "CNBC",
        "CNN",
        "DIY",
        "ESPN",
        "FIFA",
        "HBO",
        "ITV",
        "MLB",
        "MTV",
        "NBA",
        "NBC",
        "NCAA",
        "NFL",
        "NHL",
        "PBS",
        "PGA",
        "UCL",
        "UEFA",
        "UFC",
        "UK",
        "US",
        "USA",
        "VH1",
        "WTA",
    )

/** The quality/codec suffixes a provider category appends ("DISNEY HD", "SPORTS 4K"). */
private val TRAILING_QUALITY =
    Regex("""(?i)\s+(?:4K|8K|UHD|FHD|HD|SD|HDR10?|HEVC|H\.?26[45])$""")

/** The tags providers prefix names with: "[EN]", "|EN|", "EN |", "EN:", and "EN - " for known language codes only. */
private val LEADING_BRACKET_TAG =
    Regex("^\\s*(?:\\[[^\\]]*\\]|\\|[^|]*\\||[A-Z]{2,3}\\s*[|:]|(?:EN|UK|US|FR|DE|ES|IT|NL|PT|AR)\\s+-\\s)\\s*")
