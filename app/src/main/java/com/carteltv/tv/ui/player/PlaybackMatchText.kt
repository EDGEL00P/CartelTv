@file:UnstableApi

package com.carteltv.tv.ui.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi

/**
 * What is playing, written the way release names spell it, for a badge pack to match: Nuvio's player reads the
 * decoders the same way, so a pack's `2160p`, `DV`, `DD+` or `5.1` patterns light up from the stream itself. The
 * source's [texts] only add what a decoder cannot report (Atmos inside E-AC-3 or TrueHD, DTS-HD MA, DTS:X, HDR10+),
 * and only once the decoder has confirmed the base format.
 */
internal fun playbackMatchText(
    video: Format?,
    audio: Format?,
    texts: List<String>,
): String {
    val decoded =
        buildList {
            video?.let {
                addAll(resolutionTokens(it))
                addAll(videoCodecTokens(it))
                addAll(dynamicRangeTokens(it))
            }
            audio?.let {
                addAll(audioCodecTokens(it))
                channelToken(it.channelCount)?.let(::add)
                it.language?.takeIf(String::isNotBlank)?.let { code ->
                    add(code)
                    trackLanguage(code)?.let(::add)
                }
            }
        }
    return (decoded + confirmedByTexts(decoded, texts.joinToString(" "))).distinct().joinToString(" ")
}

private fun resolutionTokens(video: Format): List<String> {
    val width = video.width
    val height = video.height
    if (width <= 0 || height <= 0) return emptyList()
    return when {
        width >= 3800 || height >= 2100 -> listOf("2160p", "4K", "UHD")
        width >= 2500 || height >= 1400 -> listOf("1440p", "2K")
        width >= 1900 || height >= 1000 -> listOf("1080p", "FHD")
        width >= 1260 || height >= 700 -> listOf("720p")
        else -> listOf("${height}p", "SD")
    }
}

private fun videoCodecTokens(video: Format): List<String> =
    when (val codec = videoCodecOf(video.codecs, video.sampleMimeType)) {
        null -> emptyList()
        VideoCodec.HEVC -> listOf("HEVC", "H.265", "H265", "x265")
        VideoCodec.AVC -> listOf("AVC", "H.264", "H264", "x264")
        else -> listOf(codec.label)
    }

private fun dynamicRangeTokens(video: Format): List<String> {
    val transfer = video.colorInfo?.colorTransfer
    val ranges =
        buildList {
            if (isDolbyVision(video.codecs, video.sampleMimeType)) addAll(listOf("DV", "DoVi", "Dolby Vision"))
            if (transfer == C.COLOR_TRANSFER_ST2084) addAll(listOf("HDR", "HDR10"))
            if (transfer == C.COLOR_TRANSFER_HLG) addAll(listOf("HDR", "HLG"))
        }
    // Every HDR format is at least 10-bit, so a stream that does not state its depth still reads as one.
    val depth = video.colorInfo?.lumaBitdepth?.takeIf { it > 0 } ?: HDR_BIT_DEPTH.takeIf { ranges.isNotEmpty() }
    return ranges + listOfNotNull(depth?.let { "${it}bit" })
}

private fun audioCodecTokens(audio: Format): List<String> {
    val codec = audioCodecOf(audio.codecs, audio.sampleMimeType) ?: return emptyList()
    val described = "${audio.codecs.orEmpty()} ${audio.label.orEmpty()}".lowercase()
    val family =
        when (codec) {
            AudioCodec.EAC3, AudioCodec.EAC3_ATMOS -> listOf("DD+", "DDP", "EAC3")
            AudioCodec.AC3 -> listOf("DD", "AC3")
            AudioCodec.AC4 -> listOf("AC-4", "AC4")
            AudioCodec.TRUEHD -> listOf("TrueHD")
            AudioCodec.DTS, AudioCodec.DTS_EXPRESS -> listOf("DTS")
            AudioCodec.DTS_HD ->
                // "dtsl" is the lossless (Master Audio) DTS-HD stream; a track label can say so too.
                if (audio.codecs.orEmpty().startsWith(DTS_LOSSLESS) || MASTER_AUDIO.containsMatchIn(described)) {
                    listOf("DTS", "DTS-HD", "DTS-HD MA")
                } else {
                    listOf("DTS", "DTS-HD")
                }
            AudioCodec.DTS_X -> listOf("DTS", "DTS:X")
            else -> listOf(codec.short)
        }
    val atmos = codec == AudioCodec.EAC3_ATMOS || "atmos" in described
    return if (atmos) family + "Atmos" else family
}

private fun channelToken(channels: Int): String? =
    when (channels) {
        1 -> "1.0"
        2 -> "2.0"
        6 -> "5.1"
        8 -> "7.1"
        else -> null
    }

/** Tokens a release name adds on top of a format the decoder already reported, never in place of one. */
private fun confirmedByTexts(
    decoded: List<String>,
    joined: String,
): List<String> {
    if (decoded.isEmpty() || joined.isBlank()) return emptyList()
    return buildList {
        if (("DD+" in decoded || "TrueHD" in decoded) && "Atmos" !in decoded && ATMOS.containsMatchIn(joined)) add("Atmos")
        if ("DTS-HD" in decoded && "DTS-HD MA" !in decoded && DTS_HD_MA.containsMatchIn(joined)) add("DTS-HD MA")
        if ("DTS" in decoded && "DTS:X" !in decoded && DTS_X.containsMatchIn(joined)) add("DTS:X")
        if ("HDR10" in decoded && HDR10_PLUS.containsMatchIn(joined)) add("HDR10+")
    }
}

private const val HDR_BIT_DEPTH = 10
private const val DTS_LOSSLESS = "dtsl"

private val MASTER_AUDIO = Regex("""\b(ma|master audio)\b""")
private val ATMOS = Regex("""\batmos\b""", RegexOption.IGNORE_CASE)
private val DTS_HD_MA = Regex("""dts[ ._-]?hd[ ._-]?ma\b|master[ ._-]?audio""", RegexOption.IGNORE_CASE)
private val DTS_X = Regex("""\bdts[ ._:-]?x\b""", RegexOption.IGNORE_CASE)
private val HDR10_PLUS = Regex("""\bhdr10(\+|plus)""", RegexOption.IGNORE_CASE)
