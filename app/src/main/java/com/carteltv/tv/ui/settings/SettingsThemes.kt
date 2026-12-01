package com.carteltv.tv.ui.settings

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.Profiles
import com.carteltv.tv.data.preferences.SeasonalThemePreferences
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.TvDialogs
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.restoreRowFocus
import com.carteltv.tv.ui.theme.AmbienceStyle
import com.carteltv.tv.ui.theme.LabourDay
import com.carteltv.tv.ui.theme.SeasonalTheme
import com.carteltv.tv.ui.theme.ThemeAmbience
import com.carteltv.tv.ui.theme.ThemeManager
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.WallpaperLibrary
import com.carteltv.tv.ui.theme.WallpaperOrder
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusRing
import com.carteltv.tv.ui.theme.focusScaleState
import com.carteltv.tv.ui.theme.glamourAllowed
import com.carteltv.tv.ui.theme.setGlamourPhotos
import com.carteltv.tv.ui.theme.specularTopEdge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Seasonal themes: whether the calendar picks the theme, the theme on screen with a preview that follows focus
 * along the theme cards, and where the wallpapers come from. Every write goes to [SeasonalThemePreferences] and
 * comes back through [ThemeManager.settings], so the page always shows what was saved.
 */
internal fun themesPage(
    scope: LazyListScope,
    focus: FocusRequester,
) {
    scope.item {
        val context = LocalContext.current.applicationContext
        val resources = LocalResources.current
        val jobs = rememberCoroutineScope()
        val settings = ThemeManager.settings
        val current = ThemeManager.current
        var previewed by remember { mutableStateOf<SeasonalTheme?>(null) }

        Section(stringResource(R.string.settings_section_calendar))
        ToggleRow(
            title = stringResource(R.string.settings_automatic_switching),
            desc = stringResource(R.string.settings_automatic_switching_desc, stringResource(ThemeManager.scheduled.label)),
            value = settings.auto,
            focus = focus,
        ) {
            save(jobs, resources) { SeasonalThemePreferences.setAuto(context, !settings.auto) }
        }
        ValueRow(
            title = stringResource(R.string.settings_labour_day),
            desc = stringResource(R.string.settings_labour_day_desc),
            value = stringResource(settings.labourDay.label),
        ) {
            val days = LabourDay.entries
            TvDialogs.menu(resources.getString(R.string.settings_labour_day), days.map { resources.getString(it.label) }) { i ->
                save(jobs, resources) { SeasonalThemePreferences.setLabourDay(context, days[i]) }
            }
        }

        Section(stringResource(R.string.settings_section_theme))
        val picker = remember { BringIntoViewRequester() }
        Column(Modifier.bringIntoViewRequester(picker)) {
            ThemePreview(previewed ?: current, held = !settings.auto, previewing = previewed != null && previewed != current)
            ThemeCards(
                current = current,
                onPreview = { theme ->
                    previewed = theme
                    // The list scrolls only far enough for the focused card, which can leave the preview it drives cut off.
                    if (theme != null) jobs.launch { picker.bringIntoView() }
                },
            ) { theme ->
                save(jobs, resources) { ThemeManager.apply(context, theme) }
            }
        }
        Section(stringResource(R.string.settings_section_wallpaper))
        ValueRow(
            title = stringResource(R.string.settings_wallpaper_order),
            desc = stringResource(R.string.settings_wallpaper_order_desc),
            value = stringResource(settings.order.label),
        ) {
            val orders = WallpaperOrder.entries
            TvDialogs.menu(resources.getString(R.string.settings_wallpaper_order), orders.map { resources.getString(it.label) }) { i ->
                save(jobs, resources) { SeasonalThemePreferences.setOrder(context, orders[i]) }
            }
        }
        if (Profiles.active()?.kids != true) {
            ToggleRow(
                title = stringResource(R.string.settings_glamour_photos),
                desc = stringResource(R.string.settings_glamour_photos_desc),
                value = glamourAllowed(),
                focus = null,
            ) {
                setGlamourPhotos(!glamourAllowed())
            }
        }
        LocalWallpapersRow(
            onRescan = {
                jobs.launch {
                    WallpaperLibrary.scan(context)
                    TransientStatus.show(
                        resources.getQuantityString(
                            R.plurals.settings_wallpapers_found,
                            WallpaperLibrary.localCount,
                            WallpaperLibrary.localCount,
                        ),
                    )
                }
            },
            onRemove = { jobs.launch { WallpaperLibrary.removeLocal(context) } },
        )
    }
}

/** A failed write leaves the saved settings, and so the screen, as they were; the viewer hears why nothing changed. */
private fun save(
    scope: CoroutineScope,
    resources: Resources,
    write: suspend () -> Unit,
) {
    scope.launch {
        try {
            write()
        } catch (_: IOException) {
            TransientStatus.show(resources.getString(R.string.settings_theme_not_saved))
        }
    }
}

/** The theme on screen, or the focused card's: its wallpaper as it shows now, its name, what holds it and its colours. */
@Composable
private fun ThemePreview(
    theme: SeasonalTheme,
    held: Boolean,
    previewing: Boolean,
) {
    Row(
        Modifier.padding(horizontal = RowInset, vertical = ThemeSpec.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(PreviewWidth)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                .border(ThemeSpec.Focus.idleWidth, ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.cornerLg))
                .specularTopEdge(alpha = 0.85f),
        ) {
            ThemeAmbience(theme, Modifier.fillMaxSize(), style = AmbienceStyle.CARD)
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.42f to androidx.compose.ui.graphics.Color.Transparent,
                        1f to ThemeSemantics.stage.copy(alpha = 0.92f),
                    ),
                ),
            )
            Text(
                stringResource(theme.label),
                fontSize = ThemeSpec.Type.titleL,
                fontFamily = ThemeSpec.Font.display,
                fontWeight = FontWeight.SemiBold,
                color = ThemeSemantics.onMedia,
                style = TextStyle(shadow = ThemeSemantics.onMediaShadow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(ThemeSpec.Space.lg),
            )
        }
        Spacer(Modifier.width(ThemeSpec.Space.lg))
        Column(verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md)) {
            Text(
                stringResource(
                    when {
                        previewing -> R.string.settings_theme_previewing
                        held -> R.string.settings_theme_held
                        else -> R.string.settings_theme_from_calendar
                    },
                ),
                fontSize = ThemeSpec.Type.meta,
                color = ThemeSemantics.textSecondary,
                maxLines = 2,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs)) {
                with(theme.palette) { listOf(surface, primary, secondary, accent, textPrimary) }.forEach {
                    Box(
                        Modifier
                            .size(SwatchSize)
                            .clip(RoundedCornerShape(ThemeSpec.Card.cornerXs))
                            .background(it)
                            .border(ThemeSpec.Focus.idleWidth, ThemeSemantics.hairline, RoundedCornerShape(ThemeSpec.Card.cornerXs)),
                    )
                }
            }
            Box(
                Modifier
                    .width(PreviewWidth * 0.6f)
                    .height(ThemeSpec.Space.hair)
                    .background(
                        Brush.horizontalGradient(
                            listOf(theme.palette.accent, theme.palette.secondary, androidx.compose.ui.graphics.Color.Transparent),
                        ),
                    ),
            )
        }
    }
}

/**
 * One card per theme. Focus previews a theme in [ThemePreview] above; OK holds it, which turns automatic switching
 * off. Entering the row lands on the theme on screen.
 */
@Composable
private fun ThemeCards(
    current: SeasonalTheme,
    onPreview: (SeasonalTheme?) -> Unit,
    onPick: (SeasonalTheme) -> Unit,
) {
    val onScreen = remember { FocusRequester() }
    Row(
        Modifier
            .fillMaxWidth()
            .onFocusChanged { if (!it.hasFocus) onPreview(null) }
            .restoreRowFocus(onScreen)
            .focusGroup()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = RowInset, vertical = ThemeSpec.Space.sm),
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        SeasonalTheme.entries.forEach { theme ->
            val selected = theme == current
            var focused by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(ThemeSpec.Card.cornerLg)
            Box(
                Modifier
                    .width(CardWidth)
                    .height(CardHeight)
                    .then(if (selected) Modifier.focusRequester(onScreen) else Modifier)
                    .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact))
                    .clip(shape)
                    .focusRing(focused, shape, idle = if (selected) ThemeSemantics.accent else ThemeSemantics.hairline)
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused) onPreview(theme)
                    }.clickableTv { onPick(theme) },
            ) {
                // The preset is the picture. The name and state sit on the photograph, so the row
                // reads as a filmstrip of worlds rather than a row of framed thumbnails.
                ThemeAmbience(theme, Modifier.fillMaxSize(), style = AmbienceStyle.CARD)
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0.42f to androidx.compose.ui.graphics.Color.Transparent,
                            1f to ThemeSemantics.stage.copy(alpha = 0.92f),
                        ),
                    ),
                )
                if (selected) {
                    Text(
                        stringResource(R.string.weather_now),
                        fontSize = ThemeSpec.Type.micro,
                        fontFamily = ThemeSpec.Font.broadcast,
                        fontWeight = FontWeight.Bold,
                        color = ThemeSemantics.textInverse,
                        maxLines = 1,
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(ThemeSpec.Space.sm)
                                .clip(RoundedCornerShape(ThemeSpec.Card.cornerXs))
                                .background(ThemeSemantics.accent)
                                .padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.xs),
                    )
                }
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = ThemeSpec.Space.lg, vertical = ThemeSpec.Space.md),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
                ) {
                    Text(
                        stringResource(theme.label),
                        fontSize = ThemeSpec.Type.cardTitle,
                        fontFamily = ThemeSpec.Font.display,
                        fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = ThemeSemantics.onMedia,
                        style = TextStyle(shadow = ThemeSemantics.onMediaShadow),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                // A single accent seam marks the held theme without adding a second label.
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(if (selected || focused) ThemeSpec.Space.hair else 0.dp)
                        .background(if (focused) ThemeSemantics.focusRing else ThemeSemantics.accent),
                )
            }
        }
    }
}

/** Photos the viewer copied in: where they go, how many there are, and a rescan or a confirmed removal. */
@Composable
private fun LocalWallpapersRow(
    onRescan: () -> Unit,
    onRemove: () -> Unit,
) {
    val resources = LocalResources.current
    val folder = WallpaperLibrary.localFolder
    val count = WallpaperLibrary.localCount
    val title = stringResource(R.string.settings_your_wallpapers)
    ValueRow(
        title = title,
        desc =
            folder?.let { stringResource(R.string.settings_your_wallpapers_desc, it.absolutePath) }
                ?: stringResource(R.string.settings_your_wallpapers_unavailable),
        value =
            if (count >
                0
            ) {
                pluralStringResource(R.plurals.settings_wallpaper_count, count, count)
            } else {
                stringResource(R.string.settings_wallpapers_none)
            },
    ) {
        if (folder == null) return@ValueRow
        val rescan = resources.getString(R.string.settings_wallpapers_rescan)
        val actions = listOfNotNull(rescan, resources.getString(R.string.settings_wallpapers_remove_all).takeIf { count > 0 })
        TvDialogs.menu(title, actions, message = folder.absolutePath) { i ->
            if (actions[i] == rescan) {
                onRescan()
            } else {
                TvDialogs.confirm(
                    resources.getString(R.string.settings_wallpapers_remove_title),
                    message = resources.getQuantityString(R.plurals.settings_wallpapers_remove_message, count, count),
                    confirmLabel = resources.getString(R.string.settings_remove_2),
                    destructive = true,
                    onConfirm = onRemove,
                )
            }
        }
    }
}

private val PreviewWidth = 360.dp
private val CardWidth = 236.dp
private val CardHeight = 132.dp
private val SwatchSize = 24.dp
