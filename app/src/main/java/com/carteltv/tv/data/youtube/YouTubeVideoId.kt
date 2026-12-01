package com.carteltv.tv.data.youtube

/**
 * The one reading of a video id, whatever an add-on, a panel or a deep link handed over: a bare id, a watch
 * link, a Shorts, live or embed path, a youtu.be link, the mobile or music host, with extra parameters or a
 * trailing slash. Anything else names no video, and is refused here rather than sent to YouTube as if it did.
 */
object YouTubeVideoId {
    const val LENGTH = 11

    private val ID = Regex("[A-Za-z0-9_-]{$LENGTH}")

    /** Path segments a video id follows: /shorts/<id>, /live/<id>, /embed/<id>, /v/<id>, /e/<id>. */
    private val ID_PATHS = setOf("shorts", "live", "embed", "v", "e")

    private val HOSTS =
        setOf(
            "youtu.be",
            "youtube.com",
            "www.youtube.com",
            "m.youtube.com",
            "music.youtube.com",
            "youtube-nocookie.com",
            "www.youtube-nocookie.com",
        )

    /** The video [raw] names, or null when it names none. */
    fun normalize(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        valid(text)?.let { return it }

        val afterScheme = if ("://" in text) text.substringAfter("://") else text
        val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#').lowercase()
        val segments = text.substringBefore('?').substringBefore('#').split('/').filter { it.isNotEmpty() }

        queryValue(text.substringAfter('?', ""), "v")?.let { valid(it) }?.let { return it }
        for ((at, segment) in segments.withIndex()) {
            if (segment !in ID_PATHS) continue
            valid(segments.getOrNull(at + 1))?.let { return it }
        }
        // youtu.be/<id> and /<id>/: the id is the last path segment of a YouTube host.
        if (host in HOSTS) return valid(segments.lastOrNull())
        return null
    }

    /** [raw] trimmed when it is already a video id; null otherwise. */
    fun valid(raw: String?): String? = raw?.trim()?.takeIf { ID.matches(it) }

    private fun queryValue(
        query: String,
        name: String,
    ): String? =
        query
            .split('&')
            .firstOrNull { it.substringBefore('=') == name }
            ?.substringAfter('=', "")
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
}
