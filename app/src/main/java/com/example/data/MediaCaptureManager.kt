package com.example.data

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.example.model.CameraFilter
import com.example.model.CaptureAspectRatio
import com.example.model.MediaItem
import com.example.model.PhotoDetails
import com.example.util.AspectRatioCropUtil
import com.example.util.CameraLiveFilterEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import android.os.Handler
import android.os.Looper
import androidx.camera.core.ImageProxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.nio.channels.Channels
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MediaCaptureManager(context: Context) {

    private val context: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    val burstMetadataStore = com.example.mode.BurstMetadataStore(this.context)

    private data class PendingImageSaveTask(
        val owner: MediaCaptureManager,
        val saveToken: AppCaptureSaveCoordinator.SaveToken,
        val image: ImageProxy,
        val fileName: String,
        val captureLocation: android.location.Location?,
        val aspectRatio: CaptureAspectRatio,
        val fullScreenAspectRatio: Float,
        val filter: CameraFilter,
        val isFrontCamera: Boolean,
        val mirrorSelfie: Boolean,
        val watermarkConfig: com.example.model.WatermarkConfig?,
        val isSaveLocation: Boolean,
        val activeFocalLengthMm: Float?,
        val privateOriginalStorage: PrivateOriginalStorageManager?,
        val retainCleanOriginal: Boolean,
        val watermarkCacheLimitBytes: Long,
        val onEvictionNotice: ((CacheEvictionResult) -> Unit)?,
        val isPortraitMode: Boolean,
        val portraitBlurIntensity: Float,
        val portraitFocusX: Float?,
        val portraitFocusY: Float?,
        val portraitDepthFrameProvider: (() -> com.example.portrait.HardwareDepthFrame?)?,
        val portraitSidecarStorage: com.example.portrait.PortraitSidecarStorage?,
        val portraitPipelineManager: com.example.portrait.PortraitPipelineManager?,
        val isPortraitOemBokehCapture: Boolean,
        val applySoftwareHdrToneMapping: Boolean = false,
        val onPortraitProcessed: ((com.example.model.PortraitDepthSource, Int, com.example.model.PortraitCaptureTier) -> Unit)?,
        val onThumbnailPreviewReady: ((Bitmap) -> Unit)?,
        val onPhotoSaved: (Uri, Int, Int, Long) -> Unit,
        val onError: (ImageCaptureException) -> Unit
    )

    companion object {
        private val sharedIoExecutor: ExecutorService = Executors.newFixedThreadPool(2)
        private val sharedSaveChannel = Channel<PendingImageSaveTask>(Channel.UNLIMITED)
        private val workersStarted = java.util.concurrent.atomic.AtomicBoolean(false)

        private fun ensureSaveWorkersStarted() {
            if (workersStarted.compareAndSet(false, true)) {
                repeat(2) {
                    AppCaptureSaveCoordinator.applicationScope.launch(Dispatchers.IO) {
                        for (task in sharedSaveChannel) {
                            try {
                                withContext(kotlinx.coroutines.NonCancellable) {
                                    task.owner.handleQueuedImageSave(task)
                                }
                            } catch (t: Throwable) {
                                android.util.Log.e("MediaCaptureManager", "Unhandled worker error", t)
                                try { task.image.close() } catch (_: Throwable) {}
                            } finally {
                                AppCaptureSaveCoordinator.completeExternalSave(task.saveToken)
                            }
                        }
                    }
                }
            }
        }
    }

    init {
        AppCaptureSaveCoordinator.init(this.context)
        ensureSaveWorkersStarted()
    }

    fun shutdown() {
        // Deliberately do NOT cancel sharedSaveChannel or sharedIoExecutor:
        // in-flight captures and MediaStore commits must continue inside AppCaptureSaveCoordinator
        // when Activity/ViewModel shuts down after user minimizes immediately after capture.
    }

    fun hasSufficientStorage(minBytes: Long = 50L * 1024L * 1024L): Boolean {
        return try {
            val path = context.filesDir?.absolutePath ?: return true
            val stat = android.os.StatFs(path)
            val total = stat.totalBytes
            if (total <= 0L) true else stat.availableBytes >= minBytes
        } catch (_: Throwable) {
            true
        }
    }

    fun getCaptureLocationOrNull(isSaveLocation: Boolean): android.location.Location? {
        if (!isSaveLocation) return null
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null
        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
            lm?.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER)
                ?: lm?.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
        } catch (_: SecurityException) {
            null
        }
    }

    fun capturePhoto(
        imageCapture: ImageCapture,
        aspectRatio: CaptureAspectRatio = CaptureAspectRatio.RATIO_4_3,
        fullScreenAspectRatio: Float = 9f / 20f,
        filter: CameraFilter = CameraFilter.NATURAL,
        isFrontCamera: Boolean = false,
        mirrorSelfie: Boolean = true,
        watermarkConfig: com.example.model.WatermarkConfig? = null,
        isSaveLocation: Boolean = false,
        activeFocalLengthMm: Float? = null,
        privateOriginalStorage: PrivateOriginalStorageManager? = null,
        retainCleanOriginal: Boolean = false,
        watermarkCacheLimitBytes: Long = 0L,
        onEvictionNotice: ((CacheEvictionResult) -> Unit)? = null,
        isPortraitMode: Boolean = false,
        portraitBlurIntensity: Float = 0.62f,
        portraitFocusX: Float? = null,
        portraitFocusY: Float? = null,
        portraitDepthFrameProvider: (() -> com.example.portrait.HardwareDepthFrame?)? = null,
        portraitSidecarStorage: com.example.portrait.PortraitSidecarStorage? = null,
        portraitPipelineManager: com.example.portrait.PortraitPipelineManager? = null,
        isPortraitOemBokehCapture: Boolean = false,
        isHdrActive: Boolean = false,
        applySoftwareHdrToneMapping: Boolean = false,
        onPortraitProcessed: ((com.example.model.PortraitDepthSource, Int, com.example.model.PortraitCaptureTier) -> Unit)? = null,
        filenamePrefix: String = "StuDO_",
        onThumbnailPreviewReady: ((Bitmap) -> Unit)? = null,
        onCaptureStarted: () -> Unit = {},
        onShutterReady: () -> Unit = {},
        onCaptureProcessProgressed: ((Int) -> Unit)? = null,
        onPhotoSaved: (Uri, Int, Int, Long) -> Unit,
        onError: (ImageCaptureException) -> Unit
    ) {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val fileName = com.example.util.HdrToneMapper.buildHdrPhotoDisplayName(
            prefix = filenamePrefix,
            timeStamp = timeStamp,
            isHdrActive = isHdrActive
        )

        val captureLocation: android.location.Location? = if (isSaveLocation) {
            val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (hasFine || hasCoarse) {
                try {
                    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
                    lm?.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER)
                        ?: lm?.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
                } catch (_: SecurityException) {
                    null
                }
            } else {
                null
            }
        } else {
            null
        }

        val captureStartedAction = onCaptureStarted
        val saveToken = AppCaptureSaveCoordinator.beginExternalSave()

        try {
            imageCapture.takePicture(
                sharedIoExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureStarted() {
                        mainHandler.post { captureStartedAction() }
                    }

                    override fun onCaptureProcessProgressed(progress: Int) {
                        onCaptureProcessProgressed?.let { cb ->
                            mainHandler.post { cb(progress) }
                        }
                    }

                    override fun onCaptureSuccess(image: ImageProxy) {
                        // Release shutter/spinner immediately once frame acquisition completes, before disk I/O
                        mainHandler.post { onShutterReady() }

                        val captureId = java.util.UUID.randomUUID().toString()
                        val liveContext = PendingSaveCallbackRegistry.LiveCaptureContext(
                            saveToken = saveToken,
                            privateOriginalStorage = privateOriginalStorage,
                            portraitDepthFrameProvider = portraitDepthFrameProvider,
                            portraitSidecarStorage = portraitSidecarStorage,
                            portraitPipelineManager = portraitPipelineManager,
                            onEvictionNotice = onEvictionNotice,
                            onPortraitProcessed = onPortraitProcessed,
                            onThumbnailPreviewReady = onThumbnailPreviewReady,
                            onPhotoSaved = onPhotoSaved,
                            onError = onError
                        )

                        persistImageProxyAndEnqueueSave(
                            image = image,
                            captureId = captureId,
                            fileName = fileName,
                            captureLocation = captureLocation,
                            aspectRatio = aspectRatio,
                            fullScreenAspectRatio = fullScreenAspectRatio,
                            filter = filter,
                            isFrontCamera = isFrontCamera,
                            mirrorSelfie = mirrorSelfie,
                            watermarkConfig = watermarkConfig,
                            isSaveLocation = isSaveLocation,
                            activeFocalLengthMm = activeFocalLengthMm,
                            retainCleanOriginal = retainCleanOriginal,
                            watermarkCacheLimitBytes = watermarkCacheLimitBytes,
                            isPortraitMode = isPortraitMode,
                            portraitBlurIntensity = portraitBlurIntensity,
                            portraitFocusX = portraitFocusX,
                            portraitFocusY = portraitFocusY,
                            isPortraitOemBokehCapture = isPortraitOemBokehCapture,
                            applySoftwareHdrToneMapping = applySoftwareHdrToneMapping,
                            liveContext = liveContext
                        )
                    }

                    override fun onError(exception: ImageCaptureException) {
                        AppCaptureSaveCoordinator.completeExternalSave(saveToken)
                        mainHandler.post {
                            onShutterReady()
                            onError(exception)
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            AppCaptureSaveCoordinator.completeExternalSave(saveToken)
            mainHandler.post {
                onShutterReady()
                onError(
                    ImageCaptureException(
                        ImageCapture.ERROR_CAPTURE_FAILED,
                        t.message ?: "Failed to initiate photo capture",
                        t
                    )
                )
            }
        }
    }

    internal fun persistImageProxyAndEnqueueSave(
        image: ImageProxy,
        captureId: String,
        fileName: String,
        captureLocation: android.location.Location?,
        aspectRatio: CaptureAspectRatio,
        fullScreenAspectRatio: Float,
        filter: CameraFilter,
        isFrontCamera: Boolean,
        mirrorSelfie: Boolean,
        watermarkConfig: com.example.model.WatermarkConfig?,
        isSaveLocation: Boolean,
        activeFocalLengthMm: Float?,
        retainCleanOriginal: Boolean,
        watermarkCacheLimitBytes: Long,
        isPortraitMode: Boolean,
        portraitBlurIntensity: Float,
        portraitFocusX: Float?,
        portraitFocusY: Float?,
        isPortraitOemBokehCapture: Boolean,
        applySoftwareHdrToneMapping: Boolean,
        liveContext: PendingSaveCallbackRegistry.LiveCaptureContext
    ): java.io.File? {
        val pendingDir = SaveMediaWorker.getPendingSavesDir(context)
        val jpegFile = java.io.File(pendingDir, "$captureId.jpg")
        val metaFile = java.io.File(pendingDir, "$captureId.meta.json")
        val rotationDegrees: Int
        try {
            rotationDegrees = image.imageInfo.rotationDegrees
            val buffer = image.planes[0].buffer
            buffer.rewind()
            if (buffer.remaining() <= 0) {
                throw IllegalStateException("Empty hardware JPEG buffer")
            }
            java.io.FileOutputStream(jpegFile).use { out ->
                val destChannel = out.channel
                while (buffer.hasRemaining()) {
                    destChannel.write(buffer)
                }
                out.flush()
            }
        } catch (t: Throwable) {
            try { if (jpegFile.exists()) jpegFile.delete() } catch (_: Throwable) {}
            AppCaptureSaveCoordinator.completeExternalSave(liveContext.saveToken)
            mainHandler.post {
                liveContext.onError?.invoke(
                    ImageCaptureException(
                        ImageCapture.ERROR_FILE_IO,
                        "Failed writing pending capture recovery file: ${t.message}",
                        t
                    )
                )
            }
            return null
        } finally {
            // Release camera buffer immediately after copying to pending_saves/ (< 15ms)
            try { image.close() } catch (_: Throwable) {}
        }

        val metadata = PendingPhotoMetadata(
            captureId = captureId,
            fileName = fileName,
            rotationDegrees = rotationDegrees,
            aspectRatioName = aspectRatio.name,
            fullScreenAspectRatio = fullScreenAspectRatio,
            filterName = filter.name,
            isFrontCamera = isFrontCamera,
            mirrorSelfie = mirrorSelfie,
            isSaveLocation = isSaveLocation,
            latitude = captureLocation?.latitude,
            longitude = captureLocation?.longitude,
            altitude = if (captureLocation?.hasAltitude() == true) captureLocation.altitude else null,
            hasAltitude = captureLocation?.hasAltitude() == true,
            locationTime = captureLocation?.time ?: 0L,
            locationProvider = captureLocation?.provider,
            activeFocalLengthMm = activeFocalLengthMm,
            retainCleanOriginal = retainCleanOriginal,
            watermarkCacheLimitBytes = watermarkCacheLimitBytes,
            isPortraitMode = isPortraitMode,
            portraitBlurIntensity = portraitBlurIntensity,
            portraitFocusX = portraitFocusX,
            portraitFocusY = portraitFocusY,
            isPortraitOemBokehCapture = isPortraitOemBokehCapture,
            applySoftwareHdrToneMapping = applySoftwareHdrToneMapping,
            watermarkConfig = watermarkConfig
        )
        try {
            metaFile.writeText(metadata.toJsonString(), Charsets.UTF_8)
        } catch (t: Throwable) {
            android.util.Log.w("MediaCaptureManager", "Could not persist pending metadata JSON: ${t.message}")
        }

        PendingSaveCallbackRegistry.put(captureId, liveContext)
        val enqueued = SaveMediaWorker.enqueuePhotoSave(
            context = context,
            captureId = captureId,
            jpegFile = jpegFile,
            metaFile = metaFile
        )
        if (!enqueued) {
            // Safety fallback for environments where WorkManager isn't initialized (e.g., isolated JVM tests)
            AppCaptureSaveCoordinator.applicationScope.launch(Dispatchers.IO) {
                val removedLive = PendingSaveCallbackRegistry.remove(captureId)
                try {
                    withContext(kotlinx.coroutines.NonCancellable) {
                        val bytes = jpegFile.readBytes()
                        commitPendingPhotoFromWorker(bytes, metadata, removedLive)
                    }
                } finally {
                    try { if (jpegFile.exists()) jpegFile.delete() } catch (_: Throwable) {}
                    try { if (metaFile.exists()) metaFile.delete() } catch (_: Throwable) {}
                    AppCaptureSaveCoordinator.completeExternalSave(removedLive?.saveToken ?: liveContext.saveToken)
                }
            }
        }
        return jpegFile
    }

    internal suspend fun commitPendingPhotoFromWorker(
        jpegBytes: ByteArray,
        metadata: PendingPhotoMetadata,
        liveContext: PendingSaveCallbackRegistry.LiveCaptureContext?
    ): Boolean {
        var succeeded = false
        processAndSaveCapturedJpeg(
            jpegBytes = jpegBytes,
            rotationDegrees = metadata.rotationDegrees,
            fileName = metadata.fileName,
            captureLocation = metadata.toLocationOrNull(),
            aspectRatio = metadata.toAspectRatio(),
            fullScreenAspectRatio = metadata.fullScreenAspectRatio,
            filter = metadata.toFilter(),
            isFrontCamera = metadata.isFrontCamera,
            mirrorSelfie = metadata.mirrorSelfie,
            watermarkConfig = metadata.watermarkConfig,
            isSaveLocation = metadata.isSaveLocation,
            activeFocalLengthMm = metadata.activeFocalLengthMm,
            privateOriginalStorage = liveContext?.privateOriginalStorage,
            retainCleanOriginal = metadata.retainCleanOriginal,
            watermarkCacheLimitBytes = metadata.watermarkCacheLimitBytes,
            onEvictionNotice = liveContext?.onEvictionNotice,
            isPortraitMode = metadata.isPortraitMode,
            portraitBlurIntensity = metadata.portraitBlurIntensity,
            portraitFocusX = metadata.portraitFocusX,
            portraitFocusY = metadata.portraitFocusY,
            portraitDepthFrameProvider = liveContext?.portraitDepthFrameProvider,
            portraitSidecarStorage = liveContext?.portraitSidecarStorage,
            portraitPipelineManager = liveContext?.portraitPipelineManager,
            isPortraitOemBokehCapture = metadata.isPortraitOemBokehCapture,
            applySoftwareHdrToneMapping = metadata.applySoftwareHdrToneMapping,
            onPortraitProcessed = liveContext?.onPortraitProcessed,
            onThumbnailPreviewReady = { previewBmp ->
                liveContext?.onThumbnailPreviewReady?.let { cb ->
                    mainHandler.post { cb(previewBmp) }
                }
            },
            onComplete = { uri, w, h, bytes ->
                succeeded = true
                AppCaptureSaveCoordinator.notifyMediaCommitted(
                    uri = uri,
                    isVideo = false,
                    displayName = metadata.fileName,
                    width = w,
                    height = h,
                    sizeBytes = bytes
                )
                liveContext?.onPhotoSaved?.let { cb ->
                    mainHandler.post { cb(uri, w, h, bytes) }
                }
            },
            onFailure = { exc ->
                liveContext?.onError?.let { cb ->
                    mainHandler.post { cb(exc) }
                }
            }
        )
        return succeeded
    }

    private suspend fun handleQueuedImageSave(task: PendingImageSaveTask) {
        val image = task.image
        val hasFilter = (task.filter != CameraFilter.NATURAL)
        val shouldMirror = (task.isFrontCamera && task.mirrorSelfie)
        val hasWatermark = (task.watermarkConfig?.isEnabled == true)

        val rawW: Int
        val rawH: Int
        val rotationDegrees: Int
        try {
            rawW = image.width
            rawH = image.height
            rotationDegrees = image.imageInfo.rotationDegrees
        } catch (t: Throwable) {
            try { image.close() } catch (_: Throwable) {}
            mainHandler.post {
                task.onError(
                    ImageCaptureException(
                        ImageCapture.ERROR_CAPTURE_FAILED,
                        "Failed reading hardware ImageProxy metadata: ${t.message}",
                        t
                    )
                )
            }
            return
        }

        val (orientedW, orientedH) = if (rotationDegrees == 90 || rotationDegrees == 270) {
            rawH to rawW
        } else {
            rawW to rawH
        }
        val needsCrop = AspectRatioCropUtil.needsCrop(
            width = orientedW,
            height = orientedH,
            aspectRatio = task.aspectRatio,
            fullScreenAspectRatio = task.fullScreenAspectRatio
        )
        val canDirectZeroCopy = !hasFilter && !shouldMirror && !hasWatermark && !needsCrop && !task.isPortraitMode && !task.applySoftwareHdrToneMapping

        if (canDirectZeroCopy) {
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, task.fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/StuDO")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            var targetUri: Uri? = null
            var bytesWritten = 0L
            try {
                targetUri = context.contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    contentValues
                ) ?: throw IllegalStateException("Failed to insert MediaStore entry for photo")

                try {
                    val buffer = image.planes[0].buffer
                    buffer.rewind()
                    bytesWritten = buffer.remaining().toLong()
                    if (bytesWritten <= 0L) {
                        throw IllegalStateException("Empty hardware JPEG buffer")
                    }
                    context.contentResolver.openOutputStream(targetUri)?.use { out ->
                        val destChannel = Channels.newChannel(out)
                        while (buffer.hasRemaining()) {
                            destChannel.write(buffer)
                        }
                        out.flush()
                    } ?: throw IllegalStateException("Failed to open MediaStore output stream")
                } finally {
                    try { image.close() } catch (_: Throwable) {}
                }

                if (task.isSaveLocation && task.captureLocation != null) {
                    try {
                        context.contentResolver.openFileDescriptor(targetUri, "rw")?.use { pfd ->
                            val destExif = ExifInterface(pfd.fileDescriptor)
                            destExif.setGpsInfo(task.captureLocation)
                            destExif.saveAttributes()
                        }
                    } catch (t: Throwable) {
                        android.util.Log.w("MediaCaptureManager", "Direct zero-copy GPS EXIF patch warning: ${t.message}")
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val updateValues = ContentValues().apply {
                        put(MediaStore.Images.Media.IS_PENDING, 0)
                    }
                    try {
                        context.contentResolver.update(targetUri, updateValues, null, null)
                    } catch (e: Exception) {
                        android.util.Log.w("MediaCaptureManager", "Could not clear IS_PENDING on direct photo: ${e.message}")
                    }
                }

                val finalW: Int
                val finalH: Int
                if (orientedW > 0 && orientedH > 0) {
                    finalW = orientedW
                    finalH = orientedH
                } else {
                    val dims = getMediaDimensionsAndSize(targetUri)
                    finalW = dims.first
                    finalH = dims.second
                }
                val savedUri = targetUri
                AppCaptureSaveCoordinator.notifyMediaCommitted(
                    uri = savedUri,
                    isVideo = false,
                    displayName = task.fileName,
                    width = finalW,
                    height = finalH,
                    sizeBytes = bytesWritten
                )
                mainHandler.post { task.onPhotoSaved(savedUri, finalW, finalH, bytesWritten) }
            } catch (t: Throwable) {
                try { image.close() } catch (_: Throwable) {}
                if (targetUri != null) {
                    try { context.contentResolver.delete(targetUri, null, null) } catch (_: Throwable) {}
                }
                mainHandler.post {
                    task.onError(
                        ImageCaptureException(
                            ImageCapture.ERROR_FILE_IO,
                            "Failed writing direct JPEG to MediaStore: ${t.message}",
                            t
                        )
                    )
                }
            }
            return
        }

        // Processed Path (Watermark, Filter, Mirror, Crop, or Portrait): copy buffer & close ImageProxy immediately
        val jpegBytes: ByteArray = try {
            val buffer = image.planes[0].buffer
            buffer.rewind()
            ByteArray(buffer.remaining()).also { buffer.get(it) }
        } catch (t: Throwable) {
            mainHandler.post {
                task.onError(
                    ImageCaptureException(
                        ImageCapture.ERROR_CAPTURE_FAILED,
                        "Failed reading hardware JPEG buffer: ${t.message}",
                        t
                    )
                )
            }
            return
        } finally {
            try { image.close() } catch (_: Throwable) {}
        }

        withContext(Dispatchers.Default) {
            processAndSaveCapturedJpeg(
                jpegBytes = jpegBytes,
                rotationDegrees = rotationDegrees,
                fileName = task.fileName,
                captureLocation = task.captureLocation,
                aspectRatio = task.aspectRatio,
                fullScreenAspectRatio = task.fullScreenAspectRatio,
                filter = task.filter,
                isFrontCamera = task.isFrontCamera,
                mirrorSelfie = task.mirrorSelfie,
                watermarkConfig = task.watermarkConfig,
                isSaveLocation = task.isSaveLocation,
                activeFocalLengthMm = task.activeFocalLengthMm,
                privateOriginalStorage = task.privateOriginalStorage,
                retainCleanOriginal = task.retainCleanOriginal,
                watermarkCacheLimitBytes = task.watermarkCacheLimitBytes,
                onEvictionNotice = task.onEvictionNotice,
                isPortraitMode = task.isPortraitMode,
                portraitBlurIntensity = task.portraitBlurIntensity,
                portraitFocusX = task.portraitFocusX,
                portraitFocusY = task.portraitFocusY,
                portraitDepthFrameProvider = task.portraitDepthFrameProvider,
                portraitSidecarStorage = task.portraitSidecarStorage,
                portraitPipelineManager = task.portraitPipelineManager,
                isPortraitOemBokehCapture = task.isPortraitOemBokehCapture,
                applySoftwareHdrToneMapping = task.applySoftwareHdrToneMapping,
                onPortraitProcessed = task.onPortraitProcessed,
                onThumbnailPreviewReady = { previewBmp ->
                    task.onThumbnailPreviewReady?.let { cb ->
                        mainHandler.post { cb(previewBmp) }
                    }
                },
                onComplete = { uri, w, h, bytes ->
                    AppCaptureSaveCoordinator.notifyMediaCommitted(
                        uri = uri,
                        isVideo = false,
                        displayName = task.fileName,
                        width = w,
                        height = h,
                        sizeBytes = bytes
                    )
                    mainHandler.post { task.onPhotoSaved(uri, w, h, bytes) }
                },
                onFailure = { exc ->
                    mainHandler.post { task.onError(exc) }
                }
            )
        }
    }

    private suspend fun processAndSaveCapturedJpeg(
        jpegBytes: ByteArray,
        rotationDegrees: Int,
        fileName: String,
        captureLocation: android.location.Location?,
        aspectRatio: CaptureAspectRatio,
        fullScreenAspectRatio: Float,
        filter: CameraFilter,
        isFrontCamera: Boolean,
        mirrorSelfie: Boolean,
        watermarkConfig: com.example.model.WatermarkConfig?,
        isSaveLocation: Boolean,
        activeFocalLengthMm: Float? = null,
        privateOriginalStorage: PrivateOriginalStorageManager? = null,
        retainCleanOriginal: Boolean = false,
        watermarkCacheLimitBytes: Long = 0L,
        onEvictionNotice: ((CacheEvictionResult) -> Unit)? = null,
        isPortraitMode: Boolean = false,
        portraitBlurIntensity: Float = 0.62f,
        portraitFocusX: Float? = null,
        portraitFocusY: Float? = null,
        portraitDepthFrameProvider: (() -> com.example.portrait.HardwareDepthFrame?)? = null,
        portraitSidecarStorage: com.example.portrait.PortraitSidecarStorage? = null,
        portraitPipelineManager: com.example.portrait.PortraitPipelineManager? = null,
        isPortraitOemBokehCapture: Boolean = false,
        applySoftwareHdrToneMapping: Boolean = false,
        onPortraitProcessed: ((com.example.model.PortraitDepthSource, Int, com.example.model.PortraitCaptureTier) -> Unit)? = null,
        onThumbnailPreviewReady: ((Bitmap) -> Unit)? = null,
        onComplete: (Uri, Int, Int, Long) -> Unit,
        onFailure: (ImageCaptureException) -> Unit
    ) {
        if (jpegBytes.isEmpty()) {
            onFailure(
                ImageCaptureException(
                    ImageCapture.ERROR_CAPTURE_FAILED,
                    "Empty hardware JPEG buffer",
                    null
                )
            )
            return
        }

        val hasFilter = (filter != CameraFilter.NATURAL)
        val shouldMirror = (isFrontCamera && mirrorSelfie)
        val hasWatermark = watermarkConfig?.isEnabled == true

        var rawExifOrientation = ExifInterface.ORIENTATION_UNDEFINED
        var hasEmbeddedGps = false
        val exifAttributes = mutableMapOf<String, String>()
        var photoMetadata: com.example.util.RealCameraMetadata? = null

        try {
            ByteArrayInputStream(jpegBytes).use { stream ->
                val exif = ExifInterface(stream)
                photoMetadata = com.example.util.CameraMetadataUtil.fromByteArray(jpegBytes)
                rawExifOrientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_UNDEFINED
                )
                val tags = listOf(
                    ExifInterface.TAG_DATETIME,
                    ExifInterface.TAG_DATETIME_ORIGINAL,
                    ExifInterface.TAG_DATETIME_DIGITIZED,
                    ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
                    ExifInterface.TAG_MAKE,
                    ExifInterface.TAG_MODEL,
                    ExifInterface.TAG_FOCAL_LENGTH,
                    ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
                    ExifInterface.TAG_F_NUMBER,
                    ExifInterface.TAG_EXPOSURE_TIME,
                    ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
                    ExifInterface.TAG_ISO_SPEED_RATINGS,
                    ExifInterface.TAG_WHITE_BALANCE,
                    ExifInterface.TAG_FLASH
                )
                for (t in tags) {
                    val v = exif.getAttribute(t)
                    if (v != null) exifAttributes[t] = v
                }
                val gpsTags = listOf(
                    ExifInterface.TAG_GPS_LATITUDE,
                    ExifInterface.TAG_GPS_LATITUDE_REF,
                    ExifInterface.TAG_GPS_LONGITUDE,
                    ExifInterface.TAG_GPS_LONGITUDE_REF,
                    ExifInterface.TAG_GPS_ALTITUDE,
                    ExifInterface.TAG_GPS_ALTITUDE_REF,
                    ExifInterface.TAG_GPS_TIMESTAMP,
                    ExifInterface.TAG_GPS_DATESTAMP
                )
                for (t in gpsTags) {
                    val v = exif.getAttribute(t)
                    if (v != null) {
                        hasEmbeddedGps = true
                        if (isSaveLocation) {
                            exifAttributes[t] = v
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            android.util.Log.d("MediaCaptureManager", "Note reading initial EXIF tags: ${t.message}")
        }

        val fallbackOrientationFromInfo = when (((rotationDegrees % 360) + 360) % 360) {
            90 -> ExifInterface.ORIENTATION_ROTATE_90
            180 -> ExifInterface.ORIENTATION_ROTATE_180
            270 -> ExifInterface.ORIENTATION_ROTATE_270
            else -> ExifInterface.ORIENTATION_NORMAL
        }
        val exifOrientation = if (rawExifOrientation == ExifInterface.ORIENTATION_UNDEFINED) {
            fallbackOrientationFromInfo
        } else {
            rawExifOrientation
        }

        val (rawBoundsW, rawBoundsH) = try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, opts)
            opts.outWidth to opts.outHeight
        } catch (_: Throwable) {
            0 to 0
        }
        val (orientedW, orientedH) = AspectRatioCropUtil.orientedDimensions(
            rawWidth = rawBoundsW,
            rawHeight = rawBoundsH,
            exifOrientation = exifOrientation
        )
        val needsCrop = AspectRatioCropUtil.needsCrop(
            width = orientedW,
            height = orientedH,
            aspectRatio = aspectRatio,
            fullScreenAspectRatio = fullScreenAspectRatio
        )

        // Dispatch a lightweight downscaled thumbnail immediately while full save/processing continues in background
        if (onThumbnailPreviewReady != null && rawBoundsW > 0 && rawBoundsH > 0) {
            try {
                val maxEdge = maxOf(rawBoundsW, rawBoundsH)
                var sample = 1
                while (maxEdge / sample > 512) {
                    sample *= 2
                }
                val thumbOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample.coerceAtLeast(1)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decodedThumb = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, thumbOpts)
                if (decodedThumb != null) {
                    val thumbMatrix = buildOrientationTransformMatrix(exifOrientation, shouldMirror)
                    val uprightThumb = if (!thumbMatrix.isIdentity) {
                        val t = Bitmap.createBitmap(
                            decodedThumb, 0, 0, decodedThumb.width, decodedThumb.height, thumbMatrix, true
                        )
                        if (t !== decodedThumb) decodedThumb.recycle()
                        t
                    } else {
                        decodedThumb
                    }
                    onThumbnailPreviewReady.invoke(uprightThumb)
                }
            } catch (_: Throwable) {}
        }

        val needsPixelProcessing = applySoftwareHdrToneMapping || hasFilter || shouldMirror || needsCrop || hasWatermark || isPortraitMode
        val shouldRetainCleanOriginal = hasWatermark && retainCleanOriginal && privateOriginalStorage != null
        var retainedEntry: PrivateOriginalEntry? = null
        var savedSidecarEntry: com.example.portrait.PortraitSidecarEntry? = null

        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/StuDO")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        // Direct Hardware Path (100% Original Hardware JPEG, zero Bitmap decode/re-encode, ~30ms on Dispatchers.IO)
        if (!needsPixelProcessing) {
            val savedUri = withContext(Dispatchers.IO) {
                val targetUri = context.contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    contentValues
                ) ?: return@withContext null

                try {
                    context.contentResolver.openOutputStream(targetUri)?.use { out ->
                        out.write(jpegBytes)
                        out.flush()
                    } ?: return@withContext null

                    val needsExifPatch = (rawExifOrientation == ExifInterface.ORIENTATION_UNDEFINED && rotationDegrees != 0) ||
                        (isSaveLocation && captureLocation != null) ||
                        (!isSaveLocation && hasEmbeddedGps)

                    if (needsExifPatch) {
                        try {
                            context.contentResolver.openFileDescriptor(targetUri, "rw")?.use { pfd ->
                                val destExif = ExifInterface(pfd.fileDescriptor)
                                if (rawExifOrientation == ExifInterface.ORIENTATION_UNDEFINED && rotationDegrees != 0) {
                                    destExif.setAttribute(ExifInterface.TAG_ORIENTATION, exifOrientation.toString())
                                }
                                if (isSaveLocation && captureLocation != null) {
                                    destExif.setGpsInfo(captureLocation)
                                } else if (!isSaveLocation && hasEmbeddedGps) {
                                    stripGpsTags(destExif)
                                }
                                destExif.saveAttributes()
                            }
                        } catch (t: Throwable) {
                            android.util.Log.w("MediaCaptureManager", "Direct path EXIF patch warning: ${t.message}")
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val updateValues = ContentValues().apply {
                            put(MediaStore.Images.Media.IS_PENDING, 0)
                        }
                        try {
                            context.contentResolver.update(targetUri, updateValues, null, null)
                        } catch (e: Exception) {
                            android.util.Log.w("MediaCaptureManager", "Could not clear IS_PENDING on direct photo: ${e.message}")
                        }
                    }
                    targetUri
                } catch (t: Throwable) {
                    try { context.contentResolver.delete(targetUri, null, null) } catch (_: Throwable) {}
                    throw t
                }
            }

            if (savedUri == null) {
                onFailure(
                    ImageCaptureException(
                        ImageCapture.ERROR_FILE_IO,
                        "Failed to insert MediaStore entry for photo",
                        null
                    )
                )
                return
            }

            val finalW = orientedW.takeIf { it > 0 } ?: getMediaDimensionsAndSize(savedUri).first
            val finalH = orientedH.takeIf { it > 0 } ?: getMediaDimensionsAndSize(savedUri).second
            val finalBytes = jpegBytes.size.toLong()
            onComplete(savedUri, finalW, finalH, finalBytes)
            return
        }

        // Processed Path: decode into Bitmap on Dispatchers.Default only when Watermark, LUT filter, Mirror, Crop, or Portrait is active
        val savedUri = withContext(Dispatchers.IO) {
            context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                contentValues
            )
        }
        if (savedUri == null) {
            onFailure(
                ImageCaptureException(
                    ImageCapture.ERROR_FILE_IO,
                    "Failed to create MediaStore destination for processed photo",
                    null
                )
            )
            return
        }

        var tempOutFile: java.io.File? = null
        var originalBitmap: Bitmap? = null
        var currentBitmap: Bitmap? = null
        var wroteProcessedBytes = false
        try {
            // Preserve raw untouched JPEG stream bytes when no HDR tone-map/crop/filter/portrait/mirror is applied
            if (shouldRetainCleanOriginal && !applySoftwareHdrToneMapping && !hasFilter && !needsCrop && !isPortraitMode && !shouldMirror) {
                val baseMeta = photoMetadata ?: com.example.util.CameraMetadataUtil.fromByteArray(jpegBytes, orientedW, orientedH)
                val metaWithLens = com.example.util.CameraMetadataUtil.withActiveFocalLengthIfMissing(baseMeta, activeFocalLengthMm)
                retainedEntry = withContext(Dispatchers.IO) {
                    privateOriginalStorage?.saveOriginalFromBytes(
                        jpegBytes = jpegBytes,
                        metadata = metaWithLens,
                        isSaveLocation = isSaveLocation,
                        protectUntilUnmarked = true
                    )
                }
            }

            val portraitSampleSize = if (isPortraitMode && rawBoundsW > 0 && rawBoundsH > 0) {
                com.example.portrait.PortraitPipelineManager.computePortraitDecodeSampleSize(
                    rawWidth = rawBoundsW,
                    rawHeight = rawBoundsH
                )
            } else {
                1
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
                inMutable = true
                inSampleSize = portraitSampleSize
            }
            originalBitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, decodeOpts)
            val original = originalBitmap
            if (original != null) {
                val transformMatrix = buildOrientationTransformMatrix(exifOrientation, shouldMirror)
                var uprightBitmap: Bitmap = if (!transformMatrix.isIdentity) {
                    val transformed = Bitmap.createBitmap(
                        original, 0, 0, original.width, original.height, transformMatrix, true
                    )
                    if (transformed !== original) original.recycle()
                    transformed
                } else {
                    original
                }

                if (needsCrop) {
                    val cropped = AspectRatioCropUtil.cropBitmapIfNeeded(
                        bitmap = uprightBitmap,
                        aspectRatio = aspectRatio,
                        fullScreenAspectRatio = fullScreenAspectRatio
                    )
                    if (cropped !== uprightBitmap && uprightBitmap !== original) {
                        uprightBitmap.recycle()
                    }
                    uprightBitmap = cropped
                }
                currentBitmap = uprightBitmap

                // Step 1.5: Apply universal software HDR tone-mapping (shadow recovery & highlight compression) before LUT filter
                if (applySoftwareHdrToneMapping) {
                    val active = currentBitmap!!
                    currentBitmap = com.example.util.HdrToneMapper.applyHdrToneMapping(
                        source = active,
                        recycleSource = (active !== original)
                    )
                }

                // Step 2: Apply professional filmic color filter at full resolution
                if (hasFilter) {
                    val active = currentBitmap!!
                    currentBitmap = CameraLiveFilterEngine.applyFilterToBitmap(
                        source = active,
                        filter = filter,
                        recycleSource = (active !== original)
                    )
                }

                // Step 2.5: Portrait Mode ~12MP resolution cap + 4-tier capture waterfall & sidecar preservation
                if (isPortraitMode) {
                    val activePrePortrait = currentBitmap!!
                    val cappedBmp = com.example.portrait.PortraitPipelineManager.capPortraitResolution(
                        bitmap = activePrePortrait,
                        maxLongestEdge = com.example.portrait.PortraitPipelineManager.MAX_PORTRAIT_EDGE_PX
                    )
                    if (cappedBmp !== activePrePortrait && activePrePortrait !== original) {
                        activePrePortrait.recycle()
                    }
                    currentBitmap = cappedBmp

                    if (isPortraitOemBokehCapture) {
                        portraitPipelineManager?.executeCaptureWaterfall(
                            uprightBitmap = cappedBmp,
                            isOemExtensionCapture = true,
                            focusX = portraitFocusX,
                            focusY = portraitFocusY
                        )
                        onPortraitProcessed?.let { cb ->
                            mainHandler.post {
                                cb(
                                    com.example.model.PortraitDepthSource.HYBRID,
                                    1,
                                    com.example.model.PortraitCaptureTier.CAMERA_X_BOKEH
                                )
                            }
                        }
                    } else {
                        val waterfallResult = portraitPipelineManager?.executeCaptureWaterfall(
                            uprightBitmap = cappedBmp,
                            isOemExtensionCapture = false,
                            focusX = portraitFocusX,
                            focusY = portraitFocusY,
                            hardwareDepthProvider = portraitDepthFrameProvider
                        )
                        val segmentation = waterfallResult?.segmentation
                            ?: com.example.portrait.PortraitSegmentationEngine.segmentBitmap(
                                uprightBitmap = cappedBmp,
                                isPreviewStream = false,
                                focusX = portraitFocusX,
                                focusY = portraitFocusY,
                                hardwareDepthFrame = try {
                                    portraitDepthFrameProvider?.invoke()
                                } catch (_: Throwable) {
                                    null
                                }
                            )
                        val rawMeta = photoMetadata ?: com.example.util.CameraMetadataUtil.fromByteArray(
                            jpegBytes, cappedBmp.width, cappedBmp.height
                        )
                        val metaWithLens = com.example.util.CameraMetadataUtil.withActiveFocalLengthIfMissing(
                            rawMeta, activeFocalLengthMm
                        )
                        val wmCfgForSidecar = watermarkConfig ?: com.example.model.WatermarkConfig(isEnabled = false)
                        savedSidecarEntry = withContext(Dispatchers.IO) {
                            portraitSidecarStorage?.savePortraitSidecar(
                                cleanUprightBitmap = cappedBmp,
                                segmentation = segmentation,
                                blurIntensity = portraitBlurIntensity,
                                focusX = portraitFocusX ?: 0.5f,
                                focusY = portraitFocusY ?: 0.45f,
                                exifAttributes = exifAttributes,
                                metadata = metaWithLens,
                                watermarkConfig = wmCfgForSidecar,
                                isSaveLocation = isSaveLocation
                            )
                        }

                        val bokehBmp = com.example.portrait.PortraitBokehRenderer.renderFullResolutionPortrait(
                            originalUpright = cappedBmp,
                            segmentation = segmentation,
                            options = com.example.portrait.BokehRenderOptions(
                                blurIntensity = portraitBlurIntensity,
                                focusX = portraitFocusX,
                                focusY = portraitFocusY
                            )
                        )
                        if (bokehBmp !== cappedBmp && cappedBmp !== original) {
                            cappedBmp.recycle()
                        }
                        currentBitmap = bokehBmp
                        onPortraitProcessed?.let { cb ->
                            mainHandler.post {
                                cb(
                                    segmentation.source,
                                    segmentation.subjectCount,
                                    segmentation.captureTier
                                )
                            }
                        }
                    }
                }

                // Retain clean pre-watermark bitmap if crop/filter/portrait/mirror altered the raw image
                if (shouldRetainCleanOriginal && retainedEntry == null) {
                    val active = currentBitmap!!
                    val rawMeta = photoMetadata ?: com.example.util.CameraMetadataUtil.fromByteArray(jpegBytes, active.width, active.height)
                    val metaWithLens = com.example.util.CameraMetadataUtil.withActiveFocalLengthIfMissing(rawMeta, activeFocalLengthMm)
                    retainedEntry = withContext(Dispatchers.IO) {
                        privateOriginalStorage?.saveOriginalFromBitmap(
                            bitmap = active,
                            exifAttributes = exifAttributes,
                            metadata = metaWithLens,
                            isSaveLocation = isSaveLocation,
                            protectUntilUnmarked = true
                        )
                    }
                }

                // Step 3: Apply watermark stamping with genuine photo metadata
                if (watermarkConfig != null && watermarkConfig.isEnabled) {
                    val active = currentBitmap!!
                    val rawMeta = photoMetadata ?: com.example.util.CameraMetadataUtil.fromByteArray(jpegBytes, active.width, active.height)
                    val meta = com.example.util.CameraMetadataUtil.withActiveFocalLengthIfMissing(rawMeta, activeFocalLengthMm)
                    val stamped = com.example.util.WatermarkPainter.applyWatermark(active, watermarkConfig, meta, context)
                    if (stamped !== active && active !== original) active.recycle()
                    currentBitmap = stamped
                }

                // Step 4: Compress to temp cache file first, then stream atomically to MediaStore on Dispatchers.IO
                val finalBmp = currentBitmap!!
                withContext(Dispatchers.IO) {
                    tempOutFile = java.io.File.createTempFile("studo_proc_", ".jpg", context.cacheDir)
                    java.io.RandomAccessFile(tempOutFile, "rw").use { outRaf ->
                        java.io.BufferedOutputStream(java.io.FileOutputStream(outRaf.fd), 256 * 1024).use { out ->
                            finalBmp.compress(Bitmap.CompressFormat.JPEG, 100, out)
                            out.flush()
                        }
                        val outChannel = outRaf.channel
                        val outSize = outChannel.size()
                        if (outSize > 0) {
                            context.contentResolver.openFileDescriptor(savedUri, "rw")?.use { pfd ->
                                java.io.FileOutputStream(pfd.fileDescriptor).channel.use { destChannel ->
                                    try {
                                        destChannel.truncate(0)
                                        destChannel.position(0)
                                    } catch (_: Throwable) {}
                                    outChannel.position(0)
                                    outChannel.transferTo(0, outSize, destChannel)
                                }
                            }
                            wroteProcessedBytes = true
                        }
                    }

                    // Step 5: Restore EXIF metadata (respecting location privacy)
                    try {
                        context.contentResolver.openFileDescriptor(savedUri, "rw")?.use { pfd ->
                            val destExif = ExifInterface(pfd.fileDescriptor)
                            for ((k, v) in exifAttributes) {
                                destExif.setAttribute(k, v)
                            }
                            if (isSaveLocation && captureLocation != null) {
                                destExif.setGpsInfo(captureLocation)
                            } else if (!isSaveLocation) {
                                stripGpsTags(destExif)
                            }
                            destExif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                            destExif.saveAttributes()
                        }
                    } catch (t: Throwable) {
                        android.util.Log.w("MediaCaptureManager", "Could not restore all EXIF tags: ${t.message}")
                    }
                }
            }
        } catch (t: Throwable) {
            android.util.Log.w("MediaCaptureManager", "Post-processing failed, writing raw hardware JPEG fallback: ${t.message}")
        } finally {
            try {
                if (currentBitmap != null && currentBitmap !== originalBitmap && !currentBitmap!!.isRecycled) {
                    currentBitmap!!.recycle()
                }
                if (originalBitmap != null && !originalBitmap!!.isRecycled) {
                    originalBitmap!!.recycle()
                }
            } catch (_: Throwable) {}
            try { tempOutFile?.delete() } catch (_: Throwable) {}
        }

        withContext(Dispatchers.IO) {
            if (!wroteProcessedBytes) {
                try {
                    context.contentResolver.openOutputStream(savedUri)?.use { out ->
                        out.write(jpegBytes)
                        out.flush()
                    }
                } catch (_: Throwable) {}
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val updateValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                try {
                    context.contentResolver.update(savedUri, updateValues, null, null)
                } catch (e: Exception) {
                    android.util.Log.w("MediaCaptureManager", "Could not clear IS_PENDING on saved photo: ${e.message}")
                }
            }
        }

        val (savedW, savedH, savedBytes) = withContext(Dispatchers.IO) { getMediaDimensionsAndSize(savedUri) }
        if (savedBytes <= 0) {
            retainedEntry?.let { entry ->
                privateOriginalStorage?.unmarkOriginalActive(entry.originalId)
            }
            withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.delete(savedUri, null, null)
                } catch (delEx: Exception) {
                    android.util.Log.w("MediaCaptureManager", "Failed to delete empty MediaStore record: ${delEx.message}")
                }
            }
            onFailure(
                ImageCaptureException(
                    ImageCapture.ERROR_FILE_IO,
                    "Saved photo is empty (0 bytes). MediaStore entry cleaned up.",
                    null
                )
            )
            return
        }

        val retained = retainedEntry
        if (retained != null && privateOriginalStorage != null && watermarkConfig != null) {
            privateOriginalStorage.linkGalleryOutput(savedUri, retained.originalId, watermarkConfig)
            val eviction = privateOriginalStorage.enforceCacheLimitBytes(
                limitBytes = watermarkCacheLimitBytes,
                protectedOriginalId = retained.originalId
            )
            privateOriginalStorage.unmarkOriginalActive(retained.originalId)
            if (eviction.evictedCount > 0) {
                onEvictionNotice?.let { cb -> mainHandler.post { cb(eviction) } }
            }
        }

        if (savedSidecarEntry != null && portraitSidecarStorage != null) {
            portraitSidecarStorage.linkGalleryUri(savedUri, savedSidecarEntry!!.sidecarId)
        }

        onComplete(savedUri, savedW, savedH, savedBytes)
    }

    private fun buildOrientationTransformMatrix(exifOrientation: Int, mirrorHorizontal: Boolean): Matrix {
        val matrix = Matrix()
        when (exifOrientation) {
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
        }
        if (mirrorHorizontal) {
            matrix.postScale(-1f, 1f)
        }
        return matrix
    }

    private fun stripGpsTags(exif: ExifInterface) {
        val gpsTags = listOf(
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_GPS_DATESTAMP
        )
        for (t in gpsTags) {
            exif.setAttribute(t, null)
        }
    }

    fun startVideoRecording(
        videoCapture: VideoCapture<*>,
        isAudioEnabled: Boolean = true,
        filenamePrefix: String = "StuDO_VID_",
        onEvent: (VideoRecordEvent) -> Unit
    ): Recording {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val fileName = "${filenamePrefix}$timeStamp.mp4"

        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/StuDO")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val mediaStoreOutputOptions = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(contentValues).build()

        val recorder = (videoCapture.output as? com.example.ui.components.SdrScopedVideoOutput)?.recorder
            ?: (videoCapture.output as? Recorder)
            ?: throw IllegalStateException("Unsupported VideoOutput: ${videoCapture.output}")

        val pendingRecording = recorder
            .prepareRecording(context, mediaStoreOutputOptions)

        val hasAudioPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val recording = if (hasAudioPermission && isAudioEnabled) {
            try {
                pendingRecording.withAudioEnabled()
            } catch (_: SecurityException) {
                pendingRecording
            }
        } else {
            pendingRecording
        }

        return recording.start(ContextCompat.getMainExecutor(context)) { event ->
            if (event is VideoRecordEvent.Finalize) {
                val outUri = event.outputResults.outputUri
                val hasError = event.hasError()
                val errorCode = event.error
                AppCaptureSaveCoordinator.launchNonCancellableSave("video_mediastore_finalize") {
                    val fileSize = try {
                        context.contentResolver.openFileDescriptor(outUri, "r")?.use { it.statSize } ?: 0L
                    } catch (_: Exception) {
                        0L
                    }
                    val isEmptyOrCorrupt = fileSize <= 0L ||
                        (hasError && (
                            errorCode == VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA ||
                                errorCode == VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE
                            ))
                    if (isEmptyOrCorrupt && outUri != Uri.EMPTY) {
                        deleteMedia(outUri)
                    } else if (outUri != Uri.EMPTY) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val updateValues = ContentValues().apply {
                                put(MediaStore.Video.Media.IS_PENDING, 0)
                            }
                            try {
                                context.contentResolver.update(outUri, updateValues, null, null)
                            } catch (_: Exception) {}
                        }
                        SaveMediaWorker.enqueueVideoFinalize(
                            context = context,
                            videoUri = outUri,
                            displayName = fileName,
                            hasError = hasError,
                            errorCode = errorCode
                        )
                    }
                }
            }
            onEvent(event)
        }
    }

    fun deleteMedia(uri: Uri): Boolean {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val path = uri.path ?: return false
            val file = java.io.File(path)
            return !file.exists() || file.delete()
        }
        return try {
            val rows = context.contentResolver.delete(uri, null, null)
            rows > 0
        } catch (_: Exception) {
            false
        }
    }

    fun isMediaUriValid(uri: Uri): Boolean {
        if (uri == Uri.EMPTY) return false
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val path = uri.path ?: return false
            val file = java.io.File(path)
            return file.exists() && file.length() > 0L
        }
        return try {
            val resolver = context.contentResolver
            var statBytes: Long = -2L
            resolver.openFileDescriptor(uri, "r")?.use { pfd ->
                statBytes = pfd.statSize
            }
            when {
                statBytes > 0L -> true
                statBytes == 0L -> false
                else -> {
                    // Virtual or pipe-backed descriptor: verify at least 1 readable byte
                    resolver.openInputStream(uri)?.use { stream ->
                        stream.read() >= 0
                    } ?: false
                }
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun getAllMedia(): List<MediaItem> {
        val items = mutableListOf<MediaItem>()

        // 1. Query Images
        try {
            val imgProjection = buildList {
                add(MediaStore.Images.Media._ID)
                add(MediaStore.Images.Media.DISPLAY_NAME)
                add(MediaStore.Images.Media.DATE_ADDED)
                add(MediaStore.Images.Media.MIME_TYPE)
                add(MediaStore.Images.Media.SIZE)
                add(MediaStore.Images.Media.WIDTH)
                add(MediaStore.Images.Media.HEIGHT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.MediaColumns.IS_PENDING)
                }
            }.toTypedArray()
            val imgUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

            context.contentResolver.query(imgUri, imgProjection, null, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val mimeCol = cursor.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.Images.Media.SIZE)
                val widthCol = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH)
                val heightCol = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT)
                val pendingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    if (pendingCol >= 0 && cursor.getInt(pendingCol) == 1) continue
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(imgUri, id)
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (!isMediaUriValid(uri)) continue
                    val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "Photo" else "Photo"
                    val date = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "image/jpeg" else "image/jpeg"
                    val width = if (widthCol >= 0) cursor.getInt(widthCol) else 0
                    val height = if (heightCol >= 0) cursor.getInt(heightCol) else 0
                    val burstMeta = burstMetadataStore.getFrameMeta(uri.toString())

                    items.add(
                        MediaItem(
                            id = id,
                            uri = uri,
                            isVideo = false,
                            displayName = name,
                            dateAdded = date,
                            mimeType = mime,
                            sizeBytes = size,
                            width = width,
                            height = height,
                            burstGroupId = burstMeta?.burstGroupId,
                            burstFrameIndex = burstMeta?.frameIndex ?: 0,
                            burstSharpnessScore = burstMeta?.sharpnessScore ?: 0.0,
                            isBurstBestShot = burstMeta?.isBestShot == true
                        )
                    )
                }
            }
        } catch (_: Exception) {}

        // 2. Query Videos
        try {
            val vidProjection = buildList {
                add(MediaStore.Video.Media._ID)
                add(MediaStore.Video.Media.DISPLAY_NAME)
                add(MediaStore.Video.Media.DATE_ADDED)
                add(MediaStore.Video.Media.MIME_TYPE)
                add(MediaStore.Video.Media.SIZE)
                add(MediaStore.Video.Media.WIDTH)
                add(MediaStore.Video.Media.HEIGHT)
                add(MediaStore.Video.Media.DURATION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.MediaColumns.IS_PENDING)
                }
            }.toTypedArray()
            val vidUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

            context.contentResolver.query(vidUri, vidProjection, null, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
                val mimeCol = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                val widthCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
                val heightCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)
                val durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                val pendingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    if (pendingCol >= 0 && cursor.getInt(pendingCol) == 1) continue
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(vidUri, id)
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (!isMediaUriValid(uri)) continue
                    val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "Video" else "Video"
                    val date = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "video/mp4" else "video/mp4"
                    val width = if (widthCol >= 0) cursor.getInt(widthCol) else 0
                    val height = if (heightCol >= 0) cursor.getInt(heightCol) else 0
                    val dur = if (durCol >= 0) cursor.getLong(durCol) else 0L

                    items.add(
                        MediaItem(
                            id = id,
                            uri = uri,
                            isVideo = true,
                            displayName = name,
                            dateAdded = date,
                            mimeType = mime,
                            sizeBytes = size,
                            width = width,
                            height = height,
                            durationMs = dur
                        )
                    )
                }
            }
        } catch (_: Exception) {}

        // Sort both photos and videos newest first
        return items.sortedByDescending { it.dateAdded }
    }

    /**
     * Queries MediaStore Images & Videos ordered by DATE_ADDED DESC and returns the single most recent
     * verified existing, non-empty media item (never returning a deleted or 0-byte ghost file).
     */
    fun getLatestValidMediaItem(): MediaItem? {
        var latestImage: MediaItem? = null
        try {
            val imgProjection = buildList {
                add(MediaStore.Images.Media._ID)
                add(MediaStore.Images.Media.DISPLAY_NAME)
                add(MediaStore.Images.Media.DATE_ADDED)
                add(MediaStore.Images.Media.MIME_TYPE)
                add(MediaStore.Images.Media.SIZE)
                add(MediaStore.Images.Media.WIDTH)
                add(MediaStore.Images.Media.HEIGHT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.MediaColumns.IS_PENDING)
                }
            }.toTypedArray()
            val imgUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
            context.contentResolver.query(imgUri, imgProjection, null, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val mimeCol = cursor.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.Images.Media.SIZE)
                val widthCol = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH)
                val heightCol = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT)
                val pendingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                } else {
                    -1
                }
                while (cursor.moveToNext()) {
                    if (pendingCol >= 0 && cursor.getInt(pendingCol) == 1) continue
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(imgUri, id)
                    if (!isMediaUriValid(uri)) continue
                    val burstMeta = burstMetadataStore.getFrameMeta(uri.toString())
                    latestImage = MediaItem(
                        id = id,
                        uri = uri,
                        isVideo = false,
                        displayName = if (nameCol >= 0) cursor.getString(nameCol) ?: "Photo" else "Photo",
                        dateAdded = if (dateCol >= 0) cursor.getLong(dateCol) else 0L,
                        mimeType = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "image/jpeg" else "image/jpeg",
                        sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L,
                        width = if (widthCol >= 0) cursor.getInt(widthCol) else 0,
                        height = if (heightCol >= 0) cursor.getInt(heightCol) else 0,
                        burstGroupId = burstMeta?.burstGroupId,
                        burstFrameIndex = burstMeta?.frameIndex ?: 0,
                        burstSharpnessScore = burstMeta?.sharpnessScore ?: 0.0,
                        isBurstBestShot = burstMeta?.isBestShot == true
                    )
                    break
                }
            }
        } catch (_: Exception) {}

        var latestVideo: MediaItem? = null
        try {
            val vidProjection = buildList {
                add(MediaStore.Video.Media._ID)
                add(MediaStore.Video.Media.DISPLAY_NAME)
                add(MediaStore.Video.Media.DATE_ADDED)
                add(MediaStore.Video.Media.MIME_TYPE)
                add(MediaStore.Video.Media.SIZE)
                add(MediaStore.Video.Media.WIDTH)
                add(MediaStore.Video.Media.HEIGHT)
                add(MediaStore.Video.Media.DURATION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.MediaColumns.IS_PENDING)
                }
            }.toTypedArray()
            val vidUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"
            context.contentResolver.query(vidUri, vidProjection, null, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
                val mimeCol = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                val widthCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
                val heightCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)
                val durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                val pendingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                } else {
                    -1
                }
                while (cursor.moveToNext()) {
                    if (pendingCol >= 0 && cursor.getInt(pendingCol) == 1) continue
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(vidUri, id)
                    if (!isMediaUriValid(uri)) continue
                    latestVideo = MediaItem(
                        id = id,
                        uri = uri,
                        isVideo = true,
                        displayName = if (nameCol >= 0) cursor.getString(nameCol) ?: "Video" else "Video",
                        dateAdded = if (dateCol >= 0) cursor.getLong(dateCol) else 0L,
                        mimeType = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "video/mp4" else "video/mp4",
                        sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L,
                        width = if (widthCol >= 0) cursor.getInt(widthCol) else 0,
                        height = if (heightCol >= 0) cursor.getInt(heightCol) else 0,
                        durationMs = if (durCol >= 0) cursor.getLong(durCol) else 0L
                    )
                    break
                }
            }
        } catch (_: Exception) {}

        return when {
            latestImage != null && latestVideo != null ->
                if (latestImage.dateAdded >= latestVideo.dateAdded) latestImage else latestVideo
            latestImage != null -> latestImage
            else -> latestVideo
        }
    }

    fun getMediaDetails(item: MediaItem): PhotoDetails {
        val formattedDate = if (item.dateAdded > 0L) {
            SimpleDateFormat("MMM d, yyyy · HH:mm:ss", Locale.getDefault()).format(Date(item.dateAdded * 1000))
        } else "Recent"

        val sizeBytes = item.sizeBytes
        val formattedSize = when {
            sizeBytes >= 1024 * 1024 -> String.format(Locale.US, "%.2f MB", sizeBytes / (1024.0 * 1024.0))
            sizeBytes >= 1024 -> String.format(Locale.US, "%.1f KB", sizeBytes / 1024.0)
            sizeBytes > 0 -> "$sizeBytes B"
            else -> "Standard"
        }

        val dimensions = if (item.width > 0 && item.height > 0) {
            "${item.width} × ${item.height}"
        } else "Standard resolution"

        val durStr = if (item.isVideo && item.durationMs > 0) {
            val sec = item.durationMs / 1000
            val min = sec / 60
            val s = sec % 60
            String.format(Locale.US, "%02d:%02d", min, s)
        } else null

        return PhotoDetails(
            uri = item.uri,
            title = item.displayName,
            dateTaken = formattedDate,
            dimensions = dimensions,
            fileSize = formattedSize,
            path = if (item.isVideo) "Movies/StuDO" else "Pictures/StuDO",
            mimeType = item.mimeType,
            isVideo = item.isVideo,
            duration = durStr
        )
    }

    fun getLatestPhotoUri(): Uri? {
        return getLatestValidMediaItem()?.uri
    }

    fun getMediaDimensionsAndSize(uri: Uri): Triple<Int, Int, Long> {
        var width = 0
        var height = 0
        var size = 0L
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                size = pfd.statSize
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFileDescriptor(pfd.fileDescriptor, null, options)
                width = options.outWidth
                height = options.outHeight
            }
        } catch (_: Exception) {}
        return Triple(width, height, size)
    }

    fun saveBitmapToGallery(
        bitmap: Bitmap,
        filenamePrefix: String = "StuDO_PANO_",
        quality: Int = 96
    ): Uri? {
        val now = Date()
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(now)
        val exifDateTime = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(now)
        val fileName = "${filenamePrefix}$timeStamp.jpg"
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.WIDTH, bitmap.width)
            put(MediaStore.Images.Media.HEIGHT, bitmap.height)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/StuDO")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                    throw IllegalStateException("Bitmap JPEG compression failed")
                }
            } ?: throw IllegalStateException("Unable to open MediaStore output stream")

            // Write clean EXIF metadata & normalized orientation (pixels are already upright)
            try {
                resolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                    val exif = ExifInterface(pfd.fileDescriptor)
                    exif.setAttribute(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL.toString()
                    )
                    exif.setAttribute(ExifInterface.TAG_DATETIME, exifDateTime)
                    exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifDateTime)
                    exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
                    exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
                    exif.saveAttributes()
                }
            } catch (_: Throwable) {}

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
            }
            uri
        } catch (_: Throwable) {
            deleteMedia(uri)
            null
        }
    }

    fun saveVideoFileToGallery(
        sourceFile: java.io.File,
        filenamePrefix: String = "StuDO_TL_",
        durationMs: Long = 0L,
        width: Int = 0,
        height: Int = 0
    ): Uri? {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return null
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val fileName = "${filenamePrefix}$timeStamp.mp4"
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (width > 0) put(MediaStore.Video.Media.WIDTH, width)
            if (height > 0) put(MediaStore.Video.Media.HEIGHT, height)
            if (durationMs > 0L) put(MediaStore.Video.Media.DURATION, durationMs)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/StuDO")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: throw IllegalStateException("Unable to open MediaStore video output stream")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
            }
            uri
        } catch (_: Throwable) {
            deleteMedia(uri)
            null
        }
    }
}
