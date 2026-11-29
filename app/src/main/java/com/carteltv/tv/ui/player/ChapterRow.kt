package com.carteltv.tv.ui.player

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.engine.chapters.ChapterSkip
import com.carteltv.tv.engine.playback.SeekThumbnails
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableNoIndication
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusScaleState
import com.carteltv.tv.ui.theme.focusSheen

private val ChapterCardWidth = 168.dp

/** The chapter [positionMs] is in; [chapters] is in start order. */
internal fun chapterIndexAt(
    chapters: List<ChapterSkip.Chapter>,
    positionMs: Long,
): Int = chapters.indexOfLast { it.startMs <= positionMs }.coerceAtLeast(0)

/**
 * The deck's chapter browser: one card per chapter, opened on the one playing. OK jumps to a chapter.
 * [frame] supplies a still for a position; without it the cards are time and name only.
 */
@Composable
internal fun PlayerChapterRow(
    chapters: List<ChapterSkip.Chapter>,
    positionMs: Long,
    frame: (suspend (Long) -> Bitmap?)?,
    onSeek: (Long) -> Unit,
) {
    val current = chapterIndexAt(chapters, positionMs)
    val opened = remember { current }
    val openedFocus = remember { FocusRequester() }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = opened)
    LaunchedEffect(Unit) { suspendRunCatching { openedFocus.awaitFocus() } }

    Column(
        Modifier.fillMaxWidth().padding(top = ThemeSpec.Space.xl),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        PlayerEyebrow(stringResource(R.string.player_chapters), color = PlayerChrome.inkDim)
        LazyRow(
            state = list,
            // Room for the focused card to lift.
            contentPadding = PaddingValues(ThemeSpec.Space.sm),
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
            modifier = Modifier.fillMaxWidth(),
        ) {
            itemsIndexed(chapters) { index, chapter ->
                ChapterCard(
                    name = chapter.title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.player_chapter_number, index + 1),
                    startMs = chapter.startMs,
                    playing = index == current,
                    frame = frame,
                    modifier = if (index == opened) Modifier.focusRequester(openedFocus) else Modifier,
                    onClick = { onSeek(chapter.startMs) },
                )
            }
        }
    }
}

@Composable
private fun ChapterCard(
    name: String,
    startMs: Long,
    playing: Boolean,
    frame: (suspend (Long) -> Bitmap?)?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(ThemeSpec.Card.corner + 4.dp)
    val content = if (focused) PlayerChrome.onFocusFill else PlayerChrome.ink
    Column(
        modifier
            .width(ChapterCardWidth)
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact, pressed))
            .playerWell(focused, shape)
            .focusSheen(focused)
            .semantics { contentDescription = "$name, ${deckClock(startMs)}" }
            .clickableNoIndication(interaction) { onClick() }
            .padding(ThemeSpec.Space.sm),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
    ) {
        if (frame != null) {
            // Frames are cut per bucket; asking for the bucket at or after the start avoids the scene before it.
            val still by produceState<Bitmap?>(null, startMs) { value = frame(startMs + SeekThumbnails.BUCKET_MS - 1) }
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(PlayerChrome.well)) {
                still?.let {
                    Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                }
            }
        }
        Text(
            name,
            fontSize = ThemeSpec.Type.label,
            fontWeight = FontWeight.SemiBold,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            if (playing) stringResource(R.string.player_chapter_playing, deckClock(startMs)) else deckClock(startMs),
            fontSize = ThemeSpec.Type.micro,
            color = if (focused) content.copy(alpha = 0.66f) else if (playing) PlayerChrome.ink else PlayerChrome.inkDim,
            style = PlayerTabular,
            maxLines = 1,
        )
    }
}
