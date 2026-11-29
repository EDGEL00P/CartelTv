package com.carteltv.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage

/**
 * A team's mark on a dark or team-coloured plate. ESPN's standard marks are drawn for white and vanish
 * into a plate of the team's own colour, so its "500-dark" set is asked for first; a team without one
 * (some soccer, rugby and cricket sides) falls back to the standard mark.
 */
@Composable
internal fun TeamLogo(
    url: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    var source by remember(url) { mutableStateOf(darkTeamLogo(url)) }
    AsyncImage(
        model = source,
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = ContentScale.Fit,
        onError = { source = url },
    )
}

private fun darkTeamLogo(url: String): String =
    if ("espncdn.com/i/teamlogos/" in url) url.replaceFirst("/500/", "/500-dark/") else url
