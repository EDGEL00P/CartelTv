package com.carteltv.tv.data.espn

import com.carteltv.tv.data.network.HttpSupport
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/**
 * Disk-backed last-known scoreboards, so a cold start can paint games before the network answers.
 * One small JSON file per board key; a snapshot older than [maxAgeMs] is treated as absent.
 *
 * A game the feed still calls in progress is only true for minutes: the live card derives `LIVE` from that state alone,
 * so a board older than [liveMaxAgeMs] keeps only the games it can still be right about, rather than painting a finished
 * match as live from disk.
 */
internal class ScoreboardSnapshotStore(
    private val dir: File,
    private val maxAgeMs: Long = DEFAULT_MAX_AGE_MS,
    private val liveMaxAgeMs: Long = LIVE_MAX_AGE_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val serializer = ListSerializer(EspnScoreboardClient.Score.serializer())

    fun write(key: String, board: List<EspnScoreboardClient.Score>) {
        runCatching {
            dir.mkdirs()
            fileFor(key).writeText(HttpSupport.lenientJson.encodeToString(serializer, board))
        }
    }

    fun read(key: String): List<EspnScoreboardClient.Score>? {
        val file = fileFor(key).takeIf { it.isFile } ?: return null
        val age = clock() - file.lastModified()
        if (age < 0L || age > maxAgeMs) return null
        val board = runCatching { HttpSupport.lenientJson.decodeFromString(serializer, file.readText()) }.getOrNull() ?: return null
        // A board is a photograph of a moment. Once it is old, a game in it being "in" is not evidence that it is
        // still being played: a snapshot paints results, never a live score.
        return board.takeIf { age <= LIVE_MAX_AGE_MS || it.none { g -> g.state == "in" } }
    }

    /** How old the stored board is, or null when there is none or it is past the ceiling. */
    fun ageMs(key: String): Long? {
        val file = fileFor(key).takeIf { it.isFile } ?: return null
        val age = clock() - file.lastModified()
        return age.takeIf { it in 0..maxAgeMs }
    }

    private fun fileFor(key: String) = File(dir, key.replace(UNSAFE_FILENAME_CHARS, "_") + ".json")

    private companion object {
        /** Half a match night: enough to paint a cold start, too short to resurrect yesterday's finals. */
        const val DEFAULT_MAX_AGE_MS = 6 * 60 * 60_000L

        /** How long a board may claim a game is still being played before that claim is stale. */
        const val LIVE_MAX_AGE_MS = 10 * 60_000L
        val UNSAFE_FILENAME_CHARS = Regex("[^A-Za-z0-9._-]")
    }
}
