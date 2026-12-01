package com.carteltv.tv.ui.sports
import androidx.annotation.DrawableRes
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.espn.LeagueCatalog
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.nav.cardSurface
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.floatingPane

@Composable
internal fun DialogButton(
    label: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier
            .fillMaxWidth()
            .cardSurface(focused)
            .clickableTv(interaction, onClick = onClick)
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            PhosphorIcon(icon, ThemeSemantics.textEmphatic, 20.dp)
            Spacer(Modifier.width(ThemeSpec.Space.cozy))
        }
        Text(
            label,
            fontSize = ThemeSpec.Type.body,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.textEmphatic,
            // An action names what it acts on ("Record every Washington game"); it wraps rather than lose the end.
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        // A long detail must not push the label out of the row: it gets a ceiling and ellipsizes.
        detail?.let {
            Text(
                it,
                fontSize = ThemeSpec.Type.meta,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = ThemeSpec.Space.cozy).widthIn(max = 220.dp),
            )
        }
    }
}

/** Makes one league the board's favourite; the filled bookmark marks the one that is set. */
@Composable
private fun FavouriteToggle(
    on: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        Modifier
            .fillMaxHeight()
            .cardSurface(focused)
            .clickableTv(interaction, onClick = onClick)
            .semantics { selected = on }
            .padding(horizontal = ThemeSpec.Space.md),
        contentAlignment = Alignment.Center,
    ) {
        PhosphorIcon(
            if (on) R.drawable.ph_bookmark_simple_fill else R.drawable.ph_bookmark_simple,
            ThemeSemantics.textEmphatic,
            20.dp,
            label = stringResource(R.string.settings_favourite_league),
        )
    }
}

/**
 * The finder's reasons are written for debugging ("guide: both teams in the title with a vs/at, at game"). The viewer
 * only needs to know why a channel is offered.
 */
@Composable internal fun matchReasonLabel(reason: String): String =
    when {
        reason.startsWith("guide:") -> stringResource(R.string.sports_on_guide_now)
        else -> reason.replaceFirstChar { it.uppercase() }
    }

/**
 * The sheet the sports, guide and YouTube menus open on, in the house dialog chrome. [subtitle] is a plate line
 * (time · channel, league · network) in the broadcast face; [message] is long-form copy in the reading face,
 * kept to three lines so a programme description is read rather than ellipsized away.
 */
@Composable
internal fun DialogFrame(
    title: String,
    subtitle: String?,
    onDismiss: () -> Unit,
    message: String? = null,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .widthIn(max = 680.dp)
                .heightIn(max = 470.dp)
                .floatingPane(RoundedCornerShape(ThemeSpec.Card.cornerLg))
                .padding(ThemeSpec.Space.lg),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        ) {
            Text(
                title,
                fontSize = ThemeSpec.Type.title,
                fontWeight = FontWeight.Bold,
                color = ThemeSemantics.textEmphatic,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.let {
                Text(
                    it,
                    fontSize = ThemeSpec.Type.meta,
                    fontFamily = ThemeSpec.Font.broadcast,
                    color = ThemeSemantics.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            message?.let {
                Text(
                    it,
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.textSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(ThemeSpec.Space.xs))
            // The options can outgrow a 1080p screen, so they scroll under a fixed title instead of being clipped.
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
            ) { content() }
        }
    }
}

/**
 * Switch leagues on or off and mark a favourite. Leagues sit under their sport, fighting first, each with one press
 * to switch the whole sport; the country sets above them replace the list in one go.
 */
@Composable
fun LeaguePicker(
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
) {
    var enabled by remember {
        mutableStateOf(LeagueCatalog.enabled(AppPreferences.player.activeLeagues).map { it.first }.toSet())
    }
    var fav by remember { mutableStateOf(AppPreferences.sports.sportsFavoriteLeague) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { suspendRunCatching { first.awaitFocus() } }
    val sports = remember { LeagueCatalog.BY_SPORT }
    val firstLeague =
        sports
            .first()
            .second
            .first()
            .first
    val fullSpan: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

    // The board needs at least one league, so the last one cannot be switched off.
    fun save(next: Set<String>) {
        if (next.isEmpty()) return
        enabled = next
        AppPreferences.player.activeLeagues =
            LeagueCatalog.ALL_LEAGUES
                .map { it.first }
                .filter { it in next }
                .joinToString(",")
        onChanged()
    }

    DialogFrame(
        stringResource(R.string.sports_leagues),
        stringResource(R.string.sports_enabled_count, enabled.size, LeagueCatalog.ALL_LEAGUES.size),
        onDismiss,
        message = stringResource(R.string.sports_league_help),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.heightIn(max = 460.dp),
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
            verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
        ) {
            sports.forEach { (sport, leagues) ->
                val keys = leagues.map { it.first }
                val on = keys.count { it in enabled }
                item(key = "sport:" + sport.name, span = fullSpan, contentType = "header") {
                    PickerHeader(sport.title, stringResource(R.string.sports_enabled_count, on, keys.size))
                }
                item(key = "all:" + sport.name, contentType = "feed") {
                    val all = on == keys.size
                    DialogButton(
                        label = stringResource(R.string.sports_all_sport, sport.title),
                        detail = if (all) stringResource(R.string.sports_turn_off) else stringResource(R.string.sports_turn_on),
                    ) {
                        save(if (all) enabled - keys.toSet() else enabled + keys)
                    }
                }
                items(leagues, key = { it.first }, contentType = { "feed" }) { (label, _) ->
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
                        DialogButton(
                            label = LeagueCatalog.displayName(label),
                            detail =
                                if (label in
                                    enabled
                                ) {
                                    stringResource(R.string.settings_on)
                                } else {
                                    stringResource(R.string.settings_off_2)
                                },
                            modifier = Modifier.weight(1f).let { if (label == firstLeague) it.focusRequester(first) else it },
                        ) {
                            save(if (label in enabled) enabled - label else enabled + label)
                        }
                        FavouriteToggle(on = fav == label) {
                            fav = if (fav == label) "" else label
                            AppPreferences.sports.sportsFavoriteLeague = fav
                            onChanged()
                        }
                    }
                }
            }
            item(key = "regions", span = fullSpan, contentType = "header") {
                PickerHeader(stringResource(R.string.sports_country_sets), stringResource(R.string.sports_replace_list))
            }
            items(LeagueCatalog.REGIONS, key = { "region:" + it.first }, contentType = { "feed" }) { (region, labels) ->
                DialogButton(label = region, detail = stringResource(R.string.sports_league_count, labels.size)) { save(labels.toSet()) }
            }
        }
    }
}

/** A sport's heading in the league manager, with how many of its leagues are on. */
@Composable
private fun PickerHeader(
    title: String,
    count: String,
) {
    Row(Modifier.fillMaxWidth().padding(top = ThemeSpec.Space.sm), verticalAlignment = Alignment.Bottom) {
        Text(
            title,
            fontSize = ThemeSpec.Type.label,
            fontFamily = ThemeSpec.Font.broadcast,
            fontWeight = FontWeight.Bold,
            color = ThemeSemantics.accent,
            modifier = Modifier.weight(1f),
        )
        Text(count, fontSize = ThemeSpec.Type.meta, color = ThemeSemantics.textTertiary)
    }
}
