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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.carteltv.tv.R
import com.carteltv.tv.data.apps.LauncherApp
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.weather.Place
import com.carteltv.tv.data.weather.WeatherService
import com.carteltv.tv.data.weather.WeatherUnits
import com.carteltv.tv.data.youtube.YouTubeSession
import com.carteltv.tv.nav.AppSection
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.SectionNav
import com.carteltv.tv.ui.catalog.CatalogMedia
import com.carteltv.tv.ui.catalog.CatalogNav
import com.carteltv.tv.ui.catalog.CatalogSort
import com.carteltv.tv.ui.components.ClockFormat
import com.carteltv.tv.ui.components.OverlayCoordinator
import com.carteltv.tv.ui.components.clickableNoIndication
import com.carteltv.tv.ui.components.rememberClock
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.sports.SportsNav
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusRing
import com.carteltv.tv.ui.theme.focusScaleState
import com.carteltv.tv.ui.theme.glassPane
import com.carteltv.tv.ui.theme.glassPanel
import com.carteltv.tv.ui.youtube.YouTubeNav
import com.carteltv.tv.ui.youtube.YouTubeSection
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Shell state shared by the top bar and the screens under it. */
object ShellChrome {
    var barHidden by mutableStateOf(false)
    var barFocused by mutableStateOf(false)

    /** Attached to the current section; however focus enters the bar, it lands here. */
    val barFocus = FocusRequester()

    /** Last focused content node; Down from the bar returns here. */
    var lastContentFocus: FocusRequester? = null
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
        ShellChrome.barHidden = true
        onDispose { ShellChrome.barHidden = false }
    }
}

/** The top bar: where its pill sits and how tall it is. */
private val BarTop = 18.dp
private val BarInset = 36.dp
private val BarHeight = 40.dp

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
    get() = if (barShown) BarTop + BarHeight + ThemeSpec.Space.sm else ThemeSpec.Safe.vertical

/**
 * What a screen adds to its left so its own [ThemeSpec.Space.margin] gutter lands on [ShellStart]. Zero while the bar
 * is hidden: a full-surface app (YouTube) lays out its own edges.
 */
internal val ShellInsetStart: Dp
    get() = if (ShellChrome.barHidden) 0.dp else ShellStart - ThemeSpec.Space.margin

/** Out of sight above its place but still composed and focusable, so Up reaches it. Takes no height while tucked. */
internal fun Modifier.tuckedAbove(tucked: Boolean): Modifier =
    layout { measurable, constraints ->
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
 * Sections that live on the Apps page, off the bar until visits earn them a title; voice and deep links reach
 * them regardless. While any of them is open and not promoted, Apps is the selected title.
 */
internal val OverflowTabs =
    listOf(AppSection.YOUTUBEMUSIC, AppSection.WEATHER, AppSection.SETUP)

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

private fun barItems(promoted: AppSection?): List<BarItem> {
    fun tab(section: AppSection) = BarItem(section.label, listOf(section))
    return listOfNotNull(
        tab(AppSection.SEARCH),
        tab(AppSection.HOME),
        tab(AppSection.LIVE),
        tab(AppSection.SPORTS),
        BarItem(R.string.nav_movies_tv, listOf(AppSection.MOVIES, AppSection.TV, AppSection.LIBRARY, AppSection.DISCOVER)),
        tab(AppSection.YOUTUBE),
        tab(AppSection.APPS),
        promoted?.let(::tab),
    )
}

/**
 * The top navigation: one glass pill holding the titles and the clock. A highlight slides to the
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
    val visits = remember(current) { AppPreferences.sectionVisits() }
    // Without profiles the bar's end button is Settings itself, so Settings never also earns a title.
    val promoted =
        remember(visits, hasProfiles) {
            promotedOverflow(if (hasProfiles) OverflowTabs else OverflowTabs - AppSection.SETUP, visits)
        }
    // With no profiles the end button is Settings, so Settings is current there rather than under Apps.
    val settingsButtonCurrent = !hasProfiles && navSlot(current) == AppSection.SETUP
    val slot = navSlot(current).let { if (it in OverflowTabs && it != promoted && !settingsButtonCurrent) AppSection.APPS else it }
    val items = remember(promoted) { barItems(promoted) }
    var hasFocus by remember { mutableStateOf(false) }
    // Set by Left or Right inside the bar: only then does landing on a folder open its panel.
    var browsing by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<AppSection?>(null) }
    var focusedTitle by remember { mutableStateOf<AppSection?>(null) }
    val spans = remember { mutableStateMapOf<AppSection, Pair<Float, Float>>() }
    var capsuleX by remember { mutableFloatStateOf(0f) }
    val go = { tab: AppSection ->
        AppPreferences.bumpSectionVisit(tab.name)
        open = null
        onGo(tab)
    }
    // A panel pick removes the focused row. A new section takes focus itself; staying put has to hand it back.
    val toPage = {
        ShellChrome.lastContentFocus?.tryFocus()
        open = null
    }
    val currentId = items.firstOrNull { slot in it.sections }?.id
    Column(
        modifier
            .fillMaxWidth()
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && (it.key == Key.DirectionLeft || it.key == Key.DirectionRight)) browsing = true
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
                    // Keeps the bar readable over artwork and over rows that scroll beneath it.
                    val fade = 72.dp.toPx()
                    drawRect(
                        Brush.verticalGradient(listOf(stage.copy(alpha = 0.85f), Color.Transparent), endY = fade),
                        size = Size(size.width, fade),
                    )
                }.padding(start = BarInset, top = BarTop, end = BarInset)
                .height(BarHeight)
                .glassPanel(CircleShape)
                .padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val target = spans[focusedTitle ?: open ?: currentId]
            val pillX = remember { Animatable(0f) }
            val pillW = remember { Animatable(0f) }
            LaunchedEffect(target) {
                val (x, w) = target ?: (0f to 0f)
                if (pillW.value == 0f || w == 0f) {
                    pillX.snapTo(x)
                    pillW.snapTo(w)
                } else {
                    launch { pillX.animateTo(x, ThemeSpec.Motion.tweenSlow()) }
                    pillW.animateTo(w, ThemeSpec.Motion.tweenSlow())
                }
            }
            val lit = focusedTitle != null
            val litFill = ThemeSemantics.accentFill
            val restFill = listOf(ThemeSemantics.signature.copy(alpha = 0.26f), ThemeSemantics.signature.copy(alpha = 0.10f))
            Row(
                Modifier
                    .onGloballyPositioned { capsuleX = it.positionInRoot().x }
                    .fillMaxHeight()
                    .drawBehind {
                        if (pillW.value > 0f) {
                            val h = 32.dp.toPx()
                            val topLeft = Offset(pillX.value, (size.height - h) / 2f)
                            val pill = Size(pillW.value, h)
                            val radius = CornerRadius(h / 2f)
                            if (lit) {
                                drawRoundRect(
                                    Brush.verticalGradient(
                                        litFill,
                                        startY = topLeft.y,
                                        endY = topLeft.y + h,
                                    ),
                                    topLeft,
                                    pill,
                                    radius,
                                )
                            } else {
                                drawRoundRect(
                                    Brush.verticalGradient(restFill, startY = topLeft.y, endY = topLeft.y + h),
                                    topLeft,
                                    pill,
                                    radius,
                                )
                            }
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { item ->
                    val id = item.id
                    // The Sports and YouTube titles drop their own pages the way a folder drops its sections.
                    val hasPanel =
                        item.sections.size > 1 ||
                            id == AppSection.YOUTUBE ||
                            (id == AppSection.SPORTS && SportsNav.leagues.isNotEmpty())
                    TopTitle(
                        label = stringResource(item.label),
                        icon = if (id == AppSection.SEARCH) navIcon(id) else null,
                        selected = id == currentId,
                        modifier =
                            Modifier
                                .then(if (id == currentId) Modifier.focusRequester(ShellChrome.barFocus) else Modifier)
                                .onGloballyPositioned {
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
            Spacer(Modifier.weight(1f))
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
            if (panel.id == AppSection.SPORTS) {
                SportsLeaguePanel(onBoard = slot == AppSection.SPORTS, modifier = panelModifier) {
                    if (slot == AppSection.SPORTS) toPage() else go(AppSection.SPORTS)
                }
            } else if (panel.id == AppSection.YOUTUBE) {
                YouTubePanel(onPage = slot == AppSection.YOUTUBE, modifier = panelModifier) {
                    if (slot == AppSection.YOUTUBE) toPage() else go(AppSection.YOUTUBE)
                }
            } else {
                // On a Movies, Shows or Discover page the folder's panel also carries that page's picks.
                val catalog =
                    CatalogNav.active?.takeIf {
                        slot in panel.sections && (slot == AppSection.MOVIES || slot == AppSection.TV || slot == AppSection.DISCOVER)
                    }
                val surprise = CatalogNav.surprise
                BarPanel(panelModifier) {
                    items(panel.sections, key = { it.name }) { tab ->
                        BarRow(stringResource(tab.label), navIcon(tab), selected = tab == slot) {
                            // From a title page the section's own row leads back to the section.
                            if (tab == slot && SectionNav.tabOf(Nav.current) != null) toPage() else go(tab)
                        }
                    }
                    if (catalog != null) catalogFilters(catalog, surprise) { toPage() }
                }
            }
        }
    }
}

/** One title in the capsule. The sliding highlight behind it is the indicator, so only its ink changes here. */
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
            else -> ThemeSemantics.textSecondary
        },
        ThemeSpec.Motion.tweenMid(),
        label = "topInk",
    )
    Box(
        modifier
            .onFocusChanged { onFocus(it.isFocused) }
            .semantics { contentDescription = label }
            .height(32.dp)
            .clickableNoIndication(interaction, onClick)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            PhosphorIcon(icon, ink, 16.dp)
        } else {
            Text(
                label,
                fontSize = ThemeSpec.Type.micro,
                fontFamily = ThemeSpec.Font.broadcast,
                fontWeight = if (focused || selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = ink,
                maxLines = 1,
                softWrap = false,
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
    val place = remember(AppPreferences.weatherLat, AppPreferences.weatherLon) { Place.current() }
    var temp by remember(place) { mutableStateOf<Double?>(null) }
    LaunchedEffect(place) {
        while (true) {
            // Shared and cached with Home and Weather, so this adds no request of its own while they are fresh.
            WeatherService.forecast(place.lat, place.lon)?.let { temp = it.now.tempC }
            delay(AppPreferences.weatherRefreshMin * 60_000L)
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
        horizontalArrangement = Arrangement.spacedBy(11.dp),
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
            ClockFormat.time(now.time, AppPreferences.clock24),
            fontSize = ThemeSpec.Type.micro,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.textEmphatic,
            style = figures,
            maxLines = 1,
            softWrap = false,
        )
        Box(
            Modifier
                .then(if (settingsCurrent) Modifier.focusRequester(ShellChrome.barFocus) else Modifier)
                .size(30.dp)
                .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact))
                .clip(CircleShape)
                .background(if (settingsCurrent) ThemeSemantics.accent else ThemeSemantics.textEmphatic.copy(alpha = 0.12f))
                .border(2.dp, if (focused) ThemeSemantics.focusRing else Color.Transparent, CircleShape)
                .semantics { contentDescription = label }
                .clickableNoIndication(interaction) {
                    if (hasProfiles) {
                        com.carteltv.tv.data.preferences.Profiles.pickerShown = true
                    } else {
                        onSettings()
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (hasProfiles) {
                Text(profile?.emoji ?: "", fontSize = ThemeSpec.Type.label)
            } else {
                PhosphorIcon(
                    navIcon(AppSection.SETUP),
                    if (settingsCurrent) ThemeSemantics.textInverse else ThemeSemantics.textEmphatic,
                    16.dp,
                )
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
            .heightIn(max = 420.dp)
            // The bar is outside the screen's blur source: the tint alone has to keep rows legible over artwork.
            .glassPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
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
            .width(24.dp)
            .height(1.dp)
            .background(ThemeSemantics.hairline),
    )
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
    if (CatalogNav.genres.isEmpty()) return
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

/** The Sports title's panel: every league on the board with its crest, then the league picker. */
@Composable
private fun SportsLeaguePanel(
    onBoard: Boolean,
    modifier: Modifier,
    onPick: () -> Unit,
) {
    BarPanel(modifier) {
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
        item(key = "rule") { BarRule() }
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
    onPage: Boolean,
    modifier: Modifier,
    onPick: () -> Unit,
) {
    val signedIn = remember { YouTubeSession.signedIn() }
    BarPanel(modifier) {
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
 * One panel row: icon and label in a capsule pill. The current entry rests on an accent pill; focus turns it
 * white and adds a ring, so the two never look alike when they sit on different rows.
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
    val pill by animateColorAsState(
        when {
            focused -> ThemeSemantics.textEmphatic
            selected -> ThemeSemantics.accent
            else -> Color.Transparent
        },
        spec,
        label = "barPill",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .semantics { contentDescription = label }
            .height(40.dp)
            .focusLift(scale)
            .clip(CircleShape)
            .background(pill)
            .focusRing(focused, CircleShape)
            .clickableNoIndication(interaction, onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        icon?.let { PhosphorIcon(it, ink, 18.dp) }
        // A crest keeps its own colours; it is the league's mark, not a glyph to tint.
        logo?.let { AsyncImage(model = it, contentDescription = null, modifier = Modifier.size(22.dp)) }
        Text(
            label,
            fontSize = ThemeSpec.Type.label,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Normal,
            color = ink,
            maxLines = 1,
            softWrap = false,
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

/** Which navigation bar title lights up for [tab]: the guide page is Live TV's, and every other section has a title of its own. */
internal fun navSlot(tab: AppSection): AppSection = if (tab == AppSection.GUIDE) AppSection.LIVE else tab

/**
 * The streaming services among [apps], most launched first: what the Apps page's Channels & Apps group and
 * Home's Streaming shelf are both built from. Hidden apps are left out here; a PIN stays each shelf's own gate.
 */
internal fun streamingApps(apps: List<LauncherApp>): List<LauncherApp> {
    val hidden = AppPreferences.hiddenApps()
    val launchCounts = AppPreferences.launchCounts()
    val favourites = AppPreferences.favouriteApps().withIndex().associate { it.value to it.index }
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
        AppSection.APPS -> R.drawable.ph_squares_four
        AppSection.LIVE -> R.drawable.ph_broadcast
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
        AppSection.SETUP -> R.drawable.ph_gear_six
    }
