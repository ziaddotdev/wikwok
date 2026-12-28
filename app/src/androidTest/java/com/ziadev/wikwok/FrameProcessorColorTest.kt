package com.ziadev.wikwok

import android.graphics.Bitmap
import android.util.Log
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ziadev.wikwok.media.FitMode
import com.ziadev.wikwok.media.FrameProcessors
import com.ziadev.wikwok.media.FrameTransform
import com.ziadev.wikwok.media.GlFrameProcessor
import com.ziadev.wikwok.media.StickerFrameProcessor
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Colour has to survive the trip through a frame processor.
 *
 * A shader that samples one channel, or a texture upload that drops the others, produces a
 * perfectly valid 512x512 sticker in greyscale. Nothing downstream would notice: the file is
 * the right size, the frames are distinct, the validation passes, and the sticker is wrong.
 * So this feeds in pure red and pure blue and asks for them back, from both paths.
 */
@RunWith(AndroidJUnit4::class)
class FrameProcessorColorTest {

    private fun twoColourSource(): Bitmap {
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        for (y in 0 until 256) {
            for (x in 0 until 256) {
                bitmap.setPixel(x, y, if (x < 128) Color.RED else Color.BLUE)
            }
        }
        return bitmap
    }

    private val transform = FrameTransform(
        fitMode = FitMode.CONTAIN,
        transparentBackground = false,
        backgroundColorArgb = Color.GREEN,
        whiteStrokeEnabled = false,
        zoom = 1f,
    )

    private fun assertChannelsSurvived(label: String, frame: Bitmap) {
        val left = frame.getPixel(frame.width / 4, frame.height / 2)
        val right = frame.getPixel(frame.width * 3 / 4, frame.height / 2)

        assertTrue(
            "$label: the red half came out r=${Color.red(left)} g=${Color.green(left)} " +
                "b=${Color.blue(left)} - red is not reaching the frame",
            Color.red(left) > 150 && Color.blue(left) < 100,
        )
        assertTrue(
            "$label: the blue half came out r=${Color.red(right)} g=${Color.green(right)} " +
                "b=${Color.blue(right)} - blue is not reaching the frame",
            Color.blue(right) > 150 && Color.red(right) < 100,
        )
    }

    @Test
    fun theCpuPathKeepsColourChannels() {
        val frame = StickerFrameProcessor.renderFrame(twoColourSource(), transform)
        assertChannelsSurvived("cpu", frame)
    }

    @Test
    fun theGpuPathKeepsColourChannelsWhenItIsAvailable() {
        val frame = GlFrameProcessor.renderFrame(twoColourSource(), transform)
        // Which path this device actually used. Without this line a green run cannot tell a
        // working GPU path from a silent fallback to the CPU.
        val path = if (frame != null) "gpu" else "cpu_fallback"
        Log.i("WIKWOK_FRAMEPATH", "WIKWOK_FRAMEPATH rendered_by=$path")
        println("WIKWOK_FRAMEPATH rendered_by=$path")
        if (frame == null) {
            // No usable GLES 3 here. The fallback is what ships in that case, and it is covered
            // by the test above, so this is not a failure.
            return
        }
        assertChannelsSurvived("gpu", frame)
    }

    @Test
    fun whicheverPathIsChosenProducesTheSameColours() {
        val frame = FrameProcessors.renderFrame(twoColourSource(), transform)
        assertChannelsSurvived("selected", frame)
    }
}
