package com.carteltv.tv.ui.live

import com.carteltv.tv.R
import android.content.Context
import com.carteltv.tv.AppScope
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.EpgIndexDatabase
import com.carteltv.tv.data.xtream.EpgSync
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.TvDialogs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lets the viewer say which guide channel a stream is, when matching got it wrong or found nothing. */
internal fun showFixGuide(
    ctx: Context,
    client: XtreamClient,
    stream: XtreamClient.LiveStream,
) {
    val name = GuideModel.displayName(stream.name)
    if (stream.streamId !in AppPreferences.epgOverrides) {
        searchGuide(ctx.applicationContext, client, stream)
        return
    }
    TvDialogs.menu(ctx.getString(R.string.guide_fix_title, name), listOf(ctx.getString(R.string.guide_fix_choose), ctx.getString(R.string.guide_fix_match_auto))) { i ->
        if (i == 0) {
            searchGuide(ctx.applicationContext, client, stream)
        } else {
            applyGuide(ctx.applicationContext, client, stream.streamId, null)
        }
    }
}

private fun searchGuide(
    ctx: Context,
    client: XtreamClient,
    stream: XtreamClient.LiveStream,
) {
    TvDialogs.input(
        ctx.getString(R.string.guide_fix_find, GuideModel.displayName(stream.name)),
        initial = GuideModel.cleanName(stream.name),
        hint = ctx.getString(R.string.guide_fix_channel_name),
    ) { query ->
        AppScope.io.launch {
            val hits = runCatching { EpgIndexDatabase.get(ctx).searchGuideChannels(query) }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                if (hits.isEmpty()) {
                    TransientStatus.show(ctx.getString(R.string.guide_fix_no_match, query))
                } else {
                    TvDialogs.menu(ctx.getString(R.string.guide_fix_channels), hits.map { (id, guideName) -> ctx.getString(R.string.guide_fix_result, guideName, id) }) { i ->
                        applyGuide(ctx, client, stream.streamId, hits[i].first)
                    }
                }
            }
        }
    }
}

/** Saves (or with null clears) the override and reads the guides again so it takes effect. */
private fun applyGuide(
    ctx: Context,
    client: XtreamClient,
    streamId: Long,
    guideId: String?,
) {
    val overrides = AppPreferences.epgOverrides
    AppPreferences.epgOverrides = if (guideId == null) overrides - streamId else overrides + (streamId to guideId)
    TransientStatus.show(ctx.getString(R.string.guide_fix_updating))
    AppScope.io.launch {
        runCatching { EpgIndexDatabase.get(ctx).resetStreamGuide(streamId) }
        val updated = EpgSync.refreshIfDue(ctx, client, force = true)
        withContext(Dispatchers.Main) {
            GuideData.forget(streamId)
            TransientStatus.show(if (updated) ctx.getString(R.string.guide_fix_updated) else ctx.getString(R.string.guide_fix_saved_pending))
        }
    }
}
