package com.carteltv.tv.data.tif

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.net.Uri
import android.util.Log
import com.carteltv.tv.AppScope
import com.carteltv.tv.MainActivity
import com.carteltv.tv.PlayerHostActivity
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.espn.LeagueChannels
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.EventSlots
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.LiveChannels
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.engine.stability.BackgroundWorkScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * CartelTV's channel on the Android TV home screen: one preview channel on the Channels row whose cards
 * are the events on now and the channels the leagues run, each opening the player through [PlayerHostActivity].
 * Published from the provider's own list, so a signed-out account leaves nothing behind, and refreshed on a
 * quiet cadence while the app runs.
 *
 * A new preview channel is not on the row until the system makes it browsable; the first ask a package
 * makes is approved, and it goes out right here ([TvContract.requestChannelBrowsable]).
 */
object HomeChannels {
    private const val TAG = "HomeChannels"

    /** One channel keeps the row one logo; the cards under it carry the content. */
    private const val CHANNEL_NAME = "Live TV"
    private const val MAX_PROGRAMS = 12

    /** How often the cards refresh while the app runs: events rotate and kickoff times move. */
    private const val REFRESH_MS = 30 * 60_000L

    // The preview programme's content type, as the TV provider's contract numbers it. The contract hides
    // these on the platform jar (@Hide ProgramColumns), but the values are its own and fixed since API 26.
    private const val PROGRAM_TYPE_EVENT = 5
    private const val PROGRAM_TYPE_CHANNEL = 6

    /** The channel logo tile renders at this square size; the launcher icon is drawn onto it. */
    private const val LOGO_SIZE = 256

    /** A card the viewer can tap: what it opens, what it says, and when it is on. */
    private data class Card(
        val refId: String,
        val title: String,
        val startMs: Long,
        val stopMs: Long,
        val poster: String?,
        val live: Boolean,
        val type: Int,
    )

    /** Kicks the quiet loop: waits for a signed-in provider, publishes, keeps it fresh. */
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        AppScope.io.launch(BackgroundWorkScheduler.quiet) {
            var publishedFor: XtreamClient? = null
            while (true) {
                val client = ProviderSession.current
                when {
                    client == null -> {
                        publishedFor = null
                        removeOurs(app)
                        delay(5 * 60_000L)
                    }

                    client === publishedFor -> {
                        delay(REFRESH_MS)
                    }

                    else -> {
                        publishedFor = client
                        publish(app, client)
                        delay(REFRESH_MS)
                    }
                }
            }
        }
    }

    /** Writes our channel and its cards; a channel the system has not made browsable yet gets its ask. */
    private suspend fun publish(
        app: Context,
        client: XtreamClient,
    ) = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val resolver = app.contentResolver
            val now = System.currentTimeMillis()
            val channel = upsertChannel(resolver, app) ?: return@suspendRunCatching

            val streams = LiveChannels.all(client, force = false)
            val cards = cardsOf(streams, now)

            // Programme rows keyed by the stream ref, so a refresh rewrites what changed and drops the rest.
            val ours = programsOf(resolver, channel.id)
            val keepRefs = cards.map { it.refId }.toSet()
            ours.forEach { (ref, row) ->
                if (ref !in keepRefs) resolver.delete(programUri(row), null)
            }
            for (card in cards) {
                val row = ours[card.refId]
                val values = cardValues(channel.id, card, app, client)
                if (row == null) {
                    resolver.insert(TvContract.PreviewPrograms.CONTENT_URI, values)
                } else {
                    resolver.update(programUri(row), values, null, null)
                }
            }

            // Off the row until the system's own policy makes it browsable; the first ask is approved.
            if (!channel.browsable && AppPreferences.general.homeChannelAskedId != channel.id) {
                TvContract.requestChannelBrowsable(app, channel.id)
                AppPreferences.general.homeChannelAskedId = channel.id
            }
        }.onFailure { Log.w(TAG, "publish failed", it) }
    }

    private class ChannelRow(
        val id: Long,
        val browsable: Boolean,
    )

    /** One "Live TV" preview channel, in our package, by name; null when the provider refuses the write. */
    private fun upsertChannel(
        resolver: android.content.ContentResolver,
        app: Context,
    ): ChannelRow? {
        val existing =
            resolver
                .query(
                    TvContract.Channels.CONTENT_URI,
                    arrayOf(
                        TvContract.Channels._ID,
                        TvContract.Channels.COLUMN_PACKAGE_NAME,
                        TvContract.Channels.COLUMN_DISPLAY_NAME,
                        TvContract.Channels.COLUMN_BROWSABLE,
                    ),
                    null,
                    null,
                    null,
                )?.use { c ->
                    val idAt = c.getColumnIndexOrThrow(TvContract.Channels._ID)
                    val pkgAt = c.getColumnIndexOrThrow(TvContract.Channels.COLUMN_PACKAGE_NAME)
                    val nameAt = c.getColumnIndexOrThrow(TvContract.Channels.COLUMN_DISPLAY_NAME)
                    val browsableAt = c.getColumnIndexOrThrow(TvContract.Channels.COLUMN_BROWSABLE)
                    var found: ChannelRow? = null
                    while (c.moveToNext()) {
                        if (c.getString(pkgAt) == app.packageName && c.getString(nameAt) == CHANNEL_NAME) {
                            found = ChannelRow(c.getLong(idAt), c.getInt(browsableAt) == 1)
                        }
                    }
                    found
                }
        val values =
            ContentValues().apply {
                put(TvContract.Channels.COLUMN_TYPE, TvContract.Channels.TYPE_PREVIEW)
                put(TvContract.Channels.COLUMN_DISPLAY_NAME, CHANNEL_NAME)
                put(
                    TvContract.Channels.COLUMN_APP_LINK_INTENT_URI,
                    Intent(app, MainActivity::class.java).putExtra("goto", "liveTv").toUri(Intent.URI_INTENT_SCHEME),
                )
            }
        val channel =
            existing?.let {
                resolver.update(TvContract.buildChannelUri(it.id), values, null, null)
                it
            } ?: resolver
                .insert(TvContract.Channels.CONTENT_URI, values)
                ?.lastPathSegment
                ?.toLongOrNull()
                ?.let { ChannelRow(it, false) }
                ?: return null
        writeLogo(resolver, app, channel.id)
        return channel
    }

    /** The row's logo: the launcher icon rendered square into the channel's logo asset. */
    private fun writeLogo(
        resolver: android.content.ContentResolver,
        app: Context,
        channelId: Long,
    ) {
        runCatching {
            val drawable =
                androidx.core.content.ContextCompat
                    .getDrawable(app, R.mipmap.ic_launcher) ?: return
            val bitmap = android.graphics.Bitmap.createBitmap(LOGO_SIZE, LOGO_SIZE, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            drawable.setBounds(0, 0, LOGO_SIZE, LOGO_SIZE)
            drawable.draw(canvas)
            val bytes =
                ByteArrayOutputStream().use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, out)
                    out.toByteArray()
                }
            bitmap.recycle()
            resolver
                .openAssetFileDescriptor(TvContract.buildChannelLogoUri(channelId), "rw")
                ?.use { fd -> fd.createOutputStream().use { it.write(bytes) } }
        }.onFailure { Log.w(TAG, "channel logo write failed", it) }
    }

    /** What the cards show: the events on now and upcoming, then the channels the leagues run. */
    private fun cardsOf(
        streams: List<XtreamClient.LiveStream>,
        now: Long,
    ): List<Card> {
        val locked = AppPreferences.provider.channelGroupConfig().locked
        val visible = { s: XtreamClient.LiveStream -> s.categoryId !in locked }
        val events =
            streams
                .asSequence()
                .filter(visible)
                .mapNotNull { s ->
                    EventSlots.parse(s.name)?.takeIf { EventSlots.onAir(it.startMs, now) }?.let { s to it }
                }.sortedBy { it.second.startMs }
                .take(8)
                .map { (s, event) ->
                    Card(
                        refId = "live:${s.streamId}",
                        title = event.title,
                        startMs = event.startMs,
                        stopMs = event.startMs + EventSlots.DEFAULT_MS,
                        poster = s.icon,
                        live = EventSlots.onAir(event.startMs, now),
                        type = PROGRAM_TYPE_EVENT,
                    )
                }.toList()
        val league =
            LeagueChannels
                .find(streams)
                .map { found ->
                    Card(
                        refId = "live:${found.stream.streamId}",
                        title = GuideModel.displayName(found.stream.name),
                        startMs = now,
                        stopMs = now + 2 * 60 * 60_000L,
                        poster = found.stream.icon,
                        live = true,
                        type = PROGRAM_TYPE_CHANNEL,
                    )
                }
        return (events + league).distinctBy { it.refId }.take(MAX_PROGRAMS)
    }

    private fun cardValues(
        channelId: Long,
        card: Card,
        app: Context,
        client: XtreamClient,
    ): ContentValues =
        ContentValues().apply {
            put(TvContract.PreviewPrograms.COLUMN_CHANNEL_ID, channelId)
            put(TvContract.PreviewPrograms.COLUMN_TYPE, card.type)
            put(TvContract.PreviewPrograms.COLUMN_TITLE, card.title)
            put(TvContract.PreviewPrograms.COLUMN_LIVE, if (card.live) 1 else 0)
            put(TvContract.PreviewPrograms.COLUMN_START_TIME_UTC_MILLIS, card.startMs)
            put(TvContract.PreviewPrograms.COLUMN_END_TIME_UTC_MILLIS, card.stopMs)
            put(
                TvContract.PreviewPrograms.COLUMN_INTENT_URI,
                Intent(app, PlayerHostActivity::class.java)
                    .putExtra("url", client.liveUrl(card.refId.removePrefix("live:").toLong()))
                    .putExtra("refId", card.refId)
                    .toUri(Intent.URI_INTENT_SCHEME),
            )
            card.poster?.let { put(TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI, it) }
        }

    /** Our preview programme rows for [channelId], keyed by the stream ref they were written with. */
    private fun programsOf(
        resolver: android.content.ContentResolver,
        channelId: Long,
    ): Map<String, Long> =
        resolver
            .query(
                TvContract.PreviewPrograms.CONTENT_URI,
                arrayOf(
                    TvContract.PreviewPrograms._ID,
                    TvContract.PreviewPrograms.COLUMN_CHANNEL_ID,
                    TvContract.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID,
                ),
                null,
                null,
                null,
            )?.use { c ->
                val idAt = c.getColumnIndexOrThrow(TvContract.PreviewPrograms._ID)
                val channelAt = c.getColumnIndexOrThrow(TvContract.PreviewPrograms.COLUMN_CHANNEL_ID)
                val refAt = c.getColumnIndexOrThrow(TvContract.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID)
                buildMap {
                    while (c.moveToNext()) {
                        if (c.getLong(channelAt) == channelId) {
                            put(c.getString(refAt).orEmpty(), c.getLong(idAt))
                        }
                    }
                }
            }.orEmpty()

    /** Our preview channels by name, for a refresh to update instead of duplicating. */
    private fun removeOurs(app: Context) {
        runCatching {
            val resolver = app.contentResolver
            val ids =
                resolver
                    .query(
                        TvContract.Channels.CONTENT_URI,
                        arrayOf(
                            TvContract.Channels._ID,
                            TvContract.Channels.COLUMN_PACKAGE_NAME,
                            TvContract.Channels.COLUMN_TYPE,
                        ),
                        null,
                        null,
                        null,
                    )?.use { c ->
                        val idAt = c.getColumnIndexOrThrow(TvContract.Channels._ID)
                        val pkgAt = c.getColumnIndexOrThrow(TvContract.Channels.COLUMN_PACKAGE_NAME)
                        val typeAt = c.getColumnIndexOrThrow(TvContract.Channels.COLUMN_TYPE)
                        buildList {
                            while (c.moveToNext()) {
                                if (c.getString(pkgAt) == app.packageName && c.getString(typeAt) == TvContract.Channels.TYPE_PREVIEW) {
                                    add(c.getLong(idAt))
                                }
                            }
                        }
                    }.orEmpty()
            ids.forEach { id ->
                resolver.delete(TvContract.buildPreviewProgramsUriForChannel(id), null)
                resolver.delete(TvContract.buildChannelUri(id), null)
            }
        }.onFailure { Log.w(TAG, "remove failed", it) }
    }

    private fun programUri(row: Long): Uri = Uri.withAppendedPath(TvContract.PreviewPrograms.CONTENT_URI, row.toString())
}
