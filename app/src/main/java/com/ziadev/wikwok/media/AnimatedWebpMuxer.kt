package com.ziadev.wikwok.media

import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Pure Kotlin Extended WebP (RIFF/WEBP + VP8X + ANIM + ANMF) muxer and binary parser.
 * Every ANMF frame is encoded with dispose-to-background (1) and no alpha-blending (1),
 * guaranteeing that frame 1 is always a complete standalone image (as required by WhatsApp).
 */
object AnimatedWebpMuxer {

    data class FrameInput(
        val singleFrameWebp: ByteArray,
        val durationMs: Int,
    )

    data class WebpChunk(
        val fourCc: String,
        val payload: ByteArray,
    )

    data class WebpMetadata(
        val isValidRiffWebp: Boolean,
        val width: Int,
        val height: Int,
        val isAnimated: Boolean,
        val hasAlpha: Boolean,
        val frameCount: Int,
        val frameDurationsMs: List<Int>,
        val totalDurationMs: Long,
        val byteSize: Int,
        val firstFrameComplete: Boolean,
        val error: String? = null,
    )

    fun mux(
        frames: List<FrameInput>,
        canvasWidth: Int = 512,
        canvasHeight: Int = 512,
        loopCount: Int = 0,
    ): ByteArray {
        require(frames.isNotEmpty()) { "At least one frame is required to mux WebP" }
        require(canvasWidth in 1..16_777_216 && canvasHeight in 1..16_777_216) {
            "Invalid canvas dimensions: ${canvasWidth}x${canvasHeight}"
        }

        // Single-frame shortcut only if caller explicitly wants animated WebP -> still emit ANIM/ANMF
        // so animated packs stay strictly animated even for 1-frame loops.
        val extracted = frames.map { frame ->
            val chunks = parseTopLevelChunks(frame.singleFrameWebp)
            val alph = chunks.firstOrNull { it.fourCc == "ALPH" }
            val image = chunks.firstOrNull { it.fourCc == "VP8 " || it.fourCc == "VP8L" }
                ?: throw IllegalArgumentException("Frame does not contain VP8 or VP8L bitstream")
            val hasAlphaBit = alph != null || (image.fourCc == "VP8L" && vp8lHasAlpha(image.payload))
            Triple(alph, image, max(8, frame.durationMs)) to hasAlphaBit
        }
        val anyAlpha = extracted.any { it.second }

        val webpBody = ByteArrayOutputStream()
        webpBody.write("WEBP".toByteArray(Charsets.US_ASCII))

        // VP8X chunk (10 bytes): flags (1) + reserved (3) + canvasW-1 (3) + canvasH-1 (3)
        val vp8x = ByteArray(10)
        var flags = 0x02 // ANIM bit
        if (anyAlpha) flags = flags or 0x10 // ALPHA bit
        vp8x[0] = flags.toByte()
        writeU24LE(vp8x, 4, canvasWidth - 1)
        writeU24LE(vp8x, 7, canvasHeight - 1)
        writeChunk(webpBody, "VP8X", vp8x)

        // ANIM chunk (6 bytes): background BGRA (0 = transparent) + loopCount (U16 LE, 0 = infinite)
        val anim = ByteArray(6)
        writeU16LE(anim, 4, loopCount)
        writeChunk(webpBody, "ANIM", anim)

        // ANMF chunks
        for ((triple, _) in extracted) {
            val (alph, image, durationMs) = triple
            val anmf = ByteArrayOutputStream()
            val header = ByteArray(16)
            // x=0, y=0
            writeU24LE(header, 6, canvasWidth - 1)
            writeU24LE(header, 9, canvasHeight - 1)
            writeU24LE(header, 12, durationMs.coerceIn(8, 0xFFFFFF))
            // bit 1 (0x02) = blending OFF (overwrite), bit 0 (0x01) = dispose to background
            header[15] = 0x03.toByte()
            anmf.write(header)
            if (alph != null) {
                writeChunk(anmf, "ALPH", alph.payload)
            }
            writeChunk(anmf, image.fourCc, image.payload)
            writeChunk(webpBody, "ANMF", anmf.toByteArray())
        }

        val bodyBytes = webpBody.toByteArray()
        val riff = ByteArrayOutputStream(bodyBytes.size + 8)
        riff.write("RIFF".toByteArray(Charsets.US_ASCII))
        val sizeField = ByteArray(4)
        writeU32LE(sizeField, 0, bodyBytes.size)
        riff.write(sizeField)
        riff.write(bodyBytes)
        return riff.toByteArray()
    }

    fun parseMetadata(bytes: ByteArray): WebpMetadata {
        if (bytes.size < 20) {
            return invalid(bytes.size, "File too small to be WebP")
        }
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val webp = String(bytes, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || webp != "WEBP") {
            return invalid(bytes.size, "Invalid RIFF/WEBP header")
        }

        val chunks = try {
            parseTopLevelChunks(bytes)
        } catch (e: IllegalArgumentException) {
            return invalid(bytes.size, e.message ?: "Malformed WebP chunk")
        }

        val vp8x = chunks.firstOrNull { it.fourCc == "VP8X" }
        val anmfChunks = chunks.filter { it.fourCc == "ANMF" }
        val hasAnim = chunks.any { it.fourCc == "ANIM" } && anmfChunks.isNotEmpty()

        if (vp8x != null && vp8x.payload.size >= 10) {
            val flags = vp8x.payload[0].toInt() and 0xFF
            val hasAlpha = (flags and 0x10) != 0
            val width = readU24LE(vp8x.payload, 4) + 1
            val height = readU24LE(vp8x.payload, 7) + 1
            if (hasAnim) {
                val durations = ArrayList<Int>(anmfChunks.size)
                var firstComplete = true
                for ((idx, chunk) in anmfChunks.withIndex()) {
                    if (chunk.payload.size < 16) {
                        return invalid(bytes.size, "Truncated ANMF chunk")
                    }
                    val frameX = readU24LE(chunk.payload, 0) * 2
                    val frameY = readU24LE(chunk.payload, 3) * 2
                    val frameW = readU24LE(chunk.payload, 6) + 1
                    val frameH = readU24LE(chunk.payload, 9) + 1
                    val dur = readU24LE(chunk.payload, 12)
                    durations.add(dur)
                    if (idx == 0) {
                        firstComplete = frameX == 0 && frameY == 0 && frameW == width && frameH == height
                    }
                }
                val totalMs = durations.sumOf { it.toLong() }
                return WebpMetadata(
                    isValidRiffWebp = true,
                    width = width,
                    height = height,
                    isAnimated = true,
                    hasAlpha = hasAlpha,
                    frameCount = durations.size,
                    frameDurationsMs = durations,
                    totalDurationMs = totalMs,
                    byteSize = bytes.size,
                    firstFrameComplete = firstComplete,
                )
            }
            return WebpMetadata(
                isValidRiffWebp = true,
                width = width,
                height = height,
                isAnimated = false,
                hasAlpha = hasAlpha,
                frameCount = 1,
                frameDurationsMs = emptyList(),
                totalDurationMs = 0L,
                byteSize = bytes.size,
                firstFrameComplete = true,
            )
        }

        // Simple lossy VP8
        val vp8 = chunks.firstOrNull { it.fourCc == "VP8 " }
        if (vp8 != null && vp8.payload.size >= 10) {
            val p = vp8.payload
            val isKeyFrame = (p[0].toInt() and 0x01) == 0
            if (isKeyFrame && p[3] == 0x9D.toByte() && p[4] == 0x01.toByte() && p[5] == 0x2A.toByte()) {
                val width = readU16LE(p, 6) and 0x3FFF
                val height = readU16LE(p, 8) and 0x3FFF
                return WebpMetadata(
                    isValidRiffWebp = true,
                    width = width,
                    height = height,
                    isAnimated = false,
                    hasAlpha = false,
                    frameCount = 1,
                    frameDurationsMs = emptyList(),
                    totalDurationMs = 0L,
                    byteSize = bytes.size,
                    firstFrameComplete = true,
                )
            }
        }

        // Simple lossless VP8L
        val vp8l = chunks.firstOrNull { it.fourCc == "VP8L" }
        if (vp8l != null && vp8l.payload.size >= 5 && vp8l.payload[0] == 0x2F.toByte()) {
            val bits = readU32LE(vp8l.payload, 1)
            val width = (bits and 0x3FFF) + 1
            val height = ((bits ushr 14) and 0x3FFF) + 1
            val hasAlpha = ((bits ushr 28) and 0x01) != 0
            return WebpMetadata(
                isValidRiffWebp = true,
                width = width,
                height = height,
                isAnimated = false,
                hasAlpha = hasAlpha,
                frameCount = 1,
                frameDurationsMs = emptyList(),
                totalDurationMs = 0L,
                byteSize = bytes.size,
                firstFrameComplete = true,
            )
        }

        return invalid(bytes.size, "Missing VP8/VP8L/VP8X image chunk")
    }

    internal fun parseTopLevelChunks(bytes: ByteArray): List<WebpChunk> {
        if (bytes.size < 12) throw IllegalArgumentException("Truncated RIFF header")
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val webp = String(bytes, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || webp != "WEBP") throw IllegalArgumentException("Not a RIFF/WEBP stream")
        val result = mutableListOf<WebpChunk>()
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val fourCc = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = readU32LE(bytes, offset + 4)
            offset += 8
            if (size < 0 || offset + size > bytes.size) {
                throw IllegalArgumentException("Chunk '$fourCc' exceeds buffer bounds")
            }
            val payload = bytes.copyOfRange(offset, offset + size)
            result.add(WebpChunk(fourCc, payload))
            offset += size + (size and 1) // Even padding byte
        }
        return result
    }

    private fun vp8lHasAlpha(payload: ByteArray): Boolean {
        if (payload.size < 5 || payload[0] != 0x2F.toByte()) return false
        val bits = readU32LE(payload, 1)
        return ((bits ushr 28) and 0x01) != 0
    }

    private fun writeChunk(out: ByteArrayOutputStream, fourCc: String, payload: ByteArray) {
        require(fourCc.length == 4)
        out.write(fourCc.toByteArray(Charsets.US_ASCII))
        val len = ByteArray(4)
        writeU32LE(len, 0, payload.size)
        out.write(len)
        out.write(payload)
        if ((payload.size and 1) == 1) {
            out.write(0)
        }
    }

    private fun writeU16LE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun writeU24LE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
    }

    private fun writeU32LE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun readU16LE(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or ((buf[offset + 1].toInt() and 0xFF) shl 8)

    private fun readU24LE(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8) or
            ((buf[offset + 2].toInt() and 0xFF) shl 16)

    private fun readU32LE(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8) or
            ((buf[offset + 2].toInt() and 0xFF) shl 16) or
            ((buf[offset + 3].toInt() and 0xFF) shl 24)

    private fun invalid(size: Int, error: String) = WebpMetadata(
        isValidRiffWebp = false,
        width = 0,
        height = 0,
        isAnimated = false,
        hasAlpha = false,
        frameCount = 0,
        frameDurationsMs = emptyList(),
        totalDurationMs = 0L,
        byteSize = size,
        firstFrameComplete = false,
        error = error,
    )
}
