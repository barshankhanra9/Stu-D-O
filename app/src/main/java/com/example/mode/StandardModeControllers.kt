package com.example.mode

import com.example.model.CameraMode

class PhotoModeController(
    private val host: ModeControllerHost
) : CameraModeController {
    override val mode: CameraMode = CameraMode.PHOTO

    override fun bindUseCases(context: CameraBindContext) {
        host.clearProSettingsFromCamera()
    }

    override fun onShutterClick(context: CameraCaptureContext) {
        host.dispatchStandardPhotoCapture(context.mediaCaptureManager)
    }

    override fun onShutterRelease() = Unit

    override fun release() = Unit
}

class PortraitModeController(
    private val host: ModeControllerHost
) : CameraModeController {
    override val mode: CameraMode = CameraMode.PORTRAIT

    override fun bindUseCases(context: CameraBindContext) {
        host.clearProSettingsFromCamera()
    }

    override fun onShutterClick(context: CameraCaptureContext) {
        host.dispatchStandardPhotoCapture(context.mediaCaptureManager)
    }

    override fun onShutterRelease() = Unit

    override fun release() = Unit
}

class NightModeController(
    private val host: ModeControllerHost
) : CameraModeController {
    override val mode: CameraMode = CameraMode.NIGHT

    override fun bindUseCases(context: CameraBindContext) {
        host.clearProSettingsFromCamera()
    }

    override fun onShutterClick(context: CameraCaptureContext) {
        host.dispatchStandardPhotoCapture(context.mediaCaptureManager)
    }

    override fun onShutterRelease() = Unit

    override fun release() = Unit
}

/**
 * Pro Mode controller completely isolated from Photo Mode's STANDARD / HI-RES CapturePriority
 * and UHR presets. Always binds ImageCapture in CAPTURE_MODE_MINIMIZE_LATENCY paired with
 * manual Camera2Interop controls (ISO, Shutter Speed, Focus, White Balance) and unlocks
 * shutter immediately on capture start while JPEG/DNG serialization runs asynchronously.
 */
class ProModeController(
    private val host: ModeControllerHost
) : CameraModeController {
    override val mode: CameraMode = CameraMode.PRO

    override fun bindUseCases(context: CameraBindContext) {
        host.applyProSettingsToCamera()
    }

    override fun onShutterClick(context: CameraCaptureContext) {
        host.dispatchStandardPhotoCapture(context.mediaCaptureManager)
    }

    override fun onShutterRelease() = Unit

    override fun release() {
        host.clearProSettingsFromCamera()
    }
}

class VideoModeController(
    private val host: ModeControllerHost
) : CameraModeController {
    override val mode: CameraMode = CameraMode.VIDEO

    override fun bindUseCases(context: CameraBindContext) {
        host.applyVideoSettingsToCamera()
    }

    override fun onShutterClick(context: CameraCaptureContext) {
        if (!context.uiState.isVideoRecordingSupported) {
            host.showUserMessage("Video recording is unavailable on this sensor")
            return
        }
        if (context.uiState.isRecordingVideo) {
            host.stopVideoSessionRecording()
        } else {
            host.startVideoSessionRecording(context.mediaCaptureManager, "StuDO_VID_")
        }
    }

    override fun onShutterRelease() = Unit

    override fun release() {
        if (host.currentUiState.isRecordingVideo) {
            host.stopVideoSessionRecording()
        }
    }
}
