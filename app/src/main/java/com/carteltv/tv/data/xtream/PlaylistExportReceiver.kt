package com.carteltv.tv.data.xtream

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.carteltv.tv.AppScope
import kotlinx.coroutines.launch

/** Debug trigger for the same export the settings row writes, so automation can pull it over adb. */
class PlaylistExportReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val client = ProviderSession.current ?: return
        val pending = goAsync()
        val appContext = context.applicationContext
        AppScope.io.launch {
            try {
                PlaylistExport.write(appContext.cacheDir, client)
            } finally {
                pending.finish()
            }
        }
    }
}
