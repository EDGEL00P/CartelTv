package com.carteltv.tv.ui.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.engine.captions.SystemCaptions
import java.util.Locale

/** What to switch to when a title first starts. A null row means "leave what the player picked". */
internal data class TrackChoice(
    val audio: TrackRow? = null,
    val subtitle: TrackRow? = null,
    val subtitlesOff: Boolean = false,
)

private const val AUTO = "auto"
private const val OFF = "off"

/** A subtitle pick that turned subtitles off, remembered as one. */
internal const val TRACK_OFF: String = OFF

/** A row's identity across players of the same title: its language plus what the row says about itself. */
internal fun TrackRow.trackSignature(): String = "${language.orEmpty().lowercase(Locale.ROOT)}|$detail"

/** The ref a hand-picked track belongs to: every episode of one series shares its series' choice. */
internal fun trackKeyRef(refId: String): String =
    if (!refId.startsWith("series:")) refId else "series:" + refId.removePrefix("series:").substringBefore('/')

/** The language a subtitle preference names; null for "auto" and "off". */
internal fun subtitlePrefLanguage(pref: String): String? = pref.trim().lowercase().takeUnless { it.isEmpty() || it == AUTO || it == OFF }

private fun TrackRow.isForced() = "FORCED" in badges
private fun TrackRow.isExtra() = "COMMENTARY" in badges || "AD" in badges
private fun TrackRow.isSignsAndSongs() = detail.contains("sign", ignoreCase = true) || detail.contains("song", ignoreCase = true)

/**
 * Picks the audio and subtitle tracks the viewer would pick by hand.
 *
 * Audio: the preferred language (the device's when none is set), never commentary or audio description,
 * keeping the track already playing if it is in that language, else the fullest channel layout.
 * Subtitles ([subtitlePref] "auto"): off while the audio is in the viewer's language, a full-dialogue track in
 * that language when it is not. "off" never shows subtitles; a language code always shows that language.
 */
internal fun chooseTracks(
    audio: List<TrackRow>,
    subtitles: List<TrackRow>,
    audioPref: String,
    subtitlePref: String,
    deviceLanguage: String,
): TrackChoice {
    val wantedAudio = trackLanguage(audioPref.ifBlank { deviceLanguage })
    val candidates = audio.filter { !it.isOff && !it.isExtra() }
    val matching = candidates.filter { wantedAudio != null && trackLanguage(it.language) == wantedAudio }
    val chosenAudio = matching.firstOrNull { it.isSelected } ?: matching.maxByOrNull { it.channels }

    val pref = subtitlePref.trim().lowercase().ifEmpty { AUTO }
    if (pref == OFF) return TrackChoice(audio = chosenAudio, subtitlesOff = true)

    val playing = chosenAudio ?: audio.firstOrNull { it.isSelected }
    val audioLanguage = trackLanguage(playing?.language)
    val wantedSubs = if (pref == AUTO) wantedAudio else trackLanguage(pref)
    val inWanted = subtitles.filter { !it.isOff && wantedSubs != null && trackLanguage(it.language) == wantedSubs }
    val full = inWanted.filter { !it.isForced() && !it.isExtra() && !it.isSignsAndSongs() }
    val bestFull = full.minByOrNull { it.badges.size }

    return when {
        pref != AUTO -> TrackChoice(audio = chosenAudio, subtitle = bestFull, subtitlesOff = bestFull == null)
        audioLanguage == null -> TrackChoice(audio = chosenAudio)
        audioLanguage == wantedSubs -> {
            val forced = inWanted.firstOrNull { it.isForced() }
            TrackChoice(audio = chosenAudio, subtitle = forced, subtitlesOff = forced == null)
        }
        else -> {
            val fallback = inWanted.firstOrNull { it.isForced() }
            val pick = bestFull ?: fallback
            TrackChoice(audio = chosenAudio, subtitle = pick, subtitlesOff = pick == null)
        }
    }
}

/**
 * Applies the viewer's saved languages to freshly loaded [tracks]. Without [includeAudio] the playing
 * audio is left alone and only subtitles follow it.
 */
internal fun applyPreferredTracks(
    context: Context,
    player: ExoPlayer,
    tracks: Tracks,
    includeAudio: Boolean = true,
    /** The title or series whose hand-picked tracks win over the language rule; null to follow the rule alone. */
    ref: String? = null,
) {
    val device = Locale.getDefault().language
    val audio = getTrackList(context, tracks, TrackType.AUDIO, context::getString)
    val subtitles = getTrackList(context, tracks, TrackType.SUBTITLE, context::getString)
    val choice =
        chooseTracks(
            if (includeAudio) audio else audio.filter { it.isSelected },
            subtitles,
            AppPreferences.language.preferredAudioLanguage,
            // An explicit in-app language always wins; otherwise CaptioningManager decides.
            SystemCaptions.subtitlePref(
                AppPreferences.language.preferredSubtitleLanguage,
                SystemCaptions.defaults(context),
                device,
            ),
            device,
        )
    val wanted = withRememberedTracks(choice, audio, subtitles, ref)
    applyTrackChoice(player, if (includeAudio) wanted else wanted.copy(audio = null))
}

/**
 * The tracks the viewer picked by hand for this title last time, where the same tracks are still in the file. A pick
 * that is gone (another rip, a different episode) falls back to the language rule instead of guessing.
 */
private fun withRememberedTracks(
    choice: TrackChoice,
    audio: List<TrackRow>,
    subtitles: List<TrackRow>,
    ref: String?,
): TrackChoice {
    if (ref == null) return choice
    val savedAudio = AppPreferences.playback.titleAudioTrack(ref)
    val savedSubs = AppPreferences.playback.titleSubtitleTrack(ref)
    val audioRow = savedAudio?.let { key -> audio.firstOrNull { !it.isOff && it.trackSignature() == key } }
    val subsRow =
        savedSubs
            ?.takeIf { it != TRACK_OFF }
            ?.let { key -> subtitles.firstOrNull { !it.isOff && it.trackSignature() == key } }
    return TrackChoice(
        audio = audioRow ?: choice.audio,
        subtitle =
            when {
                savedSubs == TRACK_OFF -> null
                subsRow != null -> subsRow
                else -> choice.subtitle
            },
        subtitlesOff =
            when {
                savedSubs == TRACK_OFF -> true
                subsRow != null -> false
                else -> choice.subtitlesOff
            },
    )
}

internal fun applyTrackChoice(player: ExoPlayer, choice: TrackChoice) {
    choice.audio?.takeIf { !it.isSelected }?.let { selectTrack(player, TrackType.AUDIO, it) }
    when {
        choice.subtitle != null -> selectTrack(player, TrackType.SUBTITLE, choice.subtitle)
        choice.subtitlesOff -> player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }
}

