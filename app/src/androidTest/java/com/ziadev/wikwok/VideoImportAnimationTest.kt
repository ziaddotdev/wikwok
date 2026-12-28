package com.ziadev.wikwok

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ziadev.wikwok.media.StickerEditSpec
import com.ziadev.wikwok.media.StickerEncoder
import com.ziadev.wikwok.media.StickerMediaSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer

/**
 * A video import has to come out as a real animation.
 *
 * This exists because it did not. The encoder sampled video with
 * `MediaMetadataRetriever.OPTION_CLOSEST_SYNC`, which returns the nearest keyframe rather than the
 * frame at the requested time, so a ten second clip yielded the same few keyframes over and over.
 * The file was a valid multi-frame WebP, every byte-level check passed, and the editor's own scrub
 * preview (which used OPTION_CLOSEST) disagreed with the export - which is why looking at the code
 * did not catch it.
 *
 * Counting frames would not have caught it either: the broken output had plenty of frames. So this
 * test also asserts that the frames are not all identical.
 */
@RunWith(AndroidJUnit4::class)
class VideoImportAnimationTest {

    @Test
    fun aVideoImportProducesSeveralDistinctFrames() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val clip = makeMovingClip(context, durationMs = 3_000, width = 480, height = 480, fps = 30)

        val spec = StickerEditSpec(
            source = StickerMediaSource.Video(Uri.fromFile(clip), 3_000L),
            startMs = 0L,
            endMs = 3_000L,
            isAnimated = true,
            targetFps = 10,
            audioMuted = true,
        )

        val result = runBlocking { StickerEncoder.encode(context, spec, baseId = "test") {} }

        assertTrue("the encoder returned no bytes", result.imageBytes.isNotEmpty())
        assertTrue("the encoder marked a video import as static", result.isAnimated)

        val frames = anmfPayloads(result.imageBytes)
        assertTrue(
            "expected several ANMF frames in the animated WebP, found ${frames.size}",
            frames.size > 1,
        )

        val distinct = frames.map { it.contentHashCode() }.distinct()
        assertTrue(
            "all ${frames.size} frames are byte-identical, so the sticker would look like a " +
                "still picture: the frame sampler is not reaching different frames of the clip",
            distinct.size > 1,
        )

        // Three seconds at 10 fps is 30 frames; anything far below that means frames were dropped.
        assertTrue(
            "expected at least 10 frames for a 3 second clip at 10 fps, found ${frames.size}",
            frames.size >= 10,
        )
    }

    /** Pulls the payload of every ANMF chunk out of a RIFF/WebP container. */
    private fun anmfPayloads(webp: ByteArray): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        var i = 12 // "RIFF" + size + "WEBP"
        while (i + 8 <= webp.size) {
            val id = String(webp, i, 4, Charsets.US_ASCII)
            val size = (webp[i + 4].toInt() and 0xFF) or
                ((webp[i + 5].toInt() and 0xFF) shl 8) or
                ((webp[i + 6].toInt() and 0xFF) shl 16) or
                ((webp[i + 7].toInt() and 0xFF) shl 24)
            if (size < 0 || i + 8 + size > webp.size) break
            if (id == "ANMF") out.add(webp.copyOfRange(i + 8, i + 8 + size))
            i += 8 + size + (size and 1)
        }
        return out
    }

    /**
     * Writes a small H.264 clip whose picture actually moves: a bright bar sweeps left to right.
     * Without movement a still frame and a broken animation would look the same to this test.
     */
    private fun makeMovingClip(context: Context, durationMs: Int, width: Int, height: Int, fps: Int): File {
        val out = File(context.cacheDir, "wikwok_test_clip.mp4")
        if (out.exists()) out.delete()

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar)
            setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 5)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val bufferInfo = MediaCodec.BufferInfo()
        val frameCount = durationMs * fps / 1000
        var trackIndex = -1
        var muxerStarted = false

        for (frame in 0 until frameCount) {
            val inIndex = codec.dequeueInputBuffer(10_000)
            if (inIndex >= 0) {
                val input = codec.getInputBuffer(inIndex)!!
                input.clear()
                fillMovingFrame(input, width, height, frame, frameCount)
                val ptsUs = frame * 1_000_000L / fps
                codec.queueInputBuffer(inIndex, 0, input.capacity(), ptsUs, 0)
            }
            drain(codec, muxer, bufferInfo, { trackIndex }, { started, index -> muxerStarted = started; trackIndex = index })
        }

        val eosIndex = codec.dequeueInputBuffer(10_000)
        if (eosIndex >= 0) {
            codec.queueInputBuffer(eosIndex, 0, 0, frameCount * 1_000_000L / fps, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }
        var draining = true
        while (draining) {
            val index = codec.dequeueOutputBuffer(bufferInfo, 10_000)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                }
                index >= 0 -> {
                    val encoded = codec.getOutputBuffer(index)!!
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        bufferInfo.size = 0
                    }
                    if (bufferInfo.size > 0 && muxerStarted) {
                        encoded.position(bufferInfo.offset)
                        encoded.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex, encoded, bufferInfo)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) draining = false
                }
                else -> Unit
            }
        }

        codec.stop()
        codec.release()
        if (muxerStarted) muxer.stop()
        muxer.release()
        return out
    }

    private fun drain(
        codec: MediaCodec,
        muxer: MediaMuxer,
        info: MediaCodec.BufferInfo,
        trackIndex: () -> Int,
        onFormat: (Boolean, Int) -> Unit,
    ) {
        while (true) {
            val index = codec.dequeueOutputBuffer(info, 0)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val t = muxer.addTrack(codec.outputFormat)
                muxer.start()
                onFormat(true, t)
            } else if (index >= 0) {
                val buffer = codec.getOutputBuffer(index)!!
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                if (info.size > 0) {
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    muxer.writeSampleData(trackIndex(), buffer, info)
                }
                codec.releaseOutputBuffer(index, false)
            } else {
                return
            }
        }
    }

    /** YUV420 semi-planar frame: a bright vertical bar sweeping across a dark background. */
    private fun fillMovingFrame(buffer: ByteBuffer, width: Int, height: Int, frame: Int, total: Int) {
        val barX = (frame.toFloat() / total * width).toInt().coerceIn(0, width - 1)
        val ySize = width * height
        val bytes = ByteArray(buffer.capacity())
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val lit = x in barX until (barX + width / 6).coerceAtMost(width)
                bytes[row + x] = if (lit) 235.toByte() else 16.toByte()
            }
        }
        for (i in ySize until bytes.size) bytes[i] = 128.toByte()
        buffer.put(bytes)
        buffer.position(0)
    }
}
