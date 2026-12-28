package com.ziadev.wikwok

import android.content.Context
import android.util.Log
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
 * The number the encode-time work is judged by.
 *
 * Same clip, same settings, same device class every time: ten seconds of 720x720 at 30 fps in,
 * a 15 fps animated sticker out. It runs once to warm the codecs and then measures a second run,
 * and prints one line the CI job turns into an annotation:
 *
 *     WIKWOK_BENCH encode_ms=<wall clock> frames=<ANMF count> bytes=<file size>
 *
 * Run it against the commit before a change and the commit after it, and the difference in
 * encode_ms is the change. Frame count and byte size are printed beside it so a faster encode
 * that quietly dropped frames or bytes cannot pass as an improvement.
 */
@RunWith(AndroidJUnit4::class)
class EncoderBenchmarkTest {

    @Test
    fun tenSecondClipEncodeIsMeasured() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val clip = makeMovingClip(context, durationMs = 10_000, width = 720, height = 720, fps = 30)

        val spec = StickerEditSpec(
            source = StickerMediaSource.Video(Uri.fromFile(clip), 10_000L),
            startMs = 0L,
            endMs = 10_000L,
            isAnimated = true,
            targetFps = 15,
            audioMuted = true,
        )

        // Warm-up: first MediaCodec configure costs are not what we are measuring.
        runBlocking { StickerEncoder.encode(context, spec, baseId = "bench-warm") {} }

        val startedAt = System.nanoTime()
        val result = runBlocking { StickerEncoder.encode(context, spec, baseId = "bench") {} }
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        val payloads = anmfPayloads(result.imageBytes)
        val frames = payloads.size
        // Distinct frames matter as much as the count: the broken sampler produced plenty of
        // frames, all of them the same picture, and it looked fast while doing it.
        val distinct = payloads.map { it.contentHashCode() }.distinct().size
        val line = "WIKWOK_BENCH encode_ms=$elapsedMs frames=$frames distinct=$distinct " +
            "bytes=${result.imageBytes.size} clip_ms=10000 fps=15 size=720x720"
        println(line)
        // Also through logcat: instrumentation stdout does not always reach the Gradle console,
        // and a measurement nobody can read is not a measurement.
        Log.i("WIKWOK_BENCH", line)

        assertTrue("the encoder returned no bytes", result.imageBytes.isNotEmpty())
        assertTrue("expected more than one frame, found $frames", frames > 1)
    }

    private fun anmfPayloads(webp: ByteArray): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        var i = 12
        while (i + 8 <= webp.size) {
            val fourCC = String(webp, i, 4, Charsets.US_ASCII)
            val size = (webp[i + 4].toInt() and 0xFF) or
                ((webp[i + 5].toInt() and 0xFF) shl 8) or
                ((webp[i + 6].toInt() and 0xFF) shl 16) or
                ((webp[i + 7].toInt() and 0xFF) shl 24)
            val bodyStart = i + 8
            if (fourCC == "ANMF") {
                val end = (bodyStart + size).coerceAtMost(webp.size)
                out.add(webp.copyOfRange(bodyStart, end))
            }
            i = bodyStart + size + (size and 1)
        }
        return out
    }

    private fun makeMovingClip(context: Context, durationMs: Int, width: Int, height: Int, fps: Int): File {
        val out = File(context.cacheDir, "wikwok_bench_clip.mp4")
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
