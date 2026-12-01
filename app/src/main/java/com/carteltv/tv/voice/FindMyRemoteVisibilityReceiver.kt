package com.carteltv.tv.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Does nothing on purpose. `com.google.android.tv.remote.service` resolves the assistant package
 * through its UID, and its only `<queries>` entry is `FIND_MY_REMOTE`; declaring an exported
 * component that matches that action is what makes this package visible to it.
 */
class FindMyRemoteVisibilityReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) = Unit
}
