package com.carteltv.tv.ui.home

import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Carousel
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.rememberCarouselState
import com.carteltv.tv.R
import com.carteltv.tv.data.espn.EspnDateMapper
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.espn.GamePhotos
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.espn.ScoreboardModel
import com.carteltv.tv.data.espn.SportsTimeZone
import com.carteltv.tv.data.events.Holiday
import com.carteltv.tv.data.weather.Sky
import com.carteltv.tv.data.weather.WeatherUnits
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.nav.AppSection
import com.carteltv.tv.nav.SectionNav
import com.carteltv.tv.ui.components.AppFace
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.DeckBannerHeight
import com.carteltv.tv.ui.components.DeckBannerTop
import com.carteltv.tv.ui.components.deckBannerHeight
import com.carteltv.tv.ui.components.DeckButton
import com.carteltv.tv.ui.components.DeckCard
import com.carteltv.tv.ui.components.DeckRail
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.DeckStage
import com.carteltv.tv.ui.components.FocusAudit
import com.carteltv.tv.ui.components.LocalDeckSelection
import com.carteltv.tv.ui.components.PageLoading
import com.carteltv.tv.ui.components.TABULAR
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.focusRing
import com.carteltv.tv.ui.components.rememberClock
import com.carteltv.tv.ui.hero.HolidayBackdrop
import com.carteltv.tv.ui.hero.holidayDate
import com.carteltv.tv.ui.hero.holidayTime
import com.carteltv.tv.ui.hero.rememberTickingNowMs
import com.carteltv.tv.ui.live.NameLogo
import com.carteltv.tv.ui.nav.LocalScreenIdle
import com.carteltv.tv.ui.nav.ShellStart
import com.carteltv.tv.ui.nav.ShellChrome
import com.carteltv.tv.ui.nav.barShown
import com.carteltv.tv.ui.sports.GameFace
import com.carteltv.tv.ui.sports.Matchup
import com.carteltv.tv.ui.sports.clockOf
import com.carteltv.tv.ui.sports.currentInnings
import com.carteltv.tv.ui.sports.plateColors
import com.carteltv.tv.ui.sports.stateLabel
import com.carteltv.tv.ui.sports.teamColors
import com.carteltv.tv.ui.theme.AmbienceStyle
import com.carteltv.tv.ui.theme.LocalSeasonalTheme
import com.carteltv.tv.ui.theme.SeasonalTheme
import com.carteltv.tv.ui.theme.ThemeAccessibility
import com.carteltv.tv.ui.theme.ThemeAmbience
import com.carteltv.tv.ui.theme.ThemeManager
import com.carteltv.tv.ui.theme.ThemeScheduler
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.floatingPane
import com.carteltv.tv.ui.theme.specularTopEdge
import com.carteltv.tv.ui.theme.holidayWash
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import androidx.tv.material3.Text as TvText

/** How long a banner slide holds: long enough that the banner turns rarely while the scene animates over it. */
private const val SLIDE_MS = 30_000L

/** How long a banner art load waits for the viewer to settle, so turning a rail doesn't fetch every card. */
private const val SETTLE_MS = 350L

/** The copy row under the banner: every word on Home's hero band lives here, nothing on the photo. */
private val CopyRow = 100.dp

/** The band grows by this much, so the first rail stays unclipped under banner + copy row, and the holiday
 *  plate's label, name and stacked countdown all fit without the unit line being cut. */
private val HeroCopyExtra = 56.dp

/** The photo's height at the design type: the banner's, less the copy row that sits under it. */
private val PhotoDesign = DeckBannerHeight + HeroCopyExtra - CopyRow

/** The share of that height the photo keeps at any text setting: the hero's copy may take the rest, never the picture. */
private const val PhotoFloorShare = 0.75f

private val PhotoFloor = PhotoDesign * PhotoFloorShare

/**
 * The banner: full TV width, from under the nav to the copy row. It gives height up as the hero's copy grows, down to
 * [PhotoFloor] only: past that the band's growth is paid by the shelves, so a large text setting never costs the viewer
 * the picture. (Without the floor, 120% type under a 1.3 system font left the photo about a quarter of its height.)
 */
@Composable
private fun bannerHeight() = maxOf(PhotoFloor, deckBannerHeight() + bannerExtra() - CopyRow)

/** The plate's tallest reading, in dp at the viewer's setting: the label, a two-line name, the gap and the
 *  countdown's figure over its unit, plus the plate's own padding and its foot inset. The type tokens already
 *  carry the app's text dial and the density carries the system font scale, so the sum moves with both. */
@Composable
private fun plateCopyHeight(): Dp {
    val fontScale = LocalDensity.current.fontScale
    fun line(
        type: TextUnit,
        factor: Float,
    ): Dp = (type.value * fontScale * factor).dp
    return line(ThemeSpec.Type.meta, 1.2f) +
        line(ThemeSpec.Type.display, 1.1f) * 2 +
        ThemeSpec.Space.xs +
        line(ThemeSpec.Type.titleL, 1f) +
        line(ThemeSpec.Type.meta, 1f) +
        ThemeSpec.Space.md * 2 +
        ThemeSpec.Space.sm
}

/** How far the band grows past [HeroCopyExtra]: enough that the plate's reading fits whole, rather than the
 *  countdown being cut off by the plate's foot at a large text setting. */
@Composable
private fun bannerExtra(): Dp = maxOf(HeroCopyExtra, plateCopyHeight() - deckBannerHeight() + CopyRow)

/** How far above its foot the band fades into the ground below it. */
private val BandFade = 28.dp

private val OkKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

private sealed interface HeroSlide {
    data object Today : HeroSlide

    data class Holiday(
        val holiday: com.carteltv.tv.data.events.Holiday,
    ) : HeroSlide

    data object Weather : HeroSlide
}

/** Home on the shared [DeckStage]: one rail per shelf, a matchup hero for games, holiday and weather top right. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun HomeDeck(
    shelves: List<Shelf>,
    weather: WeatherNow?,
    holidays: List<Holiday>,
    onHolidays: () -> Unit,
    zone: ZoneId,
    settled: Boolean,
    nowMs: Long,
    heroFocus: FocusRequester,
    entryEnabled: Boolean,
    resetTick: Int,
    onGameOptions: (String, EspnScoreboardClient.Score) -> Unit,
    onEmpty: () -> Unit,
    /** A reduced launch: the deck is the app list, so the empty pane offers no Apps folder to open. */
    reduced: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val resume = stringResource(R.string.catalog_resume)
    val watch = stringResource(R.string.home_watch_now)
    val open = stringResource(R.string.settings_open)
    val options = stringResource(R.string.home_game_options)
    val apps = stringResource(R.string.nav_apps)
    val shielded = remember { AppPreferences.player.spoilerShield }
    val away = ThemeSemantics.cornerRed
    val home = ThemeSemantics.cornerBlue

    @Composable
    fun card(entry: ShelfEntry): DeckCard {
        val game = entry as? ShelfEntry.Game
        val shown = entry as? ShelfEntry.Card
        val headline: (@Composable () -> Unit)? =
            game?.let { g ->
                {
                    val inPlay = g.score.state == "in"
                    Matchup(
                        // The caps line is a real state only; league, network and kickoff are facts below it.
                        eyebrow = if (inPlay) stateLabel(g.score, nowMs) else "",
                        score = AnnotatedString(scoreLine(g.score, shielded, " – ")),
                        game = g.score,
                        facts =
                            listOfNotNull(
                                LeagueCatalog.displayName(g.league),
                                gameStatus(g.score, nowMs).takeIf { !inPlay },
                                g.score.network.takeIf { g.score.state != "post" },
                            ).filter { it.isNotBlank() }
                                .joinToString(" · "),
                    )
                }
            }
        val live = game?.score?.state == "in"
        val gameOptions: (() -> Unit)? = game?.let { g -> { onGameOptions(g.league, g.score) } }
        val face: (@Composable BoxScope.(Boolean) -> Unit)? =
            if (shown != null) null else { _ -> EntryFace(entry, shielded) }
        return DeckCard(
            key = entry.key,
            title = entry.title,
            onClick = entry.onClick,
            subtitle =
                when (entry) {
                    is ShelfEntry.Card -> entry.subtitle
                    is ShelfEntry.Channel -> GuideModel.displayName(entry.stream.name).takeIf { it != entry.title }
                    is ShelfEntry.Game -> gameStatus(entry.score, nowMs)
                    else -> null
                },
            art = shown?.art,
            // The catalogue's own words for the title, or the provider's plot fetched once the card is picked. Without
            // them the hero has no synopsis to draw at all.
            description = shown?.overview,
            loadDescription = shown?.loadOverview,
            // A game stands on a real photograph of its teams or its ground, fetched once it is picked.
            backdrop = shown?.backdrop ?: shown?.art ?: game?.let { GamePhotos.cached(it.score, stills = !shielded) },
            loadBackdrop = game?.let { g -> { GamePhotos.forGame(g.score, stills = !shielded) } },
            progress = shown?.progress ?: (entry as? ShelfEntry.Channel)?.onNow?.progressAt(nowMs) ?: 0f,
            menu = entry.menu,
            primaryLabel =
                when {
                    live -> watch
                    game != null -> options
                    shown != null && shown.progress > 0f -> resume
                    shown?.plays == true || entry is ShelfEntry.Channel -> watch
                    else -> open
                },
            onPrimary = game?.let { entry.onClick },
            secondaryLabel = if (live) options else null,
            onSecondary = gameOptions,
            wash =
                game?.score?.let {
                    plateColors(it.colorB, it.altColorB, away).outer to plateColors(it.colorA, it.altColorA, home).outer
                },
            headline = headline,
            face = face,
        )
    }

    val rails =
        shelves.map { shelf ->
            DeckRail(shelf.key, shelf.title, shelf.shape, shelf.entries.map { card(it) })
        }

    // The AIO is one composed object, not a slideshow competing with the selected title: a compact glass
    // almanac on the right of the photograph, carrying the date, the next holiday and the weather at once.
    val heroWidth = ThemeSpec.Layout.heroWidth
    val widgets: @Composable BoxScope.(FocusRequester) -> Unit = {
        // The banner: the focused card's own artwork, or the season's photograph when the card has none.
        // The almanac floats over it, so the picture is never quarantined behind a black plate.
        val selection = LocalDeckSelection.current
        // The photograph runs behind the copy row as well: the title is part of the cover, not a
        // caption on a black strip under it. The scrim under the text is the only separation.
        val banner =
            Modifier
                .padding(top = DeckBannerTop)
                .fillMaxWidth()
                .height(bannerHeight() + CopyRow)
        Box(banner) {
            if (selection != null) {
                BannerArt(selection, Modifier.fillMaxSize())
            } else {
                ThemeAmbience(LocalSeasonalTheme.current, Modifier.fillMaxSize(), style = AmbienceStyle.PHOTO)
                HeroScrim()
            }
            HomeAioWidget(
                holidays.firstOrNull(),
                weather,
                zone,
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = ThemeSpec.Safe.horizontal, bottom = ThemeSpec.Space.md),
            )
        }
        // Under the band the stage is ground, not a second, blurred copy of the band's picture: the copy row and
        // the shelves stand on it, as on every other deck's hero foot.
        val ground = ThemeSemantics.stage.copy(alpha = 0.9f)
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = DeckBannerTop + bannerHeight() + CopyRow - BandFade)
                .drawBehind {
                    val brush =
                        Brush.verticalGradient(0f to Color.Transparent, BandFade.toPx() / size.height to ground, 1f to ground)
                    drawRect(brush)
                },
        )
        // The copy row: the deck's compact hero holds the strip (DeckStage draws it left); the widget's
        // own reading lives on the photo above it, so nothing on the band is separated from its surface.
        Box(
            Modifier
                .padding(top = DeckBannerTop + bannerHeight())
                .fillMaxWidth()
                .height(CopyRow),
        )
    }

    if (rails.none { it.cards.isNotEmpty() }) {
        Box(modifier.fillMaxSize()) {
            // Nothing owns heroFocus until the empty state's first action composes, so the banner's Down is
            // cancelled until then rather than pointed at an unattached requester, which would swallow the key.
            widgets(if (settled) heroFocus else FocusRequester.Cancel)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (settled) {
                    // Say what is missing and offer the two ways forward, instead of one unexplained "Apps"
                    // button on the hero's photograph: Settings fixes an empty or unreachable provider, Apps
                    // is what a viewer without a provider actually wants.
                    Column(
                        Modifier
                            .widthIn(max = 520.dp)
                            .floatingPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                            .padding(ThemeSpec.Space.xl),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
                    ) {
                        TvText(
                            stringResource(R.string.home_empty_title),
                            fontSize = ThemeSpec.Type.title,
                            fontFamily = ThemeSpec.Font.display,
                            fontWeight = FontWeight.Bold,
                            color = ThemeSemantics.textEmphatic,
                            textAlign = TextAlign.Center,
                        )
                        TvText(
                            stringResource(R.string.home_empty_hint),
                            fontSize = ThemeSpec.Type.meta,
                            lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.meta, 1.35f),
                            color = ThemeSemantics.textSecondary,
                            textAlign = TextAlign.Center,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                            DeckButton(
                                stringResource(R.string.home_empty_settings),
                                primary = true,
                                modifier = Modifier.focusRequester(heroFocus),
                            ) { SectionNav.go(AppSection.SETUP) }
                            if (!reduced) DeckButton(apps, primary = false, modifier = Modifier, onClick = onEmpty)
                        }
                    }
                    LaunchedEffect(entryEnabled) {
                        ShellChrome.lastContentFocus = heroFocus
                        if (entryEnabled && !ShellChrome.barFocused) heroFocus.awaitFocus()
                    }
                } else {
                    PageLoading()
                }
            }
        }
        return
    }
    DeckStage(
        rails,
        "home",
        heroFocus,
        modifier,
        entryEnabled,
        resetTick,
        heroWidth = heroWidth,
        heroCopyRow = bannerExtra(),
        overlay = widgets,
    )
}

/**
 * The all-in-one almanac: the date is the headline, the next holiday and current weather are the two
 * facts beneath it. A single translucent pane keeps the picture intact and gives the eye one place to
 * land, instead of a slideshow of opaque plates.
 */
@Composable
private fun HomeAioWidget(
    next: Holiday?,
    weather: WeatherNow?,
    zone: ZoneId,
    modifier: Modifier = Modifier,
) {
    val now = rememberClock(60_000L)
    val today = remember(now, zone) { Instant.ofEpochMilli(now.time).atZone(zone).toLocalDate() }
    val locale = LocalConfiguration.current.locales[0]
    val weekday = remember(today, locale) { today.format(DateTimeFormatter.ofPattern("EEEE", locale)) }
    val month = remember(today, locale) { today.format(DateTimeFormatter.ofPattern("MMMM", locale)) }
    val day = today.dayOfMonth.toString().padStart(2, '0')
    val shape = RoundedCornerShape(ThemeSpec.Card.cornerLg)
    Column(
        modifier
            // A cover footer, not a floating tile: the almanac reads across three micro-columns like a
            // magazine's contents strip, leaving the photograph's centre open.
            .width(ThemeSpec.Layout.heroWidth * 0.88f)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        ThemeSemantics.stage.copy(alpha = 0.82f),
                        ThemeSemantics.stage.copy(alpha = 0.62f),
                    ),
                ),
            ).border(ThemeSpec.Focus.idleWidth, ThemeSemantics.onMedia.copy(alpha = 0.22f), shape)
            .specularTopEdge()
            .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Date: the cover's issue line.
            Column(Modifier.weight(0.98f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                HeroOverline(weekday)
                Row(verticalAlignment = Alignment.Bottom) {
                    TvText(
                        day,
                        fontSize = ThemeSpec.Type.between(42f),
                        lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.between(42f), 0.86f),
                        fontFamily = ThemeSpec.Font.display,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = ThemeSpec.Type.trackHeadline,
                        color = ThemeSemantics.onMedia,
                        style = TextStyle(shadow = ThemeSemantics.onMediaShadow, fontFeatureSettings = TABULAR),
                        maxLines = 1,
                    )
                    Column(
                        Modifier.padding(start = ThemeSpec.Space.sm, bottom = ThemeSpec.Space.xs),
                        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
                    ) {
                        TvText(
                            month,
                            fontSize = ThemeSpec.Type.title,
                            lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.title, 1f),
                            fontFamily = ThemeSpec.Font.broadcast,
                            fontWeight = FontWeight.SemiBold,
                            color = ThemeSemantics.onMedia,
                            style = TextStyle(shadow = ThemeSemantics.onMediaShadow),
                            maxLines = 1,
                        )
                        TvText(
                            today.year.toString(),
                            fontSize = ThemeSpec.Type.micro,
                            fontFamily = ThemeSpec.Font.broadcast,
                            fontWeight = FontWeight.Medium,
                            color = ThemeSemantics.onMediaMuted,
                            style = TextStyle(shadow = ThemeSemantics.onMediaShadow, fontFeatureSettings = TABULAR),
                            maxLines = 1,
                        )
                    }
                }
            }
            next?.let {
                CoverRule()
                val days = ChronoUnit.DAYS.between(today, it.date).toInt()
                Column(Modifier.weight(1.02f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                    TvText(
                        stringResource(R.string.home_up_next),
                        fontSize = ThemeSpec.Type.micro,
                        fontFamily = ThemeSpec.Font.broadcast,
                        fontWeight = FontWeight.Bold,
                        color = ThemeSemantics.accent,
                        maxLines = 1,
                    )
                    TvText(
                        it.name,
                        fontSize = ThemeSpec.Type.meta,
                        fontFamily = ThemeSpec.Font.broadcast,
                        fontWeight = FontWeight.SemiBold,
                        color = ThemeSemantics.onMedia,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                        if (days > 0) {
                            TvText(
                                days.toString(),
                                fontSize = ThemeSpec.Type.titleL,
                                lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.titleL, 0.86f),
                                fontFamily = ThemeSpec.Font.display,
                                fontWeight = FontWeight.Bold,
                                color = ThemeSemantics.onMedia,
                                style = TextStyle(shadow = ThemeSemantics.onMediaShadow, fontFeatureSettings = TABULAR),
                                maxLines = 1,
                            )
                            TvText(
                                stringResource(if (days == 1) R.string.home_unit_day else R.string.home_unit_days),
                                fontSize = ThemeSpec.Type.micro,
                                fontFamily = ThemeSpec.Font.broadcast,
                                fontWeight = FontWeight.Medium,
                                color = ThemeSemantics.onMediaMuted,
                                modifier = Modifier.padding(bottom = ThemeSpec.Space.xs),
                                maxLines = 1,
                            )
                        } else {
                            TvText(
                                stringResource(R.string.weather_now),
                                fontSize = ThemeSpec.Type.meta,
                                fontFamily = ThemeSpec.Font.broadcast,
                                fontWeight = FontWeight.Bold,
                                color = ThemeSemantics.accent,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            weather?.let { w ->
                CoverRule()
                Column(Modifier.weight(0.78f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                    TvText(
                        WeatherUnits.temp(w.tempC),
                        fontSize = ThemeSpec.Type.between(28f),
                        lineHeight = ThemeSpec.Type.leading(ThemeSpec.Type.between(28f), 1f),
                        fontFamily = ThemeSpec.Font.display,
                        fontWeight = FontWeight.SemiBold,
                        color = ThemeSemantics.onMedia,
                        style = TextStyle(shadow = ThemeSemantics.onMediaShadow, fontFeatureSettings = TABULAR),
                        maxLines = 1,
                    )
                    TvText(
                        stringResource(
                            if (Sky.describeRes(w.code) == R.string.weather_sky_unknown) w.sky.labelRes else Sky.describeRes(w.code),
                        ),
                        fontSize = ThemeSpec.Type.micro,
                        fontFamily = ThemeSpec.Font.broadcast,
                        fontWeight = FontWeight.Medium,
                        color = ThemeSemantics.onMediaMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val high = w.highC
                    val low = w.lowC
                    if (high != null && low != null) {
                        TvText(
                            stringResource(R.string.home_weather_high_low, WeatherUnits.temp(high), WeatherUnits.temp(low)),
                            fontSize = ThemeSpec.Type.micro,
                            fontFamily = ThemeSpec.Font.broadcast,
                            fontWeight = FontWeight.Medium,
                            color = ThemeSemantics.onMediaMuted,
                            style = TextStyle(fontFeatureSettings = TABULAR),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** The hairline between the almanac's micro-columns; it runs most of the plate's height, not the whole of it. */
@Composable
private fun CoverRule() {
    Box(
        Modifier
            .padding(horizontal = ThemeSpec.Space.md)
            .width(ThemeSpec.Space.hair)
            .height(54.dp)
            .background(ThemeSemantics.onMedia.copy(alpha = 0.20f)),
    )
}

/** The focused card's artwork full bleed, held while the next loads - the banner never flashes bare. */
@Composable
private fun BannerArt(
    card: DeckCard,
    modifier: Modifier,
) {
    var failed by remember(card.key) { mutableStateOf(false) }
    val find by rememberUpdatedState(card.loadBackdrop)
    val held = card.backdrop ?: card.art
    val settled by produceState(held, card.key) {
        value = held
        if (value == null) {
            delay(SETTLE_MS)
            value =
                find?.let { load ->
                    try {
                        load()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: java.io.IOException) {
                        null
                    }
                }
        }
    }
    Crossfade(settled, modifier, animationSpec = tween(ThemeSpec.Motion.DUR_SLOW), label = "bannerArt") { url ->
        Box(Modifier.fillMaxSize()) {
            // The season is the floor under every card. A focused title with no art, a slow feed or a
            // failed request therefore lands on a photograph instead of a black rectangle.
            ThemeAmbience(LocalSeasonalTheme.current, Modifier.fillMaxSize(), style = AmbienceStyle.PHOTO)
            if (url != null && !failed) {
                CardArtwork(url, "", Modifier.fillMaxSize(), onFailed = { failed = true })
            }
            HeroScrim()
        }
    }
}

/** What fills a card that is not a picture. The shelf writes the caption and the progress bar. */
@Composable
private fun EntryFace(
    entry: ShelfEntry,
    shielded: Boolean,
) {
    when (entry) {
        is ShelfEntry.Card -> {
            CardArtwork(entry.art, entry.title, Modifier.fillMaxSize())
        }

        is ShelfEntry.Game -> {
            entry.score.let { s ->
                val card = s.copy(scoreB = s.scoreB?.let(::currentInnings), scoreA = s.scoreA?.let(::currentInnings))
                GameFace(s.abbrB ?: "?", s.logoB, s.abbrA ?: "?", s.logoA, teamColors(s), AnnotatedString(scoreLine(card, shielded, "–")))
            }
        }

        is ShelfEntry.Channel -> {
            // The card is the logo's panel: a second plate inside it shrank the mark to a stamp, and a square box shrank
            // wide wordmarks the same way.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val inset = ThemeSpec.Space.xl * 2
                NameLogo(
                    entry.stream.name,
                    DpSize(DeckShape.WIDE.width.dp - inset, DeckShape.WIDE.height.dp - inset),
                    entry.stream.icon,
                    plain = true,
                )
            }
        }

        is ShelfEntry.App -> {
            AppFace(entry.app)
        }
    }
}

/** The start time before a game, then the score, hidden while the spoiler shield is on. */
private fun scoreLine(
    s: EspnScoreboardClient.Score,
    shielded: Boolean,
    dash: String,
): String =
    when {
        s.state == "pre" -> {
            clockOf(s.startMs)
        }

        shielded -> {
            "${ScoreboardModel.HIDDEN}$dash${ScoreboardModel.HIDDEN}"
        }

        // As in ScoreboardModel: a fight keeps no running score, so no posted score reads as a dash,
        // never "0 - 0"; a regular game counts from 0.
        else -> {
            val scored =
                s.scoreA != null || s.scoreB != null ||
                    (!s.calledOff && s.leaguePath?.let { LeagueCatalog.sportOf(it) } != LeagueCatalog.Sport.FIGHTING)
            if (scored) "${s.scoreB ?: "0"}$dash${s.scoreA ?: "0"}" else dash
        }
    }

/** [stateLabel], except before kickoff: [scoreLine] already shows the clock, so this names the day until the last hour. */
@Composable
private fun gameStatus(
    s: EspnScoreboardClient.Score,
    nowMs: Long,
): String {
    if (s.state != "pre" || s.startMs <= 0L || s.startMs - nowMs in 0..(60 * 60_000L)) return stateLabel(s, nowMs)
    val zone = SportsTimeZone.live
    val day = Instant.ofEpochMilli(s.startMs).atZone(zone).toLocalDate()
    val offset = ChronoUnit.DAYS.between(EspnDateMapper.window(zone, 0, nowMs).date, day).toInt()
    return EspnDateMapper.label(offset.coerceAtLeast(0), zone, nowMs)
}
