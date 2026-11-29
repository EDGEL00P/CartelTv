package com.carteltv.tv.ui.catalog

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.discovery.Classifications
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.trakt.TraktAuth
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.ui.components.AutoSizeText
import com.carteltv.tv.ui.components.DeckCard
import com.carteltv.tv.ui.components.DeckLead
import com.carteltv.tv.ui.components.DeckRail
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.DeckStage
import com.carteltv.tv.ui.components.StagedScreen
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.clickableNoIndication
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.controlSurface

@Composable
fun RatingBadge(cert: Classifications.Rating) {
    Row(
        Modifier
            .clip(RoundedCornerShape(ThemeSpec.Card.pill))
            .border(1.dp, ThemeSemantics.accent.copy(alpha = 0.5f), RoundedCornerShape(ThemeSpec.Card.pill))
            .padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        Text(cert.code, fontSize = ThemeSpec.Type.label, fontWeight = FontWeight.Bold, color = ThemeSemantics.textEmphatic, maxLines = 1)
        Text(
            cert.board,
            fontSize = ThemeSpec.Type.label,
            color = ThemeSemantics.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The provider movie page, on the shared deck stage. */
@Composable
fun MovieDetailScreen(
    streamId: Long,
    title: String,
    ext: String?,
    icon: String?,
    rating: String?,
) {
    val client = ProviderSession.current
    var info by remember(streamId) { mutableStateOf<XtreamClient.VodInfo?>(null) }
    // Null while the description loads, then whether its request failed: a failure must not read as still loading.
    var infoFailed by remember(streamId) { mutableStateOf<Boolean?>(null) }
    var infoRetryTick by remember(streamId) { mutableIntStateOf(0) }
    val ref = "movie:$streamId"
    var saved by remember(ref) { mutableStateOf(AppPreferences.inLibrary(ref)) }
    var cert by remember(title) { mutableStateOf<Classifications.Rating?>(null) }
    LaunchedEffect(title, info?.releasedate) {
        cert = Classifications.forTitle("movie", title, info?.releasedate?.take(4))
    }
    LaunchedEffect(streamId, infoRetryTick) {
        infoFailed = null
        val result = suspendRunCatching { client?.vodInfo(streamId) }
        info = result.getOrNull()
        infoFailed = result.isFailure
    }

    val play =
        LeadAction(stringResource(R.string.catalog_play)) {
            val c = ProviderSession.current ?: return@LeadAction
            // A page opened from the library has no listing row, so the file type comes from the title's own details.
            val url = c.movieUrl(streamId, ext ?: info?.containerExtension)
            AppPreferences.addRecent(ref, title, url)
            Nav.push(Route.Player(url, title, ref))
        }
    val save =
        LeadAction(stringResource(if (saved) R.string.detail_saved else R.string.detail_save)) {
            saved =
                AppPreferences.toggleLibrary(
                    AppPreferences.LibraryEntry(
                        id = ref,
                        type = "movie",
                        name = title,
                        poster = icon.orEmpty(),
                        year = info?.releasedate?.take(4).orEmpty(),
                        rating = rating.orEmpty(),
                    ),
                )
        }
    val retry =
        if (infoFailed == true) LeadAction(stringResource(R.string.catalog_retry)) { infoRetryTick++ } else null
    val watched = if (TraktAuth.isMovieWatched(title)) stringResource(R.string.detail_watched) else null
    val cast = info?.cast?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.detail_starring, it) }
    val director = info?.director?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.detail_directed_by, it) }

    TitleStage(
        zone = ref,
        lead =
            titleLead(
                backdrop = icon,
                eyebrow = stringResource(R.string.detail_movie_kind),
                title = title,
                facts =
                    listOf(
                        info?.releasedate?.take(4),
                        info?.duration,
                        rating?.takeIf { it.isNotBlank() && it != "0" }?.let { "★ $it" },
                        cert?.code,
                        info?.genre,
                        watched,
                    ),
                synopsis =
                    info?.plot ?: when (infoFailed) {
                        null -> stringResource(R.string.detail_loading_description)
                        true -> stringResource(R.string.detail_description_failed)
                        else -> ""
                    },
                // Director first: a long cast list is what gets cut off.
                credits = listOfNotNull(director, cast).joinToString("  ·  "),
                actions = listOfNotNull(play, save, retry),
            ),
    )
}

/** The provider series page: the same head, with the chosen season's episodes as its rail. */
@Composable
fun SeriesDetailScreen(
    seriesId: Long,
    name: String,
    cover: String?,
    plot: String?,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val client = ProviderSession.current
    var seasons by remember(seriesId) { mutableStateOf<Map<Int, List<XtreamClient.Episode>>>(emptyMap()) }
    // Null while the episode list loads, then whether its request failed: a failure must not read as a series with no seasons.
    var seasonsFailed by remember(seriesId) { mutableStateOf<Boolean?>(null) }
    var seasonsRetryTick by remember(seriesId) { mutableIntStateOf(0) }
    var season by rememberSaveable(seriesId) { mutableIntStateOf(1) }
    val ref = "series:$seriesId"
    var saved by remember(ref) { mutableStateOf(AppPreferences.inLibrary(ref)) }
    var cert by remember(name) { mutableStateOf<Classifications.Rating?>(null) }
    LaunchedEffect(name) { cert = Classifications.forTitle("tv", name) }

    LaunchedEffect(seriesId, seasonsRetryTick) {
        seasonsFailed = null
        val result = suspendRunCatching { client?.seriesEpisodes(seriesId) }
        seasons = result.getOrNull() ?: emptyMap()
        seasonsFailed = result.isFailure
        if (seasons.isNotEmpty() && season !in seasons) season = seasons.keys.min()
    }

    val episodes = seasons[season].orEmpty()
    val playEpisode: (XtreamClient.Episode) -> Unit = { ep ->
        ProviderSession.current?.let { c ->
            val url = c.episodeUrl(ep.id, ep.ext)
            AppPreferences.addRecent(ref, "$name S${season}E${ep.episodeNum}: ${ep.title}", url)
            Nav.push(Route.Player(url, "$name S$season E${ep.episodeNum}", "$ref/${ep.id}"))
        }
    }

    val play =
        episodes.takeIf { it.isNotEmpty() }?.let { list ->
            LeadAction(stringResource(R.string.catalog_play)) {
                playEpisode(list.firstOrNull { !TraktAuth.isEpisodeWatched(name, season, it.episodeNum) } ?: list.first())
            }
        }
    val retry =
        if (seasonsFailed == true) LeadAction(stringResource(R.string.catalog_retry)) { seasonsRetryTick++ } else null
    val save =
        LeadAction(stringResource(if (saved) R.string.detail_saved else R.string.detail_save)) {
            saved =
                AppPreferences.toggleLibrary(
                    AppPreferences.LibraryEntry(id = ref, type = "series", name = name, poster = cover.orEmpty()),
                )
        }
    val seasonNumbers = seasons.keys.sorted()
    val seasonNames = seasonNumbers.map { stringResource(R.string.detail_season, it) }
    val seasonName = stringResource(R.string.detail_season, season)
    val pickSeason = stringResource(R.string.detail_pick_season)
    val chooseSeason =
        if (seasonNumbers.size > 1) {
            LeadAction(seasonName) { TvDialogs.menu(pickSeason, seasonNames) { i -> season = seasonNumbers[i] } }
        } else {
            null
        }

    TitleStage(
        zone = ref,
        lead =
            titleLead(
                backdrop = cover,
                eyebrow = stringResource(R.string.detail_series_kind),
                title = name,
                facts =
                    listOf(
                        if (seasons.isNotEmpty()) pluralStringResource(R.plurals.detail_series_seasons, seasons.size, seasons.size) else null,
                        cert?.code,
                    ),
                synopsis = plot.orEmpty(),
                // A list that failed to load says so; only a request still in flight reads as loading.
                note =
                    when {
                        seasonsFailed == null -> stringResource(R.string.addon_loading_episodes)
                        seasonsFailed == true -> stringResource(R.string.detail_episodes_failed)
                        seasons.isEmpty() -> stringResource(R.string.detail_no_episodes)
                        else -> null
                    },
                actions = listOfNotNull(play, retry, save, chooseSeason),
            ),
        rails =
            listOf(
                DeckRail(
                    "episodes",
                    seasonName,
                    DeckShape.WIDE,
                    episodes.distinctBy { it.id }.map { ep ->
                        DeckCard(
                            key = ep.id,
                            title = ep.title,
                            onClick = { playEpisode(ep) },
                            subtitle = "E${ep.episodeNum}",
                            // The episode's own still when the panel sends one; the series cover stands in when it doesn't.
                            art = ep.art ?: cover,
                            badge =
                                if (TraktAuth.isEpisodeWatched(name, season, ep.episodeNum)) {
                                    resources.getString(R.string.detail_watched)
                                } else {
                                    null
                                },
                            primaryLabel = resources.getString(R.string.catalog_play),
                        )
                    },
                ),
            ),
    )
}

@Composable
private fun TitleStage(
    zone: String,
    lead: DeckLead,
    rails: List<DeckRail> = emptyList(),
) {
    val entry = remember { FocusRequester() }
    ScreenPage(bleedTop = true, bleedStart = true) {
        StagedScreen { DeckStage(rails, zone, entry, lead = lead) }
    }
}

@Composable
fun ActionButton(
    label: String,
    filled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    // The primary action rests on the accent, the way a selected chip does; focus is the same white key light.
    var focused by remember { mutableStateOf(false) }
    AutoSizeText(
        label,
        fontSize = ThemeSpec.Type.meta,
        fontFamily = ThemeSpec.Font.broadcast,
        fontWeight = if (focused || filled) FontWeight.Bold else FontWeight.SemiBold,
        color = ThemeSemantics.controlInk(focused, filled),
        minScale = 0.75f,
        modifier =
            modifier
                .widthIn(max = 320.dp)
                .controlSurface(focused, filled)
                .onFocusChanged { focused = it.isFocused }
                .clickableNoIndication { onClick() }
                .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.cozy),
    )
}
