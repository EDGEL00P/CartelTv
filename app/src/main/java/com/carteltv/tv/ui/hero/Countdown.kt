package com.carteltv.tv.ui.hero
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay

private const val SECOND_MS = 1_000L

/** The wall clock, re-read on each whole second so countdowns tick in step with it. */
@Composable
internal fun rememberTickingNowMs(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            // Never zero: a 0 delay skips the tick entirely and the clock drifts out of step.
            delay(((SECOND_MS - System.currentTimeMillis() % SECOND_MS) % SECOND_MS).coerceAtLeast(1L))
            now = System.currentTimeMillis()
        }
    }
    return now
}
