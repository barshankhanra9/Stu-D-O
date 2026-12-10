package com.example.mode

import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CaptureRequest
import android.util.Log
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraControl
import com.example.R
import com.example.data.MediaCaptureManager
import com.example.model.CameraMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

class PanoramaModeController(
    private val host: ModeControllerHost
) : CameraModeController {

    override val mode: CameraMode = CameraMode.PANORAMA

    private val sensorManager: SensorManager? by lazy {
        host.appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }
    private var sensorListener: SensorEventListener? = null
    private val capturedFrames = mutableListOf<Bitmap>()
    private var activeMediaCaptureManager: MediaCaptureManager? = null

    @Volatile
    private var lastCapturedYawDeg: Float = 0f

    @Volatile
    private var isCapturingSweep: Boolean = false

    @Volatile
    private var isCaptureInProgress: Boolean = false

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
        clearCapturedFrames()
        host.updateUiState {
            it.copy(
                isPanoramaCapturing = false,
                isPanoramaStitching = false,
                panoramaFramesCaptured = 0,
                panoramaYawDegrees = 0f,
                panoramaTiltDegrees = 0f,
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
        clearCapturedFrames()
        lastCapturedYawDeg = 0f
        isCapturingSweep = true
        isCaptureInProgress = false

        host.triggerHaptic()
        host.playShutterSound()

        // Lock AE, AWB, and AF via Camera2Interop for consistent panorama exposure & white balance
        lockAeAwbAndFocus(host.getActiveCameraControl())

        host.updateUiState {
            it.copy(
                isPanoramaCapturing = true,
                isPanoramaStitching = false,
                panoramaFramesCaptured = 0,
                panoramaYawDegrees = 0f,
                panoramaTiltDegrees = 0f,
                panoramaStatusText = host.appContext.getString(R.string.panorama_sweep_hint)
            )
        }

        // Capture Frame 0 immediately at 0 deg
        captureSweepFrameLocked(yawDeg = 0f)
        startSensorTracking()
    }

    private fun startSensorTracking() {
        stopSensorTracking()
        val mgr = sensorManager ?: return
        val sensor = mgr.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: mgr.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: return

        val listener = object : SensorEventListener {
            private val rotMatrix = FloatArray(9)
            private val remappedMatrix = FloatArray(9)
            private val orientation = FloatArray(3)
            private var prevRawYawDeg: Float? = null
            private var cumulativeYawDeg: Float = 0f
            private var lastUiUpdateMs: Long = 0L

            override fun onSensorChanged(event: SensorEvent?) {
                if (!isCapturingSweep || event == null) return
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                SensorManager.remapCoordinateSystem(
                    rotMatrix,
                    SensorManager.AXIS_X,
                    SensorManager.AXIS_Z,
                    remappedMatrix
                )
                SensorManager.getOrientation(remappedMatrix, orientation)

                val rawYawDeg = Math.toDegrees(orientation[0].toDouble()).toFloat()
                val tiltDeg = Math.toDegrees(orientation[1].toDouble()).toFloat()

                val prev = prevRawYawDeg
                if (prev == null) {
                    prevRawYawDeg = rawYawDeg
                } else {
                    val delta = ((rawYawDeg - prev + 540f) % 360f) - 180f
                    cumulativeYawDeg += delta
                    prevRawYawDeg = rawYawDeg
                }

                val nowMs = System.currentTimeMillis()
                if (nowMs - lastUiUpdateMs >= 32L) {
                    lastUiUpdateMs = nowMs
                    host.updateUiState {
                        it.copy(
                            panoramaYawDegrees = cumulativeYawDeg,
                            panoramaTiltDegrees = tiltDeg.coerceIn(-45f, 45f)
                        )
                    }
                }

                if (!isCaptureInProgress &&
                    capturedFrames.size < MAX_PANORAMA_FRAMES &&
                    abs(cumulativeYawDeg - lastCapturedYawDeg) >= STEP_DEGREES
                ) {
                    lastCapturedYawDeg = cumulativeYawDeg
                    captureSweepFrameLocked(cumulativeYawDeg)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensorListener = listener
        mgr.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun stopSensorTracking() {
        val listener = sensorListener ?: return
        sensorListener = null
        try {
            sensorManager?.unregisterListener(listener)
        } catch (_: Throwable) {}
    }

    private fun captureSweepFrameLocked(yawDeg: Float) {
        if (!isCapturingSweep || isCaptureInProgress) return
        if (capturedFrames.size >= MAX_PANORAMA_FRAMES) return

        isCaptureInProgress = true
        host.scope.launch(Dispatchers.Main) {
            try {
                val frame = host.captureLatestFrameBitmap()
                if (frame != null && isCapturingSweep) {
                    val scaled = downscaleForStitch(frame)
                    if (scaled !== frame && !frame.isRecycled) {
                        frame.recycle()
                    }
                    capturedFrames.add(scaled)
                    val count = capturedFrames.size
                    host.triggerHaptic()
                    host.updateUiState {
                        it.copy(
                            panoramaFramesCaptured = count,
                            panoramaYawDegrees = yawDeg
                        )
                    }
                    if (count >= MAX_PANORAMA_FRAMES) {
                        finishSweepAndStitch()
                    }
                }
            } finally {
                isCaptureInProgress = false
            }
        }
    }

    private fun finishSweepAndStitch() {
        if (!isCapturingSweep) return
        isCapturingSweep = false
        stopSensorTracking()
        unlockAeAwbAndFocus(host.getActiveCameraControl())
        host.triggerHaptic()
        host.playShutterSound()

        val framesToStitch = capturedFrames.toList()
        capturedFrames.clear()

        if (framesToStitch.isEmpty()) {
            host.updateUiState {
                it.copy(
                    isPanoramaCapturing = false,
                    isPanoramaStitching = false,
                    panoramaFramesCaptured = 0,
                    panoramaYawDegrees = 0f,
                    panoramaTiltDegrees = 0f,
                    panoramaStatusText = ""
                )
            }
            host.showUserMessage("No frames captured for panorama")
            return
        }

        val manager = activeMediaCaptureManager ?: MediaCaptureManager(host.appContext)
        val stitchingLabel = host.appContext.getString(R.string.panorama_stitching)
        host.updateUiState {
            it.copy(
                isPanoramaCapturing = false,
                isPanoramaStitching = true,
                panoramaStatusText = stitchingLabel
            )
        }

        host.scope.launch(Dispatchers.Default) {
            val resultBitmap = try {
                if (framesToStitch.size == 1) {
                    framesToStitch.first().copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    CylindricalPanoramaStitcher.stitch(
                        frames = framesToStitch,
                        expectedYawStepDegrees = STEP_DEGREES
                    )
                }
            } finally {
                framesToStitch.forEach { bmp ->
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }

            val savedUri = if (resultBitmap != null) {
                try {
                    withContext(Dispatchers.IO) {
                        manager.saveBitmapToGallery(resultBitmap, filenamePrefix = "StuDO_PANO_")
                    }
                } finally {
                    if (!resultBitmap.isRecycled) resultBitmap.recycle()
                }
            } else {
                null
            }

            withContext(Dispatchers.Main) {
                host.updateUiState {
                    it.copy(
                        isPanoramaCapturing = false,
                        isPanoramaStitching = false,
                        panoramaFramesCaptured = 0,
                        panoramaYawDegrees = 0f,
                        panoramaTiltDegrees = 0f,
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
                    host.showUserMessage("Unable to stitch panorama frames")
                }
            }
        }
    }


    private fun downscaleForStitch(src: Bitmap): Bitmap {
        val maxSide = 1280
        val longest = maxOf(src.width, src.height)
        if (longest <= maxSide && src.config == Bitmap.Config.ARGB_8888) return src
        val scale = minOf(1f, maxSide.toFloat() / longest.toFloat().coerceAtLeast(1f))
        val targetW = (src.width * scale).toInt().coerceAtLeast(1)
        val targetH = (src.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, targetW, targetH, true)
    }

    private fun clearCapturedFrames() {
        capturedFrames.forEach { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
        capturedFrames.clear()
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
        const val STEP_DEGREES = 15f
        const val MAX_PANORAMA_FRAMES = 10
    }
}
