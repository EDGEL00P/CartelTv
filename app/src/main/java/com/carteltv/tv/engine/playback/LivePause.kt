// Derived from Ultra TV's TimeshiftProxy (https://github.com/vantaflow/ultra-tv),
// Copyright (c) 2026 Ultra TV contributors, MIT License. See NOTICE.
package com.carteltv.tv.engine.playback

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import java.io.File
import java.io.IOException

/**
 * Pause and rewind for a live MPEG-TS stream, which a provider only ever sends from "now". A pump thread reads
 * the provider's stream into a [RingFile] in the cache and the player reads from the ring, so a paused or
 * rewound picture keeps the stream coming in and plays on from where it stood. One stream at a time: an open
 * of a different URI starts over.
 *
 * Reads ignore DataSpec.position, which means nothing for a live stream. The first open starts at the oldest
 * byte, so the player still gets the provider's opening burst; an open after [startAt] starts there; any other
 * open (a load retry, a reload) carries on from the last byte read, and restarts a pump that has gone quiet.
 * The pump reconnects by itself only after a connection that was flowing drops; what it cannot recover from
 * reaches the player once the player has read everything before it.
 */
@UnstableApi
class LivePause private constructor(
    private val folder: File,
    private val capacity: Long,
    private val upstream: DataSource.Factory,
) : DataSource.Factory {
    private var stream: Stream? = null

    override fun createDataSource(): DataSource = Reader()

    /** True while [uri] plays from the buffer. */
    @Synchronized
    fun serves(uri: Uri): Boolean = stream?.uri == uri

    /** When the bytes the player reads next from [uri] arrived; null before it has read any. */
    @Synchronized
    fun readArrivalMs(uri: Uri): Long? {
        val current = stream?.takeIf { it.uri == uri } ?: return null
        return current.ring.arrivalAt(current.startAt ?: current.readPosition ?: return null)
    }

    /** The next open of [uri] starts with the bytes that arrived at [atMs], or the nearest still held. */
    @Synchronized
    fun startAt(
        uri: Uri,
        atMs: Long,
    ) {
        val current = stream?.takeIf { it.uri == uri } ?: return
        current.startAt = current.ring.positionAt(atMs)
    }

    /** Stops the pump and frees the buffer, so no provider connection runs unseen; the next open starts afresh. */
    @Synchronized
    fun drop() {
        stream?.retire()
        stream = null
    }

    /**
     * Starts the pump for [uri] before any reader, so the ring holds the stream for a tune that follows.
     * The player's first open still reads from the oldest byte held (or the [startAt] given), exactly as
     * a cold start would; it just finds the bytes already there.
     */
    @Synchronized
    fun warm(uri: Uri) {
        val current =
            stream?.takeIf { it.uri == uri } ?: Stream(uri, RingFile(folder, capacity)).also {
                stream?.retire()
                stream = it
            }
        current.keepPumping(SystemClock.elapsedRealtime())
    }

    @Synchronized
    private fun attach(uri: Uri): Pair<Stream, RingFile.Cursor> {
        val current =
            stream?.takeIf { it.uri == uri } ?: Stream(uri, RingFile(folder, capacity)).also {
                stream?.retire()
                stream = it
            }
        current.keepPumping(SystemClock.elapsedRealtime())
        val from = current.startAt ?: current.readPosition ?: current.ring.start()
        current.startAt = null
        current.readPosition = from
        return current to current.ring.cursor(from)
    }

    @Synchronized
    private fun pumpEnded(
        current: Stream,
        pump: Pump,
        failure: IOException?,
    ) {
        if (current.pump === pump) current.ring.finish(failure)
    }

    private inner class Stream(
        val uri: Uri,
        val ring: RingFile,
    ) {
        var pump: Pump? = null
        var startAt: Long? = null

        /** Where the player reads next; null before its first open. */
        @Volatile
        var readPosition: Long? = null

        fun keepPumping(nowMs: Long) {
            val running = pump
            if (running != null && running.flowing(nowMs)) return
            running?.halt()
            ring.resume()
            pump = Pump(this, running).also { it.start() }
        }

        fun retire() {
            pump?.halt()
            pump = null
            ring.close()
        }
    }

    private inner class Pump(
        private val target: Stream,
        private val previous: Pump?,
    ) : Thread("live-pause") {
        @Volatile
        private var halted = false

        @Volatile
        private var lastDataMs = SystemClock.elapsedRealtime()

        init {
            target.ring.acquire()
        }

        fun halt() {
            halted = true
            interrupt()
        }

        /** Alive and delivering, or still within its first wait for data. */
        fun flowing(nowMs: Long): Boolean = isAlive && !halted && nowMs - lastDataMs < QUIET_MS

        override fun run() {
            try {
                // One provider connection at a time: the pump being replaced lets go of its own first.
                previous?.join(HANDOVER_MS)
                pump()
            } catch (_: InterruptedException) {
                // halt() interrupts the handover wait and the reconnect backoff; either way the pump is done.
            } finally {
                target.ring.release()
            }
        }

        private fun pump() {
            val chunk = ByteArray(CHUNK_BYTES)
            var flowed = false
            var misses = 0
            while (true) {
                var delivered = false
                val source = upstream.createDataSource()
                val failure =
                    try {
                        source.open(DataSpec(target.uri))
                        while (!halted) {
                            val read = source.read(chunk, 0, chunk.size)
                            if (read == C.RESULT_END_OF_INPUT || halted) break
                            lastDataMs = SystemClock.elapsedRealtime()
                            target.ring.write(chunk, read, lastDataMs)
                            delivered = true
                        }
                        null
                    } catch (e: IOException) {
                        e
                    } finally {
                        DataSourceUtil.closeQuietly(source)
                    }
                if (halted) return
                if (delivered) {
                    flowed = true
                    misses = 0
                } else {
                    misses++
                }
                // A first connection that never flowed is the player's to judge: a refused slot, a dead link.
                if (!flowed || misses > RECONNECTS) {
                    pumpEnded(target, this, failure)
                    return
                }
                Thread.sleep(RECONNECT_MS shl misses)
            }
        }
    }

    private inner class Reader : BaseDataSource(/* isNetwork= */ false) {
        private var spec: DataSpec? = null
        private var attached: Stream? = null
        private var cursor: RingFile.Cursor? = null

        override fun open(dataSpec: DataSpec): Long {
            transferInitializing(dataSpec)
            val (current, from) = attach(dataSpec.uri)
            attached = current
            cursor = from
            spec = dataSpec
            transferStarted(dataSpec)
            return C.LENGTH_UNSET.toLong()
        }

        override fun read(
            buffer: ByteArray,
            offset: Int,
            length: Int,
        ): Int {
            val reading = checkNotNull(cursor) { "read before open" }
            val read = reading.read(buffer, offset, length)
            if (read > 0) {
                attached?.readPosition = reading.position
                bytesTransferred(read)
            }
            return read
        }

        override fun getUri(): Uri? = spec?.uri

        override fun close() {
            cursor?.close()
            cursor = null
            attached = null
            if (spec != null) {
                spec = null
                transferEnded()
            }
        }
    }

    companion object {
        private const val FOLDER = "live-pause"

        /** Half an hour of an 8 Mbit/s stream. */
        private const val MAX_BYTES = 30L * 60 * 1_000_000

        /** Under this the buffer would hold too little to be worth a disk write per second. */
        private const val MIN_BYTES = 128L * 1024 * 1024

        /** The share of the free cache space the buffer may take. */
        private const val FREE_SHARE = 0.4

        private const val CHUNK_BYTES = 64 * 1024
        private const val QUIET_MS = 4_000L
        private const val HANDOVER_MS = 2_000L
        private const val RECONNECT_MS = 500L
        private const val RECONNECTS = 3

        /** A pause buffer over [upstream], or null when the cache has no room for one. */
        fun create(
            context: Context,
            upstream: DataSource.Factory,
        ): LivePause? {
            val capacity = minOf((context.cacheDir.usableSpace * FREE_SHARE).toLong(), MAX_BYTES)
            return if (capacity < MIN_BYTES) null else LivePause(File(context.cacheDir, FOLDER), capacity, upstream)
        }
    }
}
