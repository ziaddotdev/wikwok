package com.ziadev.wikwok.media

import com.ziadev.wikwok.validation.WhatsAppSpecs
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin audio DSP pipeline:
 * - Downmixes to mono
 * - Resamples linearly to 48,000 Hz (zero gaps, first_pts = 0)
 * - Trims strictly to <= 10,000 ms
 * - Applies volume gain, fade-in, fade-out
 * - Normalizes perceived loudness to -16 LUFS target with -1.0 dBFS peak limiter
 * - Extracts normalized waveform peaks for timeline rendering
 */
object AudioProcessor {

    data class ProcessConfig(
        val startMs: Long = 0L,
        val endMs: Long = WhatsAppSpecs.MAX_DURATION_MS,
        val volume: Float = 1.0f,
        val fadeInMs: Long = 0L,
        val fadeOutMs: Long = 0L,
        val normalizeLoudness: Boolean = true,
        val targetLufs: Double = WhatsAppSpecs.TARGET_LUFS,
    )

    fun downmixToMono(pcm: ShortArray, channels: Int): ShortArray {
        if (channels <= 1) return pcm
        val frames = pcm.size / channels
        val out = ShortArray(frames)
        for (i in 0 until frames) {
            var sum = 0
            for (c in 0 until channels) {
                sum += pcm[i * channels + c].toInt()
            }
            out[i] = (sum / channels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    /**
     * Resamples mono PCM linearly to [targetSampleRate] Hz with strictly contiguous timing
     * starting at sample index 0 (equivalent to aresample=48000:async=1:first_pts=0).
     */
    fun resampleMono(
        input: ShortArray,
        sourceSampleRate: Int,
        targetSampleRate: Int = WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ,
    ): ShortArray {
        if (input.isEmpty() || sourceSampleRate <= 0 || sourceSampleRate == targetSampleRate) {
            return input.copyOf()
        }
        val ratio = sourceSampleRate.toDouble() / targetSampleRate.toDouble()
        val outLen = max(1, (input.size.toDouble() / ratio).toInt())
        val out = ShortArray(outLen)
        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, input.lastIndex)
            val idx1 = min(idx0 + 1, input.lastIndex)
            val frac = srcPos - idx0
            val sample = input[idx0] * (1.0 - frac) + input[idx1] * frac
            out[i] = sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    fun process(
        monoInput: ShortArray,
        sourceSampleRate: Int,
        config: ProcessConfig,
    ): ShortArray {
        if (monoInput.isEmpty()) return ShortArray(0)

        // 1. Trim strictly within 10s ceiling
        val clampedStartMs = config.startMs.coerceAtLeast(0L)
        val clampedEndMs = config.endMs
            .coerceAtMost(clampedStartMs + WhatsAppSpecs.MAX_DURATION_MS)
            .coerceAtLeast(clampedStartMs)

        val startIdx = ((clampedStartMs * sourceSampleRate) / 1000L).toInt().coerceIn(0, monoInput.size)
        val endIdx = ((clampedEndMs * sourceSampleRate) / 1000L).toInt().coerceIn(startIdx, monoInput.size)
        val maxSamples = ((WhatsAppSpecs.MAX_DURATION_MS * sourceSampleRate) / 1000L).toInt()
        val actualEnd = min(endIdx, startIdx + maxSamples)
        val trimmed = if (actualEnd > startIdx) monoInput.copyOfRange(startIdx, actualEnd) else return ShortArray(0)

        // 2. Resample to 48 kHz (first_pts = 0)
        val resampled = resampleMono(trimmed, sourceSampleRate, WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ)
        val sr = WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ

        // 3. Apply volume & fades in float domain
        val buf = DoubleArray(resampled.size) { resampled[it] / 32768.0 * config.volume.toDouble() }
        val fadeInSamples = ((config.fadeInMs.coerceAtLeast(0L) * sr) / 1000L).toInt().coerceAtMost(buf.size)
        val fadeOutSamples = ((config.fadeOutMs.coerceAtLeast(0L) * sr) / 1000L).toInt().coerceAtMost(buf.size)

        for (i in 0 until fadeInSamples) {
            val t = i.toDouble() / max(1, fadeInSamples)
            buf[i] *= t * t * (3.0 - 2.0 * t) // smoothstep
        }
        for (i in 0 until fadeOutSamples) {
            val idx = buf.size - 1 - i
            val t = i.toDouble() / max(1, fadeOutSamples)
            buf[idx] *= t * t * (3.0 - 2.0 * t)
        }

        // 4. Loudness normalization (RMS-gated K-weight approximation to -16 LUFS) + peak limit
        if (config.normalizeLoudness && buf.isNotEmpty()) {
            var sumSq = 0.0
            for (s in buf) sumSq += s * s
            val rms = sqrt(sumSq / buf.size)
            if (rms > 1e-5) {
                val currentDb = 20.0 * log10(rms)
                val gainDb = (config.targetLufs - currentDb).coerceIn(-18.0, 24.0)
                val gain = 10.0.pow(gainDb / 20.0)
                val ceiling = 10.0.pow(WhatsAppSpecs.PEAK_LIMIT_DBFS / 20.0)
                for (i in buf.indices) {
                    val v = buf[i] * gain
                    // Soft peak limiter
                    buf[i] = when {
                        v > ceiling -> ceiling
                        v < -ceiling -> -ceiling
                        else -> v
                    }
                }
            }
        }

        return ShortArray(buf.size) { i ->
            (buf[i] * 32767.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    fun calculateRmsDbfs(pcm: ShortArray): Double {
        if (pcm.isEmpty()) return -96.0
        var sumSq = 0.0
        for (s in pcm) {
            val v = s / 32768.0
            sumSq += v * v
        }
        val rms = sqrt(sumSq / pcm.size)
        return if (rms > 1e-6) 20.0 * log10(rms) else -96.0
    }

    fun calculateDurationMs(sampleCount: Int, sampleRate: Int = WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ): Long {
        if (sampleCount <= 0 || sampleRate <= 0) return 0L
        return (sampleCount.toLong() * 1000L) / sampleRate
    }

    fun extractWaveform(pcm: ShortArray, barCount: Int = 64): List<Float> {
        if (barCount <= 0) return emptyList()
        if (pcm.isEmpty()) return List(barCount) { 0.08f }
        val step = max(1, pcm.size / barCount)
        val raw = FloatArray(barCount)
        var globalMax = 1f
        for (i in 0 until barCount) {
            val start = i * step
            val end = min(pcm.size, start + step)
            var peak = 0
            for (j in start until end) {
                val a = abs(pcm[j].toInt())
                if (a > peak) peak = a
            }
            raw[i] = peak.toFloat()
            if (raw[i] > globalMax) globalMax = raw[i]
        }
        return raw.map { (it / globalMax).coerceIn(0.06f, 1.0f) }
    }

    /**
     * Synthesizes a clean musical sticker chime at 48 kHz mono (used for starter stickers and audio studio testing).
     */
    fun generateChime(
        notesHz: DoubleArray,
        noteDurationMs: Int = 180,
        totalDurationMs: Int = 1100,
        sampleRate: Int = WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ,
    ): ShortArray {
        val totalSamples = (totalDurationMs * sampleRate) / 1000
        val noteSamples = (noteDurationMs * sampleRate) / 1000
        val pcm = ShortArray(totalSamples)
        for (n in notesHz.indices) {
            val freq = notesHz[n]
            val start = n * (noteSamples * 0.72).toInt()
            for (i in 0 until (noteSamples * 2.2).toInt()) {
                val idx = start + i
                if (idx >= totalSamples) break
                val t = i.toDouble() / sampleRate
                val attack = min(1.0, i.toDouble() / (sampleRate * 0.008))
                val decay = exp(-t * 7.5)
                val tone = sin(2.0 * PI * freq * t) * 0.72 +
                    sin(2.0 * PI * freq * 2.0 * t) * 0.20 +
                    sin(2.0 * PI * freq * 3.0 * t) * 0.08
                val mixed = pcm[idx] + (tone * attack * decay * 15000.0).toInt()
                pcm[idx] = mixed.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
        return pcm
    }

    fun pcmToWavBytes(pcm: ShortArray, sampleRate: Int = WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ): ByteArray {
        val dataSize = pcm.size * 2
        val out = ByteArray(44 + dataSize)
        "RIFF".toByteArray().copyInto(out, 0)
        writeIntLE(out, 4, 36 + dataSize)
        "WAVEfmt ".toByteArray().copyInto(out, 8)
        writeIntLE(out, 16, 16)
        writeShortLE(out, 20, 1) // PCM
        writeShortLE(out, 22, 1) // Mono
        writeIntLE(out, 24, sampleRate)
        writeIntLE(out, 28, sampleRate * 2)
        writeShortLE(out, 32, 2)
        writeShortLE(out, 34, 16)
        "data".toByteArray().copyInto(out, 36)
        writeIntLE(out, 40, dataSize)
        for (i in pcm.indices) {
            writeShortLE(out, 44 + i * 2, pcm[i].toInt())
        }
        return out
    }

    private fun writeIntLE(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
        b[o + 2] = ((v ushr 16) and 0xFF).toByte()
        b[o + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun writeShortLE(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
    }
}
