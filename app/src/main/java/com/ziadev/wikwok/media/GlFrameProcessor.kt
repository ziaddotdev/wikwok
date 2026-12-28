package com.ziadev.wikwok.media

import android.graphics.Bitmap
import android.graphics.Matrix
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.util.Log
import com.ziadev.wikwok.validation.WhatsAppSpecs
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Renders a sticker frame on the GPU, and says so when it cannot.
 *
 * The CPU path in [StickerFrameProcessor] is the reference: same transform maths, same motion,
 * same white die-cut outline. This one exists because drawing 512x512 frames through Canvas is
 * the slowest part of an export, and the work is exactly what a fragment shader is for.
 *
 * Nothing here is allowed to break an export. Every call is wrapped, any failure returns null,
 * and [FrameProcessors] falls back to the CPU path, so a device with a broken GLES 3 driver
 * exports the same sticker, just slower.
 */
object GlFrameProcessor {

    private const val TAG = "GlFrameProcessor"

    /**
     * EGL_OPENGL_ES3_BIT_KHR. Spelled out because android.opengl.EGL14 does not expose it and
     * the name in EGLExt is not present on every API level this app supports.
     */
    private const val ES3_BIT = 0x40

    /** Null when the GPU path could not be used, for any reason at all. */
    fun renderFrame(
        source: Bitmap,
        transform: FrameTransform,
        normalizedTime: Float = 0f,
        outputSize: Int = WhatsAppSpecs.STICKER_WIDTH_PX,
    ): Bitmap? = runCatching {
        val quad = buildQuad(source, transform, normalizedTime, outputSize)
        GlRenderer.render(source, quad, transform, outputSize)
    }.onFailure { Log.w(TAG, "GPU frame render failed, falling back to CPU: ${it.message}") }
        .getOrNull()

    /**
     * Where the four corners of the source land, in clip space (-1..1). Doing the transform here
     * rather than in a uniform matrix keeps the GPU path using the same [Matrix] code as the CPU
     * path, so the two cannot drift apart.
     */
    private fun buildQuad(
        source: Bitmap,
        transform: FrameTransform,
        normalizedTime: Float,
        outputSize: Int,
    ): FloatArray {
        val t = normalizedTime.coerceIn(0f, 1f)
        val motionScale: Float
        val motionDx: Float
        val motionDy: Float
        when (transform.motionEffect) {
            MotionEffect.NONE -> {
                motionScale = 1f; motionDx = 0f; motionDy = 0f
            }
            MotionEffect.SLOW_ZOOM -> {
                motionScale = 1f + 0.12f * (0.5f - 0.5f * cos(2.0 * PI * t).toFloat())
                motionDx = 0f; motionDy = 0f
            }
            MotionEffect.GENTLE_DRIFT -> {
                motionScale = 1.04f
                motionDx = outputSize * 0.028f * sin(2.0 * PI * t).toFloat()
                motionDy = outputSize * 0.018f * (1f - cos(2.0 * PI * t).toFloat()) * 0.5f -
                    (outputSize * 0.009f)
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
            if (transform.flipHorizontal) postScale(-1f, 1f)
            postScale(finalScale, finalScale)
            postTranslate(
                outputSize / 2f + transform.panX * (outputSize * 0.45f) + motionDx,
                outputSize / 2f + transform.panY * (outputSize * 0.45f) + motionDy,
            )
        }

        val pts = floatArrayOf(0f, 0f, srcW, 0f, 0f, srcH, srcW, srcH)
        matrix.mapPoints(pts)
        val out = FloatArray(8)
        for (i in 0 until 4) {
            out[i * 2] = (pts[i * 2] / outputSize) * 2f - 1f
            out[i * 2 + 1] = 1f - (pts[i * 2 + 1] / outputSize) * 2f
        }
        return out
    }

    /** Holds the EGL objects for one render call and tears them down before returning. */
    private object GlRenderer {

        /** The frame texture already holds the art in place, so it is drawn 1:1, not re-positioned. */
        private val FULLSCREEN_QUAD = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)

        private const val VERTEX_SHADER = """
            #version 300 es
            in vec2 aPos;
            in vec2 aTex;
            out vec2 vTex;
            void main() {
                gl_Position = vec4(aPos, 0.0, 1.0);
                vTex = aTex;
            }
        """

        private const val FRAGMENT_SHADER = """
            #version 300 es
            precision mediump float;
            in vec2 vTex;
            out vec4 outColor;
            uniform sampler2D uTex;
            void main() {
                outColor = texture(uTex, vTex);
            }
        """

        /** One step of a 3x3 maximum on alpha: repeating it grows a silhouette by a pixel. */
        private const val DILATE_SHADER = """
            #version 300 es
            precision mediump float;
            in vec2 vTex;
            out vec4 outColor;
            uniform sampler2D uTex;
            uniform vec2 uStep;
            void main() {
                float a = texture(uTex, vTex).a;
                for (int i = -1; i <= 1; i++) {
                    for (int j = -1; j <= 1; j++) {
                        a = max(a, texture(uTex, vTex + vec2(float(i), float(j)) * uStep).a);
                    }
                }
                outColor = vec4(1.0, 1.0, 1.0, a);
            }
        """

        fun render(
            source: Bitmap,
            quad: FloatArray,
            transform: FrameTransform,
            outputSize: Int,
        ): Bitmap {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY) { "no EGL display" }
            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }

            val configAttrs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, ES3_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            check(
                EGL14.eglChooseConfig(display, configAttrs, 0, configs, 0, 1, numConfigs, 0) &&
                    numConfigs[0] > 0
            ) { "no ES3 pbuffer config" }
            val config = configs[0]!!

            val contextAttrs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            val context: EGLContext = EGL14.eglCreateContext(
                display, config, EGL14.EGL_NO_CONTEXT, contextAttrs, 0,
            )
            check(context != EGL14.EGL_NO_CONTEXT) { "no ES3 context" }

            val surfaceAttrs = intArrayOf(
                EGL14.EGL_WIDTH, outputSize,
                EGL14.EGL_HEIGHT, outputSize,
                EGL14.EGL_NONE,
            )
            val surface: EGLSurface = EGL14.eglCreatePbufferSurface(display, config, surfaceAttrs, 0)
            check(surface != EGL14.EGL_NO_SURFACE) { "no pbuffer surface" }
            check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }

            try {
                return drawScene(source, quad, transform, outputSize)
            } finally {
                EGL14.eglMakeCurrent(
                    display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT,
                )
                EGL14.eglDestroySurface(display, surface)
                EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
        }

        private fun drawScene(
            source: Bitmap,
            quad: FloatArray,
            transform: FrameTransform,
            outputSize: Int,
        ): Bitmap {
            val drawProgram = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            val dilateProgram = buildProgram(VERTEX_SHADER, DILATE_SHADER)
            val sourceTex = uploadTexture(source)

            // Pass 1: the art, on its own, into a texture we can outline and composite.
            val art = renderToTexture(drawProgram, sourceTex, quad, outputSize) {
                GLES30.glClearColor(0f, 0f, 0f, 0f)
            }

            // Pass 2: grow the silhouette, one pixel per pass, so the white edge sits under the art.
            var silhouette = -1
            if (transform.whiteStrokeEnabled) {
                val strokePx = (WhatsAppSpecs.DEFAULT_WHITE_STROKE_PX * (outputSize / 512f))
                    .toInt().coerceIn(1, 24)
                var input = art
                repeat(strokePx) {
                    val next = renderToTexture(
                        dilateProgram, input, FULLSCREEN_QUAD, outputSize,
                        uniforms = { program ->
                            val step = GLES30.glGetUniformLocation(program, "uStep")
                            GLES30.glUniform2f(step, 1f / outputSize, 1f / outputSize)
                        },
                    )
                    if (input != art) GLES30.glDeleteTextures(1, intArrayOf(input), 0)
                    input = next
                }
                silhouette = input
            }

            // Pass 3: background, white silhouette, art.
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, outputSize, outputSize)
            GLES30.glDisable(GLES30.GL_BLEND)
            val bg = transform.backgroundColorArgb
            if (transform.transparentBackground) {
                GLES30.glClearColor(0f, 0f, 0f, 0f)
            } else {
                GLES30.glClearColor(
                    ((bg shr 16) and 0xFF) / 255f,
                    ((bg shr 8) and 0xFF) / 255f,
                    (bg and 0xFF) / 255f,
                    ((bg shr 24) and 0xFF) / 255f,
                )
            }
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            if (silhouette != -1) {
                drawTextured(drawProgram, silhouette, FULLSCREEN_QUAD, outputSize)
            }
            drawTextured(drawProgram, art, FULLSCREEN_QUAD, outputSize)

            val bitmap = readPixels(outputSize)
            GLES30.glDeleteTextures(1, intArrayOf(sourceTex), 0)
            GLES30.glDeleteTextures(1, intArrayOf(art), 0)
            if (silhouette != -1) GLES30.glDeleteTextures(1, intArrayOf(silhouette), 0)
            GLES30.glDeleteProgram(drawProgram)
            GLES30.glDeleteProgram(dilateProgram)
            return bitmap
        }

        private fun renderToTexture(
            program: Int,
            inputTex: Int,
            quad: FloatArray,
            size: Int,
            uniforms: ((Int) -> Unit)? = null,
        ): Int {
            val target = IntArray(1)
            GLES30.glGenTextures(1, target, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, target[0])
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, size, size, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            val fbo = IntArray(1)
            GLES30.glGenFramebuffers(1, fbo, 0)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, target[0], 0,
            )
            check(
                GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) ==
                    GLES30.GL_FRAMEBUFFER_COMPLETE
            ) { "framebuffer incomplete" }

            GLES30.glViewport(0, 0, size, size)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

            uniforms?.invoke(program)
            drawTextured(program, inputTex, quad, size)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glDeleteFramebuffers(1, fbo, 0)
            return target[0]
        }

        private fun drawTextured(program: Int, tex: Int, quad: FloatArray, size: Int) {
            GLES30.glUseProgram(program)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uTex"), 0)

            val posLoc = GLES30.glGetAttribLocation(program, "aPos")
            val texLoc = GLES30.glGetAttribLocation(program, "aTex")
            val buffer: FloatBuffer = ByteBuffer
                .allocateDirect(4 * 4 * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            // Triangle strip: (x, y, u, v) for the four corners of the source image.
            buffer.put(quad[0]).put(quad[1]).put(0f).put(1f)
            buffer.put(quad[2]).put(quad[3]).put(1f).put(1f)
            buffer.put(quad[4]).put(quad[5]).put(0f).put(0f)
            buffer.put(quad[6]).put(quad[7]).put(1f).put(0f)
            buffer.position(0)
            GLES30.glEnableVertexAttribArray(posLoc)
            GLES30.glVertexAttribPointer(posLoc, 2, GLES30.GL_FLOAT, false, 16, buffer)
            buffer.position(2)
            GLES30.glEnableVertexAttribArray(texLoc)
            GLES30.glVertexAttribPointer(texLoc, 2, GLES30.GL_FLOAT, false, 16, buffer)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glDisableVertexAttribArray(posLoc)
            GLES30.glDisableVertexAttribArray(texLoc)
        }

        private fun uploadTexture(bitmap: Bitmap): Int {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            android.opengl.GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
            return ids[0]
        }

        private fun readPixels(size: Int): Bitmap {
            val buffer = ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.nativeOrder())
            GLES30.glReadPixels(
                0, 0, size, size, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer,
            )
            buffer.rewind()
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            bitmap.copyPixelsFromBuffer(buffer)
            return bitmap
        }

        private fun buildProgram(vertexSrc: String, fragmentSrc: String): Int {
            val vertex = compile(GLES30.GL_VERTEX_SHADER, vertexSrc)
            val fragment = compile(GLES30.GL_FRAGMENT_SHADER, fragmentSrc)
            val program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, vertex)
            GLES30.glAttachShader(program, fragment)
            GLES30.glLinkProgram(program)
            val status = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
            check(status[0] == GLES30.GL_TRUE) { "program link failed: ${GLES30.glGetProgramInfoLog(program)}" }
            GLES30.glDeleteShader(vertex)
            GLES30.glDeleteShader(fragment)
            return program
        }

        private fun compile(type: Int, src: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, src)
            GLES30.glCompileShader(shader)
            val status = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
            check(status[0] == GLES30.GL_TRUE) { "shader compile failed: ${GLES30.glGetShaderInfoLog(shader)}" }
            return shader
        }
    }
}

/**
 * The one call the encoder makes. GPU when it works, CPU when it does not, and never an exception
 * in the middle of an export.
 */
object FrameProcessors {
    fun renderFrame(
        source: Bitmap,
        transform: FrameTransform,
        normalizedTime: Float = 0f,
        outputSize: Int = WhatsAppSpecs.STICKER_WIDTH_PX,
    ): Bitmap = GlFrameProcessor.renderFrame(source, transform, normalizedTime, outputSize)
        ?: StickerFrameProcessor.renderFrame(source, transform, normalizedTime, outputSize)
}
