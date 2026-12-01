package com.carteltv.tv.data.youtube

/**
 * YouTube's seek previews: sheet images that each hold a [columns] × [rows] grid of small frames, read from a player
 * response's `storyboards.playerStoryboardSpecRenderer.spec`. The spec is `template|level|level…`, each level
 * `width#height#count#columns#rows#intervalMs#name#sigh`; `$L` in the template is the level, `$N` the name with `$M`
 * the sheet number.
 */
class YouTubeStoryboard private constructor(
    private val template: String,
    private val level: Int,
    val frameWidth: Int,
    val frameHeight: Int,
    private val count: Int,
    val columns: Int,
    val rows: Int,
    private val intervalMs: Long,
    private val name: String,
    private val sigh: String?,
) {
    /** The frame at [column], [row] of the sheet at [url]. */
    data class Frame(
        val url: String,
        val column: Int,
        val row: Int,
    )

    fun frameAt(
        positionMs: Long,
        durationMs: Long,
    ): Frame {
        // The smallest level spaces its frames evenly over the video instead of by a fixed interval.
        val step = if (intervalMs > 0) intervalMs else (durationMs / count).coerceAtLeast(1L)
        val index = (positionMs / step).toInt().coerceIn(0, count - 1)
        val perSheet = columns * rows
        val within = index % perSheet
        val sheet = name.replace("\$M", (index / perSheet).toString())
        val url = template.replace("\$L", level.toString()).replace("\$N", sheet) + sigh?.let { "&sigh=$it" }.orEmpty()
        return Frame(url, within % columns, within / columns)
    }

    companion object {
        /** The sharpest level YouTube offers; levels are listed smallest first. */
        fun parse(spec: String): YouTubeStoryboard? {
            val parts = spec.split('|')
            val template = parts.first().takeIf { it.startsWith("https://") } ?: return null
            return parts
                .drop(1)
                .mapIndexedNotNull { level, raw -> level(template, level, raw.split('#')) }
                .lastOrNull()
        }

        private fun level(
            template: String,
            level: Int,
            f: List<String>,
        ): YouTubeStoryboard? {
            if (f.size < LEVEL_FIELDS) return null
            val width = f[0].toIntOrNull() ?: return null
            val height = f[1].toIntOrNull() ?: return null
            val count = f[2].toIntOrNull()?.takeIf { it > 0 } ?: return null
            val columns = f[3].toIntOrNull()?.takeIf { it > 0 } ?: return null
            val rows = f[4].toIntOrNull()?.takeIf { it > 0 } ?: return null
            val interval = f[5].toLongOrNull() ?: return null
            return YouTubeStoryboard(template, level, width, height, count, columns, rows, interval, f[6], f.getOrNull(7))
        }

        private const val LEVEL_FIELDS = 7
    }
}
