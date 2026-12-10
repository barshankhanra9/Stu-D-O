package com.example.mode

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.util.Log
import android.util.Range
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraInfo
import com.example.model.CameraMode
import com.example.util.VideoEncoderUtil

class SlowMotionModeController(
    private val host: ModeControllerHost
) : CameraModeController {

    override val mode: CameraMode = CameraMode.SLOW_MOTION

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    override fun bindUseCases(context: CameraBindContext) {
        val supportedList = querySupportedSlowMotionFps(context.cameraInfo)
        val hasHighSpeed = supportedList.any { it >= 120 }
        val currentSelected = host.currentUiState.selectedSlowMotionFps
        val resolvedSelected = if (supportedList.contains(currentSelected)) {
            currentSelected
        } else {
            supportedList.firstOrNull() ?: 60
        }

        host.updateUiState {
            it.copy(
                supportedSlowMotionFps = supportedList,
                selectedSlowMotionFps = resolvedSelected,
                isSlowMotionFallback60 = !hasHighSpeed,
                isVideoRecordingSupported = context.videoCapture != null
            )
        }

        applyHighSpeedFpsToControl(
            cameraControl = context.cameraControl,
            cameraInfo = context.cameraInfo,
            targetFps = resolvedSelected
        )
    }

    override fun onShutterClick(context: CameraCaptureContext) {
        if (!context.uiState.isVideoRecordingSupported) {
            host.showUserMessage("Slow-motion recording unavailable on this sensor")
            return
        }
        if (context.uiState.isRecordingVideo) {
            host.stopVideoSessionRecording()
        } else {
            host.startVideoSessionRecording(context.mediaCaptureManager, "StuDO_SLO_")
        }
    }

    override fun onShutterRelease() = Unit

    override fun release() {
        if (host.currentUiState.isRecordingVideo) {
            host.stopVideoSessionRecording()
        }
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    fun applySelectedFramerate(fps: Int) {
        val info = host.getActiveCameraInfo()
        val supported = if (info != null) {
            querySupportedSlowMotionFps(info)
        } else {
            host.currentUiState.supportedSlowMotionFps
        }
        val target = if (supported.contains(fps)) fps else (supported.firstOrNull() ?: 60)
        val hasHighSpeed = supported.any { it >= 120 }

        host.updateUiState {
            val changed = it.selectedSlowMotionFps != target
            it.copy(
                supportedSlowMotionFps = supported,
                selectedSlowMotionFps = target,
                isSlowMotionFallback60 = !hasHighSpeed,
                viewfinderRebindKey = if (changed && it.cameraMode == CameraMode.SLOW_MOTION) {
                    it.viewfinderRebindKey + 1
                } else {
                    it.viewfinderRebindKey
                }
            )
        }

        val control = host.getActiveCameraControl()
        if (control != null && info != null) {
            applyHighSpeedFpsToControl(control, info, target)
        }
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    fun applyHighSpeedFpsToControl(
        cameraControl: CameraControl,
        cameraInfo: CameraInfo,
        targetFps: Int
    ) {
        try {
            val targetRange = resolveBestTargetFpsRange(cameraInfo, targetFps) ?: return
            val c2Control = Camera2CameraControl.from(cameraControl)
            val options = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, targetRange)
                .build()
            c2Control.setCaptureRequestOptions(options)
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to apply high-speed FPS range via Camera2Interop: ${t.message}")
        }
    }

    companion object {
        private const val TAG = "SlowMotionController"

        @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
        fun querySupportedSlowMotionFps(cameraInfo: CameraInfo): List<Int> {
            return try {
                val c2Info = Camera2CameraInfo.from(cameraInfo)
                val map = c2Info.getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val aeRanges = c2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                    ?: emptyArray()
                val hsRanges = try {
                    map?.highSpeedVideoFpsRanges ?: emptyArray()
                } catch (_: Throwable) {
                    emptyArray()
                }

                val can240 = (hsRanges.any { it.upper >= 240 } || aeRanges.any { it.upper >= 240 }) &&
                    (VideoEncoderUtil.isResolutionAndFpsSupported(1280, 720, 240) ||
                        VideoEncoderUtil.isResolutionAndFpsSupported(640, 480, 240))
                val can120 = (hsRanges.any { it.upper >= 120 } || aeRanges.any { it.upper >= 120 }) &&
                    (VideoEncoderUtil.isResolutionAndFpsSupported(1280, 720, 120) ||
                        VideoEncoderUtil.isResolutionAndFpsSupported(1920, 1080, 120))

                buildList {
                    if (can240) add(240)
                    if (can120) add(120)
                    // Always expose 60 FPS (primary if 60 is the max or graceful fallback when 120/240 unsupported)
                    add(60)
                }
            } catch (_: Throwable) {
                listOf(60)
            }
        }

        @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
        fun resolveBestTargetFpsRange(cameraInfo: CameraInfo, desiredFps: Int): Range<Int>? {
            return try {
                val c2Info = Camera2CameraInfo.from(cameraInfo)
                val map = c2Info.getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val aeRanges = c2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                    ?: emptyArray()
                val hsRanges = try {
                    map?.highSpeedVideoFpsRanges ?: emptyArray()
                } catch (_: Throwable) {
                    emptyArray()
                }
                val allRanges = (hsRanges.toList() + aeRanges.toList()).distinct()

                allRanges.firstOrNull { it.lower == desiredFps && it.upper == desiredFps }
                    ?: allRanges.firstOrNull { it.upper == desiredFps }
                    ?: allRanges.firstOrNull { it.upper >= desiredFps }
                    ?: allRanges.filter { it.upper >= 60 }.maxByOrNull { it.upper }
                    ?: allRanges.maxByOrNull { it.upper }
            } catch (_: Throwable) {
                null
            }
        }
    }
}
