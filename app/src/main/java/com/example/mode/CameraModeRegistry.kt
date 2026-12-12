package com.example.mode

import com.example.model.CameraMode

class CameraModeRegistry(
    host: ModeControllerHost
) {
    val photoController = PhotoModeController(host)
    val portraitController = PortraitModeController(host)
    val nightController = NightModeController(host)
    val proController = ProModeController(host)
    val videoController = VideoModeController(host)
    val panoramaController = PanoramaModeController(host)
    val timelapseController = TimelapseModeController(host)
    val slowMotionController = SlowMotionModeController(host)
    val sportsController = SportsModeController(host)
    private val dualSessionCoordinator = DualCameraSessionCoordinator(host)
    val dualPhotoController = DualCaptureModeController(host, CameraMode.DUAL_PHOTO, dualSessionCoordinator)
    val dualVideoController = DualCaptureModeController(host, CameraMode.DUAL_VIDEO, dualSessionCoordinator)
    val spotColorPhotoController = SpotColorModeController(host, CameraMode.SPOT_COLOR_PHOTO)
    val spotColorVideoController = SpotColorModeController(host, CameraMode.SPOT_COLOR_VIDEO)

    private val controllers: Map<CameraMode, CameraModeController> = mapOf(
        CameraMode.PHOTO to photoController,
        CameraMode.PORTRAIT to portraitController,
        CameraMode.NIGHT to nightController,
        CameraMode.PRO to proController,
        CameraMode.VIDEO to videoController,
        CameraMode.PANORAMA to panoramaController,
        CameraMode.TIMELAPSE to timelapseController,
        CameraMode.SLOW_MOTION to slowMotionController,
        CameraMode.SPORTS to sportsController,
        CameraMode.DUAL_PHOTO to dualPhotoController,
        CameraMode.DUAL_VIDEO to dualVideoController,
        CameraMode.SPOT_COLOR_PHOTO to spotColorPhotoController,
        CameraMode.SPOT_COLOR_VIDEO to spotColorVideoController
    )

    fun getController(mode: CameraMode): CameraModeController {
        return controllers[mode] ?: photoController
    }

    fun releaseAll() {
        controllers.values.forEach { controller ->
            try {
                controller.release()
            } catch (_: Throwable) {}
        }
    }
}
