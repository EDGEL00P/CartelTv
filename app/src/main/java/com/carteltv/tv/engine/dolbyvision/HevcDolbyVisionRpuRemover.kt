package com.carteltv.tv.engine.dolbyvision

import androidx.media3.common.util.UnstableApi
import com.carteltv.tv.engine.hdr.findStartCode
import com.carteltv.tv.engine.hdr.hevcLayerId
import com.carteltv.tv.engine.hdr.hevcNalType
import com.carteltv.tv.engine.hdr.readLengthField
import com.carteltv.tv.engine.hdr.seiHasPayloadType
import com.carteltv.tv.engine.hdr.startCodeLength
import java.io.ByteArrayOutputStream

internal class ExposedByteArrayOutputStream(size: Int) : ByteArrayOutputStream(size) {
    fun backingArray(): ByteArray = buf
}

/**
 * Strips Dolby Vision RPU NAL units (HEVC NAL type 62) from an HEVC bitstream
 * on-the-fly, leaving the HDR10/HDR10+ base layer intact.
 */
@UnstableApi
internal object HevcDolbyVisionRpuRemover {

    private const val NAL_TYPE_DV_RPU = 62
    private const val NAL_TYPE_DV_EL = 63

    /**
     * Rewrites a length-delimited (MP4/fMP4) sample directly into a reusable
     * ExposedByteArrayOutputStream, removing any NAL unit whose type is 62 (DV RPU).
     * Returns true if anything was stripped, false otherwise.
     */
    fun stripRpuLengthDelimited(
        sample: ByteArray,
        sampleLen: Int,
        nalLengthFieldLength: Int,
        out: ExposedByteArrayOutputStream
    ): Boolean {
        if (sampleLen < nalLengthFieldLength) return false
        out.reset()
        var pos = 0
        var changed = false
        while (pos + nalLengthFieldLength <= sampleLen) {
            val nalSize = readLengthField(sample, pos, nalLengthFieldLength)
            val nalStart = pos + nalLengthFieldLength
            if (nalSize <= 0 || nalStart + nalSize > sampleLen) return false
            val nalType = hevcNalType(sample, nalStart)
            val layerId = hevcLayerId(sample, nalStart, sampleLen)
            val isRpu = nalType == NAL_TYPE_DV_RPU
            val isEnhancementLayer =
                layerId > 0 || nalType == NAL_TYPE_DV_EL
            val shouldDrop = isRpu || isEnhancementLayer
            if (shouldDrop) {
                changed = true
            } else {
                for (i in nalLengthFieldLength - 1 downTo 0) {
                    out.write((nalSize ushr (i * 8)) and 0xFF)
                }
                out.write(sample, nalStart, nalSize)
            }
            pos = nalStart + nalSize
        }
        return changed
    }

    private const val NAL_TYPE_PREFIX_SEI = 39
    private const val SEI_PAYLOAD_TYPE_MASTERING_DISPLAY = 137
    private const val SEI_PAYLOAD_TYPE_CONTENT_LIGHT_LEVEL = 144

    /**
     * Scans for a Prefix SEI NAL (type 39) that carries a Mastering
     * Display Colour Volume (137) or Content Light Level Info (144) message — i.e. the
     * base layer carries its own real HDR10 static metadata, independent of the
     * DV RPU. This is the actual discriminator between DV5 sources whose base
     * layer is directly viewable (safe to strip RPU) vs. ones that are only
     * valid via the DV reshaping curve (unsafe to strip). Every DV5 frame has
     * an RPU regardless — that's not a useful signal on its own.
     */
    fun containsHdr10StaticMetadataSei(
        sample: ByteArray,
        sampleLength: Int,
        nalUnitLengthFieldLength: Int
    ): Boolean {
        if (nalUnitLengthFieldLength !in 1..4) return false
        var offset = 0
        var found = false
        while (offset + nalUnitLengthFieldLength <= sampleLength) {
            val nalSize = readLengthField(sample, offset, nalUnitLengthFieldLength)
            offset += nalUnitLengthFieldLength
            if (nalSize <= 0 || offset + nalSize > sampleLength) break
            val nalType = hevcNalType(sample, offset)
            if (nalType == NAL_TYPE_PREFIX_SEI && nalSize >= 3 &&
                seiHasPayloadType(sample, offset, nalSize, SEI_PAYLOAD_TYPE_MASTERING_DISPLAY, SEI_PAYLOAD_TYPE_CONTENT_LIGHT_LEVEL)
            ) {
                found = true
            }
            offset += nalSize
        }
        return found
    }

    /**
     * Locates the first DV RPU NAL (HEVC type 62) in a length-delimited
     * (MP4/fMP4/MKV) sample and returns (nalOffset, nalSize) pointing at the NAL
     * *including* its 2-byte header, the exact slice
     * [DolbyVisionBridge.getRpuStaticMetadata] / [DolbyVisionBridge.detectRpuElType] expect.
     * Returns null when no RPU NAL is present. Read-only; does not mutate.
     */
    fun findRpuNalLengthDelimited(
        sample: ByteArray,
        sampleLen: Int,
        nalLengthFieldLength: Int
    ): Pair<Int, Int>? {
        if (nalLengthFieldLength !in 1..4) return null
        var pos = 0
        while (pos + nalLengthFieldLength <= sampleLen) {
            val nalSize = readLengthField(sample, pos, nalLengthFieldLength)
            val nalStart = pos + nalLengthFieldLength
            if (nalSize <= 0 || nalStart + nalSize > sampleLen) return null
            val nalType = hevcNalType(sample, nalStart)
            if (nalType == NAL_TYPE_DV_RPU) return nalStart to nalSize
            pos = nalStart + nalSize
        }
        return null
    }

    /**
     * Diagnostic: lists the HEVC NAL types in a length-delimited sample, in
     * walk order, so a probe that finds no RPU can be told apart from a framing
     * desync. An empty/short list or implausible types means the length-field
     * size is wrong; a sensible list without 62 means the sample carries no RPU.
     * Capped to avoid log spam.
     */
    fun listNalTypesLengthDelimited(
        sample: ByteArray,
        sampleLen: Int,
        nalLengthFieldLength: Int
    ): List<Int> {
        if (nalLengthFieldLength !in 1..4) return emptyList()
        val types = ArrayList<Int>(16)
        var pos = 0
        while (pos + nalLengthFieldLength <= sampleLen && types.size < 64) {
            val nalSize = readLengthField(sample, pos, nalLengthFieldLength)
            val nalStart = pos + nalLengthFieldLength
            if (nalSize <= 0 || nalStart + nalSize > sampleLen) break
            types += hevcNalType(sample, nalStart)
            pos = nalStart + nalSize
        }
        return types
    }

    /**
     * Annex-B (TS/raw HEVC) counterpart of [findRpuNalLengthDelimited]. Returns
     * (nalOffset, nalSize) of the first DV RPU NAL payload (excluding the start
     * code, including the 2-byte NAL header), or null when none is present.
     */
    fun findRpuNalAnnexB(
        sample: ByteArray,
        sampleLen: Int
    ): Pair<Int, Int>? {
        var scan = 0
        while (scan < sampleLen) {
            val startCode = findStartCode(sample, scan, sampleLen)
            if (startCode < 0) break
            val scLen = startCodeLength(sample, startCode, sampleLen)
            val nalBegin = startCode + scLen
            val nextStartCode = findStartCode(sample, nalBegin + 2, sampleLen)
            val nalEnd = if (nextStartCode < 0) sampleLen else nextStartCode
            if (nalBegin < nalEnd) {
                val nalType = hevcNalType(sample, nalBegin)
                if (nalType == NAL_TYPE_DV_RPU) return nalBegin to (nalEnd - nalBegin)
            }
            scan = nalEnd
        }
        return null
    }

    /**
     * Rewrites a length-delimited (MP4/fMP4) sample, removing any NAL unit
     * whose type is 62 (DV RPU). Returns the rewritten bytes, or null if
     * nothing was stripped (caller should use the original).
     */
    fun stripRpuLengthDelimited(
        sample: ByteArray,
        sampleLen: Int,
        nalLengthFieldLength: Int,
    ): ByteArray? {
        val out = ExposedByteArrayOutputStream(sampleLen)
        val changed = stripRpuLengthDelimited(sample, sampleLen, nalLengthFieldLength, out)
        return if (changed) out.toByteArray() else null
    }

    /**
     * Rewrites an Annex-B (TS/raw HEVC) sample directly into a reusable
     * ExposedByteArrayOutputStream, removing DV RPU NAL units.
     * Returns true if anything was stripped, false otherwise.
     */
    fun stripRpuAnnexB(
        sample: ByteArray,
        sampleLen: Int,
        out: ExposedByteArrayOutputStream
    ): Boolean {
        out.reset()
        var scan = 0
        var changed = false
        while (scan < sampleLen) {
            val startCode = findStartCode(sample, scan, sampleLen)
            if (startCode < 0) {
                out.write(sample, scan, sampleLen - scan)
                break
            }
            val scLen = startCodeLength(sample, startCode, sampleLen)
            val nalBegin = startCode + scLen
            val nextStartCode = findStartCode(sample, nalBegin + 2, sampleLen)
            val nalEnd = if (nextStartCode < 0) sampleLen else nextStartCode

            if (startCode > scan) out.write(sample, scan, startCode - scan)

            if (nalBegin < nalEnd) {
                val nalType = hevcNalType(sample, nalBegin)
                val layerId = hevcLayerId(sample, nalBegin, nalEnd)

                if (
                    nalType == NAL_TYPE_DV_RPU ||
                    nalType == NAL_TYPE_DV_EL ||
                    layerId > 0
                ) {
                    changed = true
                    // Drop start code + NAL payload entirely
                } else {
                    out.write(sample, startCode, nalEnd - startCode)
                }
            }
            scan = nalEnd
        }
        return changed
    }

    /**
     * Rewrites an Annex-B (TS/raw HEVC) sample, removing DV RPU NAL units.
     * Returns the rewritten bytes, or null if nothing was stripped.
     */
    fun stripRpuAnnexB(sample: ByteArray, sampleLen: Int): ByteArray? {
        val out = ExposedByteArrayOutputStream(sampleLen)
        val changed = stripRpuAnnexB(sample, sampleLen, out)
        return if (changed) out.toByteArray() else null
    }
}
