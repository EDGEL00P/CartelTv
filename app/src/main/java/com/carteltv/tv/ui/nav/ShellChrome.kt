@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.carteltv.tv.ui.nav
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.carteltv.tv.R
import com.carteltv.tv.data.apps.InstalledAppsCache
import com.carteltv.tv.data.apps.LauncherApp
import com.carteltv.tv.data.media.NowPlaying
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.engine.stability.SafeMode
import com.carteltv.tv.data.weather.Place
import com.carteltv.tv.data.weather.WeatherService
import com.carteltv.tv.data.weather.WeatherUnits
import com.carteltv.tv.data.youtube.YouTubeSession
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.nav.AppSection
import com.carteltv.tv.nav.GuideRequest
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.SectionNav
import com.carteltv.tv.ui.apps.CleanerOverlayState
import com.carteltv.tv.ui.catalog.CatalogMedia
import com.carteltv.tv.ui.catalog.CatalogNav
import com.carteltv.tv.ui.catalog.CatalogSort
import com.carteltv.tv.ui.components.ClockFormat
import com.carteltv.tv.ui.components.OverlayCoordinator
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.rememberClock
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.sports.SportsNav
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.floatingPane
import com.carteltv.tv.ui.theme.focusElevation
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusRing
import com.carteltv.tv.ui.theme.focusScaleState
import com.carteltv.tv.ui.youtube.YouTubeNav
import com.carteltv.tv.ui.youtube.YouTubeSection
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Shell state shared by the top bar and the screens under it. */
object ShellChrome {
    var barHidden by mutableStateOf(false)
    var barFocused by mutableStateOf(false)

    /** How many surfaces hold the bar down; the last one out lets it back up. */
    internal var barHolders = 0

    /** Attached to the current section; however focus enters the bar, it lands here. */
    val barFocus = FocusRequester()

    /** Last focused content node; Down from the bar returns here. */
    var lastContentFocus: FocusRequester? = null

    /** Uptime of the last remote key press, so a surface can tell the viewer's move from its own animation. */
    @Volatile var lastKeyAt: Long = 0L
}

/**
 * Who gets the remote's MENU key before MainActivity's own fallback (open the dock). The focused
 * node registers while it has focus — e.g. a Continue Watching card offering Remove — and the
 * Activity asks here first, so per-card menus win over the shell's default.
 */
object MenuKeyHub {
    private var handler: (() -> Boolean)? = null

    /** Registers [h] while [enabled]; call from DisposableEffect so unfocus/dispose clears it. */
    fun set(
        h: (() -> Boolean)?,
        enabled: Boolean,
    ) {
        handler = if (enabled) h else null
    }

    /** True when a registered handler consumed the key. */
    fun tryHandle(): Boolean = handler?.invoke() ?: false
}

/** Hides the bar for as long as the caller stays in composition: full-screen playback and similar surfaces. */
@Composable
fun HideBarWhile() {
    DisposableEffect(Unit) {
        ShellChrome.barHolders += 1
        ShellChrome.barHidden = true
        onDispose {
            // Another surface may still be holding the bar down (the player under an opening card):
            // only the last one out lets it back up.
            if (--ShellChrome.barHolders == 0) ShellChrome.barHidden = false
        }
    }
}

// The scrim runs past the bar's foot (27 + 48 dp), so a bright photograph never undercuts its last row.
private val BarFade = 96.dp
private val NavGlyphSize = 16.dp
private val ProfileCircle = 48.dp // the remote lands here
private val ProfileFace = 30.dp // the face stays the size the bar was drawn around
private val PanelMaxHeight = 420.dp
private val RuleWidth = 24.dp
private val PanelRowHeight = 40.dp
private val LeagueGlyphSize = 18.dp
private val LeagueCrestSize = 22.dp

/** The bar belongs to the sections and their title pages; full-screen surfaces and other full-page routes hide it. */
internal val barShown: Boolean
    get() = !ShellChrome.barHidden && Nav.barSection != null

/** [barShown] is the page layout's question; a modal over the page takes the bar down without moving the page. */
internal val barDrawn: Boolean
    get() = barShown && OverlayCoordinator.modals == 0

/** Where page copy and rows start from the screen's left edge. */
internal val ShellStart: Dp
    get() = ThemeSpec.Safe.horizontal

/** Where page content starts: below the bar, or on the safe margin where there is no bar. */
internal val ShellTop: Dp
    get() = if (barShown) ThemeSpec.Layout.barTop + ThemeSpec.Layout.barHeight + ThemeSpec.Space.sm else ThemeSpec.Safe.vertical

/**
 * What a screen adds to its left so its own [ThemeSpec.Space.margin] gutter lands on [ShellStart]. Zero while the bar
 * is hidden: a full-surface app (YouTube) lays out its own edges.
 */
internal val ShellInsetStart: Dp
    get() = if (ShellChrome.barHidden) 0.dp else ShellStart - ThemeSpec.Space.margin

/** Out of sight above its place but still composed and focusable, so Up reaches it. Takes no height while tucked. */
internal fun Modifier.tuckedAbove(tucked: Boolean): Modifier =
    this.clipToBounds().layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, if (tucked) 0 else placeable.height) {
            placeable.place(0, if (tucked) -placeable.height else 0)
        }
    }

/** A title on the bar: one section, or a folder whose first section Select opens and whose rest sit in its panel. */
private data class BarItem(
    val label: Int,
    val sections: List<AppSection>,
) {
    val id: AppSection get() = sections.first()
}

/**
 * Sections that live under the bar's Apps folder until visits earn them a title; voice and deep links reach
 * them regardless. While one of them is open and not promoted, the Apps folder is the selected title.
 */
internal val OverflowTabs =
    listOf(AppSection.WEATHER, AppSection.BROWSER, AppSection.SETUP)

/**
 * The sections that share the Apps folder. Settings joins them only once a profile exists: without one the bar's end
 * button is Settings itself, so it needs no second route. One owner, because the folder and the promotion
 * candidates must not disagree.
 */
private fun overflowSections(hasProfiles: Boolean): List<AppSection> =
    if (hasProfiles) OverflowTabs else OverflowTabs - AppSection.SETUP

/** Visits before an overflow section earns its own title on the bar. */
private const val PROMOTE_AFTER = 5

/** The overflow section promoted onto the bar, if any: the most visited, ties keeping the default order. */
internal fun promotedOverflow(
    all: List<AppSection>,
    visits: Map<String, Int>,
): AppSection? =
    all
        .filter { (visits[it.name] ?: 0) >= PROMOTE_AFTER }
        .maxByOrNull { visits[it.name] ?: 0 }

private fun barItems(
    promoted: AppSection?,
    reduced: Boolean,
    hasProfiles: Boolean,
): List<BarItem> {
    fun tab(section: AppSection) = BarItem(section.label, listOf(section))
    // A reduced launch stays on Home: every other title opens a page that reads the provider. Settings keeps its
    // end button beside the clock.
    if (reduced) return listOf(tab(AppSection.HOME))
    // The overflow sections share the Apps folder until visits earn one its own title.
    val overflow = overflowSections(hasProfiles).filter { it != promoted }
    return listOfNotNull(
        tab(AppSection.SEARCH),
        tab(AppSection.HOME),
        // The app switcher sits with the shell's other global actions, beside Search, and draws as a glyph alone.
        tab(AppSection.RECENTS),
        // Live TV plays at once; the guide and provider VOD drop under its title. Sports keeps a title of its own:
        // it is a board, not a live page, and its panel (leagues, the league picker) hangs off that title.
        BarItem(R.string.nav_live, listOf(AppSection.LIVE, AppSection.GUIDE, AppSection.VOD)),
        tab(AppSection.SPORTS),
        BarItem(R.string.nav_movies_tv, listOf(AppSection.MOVIES, AppSection.TV, AppSection.LIBRARY, AppSection.DISCOVER)),
        BarItem(R.string.nav_youtube, listOf(AppSection.YOUTUBE, AppSection.YOUTUBEMUSIC)),
        when (overflow.size) {
            0 -> null
            1 -> tab(overflow.single())
            else -> BarItem(R.string.nav_apps, overflow)
        },
        promoted?.let(::tab),
    )
}

/**
 * The top navigation: one matte bar holding the titles and the clock on the floor. A mark slides to the
 * focused title (accent) or rests on the current section. Up from the page lands here and Down returns. Folders
 * drop a panel under their title while the bar is being browsed, or on a second Select of the current one, so
 * Down straight from the page goes back to it.
 */
@Composable
internal fun TopBar(
    current: AppSection,
    onGo: (AppSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasProfiles =
        com.carteltv.tv.data.preferences.Profiles.state.value
            .isNotEmpty()
    val visits = remember(current) { AppPreferences.home.sectionVisits() }
    // Without profiles the bar's end button is Settings itself, so Settings never also earns a title.
    val promoted =
        remember(visits, hasProfiles) {
            promotedOverflow(overflowSections(hasProfiles), visits)
        }
    // With no profiles the end button is Settings, so Settings is current there rather than under Apps.
    // A reduced launch has no Apps folder, so Settings is reached from the end button even with profiles.
    val settingsButtonCurrent = current == AppSection.SETUP && (!hasProfiles || SafeMode.active)
    val slot = current
    val items =
        remember(promoted, hasProfiles) {
            barItems(promoted = promoted, reduced = SafeMode.active, hasProfiles = hasProfiles)
        }
    // One node per title, chained left and right. Without the chain Left/Right leave the bar by 2-D search, and the
    // nearest focusable thing under the row (Home's hero banner carousel) wins instead of the next title.
    val titleFocus = remember(items) { items.associate { it.id to FocusRequester() } }
    var open by remember { mutableStateOf<AppSection?>(null) }
    var browsing by remember { mutableStateOf(false) }
    var hasFocus by remember { mutableStateOf(false) }
    // The Apps title's panel is the only place the overflow sections live, so Home's empty state
    // (its hero button) asks for the same dropdown here rather than its own copy of the menu.
    LaunchedEffect(SectionNav.appsMenuTick) {
        if (SectionNav.appsMenuTick == 0) return@LaunchedEffect
        browsing = true
        open = items.firstOrNull { it.sections.size > 1 && it.sections.first() in OverflowTabs }?.id
        ShellChrome.barFocus.tryFocus()
    }
    var focusedTitle by remember { mutableStateOf<AppSection?>(null) }
    val spans = remember { mutableStateMapOf<AppSection, Pair<Float, Float>>() }
    var capsuleX by remember { mutableFloatStateOf(0f) }
    val go = { tab: AppSection ->
        AppPreferences.home.bumpSectionVisit(tab.name)
        open = null
        onGo(tab)
    }
    // A panel pick removes the focused row. A new section takes focus itself; staying put has to hand it back.
    val toPage = {
        ShellChrome.lastContentFocus?.tryFocus()
        open = null
    }
    val currentId = items.firstOrNull { slot in it.sections }?.id
    // The current title answers to barFocus, the rest to their own node; a neighbour always points at an attached one.
    val focusOf = { id: AppSection -> if (id == currentId) ShellChrome.barFocus else titleFocus.getValue(id) }
    val order = items.map { it.id }
    Column(
        modifier
            .fillMaxWidth()
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) {
                    if (it.key == Key.DirectionLeft || it.key == Key.DirectionRight) browsing = true
                    // Back closes the topmost transient thing: an open panel before the screen underneath hears it.
                    if (it.key == Key.Back && open != null) {
                        open = null
                        return@onPreviewKeyEvent true
                    }
                }
                false
            }.onFocusChanged {
                hasFocus = it.hasFocus
                ShellChrome.barFocused = it.hasFocus
                if (!it.hasFocus) {
                    open = null
                    browsing = false
                }
            }.focusProperties {
                // The bar is entered from below, and however focus enters it lands on the current section.
                onEnter = {
                    when (requestedFocusDirection) {
                        FocusDirection.Left, FocusDirection.Right, FocusDirection.Down -> cancelFocusChange()
                        else -> ShellChrome.barFocus.tryFocus()
                    }
                }
                onExit = {
                    when (requestedFocusDirection) {
                        FocusDirection.Up, FocusDirection.Left, FocusDirection.Right -> cancelFocusChange()
                        FocusDirection.Down -> ShellChrome.lastContentFocus?.let { runCatching { it.requestFocus() } }
                        else -> Unit
                    }
                }
            }.focusGroup(),
    ) {
        val stage = ThemeSemantics.stage
        Row(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    // Keeps the bar readable over artwork and over rows that scroll beneath it. It is a scrim over
                    // art, not a panel: the bar itself stays floor.
                    val fade = BarFade.toPx()
                    drawRect(
                        Brush.verticalGradient(listOf(stage.copy(alpha = 0.85f), Color.Transparent), endY = fade),
                        size = Size(size.width, fade),
                    )
                    // One hairline is the only edge the bar draws, so the page reads as continuing under it.
                    // It picks up the theme at the centre and lets go at the safe margins, a lit shelf rather
                    // than a full-width divider drawn across the picture.
                    val inset = ThemeSpec.Safe.horizontal.toPx()
                    val hair = ThemeSpec.Space.hair.toPx()
                    drawRect(
                        Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.18f to ThemeSemantics.hairline,
                            0.5f to ThemeSemantics.accent.copy(alpha = 0.55f),
                            0.82f to ThemeSemantics.hairline,
                            1f to Color.Transparent,
                        ),
                        topLeft = Offset(inset, size.height - hair),
                        size = Size(size.width - inset * 2f, hair),
                    )
                }.padding(start = ThemeSpec.Safe.horizontal, top = ThemeSpec.Layout.barTop, end = ThemeSpec.Safe.horizontal)
                .height(ThemeSpec.Layout.barHeight)
                .padding(horizontal = ThemeSpec.Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val target = spans[focusedTitle ?: open ?: currentId]
            val markX = remember { Animatable(0f) }
            val markW = remember { Animatable(0f) }
            LaunchedEffect(target) {
                val (x, w) = target ?: (0f to 0f)
                if (markW.value == 0f || w == 0f) {
                    markX.snapTo(x)
                    markW.snapTo(w)
                } else {
                    launch { markX.animateTo(x, ThemeSpec.Motion.tweenSlow()) }
                    markW.animateTo(w, ThemeSpec.Motion.tweenSlow())
                }
            }
            // Focused, the mark is the accent and lifts with the title on it; at rest it is a raised surface under the
            // current section. Its slide is read in layout and its lift in the draw layer, so neither recomposes the bar.
            val markFocused = focusedTitle != null
            Box(
                Modifier
                    .onGloballyPositioned { capsuleX = it.positionInRoot().x }
                    .fillMaxHeight(),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .offset { IntOffset(markX.value.roundToInt(), 0) }
                        .layout { measurable, _ ->
                            val w = markW.value.roundToInt()
                            val placeable = measurable.measure(Constraints.fixed(w, TitleHeight.roundToPx()))
                            layout(w, placeable.height) { placeable.place(0, 0) }
                        }.focusLift(focusScaleState(markFocused, ThemeSpec.Focus.liftCompact))
                        .focusElevation(markFocused, MarkShape)
                        .background(if (markFocused) ThemeSemantics.accent else ThemeSemantics.surfaceRaised, MarkShape),
                )
                Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                    items.forEach { item ->
                        val id = item.id
                        val at = order.indexOf(id)
                        val left = order.getOrNull(at - 1)?.let(focusOf) ?: FocusRequester.Cancel
                        val right = order.getOrNull(at + 1)?.let(focusOf) ?: FocusRequester.Cancel
                        // Live TV, Sports, YouTube and the folders drop their pages under the title;
                        // Apps drops its overflow pages (Weather, Browser) plus the cleaner.
                        val hasPanel = item.sections.size > 1
                        TopTitle(
                            label = stringResource(item.label),
                            icon = if (id == AppSection.SEARCH || id == AppSection.RECENTS) navIcon(id) else null,
                            selected = id == currentId,
                            modifier =
                                Modifier
                                    .focusRequester(focusOf(id))
                                    .focusProperties {
                                        this.left = left
                                        this.right = right
                                    }.onGloballyPositioned {
                                        spans[id] = it.positionInParent().x to it.size.width.toFloat()
                                    },
                            onFocus = { focused ->
                                if (focused) {
                                    focusedTitle = id
                                    open = if (browsing && hasPanel) id else null
                                } else if (focusedTitle == id) {
                                    focusedTitle = null
                                }
                            },
                            onClick = {
                                if (hasPanel && slot in item.sections) {
                                    open = if (open == id) null else id
                                } else {
                                    // The title itself is the whole board; a league is picked from the panel.
                                    if (id == AppSection.SPORTS) SportsNav.league = null
                                    go(id)
                                }
                            },
                        )
                    }
                }
            }
            // Takes only what the titles leave, so the clock and profile button keep their place.
            Box(Modifier.weight(1f).padding(horizontal = ThemeSpec.Space.md), contentAlignment = Alignment.CenterEnd) {
                NowPlaying.track?.let { NowPlayingControls(it) }
            }
            StatusCapsule(
                showTemp = current != AppSection.HOME,
                hasProfiles = hasProfiles,
                settingsCurrent = settingsButtonCurrent,
                onSettings = { go(AppSection.SETUP) },
            )
        }
        // Gated on bar focus: a pick removes the focused title, and the parent title can be focused for a frame on
        // the way back to the page, which would reopen its panel after the bar has already let go.
        val panel = items.firstOrNull { it.id == open }?.takeIf { hasFocus }
        if (panel != null) {
            val (x, w) = spans[panel.id] ?: (0f to 0f)
            val panelModifier =
                Modifier
                    .padding(top = ThemeSpec.Space.sm)
                    .offset { IntOffset((capsuleX + x + w / 2f - BarPanelWidth.toPx() / 2f).roundToInt(), 0) }
            // The folder's own pages lead the panel; its picks (leagues, YouTube's pages) follow the rule.
            val pickSection =
                { tab: AppSection ->
                    if (tab == slot && SectionNav.tabOf(Nav.current) != null) toPage() else go(tab)
                }
            if (panel.id == AppSection.SPORTS) {
                SportsLeaguePanel(
                    sections = panel.sections,
                    slot = slot,
                    onBoard = slot == AppSection.SPORTS,
                    modifier = panelModifier,
                    onSection = pickSection,
                ) {
                    if (slot == AppSection.SPORTS) toPage() else go(AppSection.SPORTS)
                }
            } else if (panel.id == AppSection.YOUTUBE) {
                YouTubePanel(
                    sections = panel.sections,
                    slot = slot,
                    onPage = slot == AppSection.YOUTUBE,
                    modifier = panelModifier,
                    onSection = pickSection,
                ) {
                    if (slot == AppSection.YOUTUBE) toPage() else go(AppSection.YOUTUBE)
                }
            } else {
                // On a Movies, Shows or Discover page the folder's panel also carries that page's picks.
                val catalog =
                    CatalogNav.active?.takeIf {
                        slot in panel.sections &&
                            (slot == AppSection.MOVIES || slot == AppSection.TV || slot == AppSection.DISCOVER || slot == AppSection.VOD)
                    }
                val surprise = CatalogNav.surprise
                BarPanel(panelModifier) {
                    items(panel.sections, key = { it.name }) { tab ->
                        BarRow(stringResource(tab.label), navIcon(tab), selected = tab == slot) {
                            // From a title page the section's own row leads back to the section.
                            if (tab == slot && SectionNav.tabOf(Nav.current) != null) toPage() else go(tab)
                        }
                    }
                    // The Live TV folder also names the sports channels, so the guide's sports view is one press
                    // away from the title that holds the guide. It is the same board, filtered, not a second one.
                    if (panel.sections.contains(AppSection.GUIDE)) {
                        item(key = "sports-channels-rule") { BarRule() }
                        item(key = "sports-channels") {
                            BarRow(stringResource(R.string.nav_sports_channels), null, selected = false) {
                                GuideRequest.open("cat:sports")
                                go(AppSection.GUIDE)
                            }
                        }
                    }
                    // The Apps folder also carries the cleaner, which is an overlay, not a section.
                    if (panel.sections.size > 1 && panel.sections.first() in OverflowTabs) {
                        item(key = "cleaner") {
                            BarRow(stringResource(R.string.cleaner_title), null, selected = false) {
                                CleanerOverlayState.show()
                                toPage()
                            }
                        }
                    }
                    if (catalog != null) catalogFilters(catalog, surprise) { toPage() }
                }
            }
        }
    }
}

/** A title's height, and the sliding mark's under it. */
internal val TitleHeight = 32.dp

private val MarkShape = RoundedCornerShape(ThemeSpec.Card.cornerSm)

/** One title in the bar. The sliding mark behind it is the indicator, so here only its ink changes and it lifts with the mark. */
@Composable
private fun TopTitle(
    label: String,
    @DrawableRes icon: Int?,
    selected: Boolean,
    modifier: Modifier,
    onFocus: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ink by animateColorAsState(
        when {
            focused -> ThemeSemantics.textInverse
            selected -> ThemeSemantics.textEmphatic
            icon != null -> ThemeSemantics.icon
            else -> ThemeSemantics.textSecondary
        },
        ThemeSpec.Motion.tweenMid(),
        label = "topInk",
    )
    Box(
        modifier
            .onFocusChanged { onFocus(it.isFocused) }
            .semantics {
                contentDescription = label
                this.selected = selected
                role = Role.Tab
            }
            // A minimum, not an exact height: the row grows with the viewer's text size instead of cutting it.
            .heightIn(min = TitleHeight)
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact))
            .clickableTv(interaction, onClick = onClick)
            .padding(horizontal = ThemeSpec.Space.lg),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            PhosphorIcon(icon, ink, NavGlyphSize)
        } else {
            Text(
                label,
                fontSize = ThemeSpec.Type.micro,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = if (focused || selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = ink,
                maxLines = 1,
                softWrap = false,
                // The bar is a fixed band; a title that outgrows it ellipsizes rather than being sliced.
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Temperature (off Home), the time in the person's 12- or 24-hour choice, and the profile (or Settings) button. */
@Composable
private fun StatusCapsule(
    showTemp: Boolean,
    hasProfiles: Boolean,
    settingsCurrent: Boolean,
    onSettings: () -> Unit,
) {
    val now = rememberClock(30_000L)
    val place = remember(AppPreferences.weather.weatherLat, AppPreferences.weather.weatherLon) { Place.current() }
    var temp by remember(place) { mutableStateOf<Double?>(null) }
    LaunchedEffect(place) {
        while (true) {
            // Shared and cached with Home and Weather, so this adds no request of its own while they are fresh.
            WeatherService.resolved(place.lat, place.lon)?.let { temp = it.now.tempC }
            delay(AppPreferences.weather.weatherRefreshMin * 60_000L)
        }
    }
    val profile =
        com.carteltv.tv.data.preferences.Profiles
            .active()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val label = stringResource(if (hasProfiles) R.string.nav_profiles else AppSection.SETUP.label)
    // Tabular figures keep the digits from shifting as the minutes turn.
    val figures = TextStyle(fontFeatureSettings = "tnum")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg),
    ) {
        // Home shows the weather in full just below, so the bar does not repeat it there.
        temp?.takeIf { showTemp }?.let {
            Text(
                WeatherUnits.temp(it),
                fontSize = ThemeSpec.Type.micro,
                fontFamily = ThemeSpec.Font.broadcast,
                color = ThemeSemantics.textSecondary,
                style = figures,
                maxLines = 1,
            )
        }
        Text(
            ClockFormat.time(now.time, AppPreferences.general.clock24),
            fontSize = ThemeSpec.Type.micro,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.textEmphatic,
            style = figures,
            maxLines = 1,
            softWrap = false,
        )
        // A quiet rule gives the clock its own room and keeps the profile from reading as part of the time.
        Box(
            Modifier
                .width(ThemeSpec.Space.hair)
                .height(18.dp)
                .background(ThemeSemantics.hairline),
        )
        Box(
            Modifier
                .then(if (settingsCurrent) Modifier.focusRequester(ShellChrome.barFocus) else Modifier)
                // The whole 48dp circle is the target; the face inside keeps the 30dp size the bar was drawn for.
                .size(ProfileCircle)
                .semantics { contentDescription = label }
                .clickableTv(interaction) {
                    if (hasProfiles) {
                        com.carteltv.tv.data.preferences.Profiles.pickerShown = true
                    } else {
                        onSettings()
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(ProfileFace)
                    .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact))
                    .focusElevation(focused, CircleShape)
                    .clip(CircleShape)
                    // A control is a plate, never glass: the resting circle is the raised surface, not white alpha.
                    .background(if (settingsCurrent) ThemeSemantics.accent else ThemeSemantics.surfaceRest)
                    .focusRing(focused, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (hasProfiles) {
                    Text(profile?.emoji ?: "", fontSize = ThemeSpec.Type.label)
                } else {
                    PhosphorIcon(
                        navIcon(AppSection.SETUP),
                        if (settingsCurrent) ThemeSemantics.textInverse else ThemeSemantics.textEmphatic,
                        NavGlyphSize,
                    )
                }
            }
        }
    }
}

/** The panel under a title: a folder's sections, or the sports leagues. */
@Composable
private fun BarPanel(
    modifier: Modifier,
    content: LazyListScope.() -> Unit,
) {
    LazyColumn(
        modifier
            .width(BarPanelWidth)
            .heightIn(max = PanelMaxHeight)
            // The panel is reached with Down from its title, never sideways: Left and Right along the bar
            // must keep moving between titles instead of diving into or out of the open panel's rows.
            .focusProperties {
                enter = { direction ->
                    if (direction == FocusDirection.Left || direction == FocusDirection.Right) {
                        FocusRequester.Cancel
                    } else {
                        FocusRequester.Default
                    }
                }
                exit = { direction ->
                    if (direction == FocusDirection.Left || direction == FocusDirection.Right) {
                        FocusRequester.Cancel
                    } else {
                        FocusRequester.Default
                    }
                }
            }
            // The bar is outside the screen's blur source: the tint alone has to keep rows legible over artwork.
            .floatingPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
            .padding(ThemeSpec.Space.xs),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
        content = content,
    )
}

private val BarPanelWidth = 220.dp

/** A hairline between the groups of a panel. */
@Composable
private fun BarRule() {
    Box(
        Modifier
            .padding(horizontal = ThemeSpec.Space.lg)
            .width(RuleWidth)
            .height(ThemeSpec.Space.hair)
            .background(ThemeSemantics.hairline),
    )
}

/** A folder's own pages ahead of the panel's picks: one row per section, then the rule under them. */
private fun LazyListScope.panelSections(
    sections: List<AppSection>,
    slot: AppSection,
    onPick: (AppSection) -> Unit,
) {
    items(sections, key = { it.name }) { tab ->
        BarRow(stringResource(tab.label), navIcon(tab), selected = tab == slot) { onPick(tab) }
    }
    item(key = "sections-rule") { BarRule() }
}

/**
 * The On Demand row's catalog half, after the sections: the sort orders (Discover: the media kinds), then All genres
 * and each genre the page offers. Only a pick off the default is marked, so the resting row lights the section alone.
 */
private fun LazyListScope.catalogFilters(
    catalog: String,
    surprise: (() -> Unit)?,
    onPick: () -> Unit,
) {
    if (surprise != null) {
        item(key = "surprise") {
            BarRow(stringResource(R.string.catalog_surprise), null, selected = false) {
                onPick()
                surprise()
            }
        }
        item(key = "surprise-rule") { BarRule() }
    }
    item(key = "sort-rule") { BarRule() }
    if (catalog == CatalogNav.DISCOVER) {
        items(CatalogMedia.entries, key = { "media:${it.name}" }) { m ->
            BarRow(stringResource(m.label), null, selected = m != CatalogMedia.MIXED && CatalogNav.filterFor(catalog).media == m) {
                CatalogNav.update(catalog) { it.copy(media = m) }
                onPick()
            }
        }
    } else {
        items(CatalogSort.entries, key = { "sort:${it.name}" }) { s ->
            BarRow(stringResource(s.label), null, selected = s != CatalogSort.NEWEST && CatalogNav.filterFor(catalog).sort == s) {
                CatalogNav.update(catalog) { it.copy(sort = s) }
                onPick()
            }
        }
    }
    if (CatalogNav.genres.isEmpty() || AppPreferences.general.hideGenres) return
    item(key = "genre-rule") { BarRule() }
    item(key = "genre:all") {
        BarRow(stringResource(R.string.catalog_all_genres), null, selected = false) {
            CatalogNav.update(catalog) { it.copy(genre = null) }
            onPick()
        }
    }
    items(CatalogNav.genres, key = { "genre:$it" }) { g ->
        BarRow(g, null, selected = CatalogNav.filterFor(catalog).genre == g) {
            CatalogNav.update(catalog) { it.copy(genre = g) }
            onPick()
        }
    }
}

/** The Sports title's panel: the board's pages, then every league with its crest, then the league picker. */
@Composable
private fun SportsLeaguePanel(
    sections: List<AppSection>,
    slot: AppSection,
    onBoard: Boolean,
    modifier: Modifier,
    onSection: (AppSection) -> Unit,
    onPick: () -> Unit,
) {
    BarPanel(modifier) {
        panelSections(sections, slot, onSection)
        item(key = "all") {
            BarRow(stringResource(R.string.sports_all), null, selected = onBoard && SportsNav.league == null) {
                SportsNav.league = null
                onPick()
            }
        }
        items(SportsNav.leagues, key = { it.key }) { lg ->
            BarRow(lg.label, null, selected = onBoard && SportsNav.league == lg.key, logo = lg.logo) {
                SportsNav.league = lg.key
                onPick()
            }
        }
        item(key = "manage-rule") { BarRule() }
        item(key = "manage") {
            BarRow(stringResource(R.string.sports_leagues), null, selected = false) {
                SportsNav.manageRequested = true
                onPick()
            }
        }
    }
}

/** The YouTube title's panel: its pages, then its account. */
@Composable
private fun YouTubePanel(
    sections: List<AppSection>,
    slot: AppSection,
    onPage: Boolean,
    modifier: Modifier,
    onSection: (AppSection) -> Unit,
    onPick: () -> Unit,
) {
    val signedIn = remember { YouTubeSession.signedIn() }
    BarPanel(modifier) {
        panelSections(sections, slot, onSection)
        item(key = "pages-rule") { BarRule() }
        items(YouTubeSection.entries, key = { it.name }) { section ->
            if (section == YouTubeSection.ACCOUNT) BarRule()
            val label =
                when {
                    section == YouTubeSection.ACCOUNT && signedIn -> {
                        stringResource(R.string.youtube_sign_out)
                    }

                    section == YouTubeSection.SUBS && YouTubeNav.unseenSubs > 0 -> {
                        "${stringResource(section.labelRes)} (${YouTubeNav.unseenSubs})"
                    }

                    else -> {
                        stringResource(section.labelRes)
                    }
                }
            BarRow(label, null, selected = onPage && YouTubeNav.current == section) {
                YouTubeNav.request = section
                onPick()
            }
        }
    }
}

/**
 * One panel row: icon and label on a control-shaped fill. The current entry rests on the accent; focus turns it
 * white, lifts it and adds a ring, so the two never look alike when they sit on different rows.
 */
@Composable
private fun BarRow(
    label: String,
    @DrawableRes icon: Int?,
    selected: Boolean,
    logo: String? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val scale = focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed = pressed)
    val spec = tween<Color>(ThemeSpec.Motion.DUR_MID, easing = ThemeSpec.Motion.easeEnter)
    val ink by animateColorAsState(
        when {
            focused -> ThemeSemantics.stage
            selected -> ThemeSemantics.textInverse
            else -> ThemeSemantics.textSecondary
        },
        spec,
        label = "barInk",
    )
    val fill by animateColorAsState(
        when {
            focused -> ThemeSemantics.textEmphatic
            selected -> ThemeSemantics.accent
            else -> Color.Transparent
        },
        spec,
        label = "barFill",
    )
    val shape = RoundedCornerShape(ThemeSpec.Card.cornerSm)
    Row(
        Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = label
                this.selected = selected
            }
            // A minimum, so a panel row grows with the type ramp instead of clipping its label.
            .heightIn(min = PanelRowHeight)
            .focusLift(scale)
            .focusElevation(focused, shape)
            .clip(shape)
            .background(fill)
            .focusRing(focused, shape)
            .clickableTv(interaction, onClick = onClick)
            .padding(horizontal = ThemeSpec.Space.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        icon?.let { PhosphorIcon(it, ink, LeagueGlyphSize) }
        // A crest keeps its own colours; it is the league's mark, not a glyph to tint.
        logo?.let { AsyncImage(model = it, contentDescription = null, modifier = Modifier.size(LeagueCrestSize)) }
        Text(
            label,
            fontSize = ThemeSpec.Type.label,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Normal,
            color = ink,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** What makes an installed app a streaming channel rather than a tool. */
private val STREAMING_HINTS =
    listOf(
        "netflix",
        "disney",
        "hulu",
        "prime",
        "amazon",
        "max",
        "hbo",
        "peacock",
        "paramount",
        "apple tv",
        "youtube",
        "tubi",
        "pluto",
        "plex",
        "crunchyroll",
    )

/**
 * The streaming services among [apps], most launched first: what the Apps page's Channels & Apps group and
 * Home's Streaming shelf are both built from. Hidden apps are left out here; a PIN stays each shelf's own gate.
 */
internal fun streamingApps(apps: List<LauncherApp>): List<LauncherApp> {
    val hidden = AppPreferences.home.hiddenApps()
    val launchCounts = AppPreferences.home.launchCounts()
    val favourites =
        AppPreferences.home
            .favouriteApps()
            .withIndex()
            .associate { it.value to it.index }
    return apps
        .filter { it.packageName !in hidden }
        .filter { app ->
            val hay = (app.label + " " + app.packageName).lowercase()
            STREAMING_HINTS.any { it in hay }
        }.sortedWith(
            compareBy<LauncherApp> { favourites[it.packageName] ?: Int.MAX_VALUE }
                .thenByDescending { launchCounts[it.packageName] ?: 0 },
        )
}

internal fun navIcon(tab: AppSection): Int =
    when (tab) {
        AppSection.HOME -> R.drawable.ph_house
        AppSection.LIVE -> R.drawable.ph_broadcast
        AppSection.VOD -> R.drawable.ph_play_circle
        AppSection.GUIDE -> R.drawable.ph_list_bullets
        AppSection.SPORTS -> R.drawable.ph_basketball
        AppSection.WEATHER -> R.drawable.ph_cloud_sun
        AppSection.MOVIES -> R.drawable.ph_film_strip
        AppSection.TV -> R.drawable.ph_monitor_play
        AppSection.LIBRARY -> R.drawable.ph_bookmark_simple
        AppSection.DISCOVER -> R.drawable.ph_magnifying_glass
        AppSection.YOUTUBE -> R.drawable.ph_youtube_logo
        AppSection.YOUTUBEMUSIC -> R.drawable.ph_music_notes
        AppSection.RECENTS -> R.drawable.ph_clock_counter_clockwise
        AppSection.SEARCH -> R.drawable.ph_magnifying_glass
        AppSection.BROWSER -> R.drawable.ph_globe
        AppSection.SETUP -> R.drawable.ph_gear_six
    }
