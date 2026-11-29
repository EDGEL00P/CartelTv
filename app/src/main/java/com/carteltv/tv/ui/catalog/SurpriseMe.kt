package com.carteltv.tv.ui.catalog

import kotlin.random.Random

/**
 * The title Surprise me opens: a random pick from [items], never [avoid] while the list holds another
 * choice, so two presses never land on the same title. Null when there is nothing to open.
 */
internal fun <T> surprisePick(
    items: List<T>,
    avoid: T? = null,
    random: Random = Random.Default,
): T? {
    if (items.isEmpty()) return null
    val choices = if (avoid == null) items else items.filter { it != avoid }.ifEmpty { items }
    return choices[random.nextInt(choices.size)]
}
