package com.ziadev.wikwok.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Movie
import android.net.Uri
import android.os.Build
import kotlin.math.max

/**
 * Decodes animated GIF frames and preserves real frame timing when importing GIF stickers.
 */
object GifFrameDecoder {

    data class GifFrame(
        val bitmap: Bitmap,
        val durationMs: Int,
    )

    fun isGif(context: Context, uri: Uri): Boolean {
        val mime = context.contentResolver.getType(uri)
        if (mime?.equals("image/gif", ignoreCase = true) == true) return true
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val header = ByteArray(6)
                val read = stream.read(header)
                read >= 6 && String(header, Charsets.US_ASCII).startsWith("GIF8")
            } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    @Suppress("DEPRECATION")
    fun decodeFrames(
        context: Context,
        uri: Uri,
        maxDurationMs: Long = 10_000L,
        targetFps: Int = 10,
    ): List<GifFrame> {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return emptyList()
        if (bytes.size < 14 || !String(bytes, 0, 4, Charsets.US_ASCII).startsWith("GIF8")) {
            return emptyList()
        }
        val movie = Movie.decodeByteArray(bytes, 0, bytes.size) ?: return emptyList()
        val width = max(1, movie.width())
        val height = max(1, movie.height())
        val totalMs = movie.duration().takeIf { it > 0 }?.toLong()?.coerceAtMost(maxDurationMs) ?: 2000L
        val stepMs = (1000 / targetFps.coerceIn(4, 15)).coerceAtLeast(16)
        val count = (totalMs / stepMs).toInt().coerceIn(2, 60)

        val frames = ArrayList<GifFrame>(count)
        for (i in 0 until count) {
            val tMs = ((i * totalMs) / count).toInt()
            movie.setTime(tMs)
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            movie.draw(canvas, 0f, 0f)
            frames.add(GifFrame(bitmap = bmp, durationMs = stepMs))
        }
        return frames
    }
}
