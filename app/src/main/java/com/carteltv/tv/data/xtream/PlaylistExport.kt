package com.carteltv.tv.data.xtream

import java.io.File

/**
 * Writes the provider's whole live list as an M3U playlist, with the URLs resolved through
 * [XtreamClient.liveUrl] (Xtream paths, playlist entries and Stalker links alike), so the
 * channel set can be probed and diffed from a PC instead of one screen at a time.
 */
object PlaylistExport {
    const val FILE_NAME = "channels_export.m3u"

    suspend fun write(
        dir: File,
        client: XtreamClient,
    ): File {
        val streams = client.liveStreams(null)
        val file = File(dir, FILE_NAME)
        file.bufferedWriter().use { out ->
            out.append("#EXTM3U\n")
            streams.forEach { s ->
                out
                    .append("#EXTINF:-1 tvg-id=\"")
                    .append(s.streamId.toString())
                    .append("\",")
                    .append(s.name)
                    .append('\n')
                out.append(client.liveUrl(s.streamId)).append('\n')
            }
        }
        return file
    }
}
