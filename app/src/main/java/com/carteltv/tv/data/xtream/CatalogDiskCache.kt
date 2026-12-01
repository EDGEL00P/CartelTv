package com.carteltv.tv.data.xtream

import com.carteltv.tv.data.preferences.AppPreferences
import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

/**
 * A provider list saved to disk, so a cold start shows it at once instead of making the viewer wait for a full
 * download. A snapshot only counts for the provider and language choice it was saved under, and only while it is
 * young enough.
 */
@OptIn(ExperimentalSerializationApi::class)
class CatalogDiskCache<T>(private val file: String, row: KSerializer<T>) {
    @Serializable
    class Snapshot<T>(val key: String, val savedAt: Long, val streams: List<T>)

    private val serializer = Snapshot.serializer(row)

    /** The saved snapshot, or null when it is for another key, empty, too old, dated in the future, or unreadable. */
    fun read(dir: File, key: String, nowMs: Long, maxAgeMs: Long = MAX_AGE_MS): Snapshot<T>? =
        runCatching { File(dir, file).inputStream().buffered().use { json.decodeFromStream(serializer, it) } }
            .getOrNull()
            ?.takeIf { it.key == key && it.streams.isNotEmpty() && nowMs - it.savedAt in 0..maxAgeMs }

    /** Writes through a temporary file so a crash mid-write never leaves a half-written snapshot behind. */
    fun write(dir: File, key: String, savedAt: Long, streams: List<T>) {
        runCatching {
            val tmp = File(dir, "$file.tmp")
            tmp.outputStream().buffered().use { json.encodeToStream(serializer, Snapshot(key, savedAt, streams), it) }
            if (!tmp.renameTo(File(dir, file))) tmp.delete()
        }
    }

    companion object {
        const val MAX_AGE_MS = 7 * 24 * 60 * 60_000L

        /** Bump when the language rules change, so a list saved under the old rules is not served. */
        private const val FILTER_VERSION = 2
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        /** Where saved copies live. Set once at startup; without it nothing is saved and every cold start downloads. */
        @Volatile var dir: File? = null

        /** A saved list is only good for this provider account and this language choice, and never holds the password. */
        fun key(client: XtreamClient): String {
            val raw =
                "$FILTER_VERSION|${client.baseUrl}|${client.username}|${AppPreferences.language.englishOnly}|" +
                    AppPreferences.language.contentLanguages.map { it.code }.sorted().joinToString(",")
            return hash(raw)
        }

        /** A saved copy of a provider's own listing, which no language setting changes: the account alone. */
        fun accountKey(client: XtreamClient): String = hash("${client.baseUrl}|${client.username}")

        private fun hash(raw: String): String =
            MessageDigest
                .getInstance("SHA-256")
                .digest(raw.toByteArray())
                .joinToString("") { "%02x".format(it) }
                .take(24)
    }
}

/**
 * One serializable value saved to disk under a key, for a cache whose payload is not a bare list (an M3U
 * playlist's entries and guide links, say). Written through a temporary file, so a crash mid-write never leaves
 * half a value behind.
 */
@OptIn(ExperimentalSerializationApi::class)
class PayloadDiskCache<T>(private val file: String, payload: KSerializer<T>) {
    @Serializable
    class Stored<T>(val key: String, val savedAt: Long, val payload: T)

    private val serializer = Stored.serializer(payload)

    // Writes can overlap (a download's save and a revalidation's); one at a time keeps the temp file whole.
    private val io = Any()

    /** The saved value, or null when it is for another key, unreadable, or older than [maxAgeMs]. */
    fun read(
        dir: File,
        key: String,
        nowMs: Long,
        maxAgeMs: Long = CatalogDiskCache.MAX_AGE_MS,
    ): Stored<T>? =
        synchronized(io) {
            runCatching { File(dir, file).inputStream().buffered().use { json.decodeFromStream(serializer, it) } }
                .getOrNull()
                ?.takeIf { it.key == key && nowMs - it.savedAt in 0..maxAgeMs }
        }

    fun write(
        dir: File,
        key: String,
        savedAt: Long,
        payload: T,
    ) = synchronized(io) {
        runCatching {
            val tmp = File(dir, "$file.tmp")
            tmp.outputStream().buffered().use { json.encodeToStream(serializer, Stored(key, savedAt, payload), it) }
            if (!tmp.renameTo(File(dir, file))) tmp.delete()
        }
        Unit
    }

    private companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
