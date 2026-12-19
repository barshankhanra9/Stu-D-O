package com.example.mode

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.Log
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import com.example.R
import com.example.data.MediaCaptureManager
import com.example.model.CameraMode
import com.example.spotcolor.SpotColorGLSurfaceView
import com.example.spotcolor.SpotColorShader
import com.example.util.AspectRatioCropUtil
import com.example.util.CameraMetadataUtil
import com.example.util.GlVideoRecorder
import com.example.util.RealCameraMetadata
import com.example.util.WatermarkPainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class SpotColorModeController(
    private val host: ModeControllerHost,
    override val mode: CameraMode
) : CameraModeController {

    @Volatile
    private var glSurfaceView: SpotColorGLSurfaceView? = null

    @Volatile
    private var imageCaptureRef: ImageCapture? = null

    @Volatile
    private var activeRecorder: GlVideoRecorder? = null

    private var timerJob: Job? = null
    private var tempVideoFile: File? = null
    private var activeMediaCaptureManager: MediaCaptureManager? = null

    fun attachGlView(view: SpotColorGLSurfaceView?) {
        glSurfaceView = view
    }

    override fun bindUseCases(context: CameraBindContext) {
        host.clearProSettingsFromCamera()
        imageCaptureRef = context.imageCapture
    }

    override fun onShutterClick(context: CameraCaptureContext) {
        val state = host.currentUiState
        if (state.isSpotColorEncoding) return

        if (mode == CameraMode.SPOT_COLOR_VIDEO) {
            val glView = glSurfaceView ?: run {
                host.showUserMessage("Spot Color viewfinder is initializing")
                return
            }
            if (state.isRecordingVideo) {
                stopAndFinalizeSpotVideo(context.mediaCaptureManager, glView)
            } else {
                startSpotVideo(context.mediaCaptureManager, glView)
            }
        } else {
            captureSpotColorPhoto(context.mediaCaptureManager)
        }
    }

    override fun onShutterRelease() = Unit

    fun pauseOrResumeRecording() {
        val state = host.currentUiState
        if (!state.isRecordingVideo || mode != CameraMode.SPOT_COLOR_VIDEO) return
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
        glSurfaceView = null
        imageCaptureRef = null
    }

    fun hasActiveRecording(): Boolean =
        mode == CameraMode.SPOT_COLOR_VIDEO && (host.currentUiState.isRecordingVideo || activeRecorder != null)

    fun gracefulStopAndSave(mediaCaptureManager: MediaCaptureManager): Boolean {
        if (!hasActiveRecording() || host.currentUiState.isSpotColorEncoding) return false
        val glView = glSurfaceView ?: return false
        stopAndFinalizeSpotVideo(mediaCaptureManager, glView)
        return true
    }

    private fun captureSpotColorPhoto(mediaCaptureManager: MediaCaptureManager) {
        val state = host.currentUiState
        if (state.isCapturing) return
        val ic = imageCaptureRef
        if (ic == null) {
            host.showUserMessage("Camera capture is not ready")
            return
        }
        if (!mediaCaptureManager.hasSufficientStorage()) {
            host.showUserMessage("Insufficient storage space")
            return
        }

        val tempDir = File(host.appContext.cacheDir, "spot_photo_tmp").apply { mkdirs() }
        val tempJpeg = File(tempDir, "spot_${System.currentTimeMillis()}.jpg")

        val isFront = state.lensFacing == androidx.camera.core.CameraSelector.LENS_FACING_FRONT
        val metadata = ImageCapture.Metadata().apply {
            if (isFront && state.isSelfieMirrorEnabled) {
                isReversedHorizontal = true
            }
        }
        val outputOptions = ImageCapture.OutputFileOptions.Builder(tempJpeg)
            .setMetadata(metadata)
            .build()

        host.updateUiState {
            it.copy(isCapturing = true)
        }

        val saveToken = com.example.data.AppCaptureSaveCoordinator.beginExternalSave()

        try {
            ic.takePicture(
                outputOptions,
                sharedCaptureExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onCaptureStarted() {
                        host.scope.launch(Dispatchers.Main) {
                            host.triggerHaptic()
                            host.playShutterSound()
                            host.updateUiState {
                                it.copy(shutterFlashTrigger = System.currentTimeMillis())
                            }
                        }
                    }

                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave(
                            label = "spot_color_photo",
                            onFinished = { com.example.data.AppCaptureSaveCoordinator.completeExternalSave(saveToken) }
                        ) {
                            var rawBitmap: Bitmap? = null
                            var uprightBitmap: Bitmap? = null
                            var croppedBitmap: Bitmap? = null
                            var spotBitmap: Bitmap? = null
                            var finalBitmap: Bitmap? = null
                            var savedUri: android.net.Uri? = null
                            val displayName = "StuDO_SPOT_${System.currentTimeMillis()}.jpg"

                            try {
                                val exif = ExifInterface(tempJpeg.absolutePath)
                                val exifOrientation = exif.getAttributeInt(
                                    ExifInterface.TAG_ORIENTATION,
                                    ExifInterface.ORIENTATION_NORMAL
                                )
                                val realMeta: RealCameraMetadata = CameraMetadataUtil.extract(exif)

                                rawBitmap = BitmapFactory.decodeFile(tempJpeg.absolutePath)
                                    ?: throw IllegalStateException("Failed to decode captured JPEG")
                                uprightBitmap = normalizeOrientation(rawBitmap, exifOrientation)

                                val latestState = host.currentUiState
                                val fullAspect = if (latestState.fullScreenAspectRatio > 0f) {
                                    latestState.fullScreenAspectRatio
                                } else {
                                    9f / 20f
                                }
                                val cropRect = AspectRatioCropUtil.computeCenterCropRect(
                                    width = uprightBitmap.width,
                                    height = uprightBitmap.height,
                                    aspectRatio = latestState.aspectRatio,
                                    fullScreenAspectRatio = fullAspect
                                )
                                croppedBitmap = if (cropRect != null) {
                                    Bitmap.createBitmap(
                                        uprightBitmap,
                                        cropRect.left,
                                        cropRect.top,
                                        cropRect.width(),
                                        cropRect.height()
                                    )
                                } else {
                                    uprightBitmap
                                }

                                spotBitmap = SpotColorShader.applySpotColorToBitmap(
                                    source = croppedBitmap,
                                    targetHueDegrees = latestState.spotColorHueDegrees,
                                    tolerancePercent = latestState.spotColorTolerancePercent
                                )

                                finalBitmap = if (latestState.watermarkConfig.isEnabled) {
                                    WatermarkPainter.applyWatermark(
                                        source = spotBitmap,
                                        config = latestState.watermarkConfig,
                                        metadata = realMeta.copy(
                                            resolutionText = "${spotBitmap.width}×${spotBitmap.height}"
                                        ),
                                        context = host.appContext,
                                        recycleSource = false
                                    )
                                } else {
                                    spotBitmap
                                }

                                savedUri = withContext(Dispatchers.IO) {
                                    mediaCaptureManager.saveBitmapToGallery(
                                        bitmap = finalBitmap,
                                        filenamePrefix = "StuDO_SPOT_",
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
                                        message = host.appContext.getString(R.string.spot_photo_saved)
                                    )
                                }
                            } catch (t: Throwable) {
                                Log.e(TAG, "Spot Color photo processing failed", t)
                            } finally {
                                listOf(finalBitmap, spotBitmap, croppedBitmap, uprightBitmap, rawBitmap)
                                    .distinct()
                                    .forEach { bmp ->
                                        try {
                                            if (bmp != null && !bmp.isRecycled) bmp.recycle()
                                        } catch (_: Throwable) {}
                                    }
                                try { tempJpeg.delete() } catch (_: Throwable) {}
                            }

                            withContext(Dispatchers.Main) {
                                host.updateUiState { it.copy(isCapturing = false) }
                                if (savedUri != null) {
                                    host.onExternalMediaSaved(
                                        uri = savedUri,
                                        isVideo = false,
                                        displayName = displayName,
                                        message = host.appContext.getString(R.string.spot_photo_saved)
                                    )
                                } else {
                                    host.showUserMessage("Failed to save Spot Color photo")
                                }
                            }
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        com.example.data.AppCaptureSaveCoordinator.completeExternalSave(saveToken)
                        try { tempJpeg.delete() } catch (_: Throwable) {}
                        host.scope.launch(Dispatchers.Main) {
                            host.updateUiState { it.copy(isCapturing = false) }
                            host.showUserMessage(exception.message ?: "Spot Color capture failed")
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            com.example.data.AppCaptureSaveCoordinator.completeExternalSave(saveToken)
            try { tempJpeg.delete() } catch (_: Throwable) {}
            host.updateUiState { it.copy(isCapturing = false) }
            host.showUserMessage(t.message ?: "Spot Color capture failed")
        }
    }

    private fun startSpotVideo(
        mediaCaptureManager: MediaCaptureManager,
        glView: SpotColorGLSurfaceView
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

        val tempDir = File(host.appContext.cacheDir, "spot_vid_tmp").apply { mkdirs() }
        val file = File(tempDir, "spot_${System.currentTimeMillis()}.mp4")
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
            host.showUserMessage("Could not start Spot Color video encoder")
            return
        }

        activeRecorder = recorder
        host.updateUiState {
            it.copy(
                isRecordingVideo = true,
                isRecordingPaused = false,
                recordingDurationSeconds = 0L,
                isSpotColorEncoding = false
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

    private fun stopAndFinalizeSpotVideo(
        mediaCaptureManager: MediaCaptureManager,
        glView: SpotColorGLSurfaceView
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
                isSpotColorEncoding = true
            )
        }

        val fileToFallback = tempVideoFile
        tempVideoFile = null
        val saveToken = com.example.data.AppCaptureSaveCoordinator.beginExternalSave()

        glView.stopVideoRecording { recorded ->
            val fileToSave = recorded?.file ?: fileToFallback
            val displayName = "StuDO_SPOT_${System.currentTimeMillis()}.mp4"

            com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave(
                label = "spot_color_video",
                onFinished = { com.example.data.AppCaptureSaveCoordinator.completeExternalSave(saveToken) }
            ) {
                var savedUri: android.net.Uri? = null
                try {
                    if (recorded != null && recorded.file.exists() && recorded.file.length() > 0L) {
                        savedUri = manager.saveVideoFileToGallery(
                            sourceFile = recorded.file,
                            filenamePrefix = "StuDO_SPOT_",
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
                                message = host.appContext.getString(R.string.spot_video_saved)
                            )
                        }
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Failed saving Spot Color video MP4", t)
                } finally {
                    try { fileToSave?.delete() } catch (_: Throwable) {}
                }

                withContext(Dispatchers.Main) {
                    host.updateUiState {
                        it.copy(
                            isRecordingVideo = false,
                            isRecordingPaused = false,
                            recordingDurationSeconds = 0L,
                            isSpotColorEncoding = false
                        )
                    }
                    if (savedUri != null) {
                        host.onExternalMediaSaved(
                            uri = savedUri,
                            isVideo = true,
                            displayName = displayName,
                            message = host.appContext.getString(R.string.spot_video_saved)
                        )
                    } else {
                        host.showUserMessage("Spot Color video cancelled (no frames recorded)")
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
            glSurfaceView?.cancelVideoRecording() ?: rec?.cancelAndDelete()
            try { orphanedTemp?.delete() } catch (_: Throwable) {}
            host.updateUiState {
                it.copy(
                    isRecordingVideo = false,
                    isRecordingPaused = false,
                    recordingDurationSeconds = 0L,
                    isSpotColorEncoding = false,
                    isCapturing = false
                )
            }
        }
    }

    private fun normalizeOrientation(src: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return src
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    companion object {
        private const val TAG = "SpotColorController"
        private val sharedCaptureExecutor = Executors.newSingleThreadExecutor()
    }
}
