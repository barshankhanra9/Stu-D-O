package com.example.mode

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.camera.core.Camera
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraInfo
import androidx.camera.core.ImageCapture
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.VideoCapture
import com.example.data.CameraSensorCapability
import com.example.data.MediaCaptureManager
import com.example.model.CameraMode
import com.example.model.CameraUiState
import kotlinx.coroutines.CoroutineScope

data class CameraBindContext(
    val camera: Camera,
    val cameraProvider: ProcessCameraProvider,
    val cameraControl: CameraControl,
    val cameraInfo: CameraInfo,
    val imageCapture: ImageCapture?,
    val videoCapture: VideoCapture<*>?,
    val uiState: CameraUiState,
    val activeCapability: CameraSensorCapability?
)

data class CameraCaptureContext(
    val mediaCaptureManager: MediaCaptureManager,
    val uiState: CameraUiState
)

interface ModeControllerHost {
    val appContext: Context
    val scope: CoroutineScope
    val currentUiState: CameraUiState
    fun updateUiState(transform: (CameraUiState) -> CameraUiState)
    fun getActiveCapability(): CameraSensorCapability?
    fun getActiveCameraControl(): CameraControl?
    fun getActiveCameraInfo(): CameraInfo?
    fun dispatchStandardPhotoCapture(mediaCaptureManager: MediaCaptureManager)
    fun startVideoSessionRecording(
        mediaCaptureManager: MediaCaptureManager,
        filenamePrefix: String = "StuDO_VID_"
    )
    fun stopVideoSessionRecording()
    fun applyProSettingsToCamera()
    fun clearProSettingsFromCamera()
    fun applyVideoSettingsToCamera()
    fun captureLatestFrameBitmap(): Bitmap?
    fun onExternalMediaSaved(
        uri: Uri,
        isVideo: Boolean,
        displayName: String,
        message: String
    )
    fun triggerHaptic()
    fun triggerClockTickHaptic()
    fun triggerHeavyClickHaptic() { triggerClockTickHaptic() }
    fun playShutterSound()
    fun showUserMessage(message: String)
    fun onInstantThumbnailPreview(bitmap: Bitmap)
    fun triggerSportsShutterFeedback() {}
    fun grabLatestSportsFrame(): YuvFrameSnapshot? = null
    fun drainSportsPreCaptureFrames(excludeAtOrAfterTimestampNs: Long = Long.MAX_VALUE): List<YuvFrameSnapshot> = emptyList()
    fun releaseSportsFrame(snapshot: YuvFrameSnapshot) {}
    fun dispatchSportsSingleYuvCapture(
        mediaCaptureManager: MediaCaptureManager,
        snapshot: YuvFrameSnapshot
    ) {}
    fun startSportsBurstSession(
        mediaCaptureManager: MediaCaptureManager,
        burstGroupId: String,
        initialFrames: List<YuvFrameSnapshot>
    ) {}
    fun appendSportsBurstFrame(
        mediaCaptureManager: MediaCaptureManager,
        burstGroupId: String,
        frameIndex: Int,
        snapshot: YuvFrameSnapshot
    ) {}
    fun finalizeSportsBurstSession(
        mediaCaptureManager: MediaCaptureManager,
        burstGroupId: String
    ) {}
    fun dispatchSportsShot(
        mediaCaptureManager: MediaCaptureManager,
        isBurstFrame: Boolean,
        onCaptureStarted: () -> Unit,
        onCaptureFinished: (isSuccess: Boolean) -> Unit
    )
    fun getLastAutoExposureTimeNs(): Long
    fun getLastAutoIso(): Int
    fun grabLatestPanoramaFrame(): YuvFrameSnapshot? = null
    fun releasePanoramaFrame(snapshot: YuvFrameSnapshot) {}
    fun onPanoramaPreviewUpdated(bitmap: Bitmap?) {}
    fun getTargetRotation(): Int = android.view.Surface.ROTATION_0
}

interface CameraModeController {
    val mode: CameraMode

    fun bindUseCases(context: CameraBindContext)

    fun onShutterClick(context: CameraCaptureContext)

    fun onShutterPress(context: CameraCaptureContext) {}

    fun onShutterRelease()

    fun release()
}
