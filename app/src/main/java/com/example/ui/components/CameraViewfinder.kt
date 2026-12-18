package com.example.ui.components

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.os.Build
import android.view.OrientationEventListener
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.MeteringPointFactory
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.util.CameraLiveFilterEngine
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.dual.DualCaptureGLSurfaceView
import com.example.spotcolor.SpotColorGLSurfaceView
import com.example.spotcolor.SpotColorSample
import com.example.ui.theme.GlassCoolBlueSpecular
import com.example.ui.theme.GlassWarmAmberSpecular
import com.example.model.CameraFilter
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.CaptureAspectRatio
import com.example.model.CapturePriority
import com.example.model.DualCaptureLayout
import com.example.model.FlashMode
import com.example.model.GridOption
import com.example.model.PortraitCaptureTier
import com.example.model.PortraitDepthSource
import com.example.model.PortraitPreviewStrategy
import com.example.model.PortraitQualityTier
import com.example.model.ScreenFlashMode
import com.example.model.VideoCodecOption
import com.example.model.VideoFpsOption
import com.example.model.VideoQualityOption
import com.example.night.NightPipelineManager
import com.example.portrait.PortraitLiveBlurGLSurfaceView
import com.example.portrait.PortraitPipelineManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private data class CameraCoreBindingConfig(
    val lensFacing: Int,
    val selectedCameraId: String? = null,
    val aspectRatio: CaptureAspectRatio,
    val hardwareBindAspectRatio: CaptureAspectRatio = aspectRatio,
    val isVideoMode: Boolean,
    val isSlowMotionMode: Boolean = false,
    val selectedSlowMotionFps: Int = 60,
    val isPortraitMode: Boolean,
    val isNightMode: Boolean = false,
    val isProMode: Boolean = false,
    val isPanoramaMode: Boolean = false,
    val isSportsStreamPriority: Boolean = false,
    val isDualMode: Boolean = false,
    val isSpotColorMode: Boolean = false,
    val isSpotColorVideo: Boolean = false,
    val isHdrEnabled: Boolean = false,
    val isRawOffForHdr: Boolean = true,
    val isFlashOffForZsl: Boolean = true,
    val capturePriority: CapturePriority?,
    val videoQuality: VideoQualityOption?,
    val videoFps: VideoFpsOption?,
    val videoCodec: VideoCodecOption?,
    val isVideoStabilizationEnabled: Boolean?,
    val targetCaptureSize: android.util.Size?,
    val viewfinderRebindKey: Long
)

private data class CameraBindingRequest(
    val core: CameraCoreBindingConfig,
    val isAnalysisNeeded: Boolean
)

private data class ViewfinderEdgeColors(
    val top: Color = Color.Black,
    val bottom: Color = Color.Black,
    val left: Color = Color.Black,
    val right: Color = Color.Black
)

private fun sampleViewfinderEdgeColors(bmp: Bitmap): ViewfinderEdgeColors {
    if (bmp.isRecycled) return ViewfinderEdgeColors()
    val w = bmp.width
    val h = bmp.height
    if (w <= 0 || h <= 0) return ViewfinderEdgeColors()
    val pixels = IntArray(w * h)
    bmp.getPixels(pixels, 0, w, 0, 0, w, h)

    fun avgRegion(xStart: Int, xEnd: Int, yStart: Int, yEnd: Int): Color {
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        for (y in yStart until yEnd) {
            val row = y * w
            for (x in xStart until xEnd) {
                val px = pixels[row + x]
                rSum += (px ushr 16) and 0xFF
                gSum += (px ushr 8) and 0xFF
                bSum += px and 0xFF
                count++
            }
        }
        if (count == 0L) return Color.Black
        return Color(
            red = (rSum / count).toInt().coerceIn(0, 255),
            green = (gSum / count).toInt().coerceIn(0, 255),
            blue = (bSum / count).toInt().coerceIn(0, 255)
        )
    }

    val bandY = minOf(4, h)
    val bandX = minOf(4, w)
    return ViewfinderEdgeColors(
        top = avgRegion(0, w, 0, bandY),
        bottom = avgRegion(0, w, (h - bandY).coerceAtLeast(0), h),
        left = avgRegion(0, bandX, 0, h),
        right = avgRegion((w - bandX).coerceAtLeast(0), w, 0, h)
    )
}

private class ViewfinderSessionHolder {
    var cameraProvider: ProcessCameraProvider? = null
    var boundCamera: androidx.camera.core.Camera? = null
    var boundPreview: Preview? = null
    var boundSecondaryPreview: Preview? = null
    var boundImageCapture: ImageCapture? = null
    var boundVideoCapture: VideoCapture<*>? = null
    var boundImageAnalysis: ImageAnalysis? = null
    var boundConfig: CameraBindingRequest? = null
    var analysisExecutor: java.util.concurrent.Executor? = null
    var cameraStateObserver: Observer<CameraState>? = null
    var boundCameraStateLiveData: androidx.lifecycle.LiveData<CameraState>? = null
    var orientationEventListener: OrientationEventListener? = null
    val isDisposed = AtomicBoolean(false)
    val isAnalysisPaused = AtomicBoolean(false)
    val isHistogramActive = AtomicBoolean(false)
    val isBackdropActive = AtomicBoolean(false)
    val isPortraitActive = AtomicBoolean(false)
    val isSportsModeActive = AtomicBoolean(false)
    val isPanoramaCapturingActive = AtomicBoolean(false)
    val portraitBlurIntensity = AtomicReference(0.62f)
    val portraitFocusX = AtomicReference<Float?>(null)
    val portraitFocusY = AtomicReference<Float?>(null)
    val portraitQualityTier = AtomicReference(PortraitQualityTier.BALANCED)
    val portraitFilter = AtomicReference(CameraFilter.NATURAL)
    val isFrontCamera = AtomicBoolean(false)
    val isGestureBlocked = AtomicBoolean(false)
    val isScreenFlashOverlayActive = AtomicBoolean(false)
    val isProPeakingActive = AtomicBoolean(false)
    val isProZebraActive = AtomicBoolean(false)
    val proPeakingColorArgb = AtomicInteger(com.example.model.FocusPeakingColor.CYAN.argb)
    val proPeakingThreshold = AtomicInteger(com.example.model.FocusPeakingSensitivity.MEDIUM.gradientThreshold)
    val proZebraLumaThreshold = AtomicInteger(com.example.model.ZebraThreshold.IRE_95.lumaThreshold)
    var isSurfaceProviderAttached: Boolean = false
    var isDirectDualCameraActive: Boolean = false

    fun currentlyBoundUseCases(): List<androidx.camera.core.UseCase> {
        return listOfNotNull(boundPreview, boundSecondaryPreview, boundImageCapture, boundVideoCapture, boundImageAnalysis)
    }

    fun clearCameraStateObserver() {
        cameraStateObserver?.let { obs ->
            try {
                boundCameraStateLiveData?.removeObserver(obs)
            } catch (_: Throwable) {}
        }
        cameraStateObserver = null
        boundCameraStateLiveData = null
    }

    fun clearAnalysis() {
        try {
            boundImageAnalysis?.clearAnalyzer()
        } catch (_: Throwable) {}
        val exec = analysisExecutor
        if (exec is ExecutorService) {
            try {
                exec.shutdownNow()
            } catch (_: Throwable) {}
        }
        analysisExecutor = null
        boundImageAnalysis = null
    }
}

private suspend fun com.google.common.util.concurrent.ListenableFuture<ProcessCameraProvider>.awaitProvider(
    executor: java.util.concurrent.Executor
): ProcessCameraProvider = suspendCancellableCoroutine { cont ->
    addListener(
        {
            try {
                if (cont.isActive) {
                    cont.resume(get())
                }
            } catch (e: Throwable) {
                if (cont.isActive) {
                    cont.resumeWithException(e)
                }
            }
        },
        executor
    )
}

private inline fun runOnMainThreadSafe(crossinline action: () -> Unit) {
    val mainLooper = android.os.Looper.getMainLooper()
    if (android.os.Looper.myLooper() == mainLooper) {
        try {
            action()
        } catch (_: Throwable) {}
    } else {
        android.os.Handler(mainLooper).post {
            try {
                action()
            } catch (_: Throwable) {}
        }
    }
}

private suspend fun awaitViewAttachedAndLaidOut(view: View) {
    if (view.isAttachedToWindow && view.width > 0 && view.height > 0) return
    withTimeoutOrNull(150L) {
        suspendCancellableCoroutine<Unit> { cont ->
            val finished = AtomicBoolean(false)
            lateinit var attachListener: View.OnAttachStateChangeListener
            lateinit var layoutListener: View.OnLayoutChangeListener
            fun cleanup() {
                runOnMainThreadSafe {
                    view.removeOnAttachStateChangeListener(attachListener)
                    view.removeOnLayoutChangeListener(layoutListener)
                }
            }
            fun tryResume() {
                if (view.isAttachedToWindow && view.width > 0 && view.height > 0 && finished.compareAndSet(false, true)) {
                    cleanup()
                    if (cont.isActive) cont.resume(Unit)
                }
            }
            attachListener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = tryResume()
                override fun onViewDetachedFromWindow(v: View) {}
            }
            layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                tryResume()
            }
            runOnMainThreadSafe {
                if (!finished.get()) {
                    view.addOnAttachStateChangeListener(attachListener)
                    view.addOnLayoutChangeListener(layoutListener)
                    tryResume()
                }
            }
            cont.invokeOnCancellation {
                finished.set(true)
                cleanup()
            }
        }
    }
}

private suspend fun awaitCameraClosed(camera: androidx.camera.core.Camera) {
    awaitCameraStateClosed(camera.cameraInfo.cameraState, timeoutMs = 500L)
}

internal suspend fun awaitCameraStateClosed(
    stateLiveData: androidx.lifecycle.LiveData<CameraState>,
    timeoutMs: Long = 500L
) {
    if (stateLiveData.value?.type == CameraState.Type.CLOSED) return
    withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine<Unit> { cont ->
            val finished = AtomicBoolean(false)
            lateinit var observer: Observer<CameraState>
            observer = Observer { state ->
                if (state.type == CameraState.Type.CLOSED && finished.compareAndSet(false, true)) {
                    runOnMainThreadSafe {
                        stateLiveData.removeObserver(observer)
                    }
                    if (cont.isActive) cont.resume(Unit)
                }
            }
            runOnMainThreadSafe {
                if (!finished.get()) {
                    if (stateLiveData.value?.type == CameraState.Type.CLOSED && finished.compareAndSet(false, true)) {
                        if (cont.isActive) cont.resume(Unit)
                    } else {
                        stateLiveData.observeForever(observer)
                    }
                }
            }
            cont.invokeOnCancellation {
                finished.set(true)
                runOnMainThreadSafe {
                    stateLiveData.removeObserver(observer)
                }
            }
        }
    }
}

@Composable
fun CameraViewfinder(
    uiState: CameraUiState,
    onCameraBound: (androidx.camera.core.Camera, ProcessCameraProvider, ImageCapture?, VideoCapture<*>?) -> Unit,
    onStreamStateChanged: (Boolean) -> Unit,
    onPinchZoom: (Float) -> Unit,
    onTapToFocus: (MeteringPointFactory, Float, Float) -> Unit,
    onExposureChanged: (Int) -> Unit = {},
    onKeepFocusActive: () -> Unit = {},
    onDoubleTapResetFocusAndExposure: (Float, Float) -> Unit = { _, _ -> },
    onFocusDragStateChanged: (Boolean) -> Unit = {},
    onResolutionConfigured: ((android.util.Size) -> Unit)? = null,
    onCameraError: (String, Boolean) -> Unit = { _, _ -> },
    onTargetRotationChanged: (Int) -> Unit = {},
    onHistogramData: (List<Float>) -> Unit = {},
    onHistogramSampled: (com.example.model.HistogramData) -> Unit = {},
    onActiveLensFocalLengthChanged: (Float?, String?) -> Unit = { _, _ -> },
    onFullScreenAspectRatioChanged: (Float) -> Unit = {},
    onLowLightChanged: (Boolean) -> Unit = {},
    onScreenFlashApplyRequested: (Long, ImageCapture.ScreenFlashListener) -> Unit = { _, listener -> listener.onCompleted() },
    onScreenFlashClearRequested: () -> Unit = {},
    onPortraitStatusUpdate: ((Boolean, Int, PortraitDepthSource, PortraitQualityTier) -> Unit)? = null,
    onNormalizedFocusPoint: ((Float, Float) -> Unit)? = null,
    portraitPipelineManager: PortraitPipelineManager? = null,
    onPortraitOemExtensionChanged: (Boolean) -> Unit = {},
    nightPipelineManager: NightPipelineManager? = null,
    onNightBindingChanged: (Boolean, Long?) -> Unit = { _, _ -> },
    onHdrExtensionBindingChanged: (Boolean) -> Unit = {},
    onExposureTelemetry: ((Long, Int) -> Unit)? = null,
    onColorTransformTelemetry: ((android.hardware.camera2.params.ColorSpaceTransform?) -> Unit)? = null,
    orientationState: kotlinx.coroutines.flow.StateFlow<com.example.model.DeviceOrientationState>? = null,
    proAssistFrameState: kotlinx.coroutines.flow.StateFlow<com.example.util.ProAssistOverlayFrame?>? = null,
    onProAssistFrame: (com.example.util.ProAssistOverlayFrame?) -> Unit = {},
    onSnapshotProviderReady: ((() -> Bitmap?) -> Unit)? = null,
    onQuickThumbnailProviderReady: ((() -> Bitmap?) -> Unit)? = null,
    onFrameCaptureProviderReady: ((() -> Bitmap?) -> Unit)? = null,
    onHudBackdropBitmap: ((Bitmap?) -> Unit)? = null,
    onDualCaptureGlReady: (DualCaptureGLSurfaceView?) -> Unit = {},
    onDualCameraSupportChanged: (Boolean, String?) -> Unit = { _, _ -> },
    onDualCameraBindRequested: (suspend (ProcessCameraProvider, androidx.lifecycle.LifecycleOwner, DualCaptureGLSurfaceView, Int) -> com.example.mode.DualCameraBindResult)? = null,
    onDualCameraReleaseRequested: (suspend () -> Unit)? = null,
    onDualCameraReleaseImmediate: (() -> Unit)? = null,
    onDualPipOffsetChanged: (Offset) -> Unit = {},
    onSpotColorGlReady: (SpotColorGLSurfaceView?) -> Unit = {},
    onSpotColorSampled: (SpotColorSample, Float, Float) -> Unit = { _, _, _ -> },
    sportsFrameRingBuffer: com.example.mode.SportsFrameRingBuffer? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var previewViewInstance by remember { mutableStateOf<PreviewView?>(null) }
    var glPortraitViewInstance by remember { mutableStateOf<PortraitLiveBlurGLSurfaceView?>(null) }
    var glDualViewInstance by remember { mutableStateOf<DualCaptureGLSurfaceView?>(null) }
    var glSpotColorViewInstance by remember { mutableStateOf<SpotColorGLSurfaceView?>(null) }
    val session = remember { ViewfinderSessionHolder() }
    val shutterAlpha = remember { Animatable(0f) }
    val borderGlowAlpha = remember { Animatable(0f) }
    var lensSwitchSnapshot by remember { mutableStateOf<Bitmap?>(null) }
    val lensSwitchCrossfadeAlpha = remember { Animatable(0f) }
    var lastObservedCameraKey by remember { mutableStateOf<Pair<Int, String?>?>(null) }

    val latestUiState by rememberUpdatedState(uiState)
    val latestOnTapToFocus by rememberUpdatedState(onTapToFocus)
    val latestOnDoubleTapResetFocusAndExposure by rememberUpdatedState(onDoubleTapResetFocusAndExposure)
    val latestOnFocusDragStateChanged by rememberUpdatedState(onFocusDragStateChanged)
    val viewfinderHaptic = rememberStuDOHaptic(uiState.isHapticFeedbackEnabled)
    val latestOnCameraBound by rememberUpdatedState(onCameraBound)
    val latestOnStreamStateChanged by rememberUpdatedState(onStreamStateChanged)
    val latestOnResolutionConfigured by rememberUpdatedState(onResolutionConfigured)
    val latestOnCameraError by rememberUpdatedState(onCameraError)
    val latestOnTargetRotationChanged by rememberUpdatedState(onTargetRotationChanged)
    val latestOnHistogramData by rememberUpdatedState(onHistogramData)
    val latestOnHistogramSampled by rememberUpdatedState(onHistogramSampled)
    val latestOnActiveLensFocalLengthChanged by rememberUpdatedState(onActiveLensFocalLengthChanged)
    val latestOnFullScreenAspectRatioChanged by rememberUpdatedState(onFullScreenAspectRatioChanged)
    val latestOnLowLightChanged by rememberUpdatedState(onLowLightChanged)
    val latestOnScreenFlashApplyRequested by rememberUpdatedState(onScreenFlashApplyRequested)
    val latestOnScreenFlashClearRequested by rememberUpdatedState(onScreenFlashClearRequested)
    val latestOnPortraitStatusUpdate by rememberUpdatedState(onPortraitStatusUpdate)
    val latestOnNormalizedFocusPoint by rememberUpdatedState(onNormalizedFocusPoint)
    val latestPortraitPipelineManager by rememberUpdatedState(portraitPipelineManager)
    val latestOnPortraitOemExtensionChanged by rememberUpdatedState(onPortraitOemExtensionChanged)
    val latestNightPipelineManager by rememberUpdatedState(nightPipelineManager)
    val latestOnNightBindingChanged by rememberUpdatedState(onNightBindingChanged)
    val latestOnHdrExtensionBindingChanged by rememberUpdatedState(onHdrExtensionBindingChanged)
    val latestOnExposureTelemetry by rememberUpdatedState(onExposureTelemetry)
    val latestOnColorTransformTelemetry by rememberUpdatedState(onColorTransformTelemetry)
    val latestOnProAssistFrame by rememberUpdatedState(onProAssistFrame)
    val latestOnSnapshotProviderReady by rememberUpdatedState(onSnapshotProviderReady)
    val latestOnQuickThumbnailProviderReady by rememberUpdatedState(onQuickThumbnailProviderReady)
    val latestOnFrameCaptureProviderReady by rememberUpdatedState(onFrameCaptureProviderReady)
    val latestOnHudBackdropBitmap by rememberUpdatedState(onHudBackdropBitmap)
    val latestOnDualCaptureGlReady by rememberUpdatedState(onDualCaptureGlReady)
    val latestOnDualCameraSupportChanged by rememberUpdatedState(onDualCameraSupportChanged)
    val latestOnDualCameraBindRequested by rememberUpdatedState(onDualCameraBindRequested)
    val latestOnDualCameraReleaseRequested by rememberUpdatedState(onDualCameraReleaseRequested)
    val latestOnDualCameraReleaseImmediate by rememberUpdatedState(onDualCameraReleaseImmediate)
    val latestOnDualPipOffsetChanged by rememberUpdatedState(onDualPipOffsetChanged)
    val latestOnSpotColorGlReady by rememberUpdatedState(onSpotColorGlReady)
    val latestOnSpotColorSampled by rememberUpdatedState(onSpotColorSampled)
    val latestSportsFrameRingBuffer by rememberUpdatedState(sportsFrameRingBuffer)

    DisposableEffect(Unit) {
        val provider: () -> Bitmap? = {
            try {
                val pv = previewViewInstance
                var tv: android.view.TextureView? = null
                if (pv != null) {
                    for (i in 0 until pv.childCount) {
                        val child = pv.getChildAt(i)
                        if (child is android.view.TextureView) {
                            tv = child
                            break
                        }
                    }
                }
                if (tv != null && tv.isAvailable && tv.width > 0 && tv.height > 0) {
                    tv.getBitmap(
                        (tv.width / 8).coerceIn(48, 240),
                        (tv.height / 8).coerceIn(64, 320)
                    )
                } else {
                    null
                }
            } catch (_: Throwable) {
                null
            }
        }
        val frameCaptureProvider: () -> Bitmap? = {
            try {
                val pv = previewViewInstance
                var tv: android.view.TextureView? = null
                if (pv != null) {
                    for (i in 0 until pv.childCount) {
                        val child = pv.getChildAt(i)
                        if (child is android.view.TextureView) {
                            tv = child
                            break
                        }
                    }
                }
                if (tv != null && tv.isAvailable && tv.width > 0 && tv.height > 0) {
                    val maxEdge = if (latestUiState.cameraMode == CameraMode.PANORAMA) 3072f else 1280f
                    val longest = maxOf(tv.width, tv.height).toFloat().coerceAtLeast(1f)
                    val scale = minOf(1f, maxEdge / longest)
                    val targetW = (tv.width * scale).toInt().coerceAtLeast(16)
                    val targetH = (tv.height * scale).toInt().coerceAtLeast(16)
                    tv.getBitmap(targetW, targetH)
                } else {
                    null
                }
            } catch (_: Throwable) {
                null
            }
        }
        val quickThumbnailProvider: () -> Bitmap? = {
            try {
                val pv = previewViewInstance
                var tv: android.view.TextureView? = null
                if (pv != null) {
                    for (i in 0 until pv.childCount) {
                        val child = pv.getChildAt(i)
                        if (child is android.view.TextureView) {
                            tv = child
                            break
                        }
                    }
                }
                if (tv != null && tv.isAvailable && tv.width > 0 && tv.height > 0) {
                    val maxEdge = 256f
                    val longest = maxOf(tv.width, tv.height).toFloat().coerceAtLeast(1f)
                    val scale = minOf(1f, maxEdge / longest)
                    val targetW = (tv.width * scale).toInt().coerceAtLeast(48)
                    val targetH = (tv.height * scale).toInt().coerceAtLeast(48)
                    tv.getBitmap(targetW, targetH)
                } else {
                    pv?.bitmap?.let { fullBmp ->
                        val maxEdge = 256f
                        val longest = maxOf(fullBmp.width, fullBmp.height).toFloat().coerceAtLeast(1f)
                        if (longest > maxEdge) {
                            val scale = maxEdge / longest
                            val tw = (fullBmp.width * scale).toInt().coerceAtLeast(48)
                            val th = (fullBmp.height * scale).toInt().coerceAtLeast(48)
                            val scaled = Bitmap.createScaledBitmap(fullBmp, tw, th, true)
                            if (scaled !== fullBmp && !fullBmp.isRecycled) fullBmp.recycle()
                            scaled
                        } else {
                            fullBmp
                        }
                    }
                }
            } catch (_: Throwable) {
                null
            }
        }
        latestOnSnapshotProviderReady?.invoke(provider)
        latestOnQuickThumbnailProviderReady?.invoke(quickThumbnailProvider)
        latestOnFrameCaptureProviderReady?.invoke(frameCaptureProvider)
        onDispose { }
    }

    val isOverlayBlocking = uiState.isSettingsOpen ||
        uiState.isWatermarkStudioOpen ||
        uiState.isPhotoEditorOpen ||
        uiState.isPortraitEditorOpen ||
        uiState.isRecycleBinOpen ||
        (uiState.isGalleryOpen && uiState.galleryItems.isNotEmpty())
    val shouldPausePreview = isOverlayBlocking &&
        !uiState.isRecordingVideo &&
        !uiState.isTimelapseRecording &&
        !uiState.isPanoramaCapturing
    val isVideoMode = uiState.isVideoSessionMode

    val isLowRamDevice = remember(context) {
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
    }
    var blurredBackdropBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var edgeColors by remember { mutableStateOf(ViewfinderEdgeColors()) }
    val isFramedBackdropWanted = !isVideoMode &&
        uiState.aspectRatio != CaptureAspectRatio.RATIO_FULL &&
        !shouldPausePreview &&
        uiState.isStreaming &&
        !isLowRamDevice
    val isPortraitWanted = !isVideoMode &&
        uiState.cameraMode == CameraMode.PORTRAIT &&
        !shouldPausePreview &&
        uiState.isStreaming
    val isGlPortraitBlurVisible = isPortraitWanted &&
        uiState.portraitPreviewStrategy == PortraitPreviewStrategy.UNIVERSAL_GL_SHADER &&
        !uiState.isPortraitLiveBlurPausedByWatchdog
    val isProPeakingWanted = !isVideoMode &&
        uiState.cameraMode == CameraMode.PRO &&
        uiState.isFocusPeakingEnabled &&
        !shouldPausePreview
    val isProZebraWanted = !isVideoMode &&
        uiState.cameraMode == CameraMode.PRO &&
        uiState.isZebraStripesEnabled &&
        !shouldPausePreview
    val isProAssistWanted = isProPeakingWanted || isProZebraWanted

    LaunchedEffect(isFramedBackdropWanted) {
        if (!isFramedBackdropWanted) {
            blurredBackdropBitmap = null
        }
    }

    LaunchedEffect(blurredBackdropBitmap, shouldPausePreview, isLowRamDevice) {
        val cb = latestOnHudBackdropBitmap
        val src = blurredBackdropBitmap
        if (!shouldPausePreview && !isLowRamDevice && src != null && !src.isRecycled) {
            val (blurred, sampledEdges) = withContext(Dispatchers.Default) {
                val b = try {
                    blurSnapshotBitmap(src, radius = 6)
                } catch (_: Throwable) {
                    null
                }
                val edges = try {
                    sampleViewfinderEdgeColors(src)
                } catch (_: Throwable) {
                    ViewfinderEdgeColors()
                }
                b to edges
            }
            edgeColors = sampledEdges
            if (blurred != null) {
                cb?.invoke(blurred)
            }
        }
    }

    LaunchedEffect(uiState.isStreaming, shouldPausePreview, isLowRamDevice, isFramedBackdropWanted, onHudBackdropBitmap != null, uiState.isHistogramEnabled, uiState.cameraMode) {
        val cb = latestOnHudBackdropBitmap ?: return@LaunchedEffect
        if (shouldPausePreview || !uiState.isStreaming || isLowRamDevice) {
            cb(null)
            return@LaunchedEffect
        }
        if (session.boundImageAnalysis != null && isFramedBackdropWanted) {
            return@LaunchedEffect
        }
        while (isActive) {
            if (session.boundImageAnalysis != null && isFramedBackdropWanted) {
                delay(180L)
                continue
            }
            val raw = try {
                val pv = previewViewInstance
                var tv: android.view.TextureView? = null
                if (pv != null) {
                    for (i in 0 until pv.childCount) {
                        val child = pv.getChildAt(i)
                        if (child is android.view.TextureView) {
                            tv = child
                            break
                        }
                    }
                }
                if (tv != null && tv.isAvailable && tv.width > 0 && tv.height > 0) {
                    tv.getBitmap(40, 54)
                } else {
                    null
                }
            } catch (_: Throwable) {
                null
            }
            if (raw != null && !raw.isRecycled) {
                if (isFramedBackdropWanted) {
                    blurredBackdropBitmap = raw
                } else {
                    val (blurred, sampledEdges) = withContext(Dispatchers.Default) {
                        val b = try {
                            blurSnapshotBitmap(raw, radius = 6)
                        } catch (_: Throwable) {
                            null
                        }
                        val edges = try {
                            sampleViewfinderEdgeColors(raw)
                        } catch (_: Throwable) {
                            ViewfinderEdgeColors()
                        } finally {
                            if (!raw.isRecycled) raw.recycle()
                        }
                        b to edges
                    }
                    edgeColors = sampledEdges
                    if (blurred != null) {
                        latestOnHudBackdropBitmap?.invoke(blurred)
                    }
                }
            }
            delay(180L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            latestOnHudBackdropBitmap?.invoke(null)
        }
    }

    LaunchedEffect(isProAssistWanted) {
        if (!isProAssistWanted) {
            latestOnProAssistFrame(null)
        }
    }

    SideEffect {
        val isSportsActive = uiState.cameraMode == CameraMode.SPORTS && !shouldPausePreview
        val isPanoActive = uiState.cameraMode == CameraMode.PANORAMA && !shouldPausePreview
        session.isSportsModeActive.set(isSportsActive)
        session.isPanoramaCapturingActive.set(isPanoActive)
        session.isAnalysisPaused.set(
            shouldPausePreview ||
                (!uiState.isHistogramEnabled &&
                    !isFramedBackdropWanted &&
                    !isPortraitWanted &&
                    !isProAssistWanted &&
                    !isSportsActive &&
                    !isPanoActive) ||
                isVideoMode
        )
        session.isHistogramActive.set(!shouldPausePreview && uiState.isHistogramEnabled && !isVideoMode)
        session.isBackdropActive.set(isFramedBackdropWanted)
        session.isPortraitActive.set(isPortraitWanted)
        session.isProPeakingActive.set(isProPeakingWanted)
        session.isProZebraActive.set(isProZebraWanted)
        session.proPeakingColorArgb.set(uiState.focusPeakingColor.argb)
        session.proPeakingThreshold.set(uiState.focusPeakingSensitivity.gradientThreshold)
        session.proZebraLumaThreshold.set(uiState.zebraThreshold.lumaThreshold)
        session.portraitBlurIntensity.set(uiState.portraitBlurIntensity)
        session.portraitFocusX.set(uiState.portraitFocusPointNormalized?.x)
        session.portraitFocusY.set(uiState.portraitFocusPointNormalized?.y)
        session.portraitQualityTier.set(uiState.portraitQualityTier)
        session.portraitFilter.set(uiState.selectedFilter)
        session.isFrontCamera.set(uiState.lensFacing == CameraSelector.LENS_FACING_FRONT)
        session.isGestureBlocked.set(isOverlayBlocking)
        session.isScreenFlashOverlayActive.set(uiState.isScreenFlashOverlayVisible)
    }

    LaunchedEffect(uiState.isScreenFlashOverlayVisible) {
        if (uiState.isScreenFlashOverlayVisible && (shutterAlpha.value > 0f || borderGlowAlpha.value > 0f)) {
            shutterAlpha.snapTo(0f)
            borderGlowAlpha.snapTo(0f)
        }
    }

    // 85ms dark optical shutter-curtain dip paired with crisp 140ms Champagne Gold (#E2B144, 2dp stroke) border glow
    LaunchedEffect(uiState.shutterFlashTrigger) {
        val state = latestUiState
        val isScreenFlashCapture = state.isScreenFlashOverlayVisible ||
            (!state.isFlashAvailable && state.isScreenFlashAvailable &&
                (state.screenFlashMode == ScreenFlashMode.ON ||
                    (state.screenFlashMode == ScreenFlashMode.AUTO && state.isScreenFlashLowLightDetected)))
        if (uiState.shutterFlashTrigger > 0L && !isScreenFlashCapture) {
            shutterAlpha.snapTo(0.55f)
            borderGlowAlpha.snapTo(1f)
            kotlinx.coroutines.coroutineScope {
                launch {
                    shutterAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 85, easing = FastOutSlowInEasing)
                    )
                }
                launch {
                    borderGlowAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing)
                    )
                }
            }
        }
    }

    val currentCameraKey = Pair(
        uiState.lensFacing,
        if (uiState.lensFacing == CameraSelector.LENS_FACING_BACK) uiState.activeRearCameraId else null
    )
    LaunchedEffect(currentCameraKey) {
        val prevKey = lastObservedCameraKey
        lastObservedCameraKey = currentCameraKey
        if (prevKey != null && prevKey != currentCameraKey) {
            val capturedBmp = try {
                val pv = previewViewInstance
                var tv: android.view.TextureView? = null
                if (pv != null) {
                    for (i in 0 until pv.childCount) {
                        val child = pv.getChildAt(i)
                        if (child is android.view.TextureView) {
                            tv = child
                            break
                        }
                    }
                }
                if (tv != null && tv.isAvailable && tv.width > 0 && tv.height > 0) {
                    tv.getBitmap(
                        (tv.width / 3).coerceIn(120, 480),
                        (tv.height / 3).coerceIn(120, 640)
                    )
                } else {
                    null
                }
            } catch (_: Throwable) {
                null
            }
            lensSwitchSnapshot = capturedBmp
            lensSwitchCrossfadeAlpha.snapTo(1f)
            // Hold crossfade until the new physical camera stream is ready or safety timeout expires
            kotlinx.coroutines.withTimeoutOrNull(450L) {
                while (!latestUiState.isCameraReady || !latestUiState.isStreaming) {
                    kotlinx.coroutines.delay(16L)
                }
            }
            lensSwitchCrossfadeAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
            )
            lensSwitchSnapshot = null
        }
    }

    val activeAspectRatio = if (isVideoMode) uiState.videoAspectRatio else uiState.aspectRatio

    var previousAspectRatio by remember { mutableStateOf<CaptureAspectRatio?>(null) }
    val aspectBlurProgress = remember { Animatable(0f) }
    var aspectCrossfadeBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(activeAspectRatio) {
        val prev = previousAspectRatio
        previousAspectRatio = activeAspectRatio
        if (prev != null && prev != activeAspectRatio) {
            val snap = try {
                val pv = previewViewInstance
                var tv: android.view.TextureView? = null
                if (pv != null) {
                    for (i in 0 until pv.childCount) {
                        val child = pv.getChildAt(i)
                        if (child is android.view.TextureView) {
                            tv = child
                            break
                        }
                    }
                }
                if (tv != null && tv.isAvailable && tv.width > 0 && tv.height > 0) {
                    val raw = tv.getBitmap(
                        (tv.width / 6).coerceIn(64, 200),
                        (tv.height / 6).coerceIn(64, 280)
                    )
                    if (raw != null && !raw.isRecycled) {
                        withContext(Dispatchers.Default) {
                            try {
                                blurSnapshotBitmap(raw, radius = 8)
                            } finally {
                                if (!raw.isRecycled) raw.recycle()
                            }
                        }
                    } else null
                } else null
            } catch (_: Throwable) {
                null
            }
            aspectCrossfadeBitmap = snap
            aspectBlurProgress.snapTo(1f)
            aspectBlurProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
            )
            aspectCrossfadeBitmap = null
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val density = LocalDensity.current
        val view = LocalView.current
        val isFullScreen = activeAspectRatio == CaptureAspectRatio.RATIO_FULL
        val isRoundedFrame = activeAspectRatio == CaptureAspectRatio.RATIO_4_3 ||
            activeAspectRatio == CaptureAspectRatio.RATIO_1_1 ||
            activeAspectRatio == CaptureAspectRatio.RATIO_16_9

        var screenEdgeCornerRadiusDp by remember { mutableStateOf(0.dp) }
        LaunchedEffect(view, density) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    val insets = view.rootWindowInsets
                    val tl = insets?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0
                    val tr = insets?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_RIGHT)?.radius ?: 0
                    val maxPx = maxOf(tl, tr)
                    if (maxPx > 0) {
                        screenEdgeCornerRadiusDp = with(density) { maxPx.toDp() }
                    }
                } catch (_: Throwable) {}
            }
        }

        val animatedTopEdgeColor by animateColorAsState(
            targetValue = if (!isFullScreen) edgeColors.top else Color.Black,
            animationSpec = tween(durationMillis = 360),
            label = "viewfinder_top_edge_bleed"
        )
        val animatedBottomEdgeColor by animateColorAsState(
            targetValue = if (!isFullScreen) edgeColors.bottom else Color.Black,
            animationSpec = tween(durationMillis = 360),
            label = "viewfinder_bottom_edge_bleed"
        )
        val animatedLeftEdgeColor by animateColorAsState(
            targetValue = if (!isFullScreen) edgeColors.left else Color.Black,
            animationSpec = tween(durationMillis = 360),
            label = "viewfinder_left_edge_bleed"
        )
        val animatedRightEdgeColor by animateColorAsState(
            targetValue = if (!isFullScreen) edgeColors.right else Color.Black,
            animationSpec = tween(durationMillis = 360),
            label = "viewfinder_right_edge_bleed"
        )

        // Adaptive Dark Chassis & Lower Deck:
        // Pure OLED black (#000000) outer chassis with an ultra-subtle 10% ambient color bleed
        // sampled from the live viewfinder edges so the black bars feel organically connected to the scene.
        if (!isFullScreen) {
            val backdropBlurEffect = remember {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    try {
                        RenderEffect.createBlurEffect(32f, 32f, android.graphics.Shader.TileMode.CLAMP)
                            .asComposeRenderEffect()
                    } catch (_: Throwable) {
                        null
                    }
                } else {
                    null
                }
            }
            val backdropBmp = blurredBackdropBitmap
            if (backdropBmp != null && !backdropBmp.isRecycled) {
                Image(
                    bitmap = backdropBmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(0.10f)
                        .then(
                            if (backdropBlurEffect != null) {
                                Modifier.graphicsLayer { renderEffect = backdropBlurEffect }
                            } else {
                                Modifier
                            }
                        )
                        .testTag("viewfinder_live_blurred_backdrop")
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        val maxDim = maxOf(w, h)

                        val topEdgeBleed = Brush.radialGradient(
                            colors = listOf(
                                animatedTopEdgeColor.copy(alpha = 0.10f),
                                Color.Transparent
                            ),
                            center = Offset(w * 0.5f, h * 0.16f),
                            radius = maxDim * 0.48f
                        )
                        val bottomEdgeBleed = Brush.radialGradient(
                            colors = listOf(
                                animatedBottomEdgeColor.copy(alpha = 0.10f),
                                Color.Transparent
                            ),
                            center = Offset(w * 0.5f, h * 0.84f),
                            radius = maxDim * 0.50f
                        )
                        val leftEdgeBleed = Brush.radialGradient(
                            colors = listOf(
                                animatedLeftEdgeColor.copy(alpha = 0.10f),
                                Color.Transparent
                            ),
                            center = Offset(w * 0.08f, h * 0.5f),
                            radius = maxDim * 0.36f
                        )
                        val rightEdgeBleed = Brush.radialGradient(
                            colors = listOf(
                                animatedRightEdgeColor.copy(alpha = 0.10f),
                                Color.Transparent
                            ),
                            center = Offset(w * 0.92f, h * 0.5f),
                            radius = maxDim * 0.36f
                        )

                        // Preserve pure #000000 contrast along top/bottom HUD control decks
                        val edgeContrastFalloff = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Black.copy(alpha = 0.88f),
                                0.14f to Color.Black.copy(alpha = 0.35f),
                                0.50f to Color.Transparent,
                                0.84f to Color.Black.copy(alpha = 0.42f),
                                1.0f to Color.Black.copy(alpha = 0.92f)
                            )
                        )

                        onDrawBehind {
                            drawRect(brush = topEdgeBleed)
                            drawRect(brush = bottomEdgeBleed)
                            drawRect(brush = leftEdgeBleed)
                            drawRect(brush = rightEdgeBleed)
                            drawRect(brush = edgeContrastFalloff)
                        }
                    }
            )
        }

        val containerAspect = if (maxHeight > 0.dp) maxWidth / maxHeight else (9f / 16f)
        LaunchedEffect(containerAspect) {
            if (containerAspect.isFinite() && containerAspect > 0f) {
                latestOnFullScreenAspectRatioChanged(containerAspect)
            }
        }
        val targetAspect = when (activeAspectRatio) {
            CaptureAspectRatio.RATIO_4_3 -> 3f / 4f
            CaptureAspectRatio.RATIO_16_9 -> 9f / 16f
            CaptureAspectRatio.RATIO_1_1 -> 1f
            CaptureAspectRatio.RATIO_FULL -> containerAspect
        }
        val animatedAspect by animateFloatAsState(
            targetValue = targetAspect,
            animationSpec = spring(
                dampingRatio = 0.8f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "viewfinder_aspect_ratio"
        )

        // 24dp corner radius in framed modes (4:3, 1:1, 16:9), smoothly morphing to screen-edge radius in FULL mode
        val targetCornerRadius = if (isRoundedFrame) 24.dp else screenEdgeCornerRadiusDp
        val animatedCornerRadius by animateDpAsState(
            targetValue = targetCornerRadius,
            animationSpec = spring(
                dampingRatio = 0.8f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "viewfinder_corner_radius"
        )
        val animatedFramePadding by animateDpAsState(
            targetValue = if (isRoundedFrame) 10.dp else 0.dp,
            animationSpec = spring(
                dampingRatio = 0.8f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "viewfinder_frame_padding"
        )
        val safeCornerRadius = animatedCornerRadius.coerceAtLeast(0.dp)
        val safeFramePadding = animatedFramePadding.coerceAtLeast(0.dp)
        val cornerRadiusPx = with(density) { safeCornerRadius.toPx() }
        val frameShape = RoundedCornerShape(safeCornerRadius)

        val baseSizeModifier = if (
            isFullScreen &&
            kotlin.math.abs(animatedAspect - containerAspect) < 0.005f &&
            safeFramePadding < 0.5.dp
        ) {
            Modifier
                .fillMaxSize()
                .then(
                    if (safeCornerRadius > 0.5.dp) {
                        Modifier.clip(frameShape).clipToBounds()
                    } else {
                        Modifier
                    }
                )
        } else {
            val hPad = safeFramePadding
            val vPad = safeFramePadding
            val availableW = (maxWidth - hPad * 2).coerceAtLeast(0.dp)
            val availableH = (maxHeight - vPad * 2).coerceAtLeast(0.dp)
            val matchHeightFirst = if (availableH > 0.dp && availableW > 0.dp && animatedAspect > 0f) {
                (availableW / animatedAspect) > availableH
            } else {
                animatedAspect < containerAspect
            }

            val fitModifier = if (matchHeightFirst) {
                Modifier
                    .fillMaxHeight()
                    .padding(vertical = vPad)
                    .aspectRatio(animatedAspect, matchHeightConstraintsFirst = true)
            } else {
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = hPad)
                    .aspectRatio(animatedAspect, matchHeightConstraintsFirst = false)
            }

            fitModifier
                .align(Alignment.Center)
                .clip(frameShape)
                .clipToBounds()
        }

        val rimAlpha by animateFloatAsState(
            targetValue = when {
                !isFullScreen -> 1f
                screenEdgeCornerRadiusDp > 0.5.dp -> 0.55f
                else -> 0f
            },
            animationSpec = spring(
                dampingRatio = 0.8f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "viewfinder_rim_alpha"
        )

        val activeBorderFlash = borderGlowAlpha.value
        val framedBorderModifier = if ((rimAlpha > 0.01f && animatedCornerRadius > 0.5.dp) || activeBorderFlash > 0.01f) {
            Modifier.drawWithContent {
                drawContent()
                val strokePx = 1.5.dp.toPx()
                val inset = strokePx / 2f
                val rPx = (cornerRadiusPx - inset).coerceAtLeast(0f)
                val cr = CornerRadius(rPx, rPx)
                if (rimAlpha > 0.01f && animatedCornerRadius > 0.5.dp) {
                    val innerRimBrush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.22f * rimAlpha),
                            Color.White.copy(alpha = 0.12f * rimAlpha),
                            Color.White.copy(alpha = 0.06f * rimAlpha)
                        ),
                        startY = 0f,
                        endY = size.height
                    )
                    drawRoundRect(
                        brush = innerRimBrush,
                        topLeft = Offset(inset, inset),
                        size = Size(
                            (size.width - strokePx).coerceAtLeast(0f),
                            (size.height - strokePx).coerceAtLeast(0f)
                        ),
                        cornerRadius = cr,
                        style = Stroke(width = strokePx)
                    )
                }
                if (activeBorderFlash > 0.01f) {
                    val champagneGold = Color(0xFFE2B144)
                    val goldStrokePx = 2.dp.toPx()
                    val goldInset = goldStrokePx / 2f
                    val goldRadius = (cornerRadiusPx - goldInset).coerceAtLeast(0f)
                    val goldCornerRadius = CornerRadius(goldRadius, goldRadius)
                    drawRoundRect(
                        color = champagneGold.copy(alpha = 0.96f * activeBorderFlash),
                        topLeft = Offset(goldInset, goldInset),
                        size = Size(
                            (size.width - goldStrokePx).coerceAtLeast(0f),
                            (size.height - goldStrokePx).coerceAtLeast(0f)
                        ),
                        cornerRadius = goldCornerRadius,
                        style = Stroke(width = goldStrokePx)
                    )
                    drawRoundRect(
                        color = champagneGold.copy(alpha = 0.42f * activeBorderFlash),
                        topLeft = Offset(goldStrokePx, goldStrokePx),
                        size = Size(
                            (size.width - goldStrokePx * 2f).coerceAtLeast(0f),
                            (size.height - goldStrokePx * 2f).coerceAtLeast(0f)
                        ),
                        cornerRadius = goldCornerRadius,
                        style = Stroke(width = goldStrokePx * 2.4f)
                    )
                }
            }
        } else {
            Modifier
        }

        var viewfinderSizePx by remember { mutableStateOf(IntSize.Zero) }

        Box(
            modifier = baseSizeModifier
                .then(framedBorderModifier)
                .onSizeChanged { viewfinderSizePx = it }
                .pointerInput(uiState.lensFacing, isVideoMode, activeAspectRatio) {
                    detectTransformGestures { _, _, zoomChange, _ ->
                        if (!session.isGestureBlocked.get() && zoomChange != 1.0f) {
                            onPinchZoom(zoomChange)
                        }
                    }
                }
                .pointerInput(uiState.lensFacing, isVideoMode, activeAspectRatio, uiState.isSpotColorMode) {
                    detectTapGestures(
                        onTap = { offset ->
                            if (!session.isGestureBlocked.get()) {
                                if (viewfinderSizePx.width > 0 && viewfinderSizePx.height > 0) {
                                    val nx = (offset.x / viewfinderSizePx.width.toFloat()).coerceIn(0f, 1f)
                                    val ny = (offset.y / viewfinderSizePx.height.toFloat()).coerceIn(0f, 1f)
                                    if (latestUiState.isSpotColorMode) {
                                        glSpotColorViewInstance?.sampleColorAtNormalizedPoint(nx, ny) { sample ->
                                            if (sample != null) {
                                                latestOnSpotColorSampled(sample, nx, ny)
                                            }
                                        }
                                        return@detectTapGestures
                                    }
                                    latestOnNormalizedFocusPoint?.invoke(nx, ny)
                                }
                                previewViewInstance?.let { pv ->
                                    latestOnTapToFocus(pv.meteringPointFactory, offset.x, offset.y)
                                }
                            }
                        },
                        onDoubleTap = { offset ->
                            if (!session.isGestureBlocked.get() && !latestUiState.isSpotColorMode) {
                                viewfinderHaptic.contextClick()
                                latestOnDoubleTapResetFocusAndExposure(offset.x, offset.y)
                            }
                        }
                    )
                }
                .testTag("camera_viewfinder_frame")
        ) {
            val liveFilterEffect = remember(uiState.selectedFilter, viewfinderSizePx) {
                CameraLiveFilterEngine.resolveLiveViewfinderEffect(
                    filter = uiState.selectedFilter,
                    widthPx = viewfinderSizePx.width.toFloat(),
                    heightPx = viewfinderSizePx.height.toFloat()
                )
            }
            val aspectBlurAlpha = aspectBlurProgress.value
            val previewModifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val baseEffect = if (!shouldPausePreview) liveFilterEffect.composeRenderEffect else null
                    renderEffect = if (Build.VERSION.SDK_INT >= 31 && aspectBlurAlpha > 0.04f && !shouldPausePreview) {
                        val blurRadius = (aspectBlurAlpha * 10f).coerceAtLeast(0.5f)
                        try {
                            if (baseEffect == null) {
                                val blurOnly = RenderEffect.createBlurEffect(
                                    blurRadius,
                                    blurRadius,
                                    android.graphics.Shader.TileMode.CLAMP
                                )
                                blurOnly.asComposeRenderEffect()
                            } else {
                                baseEffect
                            }
                        } catch (_: Throwable) {
                            baseEffect
                        }
                    } else {
                        baseEffect
                    }
                }

            AndroidView(
                modifier = previewModifier,
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        // TextureView (COMPATIBLE) integrates cleanly with Compose clipping, rounded frames,
                        // RenderEffect filters, and splash transitions without SurfaceView surfaceDestroyed
                        // invalidating CameraX Preview mid-CaptureSession.
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        previewViewInstance = this
                    }
                },
                update = { previewView ->
                    if (previewViewInstance != previewView) {
                        previewViewInstance = previewView
                    }
                    // Hide PreviewView via INVISIBLE (retaining SurfaceTexture + meteringPointFactory)
                    // when Portrait GL Blur, Dual Capture GL, or Spot Color GL surface is rendering.
                    val hidePreviewForGl = isGlPortraitBlurVisible ||
                        uiState.isDualCaptureMode ||
                        uiState.isSpotColorMode
                    val targetPreviewVisibility = if (hidePreviewForGl) View.INVISIBLE else View.VISIBLE
                    if (previewView.visibility != targetPreviewVisibility) {
                        previewView.visibility = targetPreviewVisibility
                    }
                    // On API < 31 (where Compose RenderEffect is unavailable), apply ColorMatrixColorFilter
                    // directly on PreviewView's internal TextureView hardware layer so live filters still render.
                    val fallbackFilter = if (!shouldPausePreview && liveFilterEffect.composeRenderEffect == null) {
                        liveFilterEffect.colorMatrixFilter
                    } else {
                        null
                    }
                    for (i in 0 until previewView.childCount) {
                        val tv = previewView.getChildAt(i) as? android.view.TextureView ?: continue
                        if (fallbackFilter != null) {
                            val paint = android.graphics.Paint().apply {
                                colorFilter = fallbackFilter
                            }
                            if (tv.layerType != View.LAYER_TYPE_HARDWARE) {
                                tv.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
                            } else {
                                tv.setLayerPaint(paint)
                            }
                        } else if (tv.layerType != View.LAYER_TYPE_NONE) {
                            tv.setLayerType(View.LAYER_TYPE_NONE, null)
                        }
                    }
                }
            )

            // Universal OpenGL ES 2.0 Live Portrait Blur Surface (mounted ONLY in Portrait Mode when
            // ExtensionMode.BOKEH is unavailable and the FPS watchdog has not paused live blur).
            if (uiState.cameraMode == CameraMode.PORTRAIT) {
                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("portrait_gl_live_blur_surface"),
                    factory = { ctx ->
                        PortraitLiveBlurGLSurfaceView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            visibility = View.GONE
                            onFrameRenderedListener = { _ ->
                                latestPortraitPipelineManager?.notifyGlFrameRendered {
                                    runOnMainThreadSafe {
                                        clearBuffers()
                                        onPause()
                                        visibility = View.GONE
                                        previewViewInstance?.visibility = View.VISIBLE
                                    }
                                }
                            }
                            glPortraitViewInstance = this
                        }
                    },
                    update = { glView ->
                        if (glPortraitViewInstance != glView) {
                            glPortraitViewInstance = glView
                        }
                        if (isGlPortraitBlurVisible) {
                            if (glView.visibility != View.VISIBLE) {
                                glView.visibility = View.VISIBLE
                                glView.onResume()
                            }
                            glView.updateRenderParams(
                                blurIntensity = uiState.portraitBlurIntensity,
                                filter = uiState.selectedFilter,
                                isFrontCamera = uiState.lensFacing == CameraSelector.LENS_FACING_FRONT
                            )
                        } else {
                            if (glView.visibility != View.GONE) {
                                glView.clearBuffers()
                                glView.onPause()
                                glView.visibility = View.GONE
                            }
                        }
                    }
                )
                DisposableEffect(Unit) {
                    onDispose {
                        glPortraitViewInstance?.let { glView ->
                            glView.clearBuffers()
                            glView.onPause()
                            glView.visibility = View.GONE
                        }
                        glPortraitViewInstance = null
                    }
                }
            }

            // Concurrent Dual Capture OpenGL ES 2.0 Compositor Surface (Front + Rear)
            if (uiState.isDualCaptureMode) {
                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("dual_capture_gl_surface"),
                    factory = { ctx ->
                        DualCaptureGLSurfaceView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            onResume()
                            glDualViewInstance = this
                            latestOnDualCaptureGlReady(this)
                        }
                    },
                    update = { glView ->
                        if (glDualViewInstance != glView) {
                            glDualViewInstance = glView
                            latestOnDualCaptureGlReady(glView)
                        }
                        if (shouldPausePreview) {
                            glView.onPause()
                        } else {
                            glView.onResume()
                        }
                        glView.updateLayoutState(
                            layout = uiState.dualCaptureLayout,
                            splitAxis = uiState.dualSplitAxis,
                            isSwapped = uiState.isDualCameraSwapped,
                            pipCenterNormalized = uiState.dualPipOffsetNormalized
                        )
                    }
                )
                if (uiState.dualCaptureLayout != DualCaptureLayout.SPLIT_SCREEN &&
                    uiState.isDualCameraSupported &&
                    !shouldPausePreview
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(uiState.dualCaptureLayout) {
                                detectDragGestures { change, dragAmount ->
                                    if (session.isGestureBlocked.get()) return@detectDragGestures
                                    val w = viewfinderSizePx.width.toFloat()
                                    val h = viewfinderSizePx.height.toFloat()
                                    if (w > 1f && h > 1f) {
                                        change.consume()
                                        val cur = latestUiState.dualPipOffsetNormalized
                                        latestOnDualPipOffsetChanged(
                                            Offset(
                                                x = (cur.x + dragAmount.x / w).coerceIn(0.18f, 0.82f),
                                                y = (cur.y + dragAmount.y / h).coerceIn(0.16f, 0.84f)
                                            )
                                        )
                                    }
                                }
                            }
                            .testTag("dual_pip_drag_surface")
                    )
                }
                DisposableEffect(Unit) {
                    onDispose {
                        latestOnDualCaptureGlReady(null)
                        glDualViewInstance?.let { glView ->
                            glView.releaseDualResources()
                            glView.onPause()
                        }
                        glDualViewInstance = null
                    }
                }
            }

            // Real-Time GLSL Spot Color Viewfinder Surface
            if (uiState.isSpotColorMode) {
                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("spot_color_gl_surface"),
                    factory = { ctx ->
                        SpotColorGLSurfaceView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            onResume()
                            glSpotColorViewInstance = this
                            latestOnSpotColorGlReady(this)
                        }
                    },
                    update = { glView ->
                        if (glSpotColorViewInstance != glView) {
                            glSpotColorViewInstance = glView
                            latestOnSpotColorGlReady(glView)
                        }
                        if (shouldPausePreview) {
                            glView.onPause()
                        } else {
                            glView.onResume()
                        }
                        glView.updateSpotColorParams(
                            hueDegrees = uiState.spotColorHueDegrees,
                            tolerancePercent = uiState.spotColorTolerancePercent
                        )
                    }
                )
                DisposableEffect(Unit) {
                    onDispose {
                        latestOnSpotColorGlReady(null)
                        glSpotColorViewInstance?.let { glView ->
                            glView.releaseSpotResources()
                            glView.onPause()
                        }
                        glSpotColorViewInstance = null
                    }
                }
            }

            // Skip GPU/Compose viewfinder HUD overlays while full-screen modal screens cover the preview
            if (!shouldPausePreview) {
                // Only draw calibrated Compose atmosphere overlay on fallback API < 33 paths
                // when GL Portrait shader isn't already applying filter color grading & vignette.
                if (uiState.selectedFilter != CameraFilter.NATURAL &&
                    !liveFilterEffect.isFullShaderActive &&
                    !isGlPortraitBlurVisible
                ) {
                    FilterAtmosphereOverlay(filter = uiState.selectedFilter)
                }

                // Real-time Pro Mode Focus Peaking & Zebra Stripes overlay (aligned to PreviewView FILL_CENTER)
                if (proAssistFrameState != null && (isProPeakingWanted || isProZebraWanted)) {
                    ProAssistOverlay(
                        frameState = proAssistFrameState,
                        isPeakingVisible = isProPeakingWanted,
                        isZebraVisible = isProZebraWanted
                    )
                }

                // Framing Grid overlay
                CameraGridView(gridOption = uiState.selectedGrid)

                // Artificial Horizon Level Indicator (isolated state collection to avoid viewfinder recompositions)
                if (uiState.isLevelIndicatorEnabled) {
                    val orientation = if (orientationState != null) {
                        orientationState.collectAsState().value
                    } else {
                        com.example.model.DeviceOrientationState(
                            rollAngle = uiState.deviceRollAngle,
                            pitchAngle = uiState.devicePitchAngle,
                            isLevel = uiState.isDeviceLevel
                        )
                    }
                    LevelIndicatorView(
                        rollAngle = orientation.rollAngle,
                        pitchAngle = orientation.pitchAngle,
                        isLevel = orientation.isLevel,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                // Brief soft blur crossfade veil during aspect ratio transitions (4:3, 16:9, 1:1, FULL)
                if (aspectBlurProgress.value > 0.01f) {
                    val aspectSnap = aspectCrossfadeBitmap
                    if (aspectSnap != null && !aspectSnap.isRecycled) {
                        Image(
                            bitmap = aspectSnap.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(aspectBlurProgress.value * 0.65f)
                                .testTag("aspect_ratio_blur_crossfade")
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFF0A0C12).copy(alpha = 0.24f * aspectBlurProgress.value))
                                .testTag("aspect_ratio_blur_crossfade")
                        )
                    }
                }

                // Smooth physical lens-switch crossfade veil (prevents jarring black frame during CameraX rebind)
                if (lensSwitchCrossfadeAlpha.value > 0.01f) {
                    val snapBmp = lensSwitchSnapshot
                    if (snapBmp != null && !snapBmp.isRecycled) {
                        Image(
                            bitmap = snapBmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(lensSwitchCrossfadeAlpha.value)
                                .testTag("lens_switch_crossfade_overlay")
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFF0A0C12).copy(alpha = 0.72f * lensSwitchCrossfadeAlpha.value))
                                .testTag("lens_switch_crossfade_overlay")
                        )
                    }
                }

                // Shutter feedback flash layer
                if (shutterAlpha.value > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = shutterAlpha.value))
                    )
                }

                // Animated precision focus reticle with integrated vertical exposure compensation slider
                if (uiState.showFocusRing && uiState.focusPoint != null) {
                    FocusReticle(
                        point = uiState.focusPoint,
                        visible = uiState.showFocusRing,
                        isDimmed = uiState.isFocusRingDimmed,
                        isSportsTrackingMode = uiState.cameraMode == CameraMode.SPORTS,
                        exposureIndex = uiState.exposureIndex,
                        minExposureIndex = uiState.minExposureIndex,
                        maxExposureIndex = uiState.maxExposureIndex,
                        exposureStep = uiState.exposureStep,
                        isExposureSupported = uiState.isExposureSupported,
                        exposureResetTrigger = uiState.exposureResetTrigger,
                        exposureResetFromIndex = uiState.exposureResetFromIndex,
                        containerSize = viewfinderSizePx,
                        onExposureChanged = onExposureChanged,
                        onInteraction = onKeepFocusActive,
                        onDragStateChanged = { dragging ->
                            latestOnFocusDragStateChanged(dragging)
                        }
                    )
                }
            }
        }

        // Display-only soft dark gradient feather (~15% opacity) at top and bottom edges in Full-Screen mode
        if (isFullScreen && !shouldPausePreview) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.16f),
                                Color.Black.copy(alpha = 0.07f),
                                Color.Transparent
                            )
                        )
                    )
                    .testTag("fullscreen_top_feather")
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.08f),
                                Color.Black.copy(alpha = 0.16f)
                            )
                        )
                    )
                    .testTag("fullscreen_bottom_feather")
            )
        }

        // Scope binding config strictly to hardware-session parameters:
        // - Switching PHOTO <-> PRO <-> SPORTS reuses the identical Preview + ImageCapture + High-Res ImageAnalysis session (0ms flicker)
        // - Switching into or out of PORTRAIT triggers clean unbindAll() and lifecycle isolation
        // - Toggling HDR never unbinds CameraX unless needed on PHOTO
        // - Opening Settings/Overlays freezes camera rebinding so changes apply once upon close
        val isSlowMotionMode = uiState.cameraMode == CameraMode.SLOW_MOTION
        val isDualMode = uiState.isDualCaptureMode
        val isSpotColorMode = uiState.isSpotColorMode
        val isSpotColorVideo = uiState.cameraMode == CameraMode.SPOT_COLOR_VIDEO
        val isProMode = uiState.cameraMode == CameraMode.PRO
        val isSportsMode = uiState.cameraMode == CameraMode.SPORTS
        var isThreeStreamHighResCapable by remember { mutableStateOf<Boolean?>(null) }
        var isBoundWithoutImageCapture by remember { mutableStateOf(false) }
        val isSportsStreamPriority = (isSportsMode && isThreeStreamHighResCapable == false) ||
            (!isSportsMode && uiState.cameraMode != CameraMode.PANORAMA && isBoundWithoutImageCapture)
        val effectiveHdrEnabled = uiState.cameraMode == CameraMode.PHOTO && uiState.isHdrEnabled
        val isRawOffForHdr = uiState.rawCaptureMode == com.example.model.RawCaptureMode.OFF
        val isFlashOffForZsl = if (uiState.lensFacing == CameraSelector.LENS_FACING_FRONT) {
            uiState.screenFlashMode == ScreenFlashMode.OFF ||
                (uiState.screenFlashMode == ScreenFlashMode.AUTO && !uiState.isScreenFlashLowLightDetected)
        } else {
            uiState.flashMode == FlashMode.OFF
        }
        val isStillCoreAnalysisMode = !isVideoMode &&
            !isDualMode &&
            !isSpotColorMode &&
            uiState.cameraMode != CameraMode.PORTRAIT &&
            uiState.cameraMode != CameraMode.NIGHT &&
            !effectiveHdrEnabled
        val liveRequest = CameraBindingRequest(
            core = CameraCoreBindingConfig(
                lensFacing = uiState.lensFacing,
                selectedCameraId = if (uiState.lensFacing == CameraSelector.LENS_FACING_BACK) uiState.activeRearCameraId else null,
                aspectRatio = activeAspectRatio,
                hardwareBindAspectRatio = if (!isVideoMode) uiState.hardwareBindAspectRatio else activeAspectRatio,
                isVideoMode = isVideoMode,
                isSlowMotionMode = isSlowMotionMode,
                selectedSlowMotionFps = if (isSlowMotionMode) uiState.selectedSlowMotionFps else 60,
                isPortraitMode = uiState.cameraMode == CameraMode.PORTRAIT,
                isNightMode = uiState.cameraMode == CameraMode.NIGHT,
                isProMode = isProMode,
                isPanoramaMode = uiState.cameraMode == CameraMode.PANORAMA,
                isSportsStreamPriority = isSportsStreamPriority,
                isDualMode = isDualMode,
                isSpotColorMode = isSpotColorMode,
                isSpotColorVideo = isSpotColorVideo,
                isHdrEnabled = effectiveHdrEnabled,
                isRawOffForHdr = isRawOffForHdr,
                isFlashOffForZsl = isFlashOffForZsl,
                capturePriority = if (uiState.cameraMode == CameraMode.PHOTO) uiState.capturePriority else null,
                videoQuality = if (isVideoMode) uiState.videoQuality else null,
                videoFps = if (isVideoMode && !isSlowMotionMode) uiState.videoFps else null,
                videoCodec = if (isVideoMode) uiState.videoCodec else null,
                isVideoStabilizationEnabled = if (isVideoMode) uiState.isVideoStabilizationEnabled else null,
                targetCaptureSize = if (!isVideoMode && !isDualMode) uiState.targetCaptureSize else null,
                viewfinderRebindKey = uiState.viewfinderRebindKey
            ),
            isAnalysisNeeded = !isVideoMode && !isDualMode && !isSpotColorMode && (
                isStillCoreAnalysisMode ||
                    uiState.isHistogramEnabled ||
                    uiState.cameraMode == CameraMode.PORTRAIT ||
                    uiState.cameraMode == CameraMode.PRO ||
                    uiState.cameraMode == CameraMode.SPORTS ||
                    isProAssistWanted
                )
        )
        var targetBindingRequest by remember { mutableStateOf(liveRequest) }
        if (!shouldPausePreview || uiState.viewfinderRebindKey != targetBindingRequest.core.viewfinderRebindKey) {
            targetBindingRequest = liveRequest
        }

        // Single outer DisposableEffect for stream/orientation listeners and true exit cleanup
        DisposableEffect(previewViewInstance, lifecycleOwner) {
            val pv = previewViewInstance ?: return@DisposableEffect onDispose {}
            session.isDisposed.set(false)

            val streamObserver = Observer<PreviewView.StreamState> { streamState ->
                if (!session.isDisposed.get()) {
                    latestOnStreamStateChanged(streamState == PreviewView.StreamState.STREAMING)
                }
            }
            pv.previewStreamState.observe(lifecycleOwner, streamObserver)

            val initialRotation = pv.display?.rotation ?: Surface.ROTATION_0
            latestOnTargetRotationChanged(initialRotation)

            val orientationEventListener = object : OrientationEventListener(context) {
                override fun onOrientationChanged(orientation: Int) {
                    if (orientation == ORIENTATION_UNKNOWN) return
                    val rotation = when (orientation) {
                        in 45 until 135 -> Surface.ROTATION_270
                        in 135 until 225 -> Surface.ROTATION_180
                        in 225 until 315 -> Surface.ROTATION_90
                        else -> Surface.ROTATION_0
                    }
                    if (!latestUiState.isPanoramaCapturing && !latestUiState.isPanoramaStitching) {
                        latestOnTargetRotationChanged(rotation)
                        try {
                            session.boundImageCapture?.targetRotation = rotation
                            session.boundVideoCapture?.targetRotation = rotation
                            session.boundImageAnalysis?.targetRotation = rotation
                        } catch (_: Throwable) {}
                    }
                }
            }
            session.orientationEventListener = orientationEventListener
            if (!shouldPausePreview && orientationEventListener.canDetectOrientation()) {
                orientationEventListener.enable()
            }

            onDispose {
                session.isDisposed.set(true)
                session.clearCameraStateObserver()
                session.clearAnalysis()
                glPortraitViewInstance?.let { glView ->
                    try {
                        glView.clearBuffers()
                        glView.onPause()
                        glView.visibility = View.GONE
                    } catch (_: Throwable) {}
                }
                glPortraitViewInstance = null
                latestPortraitPipelineManager?.onExitPortraitMode()
                latestOnPortraitOemExtensionChanged(false)
                latestOnNightBindingChanged(false, null)
                latestOnHdrExtensionBindingChanged(false)
                try {
                    orientationEventListener.disable()
                } catch (_: Throwable) {}
                session.orientationEventListener = null
                try {
                    pv.previewStreamState.removeObserver(streamObserver)
                } catch (_: Throwable) {}
                try {
                    val provider = session.cameraProvider
                    val bound = session.currentlyBoundUseCases()
                    if (provider != null && bound.isNotEmpty()) {
                        provider.unbind(*bound.toTypedArray())
                    } else {
                        provider?.unbindAll()
                    }
                } catch (_: Throwable) {}
                try {
                    session.boundPreview?.setSurfaceProvider(null)
                    session.boundSecondaryPreview?.setSurfaceProvider(null)
                } catch (_: Throwable) {}
                try {
                    latestOnDualCameraReleaseImmediate?.invoke()
                } catch (_: Throwable) {}
                session.isDirectDualCameraActive = false
                session.isSurfaceProviderAttached = false
                session.boundCamera = null
                session.boundPreview = null
                session.boundSecondaryPreview = null
                session.boundImageCapture = null
                session.boundVideoCapture = null
                session.boundConfig = null
            }
        }

        // Pause / resume orientation sensor when full-screen overlays cover the viewfinder
        // without detaching Preview.setSurfaceProvider mid-session (prevents DeferrableSurface reset & CaptureSession mismatches)
        LaunchedEffect(shouldPausePreview, previewViewInstance) {
            val listener = session.orientationEventListener ?: return@LaunchedEffect
            if (shouldPausePreview) {
                try {
                    listener.disable()
                } catch (_: Throwable) {}
            } else {
                try {
                    if (listener.canDetectOrientation()) {
                        listener.enable()
                    }
                } catch (_: Throwable) {}
            }
        }

        var isLifecycleStarted by remember(lifecycleOwner) {
            mutableStateOf(
                lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
            )
        }
        DisposableEffect(lifecycleOwner) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                when (event) {
                    androidx.lifecycle.Lifecycle.Event.ON_START -> isLifecycleStarted = true
                    androidx.lifecycle.Lifecycle.Event.ON_STOP -> isLifecycleStarted = false
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }
        val isDualSessionPaused = targetBindingRequest.core.isDualMode && (shouldPausePreview || !isLifecycleStarted)

        // Atomic CameraX binding: eliminates double unbindAll() and avoids partial mid-session UseCase mutations
        LaunchedEffect(
            previewViewInstance,
            lifecycleOwner,
            targetBindingRequest,
            glDualViewInstance,
            glSpotColorViewInstance,
            isDualSessionPaused
        ) {
            val pv = previewViewInstance ?: return@LaunchedEffect
            if (targetBindingRequest.core.isDualMode && glDualViewInstance == null && !isDualSessionPaused) {
                return@LaunchedEffect
            }
            if (targetBindingRequest.core.isSpotColorMode && glSpotColorViewInstance == null) {
                return@LaunchedEffect
            }
            val prevConfig = session.boundConfig
            if (prevConfig == targetBindingRequest &&
                !isDualSessionPaused &&
                (session.boundCamera != null || session.isDirectDualCameraActive)
            ) {
                if (!session.isSurfaceProviderAttached) {
                    when {
                        targetBindingRequest.core.isDualMode -> {
                            if (!session.isDirectDualCameraActive) {
                                glDualViewInstance?.let { dualGl ->
                                    val mainExec = ContextCompat.getMainExecutor(context)
                                    session.boundPreview?.setSurfaceProvider(dualGl.createRearSurfaceProvider(mainExec))
                                    session.boundSecondaryPreview?.setSurfaceProvider(dualGl.createFrontSurfaceProvider(mainExec))
                                }
                            }
                        }
                        targetBindingRequest.core.isSpotColorMode -> {
                            glSpotColorViewInstance?.let { spotGl ->
                                val mainExec = ContextCompat.getMainExecutor(context)
                                session.boundPreview?.setSurfaceProvider(spotGl.createCameraSurfaceProvider(mainExec))
                            }
                        }
                        else -> {
                            session.boundPreview?.setSurfaceProvider(pv.surfaceProvider)
                        }
                    }
                    session.isSurfaceProviderAttached = true
                }
                return@LaunchedEffect
            }

            val mainExecutor = ContextCompat.getMainExecutor(context)
            try {
                val cameraProvider = session.cameraProvider
                    ?: ProcessCameraProvider.getInstance(context).awaitProvider(mainExecutor).also {
                        session.cameraProvider = it
                    }
                if (session.isDisposed.get()) return@LaunchedEffect

                if (prevConfig?.core?.isDualMode == true || session.isDirectDualCameraActive || isDualSessionPaused) {
                    try {
                        latestOnDualCameraReleaseRequested?.invoke()
                    } catch (_: Throwable) {}
                    session.isDirectDualCameraActive = false
                }

                if (isDualSessionPaused) {
                    try { cameraProvider.unbindAll() } catch (_: Throwable) {}
                    session.clearCameraStateObserver()
                    session.clearAnalysis()
                    session.isSurfaceProviderAttached = false
                    session.boundCamera = null
                    session.boundPreview = null
                    session.boundSecondaryPreview = null
                    session.boundImageCapture = null
                    session.boundVideoCapture = null
                    session.boundConfig = null
                    return@LaunchedEffect
                }

                awaitViewAttachedAndLaidOut(pv)
                if (session.isDisposed.get()) return@LaunchedEffect

                val selector = buildTargetCameraSelector(
                    lensFacing = targetBindingRequest.core.lensFacing,
                    selectedCameraId = targetBindingRequest.core.selectedCameraId
                )

                // Configuration changed: tear down stale use cases cleanly before rebinding.
                val prevCamera = session.boundCamera
                val prevPreview = session.boundPreview
                val prevSecondaryPreview = session.boundSecondaryPreview
                session.clearCameraStateObserver()
                session.clearAnalysis()
                session.isSurfaceProviderAttached = false
                if (!targetBindingRequest.core.isPortraitMode) {
                    latestOnPortraitOemExtensionChanged(false)
                    glPortraitViewInstance?.let { glView ->
                        runOnMainThreadSafe {
                            glView.clearBuffers()
                            glView.onPause()
                            glView.visibility = View.GONE
                            if (!targetBindingRequest.core.isDualMode && !targetBindingRequest.core.isSpotColorMode) {
                                pv.visibility = View.VISIBLE
                            }
                        }
                    }
                }
                val staleUseCases = session.currentlyBoundUseCases()
                val sameRebindSession = staleUseCases.isNotEmpty() &&
                    prevConfig?.core?.viewfinderRebindKey == targetBindingRequest.core.viewfinderRebindKey &&
                    prevConfig.core.isVideoMode == targetBindingRequest.core.isVideoMode &&
                    prevConfig.core.isSlowMotionMode == targetBindingRequest.core.isSlowMotionMode &&
                    prevConfig.core.selectedSlowMotionFps == targetBindingRequest.core.selectedSlowMotionFps &&
                    prevConfig.core.isPortraitMode == targetBindingRequest.core.isPortraitMode &&
                    prevConfig.core.isNightMode == targetBindingRequest.core.isNightMode &&
                    prevConfig.core.isDualMode == targetBindingRequest.core.isDualMode &&
                    prevConfig.core.isSpotColorMode == targetBindingRequest.core.isSpotColorMode &&
                    prevConfig.core.isSpotColorVideo == targetBindingRequest.core.isSpotColorVideo &&
                    prevConfig.core.lensFacing == targetBindingRequest.core.lensFacing &&
                    prevConfig.core.selectedCameraId == targetBindingRequest.core.selectedCameraId
                if (sameRebindSession) {
                    try {
                        cameraProvider.unbind(*staleUseCases.toTypedArray())
                    } catch (_: Throwable) {
                        cameraProvider.unbindAll()
                    }
                } else {
                    cameraProvider.unbindAll()
                }
                try {
                    prevPreview?.setSurfaceProvider(null)
                    prevSecondaryPreview?.setSurfaceProvider(null)
                } catch (_: Throwable) {}
                session.boundCamera = null
                session.boundPreview = null
                session.boundSecondaryPreview = null
                session.boundImageCapture = null
                session.boundVideoCapture = null

                if (prevCamera != null &&
                    prevConfig != null &&
                    (prevConfig.core.lensFacing != targetBindingRequest.core.lensFacing ||
                        prevConfig.core.selectedCameraId != targetBindingRequest.core.selectedCameraId ||
                        prevConfig.core.viewfinderRebindKey != targetBindingRequest.core.viewfinderRebindKey ||
                        prevConfig.core.isVideoMode != targetBindingRequest.core.isVideoMode ||
                        prevConfig.core.isSlowMotionMode != targetBindingRequest.core.isSlowMotionMode ||
                        prevConfig.core.selectedSlowMotionFps != targetBindingRequest.core.selectedSlowMotionFps ||
                        prevConfig.core.isPortraitMode != targetBindingRequest.core.isPortraitMode ||
                        prevConfig.core.isNightMode != targetBindingRequest.core.isNightMode ||
                        prevConfig.core.isDualMode != targetBindingRequest.core.isDualMode ||
                        prevConfig.core.isSpotColorMode != targetBindingRequest.core.isSpotColorMode ||
                        prevConfig.core.isSpotColorVideo != targetBindingRequest.core.isSpotColorVideo)
                ) {
                    awaitCameraClosed(prevCamera)
                    if (session.isDisposed.get()) return@LaunchedEffect
                }

                val snapshotState = latestUiState
                val is16_9 = if (!targetBindingRequest.core.isVideoMode) {
                    targetBindingRequest.core.hardwareBindAspectRatio == CaptureAspectRatio.RATIO_16_9
                } else {
                    targetBindingRequest.core.aspectRatio == CaptureAspectRatio.RATIO_16_9 ||
                        targetBindingRequest.core.aspectRatio == CaptureAspectRatio.RATIO_FULL
                }
                val sharedAspectStrategy = if (is16_9) {
                    androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                } else {
                    androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                }
                val defaultAspectResolutionSelector = androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
                    .setAspectRatioStrategy(sharedAspectStrategy)
                    .build()
                val displayRotation = pv.display?.rotation ?: Surface.ROTATION_0
                latestOnTargetRotationChanged(displayRotation)

                fun buildPreviewUseCase(): Preview {
                    val previewBuilder = Preview.Builder()
                        .setResolutionSelector(defaultAspectResolutionSelector)
                        .setTargetRotation(displayRotation)
                        .apply {
                            if (targetBindingRequest.core.isVideoMode) {
                                setDynamicRange(DynamicRange.SDR)
                            }
                        }
                    attachActiveLensCaptureCallback(
                        previewBuilder = previewBuilder,
                        mainExecutor = mainExecutor,
                        session = session,
                        onFocalChanged = { focalMm, physicalId ->
                            if (!session.isDisposed.get()) {
                                latestOnActiveLensFocalLengthChanged(focalMm, physicalId)
                            }
                        },
                        onLowLightChanged = { isLowLight ->
                            if (!session.isDisposed.get()) {
                                latestOnLowLightChanged(isLowLight)
                            }
                        },
                        onExposureTelemetry = { exposureNs, iso ->
                            if (!session.isDisposed.get()) {
                                latestOnExposureTelemetry?.invoke(exposureNs, iso)
                            }
                        },
                        onColorTransformTelemetry = { transform ->
                            if (!session.isDisposed.get()) {
                                latestOnColorTransformTelemetry?.invoke(transform)
                            }
                        }
                    )
                    return previewBuilder.build()
                }

                fun attachBoundPreview(preview: Preview) {
                    session.boundPreview = preview
                    preview.setSurfaceProvider(pv.surfaceProvider)
                    session.isSurfaceProviderAttached = true
                }

                val boundCamera: androidx.camera.core.Camera? = if (targetBindingRequest.core.isDualMode) {
                    // Two-Tier Concurrent Dual Capture via DualCaptureModeController:
                    // Tier 1: CameraX ConcurrentCamera (Preview + ImageAnalysis at 1280x720)
                    // Tier 2: Direct Camera2 Dual-Session fallback when availableConcurrentCameraInfos is empty
                    val dualGl = glDualViewInstance
                    val bindHandler = latestOnDualCameraBindRequested
                    if (dualGl == null) {
                        session.isDirectDualCameraActive = false
                        null
                    } else if (bindHandler != null) {
                        val outcome = bindHandler(cameraProvider, lifecycleOwner, dualGl, displayRotation)
                        session.isDirectDualCameraActive = outcome.isActive && outcome.isDirectCamera2
                        session.isSurfaceProviderAttached = outcome.isActive
                        outcome.primaryCamera
                    } else {
                        // Standalone fallback if CameraViewfinder is rendered without ViewModel coordinator
                        val concurrentPair = try {
                            cameraProvider.availableConcurrentCameraInfos.firstOrNull { group ->
                                val hasBack = group.any { it.lensFacing == CameraSelector.LENS_FACING_BACK }
                                val hasFront = group.any { it.lensFacing == CameraSelector.LENS_FACING_FRONT }
                                hasBack && hasFront
                            }
                        } catch (_: Throwable) {
                            null
                        }
                        if (concurrentPair == null) {
                            latestOnDualCameraSupportChanged(
                                false,
                                context.getString(com.example.R.string.dual_unsupported_body)
                            )
                            latestOnStreamStateChanged(false)
                            null
                        } else {
                            try {
                                val rearInfo = concurrentPair.first { it.lensFacing == CameraSelector.LENS_FACING_BACK }
                                val frontInfo = concurrentPair.first { it.lensFacing == CameraSelector.LENS_FACING_FRONT }
                                val rearSelector = buildTargetCameraSelector(CameraSelector.LENS_FACING_BACK, extractCameraIdFromInfo(rearInfo))
                                val frontSelector = buildTargetCameraSelector(CameraSelector.LENS_FACING_FRONT, extractCameraIdFromInfo(frontInfo))
                                val dual720pSelector = androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
                                    .setAspectRatioStrategy(androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                                    .setResolutionStrategy(
                                        androidx.camera.core.resolutionselector.ResolutionStrategy(
                                            android.util.Size(1280, 720),
                                            androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                                        )
                                    )
                                    .build()
                                val rearPreview = Preview.Builder()
                                    .setResolutionSelector(dual720pSelector)
                                    .setTargetRotation(displayRotation)
                                    .build()
                                val frontPreview = Preview.Builder()
                                    .setResolutionSelector(dual720pSelector)
                                    .setTargetRotation(displayRotation)
                                    .build()
                                rearPreview.setSurfaceProvider(dualGl.createRearSurfaceProvider(mainExecutor))
                                frontPreview.setSurfaceProvider(dualGl.createFrontSurfaceProvider(mainExecutor))
                                val concurrentCam = cameraProvider.bindToLifecycle(
                                    listOf(
                                        ConcurrentCamera.SingleCameraConfig(rearSelector, UseCaseGroup.Builder().addUseCase(rearPreview).build(), lifecycleOwner),
                                        ConcurrentCamera.SingleCameraConfig(frontSelector, UseCaseGroup.Builder().addUseCase(frontPreview).build(), lifecycleOwner)
                                    )
                                )
                                session.boundPreview = rearPreview
                                session.boundSecondaryPreview = frontPreview
                                session.isSurfaceProviderAttached = true
                                latestOnDualCameraSupportChanged(true, null)
                                latestOnStreamStateChanged(true)
                                val primaryCam = concurrentCam.cameras.firstOrNull {
                                    it.cameraInfo.lensFacing == CameraSelector.LENS_FACING_BACK
                                } ?: concurrentCam.cameras.firstOrNull()
                                if (primaryCam != null) {
                                    latestOnCameraBound(primaryCam, cameraProvider, null, null)
                                }
                                primaryCam
                            } catch (concurrentErr: Throwable) {
                                try { cameraProvider.unbindAll() } catch (_: Throwable) {}
                                latestOnDualCameraSupportChanged(
                                    false,
                                    context.getString(com.example.R.string.dual_unsupported_body)
                                )
                                latestOnStreamStateChanged(false)
                                null
                            }
                        }
                    }
                } else if (targetBindingRequest.core.isSpotColorMode) {
                    // Spot Color Mode: bind Preview to SpotColorGLSurfaceView + ImageCapture for full-res photo output
                    val spotGl = glSpotColorViewInstance
                    if (spotGl == null) {
                        null
                    } else {
                        try {
                            val spotPreview = buildPreviewUseCase()
                            spotPreview.setSurfaceProvider(spotGl.createCameraSurfaceProvider(mainExecutor))
                            val spotImageCapture = if (!targetBindingRequest.core.isSpotColorVideo) {
                                val selectorHasFlash = try {
                                    cameraProvider.getCameraInfo(selector).hasFlashUnit()
                                } catch (_: Throwable) {
                                    snapshotState.isFlashAvailable
                                }
                                ImageCapture.Builder()
                                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                                    .setJpegQuality(96)
                                    .setTargetRotation(displayRotation)
                                    .setResolutionSelector(defaultAspectResolutionSelector)
                                    .setFlashMode(if (selectorHasFlash) snapshotState.flashMode.toCameraXFlashMode() else ImageCapture.FLASH_MODE_OFF)
                                    .build()
                            } else {
                                null
                            }
                            val boundCam = if (spotImageCapture != null) {
                                cameraProvider.bindToLifecycle(lifecycleOwner, selector, spotPreview, spotImageCapture)
                            } else {
                                cameraProvider.bindToLifecycle(lifecycleOwner, selector, spotPreview)
                            }
                            session.boundPreview = spotPreview
                            session.boundImageCapture = spotImageCapture
                            session.isSurfaceProviderAttached = true
                            latestOnStreamStateChanged(true)
                            latestOnCameraBound(boundCam, cameraProvider, spotImageCapture, null)
                            boundCam
                        } catch (spotErr: Throwable) {
                            android.util.Log.e("CameraViewfinder", "Spot Color camera bind failed: ${spotErr.message}", spotErr)
                            latestOnCameraError("Unable to open Spot Color camera: ${spotErr.message}", false)
                            null
                        }
                    }
                } else if (!targetBindingRequest.core.isVideoMode) {
                    val selectorHasFlash = try {
                        cameraProvider.getCameraInfo(selector).hasFlashUnit()
                    } catch (_: Throwable) {
                        snapshotState.isFlashAvailable
                    }
                    val canScreenFlash = targetBindingRequest.core.lensFacing == CameraSelector.LENS_FACING_FRONT && !selectorHasFlash
                    val screenFlashImpl = if (canScreenFlash) {
                        object : ImageCapture.ScreenFlash {
                            override fun apply(
                                expirationTimeMillis: Long,
                                screenFlashListener: ImageCapture.ScreenFlashListener
                            ) {
                                mainExecutor.execute {
                                    if (session.isDisposed.get()) {
                                        screenFlashListener.onCompleted()
                                    } else {
                                        latestOnScreenFlashApplyRequested(expirationTimeMillis, screenFlashListener)
                                    }
                                }
                            }

                            override fun clear() {
                                mainExecutor.execute {
                                    latestOnScreenFlashClearRequested()
                                }
                            }
                        }
                    } else {
                        null
                    }
                    val initialFlashMode = when {
                        selectorHasFlash -> snapshotState.flashMode.toCameraXFlashMode()
                        canScreenFlash && (snapshotState.screenFlashMode == ScreenFlashMode.ON ||
                            (snapshotState.screenFlashMode == ScreenFlashMode.AUTO && snapshotState.isScreenFlashLowLightDetected)) ->
                            ImageCapture.FLASH_MODE_SCREEN
                        else -> ImageCapture.FLASH_MODE_OFF
                    }
                    val captureMode = resolveStillCaptureMode(
                        cameraProvider = cameraProvider,
                        selector = selector,
                        capturePriority = targetBindingRequest.core.capturePriority,
                        isSportsMode = false,
                        isNightMode = targetBindingRequest.core.isNightMode,
                        isProMode = targetBindingRequest.core.isProMode,
                        isHdrEnabled = targetBindingRequest.core.isHdrEnabled,
                        initialFlashMode = initialFlashMode
                    )

                    val targetSize = targetBindingRequest.core.targetCaptureSize?.takeIf { it.width > 0 && it.height > 0 }
                    val jpegQuality = if (!targetBindingRequest.core.isProMode && targetBindingRequest.core.capturePriority == CapturePriority.QUALITY) 100 else 95
                    val imageCaptureBuilder = ImageCapture.Builder()
                        .setCaptureMode(captureMode)
                        .setJpegQuality(jpegQuality)
                        .setTargetRotation(displayRotation)
                        .apply {
                            if (screenFlashImpl != null) {
                                setScreenFlash(screenFlashImpl)
                            }
                        }
                        .setFlashMode(initialFlashMode)

                    val allowedResolutionMode =
                        androidx.camera.core.resolutionselector.ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE

                    if (targetSize != null) {
                        val bindRatio = targetBindingRequest.core.hardwareBindAspectRatio
                        val is16_9Bind = bindRatio == CaptureAspectRatio.RATIO_16_9
                        val aspectStrategy = if (is16_9Bind) {
                            androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                        } else {
                            androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                        }
                        val resolutionSelector = androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
                            .setAllowedResolutionMode(allowedResolutionMode)
                            .setResolutionStrategy(
                                androidx.camera.core.resolutionselector.ResolutionStrategy(
                                    targetSize,
                                    androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                )
                            )
                            .setResolutionFilter { supportedSizes, _ ->
                                val exact = supportedSizes.firstOrNull {
                                    (it.width == targetSize.width && it.height == targetSize.height) ||
                                        (it.width == targetSize.height && it.height == targetSize.width)
                                }
                                if (exact != null) {
                                    listOf(exact) + supportedSizes.filterNot { it == exact }
                                } else {
                                    supportedSizes
                                }
                            }
                            .setAspectRatioStrategy(aspectStrategy)
                            .build()
                        imageCaptureBuilder.setResolutionSelector(resolutionSelector)
                    } else {
                        val highestSelector = androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
                            .setAllowedResolutionMode(allowedResolutionMode)
                            .setResolutionStrategy(
                                androidx.camera.core.resolutionselector.ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY
                            )
                            .setAspectRatioStrategy(sharedAspectStrategy)
                            .build()
                        imageCaptureBuilder.setResolutionSelector(highestSelector)
                    }

                    val imageCapture = imageCaptureBuilder.build()

                    val camera: androidx.camera.core.Camera? = try {
                        val activePortraitMgr = if (targetBindingRequest.core.isPortraitMode) {
                            latestPortraitPipelineManager
                        } else {
                            null
                        }
                        if (activePortraitMgr != null) {
                            latestOnHdrExtensionBindingChanged(false)
                            // Dual-stage Portrait Mode binding (strictly isolated from Photo/Pro/Video)
                            val capability = activePortraitMgr.resolveLivePreviewStrategy(
                                cameraProvider = cameraProvider,
                                baseSelector = selector,
                                mainExecutor = mainExecutor
                            )
                            var oemBoundCamera: androidx.camera.core.Camera? = null
                            if (capability.strategy == PortraitPreviewStrategy.NATIVE_OEM_BOKEH) {
                                try {
                                    // Extensions must bind Preview + ImageCapture only
                                    val oemPreview = Preview.Builder()
                                        .setResolutionSelector(defaultAspectResolutionSelector)
                                        .setTargetRotation(displayRotation)
                                        .build()
                                    val oemImageCapture = imageCapture
                                    val oemCamera = cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        capability.effectiveSelector,
                                        oemPreview,
                                        oemImageCapture
                                    )
                                    attachBoundPreview(oemPreview)
                                    session.boundImageCapture = oemImageCapture
                                    latestOnPortraitOemExtensionChanged(true)
                                    oemBoundCamera = oemCamera
                                } catch (extErr: Throwable) {
                                    android.util.Log.w(
                                        "CameraViewfinder",
                                        "ExtensionMode.BOKEH bind failed, falling back to GL Portrait Shader: ${extErr.message}"
                                    )
                                    latestOnPortraitOemExtensionChanged(false)
                                    try {
                                        cameraProvider.unbindAll()
                                    } catch (_: Throwable) {}
                                }
                            }

                            if (oemBoundCamera != null) {
                                oemBoundCamera
                            } else {
                                latestOnPortraitOemExtensionChanged(false)
                                val (portraitAnalysis, exec) = buildPortraitImageAnalysis(
                                    mainExecutor = mainExecutor,
                                    session = session,
                                    aspectRatio = targetBindingRequest.core.aspectRatio,
                                    portraitPipelineManager = activePortraitMgr,
                                    glViewProvider = { glPortraitViewInstance },
                                    onHistogramData = { bins -> latestOnHistogramData(bins) },
                                    onHistogramSampled = { data -> latestOnHistogramSampled(data) },
                                    onBackdropBitmap = { bmp -> blurredBackdropBitmap = bmp },
                                    onPortraitTelemetry = { hasSubject, count, source ->
                                        latestOnPortraitStatusUpdate?.invoke(
                                            hasSubject,
                                            count,
                                            source,
                                            session.portraitQualityTier.get()
                                        )
                                    }
                                )
                                session.analysisExecutor = exec
                                session.boundImageAnalysis = portraitAnalysis
                                try {
                                    val portraitPreview = buildPreviewUseCase()
                                    val bound = cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        selector,
                                        portraitPreview,
                                        imageCapture,
                                        portraitAnalysis
                                    )
                                    attachBoundPreview(portraitPreview)
                                    session.boundImageCapture = imageCapture
                                    bound
                                } catch (portraitAnalysisErr: Throwable) {
                                    android.util.Log.w(
                                        "CameraViewfinder",
                                        "Portrait 3-use-case bind failed, binding Preview+ImageCapture: ${portraitAnalysisErr.message}"
                                    )
                                    session.clearAnalysis()
                                    try {
                                        cameraProvider.unbindAll()
                                    } catch (_: Throwable) {}
                                    val twoUseCasePreview = buildPreviewUseCase()
                                    val bound = cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        selector,
                                        twoUseCasePreview,
                                        imageCapture
                                    )
                                    attachBoundPreview(twoUseCasePreview)
                                    session.boundImageCapture = imageCapture
                                    bound
                                }
                            }
                        } else if (targetBindingRequest.core.isNightMode) {
                            latestOnPortraitOemExtensionChanged(false)
                            latestOnHdrExtensionBindingChanged(false)
                            val activeNightMgr = latestNightPipelineManager
                            val nightCap = activeNightMgr?.resolveNightBinding(
                                cameraProvider = cameraProvider,
                                baseSelector = selector,
                                mainExecutor = mainExecutor
                            )
                            var nightExtensionCamera: androidx.camera.core.Camera? = null
                            if (nightCap != null && nightCap.isExtensionSupported) {
                                try {
                                    // CameraX Night Extension requires Preview + ImageCapture only (never ImageAnalysis)
                                    val nightExtPreview = Preview.Builder()
                                        .setResolutionSelector(defaultAspectResolutionSelector)
                                        .setTargetRotation(displayRotation)
                                        .build()
                                    val boundNightCam = cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        nightCap.effectiveSelector,
                                        nightExtPreview,
                                        imageCapture
                                    )
                                    attachBoundPreview(nightExtPreview)
                                    session.boundImageCapture = imageCapture
                                    latestOnNightBindingChanged(true, nightCap.estimatedLatencyMs)
                                    nightExtensionCamera = boundNightCam
                                } catch (extErr: Throwable) {
                                    android.util.Log.w(
                                        "CameraViewfinder",
                                        "ExtensionMode.NIGHT bind failed, falling back to Multi-Frame Stack: ${extErr.message}"
                                    )
                                    latestOnNightBindingChanged(false, null)
                                    try {
                                        cameraProvider.unbindAll()
                                    } catch (_: Throwable) {}
                                }
                            }
                            if (nightExtensionCamera != null) {
                                nightExtensionCamera
                            } else {
                                latestOnNightBindingChanged(false, null)
                                if (targetBindingRequest.isAnalysisNeeded) {
                                    val (analysis, exec) = buildCombinedImageAnalysis(
                                        mainExecutor = mainExecutor,
                                        session = session,
                                        aspectRatio = targetBindingRequest.core.hardwareBindAspectRatio,
                                        targetRotation = displayRotation,
                                        preferHighResolution = false,
                                        sportsFrameRingBufferProvider = { latestSportsFrameRingBuffer },
                                        onHistogramData = { bins -> latestOnHistogramData(bins) },
                                        onHistogramSampled = { data -> latestOnHistogramSampled(data) },
                                        onBackdropBitmap = { bmp -> blurredBackdropBitmap = bmp },
                                        onProAssistFrame = { frame -> latestOnProAssistFrame(frame) }
                                    )
                                    session.analysisExecutor = exec
                                    session.boundImageAnalysis = analysis
                                    try {
                                        val nightPreview = buildPreviewUseCase()
                                        val bound = cameraProvider.bindToLifecycle(
                                            lifecycleOwner,
                                            selector,
                                            nightPreview,
                                            imageCapture,
                                            analysis
                                        )
                                        attachBoundPreview(nightPreview)
                                        session.boundImageCapture = imageCapture
                                        bound
                                    } catch (e: Throwable) {
                                        session.clearAnalysis()
                                        try { cameraProvider.unbindAll() } catch (_: Throwable) {}
                                        val nightTwoPreview = buildPreviewUseCase()
                                        val bound = cameraProvider.bindToLifecycle(
                                            lifecycleOwner,
                                            selector,
                                            nightTwoPreview,
                                            imageCapture
                                        )
                                        attachBoundPreview(nightTwoPreview)
                                        session.boundImageCapture = imageCapture
                                        bound
                                    }
                                } else {
                                    val nightPreview = buildPreviewUseCase()
                                    val bound = cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        selector,
                                        nightPreview,
                                        imageCapture
                                    )
                                    attachBoundPreview(nightPreview)
                                    session.boundImageCapture = imageCapture
                                    bound
                                }
                            }
                        } else {
                            latestOnPortraitOemExtensionChanged(false)
                            latestOnNightBindingChanged(false, null)

                            // 1) In PHOTO mode with HDR ON (and RAW OFF), prioritize CameraX ExtensionMode.HDR
                            //    (Extensions require Preview + ImageCapture only; if unavailable/downgraded,
                            //    fall back to base camera + software HDR tone-mapping pass).
                            val wantsHardwareHdrExt = targetBindingRequest.core.isHdrEnabled &&
                                targetBindingRequest.core.isRawOffForHdr &&
                                snapshotState.cameraMode == CameraMode.PHOTO
                            var hdrExtBoundCamera: androidx.camera.core.Camera? = null
                            if (wantsHardwareHdrExt) {
                                val hdrResolution = resolveStandardPhotoExtensionSelector(
                                    context = context,
                                    cameraProvider = cameraProvider,
                                    baseSelector = selector,
                                    isHdrEnabled = true,
                                    mainExecutor = mainExecutor
                                )
                                if (hdrResolution != null && hdrResolution.isHdrExtension) {
                                    try {
                                        val hdrPreview = buildPreviewUseCase()
                                        val boundHdrCam = cameraProvider.bindToLifecycle(
                                            lifecycleOwner,
                                            hdrResolution.selector,
                                            hdrPreview,
                                            imageCapture
                                        )
                                        val boundRes = imageCapture.resolutionInfo?.resolution
                                        val isSevereDowngrade = targetSize != null &&
                                            boundRes != null &&
                                            (boundRes.width.toLong() * boundRes.height.toLong()) < (targetSize.width.toLong() * targetSize.height.toLong()) * 72L / 100L
                                        if (isSevereDowngrade) {
                                            android.util.Log.w(
                                                "CameraViewfinder",
                                                "ExtensionMode.HDR downgraded resolution to ${boundRes.width}x${boundRes.height} vs ${targetSize.width}x${targetSize.height}; falling back to full-res + software HDR"
                                            )
                                            latestOnHdrExtensionBindingChanged(false)
                                            try { cameraProvider.unbindAll() } catch (_: Throwable) {}
                                        } else {
                                            attachBoundPreview(hdrPreview)
                                            session.boundImageCapture = imageCapture
                                            latestOnHdrExtensionBindingChanged(true)
                                            hdrExtBoundCamera = boundHdrCam
                                        }
                                    } catch (extErr: Throwable) {
                                        android.util.Log.w(
                                            "CameraViewfinder",
                                            "ExtensionMode.HDR bind failed, falling back to base camera + software HDR: ${extErr.message}"
                                        )
                                        latestOnHdrExtensionBindingChanged(false)
                                        try { cameraProvider.unbindAll() } catch (_: Throwable) {}
                                    }
                                } else {
                                    latestOnHdrExtensionBindingChanged(false)
                                }
                            } else {
                                latestOnHdrExtensionBindingChanged(false)
                            }

                            if (hdrExtBoundCamera != null) {
                                hdrExtBoundCamera
                            } else if (targetBindingRequest.core.isPanoramaMode) {
                                // Panorama Mode captures directly from full-sensor ImageAnalysis (no ImageCapture needed).
                                // Binding Preview + ImageAnalysis with HIGHEST_AVAILABLE_STRATEGY ensures 1920px+ / full sensor stream (never 640x480).
                                val (panoAnalysis, panoExec) = buildCombinedImageAnalysis(
                                    mainExecutor = mainExecutor,
                                    session = session,
                                    aspectRatio = targetBindingRequest.core.hardwareBindAspectRatio,
                                    targetRotation = displayRotation,
                                    preferHighResolution = true,
                                    customResolutionSelector = com.example.mode.PanoramaModeController.buildPanoramaResolutionSelector(),
                                    sportsFrameRingBufferProvider = { latestSportsFrameRingBuffer },
                                    onHistogramData = { bins -> latestOnHistogramData(bins) },
                                    onHistogramSampled = { data -> latestOnHistogramSampled(data) },
                                    onBackdropBitmap = { bmp -> blurredBackdropBitmap = bmp },
                                    onProAssistFrame = { frame -> latestOnProAssistFrame(frame) }
                                )
                                session.analysisExecutor = panoExec
                                session.boundImageAnalysis = panoAnalysis
                                try {
                                    val panoPreview = buildPreviewUseCase()
                                    val bound = cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        selector,
                                        panoPreview,
                                        panoAnalysis
                                    )
                                    attachBoundPreview(panoPreview)
                                    session.boundImageCapture = null
                                    isBoundWithoutImageCapture = true
                                    val boundAnalysisRes = panoAnalysis.resolutionInfo?.resolution
                                    android.util.Log.i(
                                        "CameraViewfinder",
                                        "Panorama ImageAnalysis bound at ${boundAnalysisRes?.width}x${boundAnalysisRes?.height}"
                                    )
                                    bound
                                } catch (panoErr: Throwable) {
                                    android.util.Log.w(
                                        "CameraViewfinder",
                                        "Panorama 2-use-case max-res bind failed (${panoErr.message}); retrying 1920px+ 2-use-case fallback",
                                        panoErr
                                    )
                                    session.clearAnalysis()
                                    try { cameraProvider.unbindAll() } catch (_: Throwable) {}
                                    val fallbackSelector = androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
                                        .setResolutionStrategy(
                                            androidx.camera.core.resolutionselector.ResolutionStrategy(
                                                android.util.Size(1920, 1440),
                                                androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                            )
                                        )
                                        .build()
                                    val (fallbackAnalysis, fallbackExec) = buildCombinedImageAnalysis(
                                        mainExecutor = mainExecutor,
                                        session = session,
                                        aspectRatio = targetBindingRequest.core.hardwareBindAspectRatio,
                                        targetRotation = displayRotation,
                                        preferHighResolution = true,
                                        customResolutionSelector = fallbackSelector,
                                        sportsFrameRingBufferProvider = { latestSportsFrameRingBuffer },
                                        onHistogramData = { bins -> latestOnHistogramData(bins) },
                                        onHistogramSampled = { data -> latestOnHistogramSampled(data) },
                                        onBackdropBitmap = { bmp -> blurredBackdropBitmap = bmp },
                                        onProAssistFrame = { frame -> latestOnProAssistFrame(frame) }
                                    )
                                    session.analysisExecutor = fallbackExec
                                    session.boundImageAnalysis = fallbackAnalysis
                                    val panoPreview = buildPreviewUseCase()
                                    val bound = cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        selector,
                                        panoPreview,
                                        fallbackAnalysis
                                    )
                                    attachBoundPreview(panoPreview)
                                    session.boundImageCapture = null
                                    isBoundWithoutImageCapture = true
                                    bound
                                }
                            } else if (targetBindingRequest.isAnalysisNeeded) {
                                val (highResAnalysis, highResExec) = buildCombinedImageAnalysis(
                                    mainExecutor = mainExecutor,
                                    session = session,
                                    aspectRatio = targetBindingRequest.core.hardwareBindAspectRatio,
                                    targetRotation = displayRotation,
                                    preferHighResolution = true,
                                    sportsFrameRingBufferProvider = { latestSportsFrameRingBuffer },
                                    onHistogramData = { bins -> latestOnHistogramData(bins) },
                                    onHistogramSampled = { data -> latestOnHistogramSampled(data) },
                                    onBackdropBitmap = { bmp -> blurredBackdropBitmap = bmp },
                                    onProAssistFrame = { frame -> latestOnProAssistFrame(frame) }
                                )
                                session.analysisExecutor = highResExec
                                session.boundImageAnalysis = highResAnalysis

                                try {
                                    val primaryPreview = buildPreviewUseCase()
                                    val bound = cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        selector,
                                        primaryPreview,
                                        imageCapture,
                                        highResAnalysis
                                    )
                                    attachBoundPreview(primaryPreview)
                                    session.boundImageCapture = imageCapture
                                    isThreeStreamHighResCapable = true
                                    isBoundWithoutImageCapture = false
                                    bound
                                } catch (e: Throwable) {
                                    isThreeStreamHighResCapable = false
                                    session.clearAnalysis()
                                    try {
                                        cameraProvider.unbindAll()
                                    } catch (_: Throwable) {}

                                    val preferSportsHighResStream = snapshotState.cameraMode == CameraMode.SPORTS ||
                                        snapshotState.cameraMode == CameraMode.PANORAMA ||
                                        targetBindingRequest.core.isSportsStreamPriority
                                    var sportsTwoUseCaseBound: androidx.camera.core.Camera? = null
                                    if (preferSportsHighResStream) {
                                        android.util.Log.w(
                                            "CameraViewfinder",
                                            "Sports Mode 3-use-case high-res bind unsupported (${e.message}); binding 2-use-case Preview + Full-Res ImageAnalysis",
                                            e
                                        )
                                        val (sportsHighResAnalysis, sportsHighResExec) = buildCombinedImageAnalysis(
                                            mainExecutor = mainExecutor,
                                            session = session,
                                            aspectRatio = targetBindingRequest.core.hardwareBindAspectRatio,
                                            targetRotation = displayRotation,
                                            preferHighResolution = true,
                                            sportsFrameRingBufferProvider = { latestSportsFrameRingBuffer },
                                            onHistogramData = { bins -> latestOnHistogramData(bins) },
                                            onHistogramSampled = { data -> latestOnHistogramSampled(data) },
                                            onBackdropBitmap = { bmp -> blurredBackdropBitmap = bmp },
                                            onProAssistFrame = { frame -> latestOnProAssistFrame(frame) }
                                        )
                                        session.analysisExecutor = sportsHighResExec
                                        session.boundImageAnalysis = sportsHighResAnalysis
                                        try {
                                            val sportsPreview = buildPreviewUseCase()
                                            val bound = cameraProvider.bindToLifecycle(
                                                lifecycleOwner,
                                                selector,
                                                sportsPreview,
                                                sportsHighResAnalysis
                                            )
                                            attachBoundPreview(sportsPreview)
                                            session.boundImageCapture = null
                                            isBoundWithoutImageCapture = true
                                            sportsTwoUseCaseBound = bound
                                        } catch (sportsErr: Throwable) {
                                            android.util.Log.w(
                                                "CameraViewfinder",
                                                "Sports 2-use-case high-res bind failed; falling back to VGA + ImageCapture",
                                                sportsErr
                                            )
                                            session.clearAnalysis()
                                            try { cameraProvider.unbindAll() } catch (_: Throwable) {}
                                        }
                                    }

                                    if (sportsTwoUseCaseBound != null) {
                                        sportsTwoUseCaseBound
                                    } else {
                                        android.util.Log.w(
                                            "CameraViewfinder",
                                            "High-res 3-use-case binding unsupported; retrying with VGA ImageAnalysis before 2-use-case fallback",
                                            e
                                        )
                                        val (vgaAnalysis, vgaExec) = buildCombinedImageAnalysis(
                                            mainExecutor = mainExecutor,
                                            session = session,
                                            aspectRatio = targetBindingRequest.core.hardwareBindAspectRatio,
                                            targetRotation = displayRotation,
                                            preferHighResolution = false,
                                            sportsFrameRingBufferProvider = { latestSportsFrameRingBuffer },
                                            onHistogramData = { bins -> latestOnHistogramData(bins) },
                                            onHistogramSampled = { data -> latestOnHistogramSampled(data) },
                                            onBackdropBitmap = { bmp -> blurredBackdropBitmap = bmp },
                                            onProAssistFrame = { frame -> latestOnProAssistFrame(frame) }
                                        )
                                        session.analysisExecutor = vgaExec
                                        session.boundImageAnalysis = vgaAnalysis
                                        try {
                                            val vgaThreePreview = buildPreviewUseCase()
                                            val bound = cameraProvider.bindToLifecycle(
                                                lifecycleOwner,
                                                selector,
                                                vgaThreePreview,
                                                imageCapture,
                                                vgaAnalysis
                                            )
                                            attachBoundPreview(vgaThreePreview)
                                            session.boundImageCapture = imageCapture
                                            isBoundWithoutImageCapture = false
                                            bound
                                        } catch (e2: Throwable) {
                                            android.util.Log.w(
                                                "CameraViewfinder",
                                                "3-use-case binding unsupported; falling back to 2-use-case Preview + ImageCapture",
                                                e2
                                            )
                                            session.clearAnalysis()
                                            try {
                                                cameraProvider.unbindAll()
                                            } catch (_: Throwable) {}
                                            val twoUseCasePreview = buildPreviewUseCase()
                                            val bound = cameraProvider.bindToLifecycle(
                                                lifecycleOwner,
                                                selector,
                                                twoUseCasePreview,
                                                imageCapture
                                            )
                                            attachBoundPreview(twoUseCasePreview)
                                            session.boundImageCapture = imageCapture
                                            isBoundWithoutImageCapture = false
                                            bound
                                        }
                                    }
                                }
                            } else {
                                val canUseAutoPhotoExt = snapshotState.cameraMode == CameraMode.PHOTO &&
                                    targetBindingRequest.core.isRawOffForHdr &&
                                    !targetBindingRequest.core.isHdrEnabled
                                val autoExtRes = if (canUseAutoPhotoExt) {
                                    resolveStandardPhotoExtensionSelector(
                                        context = context,
                                        cameraProvider = cameraProvider,
                                        baseSelector = selector,
                                        isHdrEnabled = false,
                                        mainExecutor = mainExecutor
                                    )
                                } else {
                                    null
                                }
                                var extBoundCamera: androidx.camera.core.Camera? = null
                                if (autoExtRes != null) {
                                    try {
                                        val extPreview = buildPreviewUseCase()
                                        val boundExtCam = cameraProvider.bindToLifecycle(
                                            lifecycleOwner,
                                            autoExtRes.selector,
                                            extPreview,
                                            imageCapture
                                        )
                                        val boundRes = imageCapture.resolutionInfo?.resolution
                                        val isSevereDowngrade = targetSize != null &&
                                            boundRes != null &&
                                            (boundRes.width.toLong() * boundRes.height.toLong()) < (targetSize.width.toLong() * targetSize.height.toLong()) * 72L / 100L
                                        if (isSevereDowngrade) {
                                            android.util.Log.w(
                                                "CameraViewfinder",
                                                "Hardware Extension AUTO downgraded resolution to ${boundRes.width}x${boundRes.height} vs ${targetSize.width}x${targetSize.height}; using full-res base camera"
                                            )
                                            try { cameraProvider.unbindAll() } catch (_: Throwable) {}
                                        } else {
                                            attachBoundPreview(extPreview)
                                            session.boundImageCapture = imageCapture
                                            extBoundCamera = boundExtCam
                                        }
                                    } catch (extErr: Throwable) {
                                        android.util.Log.w(
                                            "CameraViewfinder",
                                            "Hardware Extension (AUTO) bind failed, falling back to base camera: ${extErr.message}"
                                        )
                                        try { cameraProvider.unbindAll() } catch (_: Throwable) {}
                                    }
                                }
                                if (extBoundCamera != null) {
                                    extBoundCamera
                                } else {
                                    val stillPreview = buildPreviewUseCase()
                                    val bound = cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        selector,
                                        stillPreview,
                                        imageCapture
                                    )
                                    attachBoundPreview(stillPreview)
                                    session.boundImageCapture = imageCapture
                                    bound
                                }
                            }
                        }
                    } catch (e: Throwable) {
                        android.util.Log.w(
                            "CameraViewfinder",
                            "Standard ImageCapture bind failed: ${e.message}; attempting aspect ratio fallback",
                            e
                        )
                        session.clearAnalysis()
                        try {
                            cameraProvider.unbindAll()
                        } catch (_: Throwable) {}
                        try {
                            val fallbackPreview = buildPreviewUseCase()
                            val fallbackCaptureMode = captureMode
                            val fallbackCapture = ImageCapture.Builder()
                                .setCaptureMode(fallbackCaptureMode)
                                .setJpegQuality(jpegQuality)
                                .setTargetRotation(displayRotation)
                                .apply {
                                    if (screenFlashImpl != null) {
                                        setScreenFlash(screenFlashImpl)
                                    }
                                }
                                .setFlashMode(initialFlashMode)
                                .setResolutionSelector(defaultAspectResolutionSelector)
                                .build()
                            val fallbackCam = cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                fallbackPreview,
                                fallbackCapture
                            )
                            attachBoundPreview(fallbackPreview)
                            session.boundImageCapture = fallbackCapture
                            fallbackCam
                        } catch (e2: Throwable) {
                            android.util.Log.e("CameraViewfinder", "Fallback capture binding failed: ${e2.message}; falling back to preview-only", e2)
                            try {
                                cameraProvider.unbindAll()
                            } catch (_: Throwable) {}
                            try {
                                val previewOnlyUseCase = buildPreviewUseCase()
                                val previewOnlyCam = cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    selector,
                                    previewOnlyUseCase
                                )
                                attachBoundPreview(previewOnlyUseCase)
                                session.boundImageCapture = null
                                latestOnCameraError("Camera capture degraded: preview only", false)
                                previewOnlyCam
                            } catch (e3: Throwable) {
                                android.util.Log.e("CameraViewfinder", "Complete camera bind failure", e3)
                                session.boundImageCapture = null
                                latestOnCameraError("Camera failed to bind: ${e3.message}", true)
                                null
                            }
                        }
                    }

                    try {
                        val configuredRes = if (snapshotState.cameraMode == CameraMode.SPORTS) {
                            session.boundImageAnalysis?.resolutionInfo?.resolution
                                ?: session.boundImageCapture?.resolutionInfo?.resolution
                        } else {
                            session.boundImageCapture?.resolutionInfo?.resolution
                        }
                        if (configuredRes != null) {
                            latestOnResolutionConfigured?.invoke(configuredRes)
                        }
                    } catch (_: Exception) {}
                    if (camera != null) {
                        latestOnCameraBound(camera, cameraProvider, session.boundImageCapture, null)
                    }
                    camera
                } else {
                    var videoCaptureInstance: VideoCapture<*>? = null
                    val camera = try {
                        val cameraInfo = cameraProvider.getCameraInfo(selector)
                        val encoderSupport = try {
                            com.example.util.VideoEncoderUtil.detectVideoEncoderSupport()
                        } catch (_: Throwable) {
                            com.example.util.VideoEncoderSupport(
                                hasHardwareEncoder = false,
                                hasSoftwareEncoder = false,
                                supportedMimeTypes = emptyList(),
                                hardwareCodecs = emptyList(),
                                softwareCodecs = emptyList()
                            )
                        }
                        val videoProbe = if (encoderSupport.canEncodeVideo) {
                            try {
                                probeCameraXVideoCapabilities(context, cameraInfo)
                            } catch (probeErr: Throwable) {
                                android.util.Log.w(
                                    "CameraViewfinder",
                                    "probeCameraXVideoCapabilities failed: ${probeErr.message}",
                                    probeErr
                                )
                                CameraXVideoProbeResult(
                                    capabilitiesSource = Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES,
                                    isStabilizationSupported = false,
                                    supportedQualities = emptyList()
                                )
                            }
                        } else {
                            CameraXVideoProbeResult(
                                capabilitiesSource = Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES,
                                isStabilizationSupported = false,
                                supportedQualities = emptyList()
                            )
                        }
                        val effectiveCapSource = videoProbe.capabilitiesSource
                        val supportedQualities = videoProbe.supportedQualities

                        fun tryBindVideoCandidate(
                            stageName: String,
                            createUseCases: () -> Pair<Preview, VideoCapture<*>>
                        ): androidx.camera.core.Camera? {
                            return try {
                                try {
                                    cameraProvider.unbindAll()
                                } catch (_: Throwable) {}
                                val (previewUc, videoUc) = createUseCases()
                                val boundCam = cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    selector,
                                    previewUc,
                                    videoUc
                                )
                                attachBoundPreview(previewUc)
                                videoCaptureInstance = videoUc
                                boundCam
                            } catch (t: Throwable) {
                                android.util.Log.w(
                                    "CameraViewfinder",
                                    "VideoCapture $stageName bind failed: ${t.message}",
                                    t
                                )
                                try {
                                    cameraProvider.unbindAll()
                                } catch (_: Throwable) {}
                                null
                            }
                        }

                        // Stage 1: Primary probed Recorder + SdrScopedVideoOutput with user-configured quality/bitrate/EIS/FPS (or Slow-Motion high-speed profile).
                        val stage1Camera = if (encoderSupport.canEncodeVideo && supportedQualities.isNotEmpty()) {
                            tryBindVideoCandidate("stage1_primary") {
                                val isSlowMo = targetBindingRequest.core.isSlowMotionMode
                                val slowMoTargetFps = targetBindingRequest.core.selectedSlowMotionFps
                                val preferredQuality = if (isSlowMo) {
                                    if (slowMoTargetFps >= 240) Quality.HD else Quality.FHD
                                } else {
                                    when (targetBindingRequest.core.videoQuality ?: snapshotState.videoQuality) {
                                        VideoQualityOption.QUALITY_2160P -> Quality.UHD
                                        VideoQualityOption.QUALITY_1080P -> Quality.FHD
                                        VideoQualityOption.QUALITY_720P -> Quality.HD
                                        VideoQualityOption.QUALITY_480P -> Quality.SD
                                    }
                                }
                                val prioritizedQualities = (listOf(preferredQuality) + supportedQualities).distinct().filter {
                                    supportedQualities.contains(it)
                                }.ifEmpty { supportedQualities }

                                val activeQuality = prioritizedQualities.first()
                                val (qW, qH) = when (activeQuality) {
                                    Quality.UHD -> 3840 to 2160
                                    Quality.FHD -> 1920 to 1080
                                    Quality.HD -> 1280 to 720
                                    else -> 720 to 480
                                }
                                val selectedFps = targetBindingRequest.core.videoFps ?: snapshotState.videoFps
                                val selectedCodec = targetBindingRequest.core.videoCodec ?: snapshotState.videoCodec
                                val selectedEis = targetBindingRequest.core.isVideoStabilizationEnabled
                                    ?: snapshotState.isVideoStabilizationEnabled
                                val nominalFps = if (isSlowMo) {
                                    slowMoTargetFps
                                } else {
                                    when (selectedFps) {
                                        VideoFpsOption.FPS_120 -> 120
                                        VideoFpsOption.FPS_60 -> 60
                                        VideoFpsOption.FPS_30 -> 30
                                        VideoFpsOption.FPS_24 -> 24
                                        VideoFpsOption.FPS_AUTO -> 30
                                    }
                                }
                                val baseBitrate = com.example.util.VideoEncoderUtil.calculateNominalBitrate(qW, qH, nominalFps)
                                val targetBitrate = if (selectedCodec == VideoCodecOption.HEVC) {
                                    (baseBitrate * 0.72).toInt().coerceAtLeast(1_500_000)
                                } else {
                                    baseBitrate
                                }
                                val stabilizationSupported = videoProbe.isStabilizationSupported ||
                                    snapshotState.isVideoStabilizationSupported

                                val fallbackQuality = prioritizedQualities.last()
                                val qualitySelector = QualitySelector.fromOrderedList(
                                    prioritizedQualities,
                                    FallbackStrategy.lowerQualityOrHigherThan(fallbackQuality)
                                )
                                val videoAspectRatio = when (targetBindingRequest.core.aspectRatio) {
                                    CaptureAspectRatio.RATIO_4_3 -> AspectRatio.RATIO_4_3
                                    CaptureAspectRatio.RATIO_16_9, CaptureAspectRatio.RATIO_FULL -> AspectRatio.RATIO_16_9
                                    CaptureAspectRatio.RATIO_1_1 -> AspectRatio.RATIO_4_3
                                }

                                val recorder = Recorder.Builder()
                                    .setVideoCapabilitiesSource(effectiveCapSource)
                                    .setQualitySelector(qualitySelector)
                                    .setAspectRatio(videoAspectRatio)
                                    .setTargetVideoEncodingBitRate(targetBitrate)
                                    .build()
                                val videoCaptureBuilder = VideoCapture.Builder(SdrScopedVideoOutput(recorder))
                                    .setDynamicRange(DynamicRange.SDR)
                                    .setTargetRotation(displayRotation)
                                    .setVideoStabilizationEnabled(selectedEis && stabilizationSupported)

                                val previewUseCase = if (isSlowMo) {
                                    val hsRange = com.example.mode.SlowMotionModeController.resolveBestTargetFpsRange(
                                        cameraInfo,
                                        slowMoTargetFps
                                    )
                                    if (hsRange != null) {
                                        videoCaptureBuilder.setTargetFrameRate(hsRange)
                                    } else {
                                        videoCaptureBuilder.setTargetFrameRate(
                                            android.util.Range(slowMoTargetFps, slowMoTargetFps)
                                        )
                                    }
                                    val hsPreviewBuilder = Preview.Builder()
                                        .setResolutionSelector(defaultAspectResolutionSelector)
                                        .setTargetRotation(displayRotation)
                                        .setDynamicRange(DynamicRange.SDR)
                                    if (hsRange != null) {
                                        @Suppress("UnsafeOptInUsageError")
                                        androidx.camera.camera2.interop.Camera2Interop.Extender(hsPreviewBuilder)
                                            .setCaptureRequestOption(
                                                android.hardware.camera2.CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                                                hsRange
                                            )
                                    }
                                    attachActiveLensCaptureCallback(
                                        previewBuilder = hsPreviewBuilder,
                                        mainExecutor = mainExecutor,
                                        session = session,
                                        onFocalChanged = { focalMm, physicalId ->
                                            if (!session.isDisposed.get()) {
                                                latestOnActiveLensFocalLengthChanged(focalMm, physicalId)
                                            }
                                        },
                                        onLowLightChanged = { isLowLight ->
                                            if (!session.isDisposed.get()) {
                                                latestOnLowLightChanged(isLowLight)
                                            }
                                        },
                                        onExposureTelemetry = { exposureNs, iso ->
                                            if (!session.isDisposed.get()) {
                                                latestOnExposureTelemetry?.invoke(exposureNs, iso)
                                            }
                                        },
                                        onColorTransformTelemetry = { transform ->
                                            if (!session.isDisposed.get()) {
                                                latestOnColorTransformTelemetry?.invoke(transform)
                                            }
                                        }
                                    )
                                    hsPreviewBuilder.build()
                                } else {
                                    if (selectedFps != VideoFpsOption.FPS_AUTO) {
                                        videoCaptureBuilder.setTargetFrameRate(
                                            android.util.Range(selectedFps.fps, selectedFps.fps)
                                        )
                                    }
                                    buildPreviewUseCase()
                                }
                                previewUseCase to videoCaptureBuilder.build()
                            }
                        } else {
                            null
                        }

                        // Stage 2: Relaxed SDR-scoped fallback (drops custom bitrate/EIS/FPS/aspect constraints).
                        val stage2Camera = stage1Camera ?: if (supportedQualities.isNotEmpty()) {
                            tryBindVideoCandidate("stage2_relaxed_sdr") {
                                val fallbackPreview = Preview.Builder()
                                    .setTargetRotation(displayRotation)
                                    .setDynamicRange(DynamicRange.SDR)
                                    .build()
                                val fallbackRecorder = Recorder.Builder()
                                    .setVideoCapabilitiesSource(effectiveCapSource)
                                    .setQualitySelector(
                                        QualitySelector.fromOrderedList(
                                            supportedQualities,
                                            FallbackStrategy.lowerQualityOrHigherThan(Quality.LOWEST)
                                        )
                                    )
                                    .build()
                                val fallbackCapture = VideoCapture.Builder(SdrScopedVideoOutput(fallbackRecorder))
                                    .setDynamicRange(DynamicRange.SDR)
                                    .setTargetRotation(displayRotation)
                                    .build()
                                fallbackPreview to fallbackCapture
                            }
                        } else {
                            null
                        }

                        // Stage 3: Bare CODEC_CAPABILITIES without SdrScopedVideoOutput proxy or forced SDR/ResolutionSelector.
                        val stage3Camera = stage2Camera ?: tryBindVideoCandidate("stage3_bare_codec_caps") {
                            val fallbackPreview = Preview.Builder()
                                .setTargetRotation(displayRotation)
                                .build()
                            val fallbackRecorder = Recorder.Builder()
                                .setVideoCapabilitiesSource(Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES)
                                .setQualitySelector(
                                    QualitySelector.fromOrderedList(
                                        listOf(Quality.FHD, Quality.HD, Quality.SD, Quality.LOWEST),
                                        FallbackStrategy.lowerQualityOrHigherThan(Quality.LOWEST)
                                    )
                                )
                                .build()
                            fallbackPreview to VideoCapture.withOutput(fallbackRecorder)
                        }

                        // Stage 4: Bare Quality.LOWEST with CODEC_CAPABILITIES.
                        val stage4Camera = stage3Camera ?: tryBindVideoCandidate("stage4_lowest_codec_caps") {
                            val fallbackPreview = Preview.Builder()
                                .setTargetRotation(displayRotation)
                                .build()
                            val fallbackRecorder = Recorder.Builder()
                                .setVideoCapabilitiesSource(Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES)
                                .setQualitySelector(
                                    QualitySelector.from(
                                        Quality.LOWEST,
                                        FallbackStrategy.higherQualityOrLowerThan(Quality.LOWEST)
                                    )
                                )
                                .build()
                            fallbackPreview to VideoCapture.withOutput(fallbackRecorder)
                        }

                        // Stage 5: Canonical bare default Recorder + Preview (matches official CameraX minimal setup).
                        val stage5Camera = stage4Camera ?: tryBindVideoCandidate("stage5_canonical_default") {
                            val fallbackPreview = Preview.Builder().build()
                            val fallbackRecorder = Recorder.Builder().build()
                            fallbackPreview to VideoCapture.withOutput(fallbackRecorder)
                        }

                        if (stage5Camera != null) {
                            stage5Camera
                        } else {
                            android.util.Log.e(
                                "CameraViewfinder",
                                "All 5 VideoCapture binding stages failed. Falling back to preview-only."
                            )
                            latestOnCameraError("Video recording unavailable on this sensor", false)
                            val previewOnly = buildPreviewUseCase()
                            val boundCam = cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                previewOnly
                            )
                            attachBoundPreview(previewOnly)
                            boundCam
                        }
                    } catch (e: Exception) {
                        android.util.Log.w(
                            "CameraViewfinder",
                            "VideoCapture initialization error. Falling back to Preview only.",
                            e
                        )
                        try {
                            cameraProvider.unbindAll()
                        } catch (_: Throwable) {}
                        val previewOnly = buildPreviewUseCase()
                        val boundCam = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            selector,
                            previewOnly
                        )
                        attachBoundPreview(previewOnly)
                        boundCam
                    }

                    session.boundVideoCapture = videoCaptureInstance
                    latestOnCameraBound(camera, cameraProvider, null, videoCaptureInstance)
                    camera
                }

                session.boundCamera = boundCamera
                session.boundConfig = targetBindingRequest

                boundCamera?.let { cam ->
                    val stateObserver = Observer<CameraState> { camState ->
                        if (session.isDisposed.get()) return@Observer
                        val err = camState.error
                        if (err != null) {
                            val (msg, isFatal) = when (err.code) {
                                CameraState.ERROR_CAMERA_IN_USE -> "Camera is currently in use by another app" to false
                                CameraState.ERROR_MAX_CAMERAS_IN_USE -> "Maximum concurrent cameras in use" to false
                                CameraState.ERROR_CAMERA_DISABLED -> "Camera disabled by device policy" to true
                                CameraState.ERROR_CAMERA_FATAL_ERROR -> "Camera hardware error — please reopen camera" to true
                                CameraState.ERROR_STREAM_CONFIG -> "Camera stream configuration failed" to false
                                CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "Do Not Disturb is blocking camera" to false
                                else -> "Camera interrupted (${err.code})" to false
                            }
                            android.util.Log.w("CameraViewfinder", "CameraState error ${err.code}: $msg", err.cause)
                            latestOnCameraError(msg, isFatal)
                        }
                    }
                    session.cameraStateObserver = stateObserver
                    session.boundCameraStateLiveData = cam.cameraInfo.cameraState
                    cam.cameraInfo.cameraState.observe(lifecycleOwner, stateObserver)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                android.util.Log.e("CameraViewfinder", "CameraX bindToLifecycle failed", e)
                if (!session.isDisposed.get()) {
                    latestOnCameraError("Unable to open camera: ${e.localizedMessage ?: "hardware busy"}", false)
                }
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
private fun extractCameraIdFromInfo(cameraInfo: androidx.camera.core.CameraInfo): String? {
    return try {
        androidx.camera.camera2.interop.Camera2CameraInfo.from(cameraInfo).cameraId
    } catch (_: Throwable) {
        null
    }
}

@androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
private fun buildTargetCameraSelector(
    lensFacing: Int,
    selectedCameraId: String?
): CameraSelector {
    val builder = CameraSelector.Builder()
        .requireLensFacing(lensFacing)
    if (lensFacing == CameraSelector.LENS_FACING_BACK && !selectedCameraId.isNullOrBlank()) {
        builder.addCameraFilter { cameraInfos ->
            val matched = cameraInfos.filter { info ->
                try {
                    androidx.camera.camera2.interop.Camera2CameraInfo.from(info).cameraId == selectedCameraId
                } catch (_: Throwable) {
                    false
                }
            }
            matched.ifEmpty { cameraInfos }
        }
    }
    return builder.build()
}

internal fun computeStillCaptureMode(
    capturePriority: CapturePriority?,
    isSportsMode: Boolean,
    isNightMode: Boolean = false,
    isHdrEnabled: Boolean,
    isFlashOff: Boolean,
    isZslSupported: Boolean,
    isProMode: Boolean = false
): Int {
    // Never use CAPTURE_MODE_ZERO_SHUTTER_LAG (caps hardware streams at 8MP on many devices)
    // Pro Mode strictly uses CAPTURE_MODE_MINIMIZE_LATENCY paired with manual Camera2Interop controls.
    if (isProMode || isNightMode || isSportsMode || capturePriority == CapturePriority.LATENCY) {
        return ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
    }
    return ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
}

private data class PhotoExtensionResolution(
    val selector: CameraSelector,
    val isHdrExtension: Boolean
)

private suspend fun resolveStandardPhotoExtensionSelector(
    context: Context,
    cameraProvider: ProcessCameraProvider,
    baseSelector: CameraSelector,
    isHdrEnabled: Boolean,
    mainExecutor: java.util.concurrent.Executor
): PhotoExtensionResolution? {
    return try {
        val future = androidx.camera.extensions.ExtensionsManager.getInstanceAsync(
            context.applicationContext,
            cameraProvider
        )
        val extManager = kotlinx.coroutines.suspendCancellableCoroutine<androidx.camera.extensions.ExtensionsManager?> { cont ->
            future.addListener(
                {
                    try {
                        if (cont.isActive) cont.resume(future.get())
                    } catch (_: Throwable) {
                        if (cont.isActive) cont.resume(null)
                    }
                },
                mainExecutor
            )
        } ?: return null

        if (isHdrEnabled) {
            if (extManager.isExtensionAvailable(baseSelector, androidx.camera.extensions.ExtensionMode.HDR)) {
                PhotoExtensionResolution(
                    selector = extManager.getExtensionEnabledCameraSelector(baseSelector, androidx.camera.extensions.ExtensionMode.HDR),
                    isHdrExtension = true
                )
            } else {
                null
            }
        } else if (extManager.isExtensionAvailable(baseSelector, androidx.camera.extensions.ExtensionMode.AUTO)) {
            PhotoExtensionResolution(
                selector = extManager.getExtensionEnabledCameraSelector(baseSelector, androidx.camera.extensions.ExtensionMode.AUTO),
                isHdrExtension = false
            )
        } else {
            null
        }
    } catch (_: Throwable) {
        null
    }
}

private fun resolveStillCaptureMode(
    cameraProvider: ProcessCameraProvider,
    selector: CameraSelector,
    capturePriority: CapturePriority?,
    isSportsMode: Boolean,
    isNightMode: Boolean = false,
    isProMode: Boolean = false,
    isHdrEnabled: Boolean,
    initialFlashMode: Int
): Int {
    val isFlashOff = initialFlashMode == ImageCapture.FLASH_MODE_OFF
    val isZslSupported = try {
        cameraProvider.getCameraInfo(selector).isZslSupported
    } catch (_: Throwable) {
        false
    }
    return computeStillCaptureMode(
        capturePriority = capturePriority,
        isSportsMode = isSportsMode,
        isNightMode = isNightMode,
        isHdrEnabled = isHdrEnabled,
        isFlashOff = isFlashOff,
        isZslSupported = isZslSupported,
        isProMode = isProMode
    )
}

@androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
private fun attachActiveLensCaptureCallback(
    previewBuilder: Preview.Builder,
    mainExecutor: java.util.concurrent.Executor,
    session: ViewfinderSessionHolder,
    onFocalChanged: (Float?, String?) -> Unit,
    onLowLightChanged: (Boolean) -> Unit,
    onExposureTelemetry: ((Long, Int) -> Unit)? = null,
    onColorTransformTelemetry: ((android.hardware.camera2.params.ColorSpaceTransform?) -> Unit)? = null
) {
    var hasReportedInitial = false
    var lastFocalMm: Float? = null
    var lastPhysicalId: String? = null
    var hasReportedLowLight = false
    var lastLowLight = false
    var pendingLowLightStreak = 0
    var lastTelemetryReportNs = 0L

    androidx.camera.camera2.interop.Camera2Interop.Extender(previewBuilder)
        .setSessionCaptureCallback(
            object : android.hardware.camera2.CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    captureSession: android.hardware.camera2.CameraCaptureSession,
                    request: android.hardware.camera2.CaptureRequest,
                    result: android.hardware.camera2.TotalCaptureResult
                ) {
                    val focalMm = result.get(android.hardware.camera2.CaptureResult.LENS_FOCAL_LENGTH)
                        ?.takeIf { it.isFinite() && it > 0f }
                    val activePhysicalId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        result.get(android.hardware.camera2.CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID)
                    } else {
                        null
                    }
                    val focalChanged = (focalMm == null) != (lastFocalMm == null) ||
                        (focalMm != null && lastFocalMm != null && kotlin.math.abs(focalMm - lastFocalMm!!) > 0.01f)
                    val physicalChanged = activePhysicalId != lastPhysicalId
                    if (!hasReportedInitial || focalChanged || physicalChanged) {
                        hasReportedInitial = true
                        lastFocalMm = focalMm
                        lastPhysicalId = activePhysicalId
                        mainExecutor.execute {
                            onFocalChanged(focalMm, activePhysicalId)
                        }
                    }

                    // Evaluate AE state, AWB color transform, & exposure telemetry
                    if (!session.isScreenFlashOverlayActive.get()) {
                        val aeState = result.get(android.hardware.camera2.CaptureResult.CONTROL_AE_STATE)
                        val exposureNs = result.get(android.hardware.camera2.CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0L
                        val iso = result.get(android.hardware.camera2.CaptureResult.SENSOR_SENSITIVITY) ?: 0
                        val nowNs = System.nanoTime()
                        if ((onExposureTelemetry != null || onColorTransformTelemetry != null) &&
                            (nowNs - lastTelemetryReportNs >= 200_000_000L)
                        ) {
                            lastTelemetryReportNs = nowNs
                            val awbMode = result.get(android.hardware.camera2.CaptureResult.CONTROL_AWB_MODE)
                            val colorTransform = if (awbMode == android.hardware.camera2.CaptureResult.CONTROL_AWB_MODE_AUTO) {
                                result.get(android.hardware.camera2.CaptureResult.COLOR_CORRECTION_TRANSFORM)
                            } else {
                                null
                            }
                            mainExecutor.execute {
                                if (exposureNs > 0L || iso > 0) {
                                    onExposureTelemetry?.invoke(exposureNs, iso)
                                }
                                if (colorTransform != null) {
                                    onColorTransformTelemetry?.invoke(colorTransform)
                                }
                            }
                        }
                        val frameLowLight = aeState == android.hardware.camera2.CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED ||
                            (exposureNs >= 33_000_000L && iso >= 600) ||
                            exposureNs >= 55_000_000L

                        if (!hasReportedLowLight) {
                            hasReportedLowLight = true
                            lastLowLight = frameLowLight
                            pendingLowLightStreak = 0
                            mainExecutor.execute {
                                onLowLightChanged(frameLowLight)
                            }
                        } else if (frameLowLight != lastLowLight) {
                            pendingLowLightStreak++
                            if (pendingLowLightStreak >= 6) {
                                lastLowLight = frameLowLight
                                pendingLowLightStreak = 0
                                mainExecutor.execute {
                                    onLowLightChanged(frameLowLight)
                                }
                            }
                        } else {
                            pendingLowLightStreak = 0
                        }
                    }
                }
            }
        )
}

internal data class CameraXVideoProbeResult(
    val capabilitiesSource: Int,
    val isStabilizationSupported: Boolean,
    val supportedQualities: List<Quality>
)

internal object CameraXVideoCapabilitiesCache {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, CameraXVideoProbeResult>()

    fun get(cameraId: String): CameraXVideoProbeResult? = cache[cameraId]

    fun put(cameraId: String, result: CameraXVideoProbeResult) {
        if (result.supportedQualities.isNotEmpty()) {
            cache[cameraId] = result
        }
    }

    fun clearForTesting() {
        cache.clear()
    }
}

private const val HDR_FORMAT_NONE = 0

private val CAMERAX_SUPPORTED_VIDEO_MIMES = setOf(
    "video/avc",
    "video/hevc",
    "video/x-vnd.on2.vp8",
    "video/x-vnd.on2.vp9",
    "video/av01"
)

private val CAMERAX_SDR_QUALITY_TIERS = listOf(
    android.media.CamcorderProfile.QUALITY_2160P to Quality.UHD,
    android.media.CamcorderProfile.QUALITY_1080P to Quality.FHD,
    android.media.CamcorderProfile.QUALITY_720P to Quality.HD,
    android.media.CamcorderProfile.QUALITY_480P to Quality.SD
)

private fun getCameraVideoStreamSizes(context: Context, cameraIdStr: String): Set<android.util.Size> {
    return try {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? android.hardware.camera2.CameraManager
            ?: return emptySet()
        val chars = cameraManager.getCameraCharacteristics(cameraIdStr)
        val map = chars.get(android.hardware.camera2.CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: return emptySet()
        // CameraX CamcorderProfileResolutionQuirk checks ImageFormat.PRIVATE stream sizes strictly.
        val privateSizes = map.getOutputSizes(android.graphics.ImageFormat.PRIVATE)?.toSet() ?: emptySet()
        if (privateSizes.isNotEmpty()) {
            privateSizes
        } else {
            val surfaceSizes = map.getOutputSizes(android.graphics.SurfaceTexture::class.java)?.toSet() ?: emptySet()
            val recorderSizes = map.getOutputSizes(android.media.MediaRecorder::class.java)?.toSet() ?: emptySet()
            surfaceSizes + recorderSizes
        }
    } catch (_: Throwable) {
        emptySet()
    }
}

private fun getAllCameraVideoCandidateSizes(context: Context, cameraIdStr: String): Set<android.util.Size> {
    return try {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? android.hardware.camera2.CameraManager
            ?: return emptySet()
        val chars = cameraManager.getCameraCharacteristics(cameraIdStr)
        val map = chars.get(android.hardware.camera2.CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: return emptySet()
        val privateSizes = map.getOutputSizes(android.graphics.ImageFormat.PRIVATE)?.toSet() ?: emptySet()
        val surfaceSizes = map.getOutputSizes(android.graphics.SurfaceTexture::class.java)?.toSet() ?: emptySet()
        val recorderSizes = map.getOutputSizes(android.media.MediaRecorder::class.java)?.toSet() ?: emptySet()
        privateSizes + surfaceSizes + recorderSizes
    } catch (_: Throwable) {
        emptySet()
    }
}

@android.annotation.SuppressLint("RestrictedApi")
@androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
internal fun resolveValidatedSdrVideoQualities(
    context: Context,
    cameraInfo: androidx.camera.core.CameraInfo,
    cameraIdStr: String
): List<Quality> {
    val supportedCameraSizes = if (cameraIdStr.isNotEmpty()) {
        getCameraVideoStreamSizes(context, cameraIdStr)
    } else {
        emptySet()
    }

    // Prefer CameraX's own quirk-filtered EncoderProfilesProvider (includes InvalidVideoProfilesQuirk,
    // CamcorderProfileResolutionQuirk, ReportedVideoQualityNotSupportedQuirk, etc.) so we match
    // CapabilitiesByQuality 1:1 without ever constructing CapabilitiesByQuality on an empty provider
    // or probing unsupported HDR dynamic ranges.
    val internalProvider = (cameraInfo as? androidx.camera.core.impl.CameraInfoInternal)?.encoderProfilesProvider
    if (internalProvider != null) {
        return CAMERAX_SDR_QUALITY_TIERS.mapNotNull { (camcorderQuality, cameraXQuality) ->
            val hasProfile = try {
                internalProvider.hasProfile(camcorderQuality)
            } catch (_: Throwable) {
                false
            }
            if (!hasProfile) return@mapNotNull null

            val profiles = try {
                internalProvider.getAll(camcorderQuality)
            } catch (_: Throwable) {
                null
            } ?: return@mapNotNull null

            val hasValidSdrProfile = profiles.videoProfiles.any { vp ->
                val mime = vp.mediaType.lowercase(java.util.Locale.ROOT)
                // CameraX DynamicRangeMatchedEncoderProfilesProvider requires exact BIT_DEPTH_8 + HDR_NONE for SDR.
                val isSdrCompatible =
                    vp.bitDepth == androidx.camera.core.impl.EncoderProfilesProxy.VideoProfileProxy.BIT_DEPTH_8 &&
                        vp.hdrFormat == HDR_FORMAT_NONE
                vp.width > 0 && vp.height > 0 && vp.frameRate > 0 && vp.bitrate > 0 &&
                    mime in CAMERAX_SUPPORTED_VIDEO_MIMES &&
                    isSdrCompatible &&
                    (supportedCameraSizes.isEmpty() || supportedCameraSizes.contains(android.util.Size(vp.width, vp.height))) &&
                    com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(
                        width = vp.width,
                        height = vp.height,
                        fps = vp.frameRate,
                        preferredMime = mime,
                        targetBitrate = vp.bitrate
                    )
            }
            if (hasValidSdrProfile) cameraXQuality else null
        }
    }

    val camIdInt = cameraIdStr.toIntOrNull()
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (cameraIdStr.isEmpty()) return emptyList()
        CAMERAX_SDR_QUALITY_TIERS.mapNotNull { (camcorderQuality, cameraXQuality) ->
            if (camIdInt != null && !android.media.CamcorderProfile.hasProfile(camIdInt, camcorderQuality)) {
                return@mapNotNull null
            }
            val profiles = try {
                android.media.CamcorderProfile.getAll(cameraIdStr, camcorderQuality)
            } catch (_: Throwable) {
                null
            }
            val hasValidSdrProfile = profiles?.videoProfiles?.any { vp ->
                val mime = vp.mediaType.lowercase(java.util.Locale.ROOT)
                val isSdrCompatible = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    vp.bitDepth == 8 && vp.hdrFormat == HDR_FORMAT_NONE
                } else {
                    true
                }
                vp.width > 0 && vp.height > 0 && vp.frameRate > 0 && vp.bitrate > 0 &&
                    mime in CAMERAX_SUPPORTED_VIDEO_MIMES &&
                    isSdrCompatible &&
                    (supportedCameraSizes.isEmpty() || supportedCameraSizes.contains(android.util.Size(vp.width, vp.height))) &&
                    com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(
                        width = vp.width,
                        height = vp.height,
                        fps = vp.frameRate,
                        preferredMime = mime,
                        targetBitrate = vp.bitrate
                    )
            } == true
            if (hasValidSdrProfile) cameraXQuality else null
        }
    } else {
        val camId = camIdInt ?: return emptyList()
        CAMERAX_SDR_QUALITY_TIERS.mapNotNull { (camcorderQuality, cameraXQuality) ->
            if (!android.media.CamcorderProfile.hasProfile(camId, camcorderQuality)) return@mapNotNull null
            val profile = try {
                @Suppress("DEPRECATION")
                android.media.CamcorderProfile.get(camId, camcorderQuality)
            } catch (_: Throwable) {
                null
            }
            val mime = when (profile?.videoCodec) {
                android.media.MediaRecorder.VideoEncoder.H264 -> "video/avc"
                android.media.MediaRecorder.VideoEncoder.HEVC -> "video/hevc"
                android.media.MediaRecorder.VideoEncoder.VP8 -> "video/x-vnd.on2.vp8"
                else -> null
            }
            val isValid = profile != null && mime != null &&
                profile.videoFrameWidth > 0 && profile.videoFrameHeight > 0 &&
                (supportedCameraSizes.isEmpty() || supportedCameraSizes.contains(android.util.Size(profile.videoFrameWidth, profile.videoFrameHeight))) &&
                com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(
                    width = profile.videoFrameWidth,
                    height = profile.videoFrameHeight,
                    fps = profile.videoFrameRate.coerceAtLeast(1),
                    preferredMime = mime,
                    targetBitrate = profile.videoBitRate
                )
            if (isValid) cameraXQuality else null
        }
    }
}

@android.annotation.SuppressLint("RestrictedApi")
@androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
internal fun hasValidatedCamcorderEncoderProfiles(
    context: Context,
    cameraInfo: androidx.camera.core.CameraInfo,
    cameraIdStr: String
): Boolean = resolveValidatedSdrVideoQualities(context, cameraInfo, cameraIdStr).isNotEmpty()

@android.annotation.SuppressLint("RestrictedApi")
internal fun createSdrScopedCameraInfo(
    cameraInfo: androidx.camera.core.CameraInfo
): androidx.camera.core.impl.CameraInfoInternal? {
    val internal = cameraInfo as? androidx.camera.core.impl.CameraInfoInternal ?: return null
    val sdrSet = java.util.Collections.singleton(DynamicRange.SDR)
    val iface = androidx.camera.core.impl.CameraInfoInternal::class.java
    return java.lang.reflect.Proxy.newProxyInstance(
        iface.classLoader,
        arrayOf(iface)
    ) { proxy, method, args ->
        when (method.name) {
            "getImplementation" -> proxy
            "getSupportedDynamicRanges" -> sdrSet
            "querySupportedDynamicRanges" -> {
                val requested = args?.firstOrNull() as? Set<*>
                if (requested.isNullOrEmpty() || requested.contains(DynamicRange.SDR) || requested.contains(DynamicRange.UNSPECIFIED)) {
                    sdrSet
                } else {
                    emptySet<DynamicRange>()
                }
            }
            "equals" -> proxy === args?.firstOrNull() || internal == args?.firstOrNull()
            "hashCode" -> internal.hashCode()
            "toString" -> internal.toString()
            else -> try {
                if (args.isNullOrEmpty()) method.invoke(internal) else method.invoke(internal, *args)
            } catch (ite: java.lang.reflect.InvocationTargetException) {
                throw ite.targetException
            }
        }
    } as androidx.camera.core.impl.CameraInfoInternal
}

@android.annotation.SuppressLint("RestrictedApi")
internal class SdrScopedVideoOutput(
    val recorder: Recorder
) : androidx.camera.video.VideoOutput by recorder {
    override fun getMediaCapabilities(
        cameraInfo: androidx.camera.core.CameraInfo,
        sessionType: Int
    ): androidx.camera.video.VideoCapabilities {
        val scopedInfo = createSdrScopedCameraInfo(cameraInfo) ?: cameraInfo
        return recorder.getMediaCapabilities(scopedInfo, sessionType)
    }
}

@android.annotation.SuppressLint("RestrictedApi")
@androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
internal fun probeCameraXVideoCapabilities(
    context: Context,
    cameraInfo: androidx.camera.core.CameraInfo
): CameraXVideoProbeResult {
    val cameraIdStr = try {
        (cameraInfo as? androidx.camera.core.impl.CameraInfoInternal)?.cameraId
            ?: androidx.camera.camera2.interop.Camera2CameraInfo.from(cameraInfo).cameraId
    } catch (_: Throwable) {
        ""
    }
    if (cameraIdStr.isNotEmpty()) {
        CameraXVideoCapabilitiesCache.get(cameraIdStr)?.let { return it }
    }

    val supportsSdr = try {
        cameraInfo.querySupportedDynamicRanges(setOf(DynamicRange.SDR)).contains(DynamicRange.SDR)
    } catch (_: Throwable) {
        true
    }
    val preValidatedQualities = if (supportsSdr) {
        resolveValidatedSdrVideoQualities(context, cameraInfo, cameraIdStr)
    } else {
        emptyList()
    }

    val isStabilizationSupportedByHal = try {
        val c2Info = androidx.camera.camera2.interop.Camera2CameraInfo.from(cameraInfo)
        val modes = c2Info.getCameraCharacteristic(
            android.hardware.camera2.CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES
        )
        modes?.contains(android.hardware.camera2.CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true
    } catch (_: Throwable) {
        false
    }

    if (preValidatedQualities.isNotEmpty()) {
        val capSource = Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE
        // Query RecorderVideoCapabilities with SDR-scoped CameraInfo so CameraX resolves exact SDR
        // qualities & stabilization without invoking CapabilitiesByQuality on HDR dynamic ranges.
        val scopedInfo = createSdrScopedCameraInfo(cameraInfo)
        val caps = if (scopedInfo != null) {
            try {
                Recorder.getVideoCapabilities(scopedInfo, capSource)
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
        val recorderQualities = try {
            caps?.getSupportedQualities(DynamicRange.SDR)?.takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        } ?: preValidatedQualities

        val isStabilizationSupported = try {
            caps?.isStabilizationSupported ?: false
        } catch (_: Throwable) {
            false
        } || isStabilizationSupportedByHal

        return CameraXVideoProbeResult(
            capabilitiesSource = capSource,
            isStabilizationSupported = isStabilizationSupported,
            supportedQualities = recorderQualities
        ).also {
            if (cameraIdStr.isNotEmpty()) CameraXVideoCapabilitiesCache.put(cameraIdStr, it)
        }
    }

    // Fallback to CameraX VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES when Camcorder/EncoderProfiles
    // are absent or quirk-filtered (e.g. Android emulators or auxiliary sensors), provided the camera
    // genuinely advertises stream sizes and a verified MediaCodec video encoder is available.
    val streamSizesFromManager = if (cameraIdStr.isNotEmpty()) {
        getAllCameraVideoCandidateSizes(context, cameraIdStr)
    } else {
        emptySet()
    }
    val streamSizesFromCameraInfo = try {
        (cameraInfo as? androidx.camera.core.impl.CameraInfoInternal)
            ?.getSupportedResolutions(android.graphics.ImageFormat.PRIVATE)
            ?.toSet()
            ?: emptySet()
    } catch (_: Throwable) {
        emptySet()
    }
    val allStreamSizes = streamSizesFromManager + streamSizesFromCameraInfo
    val encoderSupport = com.example.util.VideoEncoderUtil.detectVideoEncoderSupport()

    if (supportsSdr && allStreamSizes.isNotEmpty() && encoderSupport.canEncodeVideo) {
        val codecCapSource = Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES
        val scopedInfo = createSdrScopedCameraInfo(cameraInfo)
        val codecCaps = if (scopedInfo != null) {
            try {
                Recorder.getVideoCapabilities(scopedInfo, codecCapSource)
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
        val codecQualities = try {
            codecCaps?.getSupportedQualities(DynamicRange.SDR)?.takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        } ?: CAMERAX_SDR_QUALITY_TIERS.mapNotNull { (camcorderQ, quality) ->
            val candidateSizes = when (camcorderQ) {
                android.media.CamcorderProfile.QUALITY_2160P -> listOf(3840 to 2160)
                android.media.CamcorderProfile.QUALITY_1080P -> listOf(1920 to 1080)
                android.media.CamcorderProfile.QUALITY_720P -> listOf(1280 to 720)
                else -> listOf(720 to 480, 640 to 480)
            }
            val matched = candidateSizes.any { (qw, qh) ->
                val hasCameraSize = allStreamSizes.any { it.width == qw && it.height == qh } ||
                    allStreamSizes.any { it.width >= qw && it.height >= qh }
                val hasEncoder = com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(qw, qh, 30) ||
                    com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(qw, qh, 24) ||
                    com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(qw, qh, 15) ||
                    com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(qw, qh, 0)
                hasCameraSize && hasEncoder
            }
            if (matched) quality else null
        }

        if (codecQualities.isNotEmpty()) {
            val isStabilizationSupported = try {
                codecCaps?.isStabilizationSupported ?: false
            } catch (_: Throwable) {
                false
            } || isStabilizationSupportedByHal

            return CameraXVideoProbeResult(
                capabilitiesSource = codecCapSource,
                isStabilizationSupported = isStabilizationSupported,
                supportedQualities = codecQualities
            ).also {
                if (cameraIdStr.isNotEmpty()) CameraXVideoCapabilitiesCache.put(cameraIdStr, it)
            }
        }
    }

    // Do not invoke Recorder.getVideoCapabilities when Camcorder/EncoderProfiles and stream sizes are absent:
    // CameraX 1.5.0 constructs CapabilitiesByQuality over the empty provider and emits
    // E/CapabilitiesByQuality: No supported EncoderProfiles.
    return CameraXVideoProbeResult(
        capabilitiesSource = Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
        isStabilizationSupported = false,
        supportedQualities = emptyList()
    )
}

private fun buildPortraitImageAnalysis(
    mainExecutor: java.util.concurrent.Executor,
    session: ViewfinderSessionHolder,
    aspectRatio: CaptureAspectRatio,
    portraitPipelineManager: PortraitPipelineManager,
    glViewProvider: () -> PortraitLiveBlurGLSurfaceView?,
    onHistogramData: (List<Float>) -> Unit,
    onHistogramSampled: (com.example.model.HistogramData) -> Unit,
    onBackdropBitmap: (Bitmap) -> Unit,
    onPortraitTelemetry: (Boolean, Int, PortraitDepthSource) -> Unit
): Pair<ImageAnalysis, ExecutorService> {
    val exec = Executors.newSingleThreadExecutor()
    val is16_9 = (aspectRatio == CaptureAspectRatio.RATIO_16_9 || aspectRatio == CaptureAspectRatio.RATIO_FULL)
    val analysisSize = if (is16_9) android.util.Size(854, 480) else android.util.Size(640, 480)
    val aspectStrategy = if (is16_9) {
        androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
    } else {
        androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
    }
    val analysisRes = androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
        .setAspectRatioStrategy(aspectStrategy)
        .setResolutionStrategy(
            androidx.camera.core.resolutionselector.ResolutionStrategy(
                analysisSize,
                androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
            )
        )
        .build()
    val analysis = ImageAnalysis.Builder()
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .setResolutionSelector(analysisRes)
        .build()
    var lastHistogramNs = 0L
    var lastBackdropNs = 0L
    val histogramScratch = com.example.util.HistogramSampler.ScratchBuffers()
    val backdropPixels = IntArray(36 * 48)

    analysis.setAnalyzer(exec) { imageProxy ->
        try {
            if (!session.isDisposed.get() && !session.isAnalysisPaused.get() && session.isPortraitActive.get()) {
                val nowNs = System.nanoTime()
                if (session.isHistogramActive.get() && (nowNs - lastHistogramNs >= 66_000_000L)) {
                    lastHistogramNs = nowNs
                    sampleHistogramBins(imageProxy, histogramScratch, mainExecutor, session, onHistogramData, onHistogramSampled)
                }
                if (session.isBackdropActive.get() && (nowNs - lastBackdropNs >= 260_000_000L)) {
                    lastBackdropNs = nowNs
                    extractLiveBackdrop(imageProxy, backdropPixels, mainExecutor, session, onBackdropBitmap)
                }
                // Always closes imageProxy inside processLivePreviewFrame()
                portraitPipelineManager.processLivePreviewFrame(
                    imageProxy = imageProxy,
                    isFrontCamera = session.isFrontCamera.get(),
                    glView = glViewProvider(),
                    onStatusTelemetry = { hasSubject, count, depthSource, _, _ ->
                        mainExecutor.execute {
                            if (!session.isDisposed.get() && session.isPortraitActive.get()) {
                                onPortraitTelemetry(hasSubject, count, depthSource)
                            }
                        }
                    }
                )
            } else {
                imageProxy.close()
            }
        } catch (_: Throwable) {
            try { imageProxy.close() } catch (_: Throwable) {}
        }
    }
    return analysis to exec
}

private fun buildCombinedImageAnalysis(
    mainExecutor: java.util.concurrent.Executor,
    session: ViewfinderSessionHolder,
    aspectRatio: CaptureAspectRatio,
    targetRotation: Int = Surface.ROTATION_0,
    preferHighResolution: Boolean = true,
    customResolutionSelector: androidx.camera.core.resolutionselector.ResolutionSelector? = null,
    sportsFrameRingBufferProvider: () -> com.example.mode.SportsFrameRingBuffer? = { null },
    onHistogramData: (List<Float>) -> Unit,
    onHistogramSampled: (com.example.model.HistogramData) -> Unit,
    onBackdropBitmap: (Bitmap) -> Unit,
    onProAssistFrame: (com.example.util.ProAssistOverlayFrame?) -> Unit = {}
): Pair<ImageAnalysis, java.util.concurrent.Executor> {
    val exec = Dispatchers.Default.asExecutor()
    val aspectStrategy = if (aspectRatio == CaptureAspectRatio.RATIO_16_9) {
        androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
    } else {
        androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
    }
    val analysisRes = customResolutionSelector ?: if (preferHighResolution) {
        androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
            .setAllowedResolutionMode(
                androidx.camera.core.resolutionselector.ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE
            )
            .setAspectRatioStrategy(aspectStrategy)
            .setResolutionStrategy(
                androidx.camera.core.resolutionselector.ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY
            )
            .build()
    } else {
        androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
            .setAspectRatioStrategy(aspectStrategy)
            .setResolutionStrategy(
                androidx.camera.core.resolutionselector.ResolutionStrategy(
                    android.util.Size(640, 480),
                    androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                )
            )
            .build()
    }
    val analysis = ImageAnalysis.Builder()
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
        .setTargetRotation(targetRotation)
        .setResolutionSelector(analysisRes)
        .build()
    var lastHistogramNs = 0L
    var lastBackdropNs = 0L
    var lastProAssistNs = 0L
    val histogramScratch = com.example.util.HistogramSampler.ScratchBuffers()
    val backdropPixels = IntArray(36 * 48)
    val proAssistAnalyzer = com.example.util.ProAssistAnalyzer()
    analysis.setAnalyzer(exec) { imageProxy ->
        try {
            if (!session.isDisposed.get() && !session.isAnalysisPaused.get()) {
                val nowNs = System.nanoTime()
                val isSportsActive = session.isSportsModeActive.get()
                val isPanoramaActive = session.isPanoramaCapturingActive.get()
                if (isSportsActive || isPanoramaActive) {
                    sportsFrameRingBufferProvider()?.offerImageProxy(
                        imageProxy = imageProxy,
                        isFrontCamera = session.isFrontCamera.get(),
                        skipRingHistory = !isSportsActive
                    )
                }

                val wantHistogram = session.isHistogramActive.get() && (nowNs - lastHistogramNs >= 66_000_000L)
                val wantBackdrop = session.isBackdropActive.get() && (nowNs - lastBackdropNs >= 260_000_000L)
                val wantPeaking = session.isProPeakingActive.get()
                val wantZebra = session.isProZebraActive.get()
                val wantProAssist = (wantPeaking || wantZebra) && (nowNs - lastProAssistNs >= 16_000_000L)

                if (wantHistogram) {
                    lastHistogramNs = nowNs
                    sampleHistogramBins(imageProxy, histogramScratch, mainExecutor, session, onHistogramData, onHistogramSampled)
                }

                if (wantBackdrop) {
                    lastBackdropNs = nowNs
                    extractLiveBackdrop(imageProxy, backdropPixels, mainExecutor, session, onBackdropBitmap)
                }

                if (wantProAssist) {
                    lastProAssistNs = nowNs
                    val previewAspect = try {
                        val info = session.boundPreview?.resolutionInfo
                        if (info != null) {
                            val crop = info.cropRect
                            val rw = crop.width().takeIf { it > 0 } ?: info.resolution.width
                            val rh = crop.height().takeIf { it > 0 } ?: info.resolution.height
                            val rot = ((info.rotationDegrees % 360) + 360) % 360
                            val uw = if (rot == 90 || rot == 270) rh else rw
                            val uh = if (rot == 90 || rot == 270) rw else rh
                            if (uw > 0 && uh > 0) uw.toFloat() / uh.toFloat() else 0f
                        } else {
                            0f
                        }
                    } catch (_: Throwable) {
                        0f
                    }
                    val adaptiveStep = maxOf(com.example.util.ProAssistAnalyzer.DEFAULT_SUBSAMPLE_STEP, imageProxy.width / 320)
                    val frame = proAssistAnalyzer.analyzeImageProxy(
                        imageProxy = imageProxy,
                        isFrontCamera = session.isFrontCamera.get(),
                        enablePeaking = wantPeaking,
                        peakingColorArgb = session.proPeakingColorArgb.get(),
                        peakingThreshold = session.proPeakingThreshold.get(),
                        enableZebra = wantZebra,
                        zebraLumaThreshold = session.proZebraLumaThreshold.get(),
                        previewAspectRatio = previewAspect,
                        subsampleStepOverride = adaptiveStep
                    )
                    mainExecutor.execute {
                        if (!session.isDisposed.get() &&
                            (session.isProPeakingActive.get() || session.isProZebraActive.get())
                        ) {
                            onProAssistFrame(frame)
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            imageProxy.close()
        }
    }
    return analysis to exec
}

private fun sampleHistogramBins(
    imageProxy: androidx.camera.core.ImageProxy,
    scratch: com.example.util.HistogramSampler.ScratchBuffers,
    mainExecutor: java.util.concurrent.Executor,
    session: ViewfinderSessionHolder,
    onHistogramData: (List<Float>) -> Unit,
    onHistogramSampled: (com.example.model.HistogramData) -> Unit
) {
    val adaptiveStep = maxOf(com.example.util.HistogramSampler.SUBSAMPLE_STEP, imageProxy.width / 160)
    val sampled = com.example.util.HistogramSampler.sampleImageProxy(imageProxy, scratch, step = adaptiveStep)
    if (!sampled.hasData) return
    mainExecutor.execute {
        if (!session.isDisposed.get() && session.isHistogramActive.get()) {
            onHistogramData(sampled.lumaBins)
            onHistogramSampled(sampled)
        }
    }
}

private fun extractLiveBackdrop(
    imageProxy: androidx.camera.core.ImageProxy,
    backdropPixels: IntArray,
    mainExecutor: java.util.concurrent.Executor,
    session: ViewfinderSessionHolder,
    onBackdropBitmap: (Bitmap) -> Unit
) {
    val planes = imageProxy.planes
    val w = imageProxy.width
    val h = imageProxy.height
    if (planes.isEmpty() || w <= 1 || h <= 1) return

    val dstW = 36
    val dstH = 48
    val yPlane = planes[0]
    val yBuf = yPlane.buffer
    val yRowStride = yPlane.rowStride
    val yPixelStride = yPlane.pixelStride
    val yLimit = yBuf.limit()

    val hasUv = planes.size >= 3
    val uPlane = if (hasUv) planes[1] else null
    val vPlane = if (hasUv) planes[2] else null
    val uBuf = uPlane?.buffer
    val vBuf = vPlane?.buffer
    val uRowStride = uPlane?.rowStride ?: 0
    val uPixelStride = uPlane?.pixelStride ?: 0
    val uLimit = uBuf?.limit() ?: 0
    val vRowStride = vPlane?.rowStride ?: 0
    val vPixelStride = vPlane?.pixelStride ?: 0
    val vLimit = vBuf?.limit() ?: 0

    val rotation = imageProxy.imageInfo.rotationDegrees
    val isFront = session.isFrontCamera.get()
    val wMax = w - 1
    val hMax = h - 1

    for (dy in 0 until dstH) {
        val ny = dy.toFloat() / (dstH - 1f)
        for (dx in 0 until dstW) {
            val nx = dx.toFloat() / (dstW - 1f)
            val mx = if (isFront) 1f - nx else nx
            val uNorm: Float
            val vNorm: Float
            when (rotation) {
                90 -> {
                    uNorm = ny
                    vNorm = 1f - mx
                }
                180 -> {
                    uNorm = 1f - mx
                    vNorm = 1f - ny
                }
                270 -> {
                    uNorm = 1f - ny
                    vNorm = mx
                }
                else -> {
                    uNorm = mx
                    vNorm = ny
                }
            }
            val sx = (uNorm * wMax).toInt().coerceIn(0, wMax)
            val sy = (vNorm * hMax).toInt().coerceIn(0, hMax)
            val yIdx = sy * yRowStride + sx * yPixelStride
            val yVal = if (yIdx in 0 until yLimit) (yBuf.get(yIdx).toInt() and 0xFF) else 0

            val r: Int
            val g: Int
            val b: Int
            if (hasUv && uBuf != null && vBuf != null) {
                val uvX = sx shr 1
                val uvY = sy shr 1
                val uIdx = uvY * uRowStride + uvX * uPixelStride
                val vIdx = uvY * vRowStride + uvX * vPixelStride
                val uVal = if (uIdx in 0 until uLimit) ((uBuf.get(uIdx).toInt() and 0xFF) - 128) else 0
                val vVal = if (vIdx in 0 until vLimit) ((vBuf.get(vIdx).toInt() and 0xFF) - 128) else 0
                r = (yVal + (1.370705f * vVal)).toInt().coerceIn(0, 255)
                g = (yVal - (0.337633f * uVal) - (0.698001f * vVal)).toInt().coerceIn(0, 255)
                b = (yVal + (1.732446f * uVal)).toInt().coerceIn(0, 255)
            } else {
                r = yVal
                g = yVal
                b = yVal
            }
            backdropPixels[dy * dstW + dx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
    val bmp = Bitmap.createBitmap(backdropPixels, dstW, dstH, Bitmap.Config.ARGB_8888)
    mainExecutor.execute {
        if (!session.isDisposed.get() && session.isBackdropActive.get()) {
            onBackdropBitmap(bmp)
        }
    }
}

@Composable
private fun FilterAtmosphereOverlay(filter: CameraFilter) {
    if (filter == CameraFilter.NATURAL) return
    val spec = filter.gradingSpec

    // Derive calibrated split-tone atmospheric gradient from the same gradingSpec used on export
    val highAlpha = (kotlin.math.max(
        kotlin.math.abs(spec.splitHighlightR),
        kotlin.math.max(kotlin.math.abs(spec.splitHighlightG), kotlin.math.abs(spec.splitHighlightB))
    ) * 0.45f).coerceIn(0f, 0.08f)
    val shadowAlpha = (kotlin.math.max(
        kotlin.math.abs(spec.splitShadowR),
        kotlin.math.max(kotlin.math.abs(spec.splitShadowG), kotlin.math.abs(spec.splitShadowB))
    ) * 0.45f).coerceIn(0f, 0.08f)

    if (highAlpha > 0.005f || shadowAlpha > 0.005f) {
        val highColor = Color(
            red = (0.5f + spec.splitHighlightR * 3.5f).coerceIn(0f, 1f),
            green = (0.5f + spec.splitHighlightG * 3.5f).coerceIn(0f, 1f),
            blue = (0.5f + spec.splitHighlightB * 3.5f).coerceIn(0f, 1f),
            alpha = highAlpha
        )
        val shadowColor = Color(
            red = (0.5f + spec.splitShadowR * 3.5f).coerceIn(0f, 1f),
            green = (0.5f + spec.splitShadowG * 3.5f).coerceIn(0f, 1f),
            blue = (0.5f + spec.splitShadowB * 3.5f).coerceIn(0f, 1f),
            alpha = shadowAlpha
        )
        val splitBrush = remember(filter) {
            Brush.verticalGradient(listOf(highColor, Color.Transparent, shadowColor))
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(splitBrush)
        )
    }

    if (spec.vignetteStrength > 0.01f) {
        val edgeAlpha = (spec.vignetteStrength * 0.85f).coerceIn(0f, 0.28f)
        val vignetteBrush = remember(filter) {
            Brush.radialGradient(
                listOf(
                    Color.Transparent,
                    Color.Black.copy(alpha = edgeAlpha)
                )
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(vignetteBrush)
        )
    }
}

