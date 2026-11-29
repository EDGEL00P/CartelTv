package com.carteltv.tv.ui.youtube
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.youtube.YouTubeApiClient
import com.carteltv.tv.data.youtube.YouTubeLibrary
import com.carteltv.tv.data.youtube.YouTubeSession
import com.carteltv.tv.data.youtube.YouTubeSubscriptions
import com.carteltv.tv.ui.catalog.CatalogGridLoading
import com.carteltv.tv.ui.components.CardArtwork
import com.carteltv.tv.ui.components.DeckButton
import com.carteltv.tv.ui.components.DeckCard
import com.carteltv.tv.ui.components.DeckEyebrow
import com.carteltv.tv.ui.components.DeckLead
import com.carteltv.tv.ui.components.DeckRail
import com.carteltv.tv.ui.components.DeckShape
import com.carteltv.tv.ui.components.DeckStage
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.FilterChip
import com.carteltv.tv.ui.components.SectionTitle
import com.carteltv.tv.ui.components.TvTextField
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.combinedClickableNoIndication
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.components.shimmer
import com.carteltv.tv.ui.nav.ShellStart
import com.carteltv.tv.ui.nav.ShellTop
import com.carteltv.tv.ui.player.PlayerGlyph
import com.carteltv.tv.ui.player.PlayerGlyphIcon
import com.carteltv.tv.ui.sports.DialogButton
import com.carteltv.tv.ui.sports.DialogFrame
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusScaleState
import com.carteltv.tv.ui.theme.glassSurface
import kotlinx.coroutines.delay

private typealias Video = YouTubeApiClient.YouTubeVideo

/**
 * Every YouTube page on the shared deck stage, the way Movies and Library are laid out: a hero for the picked video
 * over glass shelves. Search keeps its own field and result rows.
 */
@Composable
internal fun YouTubeStage(
    view: String,
    entry: FocusRequester,
    resetTick: Int,
    shelves: List<YouTubeApiClient.YouTubeShelf>,
    extraShelves: List<YouTubeApiClient.YouTubeShelf>,
    results: List<Video>,
    query: String,
    busy: Boolean,
    notice: String?,
    libTick: Int,
    subs: List<YouTubeSubscriptions.Sub>,
    subFeed: List<Video>,
    subBusy: Boolean,
    channel: YouTubeApiClient.YouTubeChannel?,
    channelBusy: Boolean,
    channelNotice: String?,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onRecentSearch: (String) -> Unit,
    onRetryFeed: () -> Unit,
    onClearHistory: () -> Unit,
    onPlay: (Video, List<Video>) -> Unit,
    onMenu: (Video) -> Unit,
    onToggleSaved: (Video) -> Unit,
    onOpenChannel: (String, String) -> Unit,
    onToggleSub: (YouTubeSubscriptions.Sub) -> Unit,
    onRefreshSubs: () -> Unit,
) {
    val savedIds = remember(libTick) { YouTubeLibrary.saved().map { it.videoId }.toSet() }
    val context = LocalContext.current

    @Composable
    fun rail(
        title: String,
        videos: List<Video>,
        secondary: String? = null,
        onSecondary: (() -> Unit)? = null,
    ): DeckRail {
        val list = videos.distinctBy { it.videoId }
        val shape = if (title.contains("short", ignoreCase = true)) DeckShape.POSTER else DeckShape.WIDE
        return DeckRail(
            title,
            title,
            shape,
            list.map { v ->
                DeckCard(
                    key = v.videoId,
                    title = v.title,
                    onClick = { onPlay(v, list) },
                    subtitle = byline(v),
                    art = v.thumb,
                    progress = resumeFraction(v),
                    badge = if (v.isLive) stringResource(R.string.youtube_live_badge) else v.duration,
                    menu = { onMenu(v) },
                    primaryLabel = stringResource(R.string.youtube_play),
                    secondaryLabel =
                        secondary ?: stringResource(
                            if (v.videoId in savedIds) R.string.youtube_remove_from_saved else R.string.youtube_save_for_later,
                        ),
                    onSecondary = onSecondary ?: { onToggleSaved(v) },
                )
            },
        )
    }

    @Composable
    fun deck(
        rails: List<DeckRail>,
        empty: String,
        loading: Boolean = false,
        onRetry: (() -> Unit)? = null,
    ) {
        when {
            rails.any { it.cards.isNotEmpty() } -> {
                key(view) { DeckStage(rails, youTubeZone(view), entry, resetTick = resetTick) }
            }

            loading -> {
                CatalogGridLoading()
            }

            else -> {
                EmptyState(
                    empty,
                    modifier = Modifier.padding(top = ShellTop),
                    actionLabel = if (onRetry != null) stringResource(R.string.catalog_retry) else null,
                    onAction = onRetry,
                )
            }
        }
    }

    when (view) {
        "SEARCH" -> {
            SearchStage(query, results, busy, notice, libTick, savedIds, onQuery, onSearch, onRecentSearch, onPlay, onMenu)
        }

        "CHANNEL" -> {
            ChannelStage(
                channel = channel,
                subscribed = remember(libTick, channel?.id) { YouTubeSubscriptions.isSubscribed(channel?.id) },
                rails = listOf(rail(stringResource(R.string.youtube_recent_videos_rail), channel?.videos.orEmpty())),
                entry = entry,
                busy = channelBusy,
                notice = channelNotice,
                onToggleSub = onToggleSub,
            )
        }

        "HISTORY" -> {
            val history = remember(libTick) { YouTubeLibrary.history() }
            deck(
                listOf(
                    rail(
                        stringResource(R.string.youtube_history),
                        history,
                        stringResource(R.string.youtube_clear_history),
                        onClearHistory,
                    ),
                ),
                stringResource(R.string.youtube_history_empty),
            )
        }

        "LIBRARY" -> {
            val saved = remember(libTick) { YouTubeLibrary.saved() }
            val history = remember(libTick) { YouTubeLibrary.history() }
            deck(
                listOf(
                    rail(stringResource(R.string.youtube_watch_later), saved),
                    rail(stringResource(R.string.youtube_history), history),
                ),
                stringResource(R.string.youtube_library_empty),
            )
        }

        "SUBS" -> {
            val signedIn = YouTubeSession.signedIn()
            val channels =
                DeckRail(
                    "channels",
                    stringResource(R.string.youtube_channels),
                    DeckShape.TILE,
                    subs.map { s ->
                        DeckCard(
                            key = s.id,
                            title = s.name,
                            onClick = { onOpenChannel(s.id, s.name) },
                            art = s.avatar,
                            primaryLabel = stringResource(R.string.youtube_open_channel),
                            secondaryLabel = stringResource(R.string.youtube_refresh),
                            onSecondary = onRefreshSubs,
                        )
                    },
                )
            deck(
                listOf(rail(stringResource(R.string.youtube_latest_uploads), subFeed), channels),
                empty =
                    when {
                        subBusy -> stringResource(R.string.youtube_subs_loading)
                        signedIn -> stringResource(R.string.youtube_subs_failed)
                        else -> stringResource(R.string.youtube_subs_empty)
                    },
                loading = subBusy,
                onRetry = if (signedIn) onRefreshSubs else null,
            )
        }

        "TRENDING" -> {
            val trending =
                shelves.firstOrNull { it.title.contains("Trending", true) }?.videos
                    ?: shelves.flatMap { it.videos }.distinctBy { it.videoId }.take(24)
            deck(
                listOf(rail(stringResource(R.string.youtube_trending_now), trending)),
                empty = notice ?: stringResource(R.string.youtube_trending_empty),
                loading = busy,
                onRetry = onRetryFeed,
            )
        }

        else -> {
            deck(
                homeShelves(context, shelves, extraShelves).map { rail(it.title, it.videos) },
                empty = notice ?: stringResource(R.string.youtube_nothing_yet),
                loading = busy,
                onRetry = onRetryFeed,
            )
        }
    }
}

@Composable
private fun ChannelStage(
    channel: YouTubeApiClient.YouTubeChannel?,
    subscribed: Boolean,
    rails: List<DeckRail>,
    entry: FocusRequester,
    busy: Boolean,
    notice: String?,
    onToggleSub: (YouTubeSubscriptions.Sub) -> Unit,
) {
    if (channel == null) {
        if (busy) {
            CatalogGridLoading()
        } else {
            EmptyState(notice ?: stringResource(R.string.youtube_channel_empty), modifier = Modifier.padding(top = ShellTop))
        }
        return
    }
    val count = stringResource(R.string.youtube_recent_videos, channel.videos.size)
    val lead =
        DeckLead(channel.videos.firstOrNull()?.thumb) { primary, _ ->
            DeckEyebrow(stringResource(R.string.youtube_channel))
            Text(
                channel.name,
                fontSize = ThemeSpec.Type.display,
                fontFamily = ThemeSpec.Font.display,
                fontWeight = FontWeight.Bold,
                color = ThemeSemantics.onMedia,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                count,
                fontSize = ThemeSpec.Type.label,
                fontFamily = ThemeSpec.Font.broadcast,
                color = ThemeSemantics.onMediaMuted,
                maxLines = 1,
            )
            Spacer(Modifier.height(ThemeSpec.Space.md))
            DeckButton(
                stringResource(if (subscribed) R.string.youtube_unsubscribe else R.string.youtube_subscribe),
                primary = true,
                modifier = primary,
            ) {
                onToggleSub(YouTubeSubscriptions.Sub(channel.id, channel.name, channel.avatar))
            }
        }
    key(channel.id) { DeckStage(rails, youTubeZone("CHANNEL:${channel.id}"), entry, lead = lead) }
}

internal fun youTubeZone(view: String): String = "youtube:$view"

/** Home's shelves in the order a viewer looks for them, under the house names, one shelf per name. */
private fun homeShelves(
    context: android.content.Context,
    youtubeShelves: List<YouTubeApiClient.YouTubeShelf>,
    extraShelves: List<YouTubeApiClient.YouTubeShelf>,
): List<YouTubeApiClient.YouTubeShelf> {
    val merged = (extraShelves + youtubeShelves).filter { it.videos.isNotEmpty() }
    val byTitle = merged.associateBy { it.title.lowercase() }
    val ordered =
        buildList {
            byTitle["trending now"]?.let(::add) ?: byTitle["trending"]?.let(::add)
            byTitle["from your subscriptions"]?.let(::add)
            byTitle["continue watching"]?.let(::add)
            byTitle["recommended for you"]?.let(::add) ?: byTitle["recommended"]?.let(::add)
            byTitle["shorts"]?.let(::add)
            byTitle["playlists"]?.let(::add)
            byTitle["watch later"]?.let(::add) ?: byTitle["saved for later"]?.let(::add)
            merged.forEach { s -> if (none { it.title == s.title }) add(s) }
        }
    return ordered
        .map { shelf ->
            val t = shelf.title.lowercase()
            val renamed =
                when {
                    t == "continue watching" -> context.getString(R.string.youtube_shelf_continue)
                    t == "saved for later" -> context.getString(R.string.youtube_watch_later)
                    t.contains("recommend") -> context.getString(R.string.youtube_shelf_recommended)
                    t.contains("trending") -> context.getString(R.string.youtube_trending_now)
                    else -> shelf.title
                }
            if (renamed == shelf.title) shelf else YouTubeApiClient.YouTubeShelf(renamed, shelf.videos)
        }.distinctBy { it.title }
}

/** How far through a half-watched video is; 0 when it has not been started. */
private fun resumeFraction(v: Video): Float {
    val resumeMs = AppPreferences.titleResumeMs("yt:${v.videoId}")
    val total = durationSecs(v.duration) * 1000L
    return if (resumeMs > 5_000L && total > 0) (resumeMs.toFloat() / total).coerceIn(0.02f, 1f) else 0f
}

/** "1:02:03" / "12:34" → seconds; 0 when absent or unparsable (e.g. LIVE). */
private fun durationSecs(d: String?): Long =
    d?.split(":")?.map { it.toLongOrNull() ?: return 0L }?.fold(0L) { acc, p -> acc * 60 + p } ?: 0L

/** "Channel · 1.2M views · 3 days ago": the metadata line under a dialog title. */
private fun byline(v: Video): String? =
    listOfNotNull(
        v.channel,
        v.viewsText,
        uploadedLabel(v).takeIf { it.isNotEmpty() },
    ).joinToString("  \u00b7  ").ifEmpty { null }

/** The tile's metadata: views and the upload age, never the channel (that is its own line). */
private fun uploadLine(v: Video): String = listOfNotNull(v.viewsText, uploadedLabel(v).takeIf { it.isNotEmpty() }).joinToString(" \u00b7 ")

/** YouTube's relative age straight from the renderer, or a relative age derived from an RSS timestamp. */
private fun uploadedLabel(v: Video): String = v.publishedText?.takeIf { it.isNotBlank() } ?: YouTubeSubscriptions.uploadAge(v.publishedMs)

/** YouTube's live red — a live clip wears this, not a duration, regardless of the house theme. */
private val YouTubeLiveRed = Color(0xFFE62117)

/**
 * The channel face YouTube puts on a clip: a small circular avatar, the channel name and, when the
 * renderer flags it, the verified check. Kept as one composable so cards and search rows read the same.
 */
@Composable
private fun ChannelByline(
    v: Video,
    color: Color,
    fontSize: TextUnit = ThemeSpec.Type.label,
) {
    val channel = v.channel?.takeIf { it.isNotBlank() }
    if (channel == null && v.channelAvatar.isNullOrBlank() && !v.verified) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
    ) {
        if (!v.channelAvatar.isNullOrBlank()) {
            AsyncImage(
                model = v.channelAvatar,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(16.dp).clip(CircleShape),
            )
        }
        if (channel != null) {
            Text(
                channel,
                fontSize = fontSize,
                fontFamily = ThemeSpec.Font.body,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        if (v.verified) {
            Box(
                Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "\u2713",
                    fontSize = ThemeSpec.Type.micro,
                    color = color,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultRow(
    v: Video,
    saved: Boolean,
    onClick: () -> Unit,
    onMenu: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(ThemeSpec.Card.corner)
    // The card surface, spelled out so the OK-press dip can ride the same lift.
    Row(
        Modifier
            .fillMaxWidth()
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed))
            .glassSurface(focused, shape)
            .combinedClickableNoIndication(interactionSource = interaction, onClick = onClick, onLongClick = onMenu)
            .padding(ThemeSpec.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        Box(Modifier.width(220.dp).aspectRatio(16f / 9f).clip(shape)) {
            CardArtwork(v.thumb, v.title, Modifier.fillMaxSize())
            if (v.isLive) {
                Text(
                    stringResource(R.string.youtube_live_badge),
                    fontSize = ThemeSpec.Type.label,
                    fontWeight = FontWeight.Bold,
                    color = ThemeSemantics.textEmphatic,
                    modifier =
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(ThemeSpec.Space.sm)
                            .background(YouTubeLiveRed, RoundedCornerShape(ThemeSpec.Card.cornerSm))
                            .padding(horizontal = ThemeSpec.Space.xs, vertical = 1.dp),
                    maxLines = 1,
                )
            } else if (v.duration != null) {
                Text(
                    v.duration,
                    fontSize = ThemeSpec.Type.label,
                    color = ThemeSemantics.textEmphatic,
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(ThemeSpec.Space.sm)
                            .background(
                                ThemeSemantics.scrimChip,
                                RoundedCornerShape(ThemeSpec.Card.cornerSm),
                            ).padding(horizontal = ThemeSpec.Space.xs, vertical = 1.dp),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                v.title,
                fontSize = ThemeSpec.Type.body,
                color = ThemeSemantics.textEmphatic,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
            )
            ChannelByline(v, YouTubeDim, ThemeSpec.Type.meta)
            val meta = remember(v.publishedMs, v.publishedText, v.viewsText) { uploadLine(v) }
            if (meta.isNotEmpty()) {
                Text(
                    meta,
                    fontSize = ThemeSpec.Type.micro,
                    color = YouTubeDim,
                    maxLines = 1,
                    modifier = Modifier.padding(top = ThemeSpec.Space.xs),
                )
            }
        }
        if (saved) PlayerGlyphIcon(PlayerGlyph.BOOKMARK_ON, YouTubeBrass, 22.dp)
    }
}

/** Search results while they load: rows in the shape the results arrive in, under one shared sweep. */
@Composable
private fun SkeletonResults() {
    Column(Modifier.shimmer(), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
        repeat(4) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(
                        RoundedCornerShape(ThemeSpec.Card.corner),
                    ).background(YouTubeCardIdle)
                    .padding(ThemeSpec.Space.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
            ) {
                Box(
                    Modifier
                        .width(
                            220.dp,
                        ).aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(ThemeSpec.Card.corner))
                        .background(ThemeSemantics.surfaceRaised),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                    Box(
                        Modifier
                            .fillMaxWidth(
                                0.6f,
                            ).height(18.dp)
                            .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                            .background(ThemeSemantics.surfaceRaised),
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(
                                0.35f,
                            ).height(14.dp)
                            .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                            .background(ThemeSemantics.surfaceRaised),
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchStage(
    query: String,
    results: List<Video>,
    busy: Boolean,
    notice: String?,
    libTick: Int,
    savedIds: Set<String>,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onRecent: (String) -> Unit,
    onPlay: (Video, List<Video>) -> Unit,
    onMenu: (Video) -> Unit,
) {
    val recents = remember(libTick, results.size) { YouTubeLibrary.searches() }
    var typed by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    // Results follow the typing, as on the house Search page. The stage asks for them
    // after a pause so a word is not fetched once per key.
    LaunchedEffect(typed.text) {
        if (typed.text.trim().length < 2) return@LaunchedEffect
        delay(450)
        onSearch()
    }
    LaunchedEffect(query) {
        if (typed.text != query) typed = TextFieldValue(query, TextRange(query.length))
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(
                top = ShellTop + ThemeSpec.Space.sm,
                bottom = 90.dp,
                start = ShellStart,
                end = ThemeSpec.Safe.horizontal,
            ),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
    ) {
        item(key = "field") {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { suspendRunCatching { focus.awaitFocus() } }
            TvTextField(
                value = typed,
                onValueChange = { value ->
                    typed = value
                    onQuery(value.text)
                },
                hint = stringResource(R.string.youtube_search_hint),
                phoneLabel = stringResource(R.string.youtube_search_phone),
                requester = focus,
                keyboardActions = KeyboardActions(onDone = { onSearch() }),
            )
        }
        if (recents.isNotEmpty() && typed.text.isBlank()) {
            item(key = "recents") {
                Column {
                    Text(
                        androidx.compose.ui.res
                            .stringResource(com.carteltv.tv.R.string.youtube_recent_searches),
                        fontSize = ThemeSpec.Type.meta,
                        color = YouTubeDim,
                        modifier = Modifier.padding(bottom = ThemeSpec.Space.sm),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    LazyRow(Modifier.restoreRowFocus(), horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                        items(recents, key = { it }) { r ->
                            FilterChip(r, false, onClick = {
                                typed = TextFieldValue(r, TextRange(r.length))
                                onQuery(r)
                                onRecent(r)
                            })
                        }
                    }
                }
            }
        }
        if (results.isNotEmpty()) {
            item(key = "count") {
                SectionTitle(
                    androidx.compose.ui.res
                        .stringResource(com.carteltv.tv.R.string.youtube_results_count, results.size),
                    note = null,
                )
            }
        }
        items(results.distinctBy { it.videoId }, key = { it.videoId }) { v ->
            ResultRow(v, v.videoId in savedIds, onClick = { onPlay(v, results) }, onMenu = { onMenu(v) })
        }
        if (busy && results.isEmpty() && typed.text.isNotBlank()) item(key = "loading") { SkeletonResults() }
        if (results.isEmpty() && !busy) {
            item(key = "empty") {
                EmptyState(
                    notice ?: if (typed.text.isBlank()) {
                        stringResource(R.string.youtube_search_prompt)
                    } else {
                        stringResource(R.string.youtube_no_results, typed.text)
                    },
                    hint =
                        if (typed.text.isBlank()) {
                            stringResource(R.string.youtube_search_type_hint)
                        } else {
                            stringResource(R.string.youtube_search_try_fewer)
                        },
                )
            }
        }
    }
}

@Composable
internal fun YouTubeMenu(
    v: Video,
    view: String,
    subscribed: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onToggleSaved: () -> Unit,
    onRemoveHistory: () -> Unit,
    onChannel: (() -> Unit)?,
    onToggleSub: (() -> Unit)?,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { suspendRunCatching { first.awaitFocus() } }
    val saved = remember(v.videoId) { YouTubeLibrary.isSaved(v.videoId) }
    DialogFrame(v.title, byline(v), onDismiss) {
        DialogButton(stringResource(R.string.youtube_play), null, Modifier.focusRequester(first)) { onPlay() }
        DialogButton(
            stringResource(if (saved) R.string.youtube_remove_from_saved else R.string.youtube_save_for_later),
        ) { onToggleSaved() }
        if (onChannel != null) {
            DialogButton(stringResource(R.string.youtube_go_to_channel), v.channel) { onChannel() }
        }
        if (onToggleSub != null) {
            DialogButton(
                stringResource(if (subscribed) R.string.youtube_unsubscribe else R.string.youtube_subscribe),
                v.channel,
            ) { onToggleSub() }
        }
        if (view == "HISTORY") {
            DialogButton(stringResource(R.string.youtube_remove_from_history)) { onRemoveHistory() }
        }
    }
}
