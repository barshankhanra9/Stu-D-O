package com.example.viewmodel

import android.net.Uri
import androidx.camera.core.Camera
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.MeteringPointFactory
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import android.media.MediaActionSound
import androidx.camera.video.VideoRecordEvent
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CameraSensorCapability
import com.example.data.MediaCaptureManager
import com.example.model.CameraFilter
import com.example.util.VideoThumbnailUtil
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.CaptureAspectRatio
import com.example.model.CapturePriority
import com.example.model.CaptureTimer
import com.example.model.FlashMode
import com.example.model.GridOption
import com.example.model.MediaItem
import com.example.model.PhotoDetails
import com.example.model.RawCaptureMode
import com.example.model.ScreenFlashMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import com.example.model.SettingsUiState
import com.example.model.WatermarkPreset
import com.example.model.toSettingsUiState
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import com.example.data.CameraPreferencesRepository
import com.example.model.PhotoResolution
import com.example.model.VideoCodecOption
import com.example.model.VideoFpsOption
import com.example.model.VideoQualityOption
import com.example.model.VolumeKeyAction
import com.example.model.WatermarkConfig
import com.example.model.WatermarkPosition
import com.example.model.WatermarkStyle

class CameraViewModel(
    application: Application,
    private val savedStateHandle: androidx.lifecycle.SavedStateHandle
) : AndroidViewModel(application) {

    constructor(application: Application) : this(application, androidx.lifecycle.SavedStateHandle())

    private val appContext = application.applicationContext
    private val preferencesRepo = CameraPreferencesRepository(appContext)
    private val capabilityDetector = com.example.data.CameraCapabilityDetector(appContext)
    val mediaCaptureManager = MediaCaptureManager(appContext)
    val privateOriginalStorage = com.example.data.PrivateOriginalStorageManager(appContext)
    val portraitSidecarStorage = com.example.portrait.PortraitSidecarStorage(appContext)
    val recycleBinManager = com.example.data.RecycleBinManager(appContext)
    private val ultraResCaptureManager = com.example.data.UltraResCaptureManager(appContext)
    private val oemRegistry = com.example.oem.OemAdapterRegistry()
    val portraitPipelineManager = com.example.portrait.PortraitPipelineManager(appContext)
    val nightPipelineManager = com.example.night.NightPipelineManager(appContext)
    @Volatile
    private var isOemBokehExtensionActive = false
    @Volatile
    private var isHdrHardwareExtensionActive = false
    @Volatile
    private var nightExtensionLatencyMs: Long? = null
    @Volatile
    private var lastExposureTimeNs: Long = 0L
    @Volatile
    private var lastIso: Int = 0
    @Volatile
    private var lastAutoIso: Int = 100
    @Volatile
    private var lastAutoExposureTimeNs: Long = 16_666_666L
    @Volatile
    private var lastAutoColorTransform: android.hardware.camera2.params.ColorSpaceTransform? = null
    private var lastBoundCameraIdForPro: String? = null
    private var lastProPreviewApplyNs: Long = 0L
    private var proPreviewThrottleJob: Job? = null

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private val _orientationState = MutableStateFlow(com.example.model.DeviceOrientationState())
    val orientationState: StateFlow<com.example.model.DeviceOrientationState> = _orientationState.asStateFlow()

    private val _histogramBins = MutableStateFlow<List<Float>>(emptyList())
    val histogramBins: StateFlow<List<Float>> = _histogramBins.asStateFlow()

    private val _histogramData = MutableStateFlow(com.example.model.HistogramData.Empty)
    val histogramData: StateFlow<com.example.model.HistogramData> = _histogramData.asStateFlow()

    private val _proAssistFrame = MutableStateFlow<com.example.util.ProAssistOverlayFrame?>(null)
    val proAssistFrame: StateFlow<com.example.util.ProAssistOverlayFrame?> = _proAssistFrame.asStateFlow()

    private val _instantThumbnailBitmap = MutableStateFlow<android.graphics.Bitmap?>(null)
    val instantThumbnailBitmap: StateFlow<android.graphics.Bitmap?> = _instantThumbnailBitmap.asStateFlow()

    private val _panoramaPreviewBitmap = MutableStateFlow<android.graphics.Bitmap?>(null)
    val panoramaPreviewBitmap: StateFlow<android.graphics.Bitmap?> = _panoramaPreviewBitmap.asStateFlow()

    private var activeCamera: Camera? = null
    private var activeCameraControl: CameraControl? = null
    private var activeCameraInfo: CameraInfo? = null
    private var activeCameraProvider: ProcessCameraProvider? = null
    private var activeImageCapture: ImageCapture? = null
    private var activeVideoCapture: VideoCapture<*>? = null
    private var activeRecording: Recording? = null
    @Volatile
    private var pendingVideoFinalizeToken: com.example.data.AppCaptureSaveCoordinator.SaveToken? = null
    private var isRecordingStarted: Boolean = false
    private var currentTargetRotation: Int = android.view.Surface.ROTATION_0
    @Volatile
    private var liveCaptureFocalLengthMm: Float? = null
    @Volatile
    private var boundCameraCharacteristicFocalLengthMm: Float? = null
    @Volatile
    private var pendingHardwareZoomRatio: Float? = null
    private var activeBoundHwMinZoom: Float = 1.0f
    private var activeBoundHwMaxZoom: Float = 8.0f
    private var primaryBackCameraId: String? = null
    private var cachedRearCameraDescriptors: List<com.example.data.RearCameraHardwareDescriptor> = emptyList()

    private var focusResetJob: Job? = null
    private var recordingTimerJob: Job? = null
    private var countdownJob: Job? = null
    private var galleryRefreshJob: Job? = null
    private var latestMediaRefreshJob: Job? = null
    private var mediaObserverJob: Job? = null
    private var externalIntentJob: Job? = null
    private var mediaStoreObserver: android.database.ContentObserver? = null
    private var screenFlashTimeoutJob: Job? = null
    private var nightCaptureJob: Job? = null
    private var diagnosticsProbeJob: Job? = null
    private val captureTokenCounter = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile
    private var lastConfirmedThumbUri: Uri? = null
    private val pendingScreenFlashListener = java.util.concurrent.atomic.AtomicReference<ImageCapture.ScreenFlashListener?>(null)
    private var mediaSound: MediaActionSound? = null
    private var developerTapCount = 0
    private var frameSnapshotProvider: (() -> android.graphics.Bitmap?)? = null
    private var quickThumbnailProvider: (() -> android.graphics.Bitmap?)? = null
    val sportsFrameRingBuffer = com.example.mode.SportsFrameRingBuffer()
    private val sportsBurstSessionsLock = Any()
    private val sportsBurstSessions = mutableMapOf<String, MutableList<kotlinx.coroutines.Deferred<Pair<Int, com.example.mode.SavedSportsFrame?>>>>()

    private val modeControllerHost = object : com.example.mode.ModeControllerHost {
        override val appContext: Context
            get() = this@CameraViewModel.appContext

        override val scope: kotlinx.coroutines.CoroutineScope
            get() = viewModelScope

        override val currentUiState: CameraUiState
            get() = _uiState.value

        override fun updateUiState(transform: (CameraUiState) -> CameraUiState) {
            _uiState.update(transform)
        }

        override fun getActiveCapability(): CameraSensorCapability? {
            val isFront = (_uiState.value.lensFacing == CameraSelector.LENS_FACING_FRONT)
            return getActiveLensCapability(isFront)
        }

        override fun getActiveCameraControl(): CameraControl? = activeCameraControl

        override fun getActiveCameraInfo(): CameraInfo? = activeCameraInfo

        override fun dispatchStandardPhotoCapture(mediaCaptureManager: MediaCaptureManager) {
            dispatchPhotoCapture(mediaCaptureManager)
        }

        override fun startVideoSessionRecording(
            mediaCaptureManager: MediaCaptureManager,
            filenamePrefix: String
        ) {
            startVideoRecording(mediaCaptureManager, filenamePrefix)
        }

        override fun stopVideoSessionRecording() {
            stopVideoRecording()
        }

        override fun applyProSettingsToCamera() {
            applyProSettingsToPreview(immediate = true)
        }

        override fun clearProSettingsFromCamera() {
            clearProSettingsFromPreview()
        }

        override fun applyVideoSettingsToCamera() {
            this@CameraViewModel.applyVideoSettingsToCamera()
        }

        override fun captureLatestFrameBitmap(): android.graphics.Bitmap? {
            return try {
                frameSnapshotProvider?.invoke()
            } catch (_: Throwable) {
                null
            }
        }

        override fun onExternalMediaSaved(
            uri: Uri,
            isVideo: Boolean,
            displayName: String,
            message: String
        ) {
            com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave("external_media_saved") {
                if (isVideo) {
                    try {
                        VideoThumbnailUtil.loadThumbnail(appContext, uri)
                    } catch (_: Throwable) {}
                }
                var allMedia = mediaCaptureManager.getAllMedia()
                val matchesUri = { item: MediaItem ->
                    item.uri == uri ||
                        (item.uri.lastPathSegment != null && item.uri.lastPathSegment == uri.lastPathSegment)
                }
                if (allMedia.none(matchesUri)) {
                    delay(150L)
                    allMedia = mediaCaptureManager.getAllMedia()
                }
                val finalMedia = if (allMedia.none(matchesUri) && uri != Uri.EMPTY) {
                    listOf(
                        MediaItem(
                            id = uri.lastPathSegment?.toLongOrNull() ?: System.currentTimeMillis(),
                            uri = uri,
                            isVideo = isVideo,
                            displayName = displayName,
                            dateAdded = System.currentTimeMillis() / 1000,
                            mimeType = if (isVideo) "video/mp4" else "image/jpeg",
                            sizeBytes = 0L,
                            width = 0,
                            height = 0,
                            durationMs = 0L
                        )
                    ) + allMedia
                } else {
                    allMedia
                }
                withContext(Dispatchers.Main) {
                    val newestItem = finalMedia.firstOrNull()
                    lastConfirmedThumbUri = uri
                    _instantThumbnailBitmap.value = null
                    _uiState.update {
                        it.copy(
                            lastCapturedUri = uri,
                            latestMediaItem = newestItem,
                            galleryItems = finalMedia,
                            galleryMediaRevision = it.galleryMediaRevision + 1L,
                            thumbnailSaveConfirmTrigger = System.currentTimeMillis(),
                            userMessage = message
                        )
                    }
                }
            }
        }

        override fun triggerHaptic() {
            triggerHapticFeedback()
        }

        override fun triggerClockTickHaptic() {
            this@CameraViewModel.triggerClockTickHaptic()
        }

        override fun triggerHeavyClickHaptic() {
            this@CameraViewModel.triggerHeavyClickHaptic()
        }

        override fun playShutterSound() {
            if (_uiState.value.isShutterSoundEnabled) {
                try {
                    if (mediaSound == null) mediaSound = MediaActionSound()
                    mediaSound?.play(MediaActionSound.SHUTTER_CLICK)
                } catch (_: Exception) {}
            }
        }

        override fun showUserMessage(message: String) {
            _uiState.update { it.copy(userMessage = message) }
        }

        override fun onInstantThumbnailPreview(bitmap: android.graphics.Bitmap) {
            // Decoupled from shutter press: thumbnail updates strictly after MediaStore commit
        }

        override fun triggerSportsShutterFeedback() {
            _uiState.update { it.copy(shutterFlashTrigger = System.currentTimeMillis()) }
        }

        override fun grabLatestSportsFrame(): com.example.mode.YuvFrameSnapshot? {
            return sportsFrameRingBuffer.grabLatestFrame()
        }

        override fun drainSportsPreCaptureFrames(excludeAtOrAfterTimestampNs: Long): List<com.example.mode.YuvFrameSnapshot> {
            return sportsFrameRingBuffer.drainPreCaptureFrames(excludeAtOrAfterTimestampNs)
        }

        override fun releaseSportsFrame(snapshot: com.example.mode.YuvFrameSnapshot) {
            sportsFrameRingBuffer.release(snapshot)
        }

        override fun dispatchSportsSingleYuvCapture(
            mediaCaptureManager: MediaCaptureManager,
            snapshot: com.example.mode.YuvFrameSnapshot
        ) {
            saveSportsSingleYuvFrame(mediaCaptureManager, snapshot)
        }

        override fun startSportsBurstSession(
            mediaCaptureManager: MediaCaptureManager,
            burstGroupId: String,
            initialFrames: List<com.example.mode.YuvFrameSnapshot>
        ) {
            this@CameraViewModel.startSportsBurstSession(mediaCaptureManager, burstGroupId, initialFrames)
        }

        override fun appendSportsBurstFrame(
            mediaCaptureManager: MediaCaptureManager,
            burstGroupId: String,
            frameIndex: Int,
            snapshot: com.example.mode.YuvFrameSnapshot
        ) {
            this@CameraViewModel.appendSportsBurstFrame(mediaCaptureManager, burstGroupId, frameIndex, snapshot)
        }

        override fun finalizeSportsBurstSession(
            mediaCaptureManager: MediaCaptureManager,
            burstGroupId: String
        ) {
            this@CameraViewModel.finalizeSportsBurstSession(mediaCaptureManager, burstGroupId)
        }

        override fun dispatchSportsShot(
            mediaCaptureManager: MediaCaptureManager,
            isBurstFrame: Boolean,
            onCaptureStarted: () -> Unit,
            onCaptureFinished: (isSuccess: Boolean) -> Unit
        ) {
            captureSportsShot(
                mediaCaptureManager = mediaCaptureManager,
                isBurstFrame = isBurstFrame,
                onStartedCallback = onCaptureStarted,
                onFinishedCallback = onCaptureFinished
            )
        }

        override fun getLastAutoExposureTimeNs(): Long = lastAutoExposureTimeNs

        override fun getLastAutoIso(): Int = lastAutoIso

        override fun grabLatestPanoramaFrame(): com.example.mode.YuvFrameSnapshot? {
            return sportsFrameRingBuffer.grabLatestFrame()
        }

        override fun releasePanoramaFrame(snapshot: com.example.mode.YuvFrameSnapshot) {
            sportsFrameRingBuffer.release(snapshot)
        }

        override fun onPanoramaPreviewUpdated(bitmap: android.graphics.Bitmap?) {
            _panoramaPreviewBitmap.value = bitmap
        }

        override fun getTargetRotation(): Int = currentTargetRotation
    }

    private val modeRegistry = com.example.mode.CameraModeRegistry(modeControllerHost)

    fun setFrameSnapshotProvider(provider: (() -> android.graphics.Bitmap?)?) {
        frameSnapshotProvider = provider
    }

    fun setQuickThumbnailProvider(provider: (() -> android.graphics.Bitmap?)?) {
        quickThumbnailProvider = provider
    }

    init {
        com.example.data.AppCaptureSaveCoordinator.init(appContext)
        val savedOemMode = preferencesRepo.getOemEnhancementMode()
        val activeOemAdapter = oemRegistry.resolveActiveAdapter(appContext, savedOemMode)
        val savedCacheLimit = preferencesRepo.getWatermarkCacheLimit()
        val initialPrivateStats = com.example.model.PrivateOriginalStorageStats(
            maxBytes = savedCacheLimit.limitBytes,
            usedBytes = privateOriginalStorage.getUsedStorageBytes(),
            originalCount = privateOriginalStorage.getRetainedOriginalsCount()
        )

        val dm = appContext.resources.displayMetrics
        val initialFullAspect = if (dm.widthPixels > 0 && dm.heightPixels > 0) {
            dm.widthPixels.toFloat() / dm.heightPixels.toFloat()
        } else {
            9f / 20f
        }

        val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        val isLowRam = try { activityManager?.isLowRamDevice == true } catch (_: Throwable) { false }
        val initialPortraitTier = if (isLowRam) {
            com.example.model.PortraitQualityTier.EFFICIENT
        } else {
            com.example.model.PortraitQualityTier.BALANCED
        }

        val savedNightMode = preferencesRepo.getNightExposureMode()
        val initialNightDuration = nightPipelineManager.estimateCaptureDurationSeconds(
            exposureMode = savedNightMode,
            isExtensionSupported = false,
            extensionLatencyMs = null,
            isLowLightDetected = false,
            lastExposureNs = 0L,
            lastIso = 0
        )

        // Restore all persistent user settings from disk
        _uiState.update { current ->
            current.copy(
                aspectRatio = preferencesRepo.getAspectRatio(),
                videoAspectRatio = preferencesRepo.getVideoAspectRatio(),
                fullScreenAspectRatio = initialFullAspect,
                selectedTimer = preferencesRepo.getTimer(),
                customTimerSeconds = preferencesRepo.getCustomTimerSeconds(),
                selectedGrid = preferencesRepo.getGrid(),
                selectedFilter = preferencesRepo.getFilter(),
                screenFlashMode = preferencesRepo.getScreenFlashMode(),
                isLevelIndicatorEnabled = preferencesRepo.isLevelEnabled(),
                isHistogramEnabled = preferencesRepo.isHistogramEnabled(),
                histogramMode = preferencesRepo.getHistogramMode(),
                isShutterSoundEnabled = preferencesRepo.isShutterSoundEnabled(),
                isHapticFeedbackEnabled = preferencesRepo.isHapticFeedbackEnabled(),
                isKeepScreenAwakeEnabled = preferencesRepo.isKeepScreenAwakeEnabled(),
                volumeKeyAction = preferencesRepo.getVolumeKeyAction(),
                photoResolution = preferencesRepo.getPhotoResolution(),
                capturePriority = preferencesRepo.getCapturePriority(),
                rawCaptureMode = preferencesRepo.getRawCaptureMode(),
                isHdrEnabled = preferencesRepo.isHdrEnabled(),
                watermarkConfig = preferencesRepo.getWatermarkConfig(),
                isPostCaptureWatermarkEditingEnabled = preferencesRepo.isPostCaptureWatermarkEditingEnabled(),
                isWatermarkCacheLimitConfigured = preferencesRepo.isWatermarkCacheLimitConfigured(),
                watermarkCacheLimit = savedCacheLimit,
                privateOriginalStorageStats = initialPrivateStats,
                watermarkPresets = preferencesRepo.getWatermarkPresets(),
                videoQuality = preferencesRepo.getVideoQuality(),
                videoFps = preferencesRepo.getVideoFps(),
                isAudioEnabled = preferencesRepo.isVideoAudioEnabled(),
                isVideoStabilizationEnabled = preferencesRepo.isVideoStabilizationEnabled(),
                videoCodec = preferencesRepo.getVideoCodec(),
                isSelfieMirrorEnabled = preferencesRepo.isSelfieMirrorEnabled(),
                isSaveLocationEnabled = preferencesRepo.isSaveLocationEnabled(),
                oemEnhancementMode = savedOemMode,
                activeOemAdapterName = activeOemAdapter.adapterName,
                oemEnhancementSummary = "${activeOemAdapter.adapterName} (${if (savedOemMode == com.example.model.OemEnhancementMode.AUTOMATIC) "Auto" else "Universal"})",
                portraitBlurIntensity = preferencesRepo.getPortraitBlurIntensity(),
                portraitQualityTier = initialPortraitTier,
                nightExposureMode = savedNightMode,
                nightEstimatedDurationSeconds = initialNightDuration,
                focusPeakingColor = preferencesRepo.getFocusPeakingColor(),
                focusPeakingSensitivity = preferencesRepo.getFocusPeakingSensitivity(),
                zebraThreshold = preferencesRepo.getZebraThreshold(),
                isStuDOBinEnabled = preferencesRepo.isStuDOBinEnabled()
            )
        }
        refreshLensCapabilities()
        viewModelScope.launch(Dispatchers.IO) {
            recycleBinManager.purgeExpiredItems()
            val binList = recycleBinManager.getBinItems()
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(binItems = binList, binCount = binList.size)
                }
            }
        }
        val restoredDraft = if (savedStateHandle.contains(com.example.editor.EditorDraftManager.SAVED_STATE_DRAFT_KEY)) {
            com.example.editor.EditorDraftManager.loadDraft(appContext, savedStateHandle)
        } else {
            null
        }
        if (restoredDraft != null) {
            _uiState.update { it.copy(activeEditorDraft = restoredDraft) }
            ensureDraftCleanupServiceStarted()
        }
        registerMediaStoreObserver()
        viewModelScope.launch(Dispatchers.IO) {
            cleanupOrphanedExportTempFiles()
        }
        viewModelScope.launch {
            portraitPipelineManager.status.collect { pStatus ->
                _uiState.update { cur ->
                    val inPortrait = cur.cameraMode == CameraMode.PORTRAIT
                    cur.copy(
                        portraitPreviewStrategy = pStatus.previewStrategy,
                        portraitCaptureTier = pStatus.activeCaptureTier,
                        portraitSubjectModelStatus = pStatus.subjectModelStatus,
                        portraitSubjectModelProgress = pStatus.subjectModelProgress,
                        isPortraitLiveBlurPausedByWatchdog = if (inPortrait) pStatus.isLiveBlurPausedByWatchdog else false,
                        portraitLiveFps = if (inPortrait) pStatus.livePreviewFps else 0f,
                        isPortraitSubjectDetected = if (inPortrait) (pStatus.isSubjectDetected || cur.isPortraitSubjectDetected) else false,
                        portraitSubjectCount = if (inPortrait) maxOf(pStatus.subjectCount, cur.portraitSubjectCount) else 0
                    )
                }
            }
        }
        viewModelScope.launch {
            com.example.data.AppCaptureSaveCoordinator.inFlightSaveCount.collect { count ->
                _uiState.update { cur ->
                    cur.copy(
                        inFlightCapturesCount = count,
                        isSavingMedia = count > 0
                    )
                }
            }
        }
        viewModelScope.launch {
            com.example.data.AppCaptureSaveCoordinator.committedMediaEvents.collect { committed ->
                if (committed.uri != Uri.EMPTY && committed.uri != lastConfirmedThumbUri) {
                    lastConfirmedThumbUri = committed.uri
                    val quickItem = MediaItem(
                        id = committed.uri.lastPathSegment?.toLongOrNull() ?: System.currentTimeMillis(),
                        uri = committed.uri,
                        isVideo = committed.isVideo,
                        displayName = committed.displayName,
                        dateAdded = committed.timestampMs / 1000L,
                        mimeType = if (committed.isVideo) "video/mp4" else "image/jpeg",
                        sizeBytes = committed.sizeBytes,
                        width = committed.width,
                        height = committed.height,
                        durationMs = 0L
                    )
                    _instantThumbnailBitmap.value = null
                    _uiState.update { cur ->
                        val updatedGallery = if (cur.galleryItems.any { it.uri == committed.uri }) {
                            cur.galleryItems
                        } else {
                            listOf(quickItem) + cur.galleryItems
                        }
                        cur.copy(
                            lastCapturedUri = committed.uri,
                            latestMediaItem = quickItem,
                            galleryItems = updatedGallery,
                            galleryMediaRevision = cur.galleryMediaRevision + 1L,
                            thumbnailSaveConfirmTrigger = System.currentTimeMillis()
                        )
                    }
                    scheduleGalleryRefresh(
                        mediaCaptureManager = mediaCaptureManager,
                        actualSize = android.util.Size(committed.width, committed.height),
                        actualMp = (committed.width.toDouble() * committed.height.toDouble()) / 1_000_000.0,
                        rawUri = committed.rawUri
                    )
                }
            }
        }
    }

    private fun registerMediaStoreObserver() {
        if (mediaStoreObserver != null) return
        val observer = object : android.database.ContentObserver(
            android.os.Handler(android.os.Looper.getMainLooper())
        ) {
            override fun onChange(selfChange: Boolean) {
                super.onChange(selfChange)
                scheduleObserverMediaRefresh()
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                super.onChange(selfChange, uri)
                scheduleObserverMediaRefresh()
            }
        }
        mediaStoreObserver = observer
        try {
            appContext.contentResolver.registerContentObserver(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            appContext.contentResolver.registerContentObserver(
                android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
        } catch (_: Throwable) {}
    }

    private fun scheduleObserverMediaRefresh() {
        mediaObserverJob?.cancel()
        mediaObserverJob = viewModelScope.launch {
            delay(180L)
            refreshLatestMedia(mediaCaptureManager)
        }
    }

    // Isolated UI state flows prevent high-frequency viewfinder/sensor updates from recomposing overlays
    val isSettingsOpenState: StateFlow<Boolean> = _uiState
        .map { it.isSettingsOpen }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, _uiState.value.isSettingsOpen)

    val settingsUiState: StateFlow<SettingsUiState> = _uiState
        .map { it.toSettingsUiState() }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, _uiState.value.toSettingsUiState())

    val isWatermarkStudioOpenState: StateFlow<Boolean> = _uiState
        .map { it.isWatermarkStudioOpen }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, _uiState.value.isWatermarkStudioOpen)

    val watermarkStudioConfigState: StateFlow<WatermarkConfig> = _uiState
        .map { it.watermarkConfig }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, _uiState.value.watermarkConfig)

    val watermarkStudioPresetsState: StateFlow<List<WatermarkPreset>> = _uiState
        .map { it.watermarkPresets }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, _uiState.value.watermarkPresets)

    val activeFocalLengthTextState: StateFlow<String?> = _uiState
        .map { it.activeFocalLengthText }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, _uiState.value.activeFocalLengthText)

    val postCaptureWatermarkTargetState: StateFlow<com.example.model.PostCaptureWatermarkTarget?> = _uiState
        .map { it.postCaptureWatermarkTarget }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, _uiState.value.postCaptureWatermarkTarget)

    val editorWatermarkTargetState: StateFlow<com.example.model.EditorWatermarkTarget?> = _uiState
        .map { it.editorWatermarkTarget }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, _uiState.value.editorWatermarkTarget)

    val isPostCaptureSavingState: StateFlow<Boolean> = _uiState
        .map { it.isPostCaptureSaving }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, _uiState.value.isPostCaptureSaving)

    fun onPermissionResult(isGranted: Boolean, permanentlyDenied: Boolean = false) {
        _uiState.update {
            it.copy(
                hasPermission = isGranted,
                permissionPermanentlyDenied = permanentlyDenied
            )
        }
    }

    fun onCameraBound(
        camera: Camera,
        cameraProvider: ProcessCameraProvider,
        imageCapture: ImageCapture?,
        videoCapture: VideoCapture<*>?
    ) {
        activeCamera = camera
        activeCameraControl = camera.cameraControl
        activeCameraInfo = camera.cameraInfo
        activeCameraProvider = cameraProvider
        activeImageCapture = imageCapture
        activeVideoCapture = videoCapture

        val hasFront = cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
        val hasBack = cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
        val hasFlash = camera.cameraInfo.hasFlashUnit()

        val zoomState = camera.cameraInfo.zoomState.value
        val hwMinZoom = (zoomState?.minZoomRatio ?: 1.0f).takeIf { it.isFinite() && it > 0f } ?: 1.0f
        val hwMaxZoom = (zoomState?.maxZoomRatio ?: 8.0f).takeIf { it.isFinite() && it >= hwMinZoom } ?: hwMinZoom
        val hwCurrentZoom = (zoomState?.zoomRatio ?: 1.0f).takeIf { it.isFinite() } ?: 1.0f
        activeBoundHwMinZoom = hwMinZoom
        activeBoundHwMaxZoom = hwMaxZoom

        // Exposure compensation state
        val expState = camera.cameraInfo.exposureState
        val isExpSupported = expState.isExposureCompensationSupported
        val expRange = expState.exposureCompensationRange
        val expStep = expState.exposureCompensationStep.toFloat()
        val currentExpIndex = expState.exposureCompensationIndex

        val boundCameraId = extractCameraId(camera.cameraInfo)
        if (boundCameraId != lastBoundCameraIdForPro) {
            lastBoundCameraIdForPro = boundCameraId
            lastAutoColorTransform = null
        }
        boundCameraCharacteristicFocalLengthMm = extractCharacteristicFocalLengthMm(camera.cameraInfo)
        val isFront = (_uiState.value.lensFacing == CameraSelector.LENS_FACING_FRONT)

        var resolvedRearLenses = _uiState.value.availableRearLenses
        var resolvedActiveRearCameraId = _uiState.value.activeRearCameraId
        var resolvedActiveLensId = _uiState.value.activeLensId
        var resolvedActiveLensType = _uiState.value.activeLensType
        var resolvedMinDisplayZoom = hwMinZoom
        var resolvedMaxDisplayZoom = hwMaxZoom
        var resolvedDisplayZoom = hwCurrentZoom

        if (!isFront) {
            if (primaryBackCameraId == null && _uiState.value.activeRearCameraId == null && boundCameraId != null) {
                primaryBackCameraId = boundCameraId
            }
            val camManager = appContext.getSystemService(Context.CAMERA_SERVICE) as? android.hardware.camera2.CameraManager
            val inspected = com.example.data.MultiCameraLensManager.inspectRearCameras(
                cameraProvider = cameraProvider,
                primaryBackCameraInfo = if (boundCameraId == primaryBackCameraId) camera.cameraInfo else null,
                cameraManager = camManager
            )
            if (inspected.isNotEmpty()) {
                cachedRearCameraDescriptors = inspected
            }
            val discovery = com.example.data.MultiCameraLensManager.discoverRearLenses(
                descriptors = cachedRearCameraDescriptors,
                primaryCameraId = primaryBackCameraId ?: boundCameraId
            )
            resolvedRearLenses = discovery.lenses

            val matchedLens = resolvedRearLenses.firstOrNull {
                it.id == _uiState.value.activeLensId && (boundCameraId == null || it.cameraId == boundCameraId)
            } ?: resolvedRearLenses.firstOrNull {
                boundCameraId != null && it.cameraId == boundCameraId && it.lensType == com.example.model.HardwareLensType.MAIN
            } ?: resolvedRearLenses.firstOrNull {
                boundCameraId != null && it.cameraId == boundCameraId
            } ?: resolvedRearLenses.firstOrNull {
                it.lensType == com.example.model.HardwareLensType.MAIN
            } ?: resolvedRearLenses.firstOrNull()

            resolvedActiveRearCameraId = boundCameraId ?: matchedLens?.cameraId
            resolvedActiveLensId = matchedLens?.id
            resolvedActiveLensType = matchedLens?.lensType ?: com.example.model.HardwareLensType.MAIN

            val pendingHw = pendingHardwareZoomRatio
            pendingHardwareZoomRatio = null
            val effectiveHwZoom = if (pendingHw != null) {
                val targetHw = pendingHw.coerceIn(hwMinZoom, hwMaxZoom)
                try {
                    camera.cameraControl.setZoomRatio(targetHw)
                } catch (_: Throwable) {}
                targetHw
            } else {
                hwCurrentZoom
            }

            if (matchedLens != null) {
                resolvedDisplayZoom = matchedLens.toDisplayZoom(effectiveHwZoom)
                if (matchedLens.lensType == com.example.model.HardwareLensType.MACRO) {
                    resolvedMinDisplayZoom = matchedLens.minDisplayZoom
                    resolvedMaxDisplayZoom = matchedLens.maxDisplayZoom
                } else {
                    resolvedMinDisplayZoom = discovery.overallMinZoom
                    resolvedMaxDisplayZoom = discovery.overallMaxZoom
                }
            }
        } else {
            pendingHardwareZoomRatio = null
        }

        val updatedState = _uiState.updateAndGet {
            it.copy(
                isCameraReady = true,
                hasFrontCamera = hasFront,
                hasBackCamera = hasBack,
                minZoomRatio = resolvedMinDisplayZoom,
                maxZoomRatio = resolvedMaxDisplayZoom,
                zoomRatio = resolvedDisplayZoom.coerceIn(resolvedMinDisplayZoom, resolvedMaxDisplayZoom),
                availableRearLenses = resolvedRearLenses,
                activeRearCameraId = resolvedActiveRearCameraId,
                activeLensId = resolvedActiveLensId,
                activeLensType = resolvedActiveLensType,
                isExposureSupported = isExpSupported,
                minExposureIndex = expRange.lower,
                maxExposureIndex = expRange.upper,
                exposureStep = expStep,
                exposureIndex = currentExpIndex,
                isVideoRecordingSupported = if (_uiState.value.isVideoSessionMode) {
                    (videoCapture != null)
                } else {
                    it.isVideoRecordingSupported
                }
            )
        }
        applyBoundFlashCapabilities(
            isFrontLens = (updatedState.lensFacing == CameraSelector.LENS_FACING_FRONT),
            hasHardwareFlash = hasFlash,
            imageCapture = imageCapture
        )
        refreshLensCapabilities()
        val boundCapability = getActiveLensCapability(updatedState.lensFacing == CameraSelector.LENS_FACING_FRONT)
        val bindContext = com.example.mode.CameraBindContext(
            camera = camera,
            cameraProvider = cameraProvider,
            cameraControl = camera.cameraControl,
            cameraInfo = camera.cameraInfo,
            imageCapture = imageCapture,
            videoCapture = videoCapture,
            uiState = _uiState.value,
            activeCapability = boundCapability
        )
        modeRegistry.getController(_uiState.value.cameraMode).bindUseCases(bindContext)
    }

    internal fun applyBoundFlashCapabilities(
        isFrontLens: Boolean,
        hasHardwareFlash: Boolean,
        imageCapture: ImageCapture? = activeImageCapture
    ) {
        val screenFlashAvailable = isFrontLens && !hasHardwareFlash
        if (!screenFlashAvailable) {
            dismissScreenFlash()
        }
        val updatedState = _uiState.updateAndGet {
            it.copy(
                isFlashAvailable = hasHardwareFlash,
                isScreenFlashAvailable = screenFlashAvailable,
                isTorchActive = if (hasHardwareFlash) it.isTorchActive else false
            )
        }
        // Apply current effective flash mode (hardware flash or Screen Flash) to imageCapture
        syncImageCaptureFlashMode(imageCapture, updatedState)
    }

    @androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
    private fun extractCameraId(cameraInfo: CameraInfo): String? {
        return try {
            androidx.camera.camera2.interop.Camera2CameraInfo.from(cameraInfo).cameraId
        } catch (_: Throwable) {
            null
        }
    }

    @androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
    private fun extractCharacteristicFocalLengthMm(cameraInfo: CameraInfo): Float? {
        return try {
            val c2Info = androidx.camera.camera2.interop.Camera2CameraInfo.from(cameraInfo)
            c2Info.getCameraCharacteristic(
                android.hardware.camera2.CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS
            )?.firstOrNull { it.isFinite() && it > 0f }
        } catch (_: Throwable) {
            null
        }
    }

    private fun getActiveLensCapability(
        isFront: Boolean = (_uiState.value.lensFacing == CameraSelector.LENS_FACING_FRONT)
    ): CameraSensorCapability? {
        return capabilityDetector.getCapabilityForLens(
            isFrontCamera = isFront,
            selectedBackCameraId = if (isFront) null else _uiState.value.activeRearCameraId
        )
    }

    private fun refreshProCapabilitiesFromActiveCamera(
        fallbackCap: CameraSensorCapability?
    ): com.example.model.ProCameraCapabilities {
        val camInfo = activeCameraInfo
        return if (camInfo != null) {
            capabilityDetector.detectProCapabilitiesFromCameraInfo(camInfo, fallbackCap)
        } else {
            fallbackCap?.proCapabilities ?: _uiState.value.proCapabilities
        }
    }

    fun refreshLensCapabilities() {
        try {
            val isFront = (_uiState.value.lensFacing == CameraSelector.LENS_FACING_FRONT)
            val cap = getActiveLensCapability(isFront)
            if (cap != null) {
                val options = cap.getDynamicResolutionOptions()
                val currentPref = _uiState.value.photoResolution
                val activeOpt = options.firstOrNull { it.resolution == currentPref } ?: options.firstOrNull()
                val currentAspect = _uiState.value.aspectRatio
                val currentFullAspect = _uiState.value.fullScreenAspectRatio
                val plan = cap.resolveCaptureResolution(
                    resolutionTier = currentPref,
                    aspectRatio = currentAspect,
                    fullScreenAspectRatio = currentFullAspect
                )
                val genuineMax = cap.highestGenuineJpegSize.takeIf { it.width > 0 && it.height > 0 }
                val targetSize = plan.bindSize.takeIf { it.width > 0 && it.height > 0 }
                    ?: activeOpt?.size ?: genuineMax ?: cap.recommendedUhrSize ?: cap.standardJpegSizes.firstOrNull()
                val standardResText = if (genuineMax != null) {
                    "${genuineMax.width} × ${genuineMax.height} (${String.format(java.util.Locale.US, "%.1f", cap.maxGenuineJpegMegapixels)} MP)"
                } else ""

                // Fall back RAW capture to OFF if switching to a lens (e.g. front) that doesn't support RAW
                val currentRawMode = _uiState.value.rawCaptureMode
                val effectiveRawMode = if (!cap.isRawSupported && currentRawMode != RawCaptureMode.OFF) {
                    RawCaptureMode.OFF
                } else {
                    currentRawMode
                }

                val currentQuality = _uiState.value.videoQuality
                val effectiveQuality = if (cap.supportedVideoQualities.contains(currentQuality)) currentQuality else (cap.supportedVideoQualities.firstOrNull() ?: VideoQualityOption.QUALITY_1080P)

                val validFps = cap.getSupportedFpsForQuality(effectiveQuality)
                val currentFps = _uiState.value.videoFps
                val effectiveFps = if (validFps.contains(currentFps)) currentFps else (validFps.firstOrNull() ?: VideoFpsOption.FPS_AUTO)
                val supportedCodecs = cap.supportedVideoCodecs.ifEmpty {
                    com.example.util.VideoEncoderUtil.getSupportedVideoCodecs().ifEmpty { listOf(VideoCodecOption.H264) }
                }
                val currentCodec = _uiState.value.videoCodec
                val effectiveCodec = if (supportedCodecs.contains(currentCodec)) currentCodec else supportedCodecs.first()
                if (effectiveCodec != currentCodec) {
                    preferencesRepo.saveVideoCodec(effectiveCodec)
                }
                val supportedVideoRatios = cap.supportedVideoAspectRatios.ifEmpty {
                    listOf(CaptureAspectRatio.RATIO_16_9)
                }
                val currentVideoRatio = _uiState.value.videoAspectRatio
                val effectiveVideoRatio = if (supportedVideoRatios.contains(currentVideoRatio)) {
                    currentVideoRatio
                } else {
                    supportedVideoRatios.first()
                }
                val effectiveFocalMm = resolveEffectiveFocalLengthMm(cap.primaryFocalLengthMm)
                val effectiveFocalText = com.example.util.CameraMetadataUtil.formatFocalLengthMm(effectiveFocalMm)

                val isVideoActiveWithCapture = _uiState.value.isVideoSessionMode &&
                    activeCamera != null &&
                    activeVideoCapture != null
                val isVideoBoundWithoutCapture = _uiState.value.isVideoSessionMode &&
                    activeCamera != null &&
                    activeVideoCapture == null

                val effectiveSupportedQualities = if (cap.supportedVideoQualities.isNotEmpty()) {
                    cap.supportedVideoQualities
                } else if (isVideoActiveWithCapture) {
                    listOf(VideoQualityOption.QUALITY_1080P, VideoQualityOption.QUALITY_720P, VideoQualityOption.QUALITY_480P)
                } else {
                    emptyList()
                }
                val effectiveSupportedFps = if (validFps.isNotEmpty()) {
                    validFps
                } else if (isVideoActiveWithCapture) {
                    listOf(VideoFpsOption.FPS_AUTO, VideoFpsOption.FPS_30)
                } else {
                    emptyList()
                }

                val isHwDepthSupported = cap.isDepthOutputSupported || cap.depth16Sizes.isNotEmpty()
                val effectiveDepthSource = if (isHwDepthSupported) {
                    com.example.model.PortraitDepthSource.HYBRID
                } else {
                    com.example.model.PortraitDepthSource.AI_SEGMENTATION
                }

                val liveProCaps = refreshProCapabilitiesFromActiveCamera(cap)
                val currentPro = _uiState.value.proSettings
                val reconciledPro = com.example.data.MultiCameraLensManager.reconcileProSettings(
                    currentSettings = currentPro,
                    newCapabilities = liveProCaps
                )

                val supportedSlowMo = cap.supportedSlowMotionFps.ifEmpty { listOf(60) }
                val hasSlowMoHighSpeed = supportedSlowMo.any { it >= 120 }
                val currentSlowMo = _uiState.value.selectedSlowMotionFps
                val resolvedSlowMo = if (supportedSlowMo.contains(currentSlowMo)) {
                    currentSlowMo
                } else {
                    supportedSlowMo.firstOrNull() ?: 60
                }

                _uiState.update {
                    it.copy(
                        isUhrSupportedOnCurrentLens = cap.isUltraHighResolutionSupported,
                        uhrSize = cap.recommendedUhrSize,
                        uhrMegapixels = cap.maxJpegMegapixels,
                        isRawSupportedOnCurrentLens = cap.isRawSupported,
                        rawCaptureMode = effectiveRawMode,
                        proCapabilities = liveProCaps,
                        proSettings = reconciledPro,
                        standardSensorResolutionText = standardResText,
                        standardMaxResolutionSize = genuineMax,
                        availableResolutionOptions = options,
                        activeResolutionOption = activeOpt,
                        targetCaptureSize = targetSize,
                        hardwareBindAspectRatio = plan.bindAspectRatio,
                        effectiveOutputSize = plan.expectedOutputSize,
                        effectiveOutputMegapixels = plan.expectedOutputMegapixels,
                        supportedVideoQualities = effectiveSupportedQualities,
                        supportedVideoFps = effectiveSupportedFps,
                        supportedFpsPerQuality = cap.supportedFpsPerQuality,
                        supportedVideoCodecs = supportedCodecs,
                        supportedVideoAspectRatios = supportedVideoRatios,
                        videoAspectRatio = effectiveVideoRatio,
                        videoCodec = effectiveCodec,
                        isVideoRecordingSupported = when {
                            isVideoActiveWithCapture -> true
                            isVideoBoundWithoutCapture -> false
                            else -> cap.isVideoRecordingSupported
                        },
                        isVideoStabilizationSupported = cap.isVideoStabilizationSupported,
                        videoQuality = effectiveQuality,
                        videoFps = effectiveFps,
                        activeFocalLengthMm = effectiveFocalMm,
                        activeFocalLengthText = effectiveFocalText,
                        isPortraitHardwareDepthSupported = isHwDepthSupported,
                        portraitDepthSource = effectiveDepthSource,
                        supportedSlowMotionFps = supportedSlowMo,
                        selectedSlowMotionFps = resolvedSlowMo,
                        isSlowMotionFallback60 = !hasSlowMoHighSpeed
                    )
                }
                if (reconciledPro != currentPro && _uiState.value.cameraMode == CameraMode.PRO) {
                    applyProSettingsToPreview()
                }
            } else {
                val effectiveFocalMm = resolveEffectiveFocalLengthMm(null)
                val effectiveFocalText = com.example.util.CameraMetadataUtil.formatFocalLengthMm(effectiveFocalMm)
                val liveProCaps = if (activeCameraInfo != null) {
                    refreshProCapabilitiesFromActiveCamera(null)
                } else {
                    _uiState.value.proCapabilities
                }
                val currentPro = _uiState.value.proSettings
                val reconciledPro = com.example.data.MultiCameraLensManager.reconcileProSettings(
                    currentSettings = currentPro,
                    newCapabilities = liveProCaps
                )
                _uiState.update {
                    it.copy(
                        isUhrSupportedOnCurrentLens = false,
                        uhrSize = null,
                        uhrMegapixels = 0.0,
                        isRawSupportedOnCurrentLens = false,
                        proCapabilities = liveProCaps,
                        proSettings = reconciledPro,
                        standardSensorResolutionText = "",
                        standardMaxResolutionSize = null,
                        availableResolutionOptions = emptyList(),
                        activeResolutionOption = null,
                        targetCaptureSize = null,
                        hardwareBindAspectRatio = if (it.aspectRatio == CaptureAspectRatio.RATIO_16_9) {
                            CaptureAspectRatio.RATIO_16_9
                        } else {
                            CaptureAspectRatio.RATIO_4_3
                        },
                        effectiveOutputSize = null,
                        effectiveOutputMegapixels = 0.0,
                        activeFocalLengthMm = effectiveFocalMm,
                        activeFocalLengthText = effectiveFocalText,
                        isPortraitHardwareDepthSupported = false,
                        portraitDepthSource = com.example.model.PortraitDepthSource.AI_SEGMENTATION
                    )
                }
            }
        } catch (_: Exception) {}
    }

    private fun resolveEffectiveFocalLengthMm(capabilityFocalMm: Float?): Float? {
        return liveCaptureFocalLengthMm?.takeIf { it.isFinite() && it > 0f }
            ?: boundCameraCharacteristicFocalLengthMm?.takeIf { it.isFinite() && it > 0f }
            ?: capabilityFocalMm?.takeIf { it.isFinite() && it > 0f }
    }

    fun onActiveLensFocalLengthChanged(focalLengthMm: Float?, physicalCameraId: String?) {
        val reportedMm = focalLengthMm?.takeIf { it.isFinite() && it > 0f }
            ?: physicalCameraId?.let { capabilityDetector.getFocalLengthForCameraId(it) }
        liveCaptureFocalLengthMm = reportedMm
        val isFront = (_uiState.value.lensFacing == CameraSelector.LENS_FACING_FRONT)
        val effectiveMm = reportedMm
            ?: boundCameraCharacteristicFocalLengthMm?.takeIf { it.isFinite() && it > 0f }
            ?: getActiveLensCapability(isFront)?.primaryFocalLengthMm
        val formatted = com.example.util.CameraMetadataUtil.formatFocalLengthMm(effectiveMm)
        _uiState.update { current ->
            if (current.activeFocalLengthMm == effectiveMm && current.activeFocalLengthText == formatted) {
                current
            } else {
                current.copy(
                    activeFocalLengthMm = effectiveMm,
                    activeFocalLengthText = formatted
                )
            }
        }
    }

    fun onResolutionConfigured(size: android.util.Size) {
        _uiState.update { it.copy(actualConfiguredResolution = size) }
    }

    fun setCapturePriority(priority: CapturePriority) {
        if (_uiState.value.capturePriority != priority) {
            preferencesRepo.saveCapturePriority(priority)
            _uiState.update { it.copy(capturePriority = priority) }
        }
    }

    fun onStreamStateChanged(isStreaming: Boolean) {
        _uiState.update { it.copy(isStreaming = isStreaming) }
    }

    private fun resolveFallbackPlanWithoutCapability(state: CameraUiState): com.example.data.ResolvedCapturePlan? {
        val currentTarget = state.targetCaptureSize?.takeIf { it.width > 0 && it.height > 0 }
            ?: state.standardMaxResolutionSize?.takeIf { it.width > 0 && it.height > 0 }
            ?: return null
        return com.example.data.resolveCaptureResolutionPlan(
            allStandardAndHighSizes = listOf(currentTarget),
            resolutionTier = state.photoResolution,
            aspectRatio = state.aspectRatio,
            fullScreenAspectRatio = state.fullScreenAspectRatio
        )
    }

    fun onFullScreenAspectRatioChanged(aspectRatio: Float) {
        if (aspectRatio.isFinite() && aspectRatio > 0f &&
            abs(_uiState.value.fullScreenAspectRatio - aspectRatio) > 0.005f
        ) {
            _uiState.update { cur ->
                val updated = cur.copy(fullScreenAspectRatio = aspectRatio)
                if (cur.aspectRatio == CaptureAspectRatio.RATIO_FULL) {
                    val isFront = (cur.lensFacing == CameraSelector.LENS_FACING_FRONT)
                    val cap = getActiveLensCapability(isFront)
                    val plan = cap?.resolveCaptureResolution(cur.photoResolution, cur.aspectRatio, aspectRatio)
                        ?: resolveFallbackPlanWithoutCapability(updated)
                    if (plan != null) {
                        updated.copy(
                            targetCaptureSize = plan.bindSize,
                            hardwareBindAspectRatio = plan.bindAspectRatio,
                            effectiveOutputSize = plan.expectedOutputSize,
                            effectiveOutputMegapixels = plan.expectedOutputMegapixels
                        )
                    } else {
                        updated
                    }
                } else {
                    updated
                }
            }
        }
    }

    fun setAspectRatio(ratio: CaptureAspectRatio) {
        if (_uiState.value.aspectRatio != ratio) {
            preferencesRepo.saveAspectRatio(ratio)
            _uiState.update { cur ->
                val isFront = (cur.lensFacing == CameraSelector.LENS_FACING_FRONT)
                val cap = getActiveLensCapability(isFront)
                val draft = cur.copy(aspectRatio = ratio, isCameraReady = false)
                val plan = cap?.resolveCaptureResolution(cur.photoResolution, ratio, cur.fullScreenAspectRatio)
                    ?: resolveFallbackPlanWithoutCapability(draft)
                if (plan != null) {
                    draft.copy(
                        targetCaptureSize = plan.bindSize,
                        hardwareBindAspectRatio = plan.bindAspectRatio,
                        effectiveOutputSize = plan.expectedOutputSize,
                        effectiveOutputMegapixels = plan.expectedOutputMegapixels
                    )
                } else {
                    draft.copy(
                        hardwareBindAspectRatio = if (ratio == CaptureAspectRatio.RATIO_FULL || ratio == CaptureAspectRatio.RATIO_1_1) {
                            CaptureAspectRatio.RATIO_4_3
                        } else {
                            ratio
                        },
                        effectiveOutputSize = null,
                        effectiveOutputMegapixels = 0.0
                    )
                }
            }
        }
    }

    fun cycleAspectRatio() {
        val nextRatio = when (_uiState.value.aspectRatio) {
            CaptureAspectRatio.RATIO_4_3 -> CaptureAspectRatio.RATIO_16_9
            CaptureAspectRatio.RATIO_16_9 -> CaptureAspectRatio.RATIO_1_1
            CaptureAspectRatio.RATIO_1_1 -> CaptureAspectRatio.RATIO_FULL
            CaptureAspectRatio.RATIO_FULL -> CaptureAspectRatio.RATIO_4_3
        }
        setAspectRatio(nextRatio)
    }

    fun setVideoAspectRatio(ratio: CaptureAspectRatio) {
        if (_uiState.value.isRecordingVideo) return
        val supported = _uiState.value.supportedVideoAspectRatios
        val clampedRatio = if (supported.isEmpty() || supported.contains(ratio)) ratio else supported.first()
        if (_uiState.value.videoAspectRatio != clampedRatio) {
            preferencesRepo.saveVideoAspectRatio(clampedRatio)
            _uiState.update { it.copy(videoAspectRatio = clampedRatio, isCameraReady = false) }
        }
    }

    fun cycleVideoAspectRatio() {
        if (_uiState.value.isRecordingVideo) return
        val supported = _uiState.value.supportedVideoAspectRatios
        if (supported.size <= 1) return
        val currentIdx = supported.indexOf(_uiState.value.videoAspectRatio)
        val nextRatio = supported[(currentIdx + 1) % supported.size]
        setVideoAspectRatio(nextRatio)
    }

    fun toggleMoreDrawer() {
        val state = _uiState.value
        if (state.isRecordingVideo ||
            state.isNightCapturing ||
            state.isTimelapseRecording ||
            state.isTimelapseEncoding ||
            state.isPanoramaCapturing ||
            state.isPanoramaStitching ||
            state.isDualCaptureEncoding ||
            state.isSpotColorEncoding
        ) {
            return
        }
        triggerHapticFeedback()
        _uiState.update { cur ->
            val opening = !cur.isMoreDrawerExpanded
            cur.copy(
                isMoreDrawerExpanded = opening,
                activeCameraPanel = if (opening) com.example.model.ActiveCameraPanel.NONE else cur.activeCameraPanel,
                isFilterSelectorOpen = if (opening) false else cur.isFilterSelectorOpen,
                isQuickSettingsOpen = if (opening) false else cur.isQuickSettingsOpen,
                isVideoSettingsPanelOpen = if (opening) false else cur.isVideoSettingsPanelOpen,
                activeProTab = if (opening) com.example.model.ProControlTab.NONE else cur.activeProTab,
                activeProAssistPopover = if (opening) com.example.model.ProAssistPopover.NONE else cur.activeProAssistPopover
            )
        }
    }

    fun closeMoreDrawer() {
        if (_uiState.value.isMoreDrawerExpanded) {
            _uiState.update { it.copy(isMoreDrawerExpanded = false) }
        }
    }

    fun exitMoreSubMode() {
        closeMoreDrawer()
        setCameraMode(CameraMode.PHOTO)
    }

    private var spotLoupeAutoHideJob: Job? = null

    fun attachDualCaptureGlView(view: com.example.dual.DualCaptureGLSurfaceView?) {
        modeRegistry.dualPhotoController.attachGlView(view)
        modeRegistry.dualVideoController.attachGlView(view)
    }

    fun attachSpotColorGlView(view: com.example.spotcolor.SpotColorGLSurfaceView?) {
        modeRegistry.spotColorPhotoController.attachGlView(view)
        modeRegistry.spotColorVideoController.attachGlView(view)
    }

    fun setDualCaptureLayout(layout: com.example.model.DualCaptureLayout) {
        if (_uiState.value.dualCaptureLayout == layout) return
        triggerHapticFeedback()
        _uiState.update { it.copy(dualCaptureLayout = layout) }
    }

    fun toggleDualSplitAxis() {
        triggerHapticFeedback()
        _uiState.update { cur ->
            val next = if (cur.dualSplitAxis == com.example.model.DualSplitAxis.VERTICAL_STACK) {
                com.example.model.DualSplitAxis.SIDE_BY_SIDE
            } else {
                com.example.model.DualSplitAxis.VERTICAL_STACK
            }
            cur.copy(dualSplitAxis = next)
        }
    }

    fun swapDualCaptureCameras() {
        if (!_uiState.value.isDualCameraSupported) return
        triggerHapticFeedback()
        _uiState.update { it.copy(isDualCameraSwapped = !it.isDualCameraSwapped) }
    }

    fun updateDualPipOffset(normalizedOffset: androidx.compose.ui.geometry.Offset) {
        _uiState.update {
            it.copy(
                dualPipOffsetNormalized = androidx.compose.ui.geometry.Offset(
                    x = normalizedOffset.x.coerceIn(0.18f, 0.82f),
                    y = normalizedOffset.y.coerceIn(0.16f, 0.84f)
                )
            )
        }
    }

    fun setDualCameraSupportStatus(supported: Boolean, unsupportedMessage: String? = null) {
        _uiState.update {
            it.copy(
                isDualCameraSupported = supported,
                dualCameraUnsupportedMessage = if (supported) null else unsupportedMessage,
                isCameraReady = true
            )
        }
    }

    suspend fun bindDualCaptureSession(
        cameraProvider: ProcessCameraProvider,
        lifecycleOwner: androidx.lifecycle.LifecycleOwner,
        glView: com.example.dual.DualCaptureGLSurfaceView,
        displayRotation: Int
    ): com.example.mode.DualCameraBindResult {
        activeCamera = null
        activeCameraControl = null
        activeCameraInfo = null
        activeImageCapture = null
        activeVideoCapture = null
        activeCameraProvider = cameraProvider

        val hasFront = try {
            cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
        } catch (_: Throwable) {
            _uiState.value.hasFrontCamera
        }
        val hasBack = try {
            cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
        } catch (_: Throwable) {
            _uiState.value.hasBackCamera
        }

        val result = modeRegistry.dualPhotoController.bindDualCameraSession(
            cameraProvider = cameraProvider,
            lifecycleOwner = lifecycleOwner,
            glView = glView,
            displayRotation = displayRotation,
            onSupportChanged = { supported, msg ->
                setDualCameraSupportStatus(supported, msg)
            },
            onStreamStateChanged = { streaming ->
                onStreamStateChanged(streaming)
            },
            onPrimaryCameraBound = { primaryCam ->
                onCameraBound(primaryCam, cameraProvider, null, null)
            },
            onNonConcurrencyError = { msg, fatal ->
                onCameraHardwareError(msg, fatal)
            }
        )

        if (result.isActive && result.isDirectCamera2) {
            _uiState.update {
                it.copy(
                    isCameraReady = true,
                    hasFrontCamera = hasFront,
                    hasBackCamera = hasBack,
                    minZoomRatio = 1.0f,
                    maxZoomRatio = 4.0f,
                    zoomRatio = 1.0f
                )
            }
        }
        return result
    }

    suspend fun releaseDualCaptureSession() {
        modeRegistry.dualPhotoController.releaseDualSession()
    }

    fun releaseDualCaptureSessionImmediate() {
        modeRegistry.dualPhotoController.releaseDualSessionImmediate()
    }

    fun selectSpotColorPreset(preset: com.example.model.SpotColorPreset) {
        spotLoupeAutoHideJob?.cancel()
        triggerHapticFeedback()
        _uiState.update {
            it.copy(
                spotColorSelectedPreset = preset,
                spotColorTargetArgb = preset.argb,
                spotColorHueDegrees = preset.hueDegrees,
                spotColorSaturation = preset.saturation,
                spotColorLoupe = it.spotColorLoupe.copy(isVisible = false)
            )
        }
    }

    fun setSpotColorSampled(
        sample: com.example.spotcolor.SpotColorSample,
        normalizedX: Float,
        normalizedY: Float
    ) {
        triggerHapticFeedback()
        _uiState.update {
            it.copy(
                spotColorSelectedPreset = null,
                spotColorTargetArgb = sample.argb,
                spotColorHueDegrees = sample.hueDegrees,
                spotColorSaturation = sample.saturation,
                spotColorLoupe = com.example.model.SpotColorLoupeState(
                    isVisible = true,
                    normalizedX = normalizedX.coerceIn(0f, 1f),
                    normalizedY = normalizedY.coerceIn(0f, 1f),
                    sampledColorArgb = sample.argb,
                    sampledHueDegrees = sample.hueDegrees,
                    sampledSaturation = sample.saturation,
                    sampledHex = sample.hexCode,
                    timestampMs = System.currentTimeMillis()
                )
            )
        }
        spotLoupeAutoHideJob?.cancel()
        spotLoupeAutoHideJob = viewModelScope.launch {
            delay(2400L)
            _uiState.update { cur ->
                if (cur.spotColorLoupe.isVisible) {
                    cur.copy(spotColorLoupe = cur.spotColorLoupe.copy(isVisible = false))
                } else {
                    cur
                }
            }
        }
    }

    fun setSpotColorTolerancePercent(tolerancePercent: Float) {
        val clamped = tolerancePercent.coerceIn(10f, 60f)
        _uiState.update { it.copy(spotColorTolerancePercent = clamped) }
    }

    fun dismissSpotColorLoupe() {
        spotLoupeAutoHideJob?.cancel()
        _uiState.update { cur ->
            if (cur.spotColorLoupe.isVisible) {
                cur.copy(spotColorLoupe = cur.spotColorLoupe.copy(isVisible = false))
            } else {
                cur
            }
        }
    }

    fun setTimelapseIntervalSeconds(seconds: Int) {
        val state = _uiState.value
        if (state.isTimelapseRecording || state.isTimelapseEncoding) return
        if (seconds !in com.example.mode.TimelapseModeController.INTERVAL_OPTIONS_SECONDS) return
        triggerHapticFeedback()
        _uiState.update { it.copy(timelapseIntervalSeconds = seconds) }
    }

    fun setSlowMotionFps(fps: Int) {
        val state = _uiState.value
        if (state.isRecordingVideo) return
        triggerHapticFeedback()
        modeRegistry.slowMotionController.applySelectedFramerate(fps)
    }

    fun cycleSlowMotionFps() {
        val state = _uiState.value
        if (state.isRecordingVideo) return
        val options = state.supportedSlowMotionFps.ifEmpty { listOf(60) }
        if (options.size <= 1) return
        val curIdx = options.indexOf(state.selectedSlowMotionFps).let { if (it < 0) 0 else it }
        val nextFps = options[(curIdx + 1) % options.size]
        setSlowMotionFps(nextFps)
    }

    fun setCameraMode(mode: CameraMode) {
        val curState = _uiState.value
        if (curState.isRecordingVideo ||
            curState.isNightCapturing ||
            curState.isTimelapseRecording ||
            curState.isTimelapseEncoding ||
            curState.isPanoramaCapturing ||
            curState.isPanoramaStitching ||
            curState.isDualCaptureEncoding ||
            curState.isSpotColorEncoding
        ) {
            return
        }
        val currentMode = curState.cameraMode
        if (currentMode != mode) {
            dismissScreenFlash()
            spotLoupeAutoHideJob?.cancel()
            modeRegistry.getController(currentMode).release()
            val wasPortrait = (currentMode == CameraMode.PORTRAIT)
            val enteringPortrait = (mode == CameraMode.PORTRAIT)
            val wasNight = (currentMode == CameraMode.NIGHT)
            val enteringNight = (mode == CameraMode.NIGHT)
            val wasSlowMo = (currentMode == CameraMode.SLOW_MOTION)
            val enteringSlowMo = (mode == CameraMode.SLOW_MOTION)
            val wasVideoSession = (currentMode == CameraMode.VIDEO || currentMode == CameraMode.SLOW_MOTION)
            val enteringVideoSession = (mode == CameraMode.VIDEO || mode == CameraMode.SLOW_MOTION)
            val wasDual = (currentMode == CameraMode.DUAL_PHOTO || currentMode == CameraMode.DUAL_VIDEO)
            val enteringDual = (mode == CameraMode.DUAL_PHOTO || mode == CameraMode.DUAL_VIDEO)
            val wasSpotColor = (currentMode == CameraMode.SPOT_COLOR_PHOTO || currentMode == CameraMode.SPOT_COLOR_VIDEO)
            val enteringSpotColor = (mode == CameraMode.SPOT_COLOR_PHOTO || mode == CameraMode.SPOT_COLOR_VIDEO)
            val isFront = (curState.lensFacing == CameraSelector.LENS_FACING_FRONT)
            val cap = getActiveLensCapability(isFront)
            val videoSupportedForLens = cap?.isVideoRecordingSupported ?: true

            if (wasPortrait && !enteringPortrait) {
                isOemBokehExtensionActive = false
                portraitPipelineManager.onExitPortraitMode()
            } else if (!wasPortrait && enteringPortrait) {
                isOemBokehExtensionActive = false
                portraitPipelineManager.onEnterPortraitMode()
            }
            if ((currentMode == CameraMode.SPORTS && mode != CameraMode.SPORTS) ||
                (currentMode == CameraMode.PANORAMA && mode != CameraMode.PANORAMA)
            ) {
                sportsFrameRingBuffer.clear()
                _panoramaPreviewBitmap.value = null
                if (currentMode == CameraMode.SPORTS && _uiState.value.showFocusRing) {
                    scheduleFocusIdleFade(dimDelayMs = 800L, hideAfterDimDelayMs = 600L)
                }
            }
            if (!enteringNight) {
                nightExtensionLatencyMs = null
            }
            if (mode != CameraMode.PHOTO) {
                isHdrHardwareExtensionActive = false
            }

            val switchingVideoSession = wasVideoSession != enteringVideoSession
            val switchingSlowMo = wasSlowMo != enteringSlowMo
            val switchingPortrait = wasPortrait != enteringPortrait
            val switchingNight = wasNight != enteringNight
            val switchingDual = wasDual != enteringDual
            val switchingSpotColor = wasSpotColor != enteringSpotColor
            val keepsCameraSessionBound = !(switchingVideoSession ||
                switchingSlowMo ||
                switchingPortrait ||
                switchingNight ||
                switchingDual ||
                switchingSpotColor)

            val restoredPhotoHdr = if (mode == CameraMode.PHOTO) preferencesRepo.isHdrEnabled() else false
            val updatedState = _uiState.updateAndGet {
                it.copy(
                    cameraMode = mode,
                    isMoreDrawerExpanded = false,
                    isCameraReady = if (!keepsCameraSessionBound) false else it.isCameraReady,
                    activeCameraPanel = com.example.model.ActiveCameraPanel.NONE,
                    isFilterSelectorOpen = false,
                    isQuickSettingsOpen = false,
                    isVideoSettingsPanelOpen = false,
                    activeProTab = com.example.model.ProControlTab.NONE,
                    activeProAssistPopover = com.example.model.ProAssistPopover.NONE,
                    isFocusPeakingEnabled = if (mode == CameraMode.PRO) it.isFocusPeakingEnabled else false,
                    isZebraStripesEnabled = if (mode == CameraMode.PRO) it.isZebraStripesEnabled else false,
                    isHdrEnabled = restoredPhotoHdr,
                    showExposureSlider = false,
                    isVideoRecordingSupported = if (enteringVideoSession) videoSupportedForLens else if (enteringDual || enteringSpotColor) true else it.isVideoRecordingSupported,
                    isPortraitSubjectDetected = if (enteringPortrait) it.isPortraitSubjectDetected else false,
                    portraitSubjectCount = if (enteringPortrait) it.portraitSubjectCount else 0,
                    isPortraitLiveBlurPausedByWatchdog = if (enteringPortrait) it.isPortraitLiveBlurPausedByWatchdog else false,
                    portraitLiveFps = if (enteringPortrait) it.portraitLiveFps else 0f,
                    portraitPreviewStrategy = if (enteringPortrait) com.example.model.PortraitPreviewStrategy.CHECKING else it.portraitPreviewStrategy,
                    isNightExtensionSupported = if (enteringNight) it.isNightExtensionSupported else false,
                    nightCaptureEngine = if (enteringNight) it.nightCaptureEngine else com.example.model.NightCaptureEngine.MULTI_FRAME_STACK,
                    isDualCameraSupported = if (enteringDual && wasDual) it.isDualCameraSupported else true,
                    dualCameraUnsupportedMessage = if (enteringDual && wasDual) it.dualCameraUnsupportedMessage else null,
                    spotColorLoupe = if (enteringSpotColor) it.spotColorLoupe else it.spotColorLoupe.copy(isVisible = false)
                )
            }
            syncImageCaptureFlashMode(state = updatedState)
            if (enteringNight) {
                recomputeNightDurationEstimate()
            }
            if (enteringVideoSession || enteringDual || enteringSpotColor) {
                _histogramBins.value = emptyList()
                _histogramData.value = com.example.model.HistogramData.Empty
            }
            if (mode != CameraMode.PRO) {
                _proAssistFrame.value = null
            }
            if (mode == CameraMode.PRO) {
                val liveProCaps = refreshProCapabilitiesFromActiveCamera(cap)
                val currentPro = _uiState.value.proSettings
                val reconciledPro = com.example.data.MultiCameraLensManager.reconcileProSettings(
                    currentSettings = currentPro,
                    newCapabilities = liveProCaps
                )
                _uiState.update {
                    it.copy(
                        proCapabilities = liveProCaps,
                        proSettings = reconciledPro
                    )
                }
                applyProSettingsToPreview(immediate = true)
            } else if (mode != CameraMode.SLOW_MOTION) {
                proPreviewThrottleJob?.cancel()
                proPreviewThrottleJob = null
                clearProSettingsFromPreview()
            }

            if (keepsCameraSessionBound) {
                val cam = activeCamera
                val provider = activeCameraProvider
                val ctrl = activeCameraControl
                val info = activeCameraInfo
                if (cam != null && provider != null && ctrl != null && info != null) {
                    val bindContext = com.example.mode.CameraBindContext(
                        camera = cam,
                        cameraProvider = provider,
                        cameraControl = ctrl,
                        cameraInfo = info,
                        imageCapture = activeImageCapture,
                        videoCapture = activeVideoCapture,
                        uiState = _uiState.value,
                        activeCapability = cap
                    )
                    modeRegistry.getController(mode).bindUseCases(bindContext)
                }
            }
        } else if (curState.isMoreDrawerExpanded) {
            _uiState.update { it.copy(isMoreDrawerExpanded = false) }
        }
    }

    fun onPortraitExtensionBindingChanged(isOemBokehActive: Boolean) {
        isOemBokehExtensionActive = isOemBokehActive && (_uiState.value.cameraMode == CameraMode.PORTRAIT)
    }

    fun onHdrExtensionBindingChanged(isHardwareHdrActive: Boolean) {
        val state = _uiState.value
        isHdrHardwareExtensionActive = isHardwareHdrActive && state.cameraMode == CameraMode.PHOTO && state.isHdrEnabled
    }

    fun setNightExposureMode(mode: com.example.model.NightExposureMode) {
        if (_uiState.value.isNightCapturing) return
        preferencesRepo.saveNightExposureMode(mode)
        _uiState.update { it.copy(nightExposureMode = mode) }
        recomputeNightDurationEstimate()
    }

    fun toggleNightExposureMode() {
        val next = if (_uiState.value.nightExposureMode == com.example.model.NightExposureMode.AUTO) {
            com.example.model.NightExposureMode.MAX
        } else {
            com.example.model.NightExposureMode.AUTO
        }
        setNightExposureMode(next)
    }

    fun onNightBindingChanged(isExtensionActive: Boolean, estimatedLatencyMs: Long?) {
        val inNight = _uiState.value.cameraMode == CameraMode.NIGHT
        val activeExt = inNight && isExtensionActive
        nightExtensionLatencyMs = if (activeExt) estimatedLatencyMs else null
        val engine = if (activeExt) {
            com.example.model.NightCaptureEngine.HARDWARE_EXTENSION
        } else {
            com.example.model.NightCaptureEngine.MULTI_FRAME_STACK
        }
        _uiState.update { cur ->
            if (cur.isNightExtensionSupported == activeExt && cur.nightCaptureEngine == engine) {
                cur
            } else {
                cur.copy(
                    isNightExtensionSupported = activeExt,
                    nightCaptureEngine = engine
                )
            }
        }
        recomputeNightDurationEstimate()
    }

    fun onExposureTelemetry(exposureNs: Long, iso: Int) {
        lastExposureTimeNs = exposureNs
        lastIso = iso
        val state = _uiState.value
        val pro = state.proSettings
        if (state.cameraMode != CameraMode.PRO || (pro.iso == null && pro.shutterSpeedNanos == null)) {
            if (exposureNs > 0L) lastAutoExposureTimeNs = exposureNs
            if (iso > 0) lastAutoIso = iso
        }
        if (state.cameraMode == CameraMode.NIGHT && !state.isNightCapturing) {
            recomputeNightDurationEstimate()
        }
    }

    fun onColorTransformTelemetry(transform: android.hardware.camera2.params.ColorSpaceTransform?) {
        if (transform == null) return
        val state = _uiState.value
        if (state.cameraMode != CameraMode.PRO || state.proSettings.effectiveWbKelvin == null) {
            lastAutoColorTransform = transform
        }
    }

    private fun recomputeNightDurationEstimate() {
        val cur = _uiState.value
        val estimated = nightPipelineManager.estimateCaptureDurationSeconds(
            exposureMode = cur.nightExposureMode,
            isExtensionSupported = cur.isNightExtensionSupported,
            extensionLatencyMs = nightExtensionLatencyMs,
            isLowLightDetected = cur.isScreenFlashLowLightDetected,
            lastExposureNs = lastExposureTimeNs,
            lastIso = lastIso
        )
        if (abs(cur.nightEstimatedDurationSeconds - estimated) >= 0.05f) {
            _uiState.update { it.copy(nightEstimatedDurationSeconds = estimated) }
        }
    }

    fun toggleLens() {
        if (_uiState.value.isDualCaptureMode) {
            swapDualCaptureCameras()
            return
        }
        if (_uiState.value.isRecordingVideo) return

        val currentFacing = _uiState.value.lensFacing
        val nextFacing = if (currentFacing == CameraSelector.LENS_FACING_BACK) {
            if (_uiState.value.hasFrontCamera) CameraSelector.LENS_FACING_FRONT else currentFacing
        } else {
            if (_uiState.value.hasBackCamera) CameraSelector.LENS_FACING_BACK else currentFacing
        }

        if (nextFacing != currentFacing) {
            dismissScreenFlash()
            pendingHardwareZoomRatio = null
            liveCaptureFocalLengthMm = null
            boundCameraCharacteristicFocalLengthMm = null
            lastAutoColorTransform = null
            lastBoundCameraIdForPro = null
            _histogramBins.value = emptyList()
            _histogramData.value = com.example.model.HistogramData.Empty
            _uiState.update {
                it.copy(
                    lensFacing = nextFacing,
                    isTorchActive = false,
                    isFlashAvailable = false,
                    isScreenFlashAvailable = false,
                    isScreenFlashLowLightDetected = false,
                    isCameraReady = false
                )
            }
            refreshLensCapabilities()
        }
    }

    fun shouldUseScreenFlashForCapture(state: CameraUiState = _uiState.value): Boolean {
        return !state.isFlashAvailable &&
            state.isScreenFlashAvailable &&
            !state.isVideoSessionMode &&
            (state.screenFlashMode == ScreenFlashMode.ON ||
                (state.screenFlashMode == ScreenFlashMode.AUTO && state.isScreenFlashLowLightDetected))
    }

    fun resolveEffectiveFlashMode(state: CameraUiState = _uiState.value): Int {
        return when {
            state.isFlashAvailable -> state.flashMode.toCameraXFlashMode()
            shouldUseScreenFlashForCapture(state) -> ImageCapture.FLASH_MODE_SCREEN
            else -> ImageCapture.FLASH_MODE_OFF
        }
    }

    private fun syncImageCaptureFlashMode(
        imageCapture: ImageCapture? = activeImageCapture,
        state: CameraUiState = _uiState.value
    ) {
        val capture = imageCapture ?: return
        val targetMode = resolveEffectiveFlashMode(state)
        try {
            capture.flashMode = targetMode
        } catch (_: IllegalArgumentException) {
            if (targetMode == ImageCapture.FLASH_MODE_SCREEN) {
                try {
                    capture.flashMode = ImageCapture.FLASH_MODE_OFF
                } catch (_: Throwable) {}
            }
        }
    }

    fun setScreenFlashMode(mode: ScreenFlashMode) {
        preferencesRepo.saveScreenFlashMode(mode)
        val updatedState = _uiState.updateAndGet {
            it.copy(screenFlashMode = mode)
        }
        syncImageCaptureFlashMode(state = updatedState)
    }

    fun onLowLightConditionChanged(isLowLight: Boolean) {
        if (_uiState.value.isScreenFlashLowLightDetected == isLowLight) return
        val updatedState = _uiState.updateAndGet {
            it.copy(isScreenFlashLowLightDetected = isLowLight)
        }
        if (updatedState.isScreenFlashAvailable && updatedState.screenFlashMode == ScreenFlashMode.AUTO) {
            syncImageCaptureFlashMode(state = updatedState)
        }
        if (updatedState.cameraMode == CameraMode.NIGHT && !updatedState.isNightCapturing) {
            recomputeNightDurationEstimate()
        }
    }

    fun onScreenFlashApplyRequested(
        expirationTimeMillis: Long,
        listener: ImageCapture.ScreenFlashListener
    ) {
        if (!_uiState.value.isScreenFlashAvailable ||
            _uiState.value.isFlashAvailable ||
            _uiState.value.isVideoSessionMode
        ) {
            try {
                listener.onCompleted()
            } catch (_: Throwable) {}
            return
        }
        pendingScreenFlashListener.getAndSet(listener)?.let { prev ->
            try {
                prev.onCompleted()
            } catch (_: Throwable) {}
        }
        screenFlashTimeoutJob?.cancel()
        val remainingMs = (expirationTimeMillis - System.currentTimeMillis()).coerceIn(250L, 4500L)
        _uiState.update { it.copy(isScreenFlashOverlayVisible = true) }
        screenFlashTimeoutJob = viewModelScope.launch {
            delay(remainingMs)
            pendingScreenFlashListener.getAndSet(null)?.let { pending ->
                try {
                    pending.onCompleted()
                } catch (_: Throwable) {}
            }
            // Failsafe dismiss in case CameraX fails to invoke ScreenFlash.clear() after timeout
            delay(3000L)
            _uiState.update { it.copy(isScreenFlashOverlayVisible = false) }
        }
    }

    fun onScreenFlashSurfaceReady() {
        pendingScreenFlashListener.getAndSet(null)?.let { listener ->
            try {
                listener.onCompleted()
            } catch (_: Throwable) {}
        }
    }

    fun dismissScreenFlash() {
        screenFlashTimeoutJob?.cancel()
        screenFlashTimeoutJob = null
        pendingScreenFlashListener.getAndSet(null)?.let { listener ->
            try {
                listener.onCompleted()
            } catch (_: Throwable) {}
        }
        if (_uiState.value.isScreenFlashOverlayVisible) {
            _uiState.update { it.copy(isScreenFlashOverlayVisible = false) }
        }
    }

    fun cycleFlashMode() {
        val current = _uiState.value
        if (current.isFlashAvailable) {
            val nextMode = when (current.flashMode) {
                FlashMode.OFF -> FlashMode.AUTO
                FlashMode.AUTO -> FlashMode.ON
                FlashMode.ON -> FlashMode.TORCH
                FlashMode.TORCH -> FlashMode.OFF
            }

            val enableTorch = (nextMode == FlashMode.TORCH)
            activeCameraControl?.enableTorch(enableTorch)
            activeImageCapture?.flashMode = nextMode.toCameraXFlashMode()

            _uiState.update {
                it.copy(
                    flashMode = nextMode,
                    isTorchActive = enableTorch
                )
            }
            return
        }

        if (current.isScreenFlashAvailable && !current.isVideoSessionMode) {
            val nextScreenMode = when (current.screenFlashMode) {
                ScreenFlashMode.OFF -> ScreenFlashMode.AUTO
                ScreenFlashMode.AUTO -> ScreenFlashMode.ON
                ScreenFlashMode.ON -> ScreenFlashMode.OFF
            }
            setScreenFlashMode(nextScreenMode)
            return
        }

        _uiState.update { it.copy(userMessage = "Flash unavailable on this sensor") }
    }

    fun selectLensPreset(lens: com.example.model.CameraLensOption) {
        val state = _uiState.value
        if (state.lensFacing != CameraSelector.LENS_FACING_BACK) return

        val currentCamId = state.activeRearCameraId
        val nonMacroLenses = state.availableRearLenses.filter {
            it.lensType != com.example.model.HardwareLensType.MACRO
        }
        val overallMin = nonMacroLenses.minOfOrNull { it.minDisplayZoom } ?: state.minZoomRatio
        val overallMax = nonMacroLenses.maxOfOrNull { it.maxDisplayZoom } ?: state.maxZoomRatio
        val targetMinZoom = if (lens.lensType == com.example.model.HardwareLensType.MACRO) lens.minDisplayZoom else overallMin
        val targetMaxZoom = if (lens.lensType == com.example.model.HardwareLensType.MACRO) lens.maxDisplayZoom else overallMax

        if ((currentCamId != null && currentCamId == lens.cameraId) ||
            (!lens.isSeparatePhysicalCamera && activeCameraControl != null)
        ) {
            val targetHw = lens.toHardwareZoom(lens.displayMagnification)
                .coerceIn(activeBoundHwMinZoom, activeBoundHwMaxZoom)
            activeCameraControl?.setZoomRatio(targetHw)
            _uiState.update {
                it.copy(
                    zoomRatio = lens.displayMagnification.coerceIn(targetMinZoom, targetMaxZoom),
                    minZoomRatio = targetMinZoom,
                    maxZoomRatio = targetMaxZoom,
                    activeLensId = lens.id,
                    activeLensType = lens.lensType
                )
            }
            return
        }

        if (state.isRecordingVideo) {
            _uiState.update { it.copy(userMessage = "Cannot switch physical lens while recording") }
            return
        }

        val targetHw = lens.toHardwareZoom(lens.displayMagnification)
            .coerceIn(lens.hardwareMinZoom, lens.hardwareMaxZoom)
        pendingHardwareZoomRatio = targetHw
        liveCaptureFocalLengthMm = lens.focalLengthMm
        boundCameraCharacteristicFocalLengthMm = lens.focalLengthMm

        _uiState.update {
            it.copy(
                activeRearCameraId = lens.cameraId,
                activeLensId = lens.id,
                activeLensType = lens.lensType,
                zoomRatio = lens.displayMagnification.coerceIn(targetMinZoom, targetMaxZoom),
                minZoomRatio = targetMinZoom,
                maxZoomRatio = targetMaxZoom,
                isCameraReady = false
            )
        }
        refreshLensCapabilities()
    }

    fun setZoomRatio(ratio: Float) {
        val state = _uiState.value
        if (state.isDualCaptureMode) {
            val clamped = ratio.coerceIn(state.minZoomRatio, state.maxZoomRatio)
            val camControl = activeCameraControl
            if (camControl != null) {
                val safeHw = clamped.coerceIn(activeBoundHwMinZoom, activeBoundHwMaxZoom)
                camControl.setZoomRatio(safeHw)
            } else {
                modeRegistry.dualPhotoController.setFallbackRearZoomRatio(clamped)
            }
            _uiState.update { it.copy(zoomRatio = clamped) }
            return
        }
        if (state.lensFacing == CameraSelector.LENS_FACING_FRONT || state.availableRearLenses.isEmpty()) {
            val clamped = ratio.coerceIn(state.minZoomRatio, state.maxZoomRatio)
            activeCameraControl?.setZoomRatio(clamped)
            _uiState.update { it.copy(zoomRatio = clamped) }
            return
        }

        val currentActive = state.availableRearLenses.firstOrNull { it.id == state.activeLensId }
            ?: state.availableRearLenses.firstOrNull { it.cameraId == state.activeRearCameraId }
        val decision = com.example.data.MultiCameraLensManager.resolveZoomTarget(
            lenses = state.availableRearLenses,
            currentActiveLens = currentActive,
            targetDisplayZoom = ratio,
            isRecordingVideo = state.isRecordingVideo
        )

        if (!decision.requiresCameraRebind) {
            val safeHw = decision.hardwareZoomRatio.coerceIn(activeBoundHwMinZoom, activeBoundHwMaxZoom)
            activeCameraControl?.setZoomRatio(safeHw)
            _uiState.update {
                it.copy(
                    zoomRatio = decision.displayZoomRatio,
                    activeLensId = decision.targetLens.id,
                    activeLensType = decision.targetLens.lensType
                )
            }
        } else {
            pendingHardwareZoomRatio = decision.hardwareZoomRatio
            liveCaptureFocalLengthMm = decision.targetLens.focalLengthMm
            boundCameraCharacteristicFocalLengthMm = decision.targetLens.focalLengthMm
            _uiState.update {
                it.copy(
                    activeRearCameraId = decision.targetLens.cameraId,
                    activeLensId = decision.targetLens.id,
                    activeLensType = decision.targetLens.lensType,
                    zoomRatio = decision.displayZoomRatio,
                    isCameraReady = false
                )
            }
            refreshLensCapabilities()
        }
    }

    fun onPinchZoom(scaleFactor: Float) {
        val newRatio = (_uiState.value.zoomRatio * scaleFactor)
            .coerceIn(_uiState.value.minZoomRatio, _uiState.value.maxZoomRatio)
        setZoomRatio(newRatio)
    }

    fun triggerTapToFocus(
        pointFactory: MeteringPointFactory,
        screenX: Float,
        screenY: Float,
        normalizedX: Float? = null,
        normalizedY: Float? = null
    ) {
        val stateSnapshot = _uiState.value
        val isProManualFocus = stateSnapshot.cameraMode == CameraMode.PRO && stateSnapshot.proSettings.isManualFocus
        val isProManualExposure = stateSnapshot.cameraMode == CameraMode.PRO &&
            (stateSnapshot.proSettings.iso != null || stateSnapshot.proSettings.shutterSpeedNanos != null)

        val meteringFlags = when {
            isProManualFocus && isProManualExposure -> 0
            isProManualFocus -> FocusMeteringAction.FLAG_AE
            isProManualExposure -> FocusMeteringAction.FLAG_AF
            else -> FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        }

        if (meteringFlags != 0) {
            val point = pointFactory.createPoint(screenX, screenY)
            val action = FocusMeteringAction.Builder(point, meteringFlags)
                .disableAutoCancel()
                .build()
            activeCameraControl?.startFocusAndMetering(action)
        }

        if (isProManualFocus && !isProManualExposure) {
            applyProSettingsToPreview(immediate = true)
        }

        _uiState.update {
            val normFocus = if (normalizedX != null && normalizedY != null) {
                Offset(normalizedX.coerceIn(0f, 1f), normalizedY.coerceIn(0f, 1f))
            } else {
                it.portraitFocusPointNormalized
            }
            it.copy(
                focusPoint = Offset(screenX, screenY),
                showFocusRing = true,
                isFocusRingDimmed = false,
                exposureResetFromIndex = it.exposureIndex,
                portraitFocusPointNormalized = normFocus
            )
        }

        if (stateSnapshot.cameraMode == CameraMode.SPORTS) {
            focusResetJob?.cancel()
        } else {
            scheduleFocusIdleFade()
        }
    }

    private fun scheduleFocusIdleFade(
        dimDelayMs: Long = 2000L,
        hideAfterDimDelayMs: Long = 2000L
    ) {
        focusResetJob?.cancel()
        focusResetJob = viewModelScope.launch {
            delay(dimDelayMs)
            _uiState.update {
                if (it.showFocusRing) it.copy(isFocusRingDimmed = true) else it
            }
            delay(hideAfterDimDelayMs)
            _uiState.update {
                it.copy(showFocusRing = false, isFocusRingDimmed = false)
            }
        }
    }

    @JvmOverloads
    fun keepFocusRingActive(isActivelyDragging: Boolean = false) {
        _uiState.update {
            if (it.isFocusRingDimmed) it.copy(isFocusRingDimmed = false) else it
        }
        if (isActivelyDragging) {
            focusResetJob?.cancel()
        } else {
            scheduleFocusIdleFade()
        }
    }

    @JvmOverloads
    fun resetFocusAndExposure(screenX: Float? = null, screenY: Float? = null) {
        try {
            activeCameraControl?.cancelFocusAndMetering()
        } catch (_: Exception) {}

        val minEv = _uiState.value.minExposureIndex
        val maxEv = _uiState.value.maxExposureIndex
        val resetEv = 0.coerceIn(minEv, maxEv.coerceAtLeast(minEv))
        try {
            activeCameraControl?.setExposureCompensationIndex(resetEv)
        } catch (_: Exception) {}

        val resetPoint = if (screenX != null && screenY != null) {
            Offset(screenX, screenY)
        } else {
            _uiState.value.focusPoint
        }

        _uiState.update { current ->
            val isProAutoExp = current.cameraMode == CameraMode.PRO &&
                current.proSettings.iso == null &&
                current.proSettings.shutterSpeedNanos == null
            current.copy(
                exposureIndex = resetEv,
                exposureResetFromIndex = current.exposureIndex,
                exposureResetTrigger = current.exposureResetTrigger + 1L,
                focusPoint = resetPoint,
                showFocusRing = resetPoint != null,
                isFocusRingDimmed = false,
                portraitFocusPointNormalized = null,
                proSettings = if (isProAutoExp) {
                    current.proSettings.copy(evCompensation = resetEv)
                } else {
                    current.proSettings
                }
            )
        }

        if (resetPoint != null) {
            scheduleFocusIdleFade(dimDelayMs = 1200L, hideAfterDimDelayMs = 900L)
        } else {
            focusResetJob?.cancel()
        }
    }

    fun toggleSettings() {
        if (!_uiState.value.isSettingsOpen) {
            dismissScreenFlash()
        }
        _uiState.update {
            val opening = !it.isSettingsOpen
            it.copy(
                isSettingsOpen = opening,
                activeCameraPanel = if (opening) com.example.model.ActiveCameraPanel.NONE else it.activeCameraPanel,
                isFilterSelectorOpen = if (opening) false else it.isFilterSelectorOpen,
                isQuickSettingsOpen = if (opening) false else it.isQuickSettingsOpen,
                isVideoSettingsPanelOpen = if (opening) false else it.isVideoSettingsPanelOpen,
                activeProTab = if (opening) com.example.model.ProControlTab.NONE else it.activeProTab,
                activeProAssistPopover = if (opening) com.example.model.ProAssistPopover.NONE else it.activeProAssistPopover
            )
        }
    }

    fun closeSettings() {
        _uiState.update { it.copy(isSettingsOpen = false) }
    }

    fun onShutterTrigger(mediaCaptureManager: MediaCaptureManager) {
        if (_uiState.value.isMoreDrawerExpanded) {
            _uiState.update { it.copy(isMoreDrawerExpanded = false) }
        }
        val state = _uiState.value
        val currentMode = state.cameraMode
        val usesCaptureTimer = currentMode == CameraMode.PHOTO ||
            currentMode == CameraMode.PORTRAIT ||
            currentMode == CameraMode.NIGHT ||
            currentMode == CameraMode.PRO ||
            currentMode == CameraMode.DUAL_PHOTO ||
            currentMode == CameraMode.SPOT_COLOR_PHOTO

        if (usesCaptureTimer) {
            val timer = state.selectedTimer
            val timerSeconds = timer.effectiveSeconds(state.customTimerSeconds)
            if (timer != CaptureTimer.OFF && timerSeconds > 0) {
                startCountdownCapture(timerSeconds, mediaCaptureManager)
                return
            }
        }

        val captureContext = com.example.mode.CameraCaptureContext(
            mediaCaptureManager = mediaCaptureManager,
            uiState = _uiState.value
        )
        modeRegistry.getController(currentMode).onShutterClick(captureContext)
    }

    fun onShutterPress(mediaCaptureManager: MediaCaptureManager) {
        if (_uiState.value.isMoreDrawerExpanded) {
            _uiState.update { it.copy(isMoreDrawerExpanded = false) }
        }
        val captureContext = com.example.mode.CameraCaptureContext(
            mediaCaptureManager = mediaCaptureManager,
            uiState = _uiState.value
        )
        modeRegistry.getController(_uiState.value.cameraMode).onShutterPress(captureContext)
    }

    fun onShutterRelease() {
        modeRegistry.getController(_uiState.value.cameraMode).onShutterRelease()
    }

    fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        dismissScreenFlash()
        _uiState.update { it.copy(countdownSecondsLeft = null) }
    }

    private fun startCountdownCapture(seconds: Int, mediaCaptureManager: MediaCaptureManager) {
        cancelCountdown()
        countdownJob = viewModelScope.launch {
            for (s in seconds downTo 1) {
                _uiState.update { it.copy(countdownSecondsLeft = s) }
                if (_uiState.value.isShutterSoundEnabled) {
                    try {
                        if (mediaSound == null) mediaSound = MediaActionSound()
                        mediaSound?.play(MediaActionSound.FOCUS_COMPLETE)
                    } catch (_: Exception) {}
                }
                delay(1000)
            }
            _uiState.update { it.copy(countdownSecondsLeft = null) }
            val captureContext = com.example.mode.CameraCaptureContext(
                mediaCaptureManager = mediaCaptureManager,
                uiState = _uiState.value
            )
            modeRegistry.getController(_uiState.value.cameraMode).onShutterClick(captureContext)
        }
    }

    private fun dispatchPhotoCapture(mediaCaptureManager: MediaCaptureManager) {
        if (_uiState.value.isCapturing || _uiState.value.isNightCapturing || _uiState.value.isRecordingVideo) return

        // Portrait Mode always routes through CameraX still capture + Portrait bokeh pipeline
        if (_uiState.value.cameraMode == CameraMode.PORTRAIT) {
            capturePhoto(mediaCaptureManager)
            return
        }

        // Night Mode routes through Hybrid Night Pipeline (ExtensionMode.NIGHT or Multi-Frame Stack)
        if (_uiState.value.cameraMode == CameraMode.NIGHT) {
            captureNightPhoto(mediaCaptureManager)
            return
        }

        val isUhrRequested = _uiState.value.photoResolution == PhotoResolution.ULTRA_RES
        val isRawRequested = _uiState.value.rawCaptureMode != com.example.model.RawCaptureMode.OFF
        val isProMode = _uiState.value.cameraMode == CameraMode.PRO
        val isFront = (_uiState.value.lensFacing == CameraSelector.LENS_FACING_FRONT)
        val cap = getActiveLensCapability(isFront)

        if (isProMode) {
            // Flush any pending throttled Pro dial change immediately before capture
            applyProSettingsToPreview(immediate = true)
        }

        if (cap != null) {
            val useUhrInPhoto = !isProMode && isUhrRequested && _uiState.value.isUhrSupportedOnCurrentLens
            val useRawOnLens = isRawRequested && _uiState.value.isRawSupportedOnCurrentLens
            if (useUhrInPhoto || useRawOnLens) {
                captureUltraHighResolutionPhoto(mediaCaptureManager, cap)
                return
            }
        }
        capturePhoto(mediaCaptureManager)
    }

    private fun captureNightPhoto(mediaCaptureManager: MediaCaptureManager) {
        val imageCapture = activeImageCapture
        if (imageCapture == null) {
            _uiState.update { it.copy(isCapturing = false, isNightCapturing = false, isShutterSpinnerVisible = false, userMessage = "Camera not ready yet") }
            return
        }
        if (_uiState.value.isCapturing || _uiState.value.isNightCapturing || _uiState.value.isRecordingVideo) return

        val holdSteadyText = appContext.getString(com.example.R.string.night_hold_steady)
        val processingText = appContext.getString(com.example.R.string.night_processing)
        val snapshot = _uiState.value
        val isFront = snapshot.lensFacing == CameraSelector.LENS_FACING_FRONT

        syncImageCaptureFlashMode(imageCapture)

        if (snapshot.isNightExtensionSupported) {
            _uiState.update {
                it.copy(
                    isCapturing = true,
                    isNightCapturing = true,
                    isShutterSpinnerVisible = false,
                    nightCaptureProgress = 0.04f,
                    nightCaptureStatusText = holdSteadyText
                )
            }

            nightCaptureJob?.cancel()

            mediaCaptureManager.capturePhoto(
                imageCapture = imageCapture,
                aspectRatio = snapshot.aspectRatio,
                fullScreenAspectRatio = snapshot.fullScreenAspectRatio,
                filter = snapshot.selectedFilter,
                isFrontCamera = isFront,
                mirrorSelfie = snapshot.isSelfieMirrorEnabled,
                watermarkConfig = snapshot.watermarkConfig,
                isSaveLocation = snapshot.isSaveLocationEnabled,
                activeFocalLengthMm = snapshot.activeFocalLengthMm,
                privateOriginalStorage = privateOriginalStorage,
                retainCleanOriginal = snapshot.isPostCaptureWatermarkEditingEnabled,
                watermarkCacheLimitBytes = snapshot.watermarkCacheLimit.limitBytes,
                onEvictionNotice = { eviction -> handlePrivateStorageEvictionNotice(eviction) },
                onCaptureStarted = {
                    triggerHeavyClickHaptic()
                    if (_uiState.value.isShutterSoundEnabled) {
                        try {
                            if (mediaSound == null) mediaSound = MediaActionSound()
                            mediaSound?.play(MediaActionSound.SHUTTER_CLICK)
                        } catch (_: Exception) {}
                    }
                    _uiState.update {
                        it.copy(
                            shutterFlashTrigger = System.currentTimeMillis()
                        )
                    }
                },
                onCaptureProcessProgressed = { pct ->
                    val frac = (pct / 100f).coerceIn(0.04f, 1f)
                    _uiState.update { cur ->
                        if (!cur.isNightCapturing) cur else cur.copy(
                            nightCaptureProgress = frac,
                            nightCaptureStatusText = if (frac >= 0.85f) processingText else holdSteadyText
                        )
                    }
                },
                onShutterReady = {
                    nightCaptureJob?.cancel()
                    _uiState.update {
                        it.copy(
                            isCapturing = false,
                            isNightCapturing = false,
                            isShutterSpinnerVisible = false,
                            nightCaptureProgress = 0f,
                            nightCaptureStatusText = ""
                        )
                    }
                },
                onPhotoSaved = { uri, width, height, bytes ->
                    nightCaptureJob?.cancel()
                    dismissScreenFlash()
                    val cap = getActiveLensCapability(isFront)
                    val actualSize = if (width > 0 && height > 0) {
                        android.util.Size(width, height)
                    } else {
                        _uiState.value.actualConfiguredResolution ?: android.util.Size(0, 0)
                    }
                    val actualMp = (actualSize.width.toDouble() * actualSize.height.toDouble()) / 1_000_000.0
                    if (cap != null) {
                        capabilityDetector.recordResolutionCapture(
                            cameraId = cap.cameraId,
                            lensFacing = if (isFront) "FRONT" else "BACK",
                            requestedResolution = _uiState.value.photoResolution,
                            targetDimensions = _uiState.value.targetCaptureSize,
                            actualDimensions = actualSize,
                            fileSizeBytes = bytes,
                            captureEngine = "CameraX ExtensionMode.NIGHT",
                            isFallback = false
                        )
                    }
                    lastConfirmedThumbUri = uri
                    _instantThumbnailBitmap.value = null
                    _uiState.update { cur ->
                        cur.copy(
                            isCapturing = false,
                            isNightCapturing = false,
                            isShutterSpinnerVisible = false,
                            nightCaptureProgress = 0f,
                            nightCaptureStatusText = "",
                            lastCapturedUri = uri,
                            thumbnailSaveConfirmTrigger = System.currentTimeMillis()
                        )
                    }
                    refreshPrivateStorageStats()
                    scheduleGalleryRefresh(mediaCaptureManager, actualSize, actualMp)
                },
                onError = { exc ->
                    nightCaptureJob?.cancel()
                    dismissScreenFlash()
                    _uiState.update { cur ->
                        cur.copy(
                            isCapturing = false,
                            isNightCapturing = false,
                            isShutterSpinnerVisible = false,
                            nightCaptureProgress = 0f,
                            nightCaptureStatusText = "",
                            userMessage = "Night capture failed: ${exc.localizedMessage ?: "Unknown error"}"
                        )
                    }
                }
            )
            return
        }

        // Fallback: Custom Multi-Frame Burst Stacking Pipeline (App-scoped NonCancellable)
        _uiState.update {
            it.copy(
                isCapturing = true,
                isNightCapturing = true,
                isShutterSpinnerVisible = false,
                nightCaptureProgress = 0.04f,
                nightCaptureStatusText = holdSteadyText
            )
        }

        nightCaptureJob?.cancel()
        nightCaptureJob = com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave("night_burst") {
            try {
                val saveResult = nightPipelineManager.captureAndStackNightBurst(
                    imageCapture = imageCapture,
                    cameraControl = activeCameraControl,
                    cameraInfo = activeCameraInfo,
                    exposureMode = snapshot.nightExposureMode,
                    aspectRatio = snapshot.aspectRatio,
                    fullScreenAspectRatio = snapshot.fullScreenAspectRatio,
                    filter = snapshot.selectedFilter,
                    isFrontCamera = isFront,
                    mirrorSelfie = snapshot.isSelfieMirrorEnabled,
                    watermarkConfig = snapshot.watermarkConfig,
                    isSaveLocation = snapshot.isSaveLocationEnabled,
                    activeFocalLengthMm = snapshot.activeFocalLengthMm,
                    privateOriginalStorage = privateOriginalStorage,
                    retainCleanOriginal = snapshot.isPostCaptureWatermarkEditingEnabled,
                    watermarkCacheLimitBytes = snapshot.watermarkCacheLimit.limitBytes,
                    onEvictionNotice = { eviction -> handlePrivateStorageEvictionNotice(eviction) },
                    onBurstShutterTick = {
                        if (_uiState.value.isShutterSoundEnabled) {
                            try {
                                if (mediaSound == null) mediaSound = MediaActionSound()
                                mediaSound?.play(MediaActionSound.SHUTTER_CLICK)
                            } catch (_: Exception) {}
                        }
                        _uiState.update { it.copy(shutterFlashTrigger = System.currentTimeMillis()) }
                    },
                    onFrameAcquisitionComplete = {
                        _uiState.update { cur ->
                            if (!cur.isNightCapturing) cur else cur.copy(
                                nightCaptureStatusText = processingText
                            )
                        }
                    },
                    onProgress = { progress, isProcessingStage ->
                        _uiState.update {
                            if (!it.isNightCapturing) it else {
                                it.copy(
                                    nightCaptureProgress = progress.coerceIn(0f, 1f),
                                    nightCaptureStatusText = if (isProcessingStage) processingText else holdSteadyText
                                )
                            }
                        }
                    }
                )

                dismissScreenFlash()
                val actualSize = android.util.Size(saveResult.width, saveResult.height)
                val actualMp = (saveResult.width.toDouble() * saveResult.height.toDouble()) / 1_000_000.0
                val cap = getActiveLensCapability(isFront)
                if (cap != null) {
                    capabilityDetector.recordResolutionCapture(
                        cameraId = cap.cameraId,
                        lensFacing = if (isFront) "FRONT" else "BACK",
                        requestedResolution = _uiState.value.photoResolution,
                        targetDimensions = _uiState.value.targetCaptureSize,
                        actualDimensions = actualSize,
                        fileSizeBytes = saveResult.sizeBytes,
                        captureEngine = "Multi-Frame Night Stack (${saveResult.frameCount} frames)",
                        isFallback = false
                    )
                }

                withContext(Dispatchers.Main) {
                    lastConfirmedThumbUri = saveResult.uri
                    _instantThumbnailBitmap.value = null
                    _uiState.update { cur ->
                        cur.copy(
                            isCapturing = false,
                            isNightCapturing = false,
                            isShutterSpinnerVisible = false,
                            nightCaptureProgress = 0f,
                            nightCaptureStatusText = "",
                            lastCapturedUri = saveResult.uri,
                            thumbnailSaveConfirmTrigger = System.currentTimeMillis()
                        )
                    }
                    refreshPrivateStorageStats()
                    scheduleGalleryRefresh(mediaCaptureManager, actualSize, actualMp)
                }
            } catch (t: Throwable) {
                dismissScreenFlash()
                withContext(Dispatchers.Main) {
                    _uiState.update { cur ->
                        cur.copy(
                            isCapturing = false,
                            isNightCapturing = false,
                            isShutterSpinnerVisible = false,
                            nightCaptureProgress = 0f,
                            nightCaptureStatusText = "",
                            userMessage = "Night capture failed: ${t.localizedMessage ?: "Unknown error"}"
                        )
                    }
                }
            }
        }
    }

    private fun captureUltraHighResolutionPhoto(
        mediaCaptureManager: MediaCaptureManager,
        cap: com.example.data.CameraSensorCapability
    ) {
        if (_uiState.value.isCapturing || _uiState.value.isRecordingVideo) return

        val isUhrMode = _uiState.value.photoResolution == PhotoResolution.ULTRA_RES && _uiState.value.isUhrSupportedOnCurrentLens
        val rawSize = if (isUhrMode) {
            cap.maxResolutionRawSizes.firstOrNull() ?: cap.standardRawSizes.firstOrNull()
        } else {
            cap.standardRawSizes.firstOrNull() ?: cap.maxResolutionRawSizes.firstOrNull()
        }
        val targetSize = _uiState.value.targetCaptureSize?.takeIf { it.width > 0 && it.height > 0 }
            ?: cap.recommendedUhrSize
            ?: cap.highestGenuineJpegSize.takeIf { it.width > 0 && it.height > 0 }
            ?: cap.standardJpegSizes.firstOrNull()
            ?: if (_uiState.value.rawCaptureMode == RawCaptureMode.DNG_ONLY) rawSize else null

        if (targetSize == null) {
            _uiState.update {
                it.copy(
                    isCapturing = false,
                    isShutterSpinnerVisible = false,
                    userMessage = "No valid capture resolution available on this sensor"
                )
            }
            return
        }

        // Atomically reserve capture slot before unbind/Camera2 open to prevent double-tap races
        val isProModeCapture = _uiState.value.cameraMode == CameraMode.PRO
        val isHdrPhotoCapture = _uiState.value.cameraMode == CameraMode.PHOTO && _uiState.value.isHdrEnabled
        val applySoftwareHdrToneMap = isHdrPhotoCapture && !isHdrHardwareExtensionActive
        _uiState.update { it.copy(isCapturing = true, isShutterSpinnerVisible = !isProModeCapture) }
        triggerHapticFeedback()

        if (_uiState.value.isShutterSoundEnabled) {
            try {
                if (mediaSound == null) mediaSound = MediaActionSound()
                mediaSound?.play(MediaActionSound.SHUTTER_CLICK)
            } catch (_: Exception) {}
        }

        val isFront = (_uiState.value.lensFacing == CameraSelector.LENS_FACING_FRONT)
        val oemAdapter = oemRegistry.resolveActiveAdapter(appContext, _uiState.value.oemEnhancementMode)
        val currentProSettings = if (_uiState.value.cameraMode == CameraMode.PRO) _uiState.value.proSettings else null
        val boundCamInfo = activeCameraInfo
        val provider = activeCameraProvider
        activeCamera = null
        activeCameraControl = null
        activeCameraInfo = null
        activeImageCapture = null
        activeVideoCapture = null

        // Cleanly unbind CameraX session and wait for CameraDevice closure so Camera2 does not
        // preempt CameraX while it is still in CLOSING state (avoids ERROR_CAMERA_IN_USE & stopRepeating failures)
        try {
            provider?.unbindAll()
        } catch (_: Exception) {}

        val hasReboundViewfinder = java.util.concurrent.atomic.AtomicBoolean(false)
        fun triggerViewfinderRebindOnce(clearCapturing: Boolean) {
            if (hasReboundViewfinder.compareAndSet(false, true)) {
                _uiState.update {
                    it.copy(
                        isCapturing = if (clearCapturing) false else it.isCapturing,
                        isShutterSpinnerVisible = if (clearCapturing) false else it.isShutterSpinnerVisible,
                        viewfinderRebindKey = it.viewfinderRebindKey + 1
                    )
                }
            }
        }

        val useScreenFlash = shouldUseScreenFlashForCapture()

        com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave("uhr_launch") {
            if (useScreenFlash) {
                _uiState.update { it.copy(isScreenFlashOverlayVisible = true) }
                delay(260L)
            }
            if (boundCamInfo != null) {
                awaitCameraInfoClosed(boundCamInfo)
            }
            withContext(Dispatchers.Main) {
                ultraResCaptureManager.captureUltraHighResolution(
                    cameraId = cap.cameraId,
                    targetSize = targetSize,
                    rawSize = rawSize,
                    rawMode = _uiState.value.rawCaptureMode,
                    filter = _uiState.value.selectedFilter,
                    mirrorSelfie = _uiState.value.isSelfieMirrorEnabled && isFront,
                    watermarkConfig = _uiState.value.watermarkConfig,
                    oemAdapter = oemAdapter,
                    isHdrEnabled = isHdrPhotoCapture,
                    applySoftwareHdrToneMapping = applySoftwareHdrToneMap,
                    proSettings = currentProSettings,
                    defaultAutoIso = lastAutoIso,
                    defaultAutoShutterNanos = lastAutoExposureTimeNs,
                    defaultColorTransform = lastAutoColorTransform,
                    isSaveLocation = _uiState.value.isSaveLocationEnabled,
                    targetRotation = currentTargetRotation,
                    activeFocalLengthMm = _uiState.value.activeFocalLengthMm,
                    privateOriginalStorage = privateOriginalStorage,
                    retainCleanOriginal = _uiState.value.isPostCaptureWatermarkEditingEnabled,
                    watermarkCacheLimitBytes = _uiState.value.watermarkCacheLimit.limitBytes,
                    aspectRatio = _uiState.value.aspectRatio,
                    fullScreenAspectRatio = _uiState.value.fullScreenAspectRatio,
                    onEvictionNotice = { eviction -> handlePrivateStorageEvictionNotice(eviction) },
                    onCaptureStarted = {
                        triggerHeavyClickHaptic()
                        if (_uiState.value.isShutterSoundEnabled) {
                            try {
                                if (mediaSound == null) mediaSound = MediaActionSound()
                                mediaSound?.play(MediaActionSound.SHUTTER_CLICK)
                            } catch (_: Exception) {}
                        }
                        _uiState.update {
                            it.copy(
                                isCapturing = true,
                                shutterFlashTrigger = System.currentTimeMillis()
                            )
                        }
                    },
                    onShutterReady = {
                        dismissScreenFlash()
                        // Sensor closed and released! Rebind viewfinder cleanly and unblock shutter
                        triggerViewfinderRebindOnce(clearCapturing = true)
                    },
                    onSuccess = { mainUri, rawUri ->
                        dismissScreenFlash()
                        val (actualW, actualH, actualBytes) = mediaCaptureManager.getMediaDimensionsAndSize(mainUri)
                        val actualSize = if (actualW > 0 && actualH > 0) android.util.Size(actualW, actualH) else targetSize
                        val actualMp = (actualSize.width.toDouble() * actualSize.height.toDouble()) / 1_000_000.0
                        val isFallback = targetSize.width != actualSize.width || targetSize.height != actualSize.height

                        capabilityDetector.recordResolutionCapture(
                            cameraId = cap.cameraId,
                            lensFacing = if (isFront) "FRONT" else "BACK",
                            requestedResolution = _uiState.value.photoResolution,
                            targetDimensions = targetSize,
                            actualDimensions = actualSize,
                            fileSizeBytes = actualBytes,
                            captureEngine = "Camera2 High-Res Stall / UHR",
                            isFallback = isFallback
                        )
                        capabilityDetector.recordCaptureTestResult(
                            cameraId = cap.cameraId,
                            isSuccess = true,
                            details = "Verified capture: ${actualSize.width} × ${actualSize.height} (${String.format(java.util.Locale.US, "%.1f", actualMp)} MP)" + if (rawUri != null) " + RAW DNG" else ""
                        )

                        lastConfirmedThumbUri = mainUri
                        _instantThumbnailBitmap.value = null
                        _uiState.update { cur ->
                            cur.copy(
                                isCapturing = false,
                                isShutterSpinnerVisible = false,
                                lastCapturedUri = mainUri,
                                thumbnailSaveConfirmTrigger = System.currentTimeMillis()
                            )
                        }
                        refreshPrivateStorageStats()
                        scheduleGalleryRefresh(mediaCaptureManager, actualSize, actualMp, rawUri)
                    },
                    onError = { errorMsg ->
                        dismissScreenFlash()
                        capabilityDetector.recordCaptureTestResult(
                            cameraId = cap.cameraId,
                            isSuccess = false,
                            details = errorMsg
                        )
                        android.util.Log.w("CameraViewModel", "Capture error: $errorMsg")
                        val shouldRebind = hasReboundViewfinder.compareAndSet(false, true)
                        _uiState.update { cur ->
                            cur.copy(
                                isCapturing = false,
                                isShutterSpinnerVisible = false,
                                userMessage = "Capture error: $errorMsg",
                                viewfinderRebindKey = if (shouldRebind) cur.viewfinderRebindKey + 1 else cur.viewfinderRebindKey
                            )
                        }
                    }
                )
            }
        }
    }

    private suspend fun awaitCameraInfoClosed(cameraInfo: CameraInfo) {
        com.example.ui.components.awaitCameraStateClosed(cameraInfo.cameraState, timeoutMs = 750L)
    }

    fun capturePhoto(mediaCaptureManager: MediaCaptureManager) {
        val imageCapture = activeImageCapture
        if (imageCapture == null) {
            _uiState.update { it.copy(isCapturing = false, isShutterSpinnerVisible = false, userMessage = "Camera not ready yet") }
            return
        }
        if (_uiState.value.isCapturing || _uiState.value.isRecordingVideo) return

        val snapshot = _uiState.value
        val targetAspectRatio = snapshot.aspectRatio
        val fullScreenAspectRatio = snapshot.fullScreenAspectRatio
        val currentFilter = snapshot.selectedFilter
        val isFront = (snapshot.lensFacing == CameraSelector.LENS_FACING_FRONT)
        val mirrorSelfie = snapshot.isSelfieMirrorEnabled
        val watermarkConfig = snapshot.watermarkConfig
        val isSaveLocation = snapshot.isSaveLocationEnabled

        val isPortraitMode = snapshot.cameraMode == CameraMode.PORTRAIT
        val isOemBokeh = isPortraitMode && isOemBokehExtensionActive
        val portraitBlur = snapshot.portraitBlurIntensity
        val portraitFocus = snapshot.portraitFocusPointNormalized
        val portraitCap = if (isPortraitMode && !isOemBokeh) getActiveLensCapability(isFront) else null
        val hwDepthProvider: (() -> com.example.portrait.HardwareDepthFrame?)? =
            if (isPortraitMode && !isOemBokeh && portraitCap != null && portraitCap.isDepthOutputSupported && portraitCap.depth16Sizes.isNotEmpty()) {
                {
                    captureHardwareDepthWithTemporaryUnbind(
                        cap = portraitCap,
                        targetRotation = currentTargetRotation,
                        mirrorHorizontal = isFront && mirrorSelfie
                    )
                }
            } else {
                null
            }

        val isProMode = snapshot.cameraMode == CameraMode.PRO
        val isHdrPhotoCapture = snapshot.cameraMode == CameraMode.PHOTO && snapshot.isHdrEnabled
        val applySoftwareHdrToneMap = isHdrPhotoCapture && !isHdrHardwareExtensionActive
        val isStandardFastMode = (isProMode || snapshot.capturePriority == CapturePriority.LATENCY) &&
            snapshot.cameraMode != CameraMode.NIGHT &&
            (isProMode || snapshot.photoResolution != PhotoResolution.ULTRA_RES) &&
            hwDepthProvider == null
        val showSpinnerForShot = !isStandardFastMode
        val token = captureTokenCounter.incrementAndGet()

        // Reserve capture slot briefly; Standard and Pro modes never show a HI-RES spinner wheel
        _uiState.update {
            it.copy(
                isCapturing = true,
                isShutterSpinnerVisible = showSpinnerForShot
            )
        }

        // Ensure ImageCapture carries latest hardware or Screen Flash mode before capture begins
        syncImageCaptureFlashMode(imageCapture)
        if (isProMode) {
            applyProSettingsToPreview(immediate = true)
        }

        // Software HDR fallback: prefer OpenCV 3-frame bracketed exposure fusion (AlignMTB + MergeMertens)
        // whenever hardware ExtensionMode.HDR is unavailable and the active lens supports EV bracketing.
        val bracketIndices = if (applySoftwareHdrToneMap && !isPortraitMode && !isProMode && hwDepthProvider == null) {
            val ctrl = activeCameraControl
            val info = activeCameraInfo
            if (ctrl != null && info != null && com.example.mode.OpenCvRuntime.ensureInitialized()) {
                com.example.util.OpenCvHdrFusionPipeline.resolveBracketIndices(info)
            } else {
                null
            }
        } else {
            null
        }
        if (bracketIndices != null && activeCameraControl != null && activeCameraInfo != null) {
            val hdrControl = activeCameraControl!!
            val hdrInfo = activeCameraInfo!!
            _uiState.update { cur ->
                if (captureTokenCounter.get() == token) {
                    cur.copy(
                        isHdrCapturing = true,
                        hdrCaptureProgress = 0.06f,
                        isShutterSpinnerVisible = false
                    )
                } else {
                    cur
                }
            }
            com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave("hdr_bracket_fusion") {
                try {
                    val hdrResult = com.example.util.OpenCvHdrFusionPipeline.captureAndSaveBracketedHdr(
                        appContext = appContext,
                        imageCapture = imageCapture,
                        cameraControl = hdrControl,
                        cameraInfo = hdrInfo,
                        bracket = bracketIndices,
                        aspectRatio = targetAspectRatio,
                        fullScreenAspectRatio = fullScreenAspectRatio,
                        filter = currentFilter,
                        isFrontCamera = isFront,
                        mirrorSelfie = mirrorSelfie,
                        watermarkConfig = watermarkConfig,
                        isSaveLocation = isSaveLocation,
                        activeFocalLengthMm = snapshot.activeFocalLengthMm,
                        privateOriginalStorage = privateOriginalStorage,
                        retainCleanOriginal = snapshot.isPostCaptureWatermarkEditingEnabled,
                        watermarkCacheLimitBytes = snapshot.watermarkCacheLimit.limitBytes,
                        onEvictionNotice = { eviction -> handlePrivateStorageEvictionNotice(eviction) },
                        onCaptureStarted = {
                            triggerHeavyClickHaptic()
                            if (_uiState.value.isShutterSoundEnabled) {
                                try {
                                    if (mediaSound == null) mediaSound = MediaActionSound()
                                    mediaSound?.play(MediaActionSound.SHUTTER_CLICK)
                                } catch (_: Exception) {}
                            }
                            _uiState.update { it.copy(shutterFlashTrigger = System.currentTimeMillis()) }
                        },
                        onBracketProgress = { captured, total, isProcessingStage ->
                            _uiState.update { cur ->
                                if (captureTokenCounter.get() != token) {
                                    cur
                                } else if (isProcessingStage) {
                                    cur.copy(hdrCaptureProgress = 1f)
                                } else {
                                    val denom = total.coerceAtLeast(1).toFloat()
                                    val frac = (0.06f + (captured.toFloat() / denom) * 0.94f).coerceIn(0.06f, 1f)
                                    cur.copy(
                                        isHdrCapturing = true,
                                        hdrCaptureProgress = frac,
                                        isShutterSpinnerVisible = false
                                    )
                                }
                            }
                        },
                        onShutterReady = {
                            _uiState.update { cur ->
                                if (captureTokenCounter.get() == token) {
                                    cur.copy(
                                        isCapturing = false,
                                        isHdrCapturing = false,
                                        hdrCaptureProgress = 0f,
                                        isShutterSpinnerVisible = false
                                    )
                                } else {
                                    cur
                                }
                            }
                        }
                    )

                    dismissScreenFlash()
                    val cap = getActiveLensCapability(isFront)
                    val targetSize = _uiState.value.targetCaptureSize?.takeIf { it.width > 0 && it.height > 0 }
                    val actualSize = android.util.Size(hdrResult.width, hdrResult.height)
                    val actualMp = (actualSize.width.toDouble() * actualSize.height.toDouble()) / 1_000_000.0
                    if (cap != null) {
                        val engineLabel = if (hdrResult.usedMultiFrameFusion) {
                            "OpenCV HDR Fusion (${hdrResult.bracketFrameCount}F AlignMTB+Mertens)"
                        } else {
                            "Software HDR Fallback (Single Frame)"
                        }
                        capabilityDetector.recordResolutionCapture(
                            cameraId = cap.cameraId,
                            lensFacing = if (isFront) "FRONT" else "BACK",
                            requestedResolution = _uiState.value.photoResolution,
                            targetDimensions = targetSize,
                            actualDimensions = actualSize,
                            fileSizeBytes = hdrResult.sizeBytes,
                            captureEngine = engineLabel,
                            isFallback = !hdrResult.usedMultiFrameFusion
                        )
                    }

                    val quickItem = MediaItem(
                        id = hdrResult.uri.lastPathSegment?.toLongOrNull() ?: System.currentTimeMillis(),
                        uri = hdrResult.uri,
                        isVideo = false,
                        displayName = hdrResult.displayName,
                        dateAdded = System.currentTimeMillis() / 1000L,
                        mimeType = "image/jpeg",
                        sizeBytes = hdrResult.sizeBytes,
                        width = actualSize.width,
                        height = actualSize.height
                    )

                    withContext(Dispatchers.Main) {
                        lastConfirmedThumbUri = hdrResult.uri
                        _instantThumbnailBitmap.value = null
                        _uiState.update { cur ->
                            val canClearLock = captureTokenCounter.get() == token
                            val updatedGallery = if (cur.galleryItems.any { it.uri == hdrResult.uri }) {
                                cur.galleryItems
                            } else {
                                listOf(quickItem) + cur.galleryItems
                            }
                            cur.copy(
                                isCapturing = if (canClearLock) false else cur.isCapturing,
                                isHdrCapturing = if (canClearLock) false else cur.isHdrCapturing,
                                hdrCaptureProgress = if (canClearLock) 0f else cur.hdrCaptureProgress,
                                isShutterSpinnerVisible = if (canClearLock) false else cur.isShutterSpinnerVisible,
                                lastCapturedUri = hdrResult.uri,
                                latestMediaItem = quickItem,
                                galleryItems = updatedGallery,
                                thumbnailSaveConfirmTrigger = System.currentTimeMillis()
                            )
                        }
                        refreshPrivateStorageStats()
                        scheduleGalleryRefresh(mediaCaptureManager, actualSize, actualMp)
                    }
                } catch (t: Throwable) {
                    dismissScreenFlash()
                    withContext(Dispatchers.Main) {
                        _uiState.update { cur ->
                            val canClearLock = captureTokenCounter.get() == token
                            cur.copy(
                                isCapturing = if (canClearLock) false else cur.isCapturing,
                                isHdrCapturing = if (canClearLock) false else cur.isHdrCapturing,
                                hdrCaptureProgress = if (canClearLock) 0f else cur.hdrCaptureProgress,
                                isShutterSpinnerVisible = if (canClearLock) false else cur.isShutterSpinnerVisible,
                                userMessage = "HDR capture failed: ${t.localizedMessage ?: "Unknown error"}"
                            )
                        }
                    }
                }
            }
            return
        }

        var captureStartedCounted = false

        mediaCaptureManager.capturePhoto(
            imageCapture = imageCapture,
            aspectRatio = targetAspectRatio,
            fullScreenAspectRatio = fullScreenAspectRatio,
            filter = currentFilter,
            isFrontCamera = isFront,
            mirrorSelfie = mirrorSelfie,
            watermarkConfig = watermarkConfig,
            isSaveLocation = isSaveLocation,
            activeFocalLengthMm = snapshot.activeFocalLengthMm,
            privateOriginalStorage = privateOriginalStorage,
            retainCleanOriginal = snapshot.isPostCaptureWatermarkEditingEnabled,
            watermarkCacheLimitBytes = snapshot.watermarkCacheLimit.limitBytes,
            onEvictionNotice = { eviction -> handlePrivateStorageEvictionNotice(eviction) },
            isPortraitMode = isPortraitMode,
            portraitBlurIntensity = portraitBlur,
            portraitFocusX = portraitFocus?.x,
            portraitFocusY = portraitFocus?.y,
            portraitDepthFrameProvider = hwDepthProvider,
            portraitSidecarStorage = if (isPortraitMode) portraitSidecarStorage else null,
            portraitPipelineManager = if (isPortraitMode) portraitPipelineManager else null,
            isPortraitOemBokehCapture = isOemBokeh,
            isHdrActive = isHdrPhotoCapture,
            applySoftwareHdrToneMapping = applySoftwareHdrToneMap,
            filenamePrefix = if (isPortraitMode) "StuDO_PORTRAIT_" else "StuDO_",
            onPortraitProcessed = { source, subjectCount, captureTier ->
                _uiState.update {
                    it.copy(
                        portraitDepthSource = source,
                        portraitSubjectCount = subjectCount,
                        isPortraitSubjectDetected = subjectCount > 0,
                        portraitCaptureTier = captureTier,
                        portraitSidecarRevision = it.portraitSidecarRevision + 1L
                    )
                }
            },
            onCaptureStarted = {
                captureStartedCounted = true
                // Instant (<16ms) shutter curtain flash & mechanical haptic only (no unsaved thumbnail pop)
                triggerHeavyClickHaptic()
                if (_uiState.value.isShutterSoundEnabled) {
                    try {
                        if (mediaSound == null) mediaSound = MediaActionSound()
                        mediaSound?.play(MediaActionSound.SHUTTER_CLICK)
                    } catch (_: Exception) {}
                }
                val unlockImmediately = (hwDepthProvider == null)
                _uiState.update {
                    it.copy(
                        isCapturing = if (unlockImmediately) false else true,
                        isShutterSpinnerVisible = if (unlockImmediately) false else showSpinnerForShot,
                        shutterFlashTrigger = System.currentTimeMillis()
                    )
                }
            },
            onShutterReady = {
                if (hwDepthProvider != null || !captureStartedCounted) {
                    _uiState.update { cur ->
                        if (captureTokenCounter.get() == token) {
                            cur.copy(isCapturing = false, isShutterSpinnerVisible = false)
                        } else {
                            cur
                        }
                    }
                }
            },
            onPhotoSaved = { uri, width, height, bytes ->
                dismissScreenFlash()
                val isFrontLens = (_uiState.value.lensFacing == CameraSelector.LENS_FACING_FRONT)
                val cap = getActiveLensCapability(isFrontLens)
                val targetSize = _uiState.value.targetCaptureSize?.takeIf { it.width > 0 && it.height > 0 }
                val actualSize = if (width > 0 && height > 0) android.util.Size(width, height) else (targetSize ?: _uiState.value.actualConfiguredResolution ?: android.util.Size(0, 0))
                val isFallback = targetSize != null && actualSize.width > 0 && (targetSize.width != actualSize.width || targetSize.height != actualSize.height)
                val actualMp = (actualSize.width.toDouble() * actualSize.height.toDouble()) / 1_000_000.0

                if (cap != null) {
                    capabilityDetector.recordResolutionCapture(
                        cameraId = cap.cameraId,
                        lensFacing = if (isFrontLens) "FRONT" else "BACK",
                        requestedResolution = _uiState.value.photoResolution,
                        targetDimensions = targetSize,
                        actualDimensions = actualSize,
                        fileSizeBytes = bytes,
                        captureEngine = if (isPortraitMode) "CameraX Portrait" else "CameraX ImageCapture",
                        isFallback = isFallback
                    )
                }

                val quickItem = MediaItem(
                    id = uri.lastPathSegment?.toLongOrNull() ?: System.currentTimeMillis(),
                    uri = uri,
                    isVideo = false,
                    displayName = com.example.util.HdrToneMapper.buildHdrPhotoDisplayName(
                        prefix = if (isPortraitMode) "StuDO_PORTRAIT_" else "StuDO_",
                        timeStamp = System.currentTimeMillis().toString(),
                        isHdrActive = isHdrPhotoCapture
                    ),
                    dateAdded = System.currentTimeMillis() / 1000L,
                    mimeType = "image/jpeg",
                    sizeBytes = bytes,
                    width = actualSize.width,
                    height = actualSize.height
                )

                lastConfirmedThumbUri = uri
                _instantThumbnailBitmap.value = null
                _uiState.update { cur ->
                    val canClearLock = captureTokenCounter.get() == token
                    val updatedGallery = if (cur.galleryItems.any { it.uri == uri }) {
                        cur.galleryItems
                    } else {
                        listOf(quickItem) + cur.galleryItems
                    }
                    cur.copy(
                        isCapturing = if (canClearLock) false else cur.isCapturing,
                        isShutterSpinnerVisible = if (canClearLock) false else cur.isShutterSpinnerVisible,
                        lastCapturedUri = uri,
                        latestMediaItem = quickItem,
                        galleryItems = updatedGallery,
                        thumbnailSaveConfirmTrigger = System.currentTimeMillis(),
                        portraitSidecarRevision = if (isPortraitMode) cur.portraitSidecarRevision + 1L else cur.portraitSidecarRevision
                    )
                }
                refreshPrivateStorageStats()
                scheduleGalleryRefresh(mediaCaptureManager, actualSize, actualMp)
            },
            onError = { exc ->
                dismissScreenFlash()
                _uiState.update { cur ->
                    val canClearLock = captureTokenCounter.get() == token
                    cur.copy(
                        isCapturing = if (canClearLock) false else cur.isCapturing,
                        isShutterSpinnerVisible = if (canClearLock) false else cur.isShutterSpinnerVisible,
                        userMessage = "Capture failed: ${exc.localizedMessage ?: "Unknown error"}"
                    )
                }
            }
        )
    }

    private fun captureSportsShot(
        mediaCaptureManager: MediaCaptureManager,
        isBurstFrame: Boolean,
        onStartedCallback: () -> Unit,
        onFinishedCallback: (Boolean) -> Unit
    ) {
        val imageCapture = activeImageCapture
        if (imageCapture == null) {
            onFinishedCallback(false)
            _uiState.update { it.copy(isCapturing = false, isShutterSpinnerVisible = false, userMessage = "Camera not ready yet") }
            return
        }
        val snapshot = _uiState.value
        val isFront = snapshot.lensFacing == CameraSelector.LENS_FACING_FRONT
        syncImageCaptureFlashMode(imageCapture)

        mediaCaptureManager.capturePhoto(
            imageCapture = imageCapture,
            aspectRatio = snapshot.aspectRatio,
            fullScreenAspectRatio = snapshot.fullScreenAspectRatio,
            filter = snapshot.selectedFilter,
            isFrontCamera = isFront,
            mirrorSelfie = snapshot.isSelfieMirrorEnabled,
            watermarkConfig = snapshot.watermarkConfig,
            isSaveLocation = snapshot.isSaveLocationEnabled,
            activeFocalLengthMm = snapshot.activeFocalLengthMm,
            privateOriginalStorage = privateOriginalStorage,
            retainCleanOriginal = snapshot.isPostCaptureWatermarkEditingEnabled,
            watermarkCacheLimitBytes = snapshot.watermarkCacheLimit.limitBytes,
            onEvictionNotice = { eviction -> handlePrivateStorageEvictionNotice(eviction) },
            onCaptureStarted = {
                onStartedCallback()
                _uiState.update {
                    it.copy(
                        shutterFlashTrigger = System.currentTimeMillis()
                    )
                }
            },
            onShutterReady = {
                // Unlock next burst frame as soon as hardware buffer is extracted from ImageCapture
                onFinishedCallback(true)
            },
            onPhotoSaved = { uri, width, height, bytes ->
                dismissScreenFlash()
                val actualSize = if (width > 0 && height > 0) {
                    android.util.Size(width, height)
                } else {
                    snapshot.targetCaptureSize ?: snapshot.actualConfiguredResolution ?: android.util.Size(0, 0)
                }
                val actualMp = (actualSize.width.toDouble() * actualSize.height.toDouble()) / 1_000_000.0
                val cap = getActiveLensCapability(isFront)
                if (cap != null && !isBurstFrame) {
                    capabilityDetector.recordResolutionCapture(
                        cameraId = cap.cameraId,
                        lensFacing = if (isFront) "FRONT" else "BACK",
                        requestedResolution = snapshot.photoResolution,
                        targetDimensions = snapshot.targetCaptureSize,
                        actualDimensions = actualSize,
                        fileSizeBytes = bytes,
                        captureEngine = "CameraX ZSL Sports",
                        isFallback = false
                    )
                }
                lastConfirmedThumbUri = uri
                _instantThumbnailBitmap.value = null
                _uiState.update { cur ->
                    cur.copy(
                        isCapturing = false,
                        isShutterSpinnerVisible = false,
                        lastCapturedUri = uri,
                        thumbnailSaveConfirmTrigger = System.currentTimeMillis()
                    )
                }
                refreshPrivateStorageStats()
                scheduleGalleryRefresh(mediaCaptureManager, actualSize, actualMp)
            },
            onError = { exc ->
                dismissScreenFlash()
                onFinishedCallback(false)
                _uiState.update { cur ->
                    cur.copy(
                        isCapturing = false,
                        isShutterSpinnerVisible = false,
                        userMessage = if (!isBurstFrame) {
                            "Capture failed: ${exc.localizedMessage ?: "Unknown error"}"
                        } else {
                            cur.userMessage
                        }
                    )
                }
            }
        )
    }

    private fun saveSportsSingleYuvFrame(
        mediaCaptureManager: MediaCaptureManager,
        snapshot: com.example.mode.YuvFrameSnapshot
    ) {
        val state = _uiState.value
        val captureLocation = mediaCaptureManager.getCaptureLocationOrNull(state.isSaveLocationEnabled)
        com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave("sports_single_yuv") {
            val saved = try {
                com.example.mode.SportsBurstProcessor.saveYuvSnapshotToMediaStore(
                    context = appContext,
                    snapshot = snapshot,
                    aspectRatio = state.aspectRatio,
                    fullScreenAspectRatio = state.fullScreenAspectRatio,
                    filter = state.selectedFilter,
                    mirrorSelfie = state.isSelfieMirrorEnabled,
                    watermarkConfig = state.watermarkConfig,
                    isSaveLocation = state.isSaveLocationEnabled,
                    captureLocation = captureLocation,
                    activeFocalLengthMm = state.activeFocalLengthMm,
                    filenamePrefix = "StuDO_SPORT_"
                )
            } finally {
                sportsFrameRingBuffer.release(snapshot)
            }
            if (saved != null) {
                saved.previewBitmap?.takeUnless { it.isRecycled }?.recycle()
                com.example.data.AppCaptureSaveCoordinator.notifyMediaCommitted(
                    uri = saved.uri,
                    isVideo = false,
                    displayName = "StuDO_SPORT_${System.currentTimeMillis()}.jpg",
                    width = saved.width,
                    height = saved.height,
                    sizeBytes = saved.sizeBytes
                )
            }
            withContext(Dispatchers.Main) {
                if (saved != null) {
                    val quickItem = MediaItem(
                        id = saved.uri.lastPathSegment?.toLongOrNull() ?: System.currentTimeMillis(),
                        uri = saved.uri,
                        isVideo = false,
                        displayName = "StuDO_SPORT_${System.currentTimeMillis()}.jpg",
                        dateAdded = System.currentTimeMillis() / 1000L,
                        mimeType = "image/jpeg",
                        sizeBytes = saved.sizeBytes,
                        width = saved.width,
                        height = saved.height
                    )
                    lastConfirmedThumbUri = saved.uri
                    _instantThumbnailBitmap.value = null
                    _uiState.update { cur ->
                        cur.copy(
                            isCapturing = false,
                            isShutterSpinnerVisible = false,
                            lastCapturedUri = saved.uri,
                            latestMediaItem = quickItem,
                            galleryItems = if (cur.galleryItems.any { it.uri == saved.uri }) cur.galleryItems else listOf(quickItem) + cur.galleryItems,
                            thumbnailSaveConfirmTrigger = System.currentTimeMillis()
                        )
                    }
                    scheduleGalleryRefresh(
                        mediaCaptureManager = mediaCaptureManager,
                        actualSize = android.util.Size(saved.width, saved.height),
                        actualMp = (saved.width.toDouble() * saved.height.toDouble()) / 1_000_000.0
                    )
                } else {
                    _uiState.update { cur ->
                        cur.copy(
                            isCapturing = false,
                            isShutterSpinnerVisible = false
                        )
                    }
                }
            }
        }
    }

    private fun startSportsBurstSession(
        mediaCaptureManager: MediaCaptureManager,
        burstGroupId: String,
        initialFrames: List<com.example.mode.YuvFrameSnapshot>
    ) {
        synchronized(sportsBurstSessionsLock) {
            sportsBurstSessions[burstGroupId] = mutableListOf()
        }
        initialFrames.forEachIndexed { idx, frame ->
            appendSportsBurstFrame(mediaCaptureManager, burstGroupId, idx, frame)
        }
    }

    private fun appendSportsBurstFrame(
        mediaCaptureManager: MediaCaptureManager,
        burstGroupId: String,
        frameIndex: Int,
        snapshot: com.example.mode.YuvFrameSnapshot
    ) {
        val state = _uiState.value
        val captureLocation = mediaCaptureManager.getCaptureLocationOrNull(state.isSaveLocationEnabled)
        val task = kotlinx.coroutines.CompletableDeferred<Pair<Int, com.example.mode.SavedSportsFrame?>>()
        synchronized(sportsBurstSessionsLock) {
            sportsBurstSessions.getOrPut(burstGroupId) { mutableListOf() }.add(task)
        }
        com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave("sports_burst_frame") {
            try {
                val res = com.example.mode.SportsBurstProcessor.saveYuvSnapshotToMediaStore(
                    context = appContext,
                    snapshot = snapshot,
                    aspectRatio = state.aspectRatio,
                    fullScreenAspectRatio = state.fullScreenAspectRatio,
                    filter = state.selectedFilter,
                    mirrorSelfie = state.isSelfieMirrorEnabled,
                    watermarkConfig = state.watermarkConfig,
                    isSaveLocation = state.isSaveLocationEnabled,
                    captureLocation = captureLocation,
                    activeFocalLengthMm = state.activeFocalLengthMm,
                    filenamePrefix = "StuDO_BURST_"
                )
                res?.previewBitmap?.takeUnless { it.isRecycled }?.recycle()
                task.complete(frameIndex to res)
            } catch (t: Throwable) {
                task.complete(frameIndex to null)
            } finally {
                sportsFrameRingBuffer.release(snapshot)
            }
        }
    }

    private fun finalizeSportsBurstSession(
        mediaCaptureManager: MediaCaptureManager,
        burstGroupId: String
    ) {
        val tasks = synchronized(sportsBurstSessionsLock) {
            sportsBurstSessions.remove(burstGroupId)?.toList().orEmpty()
        }
        if (tasks.isEmpty()) return

        com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave("sports_burst_finalize") {
            val results = tasks.mapNotNull {
                try {
                    it.await()
                } catch (_: Throwable) {
                    null
                }
            }
            val savedResults = results.mapNotNull { (idx, frame) ->
                frame?.let { idx to it }
            }
            var bestFrame: com.example.mode.SavedSportsFrame? = null
            if (savedResults.isNotEmpty()) {
                val bestEntry = savedResults.maxByOrNull { it.second.sharpnessScore }
                bestFrame = bestEntry?.second ?: savedResults.last().second
                val metaMap = LinkedHashMap<String, com.example.mode.BurstFrameMeta>(savedResults.size)
                for ((idx, frame) in savedResults) {
                    metaMap[frame.uri.toString()] = com.example.mode.BurstFrameMeta(
                        burstGroupId = burstGroupId,
                        frameIndex = idx,
                        sharpnessScore = frame.sharpnessScore,
                        isBestShot = (frame.uri == bestEntry?.second?.uri)
                    )
                }
                mediaCaptureManager.burstMetadataStore.putBurstBatch(metaMap)
            }
            val refreshedMedia = mediaCaptureManager.getAllMedia()
            val newest = refreshedMedia.firstOrNull()
            val committedTargetUri = newest?.uri ?: bestFrame?.uri
            if (committedTargetUri != null) {
                com.example.data.AppCaptureSaveCoordinator.notifyMediaCommitted(
                    uri = committedTargetUri,
                    isVideo = false,
                    displayName = newest?.displayName ?: "StuDO_BURST.jpg",
                    width = bestFrame?.width ?: newest?.width ?: 0,
                    height = bestFrame?.height ?: newest?.height ?: 0,
                    sizeBytes = bestFrame?.sizeBytes ?: newest?.sizeBytes ?: 0L
                )
            }
            withContext(Dispatchers.Main) {
                _instantThumbnailBitmap.value = null
                if (committedTargetUri != null) {
                    lastConfirmedThumbUri = committedTargetUri
                }
                _uiState.update { cur ->
                    cur.copy(
                        galleryItems = refreshedMedia,
                        latestMediaItem = newest ?: cur.latestMediaItem,
                        lastCapturedUri = committedTargetUri ?: cur.lastCapturedUri,
                        galleryMediaRevision = cur.galleryMediaRevision + 1L,
                        thumbnailSaveConfirmTrigger = if (committedTargetUri != null) System.currentTimeMillis() else cur.thumbnailSaveConfirmTrigger,
                        userMessage = if (savedResults.size > 1) {
                            "Saved ${savedResults.size} burst frames · ★ Best selected"
                        } else if (savedResults.size == 1) {
                            "Saved Sports action shot"
                        } else {
                            cur.userMessage
                        }
                    )
                }
            }
        }
    }

    private fun captureHardwareDepthWithTemporaryUnbind(
        cap: com.example.data.CameraSensorCapability,
        targetRotation: Int,
        mirrorHorizontal: Boolean
    ): com.example.portrait.HardwareDepthFrame? {
        val provider = activeCameraProvider ?: return null
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val unbindLatch = java.util.concurrent.CountDownLatch(1)
        mainHandler.post {
            try {
                provider.unbindAll()
            } catch (_: Throwable) {
            } finally {
                unbindLatch.countDown()
            }
        }
        try {
            unbindLatch.await(400L, java.util.concurrent.TimeUnit.MILLISECONDS)
            Thread.sleep(160L)
        } catch (_: Throwable) {}

        val rotationDeg = when (targetRotation) {
            android.view.Surface.ROTATION_90 -> 270
            android.view.Surface.ROTATION_180 -> 180
            android.view.Surface.ROTATION_270 -> 90
            else -> 0
        }
        val frame = try {
            com.example.portrait.HardwareDepthProcessor.captureHardwareDepthSnapshot(
                context = appContext,
                capability = cap,
                targetRotationDegrees = rotationDeg,
                mirrorHorizontal = mirrorHorizontal,
                timeoutMs = 950L
            )
        } catch (_: Throwable) {
            null
        }
        mainHandler.post {
            _uiState.update { it.copy(viewfinderRebindKey = it.viewfinderRebindKey + 1L) }
        }
        return frame
    }

    private fun scheduleGalleryRefresh(
        mediaCaptureManager: MediaCaptureManager,
        actualSize: android.util.Size,
        actualMp: Double,
        rawUri: Uri? = null
    ) {
        galleryRefreshJob?.cancel()
        galleryRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            delay(250)
            val allMedia = mediaCaptureManager.getAllMedia()
            val isDngOnly = _uiState.value.rawCaptureMode == RawCaptureMode.DNG_ONLY &&
                _uiState.value.cameraMode != CameraMode.PORTRAIT
            val rawMsg = if (isDngOnly || rawUri != null) {
                val resInfo = "${actualSize.width} × ${actualSize.height} (${String.format(java.util.Locale.US, "%.1f", actualMp)} MP)"
                if (isDngOnly) "Captured RAW DNG ($resInfo)" else "Captured $resInfo + RAW DNG"
            } else {
                null
            }
            val latestValidFallback = if (allMedia.isEmpty()) {
                _uiState.value.latestMediaItem?.takeIf { item -> mediaCaptureManager.isMediaUriValid(item.uri) }
            } else {
                null
            }
            withContext(Dispatchers.Main) {
                if (_uiState.value.inFlightCapturesCount == 0 && allMedia.isNotEmpty()) {
                    _instantThumbnailBitmap.value = null
                }
                _uiState.update {
                    it.copy(
                        galleryItems = allMedia,
                        latestMediaItem = allMedia.firstOrNull() ?: latestValidFallback,
                        lastCapturedUri = allMedia.firstOrNull()?.uri ?: latestValidFallback?.uri,
                        userMessage = rawMsg ?: it.userMessage
                    )
                }
            }
        }
    }

    fun startVideoRecording(
        mediaCaptureManager: MediaCaptureManager,
        filenamePrefix: String = "StuDO_VID_"
    ) {
        val videoCapture = activeVideoCapture
        if (videoCapture == null) {
            _uiState.update { it.copy(userMessage = "Video recording unavailable on this camera or emulator") }
            return
        }
        if (_uiState.value.isRecordingVideo) return
        if (!mediaCaptureManager.hasSufficientStorage()) {
            _uiState.update { it.copy(userMessage = "Insufficient storage space for video recording") }
            return
        }
        dismissActivePanel()
        triggerHapticFeedback()

        try {
            isRecordingStarted = false
            activeRecording = mediaCaptureManager.startVideoRecording(
                videoCapture = videoCapture,
                isAudioEnabled = _uiState.value.isAudioEnabled,
                filenamePrefix = filenamePrefix,
                onEvent = { event ->
                    when (event) {
                        is VideoRecordEvent.Start -> {
                            isRecordingStarted = true
                            _uiState.update {
                                it.copy(
                                    isRecordingVideo = true,
                                    isRecordingPaused = false,
                                    recordingDurationSeconds = 0L
                                )
                            }
                            recordingTimerJob?.cancel()
                            recordingTimerJob = viewModelScope.launch {
                                while (true) {
                                    delay(1000)
                                    if (!_uiState.value.isRecordingPaused) {
                                        _uiState.update { it.copy(recordingDurationSeconds = it.recordingDurationSeconds + 1) }
                                    }
                                }
                            }
                        }
                        is VideoRecordEvent.Pause -> {
                            _uiState.update { it.copy(isRecordingPaused = true) }
                        }
                        is VideoRecordEvent.Resume -> {
                            _uiState.update { it.copy(isRecordingPaused = false) }
                        }
                        is VideoRecordEvent.Finalize -> {
                            isRecordingStarted = false
                            recordingTimerJob?.cancel()
                            val finalizeToken = pendingVideoFinalizeToken
                            pendingVideoFinalizeToken = null
                            _uiState.update {
                                it.copy(
                                    isRecordingVideo = false,
                                    isRecordingPaused = false,
                                    recordingDurationSeconds = 0L
                                )
                            }
                            if (!event.hasError()) {
                                val uri = event.outputResults.outputUri
                                val savedMsg = if (_uiState.value.cameraMode == CameraMode.SLOW_MOTION) {
                                    "Slow-mo video (${_uiState.value.selectedSlowMotionFps} FPS) saved"
                                } else {
                                    "Video saved to gallery"
                                }
                                val displayName = "${filenamePrefix}${System.currentTimeMillis()}.mp4"
                                com.example.data.SaveMediaWorker.enqueueVideoFinalize(
                                    context = appContext,
                                    videoUri = uri,
                                    displayName = displayName,
                                    message = savedMsg,
                                    hasError = false,
                                    errorCode = event.error
                                )
                                com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave(
                                    label = "video_finalize",
                                    onFinished = {
                                        com.example.data.AppCaptureSaveCoordinator.completeExternalSave(finalizeToken)
                                    }
                                ) {
                                    // 1. Immediately decode and pre-warm thumbnail cache from the saved video URI
                                    try {
                                        VideoThumbnailUtil.loadThumbnail(appContext, uri)
                                    } catch (_: Throwable) {}

                                    // 2. Query MediaStore, retry if delayed indexing
                                    var allMedia = mediaCaptureManager.getAllMedia()
                                    val matchesUri = { item: MediaItem ->
                                        item.uri == uri ||
                                        (item.uri.lastPathSegment != null && item.uri.lastPathSegment == uri.lastPathSegment)
                                    }
                                    if (allMedia.none(matchesUri)) {
                                        delay(150)
                                        allMedia = mediaCaptureManager.getAllMedia()
                                    }

                                    val finalMedia = if (allMedia.none(matchesUri) && uri != Uri.EMPTY) {
                                        listOf(
                                            MediaItem(
                                                id = uri.lastPathSegment?.toLongOrNull() ?: System.currentTimeMillis(),
                                                uri = uri,
                                                isVideo = true,
                                                displayName = displayName,
                                                dateAdded = System.currentTimeMillis() / 1000,
                                                mimeType = "video/mp4",
                                                sizeBytes = 0L,
                                                width = 0,
                                                height = 0,
                                                durationMs = 0L
                                            )
                                        ) + allMedia
                                    } else {
                                        allMedia
                                    }

                                    com.example.data.AppCaptureSaveCoordinator.notifyMediaCommitted(
                                        uri = uri,
                                        isVideo = true,
                                        displayName = displayName,
                                        message = savedMsg
                                    )

                                    withContext(Dispatchers.Main) {
                                        lastConfirmedThumbUri = uri
                                        _instantThumbnailBitmap.value = null
                                        _uiState.update {
                                            it.copy(
                                                lastCapturedUri = uri,
                                                latestMediaItem = finalMedia.firstOrNull(),
                                                galleryItems = finalMedia,
                                                thumbnailSaveConfirmTrigger = System.currentTimeMillis(),
                                                userMessage = savedMsg
                                            )
                                        }
                                    }
                                }
                            } else {
                                com.example.data.AppCaptureSaveCoordinator.completeExternalSave(finalizeToken)
                                val errorDetail = when (event.error) {
                                    VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED -> "Storage limit reached"
                                    VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE -> "Insufficient device storage"
                                    VideoRecordEvent.Finalize.ERROR_ENCODING_FAILED -> "Encoding failed"
                                    VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA -> "No video data encoded"
                                    VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE -> "Camera stream inactive"
                                    else -> event.cause?.localizedMessage ?: "Encoder issue (${event.error})"
                                }
                                _uiState.update {
                                    it.copy(userMessage = "Video stopped: $errorDetail")
                                }
                            }
                            activeRecording = null
                        }
                    }
                }
            )
        } catch (e: Exception) {
            isRecordingStarted = false
            recordingTimerJob?.cancel()
            _uiState.update {
                it.copy(
                    isRecordingVideo = false,
                    isRecordingPaused = false,
                    recordingDurationSeconds = 0L,
                    userMessage = "Recording failed: ${e.localizedMessage ?: "Hardware encoder unavailable"}"
                )
            }
            activeRecording = null
        }
    }

    fun pauseVideoRecording() {
        val recording = activeRecording ?: return
        try {
            recording.pause()
            _uiState.update { it.copy(isRecordingPaused = true) }
        } catch (e: Exception) {
            android.util.Log.w("CameraViewModel", "Error pausing video recording: ${e.message}")
        }
    }

    fun resumeVideoRecording() {
        val recording = activeRecording ?: return
        try {
            recording.resume()
            _uiState.update { it.copy(isRecordingPaused = false) }
        } catch (e: Exception) {
            android.util.Log.w("CameraViewModel", "Error resuming video recording: ${e.message}")
        }
    }

    fun togglePauseResumeVideoRecording() {
        val state = _uiState.value
        if (!state.isRecordingVideo) return
        when (state.cameraMode) {
            CameraMode.DUAL_VIDEO -> {
                modeRegistry.dualVideoController.pauseOrResumeRecording()
                return
            }
            CameraMode.SPOT_COLOR_VIDEO -> {
                modeRegistry.spotColorVideoController.pauseOrResumeRecording()
                return
            }
            else -> Unit
        }
        triggerHapticFeedback()
        if (state.isRecordingPaused) {
            resumeVideoRecording()
        } else {
            pauseVideoRecording()
        }
    }

    fun stopVideoRecording() {
        stopVideoRecordingInternal(triggerHaptics = true)
    }

    /**
     * Gracefully stops and finalizes any active Video, Slow-Mo, Timelapse, Dual Video, or Spot Color
     * Video recording when interrupted by `ON_STOP`, `ACTION_SCREEN_OFF`, `ACTION_SHUTDOWN`,
     * or `ACTION_BATTERY_LOW`. Returns `true` if a recording was actively stopped.
     */
    fun stopActiveRecordingForInterruption(reason: String): Boolean {
        val state = _uiState.value
        val hasCameraXRecording = activeRecording != null || state.isRecordingVideo
        val isTimelapseActive = modeRegistry.timelapseController.hasActiveRecording()
        val isDualVideoActive = modeRegistry.dualVideoController.hasActiveRecording()
        val isSpotVideoActive = modeRegistry.spotColorVideoController.hasActiveRecording()

        if (!hasCameraXRecording && !isTimelapseActive && !isDualVideoActive && !isSpotVideoActive) {
            return false
        }

        android.util.Log.i("CameraViewModel", "Gracefully stopping active recording due to: $reason")
        if (isTimelapseActive) {
            modeRegistry.timelapseController.gracefulStopAndSave()
        }
        if (isDualVideoActive) {
            modeRegistry.dualVideoController.gracefulStopAndSave(mediaCaptureManager)
        }
        if (isSpotVideoActive) {
            modeRegistry.spotColorVideoController.gracefulStopAndSave(mediaCaptureManager)
        }
        if (activeRecording != null) {
            stopVideoRecordingInternal(triggerHaptics = false)
        } else if (state.isRecordingVideo && !isDualVideoActive && !isSpotVideoActive) {
            stopVideoRecordingInternal(triggerHaptics = false)
        }
        return true
    }

    private fun stopVideoRecordingInternal(triggerHaptics: Boolean) {
        val recording = activeRecording
        recordingTimerJob?.cancel()
        if (triggerHaptics) {
            triggerHapticFeedback()
        }
        if (recording != null) {
            // Hold a SaveToken synchronously across recording.stop() -> VideoRecordEvent.Finalize
            // so minimizing immediately keeps CaptureSaveForegroundService alive until moov finishes.
            if (pendingVideoFinalizeToken == null) {
                pendingVideoFinalizeToken = com.example.data.AppCaptureSaveCoordinator.beginExternalSave()
            }
            try {
                recording.stop()
            } catch (_: Throwable) {
                val tokenToRelease = pendingVideoFinalizeToken
                pendingVideoFinalizeToken = null
                com.example.data.AppCaptureSaveCoordinator.completeExternalSave(tokenToRelease)
                try { recording.close() } catch (_: Throwable) {}
            }
        }
        activeRecording = null
        isRecordingStarted = false
        _uiState.update {
            it.copy(
                isRecordingVideo = false,
                isRecordingPaused = false,
                recordingDurationSeconds = 0L
            )
        }
    }

    fun toggleAudioEnabled() {
        val next = !_uiState.value.isAudioEnabled
        preferencesRepo.saveVideoAudioEnabled(next)
        modeRegistry.dualVideoController.updateAudioMuted(!next)
        modeRegistry.spotColorVideoController.updateAudioMuted(!next)
        triggerHapticFeedback()
        _uiState.update {
            it.copy(
                isAudioEnabled = next,
                userMessage = if (next) "Microphone ON" else "Microphone MUTED"
            )
        }
    }

    fun setAudioEnabled(enabled: Boolean) {
        preferencesRepo.saveVideoAudioEnabled(enabled)
        modeRegistry.dualVideoController.updateAudioMuted(!enabled)
        modeRegistry.spotColorVideoController.updateAudioMuted(!enabled)
        _uiState.update { it.copy(isAudioEnabled = enabled) }
    }

    fun loadGallery(mediaCaptureManager: MediaCaptureManager) {
        refreshLatestMedia(mediaCaptureManager)
    }

    @JvmOverloads
    fun refreshLatestMedia(mediaCaptureManager: MediaCaptureManager = this.mediaCaptureManager) {
        latestMediaRefreshJob?.cancel()
        latestMediaRefreshJob = viewModelScope.launch {
            refreshLatestMediaNow(mediaCaptureManager)
        }
    }

    private suspend fun refreshLatestMediaNow(mediaCaptureManager: MediaCaptureManager) {
        val stateSnapshot = _uiState.value
        if (stateSnapshot.inFlightCapturesCount > 0 || stateSnapshot.isSavingMedia || stateSnapshot.isCapturing) {
            return
        }
        val (latestValid, items) = withContext(Dispatchers.IO) {
            val latest = mediaCaptureManager.getLatestValidMediaItem()
            val all = mediaCaptureManager.getAllMedia()
            val resolvedLatest = latest ?: all.firstOrNull()
            if (resolvedLatest?.isVideo == true) {
                try {
                    VideoThumbnailUtil.loadThumbnail(appContext, resolvedLatest.uri)
                } catch (_: Throwable) {}
            }
            resolvedLatest to all
        }
        withContext(Dispatchers.Main) {
            _uiState.update { cur ->
                if (cur.inFlightCapturesCount > 0 || cur.isSavingMedia || cur.isCapturing) {
                    cur
                } else {
                    val nextUri = latestValid?.uri
                    val changed = cur.lastCapturedUri != nextUri ||
                        cur.latestMediaItem?.uri != nextUri ||
                        cur.galleryItems != items
                    val nextGalleryIdx = if (items.isEmpty()) {
                        0
                    } else {
                        cur.currentGalleryIndex.coerceIn(0, items.lastIndex)
                    }
                    cur.copy(
                        galleryItems = items,
                        latestMediaItem = latestValid,
                        lastCapturedUri = nextUri,
                        currentGalleryIndex = nextGalleryIdx,
                        isGalleryOpen = if (items.isEmpty()) false else cur.isGalleryOpen,
                        selectedQuickPhotoUri = if (items.isEmpty()) null else cur.selectedQuickPhotoUri,
                        galleryMediaRevision = if (changed) cur.galleryMediaRevision + 1L else cur.galleryMediaRevision
                    )
                }
            }
        }
    }

    fun handleExternalImageIntent(incomingUri: Uri) {
        dismissScreenFlash()
        cleanupEditorWatermarkTempFiles()
        clearEditorDraft(deleteExternalTemp = true)
        externalIntentJob?.cancel()
        _uiState.update {
            it.copy(
                isExternalEditorLaunch = true,
                isPhotoEditorOpen = true,
                isEditingPhotoImported = true,
                shouldFinishToCaller = false,
                isGalleryOpen = false,
                isSettingsOpen = false,
                isWatermarkStudioOpen = false,
                isPortraitEditorOpen = false,
                isRecycleBinOpen = false,
                editorWatermarkTarget = null,
                pendingEditorWatermarkResult = null
            )
        }
        externalIntentJob = viewModelScope.launch(Dispatchers.IO) {
            val tempFile = copyExternalUriToCacheFile(incomingUri)
            withContext(Dispatchers.Main) {
                if (tempFile != null && tempFile.exists() && tempFile.length() > 0L) {
                    deleteExternalEditorTempFile(_uiState.value.externalEditorTempFilePath)
                    val cachedUri = Uri.fromFile(tempFile)
                    _uiState.update {
                        it.copy(
                            isExternalEditorLaunch = true,
                            isPhotoEditorOpen = true,
                            editingPhotoUri = cachedUri,
                            externalEditorTempFilePath = tempFile.absolutePath,
                            isEditingPhotoImported = true,
                            shouldFinishToCaller = false
                        )
                    }
                } else {
                    deleteExternalEditorTempFile(_uiState.value.externalEditorTempFilePath)
                    _uiState.update {
                        it.copy(
                            isExternalEditorLaunch = false,
                            isPhotoEditorOpen = false,
                            editingPhotoUri = null,
                            externalEditorTempFilePath = null,
                            isEditingPhotoImported = false,
                            userMessage = "Unable to open image from external app"
                        )
                    }
                }
            }
        }
    }

    private fun copyExternalUriToCacheFile(incomingUri: Uri): java.io.File? {
        return try {
            val dir = appContext.cacheDir ?: return null
            if (!dir.exists()) dir.mkdirs()
            val mime = try {
                appContext.contentResolver.getType(incomingUri)?.lowercase(java.util.Locale.US)
            } catch (_: Throwable) {
                null
            }
            val uriExt = incomingUri.lastPathSegment
                ?.substringAfterLast('.', "")
                ?.lowercase(java.util.Locale.US)
            val ext = when {
                mime?.contains("png") == true || uriExt == "png" -> "png"
                mime?.contains("webp") == true || uriExt == "webp" -> "webp"
                mime?.contains("heif") == true || uriExt == "heif" -> "heif"
                mime?.contains("heic") == true || uriExt == "heic" -> "heic"
                mime?.contains("dng") == true || uriExt == "dng" -> "dng"
                else -> "jpg"
            }
            val outFile = java.io.File(dir, "studo_ext_edit_${System.nanoTime()}.$ext")
            val copied = appContext.contentResolver.openInputStream(incomingUri)?.use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output) > 0L
                }
            } ?: false
            if (copied && outFile.exists() && outFile.length() > 0L) {
                outFile
            } else {
                outFile.delete()
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun deleteExternalEditorTempFile(path: String?) {
        if (path.isNullOrBlank()) return
        try {
            val file = java.io.File(path)
            if (file.exists()) {
                file.delete()
            }
        } catch (_: Throwable) {}
    }

    private fun ensureDraftCleanupServiceStarted() {
        try {
            appContext.startService(
                android.content.Intent(appContext, com.example.editor.EditorDraftCleanupService::class.java)
            )
        } catch (_: Throwable) {}
    }

    private fun stopDraftCleanupService() {
        try {
            appContext.stopService(
                android.content.Intent(appContext, com.example.editor.EditorDraftCleanupService::class.java)
            )
        } catch (_: Throwable) {}
    }

    fun pausePhotoEditorToCamera(
        snapshot: com.example.editor.PhotoEditSnapshot,
        activeTab: com.example.editor.EditorTab,
        selectedTuneCategory: com.example.editor.AdjustmentCategory,
        selectedCurveChannel: com.example.editor.ToneCurveChannel,
        previewBitmap: android.graphics.Bitmap? = null
    ) {
        externalIntentJob?.cancel()
        cleanupEditorWatermarkTempFiles()
        val uri = _uiState.value.editingPhotoUri
        val hasUnsavedEdits = uri != null && snapshot != com.example.editor.PhotoEditSnapshot()
        if (hasUnsavedEdits && uri != null) {
            val draft = com.example.editor.EditorDraftManager.saveDraft(
                context = appContext,
                savedStateHandle = savedStateHandle,
                draft = com.example.editor.PhotoEditorDraft(
                    imageUriString = uri.toString(),
                    isImportedPhoto = _uiState.value.isEditingPhotoImported,
                    isExternalSession = _uiState.value.isExternalEditorLaunch,
                    externalTempFilePath = _uiState.value.externalEditorTempFilePath,
                    snapshot = snapshot,
                    activeTab = activeTab,
                    selectedTuneCategory = selectedTuneCategory,
                    selectedCurveChannel = selectedCurveChannel
                ),
                previewBitmap = previewBitmap
            )
            ensureDraftCleanupServiceStarted()
            _uiState.update {
                it.copy(
                    activeEditorDraft = draft,
                    isExternalEditorLaunch = false,
                    isPhotoEditorOpen = false,
                    editingPhotoUri = null,
                    externalEditorTempFilePath = null,
                    isEditingPhotoImported = false,
                    editorWatermarkTarget = null,
                    pendingEditorWatermarkResult = null,
                    shouldFinishToCaller = false
                )
            }
        } else {
            val tempPath = _uiState.value.externalEditorTempFilePath
            clearEditorDraft(deleteExternalTemp = true)
            deleteExternalEditorTempFile(tempPath)
            _uiState.update {
                it.copy(
                    isExternalEditorLaunch = false,
                    isPhotoEditorOpen = false,
                    editingPhotoUri = null,
                    externalEditorTempFilePath = null,
                    isEditingPhotoImported = false,
                    editorWatermarkTarget = null,
                    pendingEditorWatermarkResult = null,
                    shouldFinishToCaller = false
                )
            }
        }
    }

    fun resumeEditorDraft() {
        val draft = _uiState.value.activeEditorDraft
            ?: com.example.editor.EditorDraftManager.loadDraft(appContext, savedStateHandle)
            ?: return
        val parsedUri = try {
            Uri.parse(draft.imageUriString)
        } catch (_: Throwable) {
            null
        }
        val missingFile = parsedUri == null || ("file".equals(parsedUri.scheme, ignoreCase = true) &&
            (parsedUri.path.isNullOrBlank() || !java.io.File(parsedUri.path!!).exists()))
        if (missingFile) {
            clearEditorDraft(deleteExternalTemp = true)
            return
        }
        dismissScreenFlash()
        cleanupEditorWatermarkTempFiles()
        _uiState.update {
            it.copy(
                activeEditorDraft = draft,
                isExternalEditorLaunch = false,
                isPhotoEditorOpen = true,
                editingPhotoUri = parsedUri,
                externalEditorTempFilePath = draft.externalTempFilePath,
                isEditingPhotoImported = draft.isImportedPhoto,
                isGalleryOpen = false,
                isSettingsOpen = false,
                isWatermarkStudioOpen = false,
                isPortraitEditorOpen = false,
                isRecycleBinOpen = false,
                shouldFinishToCaller = false,
                editorWatermarkTarget = null,
                pendingEditorWatermarkResult = null
            )
        }
    }

    fun clearEditorDraft(deleteExternalTemp: Boolean = true) {
        com.example.editor.EditorDraftManager.clearDraft(
            context = appContext,
            savedStateHandle = savedStateHandle,
            deleteExternalTemp = deleteExternalTemp
        )
        stopDraftCleanupService()
        _uiState.update { it.copy(activeEditorDraft = null) }
    }

    fun switchFromExternalEditorToCamera() {
        externalIntentJob?.cancel()
        cleanupEditorWatermarkTempFiles()
        val tempPath = _uiState.value.externalEditorTempFilePath
        clearEditorDraft(deleteExternalTemp = true)
        deleteExternalEditorTempFile(tempPath)
        _uiState.update {
            it.copy(
                isExternalEditorLaunch = false,
                isPhotoEditorOpen = false,
                editingPhotoUri = null,
                externalEditorTempFilePath = null,
                isEditingPhotoImported = false,
                editorWatermarkTarget = null,
                pendingEditorWatermarkResult = null,
                shouldFinishToCaller = false
            )
        }
    }

    fun consumeFinishToCaller() {
        _uiState.update { it.copy(shouldFinishToCaller = false) }
    }

    fun openGallery(mediaCaptureManager: MediaCaptureManager, targetUri: Uri? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val items = mediaCaptureManager.getAllMedia()
            val initialIndex = if (targetUri != null) {
                val idx = items.indexOfFirst {
                    it.uri == targetUri ||
                    (it.uri.lastPathSegment != null && it.uri.lastPathSegment == targetUri.lastPathSegment)
                }
                if (idx >= 0) idx else 0
            } else {
                0
            }
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        galleryItems = items,
                        latestMediaItem = items.firstOrNull(),
                        lastCapturedUri = items.firstOrNull()?.uri,
                        currentGalleryIndex = initialIndex,
                        isGalleryOpen = items.isNotEmpty(),
                        selectedQuickPhotoUri = if (items.isNotEmpty()) items[initialIndex].uri else null
                    )
                }
            }
        }
    }

    fun closeGallery() {
        _uiState.update {
            it.copy(
                isGalleryOpen = false,
                selectedQuickPhotoUri = null
            )
        }
    }

    fun openPhotoEditor(uri: Uri, isImported: Boolean = false) {
        dismissScreenFlash()
        cleanupEditorWatermarkTempFiles()
        clearEditorDraft(deleteExternalTemp = true)
        _uiState.update {
            it.copy(
                isExternalEditorLaunch = false,
                isPhotoEditorOpen = true,
                editingPhotoUri = uri,
                externalEditorTempFilePath = null,
                isEditingPhotoImported = isImported,
                shouldFinishToCaller = false,
                editorWatermarkTarget = null,
                pendingEditorWatermarkResult = null
            )
        }
    }

    fun closePhotoEditor() {
        externalIntentJob?.cancel()
        cleanupEditorWatermarkTempFiles()
        val wasExternal = _uiState.value.isExternalEditorLaunch
        val tempPath = _uiState.value.externalEditorTempFilePath
        clearEditorDraft(deleteExternalTemp = true)
        deleteExternalEditorTempFile(tempPath)
        _uiState.update {
            it.copy(
                isPhotoEditorOpen = false,
                isExternalEditorLaunch = false,
                editingPhotoUri = null,
                externalEditorTempFilePath = null,
                isEditingPhotoImported = false,
                editorWatermarkTarget = null,
                pendingEditorWatermarkResult = null,
                shouldFinishToCaller = wasExternal
            )
        }
    }

    fun onPhotoEdited(mediaCaptureManager: MediaCaptureManager, savedCopyUri: Uri) {
        externalIntentJob?.cancel()
        cleanupEditorWatermarkTempFiles()
        val wasExternal = _uiState.value.isExternalEditorLaunch
        val tempPath = _uiState.value.externalEditorTempFilePath
        clearEditorDraft(deleteExternalTemp = true)
        viewModelScope.launch(Dispatchers.IO) {
            deleteExternalEditorTempFile(tempPath)
            val items = mediaCaptureManager.getAllMedia()
            val newIdx = items.indexOfFirst { it.uri == savedCopyUri }.coerceAtLeast(0)
            val latestItem = items.firstOrNull()
            withContext(Dispatchers.Main) {
                if (wasExternal) {
                    try {
                        android.widget.Toast.makeText(
                            appContext,
                            "Photo saved to Gallery",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    } catch (_: Throwable) {}
                }
                _uiState.update {
                    it.copy(
                        galleryItems = items,
                        latestMediaItem = latestItem,
                        currentGalleryIndex = newIdx,
                        lastCapturedUri = latestItem?.uri ?: savedCopyUri,
                        isPhotoEditorOpen = false,
                        isExternalEditorLaunch = false,
                        editingPhotoUri = null,
                        externalEditorTempFilePath = null,
                        isEditingPhotoImported = false,
                        editorWatermarkTarget = null,
                        pendingEditorWatermarkResult = null,
                        shouldFinishToCaller = wasExternal,
                        galleryMediaRevision = it.galleryMediaRevision + 1L,
                        userMessage = if (wasExternal) null else "Photo saved as copy"
                    )
                }
            }
        }
    }

    fun selectGalleryIndex(index: Int) {
        val items = _uiState.value.galleryItems
        if (index in items.indices) {
            _uiState.update {
                it.copy(
                    currentGalleryIndex = index,
                    selectedQuickPhotoUri = items[index].uri
                )
            }
        }
    }

    fun nextGalleryItem() {
        val current = _uiState.value.currentGalleryIndex
        val total = _uiState.value.galleryItems.size
        if (total > 0 && current < total - 1) {
            selectGalleryIndex(current + 1)
        }
    }

    fun previousGalleryItem() {
        val current = _uiState.value.currentGalleryIndex
        if (current > 0) {
            selectGalleryIndex(current - 1)
        }
    }

    fun deleteGalleryItem(mediaCaptureManager: MediaCaptureManager, item: MediaItem) {
        val useBin = _uiState.value.isStuDOBinEnabled
        viewModelScope.launch(Dispatchers.IO) {
            if (useBin) {
                when (val result = recycleBinManager.moveToBin(mediaCaptureManager, item)) {
                    is com.example.data.RecycleResult.MovedToBin -> {
                        privateOriginalStorage.unlinkGalleryUri(item.uri)
                        portraitSidecarStorage.unlinkGalleryUri(item.uri)
                        mediaCaptureManager.burstMetadataStore.removeEntries(listOf(item.uri.toString()))
                        val updatedItems = mediaCaptureManager.getAllMedia()
                        val latestValid = updatedItems.firstOrNull()
                        val updatedBin = recycleBinManager.getBinItems()
                        val nextIndex = if (updatedItems.isEmpty()) {
                            0
                        } else {
                            _uiState.value.currentGalleryIndex.coerceAtMost(updatedItems.size - 1)
                        }
                        withContext(Dispatchers.Main) {
                            _uiState.update {
                                it.copy(
                                    galleryItems = updatedItems,
                                    latestMediaItem = latestValid,
                                    currentGalleryIndex = nextIndex,
                                    isGalleryOpen = updatedItems.isNotEmpty(),
                                    selectedQuickPhotoUri = if (updatedItems.isNotEmpty()) updatedItems[nextIndex].uri else null,
                                    lastCapturedUri = latestValid?.uri,
                                    binItems = updatedBin,
                                    binCount = updatedBin.size,
                                    galleryMediaRevision = it.galleryMediaRevision + 1L,
                                    userMessage = if (item.isVideo) "Video moved to StuDO Bin" else "Photo moved to StuDO Bin"
                                )
                            }
                        }
                    }
                    is com.example.data.RecycleResult.Error -> {
                        withContext(Dispatchers.Main) {
                            _uiState.update {
                                it.copy(userMessage = result.message)
                            }
                        }
                    }
                    else -> Unit
                }
            } else {
                val deleted = mediaCaptureManager.deleteMedia(item.uri)
                if (deleted) {
                    privateOriginalStorage.unlinkGalleryUri(item.uri)
                    portraitSidecarStorage.unlinkGalleryUri(item.uri)
                    mediaCaptureManager.burstMetadataStore.removeEntries(listOf(item.uri.toString()))
                    val updatedItems = mediaCaptureManager.getAllMedia()
                    val latestValid = updatedItems.firstOrNull()
                    val nextIndex = if (updatedItems.isEmpty()) {
                        0
                    } else {
                        _uiState.value.currentGalleryIndex.coerceAtMost(updatedItems.size - 1)
                    }
                    withContext(Dispatchers.Main) {
                        _uiState.update {
                            it.copy(
                                galleryItems = updatedItems,
                                latestMediaItem = latestValid,
                                currentGalleryIndex = nextIndex,
                                isGalleryOpen = updatedItems.isNotEmpty(),
                                selectedQuickPhotoUri = if (updatedItems.isNotEmpty()) updatedItems[nextIndex].uri else null,
                                lastCapturedUri = latestValid?.uri,
                                galleryMediaRevision = it.galleryMediaRevision + 1L,
                                userMessage = if (item.isVideo) "Video permanently deleted" else "Photo permanently deleted"
                            )
                        }
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        _uiState.update {
                            it.copy(userMessage = "Could not permanently delete item")
                        }
                    }
                }
            }
        }
    }

    fun getMediaDetails(mediaCaptureManager: MediaCaptureManager, item: MediaItem): PhotoDetails {
        return mediaCaptureManager.getMediaDetails(item)
    }

    fun deleteCurrentPhoto(mediaCaptureManager: MediaCaptureManager, uri: Uri) {
        val matchingItem = _uiState.value.galleryItems.find { it.uri == uri }
        if (matchingItem != null) {
            deleteGalleryItem(mediaCaptureManager, matchingItem)
        } else {
            val fallbackItem = MediaItem(
                id = uri.lastPathSegment?.toLongOrNull() ?: System.currentTimeMillis(),
                uri = uri,
                isVideo = false,
                displayName = uri.lastPathSegment ?: "Media",
                dateAdded = System.currentTimeMillis() / 1000L,
                mimeType = appContext.contentResolver.getType(uri) ?: "image/jpeg",
                sizeBytes = 0L,
                width = 0,
                height = 0
            )
            deleteGalleryItem(mediaCaptureManager, fallbackItem)
        }
    }

    fun keepBestBurstFrameOnly(mediaCaptureManager: MediaCaptureManager, burstGroupId: String) {
        val groupItems = _uiState.value.galleryItems.filter { it.burstGroupId == burstGroupId }
        if (groupItems.size <= 1) return

        val winner = groupItems.firstOrNull { it.isBurstBestShot }
            ?: groupItems.maxByOrNull { it.burstSharpnessScore }
            ?: groupItems.first()
        val losers = groupItems.filter { it.uri != winner.uri }

        viewModelScope.launch(Dispatchers.IO) {
            val removedUris = mutableListOf<String>()
            var movedCount = 0
            for (loser in losers) {
                val res = recycleBinManager.moveToBin(mediaCaptureManager, loser)
                if (res is com.example.data.RecycleResult.MovedToBin) {
                    privateOriginalStorage.unlinkGalleryUri(loser.uri)
                    portraitSidecarStorage.unlinkGalleryUri(loser.uri)
                    removedUris.add(loser.uri.toString())
                    movedCount++
                }
            }
            if (removedUris.isNotEmpty()) {
                mediaCaptureManager.burstMetadataStore.removeEntries(removedUris)
            }
            mediaCaptureManager.burstMetadataStore.markBestShotForGroup(burstGroupId, winner.uri.toString())

            val updatedItems = mediaCaptureManager.getAllMedia()
            val updatedBin = recycleBinManager.getBinItems()
            val winnerIdx = updatedItems.indexOfFirst { it.uri == winner.uri }.coerceAtLeast(0)
            val latestValid = updatedItems.firstOrNull()

            withContext(Dispatchers.Main) {
                _uiState.update { cur ->
                    cur.copy(
                        galleryItems = updatedItems,
                        latestMediaItem = latestValid,
                        currentGalleryIndex = if (updatedItems.isEmpty()) 0 else winnerIdx,
                        selectedQuickPhotoUri = updatedItems.getOrNull(winnerIdx)?.uri,
                        lastCapturedUri = latestValid?.uri,
                        binItems = updatedBin,
                        binCount = updatedBin.size,
                        galleryMediaRevision = cur.galleryMediaRevision + 1L,
                        userMessage = if (movedCount > 0) {
                            "Kept ★ Best shot · Moved $movedCount frames to StuDO Bin"
                        } else {
                            "Kept ★ Best shot"
                        }
                    )
                }
            }
        }
    }

    fun refreshRecycleBinState() {
        viewModelScope.launch(Dispatchers.IO) {
            recycleBinManager.purgeExpiredItems()
            val binList = recycleBinManager.getBinItems()
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(binItems = binList, binCount = binList.size)
                }
            }
        }
    }

    fun toggleStuDOBinEnabled() {
        setStuDOBinEnabled(!_uiState.value.isStuDOBinEnabled)
    }

    fun setStuDOBinEnabled(enabled: Boolean) {
        preferencesRepo.saveStuDOBinEnabled(enabled)
        _uiState.update { it.copy(isStuDOBinEnabled = enabled) }
    }

    fun openRecycleBin() {
        refreshRecycleBinState()
        _uiState.update {
            it.copy(
                isRecycleBinOpen = true,
                isSettingsOpen = false
            )
        }
    }

    fun closeRecycleBin() {
        _uiState.update { it.copy(isRecycleBinOpen = false) }
    }

    fun restoreBinItem(mediaCaptureManager: MediaCaptureManager, binItem: com.example.model.BinMediaItem) {
        viewModelScope.launch(Dispatchers.IO) {
            when (val res = recycleBinManager.restoreFromBin(binItem.id)) {
                is com.example.data.RecycleResult.Restored -> {
                    val refreshedMedia = mediaCaptureManager.getAllMedia()
                    val refreshedBin = recycleBinManager.getBinItems()
                    withContext(Dispatchers.Main) {
                        val newestItem = refreshedMedia.firstOrNull()
                        _uiState.update {
                            it.copy(
                                galleryItems = refreshedMedia,
                                latestMediaItem = newestItem,
                                lastCapturedUri = newestItem?.uri,
                                binItems = refreshedBin,
                                binCount = refreshedBin.size,
                                galleryMediaRevision = it.galleryMediaRevision + 1L,
                                userMessage = if (binItem.isVideo) "Video restored to Gallery" else "Photo restored to Gallery"
                            )
                        }
                    }
                }
                is com.example.data.RecycleResult.Error -> {
                    val refreshedBin = recycleBinManager.getBinItems()
                    withContext(Dispatchers.Main) {
                        _uiState.update {
                            it.copy(
                                binItems = refreshedBin,
                                binCount = refreshedBin.size,
                                userMessage = res.message
                            )
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    fun permanentlyDeleteBinItem(binItem: com.example.model.BinMediaItem) {
        viewModelScope.launch(Dispatchers.IO) {
            recycleBinManager.permanentlyDelete(binItem.id)
            val refreshedBin = recycleBinManager.getBinItems()
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        binItems = refreshedBin,
                        binCount = refreshedBin.size,
                        userMessage = "Permanently deleted"
                    )
                }
            }
        }
    }

    fun clearRecycleBin() {
        viewModelScope.launch(Dispatchers.IO) {
            val count = recycleBinManager.clearBin()
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        binItems = emptyList(),
                        binCount = 0,
                        userMessage = if (count > 0) "StuDO Bin cleared" else "StuDO Bin is already empty"
                    )
                }
            }
        }
    }

    fun setInitialThumbnail(uri: Uri?) {
        if (_uiState.value.lastCapturedUri == null && uri != null) {
            _uiState.update { it.copy(lastCapturedUri = uri) }
        }
    }

    fun openQuickPreview(uri: Uri?) {
        _uiState.update { it.copy(selectedQuickPhotoUri = uri, isGalleryOpen = true) }
    }

    fun dismissQuickPreview() {
        _uiState.update { it.copy(selectedQuickPhotoUri = null, isGalleryOpen = false) }
    }

    fun setExposureIndex(index: Int) {
        val min = _uiState.value.minExposureIndex
        val max = _uiState.value.maxExposureIndex
        val clamped = index.coerceIn(min, max)
        try {
            activeCameraControl?.setExposureCompensationIndex(clamped)
        } catch (_: Exception) {}
        _uiState.update { it.copy(exposureIndex = clamped, isFocusRingDimmed = false) }
    }

    internal fun setExposureRangeForTesting(minIndex: Int, maxIndex: Int, step: Float = 0.25f) {
        _uiState.update {
            it.copy(
                isExposureSupported = maxIndex > minIndex,
                minExposureIndex = minIndex,
                maxExposureIndex = maxIndex,
                exposureStep = step
            )
        }
    }

    fun toggleExposureSlider() {
        _uiState.update { it.copy(showExposureSlider = !it.showExposureSlider) }
    }

    fun setFilter(filter: CameraFilter) {
        preferencesRepo.saveFilter(filter)
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun setActiveCameraPanel(panel: com.example.model.ActiveCameraPanel) {
        _uiState.update { current ->
            val target = if (current.activeCameraPanel == panel) {
                com.example.model.ActiveCameraPanel.NONE
            } else {
                panel
            }
            current.copy(
                activeCameraPanel = target,
                isFilterSelectorOpen = (target == com.example.model.ActiveCameraPanel.FILTERS),
                isQuickSettingsOpen = (target == com.example.model.ActiveCameraPanel.QUICK_SETTINGS),
                isVideoSettingsPanelOpen = (target == com.example.model.ActiveCameraPanel.VIDEO_SETTINGS),
                activeProTab = if (target != com.example.model.ActiveCameraPanel.NONE) {
                    com.example.model.ProControlTab.NONE
                } else current.activeProTab,
                activeProAssistPopover = if (target != com.example.model.ActiveCameraPanel.NONE) {
                    com.example.model.ProAssistPopover.NONE
                } else current.activeProAssistPopover,
                showExposureSlider = if (target != com.example.model.ActiveCameraPanel.NONE) {
                    false
                } else current.showExposureSlider
            )
        }
    }

    fun dismissActivePanel() {
        _uiState.update { current ->
            if (current.activeCameraPanel == com.example.model.ActiveCameraPanel.NONE &&
                !current.isFilterSelectorOpen &&
                !current.isQuickSettingsOpen &&
                !current.isVideoSettingsPanelOpen &&
                current.activeProTab == com.example.model.ProControlTab.NONE &&
                current.activeProAssistPopover == com.example.model.ProAssistPopover.NONE &&
                !current.showExposureSlider
            ) {
                current
            } else {
                current.copy(
                    activeCameraPanel = com.example.model.ActiveCameraPanel.NONE,
                    isFilterSelectorOpen = false,
                    isQuickSettingsOpen = false,
                    isVideoSettingsPanelOpen = false,
                    activeProTab = com.example.model.ProControlTab.NONE,
                    activeProAssistPopover = com.example.model.ProAssistPopover.NONE,
                    showExposureSlider = false
                )
            }
        }
    }

    fun toggleFilterSelector() {
        setActiveCameraPanel(com.example.model.ActiveCameraPanel.FILTERS)
    }

    fun setGrid(grid: GridOption) {
        preferencesRepo.saveGrid(grid)
        _uiState.update { it.copy(selectedGrid = grid) }
    }

    fun setTimer(timer: CaptureTimer) {
        preferencesRepo.saveTimer(timer)
        _uiState.update { it.copy(selectedTimer = timer) }
    }

    fun setCustomTimerSeconds(seconds: Int, selectCustomTimer: Boolean = true) {
        val clamped = seconds.coerceIn(CaptureTimer.MIN_CUSTOM_SECONDS, CaptureTimer.MAX_CUSTOM_SECONDS)
        preferencesRepo.saveCustomTimerSeconds(clamped)
        if (selectCustomTimer) {
            preferencesRepo.saveTimer(CaptureTimer.CUSTOM)
        }
        _uiState.update { current ->
            current.copy(
                customTimerSeconds = clamped,
                selectedTimer = if (selectCustomTimer) CaptureTimer.CUSTOM else current.selectedTimer
            )
        }
    }

    fun toggleLevelIndicator() {
        val next = !_uiState.value.isLevelIndicatorEnabled
        preferencesRepo.saveLevelEnabled(next)
        _uiState.update { it.copy(isLevelIndicatorEnabled = next) }
    }

    fun onOrientationChanged(roll: Float, pitch: Float) {
        val current = _orientationState.value
        val isLevel = abs(roll) <= 1.0f
        // Only trigger orientation update if roll or pitch changed by at least 0.25 degree or level state flipped
        if (abs(current.rollAngle - roll) >= 0.25f ||
            abs(current.pitchAngle - pitch) >= 0.25f ||
            current.isLevel != isLevel
        ) {
            _orientationState.value = com.example.model.DeviceOrientationState(
                rollAngle = roll,
                pitchAngle = pitch,
                isLevel = isLevel
            )
        }
        if (_uiState.value.isDeviceLevel != isLevel || abs(_uiState.value.deviceRollAngle - roll) >= 0.25f) {
            _uiState.update {
                it.copy(
                    isDeviceLevel = isLevel,
                    deviceRollAngle = roll,
                    devicePitchAngle = pitch
                )
            }
        }
    }

    fun toggleHistogram() {
        val next = !_uiState.value.isHistogramEnabled
        preferencesRepo.saveHistogramEnabled(next)
        if (!next) {
            _histogramBins.value = emptyList()
            _histogramData.value = com.example.model.HistogramData.Empty
        }
        _uiState.update { it.copy(isHistogramEnabled = next) }
    }

    fun toggleHistogramMode() {
        val next = if (_uiState.value.histogramMode == com.example.model.HistogramDisplayMode.LUMA) {
            com.example.model.HistogramDisplayMode.RGB
        } else {
            com.example.model.HistogramDisplayMode.LUMA
        }
        setHistogramMode(next)
    }

    fun setHistogramMode(mode: com.example.model.HistogramDisplayMode) {
        if (_uiState.value.histogramMode != mode) {
            preferencesRepo.saveHistogramMode(mode)
            _uiState.update { it.copy(histogramMode = mode) }
        }
    }

    fun toggleHistogramCollapsed() {
        _uiState.update { it.copy(isHistogramCollapsed = !it.isHistogramCollapsed) }
    }

    fun toggleShutterSound() {
        val next = !_uiState.value.isShutterSoundEnabled
        preferencesRepo.saveShutterSoundEnabled(next)
        _uiState.update { it.copy(isShutterSoundEnabled = next) }
    }

    // Photo Pro Settings
    fun setPhotoResolution(resolution: PhotoResolution) {
        preferencesRepo.savePhotoResolution(resolution)
        _uiState.update { cur ->
            val isFront = (cur.lensFacing == CameraSelector.LENS_FACING_FRONT)
            val cap = getActiveLensCapability(isFront)
            val activeOpt = cur.availableResolutionOptions.firstOrNull { it.resolution == resolution }
            val draft = cur.copy(photoResolution = resolution, activeResolutionOption = activeOpt)
            val plan = cap?.resolveCaptureResolution(resolution, cur.aspectRatio, cur.fullScreenAspectRatio)
                ?: resolveFallbackPlanWithoutCapability(draft)
            val targetSize = plan?.bindSize ?: activeOpt?.size ?: cur.targetCaptureSize
            draft.copy(
                targetCaptureSize = targetSize,
                hardwareBindAspectRatio = plan?.bindAspectRatio ?: cur.hardwareBindAspectRatio,
                effectiveOutputSize = plan?.expectedOutputSize,
                effectiveOutputMegapixels = plan?.expectedOutputMegapixels ?: 0.0,
                viewfinderRebindKey = if (cur.cameraMode != CameraMode.VIDEO) cur.viewfinderRebindKey + 1 else cur.viewfinderRebindKey
            )
        }
    }

    fun toggleHdr() {
        if (_uiState.value.cameraMode != CameraMode.PHOTO) return
        val next = !_uiState.value.isHdrEnabled
        preferencesRepo.saveHdrEnabled(next)
        if (!next) {
            isHdrHardwareExtensionActive = false
        }
        _uiState.update { it.copy(isHdrEnabled = next) }
    }

    fun toggleWatermark() {
        val current = _uiState.value.watermarkConfig
        val next = current.copy(isEnabled = !current.isEnabled)
        preferencesRepo.saveWatermarkConfig(next)
        _uiState.update { it.copy(watermarkConfig = next) }
    }

    fun setWatermarkStyle(style: WatermarkStyle) {
        val current = _uiState.value.watermarkConfig
        val next = current.copy(style = style)
        preferencesRepo.saveWatermarkConfig(next)
        _uiState.update { it.copy(watermarkConfig = next) }
    }

    fun setWatermarkCustomText(text: String) {
        val current = _uiState.value.watermarkConfig
        val next = current.copy(customText = text)
        preferencesRepo.saveWatermarkConfig(next)
        _uiState.update { it.copy(watermarkConfig = next) }
    }

    fun setWatermarkPosition(position: WatermarkPosition) {
        val current = _uiState.value.watermarkConfig
        val next = current.copy(position = position)
        preferencesRepo.saveWatermarkConfig(next)
        _uiState.update { it.copy(watermarkConfig = next) }
    }

    fun openWatermarkStudio() {
        dismissScreenFlash()
        val presets = preferencesRepo.getWatermarkPresets()
        _uiState.update {
            it.copy(
                isWatermarkStudioOpen = true,
                isSettingsOpen = false,
                postCaptureWatermarkTarget = null,
                editorWatermarkTarget = null,
                watermarkPresets = presets
            )
        }
    }

    private fun cleanupEditorWatermarkTempFiles() {
        try {
            val dir = appContext.cacheDir ?: return
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("studo_editor_watermark_") && f.name.endsWith(".jpg")) {
                    f.delete()
                }
            }
        } catch (_: Throwable) {}
    }

    private fun cleanupOrphanedExportTempFiles() {
        try {
            val dir = appContext.cacheDir ?: return
            val protectedExtPath = _uiState.value.activeEditorDraft?.externalTempFilePath
            val staleCutoffMs = System.currentTimeMillis() - 5L * 60L * 1000L
            dir.listFiles()?.forEach { f ->
                if (!f.isFile) return@forEach
                if (protectedExtPath != null && f.absolutePath == protectedExtPath) return@forEach
                val name = f.name
                val isEditorWm = name.startsWith("studo_editor_watermark_") && name.endsWith(".jpg")
                val isStaleExport = (
                    name.startsWith("studo_clean_export_") ||
                        name.startsWith("studo_wm_export_") ||
                        name.startsWith("studo_portrait_export_") ||
                        name.startsWith("studo_ext_edit_") ||
                        name.startsWith("studo_proc_") ||
                        name.startsWith("mmap_in_") ||
                        name.startsWith("mmap_out_") ||
                        name.startsWith("zoom_src_")
                    ) && f.lastModified() < staleCutoffMs
                if (isEditorWm || isStaleExport) {
                    f.delete()
                }
            }
        } catch (_: Throwable) {}
    }

    fun openWatermarkStudioFromEditor(snapshot: com.example.editor.PhotoEditSnapshot) {
        val currentUri = _uiState.value.editingPhotoUri ?: return
        val isImported = _uiState.value.isEditingPhotoImported
        viewModelScope.launch(Dispatchers.IO) {
            val res = com.example.editor.PhotoProcessingEngine.renderEditedBitmapToTempFile(
                context = appContext,
                sourceUri = currentUri,
                snapshot = snapshot,
                isImportedPhoto = isImported
            )
            if (res != null && res.file.exists()) {
                val meta = com.example.util.CameraMetadataUtil.fromUri(
                    context = appContext,
                    uri = currentUri,
                    width = res.width,
                    height = res.height,
                    allowDeviceFallback = !isImported
                )
                val baseConfig = snapshot.watermarkConfig ?: _uiState.value.watermarkConfig.let {
                    if (it.isEnabled) it else it.copy(isEnabled = true)
                }
                val target = com.example.model.EditorWatermarkTarget(
                    sessionId = "editor_wm_${System.nanoTime()}",
                    sourceUri = currentUri,
                    previewFilePath = res.file.absolutePath,
                    width = res.width,
                    height = res.height,
                    initialConfig = baseConfig,
                    isImportedPhoto = isImported,
                    metadata = meta
                )
                val presets = preferencesRepo.getWatermarkPresets()
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            postCaptureWatermarkTarget = null,
                            editorWatermarkTarget = target,
                            watermarkPresets = presets,
                            isWatermarkStudioOpen = true,
                            isSettingsOpen = false
                        )
                    }
                }
            } else {
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(userMessage = "Unable to prepare photo for Watermark Studio")
                    }
                }
            }
        }
    }

    fun saveWatermarkFromEditorSession(config: WatermarkConfig) {
        cleanupEditorWatermarkTempFiles()
        _uiState.update {
            it.copy(
                isWatermarkStudioOpen = false,
                editorWatermarkTarget = null,
                pendingEditorWatermarkResult = com.example.model.PendingEditorWatermarkResult(
                    eventId = System.nanoTime(),
                    config = config
                )
            )
        }
    }

    fun consumePendingEditorWatermarkResult(eventId: Long) {
        _uiState.update { cur ->
            if (cur.pendingEditorWatermarkResult?.eventId == eventId) {
                cur.copy(pendingEditorWatermarkResult = null)
            } else {
                cur
            }
        }
    }

    fun closeWatermarkStudio() {
        val target = _uiState.value.postCaptureWatermarkTarget
        if (target != null) {
            privateOriginalStorage.unmarkOriginalActive(target.originalId)
        }
        if (_uiState.value.editorWatermarkTarget != null) {
            cleanupEditorWatermarkTempFiles()
        }
        _uiState.update {
            it.copy(
                isWatermarkStudioOpen = false,
                postCaptureWatermarkTarget = null,
                editorWatermarkTarget = null,
                isPostCaptureSaving = false
            )
        }
    }

    private fun handlePrivateStorageEvictionNotice(eviction: com.example.data.CacheEvictionResult) {
        refreshPrivateStorageStats()
        if (eviction.evictedCount > 0) {
            val freedStr = com.example.data.PrivateOriginalStorageManager.formatStorageSize(eviction.freedBytes)
            _uiState.update {
                it.copy(
                    userMessage = "Storage cache limit reached: automatically deleted ${eviction.evictedCount} oldest private original(s) ($freedStr). Gallery photos remain safe."
                )
            }
        }
    }

    fun refreshPrivateStorageStats() {
        val limitBytes = _uiState.value.watermarkCacheLimit.limitBytes
        val stats = com.example.model.PrivateOriginalStorageStats(
            maxBytes = limitBytes,
            usedBytes = privateOriginalStorage.getUsedStorageBytes(),
            originalCount = privateOriginalStorage.getRetainedOriginalsCount()
        )
        _uiState.update { it.copy(privateOriginalStorageStats = stats) }
    }

    fun setPostCaptureWatermarkEditing(
        enabled: Boolean,
        selectedLimit: com.example.model.WatermarkCacheLimit? = null
    ) {
        preferencesRepo.savePostCaptureWatermarkEditingEnabled(enabled)
        if (selectedLimit != null) {
            preferencesRepo.saveWatermarkCacheLimit(selectedLimit)
            preferencesRepo.markWatermarkCacheLimitConfigured()
        }
        val activeLimit = selectedLimit ?: _uiState.value.watermarkCacheLimit
        val isConfigured = if (selectedLimit != null) true else preferencesRepo.isWatermarkCacheLimitConfigured()

        _uiState.update {
            it.copy(
                isPostCaptureWatermarkEditingEnabled = enabled,
                isWatermarkCacheLimitConfigured = isConfigured,
                watermarkCacheLimit = activeLimit,
                privateOriginalStorageStats = it.privateOriginalStorageStats.copy(maxBytes = activeLimit.limitBytes)
            )
        }

        if (selectedLimit != null) {
            viewModelScope.launch(Dispatchers.IO) {
                val eviction = privateOriginalStorage.enforceCacheLimit(selectedLimit)
                withContext(Dispatchers.Main) {
                    refreshPrivateStorageStats()
                    if (eviction.evictedCount > 0) {
                        val freedStr = com.example.data.PrivateOriginalStorageManager.formatStorageSize(eviction.freedBytes)
                        _uiState.update {
                            it.copy(
                                userMessage = "Post-capture watermark editing enabled (${selectedLimit.displayName} cache). Automatically cleared ${eviction.evictedCount} oldest private original(s) ($freedStr)."
                            )
                        }
                    } else if (enabled) {
                        _uiState.update {
                            it.copy(
                                userMessage = "Post-capture watermark editing ON (${selectedLimit.displayName} private cache limit)"
                            )
                        }
                    }
                }
            }
        }
    }

    fun setWatermarkCacheLimit(limit: com.example.model.WatermarkCacheLimit) {
        preferencesRepo.saveWatermarkCacheLimit(limit)
        preferencesRepo.markWatermarkCacheLimitConfigured()
        _uiState.update {
            it.copy(
                watermarkCacheLimit = limit,
                isWatermarkCacheLimitConfigured = true,
                privateOriginalStorageStats = it.privateOriginalStorageStats.copy(maxBytes = limit.limitBytes)
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val eviction = privateOriginalStorage.enforceCacheLimit(limit)
            withContext(Dispatchers.Main) {
                refreshPrivateStorageStats()
                if (eviction.evictedCount > 0) {
                    val freedStr = com.example.data.PrivateOriginalStorageManager.formatStorageSize(eviction.freedBytes)
                    _uiState.update {
                        it.copy(
                            userMessage = "Cache limit set to ${limit.displayName}. Automatically deleted ${eviction.evictedCount} oldest private original(s) ($freedStr). Gallery photos were kept safe."
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(userMessage = "Private original cache limit updated to ${limit.displayName}")
                    }
                }
            }
        }
    }

    fun clearAllPrivateOriginals() {
        viewModelScope.launch(Dispatchers.IO) {
            val result = privateOriginalStorage.clearAllOriginals()
            withContext(Dispatchers.Main) {
                refreshPrivateStorageStats()
                val freedStr = com.example.data.PrivateOriginalStorageManager.formatStorageSize(result.freedBytes)
                val msg = if (result.evictedCount > 0) {
                    "Cleared ${result.evictedCount} private original(s) ($freedStr). Gallery photos remain safe."
                } else {
                    "No private originals to clear."
                }
                _uiState.update { it.copy(userMessage = msg) }
            }
        }
    }

    fun requestEditWatermark(item: com.example.model.MediaItem) {
        if (item.isVideo) return
        viewModelScope.launch(Dispatchers.IO) {
            when (val resolved = privateOriginalStorage.resolveForGalleryUri(item.uri)) {
                is com.example.data.ResolvedOriginalResult.Available -> {
                    privateOriginalStorage.markOriginalActive(resolved.entry.originalId)
                    val target = com.example.model.PostCaptureWatermarkTarget(
                        galleryUri = item.uri,
                        originalId = resolved.entry.originalId,
                        originalFilePath = resolved.file.absolutePath,
                        width = resolved.entry.width,
                        height = resolved.entry.height,
                        associatedConfig = resolved.watermarkConfig,
                        iso = resolved.metadata.iso,
                        shutterSpeed = resolved.metadata.shutterSpeed,
                        aperture = resolved.metadata.aperture,
                        focalLength = resolved.metadata.focalLength,
                        dateTimeFormatted = resolved.metadata.dateTimeFormatted,
                        deviceModel = resolved.metadata.deviceModel,
                        lensInfo = resolved.metadata.lensInfo,
                        resolutionText = resolved.metadata.resolutionText,
                        manufacturer = resolved.metadata.manufacturer,
                        modelOnly = resolved.metadata.modelOnly
                    )
                    val presets = preferencesRepo.getWatermarkPresets()
                    withContext(Dispatchers.Main) {
                        _uiState.update {
                            it.copy(
                                postCaptureWatermarkTarget = target,
                                editorWatermarkTarget = null,
                                watermarkOriginalUnavailableMessage = null,
                                watermarkOriginalUnavailableUri = null,
                                watermarkPresets = presets,
                                isWatermarkStudioOpen = true,
                                isSettingsOpen = false
                            )
                        }
                    }
                }
                is com.example.data.ResolvedOriginalResult.Unavailable -> {
                    withContext(Dispatchers.Main) {
                        _uiState.update {
                            it.copy(
                                watermarkOriginalUnavailableMessage = resolved.reason,
                                watermarkOriginalUnavailableUri = item.uri
                            )
                        }
                    }
                }
            }
        }
    }

    fun dismissWatermarkOriginalUnavailableDialog() {
        _uiState.update {
            it.copy(
                watermarkOriginalUnavailableMessage = null,
                watermarkOriginalUnavailableUri = null
            )
        }
    }

    fun savePostCaptureUpdateExisting(config: WatermarkConfig) {
        val target = _uiState.value.postCaptureWatermarkTarget ?: return
        if (_uiState.value.isPostCaptureSaving) return
        _uiState.update { it.copy(isPostCaptureSaving = true) }

        com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave("post_watermark_update") {
            val exportRes = privateOriginalStorage.updateExistingGalleryPhoto(
                galleryUri = target.galleryUri,
                originalId = target.originalId,
                config = config,
                isSaveLocation = _uiState.value.isSaveLocationEnabled
            )
            when (exportRes) {
                is com.example.data.PostCaptureExportResult.Success -> {
                    try {
                        coil.Coil.imageLoader(appContext).memoryCache?.clear()
                    } catch (_: Throwable) {}
                    val refreshedMedia = mediaCaptureManager.getAllMedia()
                    privateOriginalStorage.unmarkOriginalActive(target.originalId)
                    withContext(Dispatchers.Main) {
                        refreshPrivateStorageStats()
                        _uiState.update { cur ->
                            val newIdx = refreshedMedia.indexOfFirst {
                                it.uri == target.galleryUri ||
                                    (it.uri.lastPathSegment != null && it.uri.lastPathSegment == target.galleryUri.lastPathSegment)
                            }.takeIf { it >= 0 } ?: cur.currentGalleryIndex.coerceIn(0, (refreshedMedia.size - 1).coerceAtLeast(0))
                            cur.copy(
                                galleryItems = refreshedMedia,
                                latestMediaItem = refreshedMedia.firstOrNull(),
                                lastCapturedUri = refreshedMedia.firstOrNull()?.uri,
                                currentGalleryIndex = newIdx,
                                galleryMediaRevision = cur.galleryMediaRevision + 1L,
                                isWatermarkStudioOpen = false,
                                postCaptureWatermarkTarget = null,
                                isPostCaptureSaving = false,
                                userMessage = if (config.isEnabled) {
                                    "Updated photo watermark cleanly from original"
                                } else {
                                    "Removed watermark cleanly from existing photo"
                                }
                            )
                        }
                    }
                }
                is com.example.data.PostCaptureExportResult.Failure -> {
                    withContext(Dispatchers.Main) {
                        _uiState.update {
                            it.copy(
                                isPostCaptureSaving = false,
                                userMessage = exportRes.reason
                            )
                        }
                    }
                }
            }
        }
    }

    fun savePostCaptureNewCopy(config: WatermarkConfig) {
        val target = _uiState.value.postCaptureWatermarkTarget ?: return
        if (_uiState.value.isPostCaptureSaving) return
        _uiState.update { it.copy(isPostCaptureSaving = true) }

        com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave("post_watermark_copy") {
            val exportRes = privateOriginalStorage.saveNewGalleryCopyFromOriginal(
                originalId = target.originalId,
                config = config,
                isSaveLocation = _uiState.value.isSaveLocationEnabled
            )
            when (exportRes) {
                is com.example.data.PostCaptureExportResult.Success -> {
                    val refreshedMedia = mediaCaptureManager.getAllMedia()
                    privateOriginalStorage.unmarkOriginalActive(target.originalId)
                    com.example.data.AppCaptureSaveCoordinator.notifyMediaCommitted(
                        uri = exportRes.galleryUri,
                        isVideo = false,
                        displayName = "StuDO_WM_COPY.jpg"
                    )
                    withContext(Dispatchers.Main) {
                        refreshPrivateStorageStats()
                        lastConfirmedThumbUri = exportRes.galleryUri
                        _uiState.update { cur ->
                            val newIdx = refreshedMedia.indexOfFirst { it.uri == exportRes.galleryUri }.coerceAtLeast(0)
                            cur.copy(
                                galleryItems = refreshedMedia,
                                latestMediaItem = refreshedMedia.firstOrNull(),
                                currentGalleryIndex = if (refreshedMedia.isNotEmpty()) newIdx else 0,
                                lastCapturedUri = refreshedMedia.firstOrNull()?.uri ?: exportRes.galleryUri,
                                selectedQuickPhotoUri = exportRes.galleryUri,
                                galleryMediaRevision = cur.galleryMediaRevision + 1L,
                                thumbnailSaveConfirmTrigger = System.currentTimeMillis(),
                                isWatermarkStudioOpen = false,
                                postCaptureWatermarkTarget = null,
                                isPostCaptureSaving = false,
                                userMessage = if (config.isEnabled) {
                                    "Saved new watermarked copy to gallery"
                                } else {
                                    "Saved clean unwatermarked copy to gallery"
                                }
                            )
                        }
                    }
                }
                is com.example.data.PostCaptureExportResult.Failure -> {
                    withContext(Dispatchers.Main) {
                        _uiState.update {
                            it.copy(
                                isPostCaptureSaving = false,
                                userMessage = exportRes.reason
                            )
                        }
                    }
                }
            }
        }
    }

    fun savePostCaptureUnwatermarkedCopy() {
        val target = _uiState.value.postCaptureWatermarkTarget ?: return
        savePostCaptureNewCopy(target.associatedConfig.copy(isEnabled = false))
    }

    fun saveWatermarkConfig(config: WatermarkConfig) {
        preferencesRepo.saveWatermarkConfig(config)
        _uiState.update {
            it.copy(
                watermarkConfig = config,
                isWatermarkStudioOpen = false,
                editorWatermarkTarget = null,
                userMessage = "Watermark settings saved"
            )
        }
    }

    fun saveWatermarkPreset(name: String, config: WatermarkConfig) {
        val newPreset = com.example.model.WatermarkPreset(
            id = java.util.UUID.randomUUID().toString(),
            name = name.ifBlank { "Custom Preset" },
            config = config
        )
        val updated = _uiState.value.watermarkPresets + newPreset
        preferencesRepo.saveWatermarkPresets(updated)
        _uiState.update {
            it.copy(
                watermarkPresets = updated,
                userMessage = "Preset \"${newPreset.name}\" saved"
            )
        }
    }

    fun deleteWatermarkPreset(presetId: String) {
        val updated = _uiState.value.watermarkPresets.filterNot { it.id == presetId }
        preferencesRepo.saveWatermarkPresets(updated)
        _uiState.update {
            it.copy(
                watermarkPresets = updated,
                userMessage = "Preset deleted"
            )
        }
    }

    // Video Pro Settings
    fun setVideoQuality(quality: VideoQualityOption) {
        preferencesRepo.saveVideoQuality(quality)
        val isFront = (_uiState.value.lensFacing == CameraSelector.LENS_FACING_FRONT)
        val cap = getActiveLensCapability(isFront)
        val validFps = cap?.getSupportedFpsForQuality(quality) ?: _uiState.value.supportedVideoFps
        val currentFps = _uiState.value.videoFps
        val effectiveFps = if (validFps.contains(currentFps)) currentFps else (validFps.firstOrNull() ?: VideoFpsOption.FPS_AUTO)
        preferencesRepo.saveVideoFps(effectiveFps)
        _uiState.update {
            it.copy(
                videoQuality = quality,
                supportedVideoFps = validFps,
                videoFps = effectiveFps,
                viewfinderRebindKey = if (it.cameraMode == CameraMode.VIDEO) it.viewfinderRebindKey + 1 else it.viewfinderRebindKey
            )
        }
        applyVideoSettingsToCamera()
    }

    fun setVideoFps(fps: VideoFpsOption) {
        val isFront = (_uiState.value.lensFacing == CameraSelector.LENS_FACING_FRONT)
        val cap = getActiveLensCapability(isFront)
        if (cap != null) {
            val supported = cap.getSupportedFpsForQuality(_uiState.value.videoQuality)
            if (supported.isNotEmpty() && !supported.contains(fps)) return
        }
        preferencesRepo.saveVideoFps(fps)
        _uiState.update {
            val changed = it.videoFps != fps
            it.copy(
                videoFps = fps,
                viewfinderRebindKey = if (changed && it.cameraMode == CameraMode.VIDEO) it.viewfinderRebindKey + 1 else it.viewfinderRebindKey
            )
        }
        applyVideoSettingsToCamera()
    }

    fun cycleVideoQualityAndFps() {
        val qualities = _uiState.value.supportedVideoQualities
        if (qualities.isEmpty()) return
        triggerHapticFeedback()
        val currentQ = _uiState.value.videoQuality
        val nextQIndex = (qualities.indexOf(currentQ) + 1) % qualities.size
        val nextQ = qualities[nextQIndex]
        setVideoQuality(nextQ)
    }

    fun cycleVideoFps() {
        val fpsList = _uiState.value.supportedVideoFps
        if (fpsList.isEmpty()) return
        triggerHapticFeedback()
        val currentFps = _uiState.value.videoFps
        val nextIndex = (fpsList.indexOf(currentFps) + 1) % fpsList.size
        setVideoFps(fpsList[nextIndex])
    }

    fun toggleVideoStabilization() {
        val next = !_uiState.value.isVideoStabilizationEnabled
        preferencesRepo.saveVideoStabilizationEnabled(next)
        triggerHapticFeedback()
        _uiState.update {
            it.copy(
                isVideoStabilizationEnabled = next,
                viewfinderRebindKey = if (it.cameraMode == CameraMode.VIDEO) it.viewfinderRebindKey + 1 else it.viewfinderRebindKey,
                userMessage = if (next) "Video Stabilization ON" else "Video Stabilization OFF"
            )
        }
        applyVideoSettingsToCamera()
    }

    fun setVideoCodec(codec: VideoCodecOption) {
        val support = com.example.util.VideoEncoderUtil.detectVideoEncoderSupport()
        if (support.canEncodeVideo && !com.example.util.VideoEncoderUtil.supportsStandardMime(support, codec.mimeType)) {
            _uiState.update { it.copy(userMessage = "${codec.displayName} encoder unavailable on this device") }
            return
        }
        preferencesRepo.saveVideoCodec(codec)
        _uiState.update {
            val changed = it.videoCodec != codec
            it.copy(
                videoCodec = codec,
                viewfinderRebindKey = if (changed && it.cameraMode == CameraMode.VIDEO) it.viewfinderRebindKey + 1 else it.viewfinderRebindKey
            )
        }
    }

    fun toggleVideoSettingsPanel() {
        if (_uiState.value.cameraMode != CameraMode.VIDEO) return
        setActiveCameraPanel(com.example.model.ActiveCameraPanel.VIDEO_SETTINGS)
    }

    fun dismissVideoSettingsPanel() {
        if (_uiState.value.activeCameraPanel == com.example.model.ActiveCameraPanel.VIDEO_SETTINGS) {
            setActiveCameraPanel(com.example.model.ActiveCameraPanel.NONE)
        }
    }

    @androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
    fun applyVideoSettingsToCamera() {
        val control = activeCameraControl ?: return
        if (!_uiState.value.isVideoSessionMode) return

        try {
            val c2Control = androidx.camera.camera2.interop.Camera2CameraControl.from(control)
            val builder = androidx.camera.camera2.interop.CaptureRequestOptions.Builder()

            // 1. Video Stabilization (EIS)
            if (_uiState.value.isVideoStabilizationEnabled && _uiState.value.isVideoStabilizationSupported) {
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
                )
            } else {
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
                )
            }

            // 2. Optical Image Stabilization (OIS)
            val isFront = (_uiState.value.lensFacing == CameraSelector.LENS_FACING_FRONT)
            val cap = getActiveLensCapability(isFront)
            if (cap?.isOisSupported == true) {
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    android.hardware.camera2.CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                )
            }

            // 3. Target Frame Rate Range
            if (_uiState.value.cameraMode == CameraMode.SLOW_MOTION) {
                val info = activeCameraInfo
                val hsRange = if (info != null) {
                    com.example.mode.SlowMotionModeController.resolveBestTargetFpsRange(
                        info,
                        _uiState.value.selectedSlowMotionFps
                    )
                } else {
                    null
                }
                if (hsRange != null) {
                    builder.setCaptureRequestOption(
                        android.hardware.camera2.CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                        hsRange
                    )
                }
            } else {
                val fpsRanges = cap?.targetFpsRanges ?: emptyList()
                when (_uiState.value.videoFps) {
                    VideoFpsOption.FPS_120 -> {
                        val targetRange = fpsRanges.firstOrNull { it.lower >= 120 && it.upper >= 120 }
                            ?: fpsRanges.firstOrNull { it.upper >= 120 }
                            ?: android.util.Range(120, 120)
                        builder.setCaptureRequestOption(
                            android.hardware.camera2.CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                            targetRange
                        )
                    }
                    VideoFpsOption.FPS_60 -> {
                        val targetRange = fpsRanges.firstOrNull { it.lower >= 60 && it.upper >= 60 }
                            ?: fpsRanges.firstOrNull { it.upper >= 60 }
                            ?: android.util.Range(30, 60)
                        builder.setCaptureRequestOption(
                            android.hardware.camera2.CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                            targetRange
                        )
                    }
                    VideoFpsOption.FPS_30 -> {
                        val targetRange = fpsRanges.firstOrNull { it.lower == 30 && it.upper == 30 }
                            ?: fpsRanges.firstOrNull { it.upper == 30 }
                            ?: android.util.Range(30, 30)
                        builder.setCaptureRequestOption(
                            android.hardware.camera2.CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                            targetRange
                        )
                    }
                    VideoFpsOption.FPS_24 -> {
                        val targetRange = fpsRanges.firstOrNull { it.lower == 24 && it.upper == 24 }
                            ?: fpsRanges.firstOrNull { it.upper == 24 }
                            ?: fpsRanges.firstOrNull { it.lower <= 24 && it.upper >= 24 }
                        if (targetRange != null) {
                            builder.setCaptureRequestOption(
                                android.hardware.camera2.CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                                targetRange
                            )
                        }
                    }
                    VideoFpsOption.FPS_AUTO -> {
                        // Default AE range
                    }
                }
            }

            c2Control.setCaptureRequestOptions(builder.build())
        } catch (e: Exception) {
            android.util.Log.w("CameraViewModel", "Error applying video settings to preview: ${e.message}")
        }
    }

    // General & Hardware Settings
    fun toggleSelfieMirror() {
        val next = !_uiState.value.isSelfieMirrorEnabled
        preferencesRepo.saveSelfieMirrorEnabled(next)
        _uiState.update { it.copy(isSelfieMirrorEnabled = next) }
    }

    fun syncLocationPermission(isGranted: Boolean) {
        val effectiveEnabled = _uiState.value.isSaveLocationEnabled && isGranted
        if (_uiState.value.hasLocationPermission != isGranted || _uiState.value.isSaveLocationEnabled != effectiveEnabled) {
            if (!isGranted && _uiState.value.isSaveLocationEnabled) {
                preferencesRepo.saveSaveLocationEnabled(false)
            }
            _uiState.update {
                it.copy(
                    hasLocationPermission = isGranted,
                    isSaveLocationEnabled = effectiveEnabled
                )
            }
        }
    }

    fun toggleSaveLocation(enable: Boolean) {
        preferencesRepo.saveSaveLocationEnabled(enable)
        _uiState.update { it.copy(isSaveLocationEnabled = enable, hasLocationPermission = enable || it.hasLocationPermission) }
    }

    fun toggleHapticFeedback() {
        val next = !_uiState.value.isHapticFeedbackEnabled
        preferencesRepo.saveHapticFeedbackEnabled(next)
        _uiState.update { it.copy(isHapticFeedbackEnabled = next) }
    }

    fun toggleKeepScreenAwake() {
        val next = !_uiState.value.isKeepScreenAwakeEnabled
        preferencesRepo.saveKeepScreenAwakeEnabled(next)
        _uiState.update { it.copy(isKeepScreenAwakeEnabled = next) }
    }

    fun setVolumeKeyAction(action: VolumeKeyAction) {
        preferencesRepo.saveVolumeKeyAction(action)
        _uiState.update { it.copy(volumeKeyAction = action) }
    }

    fun triggerClockTickHaptic() {
        if (!_uiState.value.isHapticFeedbackEnabled) return
        try {
            val app = getApplication<Application>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibratorManager?.defaultVibrator?.vibrate(
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    vibrator?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(12)
                }
            }
        } catch (_: Throwable) {}
    }

    fun triggerHeavyClickHaptic() {
        if (!_uiState.value.isHapticFeedbackEnabled) return
        try {
            val app = getApplication<Application>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibratorManager?.defaultVibrator?.vibrate(
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    vibrator?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(35)
                }
            }
        } catch (_: Throwable) {}
    }

    fun triggerHapticFeedback() {
        if (!_uiState.value.isHapticFeedbackEnabled) return
        try {
            val app = getApplication<Application>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibratorManager?.defaultVibrator?.vibrate(
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(25)
                }
            }
        } catch (_: Throwable) {}
    }

    private var isVolumeDownSportsBurstHeld = false

    fun handleVolumeKey(
        isVolumeUp: Boolean,
        mediaCaptureManager: MediaCaptureManager,
        isRepeat: Boolean = false
    ): Boolean {
        val state = _uiState.value
        val hasModalOverlay = state.isPhotoEditorOpen ||
            state.isGalleryOpen ||
            state.isRecycleBinOpen ||
            state.isSettingsOpen ||
            state.isWatermarkStudioOpen ||
            state.isDiagnosticsDialogOpen
        if (hasModalOverlay) return false

        return when (state.volumeKeyAction) {
            VolumeKeyAction.SHUTTER -> {
                if (isRepeat) return true
                if (!isVolumeUp && state.cameraMode == CameraMode.SPORTS) {
                    isVolumeDownSportsBurstHeld = true
                    onShutterPress(mediaCaptureManager)
                    triggerHapticFeedback()
                    true
                } else {
                    onShutterTrigger(mediaCaptureManager)
                    triggerHapticFeedback()
                    true
                }
            }
            VolumeKeyAction.ZOOM -> {
                val current = state.zoomRatio
                val step = 0.5f
                val target = if (isVolumeUp) current + step else current - step
                setZoomRatio(target)
                triggerHapticFeedback()
                true
            }
            VolumeKeyAction.SYSTEM -> false
        }
    }

    fun handleVolumeKeyUp(isVolumeUp: Boolean): Boolean {
        if (!isVolumeUp && isVolumeDownSportsBurstHeld) {
            isVolumeDownSportsBurstHeld = false
            onShutterRelease()
            return true
        }
        val state = _uiState.value
        val hasModalOverlay = state.isPhotoEditorOpen ||
            state.isGalleryOpen ||
            state.isRecycleBinOpen ||
            state.isSettingsOpen ||
            state.isWatermarkStudioOpen ||
            state.isDiagnosticsDialogOpen
        if (hasModalOverlay) return false

        return state.volumeKeyAction != VolumeKeyAction.SYSTEM
    }

    fun setRawCaptureMode(mode: com.example.model.RawCaptureMode) {
        preferencesRepo.saveRawCaptureMode(mode)
        _uiState.update { it.copy(rawCaptureMode = mode) }
    }

    fun cycleRawModeFromTopBar() {
        if (_uiState.value.cameraMode == CameraMode.PORTRAIT ||
            _uiState.value.cameraMode == CameraMode.NIGHT
        ) {
            return
        }
        if (!_uiState.value.isRawSupportedOnCurrentLens) {
            _uiState.update { it.copy(userMessage = "RAW capture is not supported by this camera sensor") }
            return
        }
        val nextMode = when (_uiState.value.rawCaptureMode) {
            com.example.model.RawCaptureMode.OFF -> com.example.model.RawCaptureMode.DNG_ONLY
            com.example.model.RawCaptureMode.DNG_ONLY -> com.example.model.RawCaptureMode.JPEG_AND_DNG
            com.example.model.RawCaptureMode.JPEG_AND_DNG -> com.example.model.RawCaptureMode.OFF
        }
        setRawCaptureMode(nextMode)
        val modeLabel = when (nextMode) {
            com.example.model.RawCaptureMode.OFF -> "JPEG Only"
            com.example.model.RawCaptureMode.DNG_ONLY -> "RAW (DNG Only)"
            com.example.model.RawCaptureMode.JPEG_AND_DNG -> "RAW + JPEG"
        }
        _uiState.update { it.copy(userMessage = "Capture Format: $modeLabel") }
    }

    fun setActiveProTab(tab: com.example.model.ProControlTab) {
        _uiState.update { current ->
            val nextTab = if (current.activeProTab == tab) com.example.model.ProControlTab.NONE else tab
            val opening = nextTab != com.example.model.ProControlTab.NONE
            current.copy(
                activeProTab = nextTab,
                activeProAssistPopover = if (opening) com.example.model.ProAssistPopover.NONE else current.activeProAssistPopover,
                activeCameraPanel = if (opening) com.example.model.ActiveCameraPanel.NONE else current.activeCameraPanel,
                isFilterSelectorOpen = if (opening) false else current.isFilterSelectorOpen,
                isQuickSettingsOpen = if (opening) false else current.isQuickSettingsOpen,
                isVideoSettingsPanelOpen = if (opening) false else current.isVideoSettingsPanelOpen
            )
        }
    }

    fun toggleFocusPeaking() {
        val updated = _uiState.updateAndGet { current ->
            val nextEnabled = !current.isFocusPeakingEnabled
            current.copy(isFocusPeakingEnabled = nextEnabled)
        }
        if (!updated.isProFocusPeakingOverlayVisible && !updated.isProZebraOverlayVisible) {
            _proAssistFrame.value = null
        }
    }

    fun toggleZebraStripes() {
        val updated = _uiState.updateAndGet { current ->
            val nextEnabled = !current.isZebraStripesEnabled
            current.copy(isZebraStripesEnabled = nextEnabled)
        }
        if (!updated.isProFocusPeakingOverlayVisible && !updated.isProZebraOverlayVisible) {
            _proAssistFrame.value = null
        }
    }

    fun setActiveProAssistPopover(popover: com.example.model.ProAssistPopover) {
        _uiState.update { current ->
            val nextPopover = if (current.activeProAssistPopover == popover) {
                com.example.model.ProAssistPopover.NONE
            } else {
                popover
            }
            val opening = nextPopover != com.example.model.ProAssistPopover.NONE
            current.copy(
                activeProAssistPopover = nextPopover,
                activeCameraPanel = if (opening) com.example.model.ActiveCameraPanel.NONE else current.activeCameraPanel,
                isFilterSelectorOpen = if (opening) false else current.isFilterSelectorOpen,
                isQuickSettingsOpen = if (opening) false else current.isQuickSettingsOpen,
                isVideoSettingsPanelOpen = if (opening) false else current.isVideoSettingsPanelOpen
            )
        }
    }

    fun setFocusPeakingColor(color: com.example.model.FocusPeakingColor) {
        preferencesRepo.saveFocusPeakingColor(color)
        _uiState.update { it.copy(focusPeakingColor = color) }
    }

    fun setFocusPeakingSensitivity(sensitivity: com.example.model.FocusPeakingSensitivity) {
        preferencesRepo.saveFocusPeakingSensitivity(sensitivity)
        _uiState.update { it.copy(focusPeakingSensitivity = sensitivity) }
    }

    fun setZebraThreshold(threshold: com.example.model.ZebraThreshold) {
        preferencesRepo.saveZebraThreshold(threshold)
        _uiState.update { it.copy(zebraThreshold = threshold) }
    }

    fun updateProAssistFrame(frame: com.example.util.ProAssistOverlayFrame?) {
        _proAssistFrame.value = frame
    }

    fun setProIso(iso: Int?) {
        val caps = _uiState.value.proCapabilities
        val clampedIso = iso?.coerceIn(caps.minIso, caps.maxIso.coerceAtLeast(caps.minIso))
        _uiState.update { current ->
            current.copy(proSettings = current.proSettings.copy(iso = clampedIso))
        }
        applyProSettingsToPreview()
    }

    fun setProShutter(nanos: Long?) {
        val caps = _uiState.value.proCapabilities
        val clampedShutter = nanos?.coerceIn(caps.minShutterNanos, caps.maxShutterNanos.coerceAtLeast(caps.minShutterNanos))
        _uiState.update { current ->
            current.copy(proSettings = current.proSettings.copy(shutterSpeedNanos = clampedShutter))
        }
        applyProSettingsToPreview()
    }

    fun setProEv(ev: Int) {
        val caps = _uiState.value.proCapabilities
        val clampedEv = ev.coerceIn(caps.minEv, caps.maxEv.coerceAtLeast(caps.minEv))
        _uiState.update { current ->
            current.copy(proSettings = current.proSettings.copy(evCompensation = clampedEv))
        }
        try {
            activeCameraControl?.setExposureCompensationIndex(clampedEv)
        } catch (_: Exception) {}
        applyProSettingsToPreview()
    }

    fun setProFocus(distance: Float?, isManual: Boolean) {
        val proCaps = _uiState.value.proCapabilities
        val effectiveManual = isManual && proCaps.isManualFocusSupported
        val effectiveDist = if (effectiveManual) {
            distance?.coerceIn(0f, proCaps.maxFocusDistance.coerceAtLeast(0.01f))
        } else {
            null
        }
        _uiState.update { current ->
            current.copy(proSettings = current.proSettings.copy(isManualFocus = effectiveManual, focusDistance = effectiveDist))
        }
        applyProSettingsToPreview()
    }

    fun setProWhiteBalance(wb: com.example.model.ProWhitebalanceMode) {
        _uiState.update { current ->
            current.copy(
                proSettings = current.proSettings.copy(
                    whiteBalance = wb,
                    wbKelvin = wb.defaultKelvin
                )
            )
        }
        applyProSettingsToPreview()
    }

    fun setProWhiteBalanceKelvin(kelvin: Int?) {
        val caps = _uiState.value.proCapabilities
        if (kelvin == null) {
            _uiState.update { current ->
                current.copy(
                    proSettings = current.proSettings.copy(
                        whiteBalance = com.example.model.ProWhitebalanceMode.AUTO,
                        wbKelvin = null
                    )
                )
            }
        } else {
            val snapped = com.example.model.ProWhiteBalanceMapper.snapKelvin(
                kelvin = kelvin,
                minK = caps.minKelvin,
                maxK = caps.maxKelvin,
                stepK = caps.kelvinStep
            )
            val closestMode = com.example.model.ProWhitebalanceMode.values()
                .filter { it.defaultKelvin != null }
                .minByOrNull { abs((it.defaultKelvin ?: 5500) - snapped) }
                ?: com.example.model.ProWhitebalanceMode.DAYLIGHT
            _uiState.update { current ->
                current.copy(
                    proSettings = current.proSettings.copy(
                        whiteBalance = closestMode,
                        wbKelvin = snapped
                    )
                )
            }
        }
        applyProSettingsToPreview()
    }

    fun resetProSettings() {
        proPreviewThrottleJob?.cancel()
        proPreviewThrottleJob = null
        lastProPreviewApplyNs = 0L
        _uiState.update { current ->
            current.copy(
                proSettings = com.example.model.ProCameraSettings(),
                activeProTab = com.example.model.ProControlTab.NONE,
                activeProAssistPopover = com.example.model.ProAssistPopover.NONE
            )
        }
        try {
            activeCameraControl?.setExposureCompensationIndex(0)
        } catch (_: Exception) {}
        clearProSettingsFromPreview()
        if (_uiState.value.cameraMode == CameraMode.PRO) {
            applyProSettingsToPreview(immediate = true)
        }
    }

    fun applyProSettingsToPreview(immediate: Boolean = false) {
        val control = activeCameraControl ?: return
        if (_uiState.value.cameraMode != CameraMode.PRO) return

        val nowNs = System.nanoTime()
        if (immediate || (nowNs - lastProPreviewApplyNs) >= PRO_PREVIEW_APPLY_INTERVAL_NS) {
            proPreviewThrottleJob?.cancel()
            proPreviewThrottleJob = null
            lastProPreviewApplyNs = nowNs
            applyProSettingsToPreviewNow(control)
        } else if (proPreviewThrottleJob?.isActive != true) {
            val waitMs = ((PRO_PREVIEW_APPLY_INTERVAL_NS - (nowNs - lastProPreviewApplyNs)) / 1_000_000L)
                .coerceIn(1L, 34L)
            proPreviewThrottleJob = viewModelScope.launch {
                delay(waitMs)
                val latestControl = activeCameraControl ?: return@launch
                if (_uiState.value.cameraMode == CameraMode.PRO) {
                    lastProPreviewApplyNs = System.nanoTime()
                    applyProSettingsToPreviewNow(latestControl)
                }
            }
        }
    }

    @androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
    private fun applyProSettingsToPreviewNow(control: CameraControl) {
        try {
            val c2Control = androidx.camera.camera2.interop.Camera2CameraControl.from(control)
            val builder = androidx.camera.camera2.interop.CaptureRequestOptions.Builder()
            val state = _uiState.value
            val pro = state.proSettings
            val caps = state.proCapabilities

            // Manual Exposure / ISO / Shutter: whenever either is manual, lock AE_MODE_OFF and
            // provide valid hardware-clamped values for BOTH ISO & ExposureTime so HAL never ignores
            // or drifts exposure during live preview or still ImageCapture.
            if (pro.iso != null || pro.shutterSpeedNanos != null) {
                val safeMaxIso = caps.maxIso.coerceAtLeast(caps.minIso)
                val safeMaxShutter = caps.maxShutterNanos.coerceAtLeast(caps.minShutterNanos)
                val resolvedIso = (pro.iso ?: lastAutoIso.takeIf { it > 0 } ?: 100)
                    .coerceIn(caps.minIso, safeMaxIso)
                val resolvedShutter = (pro.shutterSpeedNanos ?: lastAutoExposureTimeNs.takeIf { it > 0L } ?: 16_666_666L)
                    .coerceIn(caps.minShutterNanos, safeMaxShutter)

                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE,
                    android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE_OFF
                )
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.SENSOR_SENSITIVITY,
                    resolvedIso
                )
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.SENSOR_EXPOSURE_TIME,
                    resolvedShutter
                )
            } else {
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE,
                    android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE_ON
                )
                val clampedEv = pro.evCompensation.coerceIn(caps.minEv, caps.maxEv.coerceAtLeast(caps.minEv))
                try {
                    control.setExposureCompensationIndex(clampedEv)
                } catch (_: Exception) {}
            }

            // Manual Focus: lock AF_MODE_OFF + AF_TRIGGER_IDLE + LENS_FOCUS_DISTANCE so ImageCapture
            // never runs pre-capture AF or moves the lens on shutter press.
            if (pro.isManualFocus && pro.focusDistance != null && caps.isManualFocusSupported) {
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AF_MODE,
                    android.hardware.camera2.CaptureRequest.CONTROL_AF_MODE_OFF
                )
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AF_TRIGGER,
                    android.hardware.camera2.CaptureRequest.CONTROL_AF_TRIGGER_IDLE
                )
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.LENS_FOCUS_DISTANCE,
                    pro.focusDistance.coerceIn(0f, caps.maxFocusDistance.coerceAtLeast(0.01f))
                )
            } else {
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AF_MODE,
                    android.hardware.camera2.CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AF_TRIGGER,
                    android.hardware.camera2.CaptureRequest.CONTROL_AF_TRIGGER_IDLE
                )
            }

            // Manual White Balance: full 2000K..8000K Kelvin gain matrix or clean AWB AUTO restore
            val targetKelvin = pro.effectiveWbKelvin
            if (targetKelvin != null) {
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AWB_MODE,
                    android.hardware.camera2.CaptureRequest.CONTROL_AWB_MODE_OFF
                )
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.COLOR_CORRECTION_MODE,
                    android.hardware.camera2.CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX
                )
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.COLOR_CORRECTION_GAINS,
                    com.example.model.ProWhiteBalanceMapper.toRggbChannelVector(targetKelvin)
                )
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.COLOR_CORRECTION_TRANSFORM,
                    lastAutoColorTransform ?: com.example.model.ProWhiteBalanceMapper.defaultColorSpaceTransform()
                )
            } else {
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AWB_MODE,
                    android.hardware.camera2.CaptureRequest.CONTROL_AWB_MODE_AUTO
                )
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.COLOR_CORRECTION_MODE,
                    android.hardware.camera2.CaptureRequest.COLOR_CORRECTION_MODE_FAST
                )
            }

            c2Control.setCaptureRequestOptions(builder.build())
        } catch (e: Exception) {
            android.util.Log.w("CameraViewModel", "Error applying Pro settings to preview: ${e.message}")
        }
    }

    @androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
    fun clearProSettingsFromPreview() {
        proPreviewThrottleJob?.cancel()
        proPreviewThrottleJob = null
        val control = activeCameraControl ?: return
        try {
            val c2Control = androidx.camera.camera2.interop.Camera2CameraControl.from(control)
            c2Control.clearCaptureRequestOptions()
        } catch (_: Exception) {}
    }

    private companion object {
        private const val PRO_PREVIEW_APPLY_INTERVAL_NS = 33_000_000L
    }

    fun setOemEnhancementMode(mode: com.example.model.OemEnhancementMode) {
        preferencesRepo.saveOemEnhancementMode(mode)
        val activeAdapter = oemRegistry.resolveActiveAdapter(appContext, mode)
        _uiState.update {
            it.copy(
                oemEnhancementMode = mode,
                activeOemAdapterName = activeAdapter.adapterName,
                oemEnhancementSummary = "${activeAdapter.adapterName} (${if (mode == com.example.model.OemEnhancementMode.AUTOMATIC) "Auto" else "Universal"})"
            )
        }
    }

    fun onVersionTapped() {
        developerTapCount++
        if (developerTapCount >= 5) {
            developerTapCount = 0
            triggerHapticFeedback()
            openDiagnostics()
        }
    }

    fun openDiagnostics() {
        val state = _uiState.value
        val activeCamId = if (state.lensFacing == CameraSelector.LENS_FACING_FRONT) {
            getActiveLensCapability(isFront = true)?.cameraId
        } else {
            state.activeRearCameraId ?: getActiveLensCapability(isFront = false)?.cameraId
        }
        val immediate = capabilityDetector.buildImmediateDashboardSnapshot(
            oemMode = state.oemEnhancementMode,
            activeCameraId = activeCamId,
            activeFacing = state.lensFacing,
            capturePriority = state.capturePriority,
            isHdrSettingEnabled = state.isHdrEnabled
        )
        _uiState.update {
            it.copy(
                isDiagnosticsDialogOpen = true,
                diagnosticReportText = immediate.plainTextReport,
                diagnosticsDashboardData = immediate,
                isDiagnosticsProbing = true
            )
        }
        diagnosticsProbeJob?.cancel()
        diagnosticsProbeJob = viewModelScope.launch {
            val probed = try {
                capabilityDetector.probeDiagnosticsDashboard(
                    oemMode = state.oemEnhancementMode,
                    activeCameraId = activeCamId,
                    activeFacing = state.lensFacing,
                    capturePriority = state.capturePriority,
                    isHdrSettingEnabled = state.isHdrEnabled
                )
            } catch (_: Throwable) {
                null
            }
            _uiState.update { cur ->
                if (probed != null) {
                    cur.copy(
                        diagnosticReportText = probed.plainTextReport,
                        diagnosticsDashboardData = probed,
                        isDiagnosticsProbing = false
                    )
                } else {
                    cur.copy(isDiagnosticsProbing = false)
                }
            }
        }
    }

    fun closeDiagnostics() {
        diagnosticsProbeJob?.cancel()
        diagnosticsProbeJob = null
        _uiState.update {
            it.copy(
                isDiagnosticsDialogOpen = false,
                isDiagnosticsProbing = false
            )
        }
    }

    fun toggleQuickSettings() {
        setActiveCameraPanel(com.example.model.ActiveCameraPanel.QUICK_SETTINGS)
    }

    fun dismissQuickSettings() {
        if (_uiState.value.activeCameraPanel == com.example.model.ActiveCameraPanel.QUICK_SETTINGS ||
            _uiState.value.isQuickSettingsOpen
        ) {
            setActiveCameraPanel(com.example.model.ActiveCameraPanel.NONE)
        }
    }

    fun clearUserMessage() {
        _uiState.update { it.copy(userMessage = null) }
    }

    fun updateHistogramBins(bins: List<Float>) {
        _histogramBins.value = bins
        _histogramData.value = if (bins.isEmpty()) {
            com.example.model.HistogramData.Empty
        } else {
            com.example.model.HistogramData(
                lumaBins = bins,
                redBins = bins,
                greenBins = bins,
                blueBins = bins
            )
        }
    }

    fun updateHistogramData(data: com.example.model.HistogramData) {
        _histogramData.value = data
        _histogramBins.value = data.lumaBins
    }

    fun onTargetRotationChanged(rotation: Int) {
        currentTargetRotation = rotation
    }

    fun onCameraHardwareError(message: String, isFatal: Boolean = false) {
        dismissScreenFlash()
        if (isFatal && (_uiState.value.isRecordingVideo || activeRecording != null)) {
            stopVideoRecording()
        }
        _uiState.update {
            it.copy(
                isCameraReady = false,
                isStreaming = false,
                isCapturing = false,
                isShutterSpinnerVisible = false,
                userMessage = message
            )
        }
    }

    // ============================================================================================
    // Dedicated Portrait Mode Controls & Non-Destructive Post-Capture Blur Editor
    // ============================================================================================

    fun setPortraitFocusPoint(normalizedX: Float, normalizedY: Float) {
        val norm = Offset(normalizedX.coerceIn(0f, 1f), normalizedY.coerceIn(0f, 1f))
        _uiState.update { it.copy(portraitFocusPointNormalized = norm) }
    }

    fun setPortraitBlurIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1f)
        preferencesRepo.savePortraitBlurIntensity(clamped)
        _uiState.update { it.copy(portraitBlurIntensity = clamped) }
    }

    fun onPortraitPreviewUpdate(
        hasSubject: Boolean,
        subjectCount: Int,
        depthSource: com.example.model.PortraitDepthSource,
        qualityTier: com.example.model.PortraitQualityTier
    ) {
        _uiState.update { cur ->
            val effectiveSource = if (cur.isPortraitHardwareDepthSupported &&
                depthSource == com.example.model.PortraitDepthSource.AI_SEGMENTATION
            ) {
                com.example.model.PortraitDepthSource.HYBRID
            } else {
                depthSource
            }
            if (cur.isPortraitSubjectDetected == hasSubject &&
                cur.portraitSubjectCount == subjectCount &&
                cur.portraitDepthSource == effectiveSource &&
                cur.portraitQualityTier == qualityTier
            ) {
                cur
            } else {
                cur.copy(
                    isPortraitSubjectDetected = hasSubject,
                    portraitSubjectCount = subjectCount,
                    portraitDepthSource = effectiveSource,
                    portraitQualityTier = qualityTier
                )
            }
        }
    }

    fun hasPortraitSidecar(item: MediaItem): Boolean {
        return !item.isVideo && portraitSidecarStorage.hasPortraitSidecar(item.uri)
    }

    fun openPortraitEditor(item: MediaItem) {
        if (item.isVideo) return
        val target = portraitSidecarStorage.resolveForGalleryUri(item.uri)
        if (target == null) {
            _uiState.update { it.copy(userMessage = "Portrait depth data is unavailable for this photo") }
            return
        }
        dismissScreenFlash()
        _uiState.update {
            it.copy(
                postCapturePortraitTarget = target,
                isPortraitEditorOpen = true,
                isPortraitEditorSaving = false
            )
        }
    }

    fun closePortraitEditor() {
        _uiState.update {
            it.copy(
                isPortraitEditorOpen = false,
                postCapturePortraitTarget = null,
                isPortraitEditorSaving = false
            )
        }
    }

    fun savePortraitUpdateExisting(blurIntensity: Float, focusX: Float, focusY: Float) {
        val target = _uiState.value.postCapturePortraitTarget ?: return
        if (_uiState.value.isPortraitEditorSaving) return
        _uiState.update { it.copy(isPortraitEditorSaving = true) }
        com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave("portrait_update") {
            val res = portraitSidecarStorage.reRenderAndUpdateExisting(
                target = target,
                newBlurIntensity = blurIntensity,
                newFocusX = focusX,
                newFocusY = focusY,
                isSaveLocation = _uiState.value.isSaveLocationEnabled
            )
            val refreshed = withContext(Dispatchers.IO) { mediaCaptureManager.getAllMedia() }
            withContext(Dispatchers.Main) {
                when (res) {
                    is com.example.data.PostCaptureExportResult.Success -> {
                        _uiState.update { cur ->
                            cur.copy(
                                isPortraitEditorSaving = false,
                                isPortraitEditorOpen = false,
                                postCapturePortraitTarget = null,
                                galleryItems = refreshed,
                                latestMediaItem = refreshed.firstOrNull(),
                                lastCapturedUri = refreshed.firstOrNull()?.uri,
                                galleryMediaRevision = cur.galleryMediaRevision + 1L,
                                portraitSidecarRevision = cur.portraitSidecarRevision + 1L,
                                userMessage = "Portrait blur updated (${com.example.model.PortraitApertureFormatter.formatFStop(blurIntensity)})"
                            )
                        }
                    }
                    is com.example.data.PostCaptureExportResult.Failure -> {
                        _uiState.update { cur ->
                            cur.copy(
                                isPortraitEditorSaving = false,
                                userMessage = res.reason
                            )
                        }
                    }
                }
            }
        }
    }

    fun savePortraitSaveCopy(blurIntensity: Float, focusX: Float, focusY: Float) {
        val target = _uiState.value.postCapturePortraitTarget ?: return
        if (_uiState.value.isPortraitEditorSaving) return
        _uiState.update { it.copy(isPortraitEditorSaving = true) }
        com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave("portrait_save_copy") {
            val res = portraitSidecarStorage.reRenderAndSaveCopy(
                target = target,
                newBlurIntensity = blurIntensity,
                newFocusX = focusX,
                newFocusY = focusY,
                isSaveLocation = _uiState.value.isSaveLocationEnabled
            )
            val refreshed = withContext(Dispatchers.IO) { mediaCaptureManager.getAllMedia() }
            if (res is com.example.data.PostCaptureExportResult.Success) {
                com.example.data.AppCaptureSaveCoordinator.notifyMediaCommitted(
                    uri = res.galleryUri,
                    isVideo = false,
                    displayName = "StuDO_PORTRAIT_COPY.jpg"
                )
            }
            withContext(Dispatchers.Main) {
                when (res) {
                    is com.example.data.PostCaptureExportResult.Success -> {
                        val copyIdx = refreshed.indexOfFirst { it.uri == res.galleryUri }
                            .takeIf { it >= 0 } ?: 0
                        lastConfirmedThumbUri = res.galleryUri
                        _uiState.update { cur ->
                            cur.copy(
                                isPortraitEditorSaving = false,
                                isPortraitEditorOpen = false,
                                postCapturePortraitTarget = null,
                                galleryItems = refreshed,
                                latestMediaItem = refreshed.firstOrNull(),
                                currentGalleryIndex = if (cur.isGalleryOpen) copyIdx else cur.currentGalleryIndex,
                                lastCapturedUri = refreshed.firstOrNull()?.uri ?: res.galleryUri,
                                galleryMediaRevision = cur.galleryMediaRevision + 1L,
                                thumbnailSaveConfirmTrigger = System.currentTimeMillis(),
                                portraitSidecarRevision = cur.portraitSidecarRevision + 1L,
                                userMessage = "Saved Portrait copy (${com.example.model.PortraitApertureFormatter.formatFStop(blurIntensity)})"
                            )
                        }
                    }
                    is com.example.data.PostCaptureExportResult.Failure -> {
                        _uiState.update { cur ->
                            cur.copy(
                                isPortraitEditorSaving = false,
                                userMessage = res.reason
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        // Gracefully stop & finalize any active recording BEFORE releasing mode controllers
        // so MP4 moov headers are flushed cleanly instead of leaving corrupted 0 KB files.
        stopActiveRecordingForInterruption("viewmodel_cleared")
        frameSnapshotProvider = null
        quickThumbnailProvider = null
        sportsFrameRingBuffer.clear()
        modeRegistry.dualPhotoController.releaseDualSessionImmediate()
        modeRegistry.releaseAll()
        dismissScreenFlash()
        focusResetJob?.cancel()
        recordingTimerJob?.cancel()
        countdownJob?.cancel()
        galleryRefreshJob?.cancel()
        latestMediaRefreshJob?.cancel()
        mediaObserverJob?.cancel()
        externalIntentJob?.cancel()
        mediaStoreObserver?.let { obs ->
            try {
                appContext.contentResolver.unregisterContentObserver(obs)
            } catch (_: Throwable) {}
        }
        mediaStoreObserver = null
        clearEditorDraft(deleteExternalTemp = true)
        deleteExternalEditorTempFile(_uiState.value.externalEditorTempFilePath)
        // Deliberately do NOT cancel nightCaptureJob or active MediaStore writes:
        // AppCaptureSaveCoordinator keeps in-flight photo/video/night/portrait saves running un-cancellably.
        try { mediaSound?.release() } catch (_: Throwable) {}
        mediaSound = null
        cleanupEditorWatermarkTempFiles()
        portraitPipelineManager.onExitPortraitMode()
        nightPipelineManager.shutdown()
        mediaCaptureManager.shutdown()
        ultraResCaptureManager.shutdown()
    }
}
