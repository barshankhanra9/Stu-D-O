package com.example.spotcolor

import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class SpotColorSample(
    val argb: Int,
    val hueDegrees: Float,
    val saturation: Float,
    val hexCode: String
)

/**
 * Pure Kotlin & OpenGL ES 2.0 Spot Color engine:
 * - Shared GLSL fragment shader for live camera viewfinder (OES), video recording, and full-res photo processing (2D)
 * - Fast offscreen EGL14 PBuffer processor for full-res still photos with CPU pixel fallback
 */
object SpotColorShader {

    private const val TAG = "SpotColorShader"

    const val VERTEX_SHADER = """
        attribute vec2 aPosition;
        attribute vec2 aTexCoord;
        uniform float uFlipY;
        varying vec2 vTexCoord;
        void main() {
            gl_Position = vec4(aPosition.x, aPosition.y * uFlipY, 0.0, 1.0);
            vTexCoord = aTexCoord;
        }
    """

    const val PASSTHROUGH_OES_FRAGMENT_SHADER = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTexCoord;
        uniform samplerExternalOES uTexture;
        uniform mat4 uTexMatrix;
        uniform float uSrcAspect;
        uniform float uDstAspect;

        vec2 cropToAspect(vec2 uv, float srcAspect, float dstAspect) {
            vec2 centered = uv - 0.5;
            if (srcAspect > dstAspect) {
                centered.x *= (dstAspect / max(srcAspect, 0.001));
            } else {
                centered.y *= (srcAspect / max(dstAspect, 0.001));
            }
            return clamp(centered + 0.5, 0.001, 0.999);
        }

        void main() {
            vec2 cropped = cropToAspect(vTexCoord, uSrcAspect, uDstAspect);
            vec2 mapped = (uTexMatrix * vec4(cropped, 0.0, 1.0)).xy;
            gl_FragColor = texture2D(uTexture, mapped);
        }
    """

    fun buildSpotColorFragmentShader(useExternalOes: Boolean): String {
        val header = if (useExternalOes) {
            """
            #extension GL_OES_EGL_image_external : require
            precision highp float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES uTexture;
            uniform mat4 uTexMatrix;
            uniform float uSrcAspect;
            uniform float uDstAspect;
            """.trimIndent()
        } else {
            """
            precision highp float;
            varying vec2 vTexCoord;
            uniform sampler2D uTexture;
            """.trimIndent()
        }

        val sampleBlock = if (useExternalOes) {
            """
            vec2 centered = vTexCoord - 0.5;
            if (uSrcAspect > uDstAspect) {
                centered.x *= (uDstAspect / max(uSrcAspect, 0.001));
            } else {
                centered.y *= (uSrcAspect / max(uDstAspect, 0.001));
            }
            vec2 cropped = clamp(centered + 0.5, 0.001, 0.999);
            vec2 mapped = (uTexMatrix * vec4(cropped, 0.0, 1.0)).xy;
            vec3 rgb = texture2D(uTexture, mapped).rgb;
            """.trimIndent()
        } else {
            """
            vec3 rgb = texture2D(uTexture, vTexCoord).rgb;
            """.trimIndent()
        }

        return """
            $header

            uniform float uTargetHueDeg;     // 0.0 .. 360.0
            uniform float uTolerancePercent; // 10.0 .. 60.0

            vec3 rgbToHsv(vec3 c) {
                vec4 K = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
                vec4 p = mix(vec4(c.bg, K.wz), vec4(c.gb, K.xy), step(c.b, c.g));
                vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
                float d = q.x - min(q.w, q.y);
                float e = 1.0e-5;
                return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
            }

            void main() {
                $sampleBlock

                vec3 hsv = rgbToHsv(rgb);
                float targetHueNorm = fract(uTargetHueDeg / 360.0);
                float rawHueDiff = abs(hsv.x - targetHueNorm);
                float hueDist = min(rawHueDiff, 1.0 - rawHueDiff); // 0.0 .. 0.5

                // Tolerance 10%..60% maps smoothly to half-width 0.036 (~13 deg) .. 0.216 (~78 deg)
                float tolNorm = clamp(uTolerancePercent / 100.0, 0.10, 0.60);
                float halfWidth = tolNorm * 0.36;
                float hueMask = 1.0 - smoothstep(halfWidth * 0.45, halfWidth, hueDist);

                // Gate low-chroma neutral greys/whites/blacks to crisp B&W
                float satGate = smoothstep(0.06, 0.22, hsv.y);
                float valGate = smoothstep(0.05, 0.16, hsv.z);
                float isolation = clamp(hueMask * satGate * valGate, 0.0, 1.0);

                // Rich high-contrast editorial B&W conversion (Rec.601/709 blend + S-curve)
                float luma = dot(rgb, vec3(0.299, 0.587, 0.114));
                float sCurve = luma * luma * (3.0 - 2.0 * luma);
                float bw = clamp(mix(luma, sCurve, 0.58) * 1.02 - 0.01, 0.0, 1.0);

                // Subtle saturation punch on retained target hue so Color Splash pops
                vec3 punchedColor = clamp(mix(vec3(luma), rgb, 1.12), 0.0, 1.0);
                vec3 finalRgb = mix(vec3(bw), punchedColor, isolation);

                gl_FragColor = vec4(finalRgb, 1.0);
            }
        """.trimIndent()
    }

    fun analyzeRgb(rByte: Int, gByte: Int, bByte: Int): SpotColorSample {
        val r = rByte.coerceIn(0, 255)
        val g = gByte.coerceIn(0, 255)
        val b = bByte.coerceIn(0, 255)
        val argb = Color.rgb(r, g, b)
        val hsv = FloatArray(3)
        Color.RGBToHSV(r, g, b, hsv)
        val hex = String.format(Locale.US, "#%02X%02X%02X", r, g, b)
        return SpotColorSample(
            argb = argb,
            hueDegrees = hsv[0].coerceIn(0f, 360f),
            saturation = hsv[1].coerceIn(0f, 1f),
            hexCode = hex
        )
    }

    /**
     * Applies the exact Spot Color shader pass onto an upright Bitmap using an offscreen EGL14 PBuffer,
     * falling back automatically to pixel-faithful Kotlin math if EGL14 PBuffer is unavailable.
     */
    fun applySpotColorToBitmap(
        source: Bitmap,
        targetHueDegrees: Float,
        tolerancePercent: Float
    ): Bitmap {
        val gpuResult = try {
            applySpotColorOffscreenGl(source, targetHueDegrees, tolerancePercent)
        } catch (t: Throwable) {
            Log.w(TAG, "Offscreen GL SpotColor unavailable, using CPU fallback: ${t.message}")
            null
        }
        return gpuResult ?: applySpotColorCpuFallback(source, targetHueDegrees, tolerancePercent)
    }

    fun applySpotColorCpuFallback(
        source: Bitmap,
        targetHueDegrees: Float,
        tolerancePercent: Float
    ): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val targetNorm = ((targetHueDegrees % 360f) + 360f) % 360f / 360f
        val tolNorm = (tolerancePercent / 100f).coerceIn(0.10f, 0.60f)
        val halfWidth = tolNorm * 0.36f
        val edge0 = halfWidth * 0.45f

        for (i in pixels.indices) {
            val px = pixels[i]
            val a = px ushr 24
            val r = ((px ushr 16) and 0xFF) / 255f
            val g = ((px ushr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f

            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val delta = maxC - minC

            val sat = if (maxC > 1e-5f) delta / maxC else 0f
            val value = maxC
            val hueNorm = when {
                delta <= 1e-5f -> 0f
                maxC == r -> (((g - b) / delta) % 6f + 6f) % 6f / 6f
                maxC == g -> (((b - r) / delta) + 2f) / 6f
                else -> (((r - g) / delta) + 4f) / 6f
            }

            val rawDiff = abs(hueNorm - targetNorm)
            val hueDist = min(rawDiff, 1f - rawDiff)
            val hueMask = 1f - smoothstep(edge0, halfWidth, hueDist)
            val satGate = smoothstep(0.06f, 0.22f, sat)
            val valGate = smoothstep(0.05f, 0.16f, value)
            val isolation = (hueMask * satGate * valGate).coerceIn(0f, 1f)

            val luma = 0.299f * r + 0.587f * g + 0.114f * b
            val sCurve = luma * luma * (3f - 2f * luma)
            val bw = ((luma + (sCurve - luma) * 0.58f) * 1.02f - 0.01f).coerceIn(0f, 1f)

            val pr = (luma + (r - luma) * 1.12f).coerceIn(0f, 1f)
            val pg = (luma + (g - luma) * 1.12f).coerceIn(0f, 1f)
            val pb = (luma + (b - luma) * 1.12f).coerceIn(0f, 1f)

            val outR = ((bw + (pr - bw) * isolation) * 255f).roundToInt().coerceIn(0, 255)
            val outG = ((bw + (pg - bw) * isolation) * 255f).roundToInt().coerceIn(0, 255)
            val outB = ((bw + (pb - bw) * isolation) * 255f).roundToInt().coerceIn(0, 255)

            pixels[i] = (a shl 24) or (outR shl 16) or (outG shl 8) or outB
        }

        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun applySpotColorOffscreenGl(
        source: Bitmap,
        targetHueDegrees: Float,
        tolerancePercent: Float
    ): Bitmap? {
        val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return null
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return null

        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        var texId = 0
        var prog = 0
        var workingSource: Bitmap? = null

        return try {
            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] == 0) {
                return null
            }
            val config = configs[0] ?: return null

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (context == EGL14.EGL_NO_CONTEXT) return null

            // Check GL_MAX_TEXTURE_SIZE after tiny 1x1 bootstrap surface, resize if larger than GPU limit
            val probeAttribs = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
            surface = EGL14.eglCreatePbufferSurface(display, config, probeAttribs, 0)
            if (surface == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(display, surface, surface, context)) {
                return null
            }

            val maxTexArr = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTexArr, 0)
            val maxTex = maxTexArr[0].coerceIn(1024, 8192)
            val uploadBitmap = if (source.width > maxTex || source.height > maxTex) {
                val scale = maxTex.toFloat() / maxOf(source.width, source.height).toFloat()
                Bitmap.createScaledBitmap(
                    source,
                    (source.width * scale).roundToInt().coerceAtLeast(1),
                    (source.height * scale).roundToInt().coerceAtLeast(1),
                    true
                ).also { workingSource = it }
            } else {
                source
            }
            val w = uploadBitmap.width
            val h = uploadBitmap.height

            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)

            val pbufAttribs = intArrayOf(EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE)
            surface = EGL14.eglCreatePbufferSurface(display, config, pbufAttribs, 0)
            if (surface == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(display, surface, surface, context)) {
                return null
            }

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            texId = texIds[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, uploadBitmap, 0)

            prog = linkProgram(VERTEX_SHADER, buildSpotColorFragmentShader(useExternalOes = false))
            if (prog == 0) return null

            val quad = floatArrayOf(
                -1f, -1f, 0f, 0f,
                1f, -1f, 1f, 0f,
                -1f, 1f, 0f, 1f,
                1f, 1f, 1f, 1f
            )
            val vb = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(quad)
                position(0)
            }

            GLES20.glViewport(0, 0, w, h)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glUseProgram(prog)

            val posH = GLES20.glGetAttribLocation(prog, "aPosition")
            val texH = GLES20.glGetAttribLocation(prog, "aTexCoord")
            GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uFlipY"), 1f)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uTexture"), 0)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uTargetHueDeg"), targetHueDegrees)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uTolerancePercent"), tolerancePercent)

            vb.position(0)
            GLES20.glVertexAttribPointer(posH, 2, GLES20.GL_FLOAT, false, 16, vb)
            GLES20.glEnableVertexAttribArray(posH)
            vb.position(2)
            GLES20.glVertexAttribPointer(texH, 2, GLES20.GL_FLOAT, false, 16, vb)
            GLES20.glEnableVertexAttribArray(texH)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glFinish()

            val outBuffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, outBuffer)
            outBuffer.rewind()

            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                copyPixelsFromBuffer(outBuffer)
            }
        } finally {
            try {
                if (workingSource != null && workingSource !== source && !workingSource!!.isRecycled) {
                    workingSource!!.recycle()
                }
            } catch (_: Throwable) {}
            if (texId != 0) try { GLES20.glDeleteTextures(1, intArrayOf(texId), 0) } catch (_: Throwable) {}
            if (prog != 0) try { GLES20.glDeleteProgram(prog) } catch (_: Throwable) {}
            try {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            } catch (_: Throwable) {}
            if (surface != EGL14.EGL_NO_SURFACE) try { EGL14.eglDestroySurface(display, surface) } catch (_: Throwable) {}
            if (context != EGL14.EGL_NO_CONTEXT) try { EGL14.eglDestroyContext(display, context) } catch (_: Throwable) {}
            try { EGL14.eglTerminate(display) } catch (_: Throwable) {}
        }
    }

    fun linkProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        val linked = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) {
            Log.e(TAG, "Program link error: ${GLES20.glGetProgramInfoLog(prog)}")
            GLES20.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            Log.e(TAG, "Shader compile error: ${GLES20.glGetShaderInfoLog(shader)}")
        }
        return shader
    }
}
