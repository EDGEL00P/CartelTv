package com.carteltv.tv.recording

import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteException
import android.util.Log
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.EpgIndexDatabase
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.XtreamClient
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString

/**
 * Series link: a standing "every airing of this programme on this channel" rule. Each airing is an ordinary
 * [RecordingScheduler] job that names its series. A guide sync, the app start and the daily scan book the airings
 * the guide has listed since; stopping a series cancels the airings it booked that have not started.
 */
object SeriesRecordings {

    @Serializable
    data class Series(val provider: String, val streamId: Long, val channel: String, val title: String) {
        val key: String get() = key(provider, streamId, title)
    }

    private const val TAG = "SeriesRecordings"
    private const val KEY_SERIES = "record_series"

    /** "series key|startMs" of every airing booked, so an airing cancelled on its own is not booked again. */
    private const val KEY_BOOKED = "record_series_booked"

    /** Bounds a title as broad as "News" on a channel that airs it every hour. */
    private const val MAX_BOOKED_AHEAD = 40
    private const val KEEP_BOOKED_MS = 24 * 3600_000L

    private val NOT_LETTER_OR_DIGIT = Regex("[^\\p{L}\\p{N}]+")

    private fun sp(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences("carteltv_alerts", Context.MODE_PRIVATE)

    /** Case, punctuation and the guide's "New:" / "(R)" tags do not split a series. */
    private fun titleKey(title: String): String {
        val clean = GuideModel.cleanTitle(title).lowercase()
        return clean.replace(NOT_LETTER_OR_DIGIT, "").ifEmpty { clean }
    }

    private fun key(provider: String, streamId: Long, title: String) = "$provider|$streamId|${titleKey(title)}"

    /** The stored series; an unreadable list counts as none, so the next change writes a clean one. */
    private fun all(ctx: Context): List<Series> {
        val raw = sp(ctx).getString(KEY_SERIES, null) ?: return emptyList()
        return try {
            HttpSupport.json.decodeFromString<List<Series>>(raw)
        } catch (e: SerializationException) {
            Log.w(TAG, "stored series unreadable", e)
            emptyList()
        }
    }

    private fun save(ctx: Context, series: List<Series>) {
        sp(ctx).edit().putString(KEY_SERIES, HttpSupport.json.encodeToString(series)).apply()
    }

    private fun booked(ctx: Context): Set<String> = sp(ctx).getStringSet(KEY_BOOKED, emptySet()).orEmpty()

    fun records(ctx: Context, provider: String, streamId: Long, title: String): Boolean =
        all(ctx).any { it.key == key(provider, streamId, title) }

    /** Sets the series and books the airings the guide already lists. Returns how many it booked. */
    @Synchronized
    fun start(ctx: Context, client: XtreamClient, series: Series): Int {
        val current = all(ctx)
        if (current.none { it.key == series.key }) save(ctx, current + series)
        return book(ctx, client, series)
    }

    /** Drops the series and the airings it booked that have not started. A capture already running finishes. */
    @Synchronized
    fun stop(ctx: Context, provider: String, streamId: Long, title: String) {
        val key = key(provider, streamId, title)
        save(ctx, all(ctx).filterNot { it.key == key })
        RecordingScheduler.all().filter { it.series == key }.forEach { RecordingScheduler.cancel(ctx, it.id) }
        sp(ctx).edit().putStringSet(KEY_BOOKED, booked(ctx).filterNot { it.startsWith("$key|") }.toSet()).apply()
    }

    /** Books the airings listed since the last pass, for every series on the active provider. */
    @Synchronized
    fun sync(ctx: Context) {
        val provider = AppPreferences.provider.activeProvider()?.id ?: return
        val client = ProviderSession.current ?: return
        all(ctx).filter { it.provider == provider }.forEach { book(ctx, client, it) }
    }

    /**
     * Books every listed airing of [series] that is still ahead, not booked before and clear of other recordings.
     * A clashing airing stays unbooked and is tried again on the next pass.
     */
    private fun book(ctx: Context, client: XtreamClient, series: Series): Int {
        val now = System.currentTimeMillis()
        val listed = try {
            EpgIndexDatabase.get(ctx).programsFor(series.streamId, now)
        } catch (e: SQLiteException) {
            // The guide database is being rebuilt or is unreadable; the next pass reads it again.
            Log.w(TAG, "guide unreadable", e)
            return 0
        }
        val padBeforeMs = AppPreferences.general.recPadBeforeMin * 60_000L
        val padAfterMs = AppPreferences.general.recPadAfterMin * 60_000L
        val wanted = titleKey(series.title)
        val booked = booked(ctx).filterTo(HashSet()) {
            (it.substringAfterLast('|').toLongOrNull() ?: 0L) > now - KEEP_BOOKED_MS
        }
        var ahead = RecordingScheduler.all().count { it.series == series.key }
        var added = 0
        for (e in listed) {
            if (ahead >= MAX_BOOKED_AHEAD) break
            val start = e.startTs?.toLongOrNull()?.times(1000L) ?: continue
            val stop = e.stopTs?.toLongOrNull()?.times(1000L) ?: continue
            val title = GuideModel.cleanTitle(e.title?.trim().orEmpty())
            val mark = "${series.key}|$start"
            // An airing whose padded start has passed is on now, or its booked capture has already begun.
            if (stop <= start || start - padBeforeMs <= now || titleKey(title) != wanted || mark in booked) continue
            if (RecordingScheduler.clashes(start - padBeforeMs, stop + padAfterMs)) continue
            RecordingScheduler.schedule(
                ctx, "${series.channel} · $title", client.liveUrl(series.streamId), start, stop - start,
                series = series.key,
            )
            booked += mark
            ahead++
            added++
        }
        sp(ctx).edit().putStringSet(KEY_BOOKED, booked).apply()
        return added
    }
}
