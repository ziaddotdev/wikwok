package com.ziadev.wikwok.media

import java.io.ByteArrayOutputStream

/**
 * Pure Kotlin minimal ISO BMFF (.m4a) writer for AAC-LC audio with NO edit list (no `edts`/`elst` box),
 * equivalent to ffmpeg's `-use_editlist 0` requirement for WhatsApp sound stickers.
 * Also includes a recursive box scanner used by WhatsAppValidator.
 */
object NoEditListMp4Muxer {

    data class AacFrame(
        val data: ByteArray,
        val durationSamples: Int = 1024, // Standard AAC-LC frame size
    )

    data class Mp4Metadata(
        val isValid: Boolean,
        val hasEditList: Boolean,
        val channels: Int,
        val sampleRate: Int,
        val durationMs: Long,
        val byteSize: Int,
        val error: String? = null,
    )

    fun mux(
        frames: List<AacFrame>,
        audioSpecificConfig: ByteArray,
        sampleRate: Int = 48_000,
        channels: Int = 1,
    ): ByteArray {
        require(frames.isNotEmpty()) { "At least one AAC frame is required" }

        val totalSamples = frames.sumOf { it.durationSamples.toLong() }
        val durationMs = ((totalSamples * 1000L) / sampleRate).coerceAtLeast(1L)

        // ftyp box (28 bytes)
        val ftypPayload = ByteArrayOutputStream()
        ftypPayload.write("M4A ".toByteArray(Charsets.US_ASCII))
        writeU32BE(ftypPayload, 0)
        ftypPayload.write("isom".toByteArray(Charsets.US_ASCII))
        ftypPayload.write("iso2".toByteArray(Charsets.US_ASCII))
        ftypPayload.write("mp41".toByteArray(Charsets.US_ASCII))
        val ftyp = box("ftyp", ftypPayload.toByteArray())

        // mdat box
        val mdatData = ByteArrayOutputStream()
        for (f in frames) mdatData.write(f.data)
        val mdat = box("mdat", mdatData.toByteArray())

        val firstChunkOffset = ftyp.size + 8 // start of raw AAC inside mdat

        // Build moov WITHOUT edts/elst
        val moov = buildMoov(
            frames = frames,
            asc = audioSpecificConfig,
            sampleRate = sampleRate,
            channels = channels,
            totalSamples = totalSamples,
            durationMs = durationMs,
            chunkOffset = firstChunkOffset,
        )

        val out = ByteArrayOutputStream(ftyp.size + mdat.size + moov.size)
        out.write(ftyp)
        out.write(mdat)
        out.write(moov)
        return out.toByteArray()
    }

    fun scanMetadata(bytes: ByteArray): Mp4Metadata {
        if (bytes.size < 16) return invalid(bytes.size, "Buffer too small for MP4")
        val ftypName = String(bytes, 4, 4, Charsets.US_ASCII)
        if (ftypName != "ftyp") return invalid(bytes.size, "Missing ftyp box")

        var hasEditList = false
        var sampleRate = 0
        var channels = 1
        var durationMs = 0L

        fun walk(start: Int, end: Int) {
            var pos = start
            while (pos + 8 <= end) {
                var boxSize = readU32BE(bytes, pos).toLong() and 0xFFFFFFFFL
                val type = String(bytes, pos + 4, 4, Charsets.US_ASCII)
                var headerSize = 8
                if (boxSize == 1L && pos + 16 <= end) {
                    boxSize = readU64BE(bytes, pos + 8)
                    headerSize = 16
                } else if (boxSize == 0L) {
                    boxSize = (end - pos).toLong()
                }
                if (boxSize < headerSize || pos + boxSize > end) return
                val payloadStart = pos + headerSize
                val payloadEnd = (pos + boxSize).toInt()

                when (type) {
                    "edts", "elst" -> hasEditList = true
                    "mdhd" -> {
                        val version = bytes[payloadStart].toInt() and 0xFF
                        if (version == 0 && payloadStart + 20 <= payloadEnd) {
                            val ts = readU32BE(bytes, payloadStart + 12).toLong() and 0xFFFFFFFFL
                            val dur = readU32BE(bytes, payloadStart + 16).toLong() and 0xFFFFFFFFL
                            if (ts > 0) {
                                sampleRate = ts.toInt()
                                durationMs = (dur * 1000L) / ts
                            }
                        } else if (version == 1 && payloadStart + 32 <= payloadEnd) {
                            val ts = readU32BE(bytes, payloadStart + 20).toLong() and 0xFFFFFFFFL
                            val dur = readU64BE(bytes, payloadStart + 24)
                            if (ts > 0) {
                                sampleRate = ts.toInt()
                                durationMs = (dur * 1000L) / ts
                            }
                        }
                    }
                    "stsd" -> {
                        if (payloadStart + 8 <= payloadEnd) {
                            walk(payloadStart + 8, payloadEnd)
                        }
                    }
                    "mp4a" -> {
                        if (payloadStart + 28 <= payloadEnd) {
                            channels = readU16BE(bytes, payloadStart + 16)
                        }
                    }
                    "moov", "trak", "mdia", "minf", "stbl", "dinf" -> {
                        walk(payloadStart, payloadEnd)
                    }
                }
                pos = payloadEnd
            }
        }

        walk(0, bytes.size)

        return Mp4Metadata(
            isValid = true,
            hasEditList = hasEditList,
            channels = channels,
            sampleRate = sampleRate,
            durationMs = durationMs,
            byteSize = bytes.size,
        )
    }

    private fun buildMoov(
        frames: List<AacFrame>,
        asc: ByteArray,
        sampleRate: Int,
        channels: Int,
        totalSamples: Long,
        durationMs: Long,
        chunkOffset: Int,
    ): ByteArray {
        val mvhd = buildMvhd(durationMs)
        val tkhd = buildTkhd(durationMs)
        val mdhd = buildMdhd(sampleRate, totalSamples)
        val hdlr = buildHdlr()
        val smhd = box("smhd", ByteArray(8))
        val url = box("url ", byteArrayOf(0, 0, 0, 1))
        val drefPayload = ByteArrayOutputStream().apply {
            writeU32BE(this, 0)
            writeU32BE(this, 1)
            write(url)
        }.toByteArray()
        val dinf = box("dinf", box("dref", drefPayload))
        val stsd = buildStsd(sampleRate, channels, asc)
        val stts = buildStts(frames)
        val stsc = buildStsc(frames.size)
        val stsz = buildStsz(frames)
        val stco = buildStco(chunkOffset)

        val stbl = box("stbl", concat(stsd, stts, stsc, stsz, stco))
        val minf = box("minf", concat(smhd, dinf, stbl))
        val mdia = box("mdia", concat(mdhd, hdlr, minf))
        val trak = box("trak", concat(tkhd, mdia)) // Intentionally NO edts/elst!
        return box("moov", concat(mvhd, trak))
    }

    private fun buildMvhd(durationMs: Long): ByteArray {
        val out = ByteArrayOutputStream()
        writeU32BE(out, 0) // version + flags
        writeU32BE(out, 0) // creation time
        writeU32BE(out, 0) // mod time
        writeU32BE(out, 1000) // timescale
        writeU32BE(out, durationMs.toInt())
        writeU32BE(out, 0x00010000) // rate 1.0
        writeU16BE(out, 0x0100) // volume 1.0
        out.write(ByteArray(10)) // reserved
        writeIdentityMatrix(out)
        out.write(ByteArray(24)) // pre_defined
        writeU32BE(out, 2) // next_track_id
        return box("mvhd", out.toByteArray())
    }

    private fun buildTkhd(durationMs: Long): ByteArray {
        val out = ByteArrayOutputStream()
        writeU32BE(out, 0x00000003) // version 0, enabled | in_movie
        writeU32BE(out, 0) // creation
        writeU32BE(out, 0) // mod
        writeU32BE(out, 1) // track id
        writeU32BE(out, 0) // reserved
        writeU32BE(out, durationMs.toInt())
        out.write(ByteArray(8)) // reserved
        writeU16BE(out, 0) // layer
        writeU16BE(out, 0) // alternate group
        writeU16BE(out, 0x0100) // volume 1.0
        writeU16BE(out, 0) // reserved
        writeIdentityMatrix(out)
        writeU32BE(out, 0) // width
        writeU32BE(out, 0) // height
        return box("tkhd", out.toByteArray())
    }

    private fun buildMdhd(sampleRate: Int, totalSamples: Long): ByteArray {
        val out = ByteArrayOutputStream()
        writeU32BE(out, 0)
        writeU32BE(out, 0)
        writeU32BE(out, 0)
        writeU32BE(out, sampleRate)
        writeU32BE(out, totalSamples.toInt())
        writeU16BE(out, 0x55C4) // lang "und"
        writeU16BE(out, 0)
        return box("mdhd", out.toByteArray())
    }

    private fun buildHdlr(): ByteArray {
        val out = ByteArrayOutputStream()
        writeU32BE(out, 0)
        writeU32BE(out, 0)
        out.write("soun".toByteArray(Charsets.US_ASCII))
        out.write(ByteArray(12))
        out.write("wikwok\u0000".toByteArray(Charsets.UTF_8))
        return box("hdlr", out.toByteArray())
    }

    private fun buildStsd(sampleRate: Int, channels: Int, asc: ByteArray): ByteArray {
        val esds = buildEsds(asc)
        val mp4a = ByteArrayOutputStream()
        mp4a.write(ByteArray(6)) // reserved
        writeU16BE(mp4a, 1) // data_reference_index
        mp4a.write(ByteArray(8)) // reserved
        writeU16BE(mp4a, channels)
        writeU16BE(mp4a, 16) // sample size
        writeU16BE(mp4a, 0) // pre_defined
        writeU16BE(mp4a, 0) // reserved
        writeU32BE(mp4a, sampleRate shl 16) // fixed point 16.16
        mp4a.write(esds)
        val mp4aBox = box("mp4a", mp4a.toByteArray())

        val stsd = ByteArrayOutputStream()
        writeU32BE(stsd, 0) // version + flags
        writeU32BE(stsd, 1) // entry_count
        stsd.write(mp4aBox)
        return box("stsd", stsd.toByteArray())
    }

    private fun buildEsds(asc: ByteArray): ByteArray {
        val decSpec = byteArrayOf(0x05, asc.size.toByte()) + asc
        val decConfig = ByteArrayOutputStream().apply {
            write(0x04) // DecoderConfigDescrTag
            write(13 + decSpec.size)
            write(0x40) // MPEG-4 Audio
            write(0x15) // streamType audio
            write(0); write(0); write(0) // bufferSizeDB
            writeU32BE(this, 64_000) // maxBitrate
            writeU32BE(this, 48_000) // avgBitrate
            write(decSpec)
        }.toByteArray()
        val slConfig = byteArrayOf(0x06, 0x01, 0x02)
        val esDesc = ByteArrayOutputStream().apply {
            write(0x03) // ES_DescrTag
            write(3 + decConfig.size + slConfig.size)
            writeU16BE(this, 1) // ES_ID
            write(0) // flags
            write(decConfig)
            write(slConfig)
        }.toByteArray()
        val payload = ByteArrayOutputStream().apply {
            writeU32BE(this, 0) // version + flags
            write(esDesc)
        }.toByteArray()
        return box("esds", payload)
    }

    private fun buildStts(frames: List<AacFrame>): ByteArray {
        val runs = ArrayList<Pair<Int, Int>>()
        for (f in frames) {
            if (runs.isNotEmpty() && runs.last().second == f.durationSamples) {
                runs[runs.lastIndex] = (runs.last().first + 1) to f.durationSamples
            } else {
                runs.add(1 to f.durationSamples)
            }
        }
        val out = ByteArrayOutputStream()
        writeU32BE(out, 0)
        writeU32BE(out, runs.size)
        for ((count, delta) in runs) {
            writeU32BE(out, count)
            writeU32BE(out, delta)
        }
        return box("stts", out.toByteArray())
    }

    private fun buildStsc(frameCount: Int): ByteArray {
        val out = ByteArrayOutputStream()
        writeU32BE(out, 0)
        writeU32BE(out, 1)
        writeU32BE(out, 1) // first_chunk
        writeU32BE(out, frameCount) // samples_per_chunk
        writeU32BE(out, 1) // sample_description_index
        return box("stsc", out.toByteArray())
    }

    private fun buildStsz(frames: List<AacFrame>): ByteArray {
        val out = ByteArrayOutputStream()
        writeU32BE(out, 0)
        writeU32BE(out, 0) // variable size
        writeU32BE(out, frames.size)
        for (f in frames) writeU32BE(out, f.data.size)
        return box("stsz", out.toByteArray())
    }

    private fun buildStco(chunkOffset: Int): ByteArray {
        val out = ByteArrayOutputStream()
        writeU32BE(out, 0)
        writeU32BE(out, 1)
        writeU32BE(out, chunkOffset)
        return box("stco", out.toByteArray())
    }

    private fun writeIdentityMatrix(out: ByteArrayOutputStream) {
        writeU32BE(out, 0x00010000); writeU32BE(out, 0); writeU32BE(out, 0)
        writeU32BE(out, 0); writeU32BE(out, 0x00010000); writeU32BE(out, 0)
        writeU32BE(out, 0); writeU32BE(out, 0); writeU32BE(out, 0x40000000)
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(8 + payload.size)
        writeU32BE(out, 8 + payload.size)
        out.write(type.toByteArray(Charsets.US_ASCII))
        out.write(payload)
        return out.toByteArray()
    }

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(arrays.sumOf { it.size })
        for (a in arrays) out.write(a)
        return out.toByteArray()
    }

    private fun writeU16BE(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeU32BE(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun readU16BE(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    private fun readU32BE(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or
            ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or
            (b[o + 3].toInt() and 0xFF)

    private fun readU64BE(b: ByteArray, o: Int): Long {
        var r = 0L
        for (i in 0 until 8) r = (r shl 8) or (b[o + i].toLong() and 0xFFL)
        return r
    }

    private fun invalid(size: Int, error: String) = Mp4Metadata(
        isValid = false,
        hasEditList = false,
        channels = 0,
        sampleRate = 0,
        durationMs = 0L,
        byteSize = size,
        error = error,
    )
}
