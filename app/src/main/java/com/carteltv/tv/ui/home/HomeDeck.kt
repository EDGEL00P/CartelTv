package com.carteltv.tv.ui.home

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.carteltv.tv.R
import com.carteltv.tv.data.espn.EspnDateMapper
import com.carteltv.tv.data.espn.EspnScoreboardClient
import com.carteltv.tv.data.espn.GamePhotos
import com.carteltv.tv.data.espn.ScoreboardModel
import com.carteltv.tv.data.espn.SportsTimeZone
import com.carteltv.tv.data.events.Holiday
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.nav.AppSection
import com.carteltv.tv.nav.SectionNav
import com.carteltv.tv.ui.apps.AppFace
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.DeckBannerHeight
import com.carteltv.tv.ui.components.DeckBannerInset
import com.carteltv.tv.ui.components.DeckBannerTop
import com.carteltv.tv.ui.components.DeckButton
import com.carteltv.tv.ui.components.DeckCard
import com.carteltv.tv.ui.components.DeckRail
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.DeckStage
import com.carteltv.tv.ui.components.PageLoading
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableNoIndication
import com.carteltv.tv.ui.components.focusRing
import com.carteltv.tv.ui.components.hudFrame
import com.carteltv.tv.ui.hero.HolidayPane
import com.carteltv.tv.ui.live.ChannelLogo
import com.carteltv.tv.ui.nav.ShellChrome
import com.carteltv.tv.ui.sports.GameFace
import com.carteltv.tv.ui.sports.Matchup
import com.carteltv.tv.ui.sports.clockOf
import com.carteltv.tv.ui.sports.plateColors
import com.carteltv.tv.ui.sports.stateLabel
import com.carteltv.tv.ui.sports.teamColors
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

// Together the two widgets take what the longest matchup headline leaves free.
private val WeatherW = 232.dp

/** Home on the shared [DeckStage]: one rail per shelf, a matchup hero for games, holiday and weather top right. */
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
    modifier: Modifier = Modifier,
) {
    val resume = stringResource(R.string.catalog_resume)
    val watch = stringResource(R.string.home_watch_now)
    val open = stringResource(R.string.settings_open)
    val options = stringResource(R.string.home_game_options)
    val apps = stringResource(R.string.nav_apps)
    val shielded = remember { AppPreferences.spoilerShield }
    val away = ThemeSemantics.cornerRed
    val home = ThemeSemantics.cornerBlue

    @Composable
    fun card(
        shelf: Shelf,
        entry: ShelfEntry,
    ): DeckCard {
        val game = entry as? ShelfEntry.Game
        val shown = entry as? ShelfEntry.Card
        val headline: (@Composable () -> Unit)? =
            game?.let { g ->
                {
                    Matchup(
                        eyebrow =
                            listOfNotNull(g.league, gameStatus(g.score, nowMs), g.score.network.takeIf { g.score.state != "post" })
                                .filter { it.isNotBlank() }
                                .joinToString(" · "),
                        score = AnnotatedString(scoreLine(g.score, shielded, " – ")),
                        game = g.score,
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
                    is ShelfEntry.Channel -> entry.stream.name.takeIf { it != entry.title }
                    is ShelfEntry.Game -> gameStatus(entry.score, nowMs)
                    else -> null
                },
            art = shown?.art,
            // A game stands on a real photograph of its teams or its ground, fetched once it is picked.
            backdrop = shown?.backdrop ?: shown?.art ?: game?.let { GamePhotos.cached(it.score, stills = !shielded) },
            loadBackdrop = game?.let { g -> { GamePhotos.forGame(g.score, stills = !shielded) } },
            progress = shown?.progress ?: (entry as? ShelfEntry.Channel)?.onNow?.progress ?: 0f,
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
            val shape =
                when {
                    shelf.face == ShelfFace.SERVICE -> DeckShape.TILE
                    shelf.face == ShelfFace.CARD && shelf.key != "yt-trending" -> DeckShape.POSTER
                    else -> DeckShape.WIDE
                }
            DeckRail(shelf.key, shelf.title, shape, shelf.entries.map { card(shelf, it) })
        }

    // The holiday pane reaches further in than the weather alone, so the hero gives it room.
    val heroWidth = if (holidays.isNotEmpty()) 420.dp else 520.dp
    val widgets: @Composable BoxScope.(FocusRequester) -> Unit = { downTo ->
        // One banner across the top: the game panel (drawn by the stage), the holidays, then the weather.
        val banner =
            Modifier
                .padding(start = DeckBannerInset, top = DeckBannerTop, end = DeckBannerInset)
                .fillMaxWidth()
                .height(DeckBannerHeight)
        Row(banner.clip(RoundedCornerShape(ThemeSpec.Glass.panelRadius))) {
            Spacer(Modifier.width(heroWidth))
            Box(Modifier.weight(1f).fillMaxHeight()) { HolidayPane(holidays, zone, downTo, onHolidays, Modifier.fillMaxSize()) }
            weather?.let { WeatherPane(it, downTo, Modifier.width(WeatherW).fillMaxHeight()) }
        }
        Box(banner.hudFrame(ThemeSemantics.accent))
    }

    if (rails.none { it.cards.isNotEmpty() }) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (settled) {
                DeckButton(apps, primary = true, modifier = Modifier.focusRequester(heroFocus), onClick = onEmpty)
                LaunchedEffect(entryEnabled) {
                    ShellChrome.lastContentFocus = heroFocus
                    if (entryEnabled && !ShellChrome.barFocused) heroFocus.awaitFocus()
                }
            } else {
                PageLoading()
            }
            widgets(heroFocus)
        }
        return
    }
    DeckStage(rails, "home", heroFocus, modifier, entryEnabled, resetTick, heroWidth = heroWidth, bannered = true, overlay = widgets)
}

// ─────────────────────────── weather ───────────────────────────

/** The weather, large, at the end of the top right widgets. OK opens the Weather page. */
@Composable
private fun WeatherPane(
    weather: WeatherNow,
    downTo: FocusRequester,
    modifier: Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    WeatherWidget(
        weather,
        focused,
        modifier
            .focusProperties { down = downTo }
            .focusRing(focused)
            .clickableNoIndication(interaction) { SectionNav.go(AppSection.WEATHER) },
    )
}

// ─────────────────────────── card faces ───────────────────────────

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
                GameFace(s.abbrB ?: "?", s.logoB, s.abbrA ?: "?", s.logoA, teamColors(s), AnnotatedString(scoreLine(s, shielded, "–")))
            }
        }

        is ShelfEntry.Channel -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ChannelLogo(entry.stream, 56.dp) }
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
        s.state == "pre" -> clockOf(s.startMs)
        shielded -> "${ScoreboardModel.HIDDEN}$dash${ScoreboardModel.HIDDEN}"
        else -> "${s.scoreB ?: "0"}$dash${s.scoreA ?: "0"}"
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
    return EspnDateMapper.label(offset.coerceAtLeast(0), zone, nowMs).uppercase()
}
