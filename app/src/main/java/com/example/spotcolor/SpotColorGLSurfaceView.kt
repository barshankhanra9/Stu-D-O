package com.example.spotcolor

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.AttributeSet
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import com.example.util.GlVideoRecorder
import com.example.util.RecordableEglConfigChooser
import com.example.util.RecordedGlVideo
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.roundToInt

/**
 * Pure Kotlin OpenGL ES 2.0 real-time Spot Color viewfinder surface:
 * - Applies high-contrast B&W + HSV hue isolation fragment shader in real time
 * - Supports interactive tap-to-sample eyedropper reading true un-shadered camera RGB/HSV via FBO
 * - Feeds shader output directly into [GlVideoRecorder] for hardware MP4 video recording
 */
class SpotColorGLSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    private val renderer = SpotColorRenderer { requestRender() }
    private val isGlPaused = AtomicBoolean(true)
    private val isSurfaceAvailable = AtomicBoolean(false)

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(RecordableEglConfigChooser())
        preserveEGLContextOnPause = false
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        super.onPause()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        isSurfaceAvailable.set(true)
        super.surfaceCreated(holder)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        isSurfaceAvailable.set(false)
        renderer.clearPendingRecorderOnSurfaceDestroy()
        super.surfaceDestroyed(holder)
    }

    fun updateSpotColorParams(hueDegrees: Float, tolerancePercent: Float) {
        renderer.updateParams(hueDegrees, tolerancePercent)
        if (!isGlPaused.get() && isSurfaceAvailable.get()) {
            requestRender()
        }
    }

    fun createCameraSurfaceProvider(mainExecutor: Executor): Preview.SurfaceProvider {
        return Preview.SurfaceProvider { request ->
            renderer.attachCameraRequest(request, mainExecutor)
        }
    }

    /**
     * Samples the un-shadered camera pixel at normalized viewfinder coordinates ([normalizedX], [normalizedY])
     * where (0,0) is top-left and (1,1) is bottom-right, averaging a small 5x5 neighborhood for clean color lock.
     */
    fun sampleColorAtNormalizedPoint(
        normalizedX: Float,
        normalizedY: Float,
        onSampled: (SpotColorSample?) -> Unit
    ) {
        if (isGlPaused.get() || !isSurfaceAvailable.get()) {
            onSampled(null)
            return
        }
        queueEvent {
            val sample = renderer.sampleRawColorOnGlThread(
                nx = normalizedX.coerceIn(0f, 1f),
                ny = normalizedY.coerceIn(0f, 1f)
            )
            post { onSampled(sample) }
        }
        requestRender()
    }

    fun startVideoRecording(recorder: GlVideoRecorder): Boolean {
        if (!recorder.start()) return false
        renderer.setActiveRecorder(recorder)
        renderMode = RENDERMODE_CONTINUOUSLY
        requestRender()
        return true
    }

    fun stopVideoRecording(onFinalized: (RecordedGlVideo?) -> Unit) {
        renderMode = RENDERMODE_WHEN_DIRTY
        queueEvent {
            val rec = renderer.detachActiveRecorderOnGlThread()
            val result = rec?.stopAndFinalize()
            onFinalized(result)
        }
    }

    fun cancelVideoRecording() {
        renderMode = RENDERMODE_WHEN_DIRTY
        queueEvent {
            val rec = renderer.detachActiveRecorderOnGlThread()
            rec?.cancelAndDelete()
        }
    }

    fun currentViewportDimensions(): Pair<Int, Int> = renderer.currentViewportDimensions()

    fun releaseSpotResources() {
        renderMode = RENDERMODE_WHEN_DIRTY
        renderer.detachActiveRecorderImmediate()
        if (!isGlPaused.get() && isSurfaceAvailable.get()) {
            queueEvent {
                renderer.releaseGlResources()
            }
        } else {
            renderer.releaseSurfaceTextureOnly()
        }
    }

    override fun onPause() {
        if (isGlPaused.compareAndSet(false, true)) {
            super.onPause()
        }
    }

    override fun onResume() {
        if (isGlPaused.compareAndSet(true, false)) {
            super.onResume()
        }
    }

    override fun onDetachedFromWindow() {
        isSurfaceAvailable.set(false)
        isGlPaused.set(true)
        renderer.detachActiveRecorderImmediate()
        renderer.releaseSurfaceTextureOnly()
        super.onDetachedFromWindow()
    }
}

private class SpotColorRenderer(
    private val requestRenderCallback: () -> Unit
) : GLSurfaceView.Renderer {

    private val lock = Any()

    @Volatile
    private var targetHueDeg = 42f

    @Volatile
    private var tolerancePercent = 28f

    private var viewportW = 1080
    private var viewportH = 1440

    private var cameraTexId = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var cameraSurface: Surface? = null
    private var pendingRequest: Pair<SurfaceRequest, Executor>? = null
    private var camResW = 1440
    private var camResH = 1080
    private var camRotDeg = 90
    private val texMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

    @Volatile
    private var frameAvailable = false

    @Volatile
    private var latestFrameTimestampNs = 0L

    @Volatile
    private var activeRecorder: GlVideoRecorder? = null

    // Spot Color Program
    private var spotProgram = 0
    private var spotPosH = 0
    private var spotTexCoordH = 0
    private var spotFlipYH = 0
    private var spotTexH = 0
    private var spotMatrixH = 0
    private var spotSrcAspectH = 0
    private var spotDstAspectH = 0
    private var spotHueH = 0
    private var spotToleranceH = 0

    // Raw OES Passthrough Program (for accurate eyedropper sampling from untouched camera feed)
    private var rawProgram = 0
    private var rawPosH = 0
    private var rawTexCoordH = 0
    private var rawFlipYH = 0
    private var rawTexH = 0
    private var rawMatrixH = 0
    private var rawSrcAspectH = 0
    private var rawDstAspectH = 0

    // Tiny reusable offscreen FBO for 5x5 eyedropper sampling
    private var sampleFboId = 0
    private var sampleTexId = 0
    private val sampleSize = 64

    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_VERTICES.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_VERTICES)
            position(0)
        }

    fun updateParams(hueDeg: Float, tolerance: Float) {
        targetHueDeg = ((hueDeg % 360f) + 360f) % 360f
        tolerancePercent = tolerance.coerceIn(10f, 60f)
    }

    fun currentViewportDimensions(): Pair<Int, Int> = synchronized(lock) {
        viewportW.coerceAtLeast(720) to viewportH.coerceAtLeast(960)
    }

    fun attachCameraRequest(request: SurfaceRequest, executor: Executor) {
        synchronized(lock) {
            val st = surfaceTexture
            if (st != null) {
                fulfillSurfaceRequestLocked(st, request, executor)
            } else {
                pendingRequest = request to executor
            }
        }
    }

    private fun fulfillSurfaceRequestLocked(
        st: SurfaceTexture,
        request: SurfaceRequest,
        executor: Executor
    ) {
        val w = request.resolution.width.coerceAtLeast(1)
        val h = request.resolution.height.coerceAtLeast(1)
        camResW = w
        camResH = h
        st.setDefaultBufferSize(w, h)

        try { cameraSurface?.release() } catch (_: Throwable) {}
        val surf = Surface(st)
        cameraSurface = surf

        request.setTransformationInfoListener(executor) { info ->
            synchronized(lock) {
                camRotDeg = info.rotationDegrees
            }
        }
        request.provideSurface(surf, executor) {}
    }

    fun setActiveRecorder(recorder: GlVideoRecorder) {
        activeRecorder = recorder
    }

    fun detachActiveRecorderOnGlThread(): GlVideoRecorder? {
        val rec = activeRecorder
        activeRecorder = null
        rec?.releaseGlSurfaceOnGlThread()
        return rec
    }

    fun detachActiveRecorderImmediate() {
        val rec = activeRecorder
        activeRecorder = null
        rec?.cancelAndDelete()
    }

    fun clearPendingRecorderOnSurfaceDestroy() {
        activeRecorder?.releaseGlSurfaceOnGlThread()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.03f, 0.03f, 0.04f, 1.0f)

        spotProgram = SpotColorShader.linkProgram(
            SpotColorShader.VERTEX_SHADER,
            SpotColorShader.buildSpotColorFragmentShader(useExternalOes = true)
        )
        if (spotProgram != 0) {
            spotPosH = GLES20.glGetAttribLocation(spotProgram, "aPosition")
            spotTexCoordH = GLES20.glGetAttribLocation(spotProgram, "aTexCoord")
            spotFlipYH = GLES20.glGetUniformLocation(spotProgram, "uFlipY")
            spotTexH = GLES20.glGetUniformLocation(spotProgram, "uTexture")
            spotMatrixH = GLES20.glGetUniformLocation(spotProgram, "uTexMatrix")
            spotSrcAspectH = GLES20.glGetUniformLocation(spotProgram, "uSrcAspect")
            spotDstAspectH = GLES20.glGetUniformLocation(spotProgram, "uDstAspect")
            spotHueH = GLES20.glGetUniformLocation(spotProgram, "uTargetHueDeg")
            spotToleranceH = GLES20.glGetUniformLocation(spotProgram, "uTolerancePercent")
        }

        rawProgram = SpotColorShader.linkProgram(
            SpotColorShader.VERTEX_SHADER,
            SpotColorShader.PASSTHROUGH_OES_FRAGMENT_SHADER
        )
        if (rawProgram != 0) {
            rawPosH = GLES20.glGetAttribLocation(rawProgram, "aPosition")
            rawTexCoordH = GLES20.glGetAttribLocation(rawProgram, "aTexCoord")
            rawFlipYH = GLES20.glGetUniformLocation(rawProgram, "uFlipY")
            rawTexH = GLES20.glGetUniformLocation(rawProgram, "uTexture")
            rawMatrixH = GLES20.glGetUniformLocation(rawProgram, "uTexMatrix")
            rawSrcAspectH = GLES20.glGetUniformLocation(rawProgram, "uSrcAspect")
            rawDstAspectH = GLES20.glGetUniformLocation(rawProgram, "uDstAspect")
        }

        val texIds = IntArray(1)
        GLES20.glGenTextures(1, texIds, 0)
        cameraTexId = texIds[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexId)
        GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR.toFloat())
        GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR.toFloat())
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        // Setup reusable 64x64 eyedropper FBO
        val fboArr = IntArray(1)
        val colArr = IntArray(1)
        GLES20.glGenFramebuffers(1, fboArr, 0)
        GLES20.glGenTextures(1, colArr, 0)
        sampleFboId = fboArr[0]
        sampleTexId = colArr[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sampleTexId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES20.GL_RGBA,
            sampleSize,
            sampleSize,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            null
        )
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, sampleFboId)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER,
            GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D,
            sampleTexId,
            0
        )
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)

        synchronized(lock) {
            surfaceTexture?.release()
            val st = SurfaceTexture(cameraTexId).apply {
                setOnFrameAvailableListener {
                    frameAvailable = true
                    requestRenderCallback()
                }
            }
            surfaceTexture = st
            pendingRequest?.let { (req, exec) ->
                pendingRequest = null
                fulfillSurfaceRequestLocked(st, req, exec)
            }
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        synchronized(lock) {
            viewportW = width.coerceAtLeast(1)
            viewportH = height.coerceAtLeast(1)
        }
        GLES20.glViewport(0, 0, width.coerceAtLeast(1), height.coerceAtLeast(1))
    }

    override fun onDrawFrame(gl: GL10?) {
        pullLatestTexture()
        val vw = viewportW
        val vh = viewportH

        GLES20.glViewport(0, 0, vw, vh)
        drawSpotColorPass(vw, vh, flipY = false)

        val recorder = activeRecorder
        if (recorder != null && !recorder.isPaused) {
            if (recorder.beginGlCodecFrame()) {
                GLES20.glViewport(0, 0, recorder.width, recorder.height)
                drawSpotColorPass(recorder.width, recorder.height, flipY = false)
                val ts = latestFrameTimestampNs.takeIf { it > 0L } ?: System.nanoTime()
                recorder.endGlCodecFrame(ts)
                GLES20.glViewport(0, 0, vw, vh)
            }
        }
    }

    fun sampleRawColorOnGlThread(nx: Float, ny: Float): SpotColorSample? {
        if (rawProgram == 0 || sampleFboId == 0 || surfaceTexture == null) return null
        pullLatestTexture()

        val (vw, vh) = synchronized(lock) { viewportW to viewportH }
        return try {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, sampleFboId)
            GLES20.glViewport(0, 0, sampleSize, sampleSize)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glUseProgram(rawProgram)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexId)
            GLES20.glUniform1i(rawTexH, 0)
            GLES20.glUniform1f(rawFlipYH, -1f)
            GLES20.glUniformMatrix4fv(rawMatrixH, 1, false, texMatrix, 0)
            GLES20.glUniform1f(rawSrcAspectH, uprightCameraAspect())
            GLES20.glUniform1f(rawDstAspectH, vw.toFloat() / vh.toFloat().coerceAtLeast(1f))

            vertexBuffer.position(0)
            GLES20.glVertexAttribPointer(rawPosH, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)
            GLES20.glEnableVertexAttribArray(rawPosH)
            vertexBuffer.position(2)
            GLES20.glVertexAttribPointer(rawTexCoordH, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)
            GLES20.glEnableVertexAttribArray(rawTexCoordH)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glFinish()

            // Screen UV (0,0 top-left) -> FBO top-down coordinates since uFlipY = -1
            val cx = (nx * (sampleSize - 1)).roundToInt().coerceIn(2, sampleSize - 3)
            val cy = (ny * (sampleSize - 1)).roundToInt().coerceIn(2, sampleSize - 3)
            val patchBuf = ByteBuffer.allocateDirect(5 * 5 * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(cx - 2, cy - 2, 5, 5, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, patchBuf)
            patchBuf.rewind()

            var sumR = 0
            var sumG = 0
            var sumB = 0
            val count = 25
            for (i in 0 until count) {
                sumR += patchBuf.get().toInt() and 0xFF
                sumG += patchBuf.get().toInt() and 0xFF
                sumB += patchBuf.get().toInt() and 0xFF
                patchBuf.get() // alpha
            }
            SpotColorShader.analyzeRgb(sumR / count, sumG / count, sumB / count)
        } catch (t: Throwable) {
            Log.w(TAG, "Eyedropper readPixels failed", t)
            null
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, vw, vh)
        }
    }

    private fun drawSpotColorPass(outW: Int, outH: Int, flipY: Boolean) {
        if (spotProgram == 0) return

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(spotProgram)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexId)
        GLES20.glUniform1i(spotTexH, 0)
        GLES20.glUniform1f(spotFlipYH, if (flipY) -1f else 1f)
        GLES20.glUniformMatrix4fv(spotMatrixH, 1, false, texMatrix, 0)
        GLES20.glUniform1f(spotSrcAspectH, uprightCameraAspect())
        GLES20.glUniform1f(spotDstAspectH, outW.toFloat() / outH.toFloat().coerceAtLeast(1f))
        GLES20.glUniform1f(spotHueH, targetHueDeg)
        GLES20.glUniform1f(spotToleranceH, tolerancePercent)

        vertexBuffer.position(0)
        GLES20.glVertexAttribPointer(spotPosH, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)
        GLES20.glEnableVertexAttribArray(spotPosH)
        vertexBuffer.position(2)
        GLES20.glVertexAttribPointer(spotTexCoordH, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)
        GLES20.glEnableVertexAttribArray(spotTexCoordH)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(spotPosH)
        GLES20.glDisableVertexAttribArray(spotTexCoordH)
    }

    private fun uprightCameraAspect(): Float {
        val w = camResW.coerceAtLeast(1).toFloat()
        val h = camResH.coerceAtLeast(1).toFloat()
        return if (camRotDeg == 90 || camRotDeg == 270) h / w else w / h
    }

    private fun pullLatestTexture() {
        synchronized(lock) {
            surfaceTexture?.let { st ->
                if (frameAvailable) {
                    frameAvailable = false
                    try {
                        st.updateTexImage()
                        st.getTransformMatrix(texMatrix)
                        val ts = st.timestamp
                        if (ts > 0L) latestFrameTimestampNs = ts
                    } catch (_: Throwable) {}
                }
            }
        }
    }

    fun releaseGlResources() {
        releaseSurfaceTextureOnly()
        val textures = intArrayOf(cameraTexId, sampleTexId).filter { it != 0 }.toIntArray()
        if (textures.isNotEmpty()) {
            try { GLES20.glDeleteTextures(textures.size, textures, 0) } catch (_: Throwable) {}
        }
        cameraTexId = 0
        sampleTexId = 0
        if (sampleFboId != 0) {
            try { GLES20.glDeleteFramebuffers(1, intArrayOf(sampleFboId), 0) } catch (_: Throwable) {}
            sampleFboId = 0
        }
        if (spotProgram != 0) {
            try { GLES20.glDeleteProgram(spotProgram) } catch (_: Throwable) {}
            spotProgram = 0
        }
        if (rawProgram != 0) {
            try { GLES20.glDeleteProgram(rawProgram) } catch (_: Throwable) {}
            rawProgram = 0
        }
    }

    fun releaseSurfaceTextureOnly() {
        synchronized(lock) {
            try { cameraSurface?.release() } catch (_: Throwable) {}
            try { surfaceTexture?.release() } catch (_: Throwable) {}
            cameraSurface = null
            surfaceTexture = null
            pendingRequest = null
        }
    }

    companion object {
        private const val TAG = "SpotColorGL"

        private val QUAD_VERTICES = floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f
        )
    }
}
