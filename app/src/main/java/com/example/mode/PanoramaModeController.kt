package com.example.mode

import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CaptureRequest
import android.util.Log
import android.view.Surface
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraControl
import com.example.R
import com.example.data.MediaCaptureManager
import com.example.model.CameraMode
import com.example.model.PanoramaDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.max

/**
 * Pure Kotlin angular state machine tracking 4-way automatic pan detection (>= 6°),
 * monotonic narrow-strip triggers (every 3.0°, ignoring pauses and backward motion),
 * off-axis tilt warnings (> 4.0°), and 180° auto-finish.
 */
internal class PanoramaSweepTracker(
    private val lockThresholdDeg: Float = PanoramaModeController.DIRECTION_LOCK_DEGREES,
    private val stepDegrees: Float = PanoramaModeController.STEP_DEGREES,
    private val maxAngleDegrees: Float = PanoramaModeController.MAX_SWEEP_ANGLE_DEGREES,
    private val keepLevelThresholdDeg: Float = PanoramaModeController.KEEP_LEVEL_THRESHOLD_DEGREES
) {
    data class SweepStepResult(
        val direction: PanoramaDirection,
        val justLockedDirection: Boolean,
        val signedAxisAngleDeg: Float,
        val monotonicSweepAngleDeg: Float,
        val offAxisTiltDeg: Float,
        val keepLevelWarning: Boolean,
        val shouldCaptureStrip: Boolean,
        val shouldAutoFinish: Boolean
    )

    var direction: PanoramaDirection = PanoramaDirection.AUTO_DETECTING
        private set
    var cumulativeYawDeg: Float = 0f
        private set
    var cumulativePitchDeg: Float = 0f
        private set
    var maxForwardAngleDeg: Float = 0f
        private set
    var lastCapturedAngleDeg: Float = 0f
        private set

    fun reset() {
        direction = PanoramaDirection.AUTO_DETECTING
        cumulativeYawDeg = 0f
        cumulativePitchDeg = 0f
        maxForwardAngleDeg = 0f
        lastCapturedAngleDeg = 0f
    }

    fun onAngularDelta(dYawDeg: Float, dPitchDeg: Float): SweepStepResult {
        cumulativeYawDeg += dYawDeg
        cumulativePitchDeg += dPitchDeg

        var justLocked = false
        if (direction == PanoramaDirection.AUTO_DETECTING) {
            val absYaw = abs(cumulativeYawDeg)
            val absPitch = abs(cumulativePitchDeg)
            if (absYaw >= lockThresholdDeg || absPitch >= lockThresholdDeg) {
                direction = if (absYaw >= absPitch) {
                    if (cumulativeYawDeg >= 0f) PanoramaDirection.LEFT_TO_RIGHT else PanoramaDirection.RIGHT_TO_LEFT
                } else {
                    if (cumulativePitchDeg >= 0f) PanoramaDirection.BOTTOM_TO_TOP else PanoramaDirection.TOP_TO_BOTTOM
                }
                justLocked = true
            }
        }

        val signedAxisAngle = when (direction) {
            PanoramaDirection.AUTO_DETECTING -> {
                if (abs(cumulativeYawDeg) >= abs(cumulativePitchDeg)) cumulativeYawDeg else cumulativePitchDeg
            }
            PanoramaDirection.LEFT_TO_RIGHT -> cumulativeYawDeg
            PanoramaDirection.RIGHT_TO_LEFT -> cumulativeYawDeg
            PanoramaDirection.BOTTOM_TO_TOP -> cumulativePitchDeg
            PanoramaDirection.TOP_TO_BOTTOM -> cumulativePitchDeg
        }

        val directionalProgress = when (direction) {
            PanoramaDirection.AUTO_DETECTING -> max(abs(cumulativeYawDeg), abs(cumulativePitchDeg))
            PanoramaDirection.LEFT_TO_RIGHT -> cumulativeYawDeg
            PanoramaDirection.RIGHT_TO_LEFT -> -cumulativeYawDeg
            PanoramaDirection.BOTTOM_TO_TOP -> cumulativePitchDeg
            PanoramaDirection.TOP_TO_BOTTOM -> -cumulativePitchDeg
        }

        // Ignore pauses & backward movement: monotonic sweep only advances past prior peak
        val advancedForward = directionalProgress > maxForwardAngleDeg
        if (advancedForward) {
            maxForwardAngleDeg = directionalProgress
        }

        val offAxisTilt = when (direction) {
            PanoramaDirection.BOTTOM_TO_TOP, PanoramaDirection.TOP_TO_BOTTOM -> cumulativeYawDeg
            else -> cumulativePitchDeg
        }

        val keepLevelWarning = abs(offAxisTilt) > keepLevelThresholdDeg
        val shouldCapture = advancedForward &&
            maxForwardAngleDeg < maxAngleDegrees + stepDegrees * 0.5f &&
            (maxForwardAngleDeg - lastCapturedAngleDeg) >= stepDegrees

        if (shouldCapture) {
            lastCapturedAngleDeg = maxForwardAngleDeg
        }

        val shouldFinish = direction != PanoramaDirection.AUTO_DETECTING &&
            maxForwardAngleDeg >= maxAngleDegrees

        return SweepStepResult(
            direction = direction,
            justLockedDirection = justLocked,
            signedAxisAngleDeg = signedAxisAngle,
            monotonicSweepAngleDeg = maxForwardAngleDeg.coerceIn(0f, maxAngleDegrees),
            offAxisTiltDeg = offAxisTilt,
            keepLevelWarning = keepLevelWarning,
            shouldCaptureStrip = shouldCapture,
            shouldAutoFinish = shouldFinish
        )
    }

    /**
     * Resolves an appropriate direction if the user manually taps Stop before reaching 6°.
     */
    fun resolveFallbackDirectionOnEarlyStop(): PanoramaDirection {
        if (direction != PanoramaDirection.AUTO_DETECTING) return direction
        val absYaw = abs(cumulativeYawDeg)
        val absPitch = abs(cumulativePitchDeg)
        return if (absYaw >= absPitch) {
            if (cumulativeYawDeg >= 0f) PanoramaDirection.LEFT_TO_RIGHT else PanoramaDirection.RIGHT_TO_LEFT
        } else {
            if (cumulativePitchDeg >= 0f) PanoramaDirection.BOTTOM_TO_TOP else PanoramaDirection.TOP_TO_BOTTOM
        }
    }
}

class PanoramaModeController(
    private val host: ModeControllerHost
) : CameraModeController {

    override val mode: CameraMode = CameraMode.PANORAMA

    private data class PendingAutoFrame(
        val bitmap: Bitmap,
        val angleDeg: Float
    )

    private val sensorManager: SensorManager? by lazy {
        host.appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }
    private var sensorListener: SensorEventListener? = null
    private var activeMediaCaptureManager: MediaCaptureManager? = null

    private val sweepTracker = PanoramaSweepTracker()
    private val stitchMutex = Mutex()
    private val pendingAutoFrames = mutableListOf<PendingAutoFrame>()
    private var stitchSession: MultiDirectionStripStitcher.IncrementalStitchSession? = null
    private var activeJob: Job? = null
    private val inFlightStripJobs = AtomicInteger(0)

    @Volatile
    private var sweepStartRotation: Int = Surface.ROTATION_0

    @Volatile
    private var isCapturingSweep: Boolean = false

    @Volatile
    private var isFinishingSweep: Boolean = false

    override fun bindUseCases(context: CameraBindContext) {
        host.clearProSettingsFromCamera()
    }

    override fun onShutterClick(context: CameraCaptureContext) {
        val state = host.currentUiState
        if (state.isPanoramaStitching) return

        if (state.isPanoramaCapturing) {
            finishSweepAndStitch()
        } else {
            startPanoramaSweep(context.mediaCaptureManager)
        }
    }

    override fun onShutterRelease() = Unit

    override fun release() {
        stopSensorTracking()
        unlockAeAwbAndFocus(host.getActiveCameraControl())
        isCapturingSweep = false
        isFinishingSweep = false
        activeJob?.cancel()
        activeJob = null
        clearSessionBuffers()
        host.onPanoramaPreviewUpdated(null)
        host.updateUiState {
            it.copy(
                isPanoramaCapturing = false,
                isPanoramaStitching = false,
                panoramaDirection = PanoramaDirection.AUTO_DETECTING,
                panoramaFramesCaptured = 0,
                panoramaMaxFrames = MAX_PANORAMA_FRAMES,
                panoramaYawDegrees = 0f,
                panoramaTiltDegrees = 0f,
                panoramaSweepAngleDegrees = 0f,
                panoramaMaxAngleDegrees = MAX_SWEEP_ANGLE_DEGREES,
                panoramaTargetStepDegrees = STEP_DEGREES,
                panoramaKeepLevelWarning = false,
                panoramaStatusText = ""
            )
        }
    }

    private fun startPanoramaSweep(mediaCaptureManager: MediaCaptureManager) {
        if (!mediaCaptureManager.hasSufficientStorage()) {
            host.showUserMessage("Insufficient storage space for panorama")
            return
        }
        activeMediaCaptureManager = mediaCaptureManager
        clearSessionBuffers()
        sweepTracker.reset()
        sweepStartRotation = host.getTargetRotation()
        inFlightStripJobs.set(0)
        isCapturingSweep = true
        isFinishingSweep = false

        host.triggerHaptic()
        host.playShutterSound()

        // Lock exposure (AE), white balance (AWB), and focus on start for seamless consistency
        lockAeAwbAndFocus(host.getActiveCameraControl())

        host.onPanoramaPreviewUpdated(null)
        host.updateUiState {
            it.copy(
                isPanoramaCapturing = true,
                isPanoramaStitching = false,
                panoramaDirection = PanoramaDirection.AUTO_DETECTING,
                panoramaFramesCaptured = 0,
                panoramaMaxFrames = MAX_PANORAMA_FRAMES,
                panoramaYawDegrees = 0f,
                panoramaTiltDegrees = 0f,
                panoramaSweepAngleDegrees = 0f,
                panoramaMaxAngleDegrees = MAX_SWEEP_ANGLE_DEGREES,
                panoramaTargetStepDegrees = STEP_DEGREES,
                panoramaKeepLevelWarning = false,
                panoramaStatusText = host.appContext.getString(R.string.panorama_auto_hint)
            )
        }

        // Capture anchor Frame 0 immediately at 0°
        dispatchFrameCapture(
            directionSnapshot = PanoramaDirection.AUTO_DETECTING,
            angleDeg = 0f
        )
        startSensorTracking()
    }

    private fun startSensorTracking() {
        stopSensorTracking()
        val mgr = sensorManager ?: return
        val rotationVectorSensor = mgr.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: mgr.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val gyroscopeFallback = if (rotationVectorSensor == null) {
            mgr.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        } else {
            null
        }
        val activeSensor = rotationVectorSensor ?: gyroscopeFallback ?: return

        val listener = object : SensorEventListener {
            private val rotMatrix = FloatArray(9)
            private val remappedMatrix = FloatArray(9)
            private val orientation = FloatArray(3)
            private var prevRawYawDeg: Float? = null
            private var prevRawPitchDeg: Float? = null
            private var prevGyroTimestampNs: Long = 0L
            private var lastUiUpdateMs: Long = 0L

            override fun onSensorChanged(event: SensorEvent?) {
                if (!isCapturingSweep || isFinishingSweep || event == null) return

                val dYawDeg: Float
                val dPitchDeg: Float

                if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
                    val ts = event.timestamp
                    if (prevGyroTimestampNs == 0L) {
                        prevGyroTimestampNs = ts
                        return
                    }
                    val dtSec = (ts - prevGyroTimestampNs) * 1e-9f
                    prevGyroTimestampNs = ts
                    if (dtSec <= 0f || dtSec > 0.25f) return

                    val radToDeg = 57.29578f
                    val wx = event.values[0]
                    val wy = event.values[1]
                    when (sweepStartRotation) {
                        Surface.ROTATION_90 -> {
                            dYawDeg = -wx * dtSec * radToDeg
                            dPitchDeg = -wy * dtSec * radToDeg
                        }
                        Surface.ROTATION_180 -> {
                            dYawDeg = wy * dtSec * radToDeg
                            dPitchDeg = -wx * dtSec * radToDeg
                        }
                        Surface.ROTATION_270 -> {
                            dYawDeg = wx * dtSec * radToDeg
                            dPitchDeg = wy * dtSec * radToDeg
                        }
                        else -> {
                            dYawDeg = -wy * dtSec * radToDeg
                            dPitchDeg = wx * dtSec * radToDeg
                        }
                    }
                } else {
                    SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                    val remapX = when (sweepStartRotation) {
                        Surface.ROTATION_90 -> SensorManager.AXIS_MINUS_Y
                        Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X
                        Surface.ROTATION_270 -> SensorManager.AXIS_Y
                        else -> SensorManager.AXIS_X
                    }
                    SensorManager.remapCoordinateSystem(
                        rotMatrix,
                        remapX,
                        SensorManager.AXIS_Z,
                        remappedMatrix
                    )
                    SensorManager.getOrientation(remappedMatrix, orientation)

                    val rawYawDeg = Math.toDegrees(orientation[0].toDouble()).toFloat()
                    val rawPitchDeg = Math.toDegrees(orientation[1].toDouble()).toFloat()

                    val prevY = prevRawYawDeg
                    val prevP = prevRawPitchDeg
                    if (prevY == null || prevP == null) {
                        prevRawYawDeg = rawYawDeg
                        prevRawPitchDeg = rawPitchDeg
                        return
                    }
                    dYawDeg = ((rawYawDeg - prevY + 540f) % 360f) - 180f
                    dPitchDeg = ((rawPitchDeg - prevP + 540f) % 360f) - 180f
                    prevRawYawDeg = rawYawDeg
                    prevRawPitchDeg = rawPitchDeg
                }

                val stepResult = sweepTracker.onAngularDelta(dYawDeg, dPitchDeg)

                val nowMs = System.currentTimeMillis()
                if (nowMs - lastUiUpdateMs >= 28L || stepResult.justLockedDirection) {
                    lastUiUpdateMs = nowMs
                    val statusLabel = if (stepResult.direction == PanoramaDirection.AUTO_DETECTING) {
                        host.appContext.getString(R.string.panorama_auto_hint)
                    } else {
                        host.appContext.getString(R.string.panorama_sweep_hint)
                    }
                    host.updateUiState {
                        it.copy(
                            panoramaDirection = stepResult.direction,
                            panoramaYawDegrees = stepResult.signedAxisAngleDeg,
                            panoramaSweepAngleDegrees = stepResult.monotonicSweepAngleDeg,
                            panoramaTiltDegrees = stepResult.offAxisTiltDeg.coerceIn(-45f, 45f),
                            panoramaKeepLevelWarning = stepResult.keepLevelWarning,
                            panoramaStatusText = statusLabel
                        )
                    }
                }

                if (stepResult.justLockedDirection) {
                    host.triggerHaptic()
                }

                if (stepResult.shouldCaptureStrip && inFlightStripJobs.get() < 3) {
                    dispatchFrameCapture(
                        directionSnapshot = stepResult.direction,
                        angleDeg = stepResult.monotonicSweepAngleDeg
                    )
                }

                if (stepResult.shouldAutoFinish) {
                    finishSweepAndStitch()
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensorListener = listener
        mgr.registerListener(listener, activeSensor, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun stopSensorTracking() {
        val listener = sensorListener ?: return
        sensorListener = null
        try {
            sensorManager?.unregisterListener(listener)
        } catch (_: Throwable) {}
    }

    private fun dispatchFrameCapture(
        directionSnapshot: PanoramaDirection,
        angleDeg: Float
    ) {
        if (!isCapturingSweep || isFinishingSweep) return
        val yuvSnapshot = host.grabLatestPanoramaFrame()
        val fallbackBitmap = if (yuvSnapshot == null) host.captureLatestFrameBitmap() else null
        if (yuvSnapshot == null && fallbackBitmap == null) return

        inFlightStripJobs.incrementAndGet()
        host.scope.launch(Dispatchers.Default) {
            try {
                stitchMutex.withLock {
                    if (!isCapturingSweep && !isFinishingSweep) {
                        if (fallbackBitmap != null && !fallbackBitmap.isRecycled) fallbackBitmap.recycle()
                        return@withLock
                    }

                    val liveDirection = sweepTracker.direction
                    val effectiveDir = if (liveDirection != PanoramaDirection.AUTO_DETECTING) {
                        liveDirection
                    } else {
                        directionSnapshot
                    }

                    if (effectiveDir == PanoramaDirection.AUTO_DETECTING) {
                        // Still < 6° pan: keep up to 3 lightweight upright frames while waiting for lock
                        val upright = if (yuvSnapshot != null) {
                            MultiDirectionStripStitcher.decodeSnapshotToUprightBitmap(yuvSnapshot)
                        } else {
                            fallbackBitmap?.let {
                                MultiDirectionStripStitcher.normalizeFallbackBitmap(it).also { converted ->
                                    if (converted !== it && !it.isRecycled) it.recycle()
                                }
                            }
                        }
                        if (upright != null) {
                            pendingAutoFrames.add(PendingAutoFrame(upright, angleDeg))
                            // Bound memory if user lingers near 0°
                            if (pendingAutoFrames.size > 4) {
                                val dropped = pendingAutoFrames.removeAt(1)
                                if (!dropped.bitmap.isRecycled) dropped.bitmap.recycle()
                            }
                            withContext(Dispatchers.Main) {
                                host.updateUiState {
                                    it.copy(panoramaFramesCaptured = pendingAutoFrames.size)
                                }
                            }
                        }
                    } else {
                        val session = ensureStitchSessionInitialized(effectiveDir)
                        val strip = if (yuvSnapshot != null) {
                            MultiDirectionStripStitcher.extractCenterStrip(
                                snapshot = yuvSnapshot,
                                direction = effectiveDir,
                                angleDeg = angleDeg
                            )
                        } else {
                            fallbackBitmap?.let {
                                MultiDirectionStripStitcher.extractCenterStrip(
                                    bitmap = it,
                                    direction = effectiveDir,
                                    angleDeg = angleDeg
                                ).also { _ ->
                                    if (!it.isRecycled) it.recycle()
                                }
                            }
                        }
                        if (strip != null) {
                            session.appendStrip(strip)
                            val previewBmp = session.renderLivePreviewBitmap()
                            val count = session.stripCount
                            withContext(Dispatchers.Main) {
                                if (previewBmp != null) {
                                    host.onPanoramaPreviewUpdated(previewBmp)
                                }
                                host.triggerClockTickHaptic()
                                host.updateUiState {
                                    it.copy(
                                        panoramaDirection = effectiveDir,
                                        panoramaFramesCaptured = count,
                                        panoramaSweepAngleDegrees = angleDeg
                                    )
                                }
                            }
                        }
                    }
                }
            } finally {
                if (yuvSnapshot != null) {
                    host.releasePanoramaFrame(yuvSnapshot)
                }
                inFlightStripJobs.decrementAndGet()
            }
        }
    }

    private fun ensureStitchSessionInitialized(
        lockedDir: PanoramaDirection
    ): MultiDirectionStripStitcher.IncrementalStitchSession {
        stitchSession?.let { return it }
        val session = MultiDirectionStripStitcher.IncrementalStitchSession(
            direction = lockedDir,
            expectedStepDeg = STEP_DEGREES
        )
        for (pending in pendingAutoFrames) {
            if (!pending.bitmap.isRecycled) {
                val strip = MultiDirectionStripStitcher.extractCenterStrip(
                    bitmap = pending.bitmap,
                    direction = lockedDir,
                    angleDeg = pending.angleDeg
                )
                session.appendStrip(strip)
                pending.bitmap.recycle()
            }
        }
        pendingAutoFrames.clear()
        stitchSession = session
        return session
    }

    @Synchronized
    private fun finishSweepAndStitch() {
        if (!isCapturingSweep || isFinishingSweep) return
        isCapturingSweep = false
        isFinishingSweep = true
        stopSensorTracking()
        unlockAeAwbAndFocus(host.getActiveCameraControl())
        host.triggerHaptic()
        host.playShutterSound()

        val manager = activeMediaCaptureManager ?: MediaCaptureManager(host.appContext)
        val stitchingLabel = host.appContext.getString(R.string.panorama_stitching)
        host.updateUiState {
            it.copy(
                isPanoramaCapturing = false,
                isPanoramaStitching = true,
                panoramaKeepLevelWarning = false,
                panoramaStatusText = stitchingLabel
            )
        }

        activeJob = host.scope.launch(Dispatchers.Default) {
            // Drain any brief in-flight strip ingestion job before finalizing
            var waitCount = 0
            while (inFlightStripJobs.get() > 0 && waitCount < 40) {
                kotlinx.coroutines.delay(15L)
                waitCount++
            }

            val resultBitmap: Bitmap? = stitchMutex.withLock {
                val activeSession = stitchSession
                if (activeSession == null && pendingAutoFrames.isNotEmpty()) {
                    if (pendingAutoFrames.size == 1) {
                        val single = pendingAutoFrames.removeAt(0).bitmap
                        single.copy(Bitmap.Config.ARGB_8888, false).also {
                            if (!single.isRecycled) single.recycle()
                        }
                    } else {
                        val fallbackDir = sweepTracker.resolveFallbackDirectionOnEarlyStop()
                        val earlySession = ensureStitchSessionInitialized(fallbackDir)
                        earlySession.finalizeBitmap().also {
                            earlySession.clear()
                            stitchSession = null
                        }
                    }
                } else {
                    activeSession?.finalizeBitmap().also {
                        activeSession?.clear()
                        stitchSession = null
                    }
                }
            }

            val savedUri = if (resultBitmap != null) {
                try {
                    withContext(Dispatchers.IO) {
                        manager.saveBitmapToGallery(
                            bitmap = resultBitmap,
                            filenamePrefix = "StuDO_PANO_",
                            quality = 97
                        )
                    }
                } finally {
                    if (!resultBitmap.isRecycled) resultBitmap.recycle()
                }
            } else {
                null
            }

            withContext(Dispatchers.Main) {
                isFinishingSweep = false
                host.onPanoramaPreviewUpdated(null)
                host.updateUiState {
                    it.copy(
                        isPanoramaCapturing = false,
                        isPanoramaStitching = false,
                        panoramaDirection = PanoramaDirection.AUTO_DETECTING,
                        panoramaFramesCaptured = 0,
                        panoramaYawDegrees = 0f,
                        panoramaTiltDegrees = 0f,
                        panoramaSweepAngleDegrees = 0f,
                        panoramaKeepLevelWarning = false,
                        panoramaStatusText = ""
                    )
                }
                if (savedUri != null) {
                    host.onExternalMediaSaved(
                        uri = savedUri,
                        isVideo = false,
                        displayName = "StuDO_PANO_${System.currentTimeMillis()}.jpg",
                        message = host.appContext.getString(R.string.panorama_saved)
                    )
                } else {
                    host.showUserMessage("No frames captured for panorama")
                }
            }
        }
    }

    private fun clearSessionBuffers() {
        pendingAutoFrames.forEach {
            if (!it.bitmap.isRecycled) it.bitmap.recycle()
        }
        pendingAutoFrames.clear()
        stitchSession?.clear()
        stitchSession = null
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private fun lockAeAwbAndFocus(control: CameraControl?) {
        control ?: return
        try {
            val c2Control = Camera2CameraControl.from(control)
            val options = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, true)
                .setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_AUTO
                )
                .build()
            c2Control.setCaptureRequestOptions(options)
        } catch (t: Throwable) {
            Log.w(TAG, "AE/AWB/AF lock failed: ${t.message}")
        }
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private fun unlockAeAwbAndFocus(control: CameraControl?) {
        control ?: return
        try {
            val c2Control = Camera2CameraControl.from(control)
            val options = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, false)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, false)
                .setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
                .build()
            c2Control.setCaptureRequestOptions(options)
        } catch (_: Throwable) {}
    }

    companion object {
        private const val TAG = "PanoramaController"
        const val DIRECTION_LOCK_DEGREES = 6.0f
        const val STEP_DEGREES = 3.0f
        const val MAX_SWEEP_ANGLE_DEGREES = 180.0f
        const val KEEP_LEVEL_THRESHOLD_DEGREES = 4.0f
        const val MAX_PANORAMA_FRAMES = 61
    }
}
