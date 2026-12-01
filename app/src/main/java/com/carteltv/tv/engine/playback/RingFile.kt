// Derived from Ultra TV's CircularFileBuffer (https://github.com/vantaflow/ultra-tv),
// Copyright (c) 2026 Ultra TV contributors, MIT License. See NOTICE.
package com.carteltv.tv.engine.playback

import android.system.ErrnoException
import android.system.Os
import androidx.media3.common.C
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * A stream kept on disk in a circular file of [capacity] bytes. Positions count every byte ever written, so
 * the bytes held are [start, end); once full, each write drops the oldest bytes. Every [MARK_BYTES] the
 * arrival time is noted, which maps a position to a time and back.
 *
 * The file is unlinked as soon as it is open, so a killed process leaves nothing behind. Reads and writes are
 * positional (pread/pwrite): no shared file offset, and out of reach of Thread.interrupt(), which Media3 sends
 * a loader it cancels and which would close a FileChannel. The descriptor closes once [close] has been called
 * and every writer and [Cursor] has let go.
 */
internal class RingFile(folder: File, private val capacity: Long) : Closeable {
    private val lock = ReentrantLock()
    private val grown = lock.newCondition()
    private val writing = ReentrantLock()
    private val file: RandomAccessFile
    private val marks = ArrayDeque<Mark>()
    private var start = 0L
    private var end = 0L
    private var users = 0
    private var closed = false
    private var finished = false
    private var failure: IOException? = null

    init {
        folder.mkdirs()
        val path = File.createTempFile("ring", null, folder)
        file = RandomAccessFile(path, "rw")
        path.delete()
    }

    private class Mark(val position: Long, val atMs: Long)

    /** The oldest byte still held. */
    fun start(): Long = lock.withLock { start }

    /** Holds the file open for a writer or a cursor, until [release]. */
    fun acquire() = lock.withLock {
        if (closed) throw IOException("The pause buffer is closed")
        users++
    }

    fun release() {
        val last = lock.withLock {
            users--
            closed && users == 0
        }
        if (last) file.close()
    }

    /** Appends [length] bytes that arrived at [nowMs], dropping the oldest bytes once the ring is full. */
    fun write(bytes: ByteArray, length: Int, nowMs: Long) {
        require(length <= capacity)
        writing.withLock {
            val from = lock.withLock {
                if (closed) throw IOException("The pause buffer is closed")
                val newEnd = end + length
                if (newEnd - capacity > start) {
                    start = newEnd - capacity
                    while (marks.size > 1 && marks[1].position <= start) marks.removeFirst()
                }
                if (marks.isEmpty() || end - marks.last().position >= MARK_BYTES) marks.addLast(Mark(end, nowMs))
                end
            }
            var done = 0
            while (done < length) {
                val at = (from + done) % capacity
                val count = minOf(length - done, (capacity - at).toInt())
                done += io { Os.pwrite(file.fd, bytes, done, count, at) }
            }
            lock.withLock {
                end = from + length
                grown.signalAll()
            }
        }
    }

    /** No more bytes are coming: readers that reach the end get [cause], or the end of the stream when null. */
    fun finish(cause: IOException?) = lock.withLock {
        finished = true
        failure = cause
        grown.signalAll()
    }

    /** A new writer took over after [finish]: readers at the end wait for it again. */
    fun resume() = lock.withLock {
        finished = false
        failure = null
    }

    /** When the byte at [position] arrived, or null before anything has been written. */
    fun arrivalAt(position: Long): Long? = lock.withLock {
        if (marks.isEmpty()) return null
        val found = marks.binarySearch { it.position.compareTo(position) }
        marks[if (found >= 0) found else (-found - 2).coerceAtLeast(0)].atMs
    }

    /** The first position held that arrived at or after [atMs]; the end when nothing has arrived since. */
    fun positionAt(atMs: Long): Long = lock.withLock {
        val found = marks.binarySearch { it.atMs.compareTo(atMs) }
        val mark = marks.getOrNull(if (found >= 0) found else -found - 1)
        (mark?.position ?: end).coerceIn(start, end)
    }

    /** A reader starting at [position]. */
    fun cursor(position: Long): Cursor {
        acquire()
        return Cursor(position)
    }

    /** Wakes every reader with the end of the stream; the file goes once the last user lets go. */
    override fun close() {
        val idle = lock.withLock {
            if (closed) return
            closed = true
            grown.signalAll()
            users == 0
        }
        if (idle) file.close()
    }

    /** Reads from one position on. It waits for bytes still to arrive and skips ahead over bytes already dropped. */
    inner class Cursor internal constructor(position: Long) : Closeable {
        var position = position
            private set
        private var released = false

        /** Blocks until bytes arrive. [C.RESULT_END_OF_INPUT] once the ring is closed or finished cleanly. */
        fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            while (true) {
                val held = awaitBytes()
                if (held == 0L) return C.RESULT_END_OF_INPUT
                val from = position
                val at = from % capacity
                val count = minOf(length.toLong(), held, capacity - at).toInt()
                val read = io { Os.pread(file.fd, bytes, offset, count, at) }
                // The writer drops bytes before it overwrites them, so a read that still starts inside the
                // ring afterwards read intact bytes; otherwise it skips ahead and reads again.
                if (lock.withLock { from >= start }) {
                    position = from + read
                    return read
                }
            }
        }

        private fun awaitBytes(): Long = lock.withLock {
            while (!closed && !finished && end <= position) {
                try {
                    grown.await()
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("The pause buffer read was cancelled")
                }
            }
            if (position < start) position = start
            when {
                closed -> 0L
                end > position -> end - position
                else -> failure?.let { throw it } ?: 0L
            }
        }

        override fun close() {
            if (released) return
            released = true
            release()
        }
    }

    private inline fun io(call: () -> Int): Int =
        try {
            call()
        } catch (e: ErrnoException) {
            throw e.rethrowAsIOException()
        }

    companion object {
        /** Between arrival marks: about a quarter of a second of an 8 Mbit/s stream. */
        const val MARK_BYTES = 256L * 1024
    }
}
