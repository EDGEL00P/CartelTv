package com.carteltv.tv.recording

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.util.Log
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * SAF recording target (MainActivity 4713
 * folder-picker plumbing): a [CaptureSink] writing into a persisted
 * document-tree URI (ACTION_OPEN_DOCUMENT_TREE grant with
 * takePersistableUriPermission). Free-space comes from the provider's
 * COLUMN_AVAILABLE_BYTES; MAX_VALUE when the provider won't say.
 *
 * treeUri arrives as an opaque string ("content://.../tree/..."); the
 * picker UI lane will pass it through, same destiny as the SMB target.
 */
class SafCaptureSink(
    context: Context,
    private val treeUriStr: String,
    fileName: String,
) : CaptureSink {
    private val resolver = context.contentResolver
    private val treeUri: Uri = Uri.parse(treeUriStr)
    private val docUri: Uri =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
    private val target: Uri? =
        try {
            // Create fails harmlessly if the name exists (FILE_OVERWRITE vibe varies
            // by provider; the created duplicate is acceptable v1 behavior).
            DocumentsContract.createDocument(resolver, docUri, "video/mp2t", fileName)
        } catch (_: Exception) {
            null
        }
    override val displayPath: String = "$treeUriStr/$fileName"
    private var pfd: ParcelFileDescriptor? = null
    private var out: OutputStream? = null
    private var failure: String? = null

    override val closeError: String? get() = failure

    override fun bytesSoFar(): Long = written

    private var written = 0L

    override fun freeBytes(): Long =
        try {
            // Storage-volume fallback (some providers don't answer per-doc queries):
            // DOCUMENT_ROOT_URI path… simplest reliable form: query the ROOT doc,
            // COLUMN_AVAILABLE_BYTES via projection string literal (constant name
            // differs across API levels).
            resolver
                .query(
                    docUri,
                    arrayOf("available_bytes"),
                    null,
                    null,
                    null,
                )?.use { c ->
                    val idx = c.getColumnIndex("available_bytes")
                    if (idx >= 0 && c.moveToFirst()) c.getLong(idx) else Long.MAX_VALUE
                } ?: Long.MAX_VALUE
        } catch (_: Exception) {
            Long.MAX_VALUE
        }

    override fun open(): OutputStream {
        val uri = target ?: throw IOException("SAF document create failed: $displayPath")
        // "rwt" truncates at open; wrapping pfd.fileDescriptor in a FileOutputStream would close its fd.
        pfd = resolver.openFileDescriptor(uri, "rwt")
            ?: throw IOException("SAF open failed: $displayPath")
        val stream =
            resolver.openOutputStream(uri, "rw")
                ?: throw IOException("SAF stream failed: $displayPath")
        return stream.let { inner ->
            object : OutputStream() {
                override fun write(b: Int) {
                    inner.write(b)
                    written++
                }

                override fun write(b: ByteArray) {
                    inner.write(b)
                    written += b.size
                }

                override fun write(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ) {
                    inner.write(b, off, len)
                    written += len
                }

                override fun flush() = inner.flush()

                override fun close() = inner.close()
            }.also { out = it }
        }
    }

    override fun close() {
        // A sink that already failed must still release the descriptor, so every step runs even after one fails.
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
        try {
            pfd?.close()
        } catch (e: Exception) {
            note("descriptor close", e)
        }
        out = null
        pfd = null
    }

    /** Keeps the first teardown failure; the remaining steps still run, and cannot overwrite the reason. */
    private fun note(step: String, e: Exception) {
        if (failure == null) failure = "$step failed: ${e.message ?: e.javaClass.simpleName}"
        Log.w(TAG, "close: $step failed", e)
    }

    private companion object {
        const val TAG = "SafCaptureSink"
    }
}
