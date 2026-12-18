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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Gimbal-lock-free unit quaternion `[x, y, z, w]` used for 3D device rotation tracking.
 */
data class UnitQuaternion(
    val x: Float,
    val y: Float,
    val z: Float,
    val w: Float
) {
    fun normalized(): UnitQuaternion {
        val norm = sqrt(x * x + y * y + z * z + w * w)
        return if (norm > 1e-6f) {
            val inv = 1f / norm
            UnitQuaternion(x * inv, y * inv, z * inv, w * inv)
        } else {
            IDENTITY
        }
    }

    fun inverse(): UnitQuaternion = UnitQuaternion(-x, -y, -z, w)

    operator fun times(other: UnitQuaternion): UnitQuaternion {
        return UnitQuaternion(
            x = w * other.x + x * other.w + y * other.z - z * other.y,
            y = w * other.y - x * other.z + y * other.w + z * other.x,
            z = w * other.z + x * other.y - y * other.x + z * other.w,
            w = w * other.w - x * other.x - y * other.y - z * other.z
        ).normalized()
    }

    /**
     * Rotates 3D vector `(vx, vy, vz)` by this unit quaternion: `v' = q * v * q^-1`.
     */
    fun rotateVector(vx: Float, vy: Float, vz: Float): Triple<Float, Float, Float> {
        val tx = 2f * (y * vz - z * vy)
        val ty = 2f * (z * vx - x * vz)
        val tz = 2f * (x * vy - y * vx)

        val cx = y * tz - z * ty
        val cy = z * tx - x * tz
        val cz = x * ty - y * tx

        return Triple(
            vx + w * tx + cx,
            vy + w * ty + cy,
            vz + w * tz + cz
        )
    }

    companion object {
        val IDENTITY = UnitQuaternion(0f, 0f, 0f, 1f)

        /**
         * Reads Android `Sensor.TYPE_ROTATION_VECTOR` / `TYPE_GAME_ROTATION_VECTOR` values
         * `[x, y, z, (w)]` as a normalized unit quaternion `[x, y, z, w]`.
         */
        fun fromRotationVector(values: FloatArray): UnitQuaternion {
            val x = values.getOrElse(0) { 0f }
            val y = values.getOrElse(1) { 0f }
            val z = values.getOrElse(2) { 0f }
            val w = if (values.size >= 4) {
                values[3]
            } else {
                sqrt(max(0f, 1f - x * x - y * y - z * z))
            }
            return UnitQuaternion(x, y, z, w).normalized()
        }

        /**
         * Builds an incremental unit quaternion from gyroscope angular velocity `(wx, wy, wz)` rad/s.
         */
        fun fromAngularVelocity(wx: Float, wy: Float, wz: Float, dtSec: Float): UnitQuaternion {
            val mag = sqrt(wx * wx + wy * wy + wz * wz)
            val angle = mag * dtSec
            if (angle < 1e-6f || mag < 1e-6f) return IDENTITY
            val half = angle * 0.5f
            val s = sin(half) / mag
            return UnitQuaternion(wx * s, wy * s, wz * s, cos(half)).normalized()
        }
    }
}

/**
 * Pure Kotlin quaternion-based 4-direction motion tracker:
 * - Computes `qDelta = qCurrent * inverse(qStart)` (and local-screen projection `qLocal = inverse(qStart) * qCurrent`)
 *   to project the camera forward look-vector `(0, 0, -1)` into the phone's local screen plane
 *   `(deltaHorizontalDegrees, deltaVerticalDegrees)` without Euler gimbal lock in upright portrait mode.
 * - Locks sweep direction cleanly into LEFT_TO_RIGHT, RIGHT_TO_LEFT, BOTTOM_TO_TOP, or TOP_TO_BOTTOM at `6.0°`.
 * - Triggers clean full-FOV keyframes strictly every `11.0°` along the locked direction (up to 10 keyframes max,
 *   ignoring backward movement or pauses), warns on `> 4.0°` off-axis tilt, and auto-finishes at `120°`.
 */
internal class PanoramaSweepTracker(
    private val lockThresholdDeg: Float = PanoramaModeController.DIRECTION_LOCK_DEGREES,
    private val stepDegrees: Float = PanoramaModeController.STEP_DEGREES,
    private val maxAngleDegrees: Float = PanoramaModeController.MAX_SWEEP_ANGLE_DEGREES,
    private val maxFrames: Int = PanoramaModeController.MAX_PANORAMA_FRAMES,
    private val keepLevelThresholdDeg: Float = PanoramaModeController.KEEP_LEVEL_THRESHOLD_DEGREES
) {
    data class SweepStepResult(
        val direction: PanoramaDirection,
        val justLockedDirection: Boolean,
        val deltaHorizontalDegrees: Float,
        val deltaVerticalDegrees: Float,
        val signedAxisAngleDeg: Float,
        val monotonicSweepAngleDeg: Float,
        val offAxisTiltDeg: Float,
        val keepLevelWarning: Boolean,
        val shouldCaptureKeyframe: Boolean,
        val shouldAutoFinish: Boolean
    )

    var direction: PanoramaDirection = PanoramaDirection.AUTO_DETECTING
        private set
    var startQuaternion: UnitQuaternion? = null
        private set
    var deltaHorizontalDegrees: Float = 0f
        private set
    var deltaVerticalDegrees: Float = 0f
        private set
    var maxForwardAngleDeg: Float = 0f
        private set
    var lastCapturedAngleDeg: Float = 0f
        private set
    var capturedKeyframesCount: Int = 0
        private set

    fun reset() {
        direction = PanoramaDirection.AUTO_DETECTING
        startQuaternion = null
        deltaHorizontalDegrees = 0f
        deltaVerticalDegrees = 0f
        maxForwardAngleDeg = 0f
        lastCapturedAngleDeg = 0f
        capturedKeyframesCount = 0
    }

    fun markInitialAnchorCaptured() {
        lastCapturedAngleDeg = 0f
        capturedKeyframesCount = 1
    }

    /**
     * Projects the camera's forward look-vector `(0, 0, -1)` using `qCurrent` relative to `qStart`
     * into the phone's local screen plane `(deltaHorizontalDegrees, deltaVerticalDegrees)`.
     */
    fun onQuaternionSample(
        qCurrentRaw: UnitQuaternion,
        startRotation: Int = Surface.ROTATION_0
    ): SweepStepResult {
        val qCurrent = qCurrentRaw.normalized()
        val qStart = startQuaternion ?: run {
            startQuaternion = qCurrent
            qCurrent
        }

        // World-space delta: qDelta = qCurrent * inverse(qStart).
        // Expressed in the starting phone's local screen basis: qLocal = inverse(qStart) * qDelta * qStart = inverse(qStart) * qCurrent.
        val qWorldDelta = qCurrent * qStart.inverse()
        val qStartInv = qStart.inverse()
        val qLocal = (qStartInv * qWorldDelta * qStart).normalized()

        // Project camera forward look-vector (0, 0, -1) through qLocal into the phone's local screen plane
        val (fx, fy, fz) = qLocal.rotateVector(0f, 0f, -1f)

        val screenRight: Float
        val screenUp: Float
        when (startRotation) {
            Surface.ROTATION_90 -> {
                screenRight = -fy
                screenUp = fx
            }
            Surface.ROTATION_180 -> {
                screenRight = -fx
                screenUp = -fy
            }
            Surface.ROTATION_270 -> {
                screenRight = fy
                screenUp = -fx
            }
            else -> {
                screenRight = fx
                screenUp = fy
            }
        }

        val horizDeg: Float
        val vertDeg: Float
        if (direction.isVertical) {
            // Sweeping up/down up to 120°: keep vertical sweep continuous around screen-X, horizontal drift via elevation
            vertDeg = Math.toDegrees(atan2(screenUp.toDouble(), (-fz).toDouble())).toFloat()
            horizDeg = Math.toDegrees(atan2(screenRight.toDouble(), hypot(screenUp.toDouble(), fz.toDouble()))).toFloat()
        } else {
            // Sweeping left/right (or auto-detecting): horizontal sweep continuous around screen-Y, vertical tilt via elevation
            horizDeg = Math.toDegrees(atan2(screenRight.toDouble(), (-fz).toDouble())).toFloat()
            vertDeg = Math.toDegrees(atan2(screenUp.toDouble(), hypot(screenRight.toDouble(), fz.toDouble()))).toFloat()
        }

        return onProjectedAngles(horizDeg, vertDeg)
    }

    /**
     * Evaluates projected local screen-plane angles `(deltaHorizontalDeg, deltaVerticalDeg)`.
     * Positive horizontal = LEFT_TO_RIGHT, negative = RIGHT_TO_LEFT.
     * Positive vertical = BOTTOM_TO_TOP (UP), negative = TOP_TO_BOTTOM (DOWN).
     */
    fun onProjectedAngles(deltaHorizontalDeg: Float, deltaVerticalDeg: Float): SweepStepResult {
        deltaHorizontalDegrees = deltaHorizontalDeg
        deltaVerticalDegrees = deltaVerticalDeg

        var justLocked = false
        if (direction == PanoramaDirection.AUTO_DETECTING) {
            val absH = abs(deltaHorizontalDeg)
            val absV = abs(deltaVerticalDeg)
            if (absH >= lockThresholdDeg || absV >= lockThresholdDeg) {
                direction = if (absH >= absV) {
                    if (deltaHorizontalDeg >= 0f) PanoramaDirection.LEFT_TO_RIGHT else PanoramaDirection.RIGHT_TO_LEFT
                } else {
                    if (deltaVerticalDeg >= 0f) PanoramaDirection.BOTTOM_TO_TOP else PanoramaDirection.TOP_TO_BOTTOM
                }
                justLocked = true
            }
        }

        val signedAxisAngle = when (direction) {
            PanoramaDirection.AUTO_DETECTING -> {
                if (abs(deltaHorizontalDeg) >= abs(deltaVerticalDeg)) deltaHorizontalDeg else deltaVerticalDeg
            }
            PanoramaDirection.LEFT_TO_RIGHT, PanoramaDirection.RIGHT_TO_LEFT -> deltaHorizontalDeg
            PanoramaDirection.BOTTOM_TO_TOP, PanoramaDirection.TOP_TO_BOTTOM -> deltaVerticalDeg
        }

        val directionalProgress = when (direction) {
            PanoramaDirection.AUTO_DETECTING -> max(abs(deltaHorizontalDeg), abs(deltaVerticalDeg))
            PanoramaDirection.LEFT_TO_RIGHT -> deltaHorizontalDeg
            PanoramaDirection.RIGHT_TO_LEFT -> -deltaHorizontalDeg
            PanoramaDirection.BOTTOM_TO_TOP -> deltaVerticalDeg
            PanoramaDirection.TOP_TO_BOTTOM -> -deltaVerticalDeg
        }

        // Ignore pauses and backward movement: monotonic progress only advances past previous peak
        val advancedForward = directionalProgress > maxForwardAngleDeg
        if (advancedForward) {
            maxForwardAngleDeg = directionalProgress
        }

        val offAxisTilt = when (direction) {
            PanoramaDirection.BOTTOM_TO_TOP, PanoramaDirection.TOP_TO_BOTTOM -> deltaHorizontalDeg
            else -> deltaVerticalDeg
        }

        val keepLevelWarning = abs(offAxisTilt) > keepLevelThresholdDeg
        val shouldCapture = direction != PanoramaDirection.AUTO_DETECTING &&
            advancedForward &&
            capturedKeyframesCount < maxFrames &&
            maxForwardAngleDeg <= maxAngleDegrees &&
            (maxForwardAngleDeg - lastCapturedAngleDeg) >= stepDegrees

        if (shouldCapture) {
            lastCapturedAngleDeg = maxForwardAngleDeg
            capturedKeyframesCount++
        }

        val shouldFinish = direction != PanoramaDirection.AUTO_DETECTING &&
            maxForwardAngleDeg >= maxAngleDegrees

        return SweepStepResult(
            direction = direction,
            justLockedDirection = justLocked,
            deltaHorizontalDegrees = deltaHorizontalDeg,
            deltaVerticalDegrees = deltaVerticalDeg,
            signedAxisAngleDeg = signedAxisAngle,
            monotonicSweepAngleDeg = maxForwardAngleDeg.coerceIn(0f, maxAngleDegrees),
            offAxisTiltDeg = offAxisTilt,
            keepLevelWarning = keepLevelWarning,
            shouldCaptureKeyframe = shouldCapture,
            shouldAutoFinish = shouldFinish
        )
    }

    /**
     * Convenience incremental delta entry-point for tests and synthetic angle sequences.
     */
    fun onAngularDelta(dHorizDeg: Float, dVertDeg: Float): SweepStepResult {
        return onProjectedAngles(
            deltaHorizontalDeg = deltaHorizontalDegrees + dHorizDeg,
            deltaVerticalDeg = deltaVerticalDegrees + dVertDeg
        )
    }
}

class PanoramaModeController(
    private val host: ModeControllerHost
) : CameraModeController {

    override val mode: CameraMode = CameraMode.PANORAMA

    private val sensorManager: SensorManager? by lazy {
        host.appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }
    private var sensorListener: SensorEventListener? = null
    private var activeMediaCaptureManager: MediaCaptureManager? = null

    private val sweepTracker = PanoramaSweepTracker()
    private val frameMutex = Mutex()
    private val capturedKeyframes = mutableListOf<Bitmap>()
    private var activeJob: Job? = null
    private val inFlightKeyframeJobs = AtomicInteger(0)

    @Volatile
    private var sweepStartRotation: Int = Surface.ROTATION_0

    @Volatile
    private var isCapturingSweep: Boolean = false

    @Volatile
    private var isFinishingSweep: Boolean = false

    override fun bindUseCases(context: CameraBindContext) {
        host.clearProSettingsFromCamera()
        OpenCvRuntime.ensureInitialized()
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
        clearKeyframeBuffers()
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
        OpenCvRuntime.ensureInitialized()
        activeMediaCaptureManager = mediaCaptureManager
        clearKeyframeBuffers()
        sweepTracker.reset()
        sweepTracker.markInitialAnchorCaptured()
        sweepStartRotation = host.getTargetRotation()
        inFlightKeyframeJobs.set(0)
        isCapturingSweep = true
        isFinishingSweep = false

        host.triggerHaptic()
        host.playShutterSound()

        // Lock exposure (AE), white balance (AWB), and focus on start for seamless OpenCV stitching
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

        // Capture anchor keyframe 0 immediately at 0°
        dispatchKeyframeCapture(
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
            private var gyroIntegratedQuat = UnitQuaternion.IDENTITY
            private var prevGyroTimestampNs: Long = 0L
            private var lastUiUpdateMs: Long = 0L

            override fun onSensorChanged(event: SensorEvent?) {
                if (!isCapturingSweep || isFinishingSweep || event == null) return

                val qCurrent: UnitQuaternion = if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
                    val ts = event.timestamp
                    if (prevGyroTimestampNs == 0L) {
                        prevGyroTimestampNs = ts
                        gyroIntegratedQuat
                    } else {
                        val dtSec = (ts - prevGyroTimestampNs) * 1e-9f
                        prevGyroTimestampNs = ts
                        if (dtSec <= 0f || dtSec > 0.25f) return
                        val deltaQ = UnitQuaternion.fromAngularVelocity(
                            wx = event.values[0],
                            wy = event.values[1],
                            wz = event.values[2],
                            dtSec = dtSec
                        )
                        gyroIntegratedQuat = (gyroIntegratedQuat * deltaQ).normalized()
                        gyroIntegratedQuat
                    }
                } else {
                    UnitQuaternion.fromRotationVector(event.values)
                }

                val stepResult = sweepTracker.onQuaternionSample(
                    qCurrentRaw = qCurrent,
                    startRotation = sweepStartRotation
                )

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

                if (stepResult.shouldCaptureKeyframe && inFlightKeyframeJobs.get() < 2) {
                    dispatchKeyframeCapture(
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

    private fun dispatchKeyframeCapture(
        directionSnapshot: PanoramaDirection,
        angleDeg: Float
    ) {
        if (!isCapturingSweep || isFinishingSweep) return
        val yuvSnapshot = host.grabLatestPanoramaFrame()
        val fallbackBitmap = if (yuvSnapshot == null) host.captureLatestFrameBitmap() else null
        if (yuvSnapshot == null && fallbackBitmap == null) return

        inFlightKeyframeJobs.incrementAndGet()
        host.scope.launch(Dispatchers.Default) {
            try {
                val decoded = if (yuvSnapshot != null) {
                    OpenCvPanoramaStitcher.decodeSnapshotToUprightKeyframe(
                        snapshot = yuvSnapshot,
                        maxDimensionPx = OpenCvPanoramaStitcher.MAX_KEYFRAME_DIMENSION_PX
                    )
                } else {
                    fallbackBitmap?.let { src ->
                        OpenCvPanoramaStitcher.normalizeKeyframeBitmap(
                            src = src,
                            maxDimensionPx = OpenCvPanoramaStitcher.MAX_KEYFRAME_DIMENSION_PX
                        ).also { normalized ->
                            if (normalized !== src && !src.isRecycled) src.recycle()
                        }
                    }
                }

                if (decoded == null) return@launch

                var added = false
                var count = 0
                var previewBmp: Bitmap? = null
                val effectiveDir: PanoramaDirection

                frameMutex.withLock {
                    effectiveDir = sweepTracker.direction.takeIf { it != PanoramaDirection.AUTO_DETECTING }
                        ?: directionSnapshot
                    if ((!isCapturingSweep && !isFinishingSweep) || capturedKeyframes.size >= MAX_PANORAMA_FRAMES) {
                        if (!decoded.isRecycled) decoded.recycle()
                    } else {
                        capturedKeyframes.add(decoded)
                        added = true
                        count = capturedKeyframes.size
                        previewBmp = OpenCvPanoramaStitcher.renderLiveKeyframePreviewStrip(
                            keyframes = capturedKeyframes,
                            direction = effectiveDir
                        )
                    }
                }

                if (added) {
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
            } finally {
                if (yuvSnapshot != null) {
                    host.releasePanoramaFrame(yuvSnapshot)
                }
                inFlightKeyframeJobs.decrementAndGet()
            }
        }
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

        // If user panned past direction lock (6°) before tapping Stop while only 1 keyframe was stored,
        // grab the current closing frame before launching OpenCV Stitcher so we have >= 2 overlapping keyframes.
        val endYuvSnapshot = if (sweepTracker.maxForwardAngleDeg >= DIRECTION_LOCK_DEGREES) {
            host.grabLatestPanoramaFrame()
        } else {
            null
        }
        val endFallbackBitmap = if (endYuvSnapshot == null && sweepTracker.maxForwardAngleDeg >= DIRECTION_LOCK_DEGREES) {
            host.captureLatestFrameBitmap()
        } else {
            null
        }

        activeJob = host.scope.launch(Dispatchers.Default) {
            try {
                // Drain brief in-flight keyframe decoding jobs
                var waitCount = 0
                while (inFlightKeyframeJobs.get() > 0 && waitCount < 45) {
                    kotlinx.coroutines.delay(15L)
                    waitCount++
                }

                val framesToStitch: List<Bitmap> = frameMutex.withLock {
                    if (capturedKeyframes.size == 1 && (endYuvSnapshot != null || endFallbackBitmap != null)) {
                        val closingFrame = if (endYuvSnapshot != null) {
                            OpenCvPanoramaStitcher.decodeSnapshotToUprightKeyframe(endYuvSnapshot)
                        } else {
                            endFallbackBitmap?.let { src ->
                                OpenCvPanoramaStitcher.normalizeKeyframeBitmap(src).also { norm ->
                                    if (norm !== src && !src.isRecycled) src.recycle()
                                }
                            }
                        }
                        if (closingFrame != null) {
                            capturedKeyframes.add(closingFrame)
                        }
                    } else if (endFallbackBitmap != null && !endFallbackBitmap.isRecycled) {
                        endFallbackBitmap.recycle()
                    }
                    capturedKeyframes.toList().also { capturedKeyframes.clear() }
                }

                val outcome = try {
                    OpenCvPanoramaStitcher.stitchKeyframes(framesToStitch, sweepTracker.direction)
                } finally {
                    framesToStitch.forEach { bmp ->
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                }

                var errorNotice: String? = null
                val savedUri = when (outcome) {
                    is OpenCvPanoramaStitcher.StitchOutcome.Success -> {
                        val stitchedBitmap = outcome.bitmap
                        try {
                            withContext(Dispatchers.IO) {
                                manager.saveBitmapToGallery(
                                    bitmap = stitchedBitmap,
                                    filenamePrefix = "StuDO_PANO_",
                                    quality = 97
                                )
                            }
                        } finally {
                            if (!stitchedBitmap.isRecycled) stitchedBitmap.recycle()
                        }
                    }
                    is OpenCvPanoramaStitcher.StitchOutcome.Error -> {
                        errorNotice = outcome.reason
                        null
                    }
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
                        host.showUserMessage(
                            errorNotice ?: "Panorama stitch failed — pan steadily across textured detail"
                        )
                    }
                }
            } finally {
                if (endYuvSnapshot != null) {
                    host.releasePanoramaFrame(endYuvSnapshot)
                }
            }
        }
    }

    private fun clearKeyframeBuffers() {
        capturedKeyframes.forEach {
            if (!it.isRecycled) it.recycle()
        }
        capturedKeyframes.clear()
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
        const val STEP_DEGREES = 11.0f
        const val MAX_SWEEP_ANGLE_DEGREES = 120.0f
        const val KEEP_LEVEL_THRESHOLD_DEGREES = 4.0f
        const val MAX_PANORAMA_FRAMES = 10
    }
}
