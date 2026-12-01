package com.carteltv.tv.recording

import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Recording sink abstraction (q51 / og1 / h50 triangle):
 * a capture target that yields one write-stream plus governors
 * (size-so-far, free space). Two implementations, exactly as theirs:
 *  - [LocalCaptureSink] — plain device file (their h50)
 *  - [SmbCaptureSink]   — SMB2 share via SMBJ (their og1), with
 *    Signature fallback: network failure at open → caller
 *    swaps in the local sink and tells the user ("network folder
 *    failed, recording on this device").
 *
 * SMB URL grammar (parsed by [SmbPaths.parse]):
 *   smb://[DOMAIN;]user:password@host[:port]/share/dir/file.ts
 */
interface CaptureSink {
    /** Human/display path (goes into the status sidecar + notifications). */
    val displayPath: String

    /** Bytes physically committed so far (per-sink counting for SMB). */
    fun bytesSoFar(): Long

    /** Usable bytes on the target volume; MAX_VALUE when unknowable (skip governor). */
    fun freeBytes(): Long

    /** Open (truncate-create) the sink; single stream for the whole capture. */
    fun open(): OutputStream

    /**
     * Flush + close underlying streams and connections. Never throws: a teardown failure lands in [closeError]
     * instead of vanishing, so a file whose tail never reached the disk is not handed on as a finished recording.
     */
    fun close()

    /** The first flush or close failure seen during teardown, or null when the sink closed cleanly. */
    val closeError: String?
}

/** h50 equivalent. */
class LocalCaptureSink(
    private val file: File,
) : CaptureSink {
    private var out: FileOutputStream? = null
    private var failure: String? = null
    override val displayPath: String get() = file.absolutePath

    override val closeError: String? get() = failure

    override fun bytesSoFar(): Long = file.length()

    override fun freeBytes(): Long = file.parentFile?.usableSpace ?: 0L

    override fun open(): OutputStream = FileOutputStream(file, false).also { out = it }

    override fun close() {
        try {
            out?.flush()
        } catch (e: Exception) {
            note("flush", e)
        }
        try {
            out?.close()
        } catch (e: Exception) {
            note("close", e)
        }
        out = null
    }

    /** Keeps the first teardown failure; the remaining steps still run, and cannot overwrite the reason. */
    private fun note(step: String, e: Exception) {
        if (failure == null) failure = "$step failed: ${e.message ?: e.javaClass.simpleName}"
        Log.w(TAG, "close: $step failed", e)
    }

    private companion object {
        const val TAG = "LocalCaptureSink"
    }
}
