package com.example.mode

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.R
import com.example.data.MediaCaptureManager
import com.example.dual.DualCaptureGLSurfaceView
import com.example.model.CameraMode
import com.example.util.GlVideoRecorder
import com.example.util.RealCameraMetadata
import com.example.util.WatermarkPainter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shared Two-Tier Dual Camera session coordinator used by [DualCaptureModeController]
 * (both Photo & Video controllers share one active session so switching DUAL_PHOTO <-> DUAL_VIDEO
 * keeps both front and rear sensors streaming seamlessly without restarts).
 *
 * Tier 1 (Primary): CameraX [ConcurrentCamera] via `availableConcurrentCameraInfos`
 *   with `Preview` + `ImageAnalysis` at 1280x720.
 * Tier 2 (Fallback): Direct Camera2 Dual-Session via [CameraManager.openCamera] for main
 *   `LENS_FACING_BACK` + `LENS_FACING_FRONT` at lightweight 1280x720 (or 960x720) preview
 *   surfaces when OEM HALs omit CameraX concurrent declarations.
 */
data class DualCameraBindResult(
    val primaryCamera: Camera?,
    val isActive: Boolean,
    val isDirectCamera2: Boolean
)

class DualCameraSessionCoordinator(
    private val host: ModeControllerHost
) {
    private val sessionMutex = Mutex()

    @Volatile
    private var activeCameraProvider: ProcessCameraProvider? = null

    @Volatile
    private var activeRearPreview: Preview? = null

    @Volatile
    private var activeFrontPreview: Preview? = null

    @Volatile
    private var activeRearAnalysis: ImageAnalysis? = null

    @Volatile
    private var activeFrontAnalysis: ImageAnalysis? = null

    @Volatile
    private var rearAnalysisExecutor: ExecutorService? = null

    @Volatile
    private var frontAnalysisExecutor: ExecutorService? = null

    @Volatile
    private var camera2Session: ActiveCamera2DualSession? = null

    @Volatile
    var glSurfaceView: DualCaptureGLSurfaceView? = null

    val isDirectCamera2Active: Boolean
        get() = camera2Session != null

    private class ActiveCamera2DualSession(
        val rearDevice: CameraDevice,
        val frontDevice: CameraDevice,
        val rearClosedDeferred: CompletableDeferred<Unit>,
        val frontClosedDeferred: CompletableDeferred<Unit>,
        val rearSession: CameraCaptureSession,
        val frontSession: CameraCaptureSession,
        val rearCharacteristics: CameraCharacteristics,
        val frontCharacteristics: CameraCharacteristics,
        val rearSurface: Surface,
        val frontSurface: Surface,
        val handler: Handler,
        val handlerThread: HandlerThread,
        val isClosing: AtomicBoolean = AtomicBoolean(false)
    )

    private sealed class Camera2OpenResult {
        data class Opened(
            val device: CameraDevice,
            val closedDeferred: CompletableDeferred<Unit>
        ) : Camera2OpenResult()

        data class ConcurrencyFailure(
            val code: Int,
            val cause: Throwable? = null
        ) : Camera2OpenResult()

        data class OtherFailure(
            val message: String,
            val cause: Throwable? = null
        ) : Camera2OpenResult()
    }

    suspend fun bindDualCameraSession(
        cameraProvider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        glView: DualCaptureGLSurfaceView,
        displayRotation: Int,
        onSupportChanged: (Boolean, String?) -> Unit,
        onStreamStateChanged: (Boolean) -> Unit,
        onPrimaryCameraBound: (Camera) -> Unit,
        onNonConcurrencyError: (String, Boolean) -> Unit
    ): DualCameraBindResult = sessionMutex.withLock {
        releaseInternalLocked(awaitCamera2Close = true)
        activeCameraProvider = cameraProvider
        val mainExecutor = ContextCompat.getMainExecutor(host.appContext)

        // Tier 1 (Primary Path): CameraX ConcurrentCamera via availableConcurrentCameraInfos
        val concurrentPair = try {
            cameraProvider.availableConcurrentCameraInfos.firstOrNull { group ->
                val hasBack = group.any { it.lensFacing == CameraSelector.LENS_FACING_BACK }
                val hasFront = group.any { it.lensFacing == CameraSelector.LENS_FACING_FRONT }
                hasBack && hasFront
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Concurrent camera query failed: ${t.message}")
            null
        }

        if (concurrentPair != null) {
            val primaryCam = tryBindCameraXConcurrentPath(
                cameraProvider = cameraProvider,
                lifecycleOwner = lifecycleOwner,
                concurrentPair = concurrentPair,
                glView = glView,
                displayRotation = displayRotation,
                mainExecutor = mainExecutor
            )
            if (primaryCam != null) {
                onSupportChanged(true, null)
                onStreamStateChanged(true)
                onPrimaryCameraBound(primaryCam)
                return@withLock DualCameraBindResult(
                    primaryCamera = primaryCam,
                    isActive = true,
                    isDirectCamera2 = false
                )
            }
            Log.i(TAG, "CameraX ConcurrentCamera bind did not succeed; falling back to Direct Camera2 Dual-Session")
        } else {
            Log.i(TAG, "availableConcurrentCameraInfos is empty; entering Direct Camera2 Dual-Session fallback")
        }

        // Tier 2 (Fallback Path): Direct Camera2 Dual-Session via CameraManager.openCamera()
        val c2Started = tryBindDirectCamera2Fallback(
            cameraProvider = cameraProvider,
            glView = glView,
            displayRotation = displayRotation,
            onSupportChanged = onSupportChanged,
            onStreamStateChanged = onStreamStateChanged,
            onNonConcurrencyError = onNonConcurrencyError
        )
        return@withLock DualCameraBindResult(
            primaryCamera = null,
            isActive = c2Started,
            isDirectCamera2 = c2Started
        )
    }

    private suspend fun tryBindCameraXConcurrentPath(
        cameraProvider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        concurrentPair: List<CameraInfo>,
        glView: DualCaptureGLSurfaceView,
        displayRotation: Int,
        mainExecutor: Executor
    ): Camera? {
        val rearInfo = concurrentPair.first { it.lensFacing == CameraSelector.LENS_FACING_BACK }
        val frontInfo = concurrentPair.first { it.lensFacing == CameraSelector.LENS_FACING_FRONT }
        val rearId = extractCameraIdFromInfo(rearInfo)
        val frontId = extractCameraIdFromInfo(frontInfo)
        val rearSelector = buildSelector(CameraSelector.LENS_FACING_BACK, rearId)
        val frontSelector = buildSelector(CameraSelector.LENS_FACING_FRONT, frontId)

        val dual720pSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(1280, 720),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                )
            )
            .build()

        // Attempt 1A: Preview + ImageAnalysis at 1280x720 on both ConcurrentCamera configs
        try {
            val rearPreview = Preview.Builder()
                .setResolutionSelector(dual720pSelector)
                .setTargetRotation(displayRotation)
                .build()
            val frontPreview = Preview.Builder()
                .setResolutionSelector(dual720pSelector)
                .setTargetRotation(displayRotation)
                .build()

            val rearExec = Executors.newSingleThreadExecutor()
            val frontExec = Executors.newSingleThreadExecutor()
            val rearAnalysis = ImageAnalysis.Builder()
                .setResolutionSelector(dual720pSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build().apply {
                    setAnalyzer(rearExec) { imageProxy -> imageProxy.close() }
                }
            val frontAnalysis = ImageAnalysis.Builder()
                .setResolutionSelector(dual720pSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build().apply {
                    setAnalyzer(frontExec) { imageProxy -> imageProxy.close() }
                }

            rearPreview.setSurfaceProvider(glView.createRearSurfaceProvider(mainExecutor))
            frontPreview.setSurfaceProvider(glView.createFrontSurfaceProvider(mainExecutor))

            val rearConfig = ConcurrentCamera.SingleCameraConfig(
                rearSelector,
                UseCaseGroup.Builder()
                    .addUseCase(rearPreview)
                    .addUseCase(rearAnalysis)
                    .build(),
                lifecycleOwner
            )
            val frontConfig = ConcurrentCamera.SingleCameraConfig(
                frontSelector,
                UseCaseGroup.Builder()
                    .addUseCase(frontPreview)
                    .addUseCase(frontAnalysis)
                    .build(),
                lifecycleOwner
            )

            val concurrentCam = withContext(Dispatchers.Main) {
                cameraProvider.bindToLifecycle(listOf(rearConfig, frontConfig))
            }
            activeRearPreview = rearPreview
            activeFrontPreview = frontPreview
            activeRearAnalysis = rearAnalysis
            activeFrontAnalysis = frontAnalysis
            rearAnalysisExecutor = rearExec
            frontAnalysisExecutor = frontExec

            return concurrentCam.cameras.firstOrNull {
                it.cameraInfo.lensFacing == CameraSelector.LENS_FACING_BACK
            } ?: concurrentCam.cameras.firstOrNull()
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            Log.w(TAG, "CameraX ConcurrentCamera Preview+ImageAnalysis bind failed: ${err.message}")
            withContext(NonCancellable + Dispatchers.Main) {
                clearCameraXConcurrentStateLocked(cameraProvider)
            }
        }

        // Attempt 1B: Preview-only ConcurrentCamera at 1280x720 (for HALs with 1-stream concurrent limit)
        return try {
            val rearPreview = Preview.Builder()
                .setResolutionSelector(dual720pSelector)
                .setTargetRotation(displayRotation)
                .build()
            val frontPreview = Preview.Builder()
                .setResolutionSelector(dual720pSelector)
                .setTargetRotation(displayRotation)
                .build()

            rearPreview.setSurfaceProvider(glView.createRearSurfaceProvider(mainExecutor))
            frontPreview.setSurfaceProvider(glView.createFrontSurfaceProvider(mainExecutor))

            val rearConfig = ConcurrentCamera.SingleCameraConfig(
                rearSelector,
                UseCaseGroup.Builder().addUseCase(rearPreview).build(),
                lifecycleOwner
            )
            val frontConfig = ConcurrentCamera.SingleCameraConfig(
                frontSelector,
                UseCaseGroup.Builder().addUseCase(frontPreview).build(),
                lifecycleOwner
            )

            val concurrentCam = withContext(Dispatchers.Main) {
                cameraProvider.bindToLifecycle(listOf(rearConfig, frontConfig))
            }
            activeRearPreview = rearPreview
            activeFrontPreview = frontPreview
            concurrentCam.cameras.firstOrNull {
                it.cameraInfo.lensFacing == CameraSelector.LENS_FACING_BACK
            } ?: concurrentCam.cameras.firstOrNull()
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            Log.w(TAG, "CameraX ConcurrentCamera Preview-only bind failed: ${err.message}")
            withContext(NonCancellable + Dispatchers.Main) {
                clearCameraXConcurrentStateLocked(cameraProvider)
            }
            null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun tryBindDirectCamera2Fallback(
        cameraProvider: ProcessCameraProvider,
        glView: DualCaptureGLSurfaceView,
        displayRotation: Int,
        onSupportChanged: (Boolean, String?) -> Unit,
        onStreamStateChanged: (Boolean) -> Unit,
        onNonConcurrencyError: (String, Boolean) -> Unit
    ): Boolean {
        // Unbind CameraX so HAL releases all camera handles before direct Camera2 open
        withContext(Dispatchers.Main) {
            try {
                cameraProvider.unbindAll()
            } catch (_: Throwable) {}
        }

        if (ContextCompat.checkSelfPermission(
                host.appContext,
                Manifest.permission.CAMERA
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }

        val cameraManager = host.appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        if (cameraManager == null) {
            onNonConcurrencyError("Camera service unavailable", false)
            onStreamStateChanged(false)
            return false
        }

        val rearId = findMainCameraId(cameraManager, CameraCharacteristics.LENS_FACING_BACK)
        val frontId = findMainCameraId(cameraManager, CameraCharacteristics.LENS_FACING_FRONT)
        if (rearId == null || frontId == null) {
            onSupportChanged(false, host.appContext.getString(R.string.dual_unsupported_body))
            onStreamStateChanged(false)
            return false
        }

        val rearChars = try {
            cameraManager.getCameraCharacteristics(rearId)
        } catch (t: Throwable) {
            onNonConcurrencyError("Unable to inspect rear camera: ${t.message}", false)
            onStreamStateChanged(false)
            return false
        }
        val frontChars = try {
            cameraManager.getCameraCharacteristics(frontId)
        } catch (t: Throwable) {
            onNonConcurrencyError("Unable to inspect front camera: ${t.message}", false)
            onStreamStateChanged(false)
            return false
        }

        val rearSizes = extractSurfaceTextureSizes(rearChars)
        val frontSizes = extractSurfaceTextureSizes(frontChars)
        var rearSize = chooseLightweightDualPreviewSize(rearSizes, preferCompact = false)
        var frontSize = chooseLightweightDualPreviewSize(frontSizes, preferCompact = false)
        val rearRotDeg = computeRelativeRotation(rearChars, displayRotation)
        val frontRotDeg = computeRelativeRotation(frontChars, displayRotation)

        val handlerThread = HandlerThread("StuDO-DualCamera2").apply { start() }
        val cameraHandler = Handler(handlerThread.looper)

        var rearDevice: CameraDevice? = null
        var rearClosed: CompletableDeferred<Unit>? = null
        var frontDevice: CameraDevice? = null
        var frontClosed: CompletableDeferred<Unit>? = null

        try {
            // Open first camera (Rear Main)
            val rearResult = openCamera2Device(
                cameraManager = cameraManager,
                cameraId = rearId,
                handler = cameraHandler,
                retryOnBusy = true,
                onUnexpectedSessionLoss = { isConcurrencyErr, msg ->
                    handleUnexpectedCamera2Loss(isConcurrencyErr, msg, onSupportChanged, onNonConcurrencyError, onStreamStateChanged)
                }
            )
            when (rearResult) {
                is Camera2OpenResult.Opened -> {
                    rearDevice = rearResult.device
                    rearClosed = rearResult.closedDeferred
                }
                is Camera2OpenResult.ConcurrencyFailure -> {
                    quitThreadQuietly(handlerThread)
                    onSupportChanged(false, host.appContext.getString(R.string.dual_unsupported_body))
                    onStreamStateChanged(false)
                    return false
                }
                is Camera2OpenResult.OtherFailure -> {
                    quitThreadQuietly(handlerThread)
                    onNonConcurrencyError(rearResult.message, false)
                    onStreamStateChanged(false)
                    return false
                }
            }

            // Open second camera (Front Selfie) while rear is held open
            val frontResult = openCamera2Device(
                cameraManager = cameraManager,
                cameraId = frontId,
                handler = cameraHandler,
                retryOnBusy = false,
                onUnexpectedSessionLoss = { isConcurrencyErr, msg ->
                    handleUnexpectedCamera2Loss(isConcurrencyErr, msg, onSupportChanged, onNonConcurrencyError, onStreamStateChanged)
                }
            )
            when (frontResult) {
                is Camera2OpenResult.Opened -> {
                    frontDevice = frontResult.device
                    frontClosed = frontResult.closedDeferred
                }
                is Camera2OpenResult.ConcurrencyFailure -> {
                    // Only show Dual Capture unsupported card when opening second camera fails with
                    // ERROR_MAX_CAMERAS_IN_USE or ERROR_CAMERA_IN_USE
                    closeDeviceAndAwait(rearDevice, rearClosed)
                    quitThreadQuietly(handlerThread)
                    onSupportChanged(false, host.appContext.getString(R.string.dual_unsupported_body))
                    onStreamStateChanged(false)
                    return false
                }
                is Camera2OpenResult.OtherFailure -> {
                    closeDeviceAndAwait(rearDevice, rearClosed)
                    quitThreadQuietly(handlerThread)
                    onNonConcurrencyError(frontResult.message, false)
                    onStreamStateChanged(false)
                    return false
                }
            }

            // Acquire GL surfaces & configure CaptureSessions (with 960x720/compact fallback if ISP bandwidth rejects 1280x720)
            var (rearSurface, frontSurface) = glView.acquireDirectCameraSurfaces(
                rearSize = rearSize,
                rearRotationDeg = rearRotDeg,
                frontSize = frontSize,
                frontRotationDeg = frontRotDeg
            )

            var rearSession = createPreviewCaptureSession(rearDevice, rearChars, rearSurface, cameraHandler)
            var frontSession = if (rearSession != null) {
                createPreviewCaptureSession(frontDevice, frontChars, frontSurface, cameraHandler)
            } else {
                null
            }

            if (rearSession == null || frontSession == null) {
                try { rearSession?.close() } catch (_: Throwable) {}
                try { frontSession?.close() } catch (_: Throwable) {}

                val compactRear = chooseLightweightDualPreviewSize(rearSizes, preferCompact = true)
                val compactFront = chooseLightweightDualPreviewSize(frontSizes, preferCompact = true)
                if (compactRear != rearSize || compactFront != frontSize) {
                    Log.w(
                        TAG,
                        "Retrying Camera2 Dual-Session with compact surfaces rear=${compactRear.width}x${compactRear.height}, front=${compactFront.width}x${compactFront.height}"
                    )
                    rearSize = compactRear
                    frontSize = compactFront
                    val pair = glView.acquireDirectCameraSurfaces(
                        rearSize = rearSize,
                        rearRotationDeg = rearRotDeg,
                        frontSize = frontSize,
                        frontRotationDeg = frontRotDeg
                    )
                    rearSurface = pair.first
                    frontSurface = pair.second
                    rearSession = createPreviewCaptureSession(rearDevice, rearChars, rearSurface, cameraHandler)
                    frontSession = if (rearSession != null) {
                        createPreviewCaptureSession(frontDevice, frontChars, frontSurface, cameraHandler)
                    } else {
                        null
                    }
                }
            }

            if (rearSession == null || frontSession == null) {
                try { rearSession?.close() } catch (_: Throwable) {}
                try { frontSession?.close() } catch (_: Throwable) {}
                closeDeviceAndAwait(frontDevice, frontClosed)
                closeDeviceAndAwait(rearDevice, rearClosed)
                quitThreadQuietly(handlerThread)
                onSupportChanged(false, host.appContext.getString(R.string.dual_unsupported_body))
                onStreamStateChanged(false)
                return false
            }

            camera2Session = ActiveCamera2DualSession(
                rearDevice = rearDevice,
                frontDevice = frontDevice,
                rearClosedDeferred = rearClosed!!,
                frontClosedDeferred = frontClosed!!,
                rearSession = rearSession,
                frontSession = frontSession,
                rearCharacteristics = rearChars,
                frontCharacteristics = frontChars,
                rearSurface = rearSurface,
                frontSurface = frontSurface,
                handler = cameraHandler,
                handlerThread = handlerThread
            )

            Log.i(
                TAG,
                "Direct Camera2 Dual-Session active (rear=$rearId ${rearSize.width}x${rearSize.height}, front=$frontId ${frontSize.width}x${frontSize.height})"
            )
            onSupportChanged(true, null)
            onStreamStateChanged(true)
            return true
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                closeDeviceAndAwait(frontDevice, frontClosed)
                closeDeviceAndAwait(rearDevice, rearClosed)
                quitThreadQuietly(handlerThread)
            }
            throw ce
        } catch (t: Throwable) {
            Log.e(TAG, "Direct Camera2 Dual-Session failed unexpectedly", t)
            withContext(NonCancellable) {
                closeDeviceAndAwait(frontDevice, frontClosed)
                closeDeviceAndAwait(rearDevice, rearClosed)
                quitThreadQuietly(handlerThread)
            }
            onNonConcurrencyError("Unable to open Dual Capture: ${t.localizedMessage ?: "camera error"}", false)
            onStreamStateChanged(false)
            return false
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun openCamera2Device(
        cameraManager: CameraManager,
        cameraId: String,
        handler: Handler,
        retryOnBusy: Boolean,
        onUnexpectedSessionLoss: (isConcurrencyError: Boolean, message: String) -> Unit
    ): Camera2OpenResult {
        var attempts = 0
        while (true) {
            attempts++
            val result = openCamera2DeviceOnce(
                cameraManager = cameraManager,
                cameraId = cameraId,
                handler = handler,
                onUnexpectedSessionLoss = onUnexpectedSessionLoss
            )
            if (result is Camera2OpenResult.ConcurrencyFailure && retryOnBusy && attempts == 1) {
                delay(200L)
                continue
            }
            return result
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun openCamera2DeviceOnce(
        cameraManager: CameraManager,
        cameraId: String,
        handler: Handler,
        onUnexpectedSessionLoss: (isConcurrencyError: Boolean, message: String) -> Unit
    ): Camera2OpenResult = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val openFinished = AtomicBoolean(false)
        val closedDeferred = CompletableDeferred<Unit>()
        var openedDevice: CameraDevice? = null

        val callback = object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                openedDevice = camera
                if (openFinished.compareAndSet(false, true)) {
                    if (cont.isActive) {
                        cont.resume(Camera2OpenResult.Opened(camera, closedDeferred))
                    } else {
                        try { camera.close() } catch (_: Throwable) {}
                    }
                }
            }

            override fun onDisconnected(camera: CameraDevice) {
                try { camera.close() } catch (_: Throwable) {}
                if (openFinished.compareAndSet(false, true)) {
                    if (cont.isActive) {
                        cont.resume(Camera2OpenResult.OtherFailure("Camera $cameraId disconnected"))
                    }
                } else {
                    val active = camera2Session
                    if (active != null && !active.isClosing.get()) {
                        onUnexpectedSessionLoss(false, "Dual Capture interrupted by another camera client")
                    }
                }
            }

            override fun onError(camera: CameraDevice, error: Int) {
                try { camera.close() } catch (_: Throwable) {}
                val isConcurrency = isStateCallbackConcurrencyError(error)
                if (openFinished.compareAndSet(false, true)) {
                    if (cont.isActive) {
                        val res = if (isConcurrency) {
                            Camera2OpenResult.ConcurrencyFailure(error)
                        } else {
                            Camera2OpenResult.OtherFailure("Camera $cameraId open failed (error $error)")
                        }
                        cont.resume(res)
                    }
                } else {
                    val active = camera2Session
                    if (active != null && !active.isClosing.get()) {
                        onUnexpectedSessionLoss(
                            isConcurrency,
                            if (isConcurrency) {
                                host.appContext.getString(R.string.dual_unsupported_body)
                            } else {
                                "Dual Capture camera error ($error)"
                            }
                        )
                    }
                }
            }

            override fun onClosed(camera: CameraDevice) {
                closedDeferred.complete(Unit)
            }
        }

        cont.invokeOnCancellation {
            openFinished.set(true)
            try { openedDevice?.close() } catch (_: Throwable) {}
        }

        try {
            cameraManager.openCamera(cameraId, callback, handler)
        } catch (cae: CameraAccessException) {
            if (openFinished.compareAndSet(false, true)) {
                val res = if (isCameraAccessConcurrencyException(cae)) {
                    Camera2OpenResult.ConcurrencyFailure(cae.reason, cae)
                } else {
                    Camera2OpenResult.OtherFailure(
                        cae.localizedMessage ?: "Camera $cameraId access failed (${cae.reason})",
                        cae
                    )
                }
                if (cont.isActive) cont.resume(res)
            }
        } catch (se: SecurityException) {
            if (openFinished.compareAndSet(false, true)) {
                if (cont.isActive) {
                    cont.resume(Camera2OpenResult.OtherFailure("Camera permission required", se))
                }
            }
        } catch (t: Throwable) {
            if (openFinished.compareAndSet(false, true)) {
                if (cont.isActive) {
                    cont.resume(
                        Camera2OpenResult.OtherFailure(
                            t.localizedMessage ?: "Failed opening camera $cameraId",
                            t
                        )
                    )
                }
            }
        }
    }

    private suspend fun createPreviewCaptureSession(
        device: CameraDevice,
        characteristics: CameraCharacteristics,
        surface: Surface,
        handler: Handler
    ): CameraCaptureSession? = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val finished = AtomicBoolean(false)
        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (!finished.compareAndSet(false, true)) {
                    try { session.close() } catch (_: Throwable) {}
                    return
                }
                try {
                    val reqBuilder = buildPreviewRequestBuilder(device, characteristics, surface)
                    session.setRepeatingRequest(reqBuilder.build(), null, handler)
                    if (cont.isActive) {
                        cont.resume(session)
                    } else {
                        try { session.close() } catch (_: Throwable) {}
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed starting repeating preview on Camera2 ${device.id}: ${t.message}")
                    try { session.close() } catch (_: Throwable) {}
                    if (cont.isActive) cont.resume(null)
                }
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                Log.w(TAG, "CameraCaptureSession onConfigureFailed for camera ${device.id}")
                try { session.close() } catch (_: Throwable) {}
                if (finished.compareAndSet(false, true) && cont.isActive) {
                    cont.resume(null)
                }
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val exec = Executor { runnable -> handler.post(runnable) }
                val config = SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    listOf(OutputConfiguration(surface)),
                    exec,
                    callback
                )
                device.createCaptureSession(config)
            } else {
                @Suppress("DEPRECATION")
                device.createCaptureSession(listOf(surface), callback, handler)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "createCaptureSession threw for camera ${device.id}: ${t.message}")
            if (finished.compareAndSet(false, true) && cont.isActive) {
                cont.resume(null)
            }
        }
    }

    private fun buildPreviewRequestBuilder(
        device: CameraDevice,
        characteristics: CameraCharacteristics,
        surface: Surface,
        zoomRatio: Float = 1.0f
    ): CaptureRequest.Builder {
        return device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(surface)
            set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
            set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
            val afModes = characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
            val preferredAf = when {
                afModes == null -> CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                afModes.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO) ->
                    CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                afModes.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE) ->
                    CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                afModes.contains(CameraMetadata.CONTROL_AF_MODE_AUTO) ->
                    CameraMetadata.CONTROL_AF_MODE_AUTO
                else -> CameraMetadata.CONTROL_AF_MODE_OFF
            }
            set(CaptureRequest.CONTROL_AF_MODE, preferredAf)
            applyZoomToRequestBuilder(this, characteristics, zoomRatio)
        }
    }

    private fun applyZoomToRequestBuilder(
        builder: CaptureRequest.Builder,
        characteristics: CameraCharacteristics,
        zoomRatio: Float
    ) {
        val clampedZoom = zoomRatio.coerceAtLeast(1.0f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val range = characteristics.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (range != null) {
                builder.set(
                    CaptureRequest.CONTROL_ZOOM_RATIO,
                    clampedZoom.coerceIn(range.lower, range.upper)
                )
                return
            }
        }
        val activeArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val maxDigital = (characteristics.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1.0f)
            .coerceAtLeast(1.0f)
        val effZoom = clampedZoom.coerceIn(1.0f, maxDigital)
        if (effZoom <= 1.001f) {
            builder.set(CaptureRequest.SCALER_CROP_REGION, activeArray)
        } else {
            val cropW = (activeArray.width() / effZoom).roundToInt().coerceAtLeast(1)
            val cropH = (activeArray.height() / effZoom).roundToInt().coerceAtLeast(1)
            val left = activeArray.left + (activeArray.width() - cropW) / 2
            val top = activeArray.top + (activeArray.height() - cropH) / 2
            builder.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + cropW, top + cropH))
        }
    }

    fun setFallbackRearZoomRatio(zoomRatio: Float) {
        val session = camera2Session ?: return
        if (session.isClosing.get()) return
        session.handler.post {
            if (session.isClosing.get()) return@post
            try {
                val builder = buildPreviewRequestBuilder(
                    device = session.rearDevice,
                    characteristics = session.rearCharacteristics,
                    surface = session.rearSurface,
                    zoomRatio = zoomRatio
                )
                session.rearSession.setRepeatingRequest(builder.build(), null, session.handler)
            } catch (_: Throwable) {}
        }
    }

    private fun handleUnexpectedCamera2Loss(
        isConcurrencyError: Boolean,
        message: String,
        onSupportChanged: (Boolean, String?) -> Unit,
        onNonConcurrencyError: (String, Boolean) -> Unit,
        onStreamStateChanged: (Boolean) -> Unit
    ) {
        host.scope.launch(Dispatchers.Main) {
            releaseDualSession()
            onStreamStateChanged(false)
            if (isConcurrencyError) {
                onSupportChanged(false, host.appContext.getString(R.string.dual_unsupported_body))
            } else {
                onNonConcurrencyError(message, false)
            }
        }
    }

    suspend fun releaseDualSession() = sessionMutex.withLock {
        releaseInternalLocked(awaitCamera2Close = true)
    }

    fun releaseDualSessionImmediate() {
        val c2 = camera2Session
        camera2Session = null
        if (c2 != null) {
            c2.isClosing.set(true)
            try { c2.rearSession.close() } catch (_: Throwable) {}
            try { c2.frontSession.close() } catch (_: Throwable) {}
            try { c2.rearDevice.close() } catch (_: Throwable) {}
            try { c2.frontDevice.close() } catch (_: Throwable) {}
            quitThreadQuietly(c2.handlerThread)
        }
        clearCameraXConcurrentStateLocked(activeCameraProvider)
        activeCameraProvider = null
    }

    private suspend fun releaseInternalLocked(awaitCamera2Close: Boolean) {
        val c2 = camera2Session
        camera2Session = null
        if (c2 != null) {
            c2.isClosing.set(true)
            try { c2.rearSession.close() } catch (_: Throwable) {}
            try { c2.frontSession.close() } catch (_: Throwable) {}
            if (awaitCamera2Close) {
                closeDeviceAndAwait(c2.frontDevice, c2.frontClosedDeferred)
                closeDeviceAndAwait(c2.rearDevice, c2.rearClosedDeferred)
            } else {
                try { c2.frontDevice.close() } catch (_: Throwable) {}
                try { c2.rearDevice.close() } catch (_: Throwable) {}
            }
            quitThreadQuietly(c2.handlerThread)
        }
        withContext(NonCancellable + Dispatchers.Main) {
            clearCameraXConcurrentStateLocked(activeCameraProvider)
        }
    }

    private fun clearCameraXConcurrentStateLocked(provider: ProcessCameraProvider?) {
        try { activeRearAnalysis?.clearAnalyzer() } catch (_: Throwable) {}
        try { activeFrontAnalysis?.clearAnalyzer() } catch (_: Throwable) {}
        try { rearAnalysisExecutor?.shutdownNow() } catch (_: Throwable) {}
        try { frontAnalysisExecutor?.shutdownNow() } catch (_: Throwable) {}
        rearAnalysisExecutor = null
        frontAnalysisExecutor = null

        try { activeRearPreview?.setSurfaceProvider(null) } catch (_: Throwable) {}
        try { activeFrontPreview?.setSurfaceProvider(null) } catch (_: Throwable) {}

        val toUnbind = listOfNotNull(
            activeRearPreview,
            activeFrontPreview,
            activeRearAnalysis,
            activeFrontAnalysis
        )
        if (provider != null && toUnbind.isNotEmpty()) {
            try {
                provider.unbind(*toUnbind.toTypedArray())
            } catch (_: Throwable) {
                try { provider.unbindAll() } catch (_: Throwable) {}
            }
        }
        activeRearPreview = null
        activeFrontPreview = null
        activeRearAnalysis = null
        activeFrontAnalysis = null
    }

    private suspend fun closeDeviceAndAwait(
        device: CameraDevice?,
        closedDeferred: CompletableDeferred<Unit>?
    ) {
        if (device == null) return
        try {
            device.close()
        } catch (_: Throwable) {
            return
        }
        if (closedDeferred != null) {
            withTimeoutOrNull(600L) {
                closedDeferred.await()
            }
        }
    }

    private fun quitThreadQuietly(thread: HandlerThread?) {
        if (thread == null) return
        try {
            thread.quitSafely()
        } catch (_: Throwable) {
            try { thread.quit() } catch (_: Throwable) {}
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun extractCameraIdFromInfo(cameraInfo: CameraInfo): String? {
        return try {
            Camera2CameraInfo.from(cameraInfo).cameraId
        } catch (_: Throwable) {
            null
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun buildSelector(lensFacing: Int, selectedCameraId: String?): CameraSelector {
        val builder = CameraSelector.Builder().requireLensFacing(lensFacing)
        if (!selectedCameraId.isNullOrBlank()) {
            builder.addCameraFilter { infos ->
                val matched = infos.filter { info ->
                    try {
                        Camera2CameraInfo.from(info).cameraId == selectedCameraId
                    } catch (_: Throwable) {
                        false
                    }
                }
                matched.ifEmpty { infos }
            }
        }
        return builder.build()
    }

    private fun findMainCameraId(cameraManager: CameraManager, targetFacing: Int): String? {
        return try {
            val ids = cameraManager.cameraIdList
            var fallbackMatch: String? = null
            for (id in ids) {
                val chars = try {
                    cameraManager.getCameraCharacteristics(id)
                } catch (_: Throwable) {
                    continue
                }
                if (chars.get(CameraCharacteristics.LENS_FACING) != targetFacing) continue
                if (fallbackMatch == null) fallbackMatch = id
                val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                val isBackwardCompatible = caps == null ||
                    caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE)
                val hasSurfaceOutputs = extractSurfaceTextureSizes(chars).isNotEmpty()
                if (isBackwardCompatible && hasSurfaceOutputs) {
                    return id
                }
            }
            fallbackMatch
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractSurfaceTextureSizes(chars: CameraCharacteristics): List<Size> {
        return try {
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return emptyList()
            map.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    companion object {
        private const val TAG = "DualCameraSession"

        internal fun isCameraAccessConcurrencyException(exception: CameraAccessException): Boolean {
            return exception.reason == CameraAccessException.MAX_CAMERAS_IN_USE ||
                exception.reason == CameraAccessException.CAMERA_IN_USE
        }

        internal fun isStateCallbackConcurrencyError(errorCode: Int): Boolean {
            return errorCode == CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE ||
                errorCode == CameraDevice.StateCallback.ERROR_CAMERA_IN_USE
        }

        internal fun computeRelativeRotation(
            characteristics: CameraCharacteristics,
            displayRotation: Int
        ): Int {
            val sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
            val displayDegrees = when (displayRotation) {
                Surface.ROTATION_0 -> 0
                Surface.ROTATION_90 -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }
            val isFront = characteristics.get(CameraCharacteristics.LENS_FACING) ==
                CameraCharacteristics.LENS_FACING_FRONT
            return if (isFront) {
                (sensorOrientation + displayDegrees) % 360
            } else {
                (sensorOrientation - displayDegrees + 360) % 360
            }
        }

        /**
         * Selects a lightweight preview size (`1280x720` or `960x720`, or closest supported size
         * within 1280x960) so the ISP has plenty of bandwidth to stream front and rear sensors
         * simultaneously.
         */
        internal fun chooseLightweightDualPreviewSize(
            availableSizes: List<Size>,
            preferCompact: Boolean = false
        ): Size {
            if (availableSizes.isEmpty()) {
                return if (preferCompact) Size(960, 720) else Size(1280, 720)
            }
            val preferredOrder = if (preferCompact) {
                listOf(Size(960, 720), Size(640, 480), Size(1280, 720))
            } else {
                listOf(Size(1280, 720), Size(960, 720), Size(1280, 960), Size(640, 480))
            }
            for (target in preferredOrder) {
                availableSizes.firstOrNull { it.width == target.width && it.height == target.height }
                    ?.let { return it }
            }

            val maxLong = if (preferCompact) 960 else 1280
            val maxShort = if (preferCompact) 720 else 960
            val targetArea = if (preferCompact) 960 * 720 else 1280 * 720

            val lightweightCandidates = availableSizes.filter { size ->
                val longEdge = max(size.width, size.height)
                val shortEdge = min(size.width, size.height)
                longEdge in 640..maxLong && shortEdge in 480..maxShort
            }
            if (lightweightCandidates.isNotEmpty()) {
                return lightweightCandidates.minByOrNull { size ->
                    abs((size.width * size.height) - targetArea)
                } ?: lightweightCandidates.first()
            }

            val smallestAboveVga = availableSizes
                .filter { min(it.width, it.height) >= 480 }
                .minByOrNull { it.width * it.height }
            return smallestAboveVga ?: availableSizes.minByOrNull { it.width * it.height } ?: Size(1280, 720)
        }
    }
}

class DualCaptureModeController(
    private val host: ModeControllerHost,
    override val mode: CameraMode,
    private val sessionCoordinator: DualCameraSessionCoordinator = DualCameraSessionCoordinator(host)
) : CameraModeController {

    @Volatile
    private var activeRecorder: GlVideoRecorder? = null

    private var timerJob: Job? = null
    private var tempVideoFile: File? = null
    private var activeMediaCaptureManager: MediaCaptureManager? = null

    val isDirectCamera2Active: Boolean
        get() = sessionCoordinator.isDirectCamera2Active

    fun attachGlView(view: DualCaptureGLSurfaceView?) {
        sessionCoordinator.glSurfaceView = view
    }

    suspend fun bindDualCameraSession(
        cameraProvider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        glView: DualCaptureGLSurfaceView,
        displayRotation: Int,
        onSupportChanged: (Boolean, String?) -> Unit,
        onStreamStateChanged: (Boolean) -> Unit,
        onPrimaryCameraBound: (Camera) -> Unit,
        onNonConcurrencyError: (String, Boolean) -> Unit
    ): DualCameraBindResult {
        sessionCoordinator.glSurfaceView = glView
        return sessionCoordinator.bindDualCameraSession(
            cameraProvider = cameraProvider,
            lifecycleOwner = lifecycleOwner,
            glView = glView,
            displayRotation = displayRotation,
            onSupportChanged = onSupportChanged,
            onStreamStateChanged = onStreamStateChanged,
            onPrimaryCameraBound = onPrimaryCameraBound,
            onNonConcurrencyError = onNonConcurrencyError
        )
    }

    suspend fun releaseDualSession() {
        sessionCoordinator.releaseDualSession()
    }

    fun releaseDualSessionImmediate() {
        sessionCoordinator.releaseDualSessionImmediate()
    }

    fun setFallbackRearZoomRatio(zoomRatio: Float) {
        sessionCoordinator.setFallbackRearZoomRatio(zoomRatio)
    }

    override fun bindUseCases(context: CameraBindContext) {
        host.clearProSettingsFromCamera()
    }

    override fun onShutterClick(context: CameraCaptureContext) {
        val state = host.currentUiState
        if (!state.isDualCameraSupported) {
            host.showUserMessage(
                state.dualCameraUnsupportedMessage
                    ?: host.appContext.getString(R.string.dual_unsupported_body)
            )
            return
        }
        if (state.isDualCaptureEncoding) return

        val glView = sessionCoordinator.glSurfaceView
        if (glView == null) {
            host.showUserMessage("Dual camera viewfinder is initializing")
            return
        }

        if (mode == CameraMode.DUAL_VIDEO) {
            if (state.isRecordingVideo) {
                stopAndFinalizeDualVideo(context.mediaCaptureManager, glView)
            } else {
                startDualVideo(context.mediaCaptureManager, glView)
            }
        } else {
            captureDualPhoto(context.mediaCaptureManager, glView)
        }
    }

    override fun onShutterRelease() = Unit

    fun pauseOrResumeRecording() {
        val state = host.currentUiState
        if (!state.isRecordingVideo || mode != CameraMode.DUAL_VIDEO) return
        val nextPaused = !state.isRecordingPaused
        activeRecorder?.setPaused(nextPaused)
        host.triggerHaptic()
        host.updateUiState { it.copy(isRecordingPaused = nextPaused) }
    }

    fun updateAudioMuted(muted: Boolean) {
        activeRecorder?.isAudioMuted = muted
    }

    override fun release() {
        cancelRecordingWithoutSaving()
    }

    fun hasActiveRecording(): Boolean =
        mode == CameraMode.DUAL_VIDEO && (host.currentUiState.isRecordingVideo || activeRecorder != null)

    fun gracefulStopAndSave(mediaCaptureManager: MediaCaptureManager): Boolean {
        if (!hasActiveRecording() || host.currentUiState.isDualCaptureEncoding) return false
        val glView = sessionCoordinator.glSurfaceView ?: return false
        stopAndFinalizeDualVideo(mediaCaptureManager, glView)
        return true
    }

    private fun captureDualPhoto(
        mediaCaptureManager: MediaCaptureManager,
        glView: DualCaptureGLSurfaceView
    ) {
        val state = host.currentUiState
        if (state.isCapturing) return
        if (!mediaCaptureManager.hasSufficientStorage()) {
            host.showUserMessage("Insufficient storage space")
            return
        }

        host.triggerHaptic()
        host.playShutterSound()
        host.updateUiState {
            it.copy(
                isCapturing = true,
                shutterFlashTrigger = System.currentTimeMillis()
            )
        }

        val fullScreenAspect = if (state.fullScreenAspectRatio > 0f) state.fullScreenAspectRatio else 9f / 20f
        val saveToken = com.example.data.AppCaptureSaveCoordinator.beginExternalSave()
        glView.captureCompositeBitmap(
            aspectRatio = state.aspectRatio,
            fullScreenAspectRatio = fullScreenAspect
        ) { compositeBitmap ->
            if (compositeBitmap == null) {
                com.example.data.AppCaptureSaveCoordinator.completeExternalSave(saveToken)
                host.scope.launch(Dispatchers.Main) {
                    host.updateUiState { it.copy(isCapturing = false) }
                    host.showUserMessage("Unable to capture dual frame")
                }
                return@captureCompositeBitmap
            }

            com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave(
                label = "dual_photo",
                onFinished = { com.example.data.AppCaptureSaveCoordinator.completeExternalSave(saveToken) }
            ) {
                var finalBitmap: Bitmap = compositeBitmap
                var savedUri: android.net.Uri? = null
                val displayName = "StuDO_DUAL_${System.currentTimeMillis()}.jpg"
                try {
                    val wmConfig = host.currentUiState.watermarkConfig
                    if (wmConfig.isEnabled) {
                        val dateText = SimpleDateFormat("yyyy.MM.dd  HH:mm", Locale.US).format(Date())
                        val meta = RealCameraMetadata(
                            dateTimeFormatted = dateText,
                            deviceModel = Build.MODEL,
                            lensInfo = if (host.currentUiState.isDualCameraSwapped) "FRONT + REAR" else "REAR + FRONT",
                            resolutionText = "${compositeBitmap.width}×${compositeBitmap.height}"
                        )
                        finalBitmap = WatermarkPainter.applyWatermark(
                            source = compositeBitmap,
                            config = wmConfig,
                            metadata = meta,
                            context = host.appContext,
                            recycleSource = false
                        )
                    }

                    savedUri = withContext(Dispatchers.IO) {
                        mediaCaptureManager.saveBitmapToGallery(
                            bitmap = finalBitmap,
                            filenamePrefix = "StuDO_DUAL_",
                            quality = 96
                        )
                    }
                    if (savedUri != null) {
                        com.example.data.AppCaptureSaveCoordinator.notifyMediaCommitted(
                            uri = savedUri,
                            isVideo = false,
                            displayName = displayName,
                            width = finalBitmap.width,
                            height = finalBitmap.height,
                            message = host.appContext.getString(R.string.dual_photo_saved)
                        )
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Dual photo save failed", t)
                } finally {
                    if (finalBitmap !== compositeBitmap && !finalBitmap.isRecycled) {
                        finalBitmap.recycle()
                    }
                    if (!compositeBitmap.isRecycled) {
                        compositeBitmap.recycle()
                    }
                }

                withContext(Dispatchers.Main) {
                    host.updateUiState { it.copy(isCapturing = false) }
                    if (savedUri != null) {
                        host.onExternalMediaSaved(
                            uri = savedUri,
                            isVideo = false,
                            displayName = displayName,
                            message = host.appContext.getString(R.string.dual_photo_saved)
                        )
                    } else {
                        host.showUserMessage("Failed to save Dual Capture photo")
                    }
                }
            }
        }
    }

    private fun startDualVideo(
        mediaCaptureManager: MediaCaptureManager,
        glView: DualCaptureGLSurfaceView
    ) {
        if (!mediaCaptureManager.hasSufficientStorage()) {
            host.showUserMessage("Insufficient storage space for video")
            return
        }
        val state = host.currentUiState
        activeMediaCaptureManager = mediaCaptureManager
        host.triggerHaptic()
        host.playShutterSound()

        val (vw, vh) = glView.currentViewportDimensions()
        val aspect = vw.toFloat() / vh.toFloat().coerceAtLeast(1f)
        val recW = 1080
        val recH = ((recW / aspect) / 16f).roundToInt() * 16

        val tempDir = File(host.appContext.cacheDir, "dual_vid_tmp").apply { mkdirs() }
        val file = File(tempDir, "dual_${System.currentTimeMillis()}.mp4")
        tempVideoFile = file

        val recorder = GlVideoRecorder(
            context = host.appContext,
            outputFile = file,
            rawWidth = recW,
            rawHeight = recH.coerceIn(720, 1920),
            fps = 30,
            initialAudioEnabled = state.isAudioEnabled,
            onError = { msg ->
                host.scope.launch(Dispatchers.Main) {
                    host.showUserMessage(msg)
                }
            }
        )

        if (!glView.startVideoRecording(recorder)) {
            tempVideoFile?.delete()
            tempVideoFile = null
            host.showUserMessage("Could not start Dual Video encoder")
            return
        }

        activeRecorder = recorder
        host.updateUiState {
            it.copy(
                isRecordingVideo = true,
                isRecordingPaused = false,
                recordingDurationSeconds = 0L,
                isDualCaptureEncoding = false
            )
        }

        timerJob?.cancel()
        timerJob = host.scope.launch {
            while (isActive && host.currentUiState.isRecordingVideo) {
                delay(1000L)
                val cur = host.currentUiState
                if (cur.isRecordingVideo && !cur.isRecordingPaused) {
                    host.updateUiState {
                        it.copy(recordingDurationSeconds = it.recordingDurationSeconds + 1L)
                    }
                }
            }
        }
    }

    private fun stopAndFinalizeDualVideo(
        mediaCaptureManager: MediaCaptureManager,
        glView: DualCaptureGLSurfaceView
    ) {
        timerJob?.cancel()
        timerJob = null
        activeRecorder = null
        host.triggerHaptic()
        host.playShutterSound()

        val manager = activeMediaCaptureManager ?: mediaCaptureManager
        host.updateUiState {
            it.copy(
                isRecordingVideo = false,
                isRecordingPaused = false,
                recordingDurationSeconds = 0L,
                isDualCaptureEncoding = true
            )
        }

        val fallbackTemp = tempVideoFile
        tempVideoFile = null
        val saveToken = com.example.data.AppCaptureSaveCoordinator.beginExternalSave()

        glView.stopVideoRecording { recorded ->
            val fileToSave = recorded?.file ?: fallbackTemp
            val displayName = "StuDO_DUAL_${System.currentTimeMillis()}.mp4"

            com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave(
                label = "dual_video",
                onFinished = { com.example.data.AppCaptureSaveCoordinator.completeExternalSave(saveToken) }
            ) {
                var savedUri: android.net.Uri? = null
                try {
                    if (recorded != null && recorded.file.exists() && recorded.file.length() > 0L) {
                        savedUri = manager.saveVideoFileToGallery(
                            sourceFile = recorded.file,
                            filenamePrefix = "StuDO_DUAL_",
                            durationMs = recorded.durationMs,
                            width = recorded.width,
                            height = recorded.height
                        )
                        if (savedUri != null) {
                            com.example.data.AppCaptureSaveCoordinator.notifyMediaCommitted(
                                uri = savedUri,
                                isVideo = true,
                                displayName = displayName,
                                width = recorded.width,
                                height = recorded.height,
                                message = host.appContext.getString(R.string.dual_video_saved)
                            )
                        }
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Failed saving Dual Video MP4", t)
                } finally {
                    try { fileToSave?.delete() } catch (_: Throwable) {}
                }

                withContext(Dispatchers.Main) {
                    host.updateUiState {
                        it.copy(
                            isRecordingVideo = false,
                            isRecordingPaused = false,
                            recordingDurationSeconds = 0L,
                            isDualCaptureEncoding = false
                        )
                    }
                    if (savedUri != null) {
                        host.onExternalMediaSaved(
                            uri = savedUri,
                            isVideo = true,
                            displayName = displayName,
                            message = host.appContext.getString(R.string.dual_video_saved)
                        )
                    } else {
                        host.showUserMessage("Dual Capture video cancelled (no frames recorded)")
                    }
                }
            }
        }
    }

    private fun cancelRecordingWithoutSaving() {
        timerJob?.cancel()
        timerJob = null
        val rec = activeRecorder
        val orphanedTemp = tempVideoFile
        activeRecorder = null
        tempVideoFile = null
        if (rec != null || orphanedTemp != null) {
            sessionCoordinator.glSurfaceView?.cancelVideoRecording() ?: rec?.cancelAndDelete()
            try { orphanedTemp?.delete() } catch (_: Throwable) {}
            host.updateUiState {
                it.copy(
                    isRecordingVideo = false,
                    isRecordingPaused = false,
                    recordingDurationSeconds = 0L,
                    isDualCaptureEncoding = false,
                    isCapturing = false
                )
            }
        }
    }

    companion object {
        private const val TAG = "DualCaptureController"
    }
}
