package com.carteltv.tv.data.cleaner

import com.carteltv.tv.util.TextRegex

/** One row of `ps -A -o UID,RSS,NAME`. */
internal data class ProcessRow(
    val uid: Int,
    val rssKb: Long,
    val name: String,
)

/** Why a file on shared storage is offered for deletion. */
enum class JunkKind {
    /** Temp files, logs and abandoned partial downloads. */
    TEMP,

    /** Regenerable thumbnail caches. */
    THUMBNAIL,

    /** Apps' external cache directories. */
    APP_CACHE,

    /** Installer packages. Reviewed, never swept automatically: someone may be keeping one. */
    INSTALLER,

    /** Anything else that is simply big. Reviewed one file at a time. */
    LARGE,
    ;

    /** Safe to delete without asking about each file. */
    val sweepable: Boolean get() = this == TEMP || this == THUMBNAIL || this == APP_CACHE
}

data class JunkFile(
    val path: String,
    val bytes: Long,
    val kind: JunkKind,
) {
    val name: String get() = path.substringAfterLast('/')
    val folder: String get() = path.substringBeforeLast('/').removePrefix(CleanerParsing.SHARED_ROOT).ifEmpty { "/" }
}

/** The shell text the cleaner sends and reads back. Pure, so the device is not needed to test it. */
internal object CleanerParsing {
    /** `/sdcard` is a symlink that `find` does not follow, so everything names the real mount. */
    const val SHARED_ROOT = "/storage/emulated/0"
    const val SHELL_TMP = "/data/local/tmp"
    const val LARGE_BYTES = 50L * 1024 * 1024

    /** A temp file touched this recently may still be a download in flight. */
    private const val TEMP_SETTLE_SEC = 60L * 60
    private const val RM_BATCH_CHARS = 3000

    private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")
    private val APP_CACHE = Regex("^$SHARED_ROOT/Android/data/[^/]+/cache/.+")
    private val INSTALLER_EXT = setOf("apk", "xapk", "apks", "apkm")
    private val TEMP_EXT = setOf("tmp", "temp", "log", "crdownload", "part")

    /** MediaProvider's own bookkeeping inside the folders the scan visits. */
    private val KEEP_NAMES = setOf(".nomedia", ".database_uuid")

    const val PS_COMMAND = "ps -A -o UID,RSS,NAME"

    /** One pass over shared storage for every [JunkKind]; sizes and mtimes ride along so nothing is stat'ed twice. */
    val FIND_COMMAND: String =
        buildString {
            append("find $SHARED_ROOT -type f \\( -path '$SHARED_ROOT/Android/data/*/cache/*' -o \\( ! -path '$SHARED_ROOT/Android/*' \\( ")
            append((INSTALLER_EXT + TEMP_EXT).joinToString(" -o ") { "-iname '*.$it'" })
            append(" -o -path '*/.thumbnails/*' -o -size +50M \\) \\) \\) -printf '%s\\t%T@\\t%p\\n' 2>/dev/null; ")
            append("find $SHELL_TMP -maxdepth 1 -type f -iname '*.apk' -printf '%s\\t%T@\\t%p\\n' 2>/dev/null")
        }

    /** Only names of this shape are ever spliced into a shell command. */
    fun isValidPackage(name: String): Boolean = PACKAGE.matches(name)

    fun parsePs(output: String): List<ProcessRow> =
        output
            .lineSequence()
            .mapNotNull { line ->
                val cols = line.trim().split(TextRegex.WHITESPACE, limit = 3)
                val uid = cols.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
                val rss = cols.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
                val name = cols.getOrNull(2)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ProcessRow(uid, rss, name)
            }.toList()

    /**
     * Resident bytes per installed package. A process belongs to the package it is named after
     * (`pkg` or `pkg:service`); one with a custom process name falls back to the only package on its uid.
     */
    fun runningPackages(
        rows: List<ProcessRow>,
        installed: Map<String, Int>,
    ): Map<String, Long> {
        val byUid = installed.entries.groupBy({ it.value }, { it.key })
        val out = LinkedHashMap<String, Long>()
        for (row in rows) {
            val named = row.name.substringBefore(':')
            val pkg = if (named in installed) named else byUid[row.uid]?.singleOrNull() ?: continue
            out[pkg] = (out[pkg] ?: 0L) + row.rssKb * 1024
        }
        return out
    }

    /** What "stop everything" stops: whatever is running that the user installed or can launch, minus [guarded]. */
    fun stopTargets(
        running: Collection<String>,
        launchable: Set<String>,
        system: Set<String>,
        guarded: Set<String>,
    ): List<String> = running.filter { it !in guarded && (it in launchable || it !in system) }

    fun parseFind(
        output: String,
        nowSec: Long,
    ): List<JunkFile> =
        output
            .lineSequence()
            .mapNotNull { line ->
                val cols = line.split('\t', limit = 3)
                val bytes = cols.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
                // toybox prints the fraction unpadded, so only the whole seconds are trustworthy.
                val modified = cols.getOrNull(1)?.substringBefore('.')?.toLongOrNull() ?: return@mapNotNull null
                val path = cols.getOrNull(2)?.takeIf(::isDeletable) ?: return@mapNotNull null
                val kind = classify(path, bytes, modified, nowSec) ?: return@mapNotNull null
                JunkFile(path, bytes, kind)
            }.toList()

    fun classify(
        path: String,
        bytes: Long,
        modifiedSec: Long,
        nowSec: Long,
    ): JunkKind? {
        val name = path.substringAfterLast('/')
        if (name in KEEP_NAMES) return null
        // Inside Android/ only the cache directories are fair game; an app's own files are not junk.
        if (path.startsWith("$SHARED_ROOT/Android/")) return if (APP_CACHE.matches(path)) JunkKind.APP_CACHE else null
        if ("/.thumbnails/" in path) return JunkKind.THUMBNAIL
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            ext in INSTALLER_EXT -> JunkKind.INSTALLER
            ext in TEMP_EXT -> if (nowSec - modifiedSec >= TEMP_SETTLE_SEC) JunkKind.TEMP else null
            bytes > LARGE_BYTES -> JunkKind.LARGE
            else -> null
        }
    }

    /** A path the cleaner may `rm`: under a root it scanned, with nothing that could climb out or break the quoting. */
    fun isDeletable(path: String): Boolean =
        (path.startsWith("$SHARED_ROOT/") || path.startsWith("$SHELL_TMP/")) &&
            "/../" !in path && !path.endsWith("/..") && path.none { it.isISOControl() }

    fun shellQuote(text: String): String = "'" + text.replace("'", "'\\''") + "'"

    /** `rm` commands for [paths], batched to stay well inside one adb packet. Paths that fail [isDeletable] are dropped. */
    fun rmCommands(paths: List<String>): List<String> {
        val out = ArrayList<String>()
        val batch = StringBuilder()
        for (path in paths) {
            if (!isDeletable(path)) continue
            val quoted = shellQuote(path)
            if (batch.isNotEmpty() && batch.length + quoted.length > RM_BATCH_CHARS) {
                out += "rm -f --$batch"
                batch.setLength(0)
            }
            batch.append(' ').append(quoted)
        }
        if (batch.isNotEmpty()) out += "rm -f --$batch"
        return out
    }
}
