package com.carteltv.tv.data.stremio

import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.chapters.IntroSkipDatabase
import com.carteltv.tv.data.network.HttpSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Subtitles for a title from outside its stream: every installed add-on that serves the protocol's
 * `subtitles` resource, or OpenSubtitles' public add-on when none does. A chosen subtitle is fetched
 * into the cache, so the player reads a local file and the stream's own headers never reach the
 * subtitle host.
 */
object OnlineSubtitles {
    data class Entry(
        val url: String,
        /** As the source spells it: usually three letters ("eng", "pob"). */
        val language: String,
        /** The release file the subtitle was timed for, when the source names it. */
        val release: String?,
        val source: String,
    )

    /** Stremio's stock subtitle add-on; it needs no account. */
    internal const val OPENSUBTITLES = "https://opensubtitles-v3.strem.io"
    private const val OPENSUBTITLES_NAME = "OpenSubtitles"

    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val KEPT_FILES = 24

    /** A source that fails is left out of the answer; only every source failing throws. */
    suspend fun find(ref: IntroSkipDatabase.SkipRef): List<Entry> {
        val episode = ref.season != null && ref.episode != null
        val type = if (episode) "series" else "movie"
        val id = if (episode) "${ref.imdbId}:${ref.season}:${ref.episode}" else ref.imdbId
        val installed = AddonLibrary.serving("subtitles", type, id, AddonLibrary.refresh()).map { it.manifest.name to it.client }
        val sources = installed.ifEmpty { listOf(OPENSUBTITLES_NAME to StremioClient(OPENSUBTITLES)) }
        val answers =
            coroutineScope {
                sources
                    .map { (name, client) ->
                        async {
                            suspendRunCatching {
                                client.subtitles(type, id).map { Entry(it.url, it.lang, it.subtitleFileName?.takeIf(String::isNotBlank), name) }
                            }
                        }
                    }.awaitAll()
            }
        if (answers.all { it.isFailure }) answers.first().getOrThrow()
        return answers.flatMap { it.getOrDefault(emptyList()) }.distinctBy { it.url }
    }

    /**
     * [entry] as a file in [dir], named by [fileName]; null when it cannot be fetched or is not a
     * subtitle. A file already there is used as it is.
     */
    suspend fun download(
        entry: Entry,
        dir: File,
    ): File? =
        withContext(Dispatchers.IO) {
            val key = HttpSupport.sha256Hex(entry.url).take(16)
            dir.listFiles()?.firstOrNull { it.name.substringAfter('.').substringBeforeLast('.') == key }?.let {
                it.setLastModified(System.currentTimeMillis())
                return@withContext it
            }
            val bytes = suspendRunCatching { fetch(entry.url) }.getOrNull() ?: return@withContext null
            val extension = extension(bytes) ?: return@withContext null
            dir.mkdirs()
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEPT_FILES - 1)?.forEach { it.delete() }
            File(dir, fileName(entry.language, key, extension)).also { it.writeBytes(bytes) }
        }

    private suspend fun fetch(url: String): ByteArray? =
        HttpSupport.getStream(url).use { response ->
            if (response.code !in 200..299) return null
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(16 * 1024)
            while (true) {
                val read = response.body.read(chunk)
                if (read < 0) break
                out.write(chunk, 0, read)
                if (out.size() > MAX_BYTES) return null
            }
            out.toByteArray()
        }

    /** "eng.3fa9c1d2e4b5a6f7.srt": the language and the format travel in the name. */
    internal fun fileName(
        language: String,
        key: String,
        extension: String,
    ): String = "${language.filter { it.isLetterOrDigit() || it == '-' }.take(12).ifEmpty { "und" }}.$key.$extension"

    /** The language [fileName] put into [name]. */
    fun language(name: String): String = name.substringBefore('.')

    /** "vtt", "ass" or "srt" from how the file begins; null when it is none of them (an error page, say). */
    internal fun extension(bytes: ByteArray): String? {
        val head = bytes.copyOf(minOf(bytes.size, 4096))
        val charset =
            when {
                head.size >= 2 && head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte() -> Charsets.UTF_16LE
                head.size >= 2 && head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte() -> Charsets.UTF_16BE
                else -> Charsets.UTF_8
            }
        val text = String(head, charset).trimStart { it.isWhitespace() || it.code == 0xFEFF }
        return when {
            text.startsWith("WEBVTT") -> "vtt"
            text.startsWith("[Script Info]") -> "ass"
            "-->" in text -> "srt"
            else -> null
        }
    }
}
