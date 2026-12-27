package com.ziadev.wikwok

import com.ziadev.wikwok.media.AnimatedWebpMuxer
import com.ziadev.wikwok.media.AudioProcessor
import com.ziadev.wikwok.media.NoEditListMp4Muxer
import com.ziadev.wikwok.media.OggOpusMuxer
import com.ziadev.wikwok.validation.WhatsAppSpecs
import com.ziadev.wikwok.validation.WhatsAppValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.math.abs

class WhatsAppValidatorTest {

    // Minimal valid single-frame lossless VP8L WebP builder for JVM unit tests
    private fun makeMinimalVp8lWebp(width: Int, height: Int, hasAlpha: Boolean = true): ByteArray {
        val wMinus1 = (width - 1) and 0x3FFF
        val hMinus1 = (height - 1) and 0x3FFF
        val alphaBit = if (hasAlpha) (1 shl 28) else 0
        val bits = wMinus1 or (hMinus1 shl 14) or alphaBit
        val payload = byteArrayOf(
            0x2F,
            (bits and 0xFF).toByte(),
            ((bits ushr 8) and 0xFF).toByte(),
            ((bits ushr 16) and 0xFF).toByte(),
            ((bits ushr 24) and 0xFF).toByte(),
            0x00, // dummy bitstream byte (even padded)
        )
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeU32LE(out, 4 + 8 + payload.size)
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        out.write("VP8L".toByteArray(Charsets.US_ASCII))
        writeU32LE(out, payload.size)
        out.write(payload)
        return out.toByteArray()
    }

    private fun writeU32LE(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }

    @Test
    fun `whatsapp version check enforces 2_26_48_10 threshold`() {
        assertFalse(WhatsAppSpecs.supportsSoundStickersAndroid(null))
        assertFalse(WhatsAppSpecs.supportsSoundStickersAndroid("2.26.48.9"))
        assertFalse(WhatsAppSpecs.supportsSoundStickersAndroid("2.25.99.99"))
        assertTrue(WhatsAppSpecs.supportsSoundStickersAndroid("2.26.48.10"))
        assertTrue(WhatsAppSpecs.supportsSoundStickersAndroid("2.26.48.10-beta"))
        assertTrue(WhatsAppSpecs.supportsSoundStickersAndroid("2.26.50.1"))
    }

    @Test
    fun `animated webp muxer produces valid 512x512 container passing all checks`() {
        val frame = makeMinimalVp8lWebp(512, 512, hasAlpha = true)
        val muxed = AnimatedWebpMuxer.mux(
            frames = List(10) { AnimatedWebpMuxer.FrameInput(frame, durationMs = 100) },
            canvasWidth = 512,
            canvasHeight = 512,
        )
        val meta = AnimatedWebpMuxer.parseMetadata(muxed)
        assertTrue(meta.isValidRiffWebp)
        assertTrue(meta.isAnimated)
        assertTrue(meta.hasAlpha)
        assertTrue(meta.firstFrameComplete)
        assertEquals(512, meta.width)
        assertEquals(512, meta.height)
        assertEquals(10, meta.frameCount)
        assertEquals(1000L, meta.totalDurationMs)

        val report = WhatsAppValidator.validateStickerImage("sticker_1.webp", muxed, expectAnimated = true)
        assertTrue("Expected valid animated webp, got: ${report.errors}", report.isValid)
    }

    @Test
    fun `validator rejects wrong dimensions and duration exceeding 10s`() {
        val wrongSize = makeMinimalVp8lWebp(256, 256)
        val sizeReport = WhatsAppValidator.validateStickerImage("bad.webp", wrongSize, expectAnimated = false)
        assertTrue(sizeReport.errors.any { it.code == WhatsAppValidator.IssueCode.WRONG_DIMENSIONS })

        val frame = makeMinimalVp8lWebp(512, 512)
        val tooLong = AnimatedWebpMuxer.mux(
            frames = List(12) { AnimatedWebpMuxer.FrameInput(frame, durationMs = 1000) },
        )
        val durReport = WhatsAppValidator.validateStickerImage("long.webp", tooLong, expectAnimated = true)
        assertTrue(durReport.errors.any { it.code == WhatsAppValidator.IssueCode.DURATION_EXCEEDED })
    }

    @Test
    fun `validator rejects path traversal filename`() {
        val frame = makeMinimalVp8lWebp(512, 512)
        val report = WhatsAppValidator.validateStickerImage("../evil.webp", frame, expectAnimated = false)
        assertTrue(report.errors.any { it.code == WhatsAppValidator.IssueCode.INVALID_FILENAME })
    }

    @Test
    fun `ogg opus muxer creates valid gap-free mono 48kHz stream`() {
        val packets = List(50) { OggOpusMuxer.OpusPacket(ByteArray(32) { 0x42 }, sampleCount = 960) }
        val opusBytes = OggOpusMuxer.mux(packets = packets, channels = 1, preSkip = 0)
        val meta = OggOpusMuxer.parseMetadata(opusBytes)
        assertTrue(meta.isValid)
        assertTrue(meta.hasValidCrcs)
        assertFalse(meta.hasTimestampGap)
        assertEquals(1, meta.channels)
        assertEquals(48_000, meta.sampleRate)
        assertEquals(1000L, meta.durationMs)

        val report = WhatsAppValidator.validateSound("voice.opus", opusBytes)
        assertTrue("Expected valid opus, got: ${report.errors}", report.isValid)
    }

    @Test
    fun `validator rejects opus with corrupted crc or extension mismatch`() {
        val packets = List(10) { OggOpusMuxer.OpusPacket(ByteArray(24) { 0x11 }, sampleCount = 960) }
        val opusBytes = OggOpusMuxer.mux(packets = packets, channels = 1, preSkip = 0)

        // Wrong extension
        val extReport = WhatsAppValidator.validateSound("voice.m4a", opusBytes)
        assertTrue(extReport.errors.any { it.code == WhatsAppValidator.IssueCode.AUDIO_EXTENSION_MISMATCH })

        // Corrupt a payload byte to invalidate CRC
        val corrupted = opusBytes.copyOf()
        corrupted[corrupted.lastIndex] = (corrupted.last().toInt() xor 0xFF).toByte()
        val crcReport = WhatsAppValidator.validateSound("voice.opus", corrupted)
        assertTrue(crcReport.errors.any { it.code == WhatsAppValidator.IssueCode.AUDIO_OPUS_BAD_CRC })
    }

    @Test
    fun `validator rejects stereo opus`() {
        val packets = List(10) { OggOpusMuxer.OpusPacket(ByteArray(24) { 0x22 }, sampleCount = 960) }
        val stereo = OggOpusMuxer.mux(packets = packets, channels = 2, preSkip = 0)
        val report = WhatsAppValidator.validateSound("stereo.opus", stereo)
        assertTrue(report.errors.any { it.code == WhatsAppValidator.IssueCode.AUDIO_NOT_MONO })
    }

    @Test
    fun `m4a muxer produces edit-list-free valid mono container`() {
        val frames = List(47) { NoEditListMp4Muxer.AacFrame(ByteArray(40) { 0x55 }, durationSamples = 1024) }
        val asc = byteArrayOf(0x11.toByte(), 0x88.toByte())
        val m4a = NoEditListMp4Muxer.mux(frames = frames, audioSpecificConfig = asc, sampleRate = 48_000, channels = 1)
        val meta = NoEditListMp4Muxer.scanMetadata(m4a)
        assertTrue(meta.isValid)
        assertFalse(meta.hasEditList)
        assertEquals(1, meta.channels)
        assertEquals(48_000, meta.sampleRate)

        val report = WhatsAppValidator.validateSound("clip.m4a", m4a)
        assertTrue("Expected valid m4a, got: ${report.errors}", report.isValid)
    }

    @Test
    fun `validator rejects m4a containing edts edit list box`() {
        // Construct a minimal moov containing an edts box
        val out = ByteArrayOutputStream()
        // ftyp (16 bytes)
        out.write(byteArrayOf(0, 0, 0, 16)); out.write("ftyp".toByteArray()); out.write("M4A isom".toByteArray())
        // moov containing edts (24 bytes total)
        out.write(byteArrayOf(0, 0, 0, 24)); out.write("moov".toByteArray())
        out.write(byteArrayOf(0, 0, 0, 16)); out.write("edts".toByteArray())
        out.write(ByteArray(8))
        val badM4a = out.toByteArray()
        val report = WhatsAppValidator.validateSound("edited.m4a", badM4a)
        assertTrue(report.errors.any { it.code == WhatsAppValidator.IssueCode.AUDIO_M4A_HAS_EDIT_LIST })
    }

    @Test
    fun `pack validation enforces 3 to 30 rule, homogeneity, and allows mixed sound and silent`() {
        val frame = makeMinimalVp8lWebp(512, 512)
        val anim = AnimatedWebpMuxer.mux(List(4) { AnimatedWebpMuxer.FrameInput(frame, 150) })
        val opus = OggOpusMuxer.mux(List(10) { OggOpusMuxer.OpusPacket(ByteArray(20) { 1 }, 960) }, channels = 1, preSkip = 0)
        val tray = ByteArray(1024) { 1 }

        // Too few (2)
        val smallReport = WhatsAppValidator.validatePack(
            WhatsAppValidator.PackValidationInput(
                packId = "p1", name = "Test", isAnimated = true,
                trayIconBytes = tray, trayIconWidth = 96, trayIconHeight = 96,
                stickers = listOf(
                    WhatsAppValidator.StickerValidationInput("a.webp", anim, true, "a.opus", opus),
                    WhatsAppValidator.StickerValidationInput("b.webp", anim, true, null, null),
                ),
            )
        )
        assertTrue(smallReport.errors.any { it.code == WhatsAppValidator.IssueCode.PACK_TOO_FEW_STICKERS })

        // Valid pack of 3 with mixed sound & silent
        val validReport = WhatsAppValidator.validatePack(
            WhatsAppValidator.PackValidationInput(
                packId = "p1", name = "Test", isAnimated = true,
                trayIconBytes = tray, trayIconWidth = 96, trayIconHeight = 96,
                stickers = listOf(
                    WhatsAppValidator.StickerValidationInput("a.webp", anim, true, "a.opus", opus),
                    WhatsAppValidator.StickerValidationInput("b.webp", anim, true, null, null),
                    WhatsAppValidator.StickerValidationInput("c.webp", anim, true, "c.opus", opus),
                ),
            )
        )
        assertTrue("Expected valid pack, got: ${validReport.errors}", validReport.isValid)

        // Mixed static + animated rejected
        val mixedReport = WhatsAppValidator.validatePack(
            WhatsAppValidator.PackValidationInput(
                packId = "p1", name = "Test", isAnimated = true,
                trayIconBytes = tray, trayIconWidth = 96, trayIconHeight = 96,
                stickers = listOf(
                    WhatsAppValidator.StickerValidationInput("a.webp", anim, true),
                    WhatsAppValidator.StickerValidationInput("b.webp", frame, false),
                    WhatsAppValidator.StickerValidationInput("c.webp", anim, true),
                ),
            )
        )
        assertTrue(mixedReport.errors.any { it.code == WhatsAppValidator.IssueCode.PACK_MIXED_ANIMATION_TYPES })
    }

    @Test
    fun `audio processor enforces 10s ceiling, normalizes quiet signal, and fades edges`() {
        val sr = 48_000
        // 15 seconds quiet sine-ish wave
        val quiet = ShortArray(sr * 15) { i -> ((i % 100) - 50).toShort() }
        val processed = AudioProcessor.process(
            monoInput = quiet,
            sourceSampleRate = sr,
            config = AudioProcessor.ProcessConfig(
                startMs = 0L,
                endMs = 15_000L, // should be clamped to 10_000ms
                fadeInMs = 200L,
                fadeOutMs = 200L,
                normalizeLoudness = true,
            ),
        )
        val durMs = AudioProcessor.calculateDurationMs(processed.size, sr)
        assertEquals(10_000L, durMs)
        assertTrue("First sample should be faded to zero", abs(processed.first().toInt()) < 5)
        assertTrue("Last sample should be faded to zero", abs(processed.last().toInt()) < 5)
        val beforeDb = AudioProcessor.calculateRmsDbfs(quiet)
        val afterDb = AudioProcessor.calculateRmsDbfs(processed)
        assertTrue("Expected loudness boost: before=$beforeDb, after=$afterDb", afterDb > beforeDb + 5.0)
    }
}
