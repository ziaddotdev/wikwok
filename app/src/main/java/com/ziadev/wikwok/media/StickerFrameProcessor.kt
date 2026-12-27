package com.ziadev.wikwok.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.Build
import com.ziadev.wikwok.validation.WhatsAppSpecs
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class FitMode { CROP_FILL, CONTAIN }
enum class MotionEffect { NONE, SLOW_ZOOM, GENTLE_DRIFT }

data class FrameTransform(
    val zoom: Float = 1f,
    val panX: Float = 0f, // normalized [-1..1] relative to 512px
    val panY: Float = 0f,
    val rotationDegrees: Int = 0, // 0, 90, 180, 270
    val flipHorizontal: Boolean = false,
    val fitMode: FitMode = FitMode.CONTAIN,
    val transparentBackground: Boolean = true,
    val backgroundColorArgb: Int = 0xFF0E2D25.toInt(),
    val whiteStrokeEnabled: Boolean = true,
    val motionEffect: MotionEffect = MotionEffect.NONE,
)

object StickerFrameProcessor {

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /**
     * Renders [source] into an exact 512x512 ARGB_8888 bitmap with crop/pan/zoom/rotate/flip,
     * optional motion evaluated at [normalizedTime] (0f..1f), optional background color,
     * and optional 8 px white die-cut outline stroke.
     */
    fun renderFrame(
        source: Bitmap,
        transform: FrameTransform,
        normalizedTime: Float = 0f,
        outputSize: Int = WhatsAppSpecs.STICKER_WIDTH_PX,
    ): Bitmap {
        val result = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)

        if (!transform.transparentBackground) {
            canvas.drawColor(transform.backgroundColorArgb)
        } else {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        }

        // Compute motion delta (smoothly loops from frame 1 complete image)
        val t = normalizedTime.coerceIn(0f, 1f)
        val motionScale: Float
        val motionDx: Float
        val motionDy: Float
        when (transform.motionEffect) {
            MotionEffect.NONE -> {
                motionScale = 1f; motionDx = 0f; motionDy = 0f
            }
            MotionEffect.SLOW_ZOOM -> {
                // Smooth pulse 1.0 -> 1.12 -> 1.0 so frame 0 matches loop end
                motionScale = 1f + 0.12f * (0.5f - 0.5f * cos(2.0 * PI * t).toFloat())
                motionDx = 0f; motionDy = 0f
            }
            MotionEffect.GENTLE_DRIFT -> {
                motionScale = 1.04f
                motionDx = outputSize * 0.028f * sin(2.0 * PI * t).toFloat()
                motionDy = outputSize * 0.018f * (1f - cos(2.0 * PI * t).toFloat()) * 0.5f - (outputSize * 0.009f)
            }
        }

        val strokePadding = if (transform.whiteStrokeEnabled && transform.transparentBackground) {
            (WhatsAppSpecs.DEFAULT_WHITE_STROKE_PX * (outputSize / 512f)) * 1.4f
        } else {
            0f
        }
        val available = (outputSize - strokePadding * 2f).coerceAtLeast(16f)

        val srcW = source.width.toFloat().coerceAtLeast(1f)
        val srcH = source.height.toFloat().coerceAtLeast(1f)
        val rotated90 = (transform.rotationDegrees % 180) != 0
        val effW = if (rotated90) srcH else srcW
        val effH = if (rotated90) srcW else srcH

        val baseScale = when (transform.fitMode) {
            FitMode.CROP_FILL -> max(available / effW, available / effH)
            FitMode.CONTAIN -> min(available / effW, available / effH)
        }
        val finalScale = baseScale * transform.zoom.coerceIn(0.4f, 4.0f) * motionScale

        val matrix = Matrix().apply {
            postTranslate(-srcW / 2f, -srcH / 2f)
            postRotate(transform.rotationDegrees.toFloat())
            if (transform.flipHorizontal) {
                postScale(-1f, 1f)
            }
            postScale(finalScale, finalScale)
            postTranslate(
                outputSize / 2f + transform.panX * (outputSize * 0.45f) + motionDx,
                outputSize / 2f + transform.panY * (outputSize * 0.45f) + motionDy,
            )
        }

        // Draw content into isolated layer so outline stroke only wraps the visible art
        val contentLayer = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
        val contentCanvas = Canvas(contentLayer)
        if (transform.fitMode == FitMode.CROP_FILL && transform.transparentBackground && transform.whiteStrokeEnabled) {
            // Clip slightly inset so the white sticker border stays fully inside 512x512
            val inset = WhatsAppSpecs.DEFAULT_WHITE_STROKE_PX * (outputSize / 512f) + 2f
            val rect = RectF(inset, inset, outputSize - inset, outputSize - inset)
            val corner = outputSize * 0.10f
            val path = android.graphics.Path().apply {
                addRoundRect(rect, corner, corner, android.graphics.Path.Direction.CW)
            }
            contentCanvas.clipPath(path)
        }
        contentCanvas.drawBitmap(source, matrix, bitmapPaint)

        if (transform.whiteStrokeEnabled) {
            val strokePx = WhatsAppSpecs.DEFAULT_WHITE_STROKE_PX * (outputSize / 512f)
            val withStroke = applyWhiteOutlineStroke(contentLayer, strokePx)
            canvas.drawBitmap(withStroke, 0f, 0f, bitmapPaint)
            withStroke.recycle()
        } else {
            canvas.drawBitmap(contentLayer, 0f, 0f, bitmapPaint)
        }
        contentLayer.recycle()
        return result
    }

    /**
     * Produces a crisp opaque white silhouette border around non-transparent pixels by stamping
     * the extracted alpha mask radially at [strokePx] distance.
     */
    fun applyWhiteOutlineStroke(src: Bitmap, strokePx: Float): Bitmap {
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val alphaMask = src.extractAlpha()

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        val steps = 16
        val rOuter = strokePx.coerceAtLeast(1f)
        for (i in 0 until steps) {
            val angle = (2.0 * PI * i) / steps
            val dx = (cos(angle) * rOuter).toFloat()
            val dy = (sin(angle) * rOuter).toFloat()
            canvas.drawBitmap(alphaMask, dx, dy, strokePaint)
        }
        if (rOuter >= 5f) {
            val rMid = rOuter * 0.55f
            for (i in 0 until 8) {
                val angle = (2.0 * PI * i) / 8
                canvas.drawBitmap(
                    alphaMask,
                    (cos(angle) * rMid).toFloat(),
                    (sin(angle) * rMid).toFloat(),
                    strokePaint,
                )
            }
        }
        // Paint the original art crisply on top
        canvas.drawBitmap(src, 0f, 0f, bitmapPaint)
        alphaMask.recycle()
        return out
    }

    @Suppress("DEPRECATION")
    fun encodeSingleWebp(bitmap: Bitmap, quality: Int): ByteArray {
        val q = quality.coerceIn(10, 100)
        val out = ByteArrayOutputStream()
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }
        bitmap.compress(format, q, out)
        return out.toByteArray()
    }

    /**
     * Generates a static 96x96 px tray icon strictly <= 50 KB as PNG (or lossless WebP).
     */
    fun encodeTrayIcon(source: Bitmap): ByteArray {
        val scaled = Bitmap.createScaledBitmap(
            source,
            WhatsAppSpecs.TRAY_ICON_WIDTH_PX,
            WhatsAppSpecs.TRAY_ICON_HEIGHT_PX,
            true,
        )
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
        val bytes = out.toByteArray()
        if (scaled !== source) scaled.recycle()
        if (bytes.size <= WhatsAppSpecs.MAX_TRAY_ICON_BYTES) return bytes
        return encodeSingleWebp(
            Bitmap.createScaledBitmap(
                source,
                WhatsAppSpecs.TRAY_ICON_WIDTH_PX,
                WhatsAppSpecs.TRAY_ICON_HEIGHT_PX,
                true,
            ),
            80,
        )
    }

    fun clearBackgroundFromCorners(source: Bitmap, tolerance: Int = 26): Bitmap {
        val w = source.width
        val h = source.height
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val pixels = IntArray(w * h)
        out.getPixels(pixels, 0, w, 0, 0, w, h)
        val mask = BooleanArray(w * h)
        val target = pixels[0]
        val tR = Color.red(target)
        val tG = Color.green(target)
        val tB = Color.blue(target)
        val queue = ArrayDeque<Int>()
        queue.add(0)
        mask[0] = true
        while (queue.isNotEmpty()) {
            val idx = queue.removeFirst()
            val x = idx % w
            val y = idx / w
            pixels[idx] = Color.TRANSPARENT
            val neighbors = intArrayOf(
                if (x > 0) idx - 1 else -1,
                if (x < w - 1) idx + 1 else -1,
                if (y > 0) idx - w else -1,
                if (y < h - 1) idx + w else -1,
            )
            for (n in neighbors) {
                if (n >= 0 && !mask[n]) {
                    val c = pixels[n]
                    if (kotlin.math.abs(Color.red(c) - tR) <= tolerance &&
                        kotlin.math.abs(Color.green(c) - tG) <= tolerance &&
                        kotlin.math.abs(Color.blue(c) - tB) <= tolerance
                    ) {
                        mask[n] = true
                        queue.add(n)
                    }
                }
            }
        }
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    fun tintClearPaint(): Paint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
}
