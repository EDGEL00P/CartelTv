package com.carteltv.tv.engine.hdr

/** Big-endian NAL length prefix of [lengthBytes] bytes at [offset] (length-delimited MP4/MKV framing). */
internal fun readLengthField(data: ByteArray, offset: Int, lengthBytes: Int): Int {
    var value = 0
    for (i in 0 until lengthBytes) value = (value shl 8) or (data[offset + i].toInt() and 0xFF)
    return value
}

/** The HEVC nal_unit_type: bits 1-6 of the NAL header byte at [offset]. */
internal fun hevcNalType(data: ByteArray, offset: Int): Int = (data[offset].toInt() ushr 1) and 0x3F

/** The HEVC nuh_layer_id, split across the two header bytes at [offset]; 0 when the second is at or past [limit]. */
internal fun hevcLayerId(data: ByteArray, offset: Int, limit: Int): Int =
    if (offset + 1 >= limit) 0 else ((data[offset].toInt() and 0x01) shl 5) or ((data[offset + 1].toInt() and 0xF8) ushr 3)

/** Offset of the next Annex-B start code (00 00 01 or 00 00 00 01) at or after [from], or -1. */
internal fun findStartCode(data: ByteArray, from: Int, limit: Int): Int {
    var i = from
    while (i + 2 < limit) {
        if (data[i].toInt() == 0 && data[i + 1].toInt() == 0) {
            if (data[i + 2].toInt() == 1) return i
            if (i + 3 < limit && data[i + 2].toInt() == 0 && data[i + 3].toInt() == 1) return i
        }
        i++
    }
    return -1
}

/** Length of the start code [findStartCode] found at [offset]: 4 for 00 00 00 01, otherwise 3. */
internal fun startCodeLength(data: ByteArray, offset: Int, limit: Int): Int =
    if (offset + 3 < limit && data[offset + 2].toInt() == 0 && data[offset + 3].toInt() == 1) 4 else 3

/**
 * Whether the prefix-SEI NAL at [offset] carries a message of type [first] or [second]. One NAL can hold several
 * messages (x265 writes mastering display and content light level back to back), so the first payload type alone
 * is not an answer. Payload sizes count RBSP bytes, so the walk steps over emulation-prevention bytes.
 */
internal fun seiHasPayloadType(d: ByteArray, offset: Int, size: Int, first: Int, second: Int): Boolean {
    val end = offset + size
    var i = offset + 2
    fun skipEmulationPrevention() {
        while (i < end && d[i] == 3.toByte() && d[i - 1] == 0.toByte() && d[i - 2] == 0.toByte()) i++
    }
    fun take(): Int {
        skipEmulationPrevention()
        if (i >= end) return -1
        return d[i++].toInt() and 0xFF
    }
    while (true) {
        skipEmulationPrevention()
        // End of the RBSP, or its trailing bits.
        if (i >= end || (i == end - 1 && d[i] == 0x80.toByte())) return false
        var type = 0
        var b: Int
        do { b = take(); if (b < 0) return false; type += b } while (b == 0xFF)
        var payloadBytes = 0L
        do { b = take(); if (b < 0) return false; payloadBytes += b } while (b == 0xFF)
        if (type == first || type == second) return true
        var left = payloadBytes
        while (left-- > 0L) { skipEmulationPrevention(); if (i >= end) return false; i++ }
    }
}
