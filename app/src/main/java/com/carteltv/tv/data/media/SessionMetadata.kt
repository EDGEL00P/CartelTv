package com.carteltv.tv.data.media

import android.graphics.Bitmap
import android.media.MediaMetadata

/** What another app's media session names as playing; null when it names nothing. */
val MediaMetadata.sessionTitle: String?
    get() =
        (getString(MediaMetadata.METADATA_KEY_TITLE) ?: getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE))
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

/** The artist or show line under [title], unless the session only repeats the title there. */
fun MediaMetadata.sessionSubtitle(title: String): String? =
    (getString(MediaMetadata.METADATA_KEY_ARTIST) ?: getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE))
        ?.trim()
        ?.takeIf { it.isNotEmpty() && it != title }

/** Artwork the session sends with its metadata. */
val MediaMetadata.sessionArt: Bitmap?
    get() =
        getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

/** Artwork the session only links to. Only https: a content URI belongs to the other app and is not ours to read. */
val MediaMetadata.sessionArtUrl: String?
    get() =
        listOf(
            MediaMetadata.METADATA_KEY_ART_URI,
            MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
            MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
        ).firstNotNullOfOrNull { key -> getString(key)?.takeIf { it.startsWith("https://") } }
