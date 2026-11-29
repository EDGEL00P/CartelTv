package com.carteltv.tv.ui.sports

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The Sports board's league filter, shared with the top bar: the leagues open beneath the Sports title instead of
 * taking a row of the page, so the board itself starts with the games.
 */
internal object SportsNav {
    /** The key the board uses for golf, racing and tennis, which come from their own feeds rather than a league. */
    const val FIELD = "Field"

    data class League(
        val key: String,
        val label: String,
        val logo: String?,
    )

    /** The leagues the board has, in catalogue order. The board publishes them; the bar lists them. */
    var leagues by mutableStateOf<List<League>>(emptyList())

    /** The league the board shows; null is every league. */
    var league by mutableStateOf<String?>(null)

    /** Set by the bar's Leagues action; the board opens its league picker and clears it. */
    var manageRequested by mutableStateOf(false)
}
