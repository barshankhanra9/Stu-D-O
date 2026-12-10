package com.example.mode

import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import com.example.R
import com.example.data.MediaCaptureManager
import com.example.dual.DualCaptureGLSurfaceView
import com.example.model.CameraMode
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class DualCaptureModeController(
    private val host: ModeControllerHost,
    override val mode: CameraMode
) : CameraModeController {

    @Volatile
    private var glSurfaceView: DualCaptureGLSurfaceView? = null

    @Volatile
    private var activeRecorder: GlVideoRecorder? = null

    private var timerJob: Job? = null
    private var tempVideoFile: File? = null
    private var activeMediaCaptureManager: MediaCaptureManager? = null

    fun attachGlView(view: DualCaptureGLSurfaceView?) {
        glSurfaceView = view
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

        val glView = glSurfaceView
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
        glSurfaceView = null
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
        glView.captureCompositeBitmap(
            aspectRatio = state.aspectRatio,
            fullScreenAspectRatio = fullScreenAspect
        ) { compositeBitmap ->
            if (compositeBitmap == null) {
                host.scope.launch(Dispatchers.Main) {
                    host.updateUiState { it.copy(isCapturing = false) }
                    host.showUserMessage("Unable to capture dual frame")
                }
                return@captureCompositeBitmap
            }

            host.scope.launch(Dispatchers.Default) {
                var finalBitmap: Bitmap = compositeBitmap
                var savedUri: android.net.Uri? = null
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
                            displayName = "StuDO_DUAL_${System.currentTimeMillis()}.jpg",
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

        glView.stopVideoRecording { recorded ->
            val fileToSave = recorded?.file ?: tempVideoFile
            tempVideoFile = null

            host.scope.launch(Dispatchers.IO) {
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
                            displayName = "StuDO_DUAL_${System.currentTimeMillis()}.mp4",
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
        activeRecorder = null
        glSurfaceView?.cancelVideoRecording() ?: rec?.cancelAndDelete()
        try { tempVideoFile?.delete() } catch (_: Throwable) {}
        tempVideoFile = null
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

    companion object {
        private const val TAG = "DualCaptureController"
    }
}
