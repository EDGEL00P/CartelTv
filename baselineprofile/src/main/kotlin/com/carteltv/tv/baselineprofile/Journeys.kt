package com.carteltv.tv.baselineprofile

import android.view.KeyEvent
import androidx.benchmark.macro.MacrobenchmarkScope

const val TARGET_PACKAGE = "com.carteltv.tv"

/**
 * Cold start into Home, then D-pad around the rails the way a viewer does. Nothing is selected, so
 * the journey never opens a player or needs a signed-in provider.
 */
fun MacrobenchmarkScope.launchAndBrowseHome() {
    pressHome()
    startActivityAndWait()
    device.waitForIdle()
    repeat(4) { device.pressDPadDown(); device.waitForIdle() }
    repeat(6) { device.pressDPadRight(); device.waitForIdle() }
    repeat(3) { device.pressDPadDown(); device.waitForIdle() }
    repeat(6) { device.pressDPadLeft(); device.waitForIdle() }
    repeat(4) { device.pressDPadUp(); device.waitForIdle() }
}

// Titles to the right of Home in the top bar (ShellChrome): Live, Sports, Movies & TV.
private const val LIVE_TAB = 1
private const val ON_DEMAND_TAB = 3

/** Cold start, pick a top-bar title the way the remote does, then step down into its page. */
private fun MacrobenchmarkScope.launchAndOpen(stepsRightOfHome: Int) {
    pressHome()
    startActivityAndWait()
    device.waitForIdle()
    device.pressDPadUp(); device.waitForIdle()
    repeat(stepsRightOfHome) { device.pressDPadRight(); device.waitForIdle() }
    device.pressDPadCenter(); device.waitForIdle()
    device.pressDPadDown(); device.waitForIdle()
}

/** Page through Live TV: guide DB reads, program rendering and channel-card composition. */
fun MacrobenchmarkScope.launchAndBrowseGuide() {
    launchAndOpen(LIVE_TAB)
    repeat(5) { device.pressDPadDown(); device.waitForIdle() }
    repeat(3) { device.pressDPadRight(); device.waitForIdle() }
}

/** Browse the Movies rails: the shared deck stage, its hero swaps and poster loading. */
fun MacrobenchmarkScope.launchAndBrowseOnDemand() {
    launchAndOpen(ON_DEMAND_TAB)
    repeat(8) { device.pressDPadRight(); device.waitForIdle() }
    repeat(3) { device.pressDPadDown(); device.waitForIdle() }
    repeat(4) { device.pressDPadLeft(); device.waitForIdle() }
}

/**
 * Open Live TV, then exercise channel-up/down handling. Precompiles guide composition and remote
 * routing; with a configured provider this also reaches the channel list.
 */
fun MacrobenchmarkScope.launchAndChannelZap() {
    launchAndOpen(LIVE_TAB)
    repeat(3) {
        device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_UP); device.waitForIdle()
        device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_DOWN); device.waitForIdle()
    }
}
