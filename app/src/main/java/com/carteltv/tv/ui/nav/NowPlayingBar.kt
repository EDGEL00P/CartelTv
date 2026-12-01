package com.carteltv.tv.ui.nav

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.carteltv.tv.R
import com.carteltv.tv.data.apps.InstalledAppsCache
import com.carteltv.tv.data.media.NowPlaying
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.components.rememberAppIcon
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.focusElevation
import com.carteltv.tv.ui.theme.focusLift
import com.carteltv.tv.ui.theme.focusScaleState

private val ControlShape = RoundedCornerShape(ThemeSpec.Card.cornerSm)

private val ArtShape = RoundedCornerShape(ThemeSpec.Card.cornerXs)

private val ArtSize = 22.dp

/**
 * What another app is playing, on the bar between the titles and the clock: the track opens its app, and the
 * buttons are that app's remote. It takes only the room the titles leave, so a long title ends in an ellipsis.
 */
@Composable
internal fun NowPlayingControls(
    track: NowPlaying.Track,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val described = listOfNotNull(track.title, track.subtitle).joinToString(", ")
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs, Alignment.End),
    ) {
        BarControl(described, { AppLauncher.openApp(ctx, track.packageName) }, Modifier.weight(1f, fill = false)) { focused ->
            Row(
                Modifier.padding(start = ThemeSpec.Space.sm, end = ThemeSpec.Space.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
            ) {
                TrackArt(track)
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(track.title) }
                        track.subtitle?.let {
                            append("  ")
                            withStyle(SpanStyle(color = if (focused) Color.Unspecified else ThemeSemantics.textSecondary)) { append(it) }
                        }
                    },
                    fontSize = ThemeSpec.Type.micro,
                    fontFamily = ThemeSpec.Font.broadcast,
                    fontWeight = FontWeight.Medium,
                    color = ThemeSemantics.controlInk(focused),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (track.canPrevious) {
            IconControl(R.drawable.ph_skip_back, stringResource(R.string.now_playing_previous), NowPlaying::previous)
        }
        if (track.playing) {
            IconControl(R.drawable.ph_pause, stringResource(R.string.now_playing_pause), NowPlaying::togglePlay)
        } else {
            IconControl(R.drawable.ph_play, stringResource(R.string.now_playing_play), NowPlaying::togglePlay)
        }
        if (track.canNext) {
            IconControl(R.drawable.ph_skip_forward, stringResource(R.string.now_playing_next), NowPlaying::next)
        }
    }
}

/** The session's own artwork, else the artwork it links to, else the playing app's icon. */
@Composable
private fun TrackArt(track: NowPlaying.Track) {
    val art = Modifier.size(ArtSize).clip(ArtShape)
    val bitmap = remember(track.art) { track.art?.asImageBitmap() }
    when {
        bitmap != null -> {
            Image(bitmap, contentDescription = null, modifier = art, contentScale = ContentScale.Crop)
        }

        track.artUrl != null -> {
            AsyncImage(track.artUrl, contentDescription = null, modifier = art, contentScale = ContentScale.Crop)
        }

        else -> {
            val app = InstalledAppsCache.apps.firstOrNull { it.packageName == track.packageName }
            val icon = app?.let { rememberAppIcon(it) }
            if (icon != null) Image(icon, contentDescription = null, modifier = art, contentScale = ContentScale.Fit)
        }
    }
}

@Composable
private fun RowScope.IconControl(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
) {
    BarControl(label, onClick, Modifier.size(TitleHeight)) { focused -> PhosphorIcon(icon, ThemeSemantics.controlInk(focused), 16.dp) }
}

/**
 * A bar button without the hairline a page control rests on: at rest it is only its content on the bar, and
 * focused it fills and lifts like the titles beside it.
 */
@Composable
private fun BarControl(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
    content: @Composable (focused: Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier
            .height(TitleHeight)
            .focusLift(focusScaleState(focused, ThemeSpec.Focus.liftCompact))
            .focusElevation(focused, ControlShape)
            .clip(ControlShape)
            .background(ThemeSemantics.controlFill(focused, rest = Color.Transparent))
            .semantics { contentDescription = label }
            .clickableTv(interaction, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content(focused)
    }
}
