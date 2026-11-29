package com.carteltv.tv.ui.hero

import android.content.Context
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Carousel
import androidx.tv.material3.CarouselDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import androidx.tv.material3.rememberCarouselState
import com.carteltv.tv.R
import com.carteltv.tv.data.events.Holiday
import com.carteltv.tv.data.events.HolidayRegion
import com.carteltv.tv.data.events.Holidays
import com.carteltv.tv.ui.components.RollingText
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.focusRing
import com.carteltv.tv.ui.theme.ThemeAccessibility
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.holidayWash
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val SECOND_MS = 1_000L
private const val MINUTE_MS = 60 * SECOND_MS
private const val HOUR_MS = 60 * MINUTE_MS
private const val DAY_MS = 24 * HOUR_MS

/** How long each holiday holds the widget before the next fades in. */
private const val SLIDE_MS = 8 * SECOND_MS
private const val FADE_MS = 700
// The notice dialog shows six lines of message.
private const val LISTED_HOLIDAYS = 6

/** Keep the date chip and the page dots clear of the frame's corner brackets. */
private val ChipInset = 14.dp
private val IndicatorInset = 18.dp

private val OkKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

private val ChipShape = RoundedCornerShape(50)
private val CellShape = RoundedCornerShape(8.dp)

internal data class HolidayTime(
    val days: String,
    val hours: String,
    val minutes: String,
    val seconds: String,
    val arrived: Boolean,
)

internal fun holidayTime(remainingMs: Long): HolidayTime {
    val ms = remainingMs.coerceAtLeast(0L)
    return HolidayTime(
        days = (ms / DAY_MS).toString(),
        hours = "%02d".format(ms % DAY_MS / HOUR_MS),
        minutes = "%02d".format(ms % HOUR_MS / MINUTE_MS),
        seconds = "%02d".format(ms % MINUTE_MS / SECOND_MS),
        arrived = remainingMs <= 0L,
    )
}

/**
 * The coming holidays in the TV carousel: each one's photograph, date and a live countdown to its midnight in
 * [zone]. It turns itself until focused (never when system animations are removed), then LEFT and RIGHT browse
 * it, OK calls [onSelect] and DOWN returns to [downTo].
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun HolidayPane(
    holidays: List<Holiday>,
    zone: ZoneId,
    downTo: FocusRequester,
    onSelect: () -> Unit,
    modifier: Modifier,
) {
    if (holidays.isEmpty()) return
    val state = rememberCarouselState()
    var focused by remember { mutableStateOf(false) }
    // OK acts on release, and only when the press began here, so closing the dialog cannot reopen it.
    var okDown by remember { mutableStateOf(false) }
    val fade = fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS))
    // The slides carry a ticking clock, so a screen reader gets the shown holiday's name and date instead.
    val locale = LocalConfiguration.current.locales[0]
    val spoken = holidays.getOrNull(state.activeItemIndex)?.let { "${it.name}, ${holidayDate(it, locale)}" }.orEmpty()
    Carousel(
        itemCount = holidays.size,
        modifier =
            modifier
                .onFocusChanged { focused = it.hasFocus }
                .focusProperties { down = downTo }
                .onKeyEvent { event ->
                    if (event.key !in OkKeys) return@onKeyEvent false
                    if (event.type == KeyEventType.KeyDown) {
                        okDown = true
                    } else if (okDown) {
                        okDown = false
                        onSelect()
                    }
                    true
                }.semantics {
                    contentDescription = spoken
                    onClick {
                        onSelect()
                        true
                    }
                }
                .focusRing(focused),
        carouselState = state,
        autoScrollDurationMillis = if (ThemeAccessibility.systemAnimationsRemoved) Long.MAX_VALUE else SLIDE_MS,
        contentTransformStartToEnd = fade,
        contentTransformEndToStart = fade,
        carouselIndicator = {
            if (holidays.size > 1) {
                CarouselDefaults.IndicatorRow(
                    itemCount = holidays.size,
                    activeItemIndex = state.activeItemIndex,
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(IndicatorInset)
                            .clip(ChipShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(ThemeSpec.Space.xs),
                )
            }
        },
    ) { index ->
        // A list that shrank at midnight can still be fading out its last slide.
        holidays.getOrNull(index)?.let { holiday ->
            HolidayCard(holiday, holiday.date.atStartOfDay(zone).toInstant().toEpochMilli() - rememberTickingNowMs())
        }
    }
}

private fun holidayDate(
    holiday: Holiday,
    locale: Locale,
): String = holiday.date.format(DateTimeFormatter.ofPattern("EEE d MMM", locale))

/** The next year's holidays, soonest first, as a notice. */
internal fun showUpcomingHolidays(
    ctx: Context,
    today: LocalDate,
    region: HolidayRegion,
) {
    val locale = ctx.resources.configuration.locales[0]
    val lines =
        Holidays
            .upcoming(today, region, count = LISTED_HOLIDAYS, leadDays = 365)
            .joinToString("\n") { "${holidayDate(it, locale)}  ·  ${it.name}" }
    TvDialogs.info(ctx.getString(R.string.home_holiday_upcoming), lines)
}

@Composable
private fun HolidayCard(
    holiday: Holiday,
    remainingMs: Long,
) {
    val time = holidayTime(remainingMs)
    val accent = holidayWash(holiday.kind)
    val locale = LocalConfiguration.current.locales[0]
    val date = holidayDate(holiday, locale).uppercase(locale)
    Box(Modifier.fillMaxSize()) {
        HolidayBackdrop(holiday.kind)
        Text(
            if (time.arrived) stringResource(R.string.home_holiday_today, date) else date,
            modifier =
                Modifier
                    .padding(ChipInset)
                    .clip(ChipShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .border(1.dp, accent.copy(alpha = 0.8f), ChipShape)
                    .padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.xs),
            fontSize = ThemeSpec.Type.micro,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            letterSpacing = ThemeSpec.Type.trackCaps,
            color = ThemeSemantics.onMedia,
            maxLines = 1,
        )
        Column(
            Modifier.align(Alignment.BottomStart).padding(ThemeSpec.Space.md),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
        ) {
            Text(
                holiday.name,
                fontSize = ThemeSpec.Type.body,
                fontWeight = FontWeight.Bold,
                fontFamily = ThemeSpec.Font.display,
                color = ThemeSemantics.onMedia,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (time.arrived) {
                Text(stringResource(R.string.home_holiday_arrived), fontSize = ThemeSpec.Type.meta, color = ThemeSemantics.onMedia, maxLines = 2)
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                    val dayUnit = if (time.days == "1") R.string.home_unit_day else R.string.home_unit_days
                    ClockCell(time.days, stringResource(dayUnit), accent, Modifier.weight(1f))
                    ClockCell(time.hours, stringResource(R.string.home_unit_hours), accent, Modifier.weight(1f))
                    ClockCell(time.minutes, stringResource(R.string.home_unit_minutes), accent, Modifier.weight(1f))
                    ClockCell(time.seconds, stringResource(R.string.home_unit_seconds), accent, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ClockCell(
    value: String,
    unit: String,
    accent: Color,
    modifier: Modifier,
) {
    Column(
        modifier
            .clip(CellShape)
            .background(Color.Black.copy(alpha = 0.52f))
            .border(1.dp, accent.copy(alpha = 0.45f), CellShape)
            .padding(vertical = ThemeSpec.Space.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RollingText(
            value,
            fontSize = ThemeSpec.Type.body,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.onMedia,
        )
        Text(unit, fontSize = ThemeSpec.Type.micro, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 1)
    }
}
