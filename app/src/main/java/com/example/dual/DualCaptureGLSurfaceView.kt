package com.example.dual

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.AttributeSet
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.SurfaceHolder
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.compose.ui.geometry.Offset
import com.example.model.CaptureAspectRatio
import com.example.model.DualCaptureLayout
import com.example.model.DualSplitAxis
import com.example.util.GlVideoRecorder
import com.example.util.RecordableEglConfigChooser
import com.example.util.RecordedGlVideo
import kotlinx.coroutines.suspendCancellableCoroutine
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/**
 * Pure Kotlin OpenGL ES 2.0 real-time compositor for Concurrent Dual Capture (Rear + Front).
 * Supports:
 * - Split Screen (50/50 Vertical Stack or Side-by-Side)
 * - Glass PiP Card (Draggable rounded rectangle with 1dp specular glass border)
 * - Lens Bubble (Draggable circular window with subtle metallic ring)
 * - Instant camera role swap without rebinding CameraX
 * - High-res offscreen FBO JPEG snapshot & hardware MediaCodec Surface MP4 video recording
 */
class DualCaptureGLSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    private val renderer = DualCaptureRenderer { requestRender() }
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

    fun updateLayoutState(
        layout: DualCaptureLayout,
        splitAxis: DualSplitAxis,
        isSwapped: Boolean,
        pipCenterNormalized: Offset
    ) {
        renderer.updateLayoutState(layout, splitAxis, isSwapped, pipCenterNormalized)
        if (!isGlPaused.get() && isSurfaceAvailable.get()) {
            requestRender()
        }
    }

    fun createRearSurfaceProvider(mainExecutor: Executor): Preview.SurfaceProvider {
        return Preview.SurfaceProvider { request ->
            renderer.attachCameraRequest(isRear = true, request = request, executor = mainExecutor)
        }
    }

    fun createFrontSurfaceProvider(mainExecutor: Executor): Preview.SurfaceProvider {
        return Preview.SurfaceProvider { request ->
            renderer.attachCameraRequest(isRear = false, request = request, executor = mainExecutor)
        }
    }

    /**
     * Acquires direct Camera2 output [Surface]s backed by the OpenGL external OES textures.
     * Suspends until [DualCaptureRenderer.onSurfaceCreated] initializes both SurfaceTextures,
     * or returns immediately if they are already available.
     */
    suspend fun acquireDirectCameraSurfaces(
        rearSize: Size,
        rearRotationDeg: Int,
        frontSize: Size,
        frontRotationDeg: Int
    ): Pair<Surface, Surface> = suspendCancellableCoroutine { cont ->
        renderer.attachDirectSurfaceConsumer(
            rearSize = rearSize,
            rearRotationDeg = rearRotationDeg,
            frontSize = frontSize,
            frontRotationDeg = frontRotationDeg,
            onReady = { rearSurf, frontSurf ->
                if (cont.isActive) {
                    cont.resume(rearSurf to frontSurf)
                }
            },
            onCancelled = { cause ->
                if (cont.isActive) {
                    cont.resumeWithException(cause)
                }
            }
        )
        cont.invokeOnCancellation {
            renderer.clearPendingDirectSurfaceRequest()
        }
        if (!isGlPaused.get() && isSurfaceAvailable.get()) {
            requestRender()
        }
    }

    fun captureCompositeBitmap(
        aspectRatio: CaptureAspectRatio,
        fullScreenAspectRatio: Float,
        onResult: (Bitmap?) -> Unit
    ) {
        if (isGlPaused.get() || !isSurfaceAvailable.get()) {
            onResult(null)
            return
        }
        queueEvent {
            val bmp = renderer.renderOffscreenSnapshot(aspectRatio, fullScreenAspectRatio)
            onResult(bmp)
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

    fun releaseDualResources() {
        renderMode = RENDERMODE_WHEN_DIRTY
        renderer.detachActiveRecorderImmediate()
        if (!isGlPaused.get() && isSurfaceAvailable.get()) {
            queueEvent {
                renderer.releaseGlResources()
            }
        } else {
            renderer.releaseSurfaceTexturesOnly()
        }
    }

    override fun onPause() {
        if (isGlPaused.compareAndSet(false, true)) {
            super.onPause()
            renderer.releaseSurfaceTexturesOnly()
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
        renderer.releaseSurfaceTexturesOnly()
        super.onDetachedFromWindow()
    }
}

private class DualCaptureRenderer(
    private val requestRenderCallback: () -> Unit
) : GLSurfaceView.Renderer {

    private val lock = Any()

    @Volatile
    private var currentLayout = DualCaptureLayout.SPLIT_SCREEN

    @Volatile
    private var currentSplitAxis = DualSplitAxis.VERTICAL_STACK

    @Volatile
    private var isSwapped = false

    @Volatile
    private var pipCenter = Offset(0.74f, 0.28f)

    private var viewportW = 1080
    private var viewportH = 1440

    private var rearTexId = 0
    private var frontTexId = 0
    private var rearSurfaceTexture: SurfaceTexture? = null
    private var frontSurfaceTexture: SurfaceTexture? = null
    private var pendingRearRequest: Pair<SurfaceRequest, Executor>? = null
    private var pendingFrontRequest: Pair<SurfaceRequest, Executor>? = null
    private var pendingDirectSurfaceRequest: PendingDirectSurfaceRequest? = null

    private data class PendingDirectSurfaceRequest(
        val rearSize: Size,
        val rearRotationDeg: Int,
        val frontSize: Size,
        val frontRotationDeg: Int,
        val onReady: (Surface, Surface) -> Unit,
        val onCancelled: (Throwable) -> Unit
    )

    private var rearResW = 1440
    private var rearResH = 1080
    private var rearRotDeg = 90
    private var rearSurface: Surface? = null

    private var frontResW = 1440
    private var frontResH = 1080
    private var frontRotDeg = 270
    private var frontSurface: Surface? = null

    private val rearTexMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val frontTexMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

    @Volatile
    private var rearFrameAvailable = false

    @Volatile
    private var frontFrameAvailable = false

    @Volatile
    private var latestFrameTimestampNs = 0L

    @Volatile
    private var activeRecorder: GlVideoRecorder? = null

    private var programId = 0
    private var aPositionHandle = 0
    private var aTexCoordHandle = 0
    private var uRearTexHandle = 0
    private var uFrontTexHandle = 0
    private var uRearMatrixHandle = 0
    private var uFrontMatrixHandle = 0
    private var uRearAspectHandle = 0
    private var uFrontAspectHandle = 0
    private var uOutputAspectHandle = 0
    private var uLayoutModeHandle = 0
    private var uSplitSideBySideHandle = 0
    private var uSwappedHandle = 0
    private var uPipCenterHandle = 0
    private var uPixelScaleHandle = 0
    private var uHasRearHandle = 0
    private var uHasFrontHandle = 0
    private var uFlipYHandle = 0

    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_VERTICES.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_VERTICES)
            position(0)
        }

    fun updateLayoutState(
        layout: DualCaptureLayout,
        splitAxis: DualSplitAxis,
        swapped: Boolean,
        pipNormalized: Offset
    ) {
        currentLayout = layout
        currentSplitAxis = splitAxis
        isSwapped = swapped
        pipCenter = Offset(
            x = pipNormalized.x.coerceIn(0.18f, 0.82f),
            y = pipNormalized.y.coerceIn(0.16f, 0.84f)
        )
    }

    fun currentViewportDimensions(): Pair<Int, Int> = synchronized(lock) {
        viewportW.coerceAtLeast(720) to viewportH.coerceAtLeast(960)
    }

    fun attachCameraRequest(isRear: Boolean, request: SurfaceRequest, executor: Executor) {
        synchronized(lock) {
            val st = if (isRear) rearSurfaceTexture else frontSurfaceTexture
            if (st != null) {
                fulfillSurfaceRequestLocked(isRear, st, request, executor)
            } else {
                if (isRear) {
                    pendingRearRequest = request to executor
                } else {
                    pendingFrontRequest = request to executor
                }
            }
        }
    }

    private fun fulfillSurfaceRequestLocked(
        isRear: Boolean,
        surfaceTexture: SurfaceTexture,
        request: SurfaceRequest,
        executor: Executor
    ) {
        val width = request.resolution.width.coerceAtLeast(1)
        val height = request.resolution.height.coerceAtLeast(1)
        surfaceTexture.setDefaultBufferSize(width, height)

        if (isRear) {
            rearResW = width
            rearResH = height
            try { rearSurface?.release() } catch (_: Throwable) {}
            val surf = Surface(surfaceTexture)
            rearSurface = surf
            request.setTransformationInfoListener(executor) { info ->
                synchronized(lock) {
                    rearRotDeg = info.rotationDegrees
                }
            }
            request.provideSurface(surf, executor) {
                // Surface released safely when session closes or rebinds
            }
        } else {
            frontResW = width
            frontResH = height
            try { frontSurface?.release() } catch (_: Throwable) {}
            val surf = Surface(surfaceTexture)
            frontSurface = surf
            request.setTransformationInfoListener(executor) { info ->
                synchronized(lock) {
                    frontRotDeg = info.rotationDegrees
                }
            }
            request.provideSurface(surf, executor) {
                // Surface released safely when session closes or rebinds
            }
        }
    }

    fun attachDirectSurfaceConsumer(
        rearSize: Size,
        rearRotationDeg: Int,
        frontSize: Size,
        frontRotationDeg: Int,
        onReady: (Surface, Surface) -> Unit,
        onCancelled: (Throwable) -> Unit
    ) {
        synchronized(lock) {
            val rearSt = rearSurfaceTexture
            val frontSt = frontSurfaceTexture
            if (rearSt != null && frontSt != null) {
                val (rSurf, fSurf) = configureDirectSurfacesLocked(
                    rearSt = rearSt,
                    frontSt = frontSt,
                    rearSize = rearSize,
                    rearRotationDeg = rearRotationDeg,
                    frontSize = frontSize,
                    frontRotationDeg = frontRotationDeg
                )
                onReady(rSurf, fSurf)
            } else {
                pendingDirectSurfaceRequest?.onCancelled?.invoke(
                    java.util.concurrent.CancellationException("Replaced by newer direct surface request")
                )
                pendingDirectSurfaceRequest = PendingDirectSurfaceRequest(
                    rearSize = rearSize,
                    rearRotationDeg = rearRotationDeg,
                    frontSize = frontSize,
                    frontRotationDeg = frontRotationDeg,
                    onReady = onReady,
                    onCancelled = onCancelled
                )
            }
        }
    }

    fun clearPendingDirectSurfaceRequest() {
        synchronized(lock) {
            pendingDirectSurfaceRequest = null
        }
    }

    private fun configureDirectSurfacesLocked(
        rearSt: SurfaceTexture,
        frontSt: SurfaceTexture,
        rearSize: Size,
        rearRotationDeg: Int,
        frontSize: Size,
        frontRotationDeg: Int
    ): Pair<Surface, Surface> {
        val rw = rearSize.width.coerceAtLeast(1)
        val rh = rearSize.height.coerceAtLeast(1)
        rearSt.setDefaultBufferSize(rw, rh)
        rearResW = rw
        rearResH = rh
        rearRotDeg = rearRotationDeg
        rearFrameAvailable = false
        try { rearSurface?.release() } catch (_: Throwable) {}
        val rSurf = Surface(rearSt)
        rearSurface = rSurf

        val fw = frontSize.width.coerceAtLeast(1)
        val fh = frontSize.height.coerceAtLeast(1)
        frontSt.setDefaultBufferSize(fw, fh)
        frontResW = fw
        frontResH = fh
        frontRotDeg = frontRotationDeg
        frontFrameAvailable = false
        try { frontSurface?.release() } catch (_: Throwable) {}
        val fSurf = Surface(frontSt)
        frontSurface = fSurf

        return rSurf to fSurf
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
        val rec = activeRecorder
        rec?.releaseGlSurfaceOnGlThread()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.04f, 0.04f, 0.05f, 1.0f)
        compileProgram()

        val texIds = IntArray(2)
        GLES20.glGenTextures(2, texIds, 0)
        rearTexId = texIds[0]
        frontTexId = texIds[1]
        configureExternalTexture(rearTexId)
        configureExternalTexture(frontTexId)

        synchronized(lock) {
            rearSurfaceTexture?.release()
            frontSurfaceTexture?.release()

            val rearSt = SurfaceTexture(rearTexId).apply {
                setOnFrameAvailableListener {
                    rearFrameAvailable = true
                    requestRenderCallback()
                }
            }
            val frontSt = SurfaceTexture(frontTexId).apply {
                setOnFrameAvailableListener {
                    frontFrameAvailable = true
                    requestRenderCallback()
                }
            }
            rearSurfaceTexture = rearSt
            frontSurfaceTexture = frontSt

            pendingRearRequest?.let { (req, exec) ->
                pendingRearRequest = null
                fulfillSurfaceRequestLocked(isRear = true, rearSt, req, exec)
            }
            pendingFrontRequest?.let { (req, exec) ->
                pendingFrontRequest = null
                fulfillSurfaceRequestLocked(isRear = false, frontSt, req, exec)
            }
            pendingDirectSurfaceRequest?.let { directReq ->
                pendingDirectSurfaceRequest = null
                val (rSurf, fSurf) = configureDirectSurfacesLocked(
                    rearSt = rearSt,
                    frontSt = frontSt,
                    rearSize = directReq.rearSize,
                    rearRotationDeg = directReq.rearRotationDeg,
                    frontSize = directReq.frontSize,
                    frontRotationDeg = directReq.frontRotationDeg
                )
                directReq.onReady(rSurf, fSurf)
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
        pullLatestTextures()
        val vw = viewportW
        val vh = viewportH

        GLES20.glViewport(0, 0, vw, vh)
        drawCompositedQuad(outputWidth = vw, outputHeight = vh, flipY = false)

        val recorder = activeRecorder
        if (recorder != null && !recorder.isPaused) {
            if (recorder.beginGlCodecFrame()) {
                GLES20.glViewport(0, 0, recorder.width, recorder.height)
                drawCompositedQuad(
                    outputWidth = recorder.width,
                    outputHeight = recorder.height,
                    flipY = false
                )
                val ts = latestFrameTimestampNs.takeIf { it > 0L } ?: System.nanoTime()
                recorder.endGlCodecFrame(ts)
                GLES20.glViewport(0, 0, vw, vh)
            }
        }
    }

    fun renderOffscreenSnapshot(
        aspectRatio: CaptureAspectRatio,
        fullScreenAspectRatio: Float
    ): Bitmap? {
        if (programId == 0) return null
        pullLatestTextures()

        val (vw, vh) = synchronized(lock) { viewportW to viewportH }
        val baseAspect = computeTargetAspect(aspectRatio, fullScreenAspectRatio, vw, vh)
        val outW = 1440
        val outH = (outW / baseAspect).roundToInt().coerceIn(720, 2880)

        val fboIds = IntArray(1)
        val colorTexIds = IntArray(1)
        GLES20.glGenFramebuffers(1, fboIds, 0)
        GLES20.glGenTextures(1, colorTexIds, 0)

        return try {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, colorTexIds[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                GLES20.GL_RGBA,
                outW,
                outH,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                null
            )

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboIds[0])
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER,
                GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D,
                colorTexIds[0],
                0
            )
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                return null
            }

            GLES20.glViewport(0, 0, outW, outH)
            drawCompositedQuad(outputWidth = outW, outputHeight = outH, flipY = true)
            GLES20.glFinish()

            val pixelBuffer = ByteBuffer.allocateDirect(outW * outH * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, outW, outH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixelBuffer)
            pixelBuffer.rewind()

            val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            bitmap.copyPixelsFromBuffer(pixelBuffer)
            bitmap
        } catch (t: Throwable) {
            Log.e(TAG, "Failed capturing dual offscreen FBO snapshot", t)
            null
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, vw, vh)
            GLES20.glDeleteTextures(1, colorTexIds, 0)
            GLES20.glDeleteFramebuffers(1, fboIds, 0)
        }
    }

    private fun computeTargetAspect(
        aspectRatio: CaptureAspectRatio,
        fullScreenAspectRatio: Float,
        vw: Int,
        vh: Int
    ): Float {
        return when (aspectRatio) {
            CaptureAspectRatio.RATIO_4_3 -> 3f / 4f
            CaptureAspectRatio.RATIO_16_9 -> 9f / 16f
            CaptureAspectRatio.RATIO_1_1 -> 1f
            CaptureAspectRatio.RATIO_FULL -> {
                if (fullScreenAspectRatio.isFinite() && fullScreenAspectRatio in 0.25f..1.5f) {
                    fullScreenAspectRatio
                } else {
                    (vw.toFloat() / vh.toFloat().coerceAtLeast(1f)).coerceIn(0.35f, 1.0f)
                }
            }
        }
    }

    private fun pullLatestTextures() {
        var latestTs = 0L
        synchronized(lock) {
            rearSurfaceTexture?.let { st ->
                if (rearFrameAvailable) {
                    rearFrameAvailable = false
                    try {
                        st.updateTexImage()
                        st.getTransformMatrix(rearTexMatrix)
                        latestTs = maxOf(latestTs, st.timestamp)
                    } catch (_: Throwable) {}
                }
            }
            frontSurfaceTexture?.let { st ->
                if (frontFrameAvailable) {
                    frontFrameAvailable = false
                    try {
                        st.updateTexImage()
                        st.getTransformMatrix(frontTexMatrix)
                        latestTs = maxOf(latestTs, st.timestamp)
                    } catch (_: Throwable) {}
                }
            }
        }
        if (latestTs > 0L) {
            latestFrameTimestampNs = latestTs
        }
    }

    private fun drawCompositedQuad(
        outputWidth: Int,
        outputHeight: Int,
        flipY: Boolean
    ) {
        if (programId == 0) return

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(programId)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, rearTexId)
        GLES20.glUniform1i(uRearTexHandle, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, frontTexId)
        GLES20.glUniform1i(uFrontTexHandle, 1)

        val rearAspect = uprightAspect(rearResW, rearResH, rearRotDeg)
        val frontAspect = uprightAspect(frontResW, frontResH, frontRotDeg)
        val outputAspect = outputWidth.toFloat() / outputHeight.toFloat().coerceAtLeast(1f)

        GLES20.glUniformMatrix4fv(uRearMatrixHandle, 1, false, rearTexMatrix, 0)
        GLES20.glUniformMatrix4fv(uFrontMatrixHandle, 1, false, frontTexMatrix, 0)
        GLES20.glUniform1f(uRearAspectHandle, rearAspect)
        GLES20.glUniform1f(uFrontAspectHandle, frontAspect)
        GLES20.glUniform1f(uOutputAspectHandle, outputAspect)

        val layoutInt = when (currentLayout) {
            DualCaptureLayout.SPLIT_SCREEN -> 0
            DualCaptureLayout.GLASS_PIP -> 1
            DualCaptureLayout.LENS_BUBBLE -> 2
        }
        GLES20.glUniform1i(uLayoutModeHandle, layoutInt)
        GLES20.glUniform1i(uSplitSideBySideHandle, if (currentSplitAxis == DualSplitAxis.SIDE_BY_SIDE) 1 else 0)
        GLES20.glUniform1i(uSwappedHandle, if (isSwapped) 1 else 0)

        val pip = pipCenter
        // Shader screen-space Y has 0 = bottom, 1 = top; Compose normalized Y has 0 = top, 1 = bottom
        GLES20.glUniform2f(uPipCenterHandle, pip.x, 1f - pip.y)
        GLES20.glUniform1f(uPixelScaleHandle, 1f / minOf(outputWidth, outputHeight).coerceAtLeast(320).toFloat())
        GLES20.glUniform1i(uHasRearHandle, if (rearSurfaceTexture != null) 1 else 0)
        GLES20.glUniform1i(uHasFrontHandle, if (frontSurfaceTexture != null) 1 else 0)
        GLES20.glUniform1f(uFlipYHandle, if (flipY) -1f else 1f)

        vertexBuffer.position(0)
        GLES20.glVertexAttribPointer(aPositionHandle, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)
        GLES20.glEnableVertexAttribArray(aPositionHandle)

        vertexBuffer.position(2)
        GLES20.glVertexAttribPointer(aTexCoordHandle, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)
        GLES20.glEnableVertexAttribArray(aTexCoordHandle)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(aPositionHandle)
        GLES20.glDisableVertexAttribArray(aTexCoordHandle)
    }

    private fun uprightAspect(resW: Int, resH: Int, rotDeg: Int): Float {
        val w = resW.coerceAtLeast(1).toFloat()
        val h = resH.coerceAtLeast(1).toFloat()
        return if (rotDeg == 90 || rotDeg == 270) h / w else w / h
    }

    fun releaseGlResources() {
        releaseSurfaceTexturesOnly()
        val ids = intArrayOf(rearTexId, frontTexId).filter { it != 0 }.toIntArray()
        if (ids.isNotEmpty()) {
            try { GLES20.glDeleteTextures(ids.size, ids, 0) } catch (_: Throwable) {}
        }
        rearTexId = 0
        frontTexId = 0
        if (programId != 0) {
            try { GLES20.glDeleteProgram(programId) } catch (_: Throwable) {}
            programId = 0
        }
    }

    fun releaseSurfaceTexturesOnly() {
        synchronized(lock) {
            try { rearSurface?.release() } catch (_: Throwable) {}
            try { frontSurface?.release() } catch (_: Throwable) {}
            try { rearSurfaceTexture?.release() } catch (_: Throwable) {}
            try { frontSurfaceTexture?.release() } catch (_: Throwable) {}
            rearSurface = null
            frontSurface = null
            rearSurfaceTexture = null
            frontSurfaceTexture = null
            pendingRearRequest = null
            pendingFrontRequest = null
            pendingDirectSurfaceRequest?.onCancelled?.invoke(
                java.util.concurrent.CancellationException("DualCaptureGLSurfaceView textures released")
            )
            pendingDirectSurfaceRequest = null
        }
    }

    private fun configureExternalTexture(texId: Int) {
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR.toFloat())
        GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR.toFloat())
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun compileProgram() {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        val linked = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) {
            Log.e(TAG, "Program link failed: ${GLES20.glGetProgramInfoLog(prog)}")
            GLES20.glDeleteProgram(prog)
            return
        }
        programId = prog
        aPositionHandle = GLES20.glGetAttribLocation(prog, "aPosition")
        aTexCoordHandle = GLES20.glGetAttribLocation(prog, "aTexCoord")
        uRearTexHandle = GLES20.glGetUniformLocation(prog, "uRearTex")
        uFrontTexHandle = GLES20.glGetUniformLocation(prog, "uFrontTex")
        uRearMatrixHandle = GLES20.glGetUniformLocation(prog, "uRearMatrix")
        uFrontMatrixHandle = GLES20.glGetUniformLocation(prog, "uFrontMatrix")
        uRearAspectHandle = GLES20.glGetUniformLocation(prog, "uRearAspect")
        uFrontAspectHandle = GLES20.glGetUniformLocation(prog, "uFrontAspect")
        uOutputAspectHandle = GLES20.glGetUniformLocation(prog, "uOutputAspect")
        uLayoutModeHandle = GLES20.glGetUniformLocation(prog, "uLayoutMode")
        uSplitSideBySideHandle = GLES20.glGetUniformLocation(prog, "uSplitSideBySide")
        uSwappedHandle = GLES20.glGetUniformLocation(prog, "uSwapped")
        uPipCenterHandle = GLES20.glGetUniformLocation(prog, "uPipCenter")
        uPixelScaleHandle = GLES20.glGetUniformLocation(prog, "uPixelScale")
        uHasRearHandle = GLES20.glGetUniformLocation(prog, "uHasRear")
        uHasFrontHandle = GLES20.glGetUniformLocation(prog, "uHasFront")
        uFlipYHandle = GLES20.glGetUniformLocation(prog, "uFlipY")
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

    companion object {
        private const val TAG = "DualCaptureGL"

        // Interleaved X, Y, U, V (quad spans [-1..1] NDC and [0..1] screen UV)
        private val QUAD_VERTICES = floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f
        )

        private const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            attribute vec2 aTexCoord;
            uniform float uFlipY;
            varying vec2 vScreenUv;
            void main() {
                gl_Position = vec4(aPosition.x, aPosition.y * uFlipY, 0.0, 1.0);
                vScreenUv = aTexCoord;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision highp float;

            varying vec2 vScreenUv;

            uniform samplerExternalOES uRearTex;
            uniform samplerExternalOES uFrontTex;
            uniform mat4 uRearMatrix;
            uniform mat4 uFrontMatrix;

            uniform float uRearAspect;
            uniform float uFrontAspect;
            uniform float uOutputAspect;

            uniform int uLayoutMode;       // 0 = SPLIT_SCREEN, 1 = GLASS_PIP, 2 = LENS_BUBBLE
            uniform int uSplitSideBySide;  // 0 = top/bottom, 1 = left/right
            uniform int uSwapped;          // 0 = primary Rear / secondary Front, 1 = swapped
            uniform vec2 uPipCenter;       // normalized [0..1], y=0 bottom, y=1 top
            uniform float uPixelScale;     // 1 / min(width, height)
            uniform int uHasRear;
            uniform int uHasFront;

            vec2 cropToAspect(vec2 boxUv, float srcAspect, float boxAspect) {
                vec2 centered = boxUv - 0.5;
                if (srcAspect > boxAspect) {
                    centered.x *= (boxAspect / max(srcAspect, 0.001));
                } else {
                    centered.y *= (srcAspect / max(boxAspect, 0.001));
                }
                return clamp(centered + 0.5, 0.001, 0.999);
            }

            vec4 sampleCamera(int isRear, vec2 boxUv, float boxAspect) {
                if (isRear == 1) {
                    if (uHasRear == 0) return vec4(0.05, 0.05, 0.06, 1.0);
                    vec2 cropped = cropToAspect(boxUv, uRearAspect, boxAspect);
                    vec2 mapped = (uRearMatrix * vec4(cropped, 0.0, 1.0)).xy;
                    return texture2D(uRearTex, mapped);
                } else {
                    if (uHasFront == 0) return vec4(0.08, 0.08, 0.10, 1.0);
                    vec2 cropped = cropToAspect(boxUv, uFrontAspect, boxAspect);
                    vec2 mapped = (uFrontMatrix * vec4(cropped, 0.0, 1.0)).xy;
                    return texture2D(uFrontTex, mapped);
                }
            }

            float sdRoundedBox(vec2 p, vec2 b, float r) {
                vec2 q = abs(p) - b + vec2(r);
                return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
            }

            void main() {
                int primaryIsRear = (uSwapped == 0) ? 1 : 0;
                int secondaryIsRear = (uSwapped == 0) ? 0 : 1;

                // Pixel-isotropic space: x spans [0..uOutputAspect], y spans [0..1]
                vec2 pIso = vec2(vScreenUv.x * uOutputAspect, vScreenUv.y);
                float px = max(uPixelScale, 0.0005);

                if (uLayoutMode == 0) {
                    // 50/50 Split Screen
                    if (uSplitSideBySide == 1) {
                        float halfBoxAspect = uOutputAspect * 0.5;
                        float distFromCenter = abs(vScreenUv.x - 0.5) * uOutputAspect;
                        vec4 color;
                        if (vScreenUv.x < 0.5) {
                            vec2 localUv = vec2(vScreenUv.x * 2.0, vScreenUv.y);
                            color = sampleCamera(primaryIsRear, localUv, halfBoxAspect);
                        } else {
                            vec2 localUv = vec2((vScreenUv.x - 0.5) * 2.0, vScreenUv.y);
                            color = sampleCamera(secondaryIsRear, localUv, halfBoxAspect);
                        }
                        float divider = 1.0 - smoothstep(px * 0.7, px * 2.0, distFromCenter);
                        color.rgb = mix(color.rgb, vec3(0.92, 0.92, 0.96), divider * 0.45);
                        gl_FragColor = vec4(color.rgb, 1.0);
                    } else {
                        float halfBoxAspect = uOutputAspect * 2.0;
                        float distFromCenter = abs(vScreenUv.y - 0.5);
                        vec4 color;
                        if (vScreenUv.y >= 0.5) {
                            // Top half = Primary
                            vec2 localUv = vec2(vScreenUv.x, (vScreenUv.y - 0.5) * 2.0);
                            color = sampleCamera(primaryIsRear, localUv, halfBoxAspect);
                        } else {
                            // Bottom half = Secondary
                            vec2 localUv = vec2(vScreenUv.x, vScreenUv.y * 2.0);
                            color = sampleCamera(secondaryIsRear, localUv, halfBoxAspect);
                        }
                        float divider = 1.0 - smoothstep(px * 0.7, px * 2.0, distFromCenter);
                        color.rgb = mix(color.rgb, vec3(0.92, 0.92, 0.96), divider * 0.45);
                        gl_FragColor = vec4(color.rgb, 1.0);
                    }
                    return;
                }

                // Base primary full frame
                vec4 baseColor = sampleCamera(primaryIsRear, vScreenUv, uOutputAspect);
                vec2 centerIso = vec2(uPipCenter.x * uOutputAspect, uPipCenter.y);
                float shortEdge = min(uOutputAspect, 1.0);

                if (uLayoutMode == 1) {
                    // Glass PiP Card: rounded 3:4 window with 1dp specular glass border
                    float halfW = shortEdge * 0.165;
                    float halfH = halfW * (4.0 / 3.0);
                    float cornerR = shortEdge * 0.036;
                    vec2 rel = pIso - centerIso;
                    float dist = sdRoundedBox(rel, vec2(halfW, halfH), cornerR);

                    // Soft drop shadow outside the card
                    float shadowAlpha = (1.0 - smoothstep(0.0, px * 14.0, dist)) * step(0.0, dist) * 0.45;
                    vec3 composited = mix(baseColor.rgb, vec3(0.02, 0.02, 0.03), shadowAlpha);

                    // Interior secondary camera feed
                    vec2 pipUv = clamp((rel / vec2(halfW * 2.0, halfH * 2.0)) + 0.5, 0.0, 1.0);
                    vec4 pipSample = sampleCamera(secondaryIsRear, pipUv, 0.75);
                    float insideMask = 1.0 - smoothstep(-px * 1.1, px * 1.1, dist);
                    composited = mix(composited, pipSample.rgb, insideMask);

                    // 1dp Specular Glass Border with upper-left cool-white + warm champagne specular gradient
                    float borderBand = 1.0 - smoothstep(px * 1.4, px * 3.0, abs(dist));
                    vec2 nDir = normalize(rel + vec2(0.0001));
                    float topLeftHighlight = clamp((-nDir.x * 0.55 + nDir.y * 0.85) * 0.5 + 0.5, 0.0, 1.0);
                    vec3 glassRimColor = mix(
                        vec3(0.88, 0.72, 0.34), // Champagne gold rim accent
                        vec3(0.95, 0.97, 1.0),  // Crisp cool specular highlight
                        topLeftHighlight
                    );
                    float rimAlpha = borderBand * (0.38 + 0.54 * topLeftHighlight);
                    composited = mix(composited, glassRimColor, rimAlpha);

                    gl_FragColor = vec4(composited, 1.0);
                } else {
                    // Lens Bubble: circular window with subtle metallic ring
                    float radius = shortEdge * 0.175;
                    vec2 rel = pIso - centerIso;
                    float dist = length(rel) - radius;

                    // Soft circular drop shadow
                    float shadowAlpha = (1.0 - smoothstep(0.0, px * 14.0, dist)) * step(0.0, dist) * 0.48;
                    vec3 composited = mix(baseColor.rgb, vec3(0.02, 0.02, 0.03), shadowAlpha);

                    // Interior circular feed (square 1:1 bounding crop)
                    vec2 bubbleUv = clamp((rel / (radius * 2.0)) + 0.5, 0.0, 1.0);
                    vec4 bubbleSample = sampleCamera(secondaryIsRear, bubbleUv, 1.0);
                    float insideMask = 1.0 - smoothstep(-px * 1.1, px * 1.1, dist);
                    composited = mix(composited, bubbleSample.rgb, insideMask);

                    // Subtle metallic ring with brushed angular anisotropic highlight
                    float ringBand = 1.0 - smoothstep(px * 1.8, px * 3.4, abs(dist));
                    float angle = atan(rel.y, rel.x);
                    float metallicSheen = 0.5 + 0.5 * cos(angle * 2.0 - 1.1);
                    vec3 metallicColor = mix(
                        vec3(0.45, 0.47, 0.52), // Brushed titanium shadow
                        vec3(0.96, 0.93, 0.86), // Anodized silver-champagne specular
                        metallicSheen
                    );
                    composited = mix(composited, metallicColor, ringBand * 0.88);

                    gl_FragColor = vec4(composited, 1.0);
                }
            }
        """
    }
}
