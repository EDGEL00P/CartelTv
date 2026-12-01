@file:UnstableApi

package com.carteltv.tv.engine.stability

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Load errors on a film or episode: stock, except that a progressive file whose request could not be opened is
 * failed instead of retried once the file has been read from.
 *
 * Media3 retries such a load from the byte the previous request had reached, not the one that was asked for
 * (androidx/media#3440, open), so a seek or a resume that meets a dropped or refused connection carries on from
 * somewhere else in the file. Failing the load hands it to the player screen, which prepares again at the position
 * the viewer asked for under its own retry rules.
 *
 * The first request of a file has no earlier position to fall back to and keeps the stock retries, as do HLS and
 * DASH, whose segments are requested whole.
 */
class TitleLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (retriesFromWrongByte(loadErrorInfo)) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)

    private fun retriesFromWrongByte(info: LoadErrorHandlingPolicy.LoadErrorInfo): Boolean {
        val load = info.mediaLoadData
        // Only a progressive file loads media without naming a track; a segment always names its own.
        val progressive = load.dataType == C.DATA_TYPE_MEDIA && load.trackType == C.TRACK_TYPE_UNKNOWN && load.trackFormat == null
        // Nothing read and no duration yet: the file's first request.
        val firstRequest = info.loadEventInfo.bytesLoaded == 0L && load.mediaEndTimeMs == C.TIME_UNSET
        return progressive && !firstRequest && failedToOpen(info.exception)
    }

    private fun failedToOpen(error: Throwable): Boolean {
        var t: Throwable? = error
        while (t != null) {
            if (t is HttpDataSource.HttpDataSourceException && t.type == HttpDataSource.HttpDataSourceException.TYPE_OPEN) return true
            t = t.cause
        }
        return false
    }
}
