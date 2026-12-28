package com.ziadev.wikwok.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.net.Uri
import com.ziadev.wikwok.validation.WhatsAppSpecs
import com.ziadev.wikwok.validation.WhatsAppValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.min

sealed interface StickerMediaSource {
    data class Video(val uri: Uri, val sourceDurationMs: Long) : StickerMediaSource
    data class StaticImage(val uri: Uri) : StickerMediaSource
    data class AnimatedGif(val uri: Uri) : StickerMediaSource
    data class DrawableAsset(val resId: Int) : StickerMediaSource
}

data class StickerEditSpec(
    val source: StickerMediaSource,
    val startMs: Long = 0L,
    val endMs: Long = 3_000L,
    val isAnimated: Boolean = true,
    val targetFps: Int = 10,
    val targetQuality: Int = 72,
    val transform: FrameTransform = FrameTransform(),
    val emoji: String = "🎵",
    val audioMuted: Boolean = false,
    val audioPcm48k: ShortArray? = null,
    val audioStartMs: Long = 0L,
    val audioEndMs: Long = WhatsAppSpecs.MAX_DURATION_MS,
    val audioVolume: Float = 1.0f,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 120L,
    val normalizeLoudness: Boolean = true,
)

data class EncodedStickerResult(
    val imageBytes: ByteArray,
    val imageFileName: String,
    val isAnimated: Boolean,
    val audioResult: EncodedAudioResult?,
    val actualFps: Int,
    val actualQuality: Int,
    val durationMs: Long,
    val tradeOffApplied: Boolean,
    val previewFrames: List<Bitmap>,
    val previewFrameDurationsMs: List<Int>,
    val validationReport: WhatsAppValidator.ValidationReport,
)

object StickerEncoder {

    /**
     * The most pixels a decoded video frame is ever allowed to have on its longest side.
     *
     * A sticker is 512x512. Decoding a 1080p or 4K source at its native size to throw almost all
     * of it away costs seconds on a mid-range phone and allocates 8 MB to 33 MB per frame. Ask the
     * retriever to scale while it decodes instead (API 27+), which is the same picture for a
     * fraction of the work.
     */
    private const val ENCODE_FRAME_MAX_PX = 1024
    private const val THUMB_FRAME_MAX_PX = 192

    /** Video width and height, or null when the retriever cannot tell. */
    private fun MediaMetadataRetriever.videoSizePx(): Pair<Int, Int>? {
        val w = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
        val h = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
        if (w == null || h == null || w <= 0 || h <= 0) return null
        return w to h
    }

    /** Source size scaled down so its longest side is at most [maxPx]. Never scales up. */
    private fun targetSize(srcW: Int, srcH: Int, maxPx: Int): Pair<Int, Int> {
        val longest = max(srcW, srcH)
        if (longest <= maxPx) return srcW to srcH
        val scale = maxPx.toFloat() / longest
        return max(1, (srcW * scale).roundToInt()) to max(1, (srcH * scale).roundToInt())
    }

    /**
     * One video frame at [timeUs], already scaled to fit [maxPx] while decoding where the platform
     * allows it, so the full-size bitmap never exists.
     */
    private fun MediaMetadataRetriever.frameAt(
        timeUs: Long,
        maxPx: Int,
        syncOnly: Boolean = false,
    ): Bitmap? {
        val size = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) videoSizePx() else null
        if (size != null) {
            val (w, h) = targetSize(size.first, size.second, maxPx)
            val scaled = runCatching {
                if (syncOnly) {
                    getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, h)
                } else {
                    getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, w, h)
                }
            }.getOrNull()
            if (scaled != null) return scaled
        }
        return getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
            ?: getFrameAtTime(timeUs)
    }

    /** How long the clip is, without decoding any frame. */
    suspend fun videoDurationMs(context: Context, uri: Uri): Long = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Extracts timeline filmstrip thumbnails for video editor scrubbing.
     */
    suspend fun extractFilmstrip(
        context: Context,
        uri: Uri,
        frameCount: Int = 10,
        thumbHeight: Int = 96,
    ): Pair<Long, List<Bitmap>> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            if (durationMs <= 0L) return@withContext 0L to emptyList()
            val thumbs = ArrayList<Bitmap>(frameCount)
            for (i in 0 until frameCount) {
                coroutineContext.ensureActive()
                val timeUs = ((i.toLong() * durationMs) / max(1, frameCount - 1).coerceAtLeast(1)) * 1000L
                val raw = retriever.frameAt(timeUs, THUMB_FRAME_MAX_PX)
                if (raw != null) {
                    val scale = thumbHeight.toFloat() / raw.height.coerceAtLeast(1)
                    val w = (raw.width * scale).toInt().coerceAtLeast(24)
                    thumbs.add(Bitmap.createScaledBitmap(raw, w, thumbHeight, true))
                    if (raw !== thumbs.last()) raw.recycle()
                }
            }
            durationMs to thumbs
        } catch (_: Throwable) {
            0L to emptyList()
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Decodes a single video frame at [timeMs] for responsive scrubbing preview.
     */
    suspend fun decodeVideoFrameAt(context: Context, uri: Uri, timeMs: Long): Bitmap? =
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.frameAt(timeMs * 1000L, ENCODE_FRAME_MAX_PX, syncOnly = true)
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

    suspend fun decodeImageBitmap(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            val maxDim = 1024
            var sample = 1
            while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) sample *= 2
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Full on-device encode pipeline with iterative quality & FPS budget optimization so animated WebP
     * never silently exceeds WhatsApp's 500 KB ceiling (or 100 KB static).
     */
    suspend fun encode(
        context: Context,
        spec: StickerEditSpec,
        baseId: String,
        onProgress: (Float) -> Unit = {},
    ): EncodedStickerResult = withContext(Dispatchers.Default) {
        val durationMs = (spec.endMs - spec.startMs).coerceIn(200L, WhatsAppSpecs.MAX_DURATION_MS)
        onProgress(0.08f)

        // 1. Gather raw frames for best attempt
        val maxBytes = if (spec.isAnimated) WhatsAppSpecs.MAX_ANIMATED_WEBP_BYTES else WhatsAppSpecs.MAX_STATIC_WEBP_BYTES
        val candidatePlans = if (spec.isAnimated) {
            buildAnimatedPlans(spec.targetFps, spec.targetQuality, durationMs)
        } else {
            listOf(spec.targetQuality, 62, 50, 38, 26, 16).distinct().map { 1 to it }
        }

        var chosenBytes = ByteArray(0)
        var chosenFps = spec.targetFps
        var chosenQuality = spec.targetQuality
        var tradeOffApplied = false
        var previewFrames: List<Bitmap> = emptyList()
        var previewDurations: List<Int> = emptyList()

        // Decode and render the source once, at the highest frame rate any plan asks for, and
        // subsample that set for the slower plans. Re-rendering per plan meant up to seven full
        // passes over the clip (7 x 48 frame decodes plus the same number of WebP encodes),
        // which is what pinned the progress bar at 12% on a ten second video.
        val masterFps = if (spec.isAnimated) candidatePlans.maxOf { it.first } else spec.targetFps
        val (masterFrames, _) = renderSourceFrames(context, spec, durationMs, masterFps)
        if (masterFrames.isEmpty()) {
            return@withContext EncodedStickerResult(
                imageBytes = ByteArray(0),
                imageFileName = "",
                isAnimated = spec.isAnimated,
                audioResult = null,
                actualFps = masterFps,
                actualQuality = spec.targetQuality,
                durationMs = durationMs,
                tradeOffApplied = false,
                previewFrames = emptyList(),
                previewFrameDurationsMs = emptyList(),
                validationReport = WhatsAppValidator.ValidationReport(
                    listOf(
                        WhatsAppValidator.ValidationIssue(
                            code = WhatsAppValidator.IssueCode.INVALID_IMAGE_FORMAT,
                            severity = WhatsAppValidator.Severity.ERROR,
                            message = "No frames could be decoded from this source.",
                        ),
                    ),
                ),
            )
        }
        onProgress(0.16f)

        for ((planIndex, plan) in candidatePlans.withIndex()) {
            coroutineContext.ensureActive()
            val (fps, quality) = plan
            onProgress(0.16f + 0.54f * (planIndex.toFloat() / candidatePlans.size.coerceAtLeast(1)))

            val bitmaps: List<Bitmap>
            val durations: List<Int>
            if (spec.isAnimated) {
                val step = max(1, (masterFps.toFloat() / fps).roundToInt())
                bitmaps = if (step <= 1) masterFrames else masterFrames.filterIndexed { i, _ -> i % step == 0 }
                if (bitmaps.size < 2) continue
                val frameDur = (durationMs / bitmaps.size).toInt()
                    .coerceAtLeast(WhatsAppSpecs.MIN_FRAME_DURATION_MS)
                durations = List(bitmaps.size) { frameDur }
            } else {
                bitmaps = listOf(masterFrames.first())
                durations = listOf(100)
            }

            val encodedBytes = if (spec.isAnimated) {
                val webpFrames = bitmaps.mapIndexed { i, bmp ->
                    AnimatedWebpMuxer.FrameInput(
                        singleFrameWebp = StickerFrameProcessor.encodeSingleWebp(bmp, quality),
                        durationMs = durations[i].coerceAtLeast(WhatsAppSpecs.MIN_FRAME_DURATION_MS),
                    )
                }
                AnimatedWebpMuxer.mux(
                    frames = webpFrames,
                    canvasWidth = WhatsAppSpecs.STICKER_WIDTH_PX,
                    canvasHeight = WhatsAppSpecs.STICKER_HEIGHT_PX,
                    loopCount = 0,
                )
            } else {
                StickerFrameProcessor.encodeSingleWebp(bitmaps.first(), quality)
            }

            // Preview frames are views onto the single decoded set, so nothing is recycled here.
            chosenBytes = encodedBytes
            chosenFps = fps
            chosenQuality = quality
            previewFrames = bitmaps
            previewDurations = durations
            tradeOffApplied = planIndex > 0

            if (encodedBytes.size <= maxBytes) {
                break
            }
        }

        onProgress(0.76f)

        // 2. Process and encode audio if present and not muted
        val audioResult = if (!spec.audioMuted && spec.audioPcm48k != null && spec.audioPcm48k.isNotEmpty()) {
            val processed = AudioProcessor.process(
                monoInput = spec.audioPcm48k,
                sourceSampleRate = WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ,
                config = AudioProcessor.ProcessConfig(
                    startMs = spec.audioStartMs,
                    endMs = min(spec.audioEndMs, spec.audioStartMs + WhatsAppSpecs.MAX_DURATION_MS),
                    volume = spec.audioVolume,
                    fadeInMs = spec.fadeInMs,
                    fadeOutMs = spec.fadeOutMs,
                    normalizeLoudness = spec.normalizeLoudness,
                ),
            )
            if (processed.isNotEmpty()) {
                StickerAudioCodec.encodeMono48k(processed, baseFileName = baseId, preferOpus = true)
            } else null
        } else {
            null
        }

        onProgress(0.92f)

        val imgFileName = "${baseId}.webp"
        val issues = mutableListOf<WhatsAppValidator.ValidationIssue>()
        issues.addAll(WhatsAppValidator.validateStickerImage(imgFileName, chosenBytes, spec.isAnimated).issues)
        if (audioResult != null) {
            issues.addAll(WhatsAppValidator.validateSound(audioResult.fileName, audioResult.bytes).issues)
        }

        onProgress(1f)

        EncodedStickerResult(
            imageBytes = chosenBytes,
            imageFileName = imgFileName,
            isAnimated = spec.isAnimated,
            audioResult = audioResult,
            actualFps = chosenFps,
            actualQuality = chosenQuality,
            durationMs = if (spec.isAnimated) previewDurations.sumOf { it.toLong() } else durationMs,
            tradeOffApplied = tradeOffApplied,
            previewFrames = previewFrames,
            previewFrameDurationsMs = previewDurations,
            validationReport = WhatsAppValidator.ValidationReport(issues),
        )
    }

    private fun buildAnimatedPlans(startFps: Int, startQ: Int, durationMs: Long): List<Pair<Int, Int>> {
        val base = mutableListOf<Pair<Int, Int>>()
        val clampedFps = startFps.coerceIn(4, 15)
        val clampedQ = startQ.coerceIn(20, 90)
        // Longer clips step FPS down gracefully to keep inside 500 KB
        val maxReasonableFps = if (durationMs > 7_000L) min(clampedFps, 8) else clampedFps
        base.add(maxReasonableFps to clampedQ)
        base.add(max(4, maxReasonableFps - 2) to min(clampedQ, 60))
        base.add(max(4, maxReasonableFps - 3) to 48)
        base.add(6 to 38)
        base.add(5 to 30)
        base.add(4 to 24)
        base.add(3 to 18)
        return base.distinct()
    }

    private suspend fun renderSourceFrames(
        context: Context,
        spec: StickerEditSpec,
        durationMs: Long,
        fps: Int,
    ): Pair<List<Bitmap>, List<Int>> {
        return when (val src = spec.source) {
            is StickerMediaSource.Video -> {
                if (!spec.isAnimated) {
                    val bmp = decodeVideoFrameAt(context, src.uri, spec.startMs) ?: return emptyList<Bitmap>() to emptyList()
                    val rendered = StickerFrameProcessor.renderFrame(bmp, spec.transform, 0f)
                    bmp.recycle()
                    return listOf(rendered) to listOf(100)
                }
                val frameCount = ((durationMs * fps) / 1000L).toInt().coerceIn(2, 48)
                val frameDur = (durationMs / frameCount).toInt().coerceAtLeast(WhatsAppSpecs.MIN_FRAME_DURATION_MS)
                val retriever = MediaMetadataRetriever()
                val renderedList = ArrayList<Bitmap>(frameCount)
                val durations = ArrayList<Int>(frameCount)
                try {
                    retriever.setDataSource(context, src.uri)
                    for (i in 0 until frameCount) {
                        coroutineContext.ensureActive()
                        val tMs = spec.startMs + (i * durationMs) / frameCount
                        val raw = retriever.frameAt(tMs * 1000L, ENCODE_FRAME_MAX_PX)
                        if (raw != null) {
                            val norm = i.toFloat() / max(1, frameCount - 1)
                            renderedList.add(StickerFrameProcessor.renderFrame(raw, spec.transform, norm))
                            durations.add(frameDur)
                            raw.recycle()
                        }
                    }
                } finally {
                    runCatching { retriever.release() }
                }
                renderedList to durations
            }
            is StickerMediaSource.AnimatedGif -> {
                val rawFrames = GifFrameDecoder.decodeFrames(context, src.uri, maxDurationMs = durationMs, targetFps = fps)
                if (rawFrames.isEmpty()) return emptyList<Bitmap>() to emptyList()
                if (!spec.isAnimated) {
                    val rendered = StickerFrameProcessor.renderFrame(rawFrames.first().bitmap, spec.transform, 0f)
                    rawFrames.forEach { it.bitmap.recycle() }
                    return listOf(rendered) to listOf(100)
                }
                val rendered = rawFrames.mapIndexed { i, gf ->
                    coroutineContext.ensureActive()
                    val r = StickerFrameProcessor.renderFrame(gf.bitmap, spec.transform, i.toFloat() / max(1, rawFrames.size - 1))
                    gf.bitmap.recycle()
                    r
                }
                rendered to rawFrames.map { it.durationMs.coerceAtLeast(WhatsAppSpecs.MIN_FRAME_DURATION_MS) }
            }
            is StickerMediaSource.StaticImage -> {
                val bmp = decodeImageBitmap(context, src.uri) ?: return emptyList<Bitmap>() to emptyList()
                val res = renderStillOrMotion(bmp, spec, durationMs, fps)
                bmp.recycle()
                res
            }
            is StickerMediaSource.DrawableAsset -> {
                val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
                val bmp = BitmapFactory.decodeResource(context.resources, src.resId, opts)
                    ?: return emptyList<Bitmap>() to emptyList()
                val res = renderStillOrMotion(bmp, spec, durationMs, fps)
                bmp.recycle()
                res
            }
        }
    }

    private fun renderStillOrMotion(
        bmp: Bitmap,
        spec: StickerEditSpec,
        durationMs: Long,
        fps: Int,
    ): Pair<List<Bitmap>, List<Int>> {
        if (!spec.isAnimated) {
            return listOf(StickerFrameProcessor.renderFrame(bmp, spec.transform, 0f)) to listOf(100)
        }
        val frameCount = if (spec.transform.motionEffect == MotionEffect.NONE) {
            2 // minimal valid animated WebP holding the still frame
        } else {
            ((durationMs * min(fps, 8)) / 1000L).toInt().coerceIn(4, 24)
        }
        val frameDur = (durationMs / frameCount).toInt().coerceAtLeast(WhatsAppSpecs.MIN_FRAME_DURATION_MS)
        val out = ArrayList<Bitmap>(frameCount)
        val durs = ArrayList<Int>(frameCount)
        for (i in 0 until frameCount) {
            val t = i.toFloat() / max(1, frameCount)
            out.add(StickerFrameProcessor.renderFrame(bmp, spec.transform, t))
            durs.add(frameDur)
        }
        return out to durs
    }

    fun estimateBytes(spec: StickerEditSpec): Int {
        if (!spec.isAnimated) {
            return (16_000 + spec.targetQuality * 620).coerceIn(8_000, 140_000)
        }
        val durSec = ((spec.endMs - spec.startMs).coerceIn(200L, 10_000L)) / 1000f
        val frameCount = if (spec.transform.motionEffect == MotionEffect.NONE && spec.source is StickerMediaSource.StaticImage) {
            2f
        } else {
            (durSec * spec.targetFps).coerceIn(2f, 60f)
        }
        val perFrame = (5_200 + spec.targetQuality * 185)
        return (frameCount * perFrame * 0.72f).toInt()
    }
}
