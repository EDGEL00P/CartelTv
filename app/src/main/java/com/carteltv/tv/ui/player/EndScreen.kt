package com.carteltv.tv.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.chapters.IntroSkipDatabase
import com.carteltv.tv.data.discovery.DiscoveryFeeds
import com.carteltv.tv.data.discovery.MetaRepository
import com.carteltv.tv.data.discovery.MetaSummary
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.ui.components.PosterCard
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

private const val END_TAIL_MS = 30_000L

/** Shorter than this, the last half minute is too much of the picture to cover. */
private const val END_MIN_DURATION_MS = 5 * 60_000L

/** Whether playback is over its credits or about to run out. */
internal fun atEndOfTitle(
    positionMs: Long,
    durationMs: Long,
    inCredits: Boolean,
    ended: Boolean,
): Boolean = ended || inCredits || (durationMs > END_MIN_DURATION_MS && durationMs - positionMs in 0..END_TAIL_MS)

/**
 * What to offer when this title finishes: titles like a movie, or like a series once its last episode
 * is done. Empty for anything else, and for a title that cannot be identified.
 */
internal suspend fun endOfTitlePicks(
    refId: String,
    name: String,
    year: String?,
): List<MetaSummary> {
    val ref = IntroSkipDatabase.parseRefId(refId)
    if (ref == null) {
        if (!refId.startsWith("movie:")) return emptyList()
        val id = tmdbMovieId(name, year) ?: return emptyList()
        return MetaRepository.load("movie", "tmdb:movie:$id")?.recommendations.orEmpty()
    }
    val season = ref.season ?: return MetaRepository.load("movie", ref.imdbId)?.recommendations.orEmpty()
    val series = MetaRepository.load("series", ref.imdbId) ?: return emptyList()
    if (season != series.seasons.maxOfOrNull { it.number }) return emptyList()
    val last = MetaRepository.season(series, season).maxOfOrNull { it.episode } ?: return emptyList()
    return if ((ref.episode ?: 0) >= last) series.recommendations else emptyList()
}

private suspend fun tmdbMovieId(
    name: String,
    year: String?,
): String? =
    withContext(Dispatchers.IO) {
        val key = AppPreferences.debrid.tmdbKey.trim()
        if (key.isBlank() || name.isBlank()) return@withContext null
        suspendRunCatching {
            val yearParam = year?.let { "&primary_release_year=$it" }.orEmpty()
            val (url, headers) =
                DiscoveryFeeds.tmdbRequest(
                    key,
                    "search/movie?query=${URLEncoder.encode(name, "UTF-8")}$yearParam&include_adult=false",
                )
            Json
                .parseToJsonElement(HttpSupport.getBlocking(url, headers))
                .jsonObject["results"]
                ?.jsonArray
                ?.firstOrNull()
                ?.jsonObject
                ?.get("id")
                ?.jsonPrimitive
                ?.content
        }.getOrNull()
    }

/** A shelf of similar titles over the foot of the picture. Back puts it away; [onGone] returns focus. */
@Composable
internal fun EndShelf(
    picks: List<MetaSummary>,
    onPick: (MetaSummary) -> Unit,
    onDismiss: () -> Unit,
    onGone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (picks.isEmpty()) return
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { suspendRunCatching { first.awaitFocus() } }
    DisposableEffect(Unit) { onDispose { onGone() } }
    BackHandler(onBack = onDismiss)
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, PlayerChrome.floor.copy(alpha = 0.92f))))
            .padding(top = ThemeSpec.Space.xl, bottom = ThemeSpec.Space.lg),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        Text(
            stringResource(R.string.detail_more_like_this),
            fontSize = ThemeSpec.Type.meta,
            fontWeight = FontWeight.SemiBold,
            color = PlayerChrome.ink,
            modifier = Modifier.padding(horizontal = ThemeSpec.Space.xl),
        )
        LazyRow(
            // The vertical padding leaves the focused card room to lift.
            contentPadding = PaddingValues(horizontal = ThemeSpec.Space.xl, vertical = ThemeSpec.Space.sm),
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
            modifier = Modifier.fillMaxWidth().height(168.dp + ThemeSpec.Space.sm * 2),
        ) {
            itemsIndexed(picks, key = { _, pick -> pick.refId }) { index, pick ->
                PosterCard(
                    width = 112.dp,
                    height = 168.dp,
                    imageUrl = pick.poster,
                    title = pick.name,
                    subtitle = listOfNotNull(pick.year, pick.rating?.label).joinToString(" · "),
                    modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
                    onClick = { onPick(pick) },
                )
            }
        }
    }
}
