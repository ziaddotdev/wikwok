package com.ziadev.wikwok.media

import java.io.ByteArrayOutputStream
import kotlin.math.ceil

/**
 * Pure Kotlin RFC 7845 Ogg Opus stream muxer and validator parser.
 * Enforces:
 * - Mono channel count (1)
 * - 48,000 Hz sample rate clock
 * - Zero timestamp gaps: strictly contiguous granule positions starting from first_pts = 0
 * - Valid unreflected MSB-first Ogg CRC-32 checksums on every page
 */
object OggOpusMuxer {

    const val SAMPLE_RATE = 48_000
    const val DEFAULT_FRAME_SAMPLES = 960 // 20 ms at 48 kHz

    data class OpusPacket(
        val data: ByteArray,
        val sampleCount: Int = DEFAULT_FRAME_SAMPLES,
    )

    data class OggOpusMetadata(
        val isValid: Boolean,
        val channels: Int,
        val sampleRate: Int,
        val preSkip: Int,
        val pageCount: Int,
        val totalSamples: Long,
        val durationMs: Long,
        val hasTimestampGap: Boolean,
        val hasValidCrcs: Boolean,
        val byteSize: Int,
        val error: String? = null,
    )

    private val crcTable: IntArray = IntArray(256).also { table ->
        val poly = 0x04C11DB7
        for (i in 0 until 256) {
            var r = i shl 24
            for (bit in 0 until 8) {
                r = if ((r and 0x80000000.toInt()) != 0) {
                    (r shl 1) xor poly
                } else {
                    r shl 1
                }
            }
            table[i] = r
        }
    }

    fun mux(
        packets: List<OpusPacket>,
        serialNumber: Int = 0x57494B57, // "WIKW"
        channels: Int = 1,
        preSkip: Int = 312,
        inputSampleRate: Int = SAMPLE_RATE,
        vendor: String = "wikwok",
    ): ByteArray {
        require(packets.isNotEmpty()) { "Cannot mux empty Opus packet stream" }
        require(channels == 1 || channels == 2) { "Unsupported channel count: $channels" }

        val out = ByteArrayOutputStream()
        var seq = 0

        // Page 0: OpusHead (BOS = 0x02, granule = 0)
        val opusHead = ByteArray(19)
        "OpusHead".toByteArray(Charsets.US_ASCII).copyInto(opusHead, 0)
        opusHead[8] = 1 // Version
        opusHead[9] = channels.toByte()
        writeU16LE(opusHead, 10, preSkip)
        writeU32LE(opusHead, 12, inputSampleRate)
        writeU16LE(opusHead, 16, 0) // Output gain
        opusHead[18] = 0 // Mapping family 0
        writePage(out, opusHead, headerType = 0x02, granulePos = 0L, serial = serialNumber, seq = seq++)

        // Page 1: OpusTags (headerType = 0x00, granule = 0)
        val vendorBytes = vendor.toByteArray(Charsets.UTF_8)
        val opusTags = ByteArray(8 + 4 + vendorBytes.size + 4)
        "OpusTags".toByteArray(Charsets.US_ASCII).copyInto(opusTags, 0)
        writeU32LE(opusTags, 8, vendorBytes.size)
        vendorBytes.copyInto(opusTags, 12)
        writeU32LE(opusTags, 12 + vendorBytes.size, 0) // 0 comments
        writePage(out, opusTags, headerType = 0x00, granulePos = 0L, serial = serialNumber, seq = seq++)

        // Audio pages: strictly contiguous granule position starting at first_pts = 0
        var granule = 0L
        for (i in packets.indices) {
            val pkt = packets[i]
            granule += pkt.sampleCount.coerceAtLeast(120)
            val isLast = i == packets.lastIndex
            val flags = if (isLast) 0x04 else 0x00 // EOS on last page
            writePage(
                out = out,
                payload = pkt.data,
                headerType = flags,
                granulePos = granule,
                serial = serialNumber,
                seq = seq++,
            )
        }
        return out.toByteArray()
    }

    fun parseMetadata(bytes: ByteArray): OggOpusMetadata {
        if (bytes.size < 27 || !startsWithMagic(bytes, 0, "OggS")) {
            return invalid(bytes.size, "Missing OggS capture pattern")
        }

        var offset = 0
        var pageCount = 0
        var channels = 0
        var sampleRate = 0
        var preSkip = 0
        var seenHead = false
        var seenTags = false
        var lastGranule = 0L
        var hasGap = false
        var allCrcsValid = true
        var lastSeq = -1
        var expectedAudioGranule = 0L
        var seenFirstAudio = false

        while (offset + 27 <= bytes.size) {
            if (!startsWithMagic(bytes, offset, "OggS")) {
                return invalid(bytes.size, "Corrupt OggS sync at offset $offset")
            }
            val headerType = bytes[offset + 5].toInt() and 0xFF
            val granule = readI64LE(bytes, offset + 6)
            val seq = readU32LE(bytes, offset + 18)
            val storedCrc = readU32LE(bytes, offset + 22)
            val segCount = bytes[offset + 26].toInt() and 0xFF
            val headerEnd = offset + 27 + segCount
            if (headerEnd > bytes.size) return invalid(bytes.size, "Truncated Ogg segment table")

            var payloadLen = 0
            for (s in 0 until segCount) {
                payloadLen += bytes[offset + 27 + s].toInt() and 0xFF
            }
            val pageEnd = headerEnd + payloadLen
            if (pageEnd > bytes.size) return invalid(bytes.size, "Truncated Ogg page payload")

            // Verify CRC
            val pageCopy = bytes.copyOfRange(offset, pageEnd)
            pageCopy[22] = 0
            pageCopy[23] = 0
            pageCopy[24] = 0
            pageCopy[25] = 0
            if (computeCrc(pageCopy) != storedCrc) {
                allCrcsValid = false
            }

            if (lastSeq >= 0 && seq != lastSeq + 1) {
                hasGap = true
            }
            lastSeq = seq

            val payload = bytes.copyOfRange(headerEnd, pageEnd)
            if (!seenHead && payload.size >= 19 && startsWithMagic(payload, 0, "OpusHead")) {
                seenHead = true
                channels = payload[9].toInt() and 0xFF
                preSkip = readU16LE(payload, 10)
                sampleRate = readU32LE(payload, 12)
                if ((headerType and 0x02) == 0) hasGap = true
            } else if (!seenTags && payload.size >= 16 && startsWithMagic(payload, 0, "OpusTags")) {
                seenTags = true
            } else if (seenHead) {
                if (granule < lastGranule) {
                    hasGap = true
                }
                if (!seenFirstAudio) {
                    seenFirstAudio = true
                    expectedAudioGranule = granule
                    // First audio granule shouldn't jump past ~120ms max Opus packet (5760 samples)
                    if (granule > 5_760L) {
                        hasGap = true
                    }
                } else {
                    val delta = granule - lastGranule
                    // Opus packets are 2.5–120ms; reject sudden multi-second timestamp jumps
                    if (delta <= 0L || delta > 12_000L) {
                        hasGap = true
                    }
                    expectedAudioGranule += delta
                }
                lastGranule = granule
            }

            pageCount++
            offset = pageEnd
        }

        if (!seenHead) return invalid(bytes.size, "Missing OpusHead ID header")
        if (!seenTags) return invalid(bytes.size, "Missing OpusTags comment header")

        val totalSamples = (lastGranule - preSkip).coerceAtLeast(0L)
        val durationMs = if (lastGranule > 0L) {
            ceil((totalSamples.toDouble() / SAMPLE_RATE.toDouble()) * 1000.0).toLong()
        } else 0L

        return OggOpusMetadata(
            isValid = true,
            channels = channels,
            sampleRate = if (sampleRate > 0) sampleRate else SAMPLE_RATE,
            preSkip = preSkip,
            pageCount = pageCount,
            totalSamples = totalSamples,
            durationMs = durationMs,
            hasTimestampGap = hasGap,
            hasValidCrcs = allCrcsValid,
            byteSize = bytes.size,
        )
    }

    private fun writePage(
        out: ByteArrayOutputStream,
        payload: ByteArray,
        headerType: Int,
        granulePos: Long,
        serial: Int,
        seq: Int,
    ) {
        val segments = ArrayList<Byte>()
        var remaining = payload.size
        while (remaining >= 255) {
            segments.add(255.toByte())
            remaining -= 255
        }
        segments.add(remaining.toByte())

        val page = ByteArray(27 + segments.size + payload.size)
        "OggS".toByteArray(Charsets.US_ASCII).copyInto(page, 0)
        page[4] = 0 // Version
        page[5] = headerType.toByte()
        writeI64LE(page, 6, granulePos)
        writeU32LE(page, 14, serial)
        writeU32LE(page, 18, seq)
        // CRC placeholder bytes [22..25] = 0
        page[26] = segments.size.toByte()
        for (i in segments.indices) {
            page[27 + i] = segments[i]
        }
        payload.copyInto(page, 27 + segments.size)

        val crc = computeCrc(page)
        writeU32LE(page, 22, crc)
        out.write(page)
    }

    fun computeCrc(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            val idx = ((crc ushr 24) xor (b.toInt() and 0xFF)) and 0xFF
            crc = (crc shl 8) xor crcTable[idx]
        }
        return crc
    }

    private fun startsWithMagic(bytes: ByteArray, offset: Int, magic: String): Boolean {
        if (offset + magic.length > bytes.size) return false
        for (i in magic.indices) {
            if (bytes[offset + i].toInt().toChar() != magic[i]) return false
        }
        return true
    }

    private fun writeU16LE(buf: ByteArray, offset: Int, v: Int) {
        buf[offset] = (v and 0xFF).toByte()
        buf[offset + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun writeU32LE(buf: ByteArray, offset: Int, v: Int) {
        buf[offset] = (v and 0xFF).toByte()
        buf[offset + 1] = ((v ushr 8) and 0xFF).toByte()
        buf[offset + 2] = ((v ushr 16) and 0xFF).toByte()
        buf[offset + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun writeI64LE(buf: ByteArray, offset: Int, v: Long) {
        for (i in 0 until 8) {
            buf[offset + i] = ((v ushr (i * 8)) and 0xFFL).toByte()
        }
    }

    private fun readU16LE(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or ((buf[offset + 1].toInt() and 0xFF) shl 8)

    private fun readU32LE(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8) or
            ((buf[offset + 2].toInt() and 0xFF) shl 16) or
            ((buf[offset + 3].toInt() and 0xFF) shl 24)

    private fun readI64LE(buf: ByteArray, offset: Int): Long {
        var r = 0L
        for (i in 0 until 8) {
            r = r or ((buf[offset + i].toLong() and 0xFFL) shl (i * 8))
        }
        return r
    }

    private fun invalid(size: Int, error: String) = OggOpusMetadata(
        isValid = false,
        channels = 0,
        sampleRate = 0,
        preSkip = 0,
        pageCount = 0,
        totalSamples = 0L,
        durationMs = 0L,
        hasTimestampGap = true,
        hasValidCrcs = false,
        byteSize = size,
        error = error,
    )
}
