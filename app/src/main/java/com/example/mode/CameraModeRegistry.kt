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

    private val controllers: Map<CameraMode, CameraModeController> = mapOf(
        CameraMode.PHOTO to photoController,
        CameraMode.PORTRAIT to portraitController,
        CameraMode.NIGHT to nightController,
        CameraMode.PRO to proController,
        CameraMode.VIDEO to videoController,
        CameraMode.PANORAMA to panoramaController,
        CameraMode.TIMELAPSE to timelapseController,
        CameraMode.SLOW_MOTION to slowMotionController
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
