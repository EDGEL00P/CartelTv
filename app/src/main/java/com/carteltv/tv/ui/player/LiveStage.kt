package com.carteltv.tv.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.ui.components.ClockFormat
import com.carteltv.tv.ui.live.ChannelLogo
import com.carteltv.tv.ui.live.GuideData
import com.carteltv.tv.ui.live.QualityBadge
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec

/**
 * The picture's colour spilling onto a live layer from its lower corner. It is read while drawing,
 * so a new sample repaints without recomposing anything over the video.
 */
@Composable
internal fun Modifier.ambientGlow(): Modifier {
    val light = LocalPlayerLight.current ?: return this
    return drawBehind {
        val c = light.value
        if (c.alpha > 0f) {
            drawRect(
                Brush.radialGradient(
                    listOf(c.copy(alpha = c.alpha * AMBIENT_STRENGTH), Color.Transparent),
                    center = Offset(0f, size.height),
                    radius = size.width * 0.7f,
                ),
            )
        }
    }
}

private const val AMBIENT_STRENGTH = 0.34f

/** The inks a stage is set in: the app theme on a page, the player's chrome over the picture. */
internal class StageInks(
    val title: Color,
    val body: Color,
    val dim: Color,
    val track: Color,
) {
    companion object {
        val page: StageInks
            get() = StageInks(ThemeSemantics.textEmphatic, ThemeSemantics.textSecondary, ThemeSemantics.textTertiary, ThemeSemantics.progressTrack)

        val picture: StageInks
            get() = StageInks(PlayerChrome.ink, PlayerChrome.inkMuted, PlayerChrome.inkDim, PlayerChrome.track)
    }
}

/**
 * The programme in focus set as a headline: the channel as its caption, then the title, its hour with how
 * far it has run, and what it is about. Without a programme, [title] is whatever names the channel and
 * [note] says why there is nothing more. The guide, the channel list and the zap banner all speak with it.
 */
@Composable
internal fun StageCopy(
    title: String,
    slot: GuideModel.Slot?,
    now: Long,
    inks: StageInks,
    modifier: Modifier = Modifier,
    caption: String? = null,
    channelName: String? = null,
    note: String? = null,
    titleSize: TextUnit = ThemeSpec.Type.titleL,
    titleLines: Int = 1,
    descriptionLines: Int = 0,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
        if (caption != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayerEyebrow(caption, Modifier.weight(1f, fill = false), inks.body)
                if (channelName != null) {
                    Spacer(Modifier.width(ThemeSpec.Space.md))
                    QualityBadge(channelName)
                }
            }
        }
        Text(
            title,
            fontSize = titleSize,
            fontFamily = ThemeSpec.Font.display,
            fontWeight = FontWeight.Bold,
            letterSpacing = ThemeSpec.Type.trackHeadline,
            color = inks.title,
            maxLines = titleLines,
            overflow = TextOverflow.Ellipsis,
        )
        if (slot == null) {
            note?.let { Text(it, fontSize = ThemeSpec.Type.label, color = inks.dim, maxLines = 1) }
            return@Column
        }
        StageClock(slot, now, inks)
        slot.description?.takeIf { descriptionLines > 0 && it.isNotBlank() }?.let {
            Text(
                it,
                fontSize = ThemeSpec.Type.micro,
                color = inks.body,
                maxLines = descriptionLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** When the programme runs and where it stands: on now with its bar, still to come, or aired. */
@Composable
private fun StageClock(
    slot: GuideModel.Slot,
    now: Long,
    inks: StageInks,
) {
    val phase = GuideModel.phase(slot, now)
    val times = "${clock(slot.startMs)} – ${clock(slot.stopMs)}"
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
        if (phase == GuideModel.Phase.LIVE) {
            Text(
                stringResource(R.string.player_on_now),
                fontSize = ThemeSpec.Type.micro,
                fontWeight = FontWeight.Bold,
                letterSpacing = ThemeSpec.Type.trackCaps,
                color = ThemeSemantics.live,
                maxLines = 1,
            )
        }
        Text(
            when (phase) {
                GuideModel.Phase.LIVE -> "$times  ·  ${GuideModel.leftLabel(slot, now)}"
                GuideModel.Phase.FUTURE -> "$times  ·  ${startsInLabel(slot.startMs - now)}"
                GuideModel.Phase.PAST -> stringResource(R.string.player_aired, times)
            },
            fontSize = ThemeSpec.Type.label,
            color = inks.body,
            style = PlayerTabular,
            maxLines = 1,
        )
        if (phase == GuideModel.Phase.LIVE) {
            Box(Modifier.weight(1f, fill = false).width(140.dp).height(4.dp).clip(CircleShape).background(inks.track)) {
                Box(
                    Modifier
                        .fillMaxWidth(GuideModel.progress(slot, now))
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .playerLit(),
                )
            }
        }
    }
}

/** The programmes that follow [slot], or follow now when the channel has nothing on. */
internal fun upcomingAfter(
    slots: List<GuideModel.Slot>,
    slot: GuideModel.Slot?,
    now: Long,
): List<GuideModel.Slot> = slots.filter { it.startMs >= (slot?.stopMs ?: now) }.take(2)

@Composable
internal fun UpNext(
    upcoming: List<GuideModel.Slot>,
    inks: StageInks,
    modifier: Modifier = Modifier,
) {
    if (upcoming.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
        PlayerEyebrow(stringResource(R.string.player_up_next), color = inks.dim)
        upcoming.forEach { next ->
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
                Text(clock(next.startMs), fontSize = ThemeSpec.Type.micro, color = inks.dim, style = PlayerTabular, maxLines = 1)
                Text(next.title, fontSize = ThemeSpec.Type.micro, color = inks.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * The channel under the cursor, set large over the picture beside the list. [channel] is read here so
 * walking the list recomposes only this stage.
 */
@Composable
internal fun ChannelSpotlight(
    channel: () -> XtreamClient.LiveStream?,
    number: (XtreamClient.LiveStream) -> Int,
    now: Long,
    modifier: Modifier = Modifier,
) {
    val stream = channel() ?: return
    AnimatedContent(
        targetState = stream,
        modifier = modifier.width(SPOTLIGHT_WIDTH),
        transitionSpec = {
            (fadeIn(ThemeSpec.Motion.tweenMid()) + slideInVertically(ThemeSpec.Motion.tweenMid()) { it / 16 }) togetherWith
                fadeOut(ThemeSpec.Motion.tweenFast())
        },
        contentAlignment = Alignment.BottomStart,
        contentKey = { it.streamId },
        label = "channelSpotlight",
    ) { shown ->
        val slots = GuideData.slots[shown.streamId].orEmpty()
        val slot = slots.firstOrNull { GuideModel.phase(it, now) == GuideModel.Phase.LIVE }
        val name = GuideModel.displayName(shown.name)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChannelLogo(shown, 72.dp)
                Spacer(Modifier.weight(1f))
                Text(
                    number(shown).toString(),
                    fontSize = ThemeSpec.Type.display * 1.5f,
                    fontWeight = FontWeight.Bold,
                    color = PlayerChrome.ink,
                    style = PlayerTabular,
                    maxLines = 1,
                )
            }
            StageCopy(
                title = slot?.title ?: name,
                slot = slot,
                now = now,
                inks = StageInks.picture,
                caption = name,
                channelName = shown.name,
                note = if (GuideData.slots.containsKey(shown.streamId)) stringResource(R.string.player_no_guide_information) else stringResource(R.string.player_loading_guide),
                titleLines = 2,
                descriptionLines = 3,
            )
            UpNext(upcomingAfter(slots, slot, now), StageInks.picture)
        }
    }
}

private fun clock(ms: Long): String = ClockFormat.time(ms, AppPreferences.clock24)

/** "Starts in 25 min" / "Starts in 2 h 10 min" for a programme that has not begun. */
@Composable
internal fun startsInLabel(untilMs: Long): String {
    val m = (untilMs / 60_000L).coerceAtLeast(1)
    return if (m < 60) stringResource(R.string.player_starts_in_min, m) else stringResource(R.string.player_starts_in_h_min, m / 60, m % 60)
}

/** Fits beside the channel list with the group rail open, inside the safe margin of the 960dp canvas. */
private val SPOTLIGHT_WIDTH = 300.dp
