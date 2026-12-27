package com.ziadev.wikwok.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import com.ziadev.wikwok.validation.WhatsAppSpecs
import kotlinx.coroutines.ensureActive
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.min

enum class AudioCodecType(val extension: String) {
    OPUS("opus"),
    M4A("m4a"),
}

data class EncodedAudioResult(
    val bytes: ByteArray,
    val codec: AudioCodecType,
    val fileName: String,
    val durationMs: Long,
    val sampleCount: Int,
)

data class DecodedAudioTrack(
    val monoPcm: ShortArray,
    val sampleRate: Int,
    val durationMs: Long,
)

/**
 * On-device audio decoding & encoding via Android MediaExtractor + MediaCodec.
 * Prefers native Ogg Opus (.opus, 48kHz mono, contiguous timestamps) on API 29+,
 * and falls back cleanly to edit-list-free AAC-LC (.m4a) via NoEditListMp4Muxer.
 */
object StickerAudioCodec {

    fun isOpusEncoderAvailable(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return try {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            list.codecInfos.any { info ->
                info.isEncoder && info.supportedTypes.any { it.equals("audio/opus", ignoreCase = true) }
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun preferredCodec(): AudioCodecType =
        if (isOpusEncoderAvailable()) AudioCodecType.OPUS else AudioCodecType.M4A

    /**
     * Decodes the first audio track of [uri] (video or standalone audio file) into mono PCM.
     */
    suspend fun decodeUriToMonoPcm(context: Context, uri: Uri): DecodedAudioTrack? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = f
                    break
                }
            }
            if (audioTrackIndex < 0 || format == null) return null

            extractor.selectTrack(audioTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44_100
            val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            val pcmChunks = ArrayList<Short>()
            var inputDone = false
            var outputDone = false
            var actualSampleRate = sampleRate
            var actualChannels = channels

            // Cap decoding at 60s to keep memory fast & bounded on mobile
            val maxDecodeSamples = 60L * actualSampleRate * actualChannels

            try {
                while (!outputDone) {
                    coroutineContext.ensureActive()
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx) ?: continue
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val of = codec.outputFormat
                            if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                actualSampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                actualChannels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val count = shortBuf.remaining()
                                if (pcmChunks.size + count <= maxDecodeSamples) {
                                    val arr = ShortArray(count)
                                    shortBuf.get(arr)
                                    for (s in arr) pcmChunks.add(s)
                                } else {
                                    outputDone = true
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }

            if (pcmChunks.isEmpty()) return null
            val raw = ShortArray(pcmChunks.size) { pcmChunks[it] }
            val mono = AudioProcessor.downmixToMono(raw, actualChannels)
            val durMs = AudioProcessor.calculateDurationMs(mono.size, actualSampleRate)
            DecodedAudioTrack(monoPcm = mono, sampleRate = actualSampleRate, durationMs = durMs)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    /**
     * Encodes processed 48kHz mono PCM to Ogg Opus (preferred) or edit-list-free M4A,
     * keeping strictly inside WhatsApp's 256 KB max (and aiming <= 100 KB recommended).
     */
    suspend fun encodeMono48k(
        pcm48k: ShortArray,
        baseFileName: String,
        preferOpus: Boolean = true,
    ): EncodedAudioResult {
        val maxSamples = (WhatsAppSpecs.MAX_DURATION_MS * WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ / 1000L).toInt()
        val capped = if (pcm48k.size > maxSamples) pcm48k.copyOf(maxSamples) else pcm48k
        val durationMs = AudioProcessor.calculateDurationMs(capped.size, WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ)

        if (preferOpus && isOpusEncoderAvailable()) {
            val opusAttempt = encodeOpus(capped, bitrate = 28_000)
                ?: encodeOpus(capped, bitrate = 20_000)
            if (opusAttempt != null && opusAttempt.size <= WhatsAppSpecs.MAX_SOUND_BYTES) {
                return EncodedAudioResult(
                    bytes = opusAttempt,
                    codec = AudioCodecType.OPUS,
                    fileName = "${baseFileName}.opus",
                    durationMs = durationMs,
                    sampleCount = capped.size,
                )
            }
        }

        // Guaranteed edit-list-free AAC-LC .m4a path
        val m4aBytes = encodeAacNoEditList(capped, bitrate = 48_000)
        val finalM4a = if (m4aBytes.size > WhatsAppSpecs.RECOMMENDED_SOUND_BYTES) {
            encodeAacNoEditList(capped, bitrate = 32_000)
        } else {
            m4aBytes
        }
        return EncodedAudioResult(
            bytes = finalM4a,
            codec = AudioCodecType.M4A,
            fileName = "${baseFileName}.m4a",
            durationMs = durationMs,
            sampleCount = capped.size,
        )
    }

    private suspend fun encodeOpus(pcm48k: ShortArray, bitrate: Int): ByteArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val format = MediaFormat.createAudioFormat("audio/opus", 48_000, 1).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_PCM_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
            }
            val codec = MediaCodec.createEncoderByType("audio/opus")
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val packets = ArrayList<OggOpusMuxer.OpusPacket>()
            val info = MediaCodec.BufferInfo()
            var offset = 0
            var inputDone = false
            var outputDone = false
            val frameSamples = 960 // 20 ms
            val frameBytes = frameSamples * 2

            try {
                while (!outputDone) {
                    coroutineContext.ensureActive()
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx) ?: continue
                            inBuf.clear()
                            if (offset >= pcm48k.size) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val count = min(frameSamples, pcm48k.size - offset)
                                val bb = ByteBuffer.allocate(frameBytes).order(ByteOrder.LITTLE_ENDIAN)
                                for (i in 0 until count) bb.putShort(pcm48k[offset + i])
                                for (i in count until frameSamples) bb.putShort(0) // clean pad on final frame
                                bb.flip()
                                inBuf.put(bb)
                                val ptsUs = (offset.toLong() * 1_000_000L) / 48_000L
                                codec.queueInputBuffer(inIdx, 0, frameBytes, ptsUs, 0)
                                offset += count
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                    if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (outBuf != null && info.size > 0 && !isConfig) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val data = ByteArray(info.size)
                            outBuf.get(data)
                            packets.add(OggOpusMuxer.OpusPacket(data = data, sampleCount = frameSamples))
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                        outputDone = packets.isNotEmpty()
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }

            if (packets.isEmpty()) null else OggOpusMuxer.mux(packets = packets, channels = 1, preSkip = 0)
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun encodeAacNoEditList(pcm48k: ShortArray, bitrate: Int): ByteArray {
        val sampleRate = 48_000
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        val frames = ArrayList<NoEditListMp4Muxer.AacFrame>()
        // Default AudioSpecificConfig for AAC-LC, 48kHz (idx 3), mono (1): 0x11 0x88
        var asc = byteArrayOf(0x11.toByte(), 0x88.toByte())
        val info = MediaCodec.BufferInfo()
        val chunkSamples = 1024
        var offset = 0
        var inputDone = false
        var outputDone = false

        try {
            while (!outputDone) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx) ?: continue
                        inBuf.clear()
                        if (offset >= pcm48k.size) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val count = min(chunkSamples, pcm48k.size - offset)
                            val bb = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
                            for (i in 0 until count) bb.putShort(pcm48k[offset + i])
                            bb.flip()
                            inBuf.put(bb)
                            val ptsUs = (offset.toLong() * 1_000_000L) / sampleRate
                            codec.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                            offset += count
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val data = ByteArray(info.size)
                        outBuf.get(data)
                        if (isConfig) {
                            asc = data
                        } else {
                            frames.add(NoEditListMp4Muxer.AacFrame(data = data, durationSamples = 1024))
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                    outputDone = frames.isNotEmpty()
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }

        return NoEditListMp4Muxer.mux(
            frames = if (frames.isNotEmpty()) frames else listOf(NoEditListMp4Muxer.AacFrame(byteArrayOf(0x21, 0x10))),
            audioSpecificConfig = asc,
            sampleRate = sampleRate,
            channels = 1,
        )
    }
}
