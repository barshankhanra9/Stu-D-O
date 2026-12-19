package com.example.data

import android.content.ContentValues
import android.content.Context
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.location.Location
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.camera.core.ImageCaptureException
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.model.CameraFilter
import com.example.model.CaptureAspectRatio
import com.example.model.PortraitCaptureTier
import com.example.model.PortraitDepthSource
import com.example.model.WatermarkConfig
import com.example.model.WatermarkFont
import com.example.model.WatermarkLogoAlignment
import com.example.model.WatermarkLogoType
import com.example.model.WatermarkPosition
import com.example.model.WatermarkStyle
import com.example.model.WatermarkTextAlignment
import com.example.portrait.HardwareDepthFrame
import com.example.portrait.PortraitPipelineManager
import com.example.portrait.PortraitSidecarStorage
import com.example.util.VideoThumbnailUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * In-process registry holding live UI callbacks and transient objects (portrait depth provider,
 * private original storage, etc.) for expedited [SaveMediaWorker] tasks.
 * If the OS kills and restarts the process, [SaveMediaWorker] still recovers and saves the photo
 * using the persisted JPEG and metadata JSON in `cacheDir/pending_saves/`.
 */
object PendingSaveCallbackRegistry {
    data class LiveCaptureContext(
        val saveToken: AppCaptureSaveCoordinator.SaveToken,
        val privateOriginalStorage: PrivateOriginalStorageManager? = null,
        val portraitDepthFrameProvider: (() -> HardwareDepthFrame?)? = null,
        val portraitSidecarStorage: PortraitSidecarStorage? = null,
        val portraitPipelineManager: PortraitPipelineManager? = null,
        val onEvictionNotice: ((CacheEvictionResult) -> Unit)? = null,
        val onPortraitProcessed: ((PortraitDepthSource, Int, PortraitCaptureTier) -> Unit)? = null,
        val onThumbnailPreviewReady: ((Bitmap) -> Unit)? = null,
        val onPhotoSaved: ((Uri, Int, Int, Long) -> Unit)? = null,
        val onError: ((ImageCaptureException) -> Unit)? = null
    )

    private val entries = ConcurrentHashMap<String, LiveCaptureContext>()

    fun put(captureId: String, context: LiveCaptureContext) {
        entries[captureId] = context
    }

    fun get(captureId: String): LiveCaptureContext? = entries[captureId]

    fun remove(captureId: String): LiveCaptureContext? = entries.remove(captureId)

    internal fun clearForTesting() {
        entries.clear()
    }
}

/**
 * Persisted metadata sidecar stored alongside each recovery JPEG in `cacheDir/pending_saves/`.
 */
data class PendingPhotoMetadata(
    val captureId: String,
    val fileName: String,
    val rotationDegrees: Int,
    val aspectRatioName: String,
    val fullScreenAspectRatio: Float,
    val filterName: String,
    val isFrontCamera: Boolean,
    val mirrorSelfie: Boolean,
    val isSaveLocation: Boolean,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitude: Double? = null,
    val hasAltitude: Boolean = false,
    val locationTime: Long = 0L,
    val locationProvider: String? = null,
    val activeFocalLengthMm: Float? = null,
    val retainCleanOriginal: Boolean = false,
    val watermarkCacheLimitBytes: Long = 0L,
    val isPortraitMode: Boolean = false,
    val portraitBlurIntensity: Float = 0.62f,
    val portraitFocusX: Float? = null,
    val portraitFocusY: Float? = null,
    val isPortraitOemBokehCapture: Boolean = false,
    val applySoftwareHdrToneMapping: Boolean = false,
    val watermarkConfig: WatermarkConfig? = null
) {
    fun toLocationOrNull(): Location? {
        val lat = latitude ?: return null
        val lon = longitude ?: return null
        val alt = altitude
        return Location(locationProvider ?: "fused").apply {
            this.latitude = lat
            this.longitude = lon
            if (hasAltitude && alt != null) {
                this.altitude = alt
            }
            if (locationTime > 0L) {
                this.time = locationTime
            }
        }
    }

    fun toAspectRatio(): CaptureAspectRatio =
        CaptureAspectRatio.entries.firstOrNull { it.name == aspectRatioName } ?: CaptureAspectRatio.RATIO_4_3

    fun toFilter(): CameraFilter =
        CameraFilter.entries.firstOrNull { it.name == filterName } ?: CameraFilter.NATURAL

    fun toJsonString(): String {
        val obj = JSONObject().apply {
            put("captureId", captureId)
            put("fileName", fileName)
            put("rotationDegrees", rotationDegrees)
            put("aspectRatioName", aspectRatioName)
            put("fullScreenAspectRatio", fullScreenAspectRatio.toDouble())
            put("filterName", filterName)
            put("isFrontCamera", isFrontCamera)
            put("mirrorSelfie", mirrorSelfie)
            put("isSaveLocation", isSaveLocation)
            if (latitude != null) put("latitude", latitude)
            if (longitude != null) put("longitude", longitude)
            if (hasAltitude && altitude != null) {
                put("hasAltitude", true)
                put("altitude", altitude)
            }
            put("locationTime", locationTime)
            if (locationProvider != null) put("locationProvider", locationProvider)
            if (activeFocalLengthMm != null) put("activeFocalLengthMm", activeFocalLengthMm.toDouble())
            put("retainCleanOriginal", retainCleanOriginal)
            put("watermarkCacheLimitBytes", watermarkCacheLimitBytes)
            put("isPortraitMode", isPortraitMode)
            put("portraitBlurIntensity", portraitBlurIntensity.toDouble())
            if (portraitFocusX != null) put("portraitFocusX", portraitFocusX.toDouble())
            if (portraitFocusY != null) put("portraitFocusY", portraitFocusY.toDouble())
            put("isPortraitOemBokehCapture", isPortraitOemBokehCapture)
            put("applySoftwareHdrToneMapping", applySoftwareHdrToneMapping)
            if (watermarkConfig != null) {
                put("watermark", watermarkToJson(watermarkConfig))
            }
        }
        return obj.toString()
    }

    companion object {
        fun fromJsonString(raw: String): PendingPhotoMetadata {
            val obj = JSONObject(raw)
            return PendingPhotoMetadata(
                captureId = obj.getString("captureId"),
                fileName = obj.getString("fileName"),
                rotationDegrees = obj.optInt("rotationDegrees", 0),
                aspectRatioName = obj.optString("aspectRatioName", CaptureAspectRatio.RATIO_4_3.name),
                fullScreenAspectRatio = obj.optDouble("fullScreenAspectRatio", (9.0 / 20.0)).toFloat(),
                filterName = obj.optString("filterName", CameraFilter.NATURAL.name),
                isFrontCamera = obj.optBoolean("isFrontCamera", false),
                mirrorSelfie = obj.optBoolean("mirrorSelfie", true),
                isSaveLocation = obj.optBoolean("isSaveLocation", false),
                latitude = if (obj.has("latitude")) obj.getDouble("latitude") else null,
                longitude = if (obj.has("longitude")) obj.getDouble("longitude") else null,
                altitude = if (obj.has("altitude")) obj.getDouble("altitude") else null,
                hasAltitude = obj.optBoolean("hasAltitude", false),
                locationTime = obj.optLong("locationTime", 0L),
                locationProvider = obj.optString("locationProvider").takeIf { it.isNotEmpty() },
                activeFocalLengthMm = if (obj.has("activeFocalLengthMm")) obj.getDouble("activeFocalLengthMm").toFloat() else null,
                retainCleanOriginal = obj.optBoolean("retainCleanOriginal", false),
                watermarkCacheLimitBytes = obj.optLong("watermarkCacheLimitBytes", 0L),
                isPortraitMode = obj.optBoolean("isPortraitMode", false),
                portraitBlurIntensity = obj.optDouble("portraitBlurIntensity", 0.62).toFloat(),
                portraitFocusX = if (obj.has("portraitFocusX")) obj.getDouble("portraitFocusX").toFloat() else null,
                portraitFocusY = if (obj.has("portraitFocusY")) obj.getDouble("portraitFocusY").toFloat() else null,
                isPortraitOemBokehCapture = obj.optBoolean("isPortraitOemBokehCapture", false),
                applySoftwareHdrToneMapping = obj.optBoolean("applySoftwareHdrToneMapping", false),
                watermarkConfig = obj.optJSONObject("watermark")?.let { watermarkFromJson(it) }
            )
        }

        private fun watermarkToJson(cfg: WatermarkConfig): JSONObject = JSONObject().apply {
            put("isEnabled", cfg.isEnabled)
            put("style", cfg.style.name)
            put("customText", cfg.customText)
            put("secondaryText", cfg.secondaryText)
            put("position", cfg.position.name)
            put("customOffsetX", cfg.customOffsetX.toDouble())
            put("customOffsetY", cfg.customOffsetY.toDouble())
            put("font", cfg.font.name)
            put("isBold", cfg.isBold)
            put("fontSizeScale", cfg.fontSizeScale.toDouble())
            put("textColorHex", cfg.textColorHex)
            put("letterSpacing", cfg.letterSpacing.toDouble())
            put("hasShadow", cfg.hasShadow)
            put("textOpacity", cfg.textOpacity.toDouble())
            put("lineSpacing", cfg.lineSpacing.toDouble())
            put("textAlignment", cfg.textAlignment.name)
            put("logoType", cfg.logoType.name)
            if (cfg.customLogoUri != null) put("customLogoUri", cfg.customLogoUri)
            put("logoScale", cfg.logoScale.toDouble())
            put("logoOpacity", cfg.logoOpacity.toDouble())
            put("logoSpacingDp", cfg.logoSpacingDp)
            put("logoAlignment", cfg.logoAlignment.name)
            put("backgroundOpacity", cfg.backgroundOpacity.toDouble())
            put("backgroundColorHex", cfg.backgroundColorHex)
            put("borderThicknessDp", cfg.borderThicknessDp)
            put("cornerRadiusDp", cfg.cornerRadiusDp)
            put("paddingDp", cfg.paddingDp)
            put("rotationDegrees", cfg.rotationDegrees.toDouble())
            put("marginScale", cfg.marginScale.toDouble())
            put("showManufacturer", cfg.showManufacturer)
            put("showDateTime", cfg.showDateTime)
            put("showDeviceModel", cfg.showDeviceModel)
            put("showLensInfo", cfg.showLensInfo)
            put("showExifSpecs", cfg.showExifSpecs)
            put("showResolution", cfg.showResolution)
        }

        private fun watermarkFromJson(obj: JSONObject): WatermarkConfig = WatermarkConfig(
            isEnabled = obj.optBoolean("isEnabled", false),
            style = WatermarkStyle.entries.firstOrNull { it.name == obj.optString("style") } ?: WatermarkStyle.LEICA_FRAME,
            customText = obj.optString("customText", "Shot on STU•D•O"),
            secondaryText = obj.optString("secondaryText", "OPTICAL SYSTEM · ULTRA HD"),
            position = WatermarkPosition.entries.firstOrNull { it.name == obj.optString("position") } ?: WatermarkPosition.FRAME_BORDER,
            customOffsetX = obj.optDouble("customOffsetX", 0.85).toFloat(),
            customOffsetY = obj.optDouble("customOffsetY", 0.92).toFloat(),
            font = WatermarkFont.entries.firstOrNull { it.name == obj.optString("font") } ?: WatermarkFont.SANS_SERIF,
            isBold = obj.optBoolean("isBold", true),
            fontSizeScale = obj.optDouble("fontSizeScale", 1.0).toFloat(),
            textColorHex = obj.optString("textColorHex", "#FFFFFF"),
            letterSpacing = obj.optDouble("letterSpacing", 0.05).toFloat(),
            hasShadow = obj.optBoolean("hasShadow", true),
            textOpacity = obj.optDouble("textOpacity", 1.0).toFloat(),
            lineSpacing = obj.optDouble("lineSpacing", 1.15).toFloat(),
            textAlignment = WatermarkTextAlignment.entries.firstOrNull { it.name == obj.optString("textAlignment") } ?: WatermarkTextAlignment.START,
            logoType = WatermarkLogoType.entries.firstOrNull { it.name == obj.optString("logoType") } ?: WatermarkLogoType.APP_ICON,
            customLogoUri = obj.optString("customLogoUri").takeIf { it.isNotEmpty() },
            logoScale = obj.optDouble("logoScale", 1.0).toFloat(),
            logoOpacity = obj.optDouble("logoOpacity", 1.0).toFloat(),
            logoSpacingDp = obj.optInt("logoSpacingDp", 12),
            logoAlignment = WatermarkLogoAlignment.entries.firstOrNull { it.name == obj.optString("logoAlignment") } ?: WatermarkLogoAlignment.START,
            backgroundOpacity = obj.optDouble("backgroundOpacity", 1.0).toFloat(),
            backgroundColorHex = obj.optString("backgroundColorHex", "#FFFFFF"),
            borderThicknessDp = obj.optInt("borderThicknessDp", 0),
            cornerRadiusDp = obj.optInt("cornerRadiusDp", 0),
            paddingDp = obj.optInt("paddingDp", 16),
            rotationDegrees = obj.optDouble("rotationDegrees", 0.0).toFloat(),
            marginScale = obj.optDouble("marginScale", 1.0).toFloat(),
            showManufacturer = obj.optBoolean("showManufacturer", true),
            showDateTime = obj.optBoolean("showDateTime", true),
            showDeviceModel = obj.optBoolean("showDeviceModel", true),
            showLensInfo = obj.optBoolean("showLensInfo", true),
            showExifSpecs = obj.optBoolean("showExifSpecs", true),
            showResolution = obj.optBoolean("showResolution", false)
        )
    }
}

/**
 * Expedited WorkManager worker guaranteeing crash-proof gallery commits for:
 * 1. [ACTION_SAVE_PHOTO]: reads JPEG + metadata JSON from `cacheDir/pending_saves/`, processes
 *    crop/filter/HDR/portrait/watermark, commits to `MediaStore` (`IS_PENDING = 0`), updates the
 *    recent thumbnail via [AppCaptureSaveCoordinator.notifyMediaCommitted], and deletes temp files.
 * 2. [ACTION_FINALIZE_VIDEO]: ensures `MediaStore` `IS_PENDING = 0` (deleting corrupt 0-byte files),
 *    pre-warms the video thumbnail, and notifies [AppCaptureSaveCoordinator.notifyMediaCommitted].
 */
class SaveMediaWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = CaptureSaveForegroundService.buildCaptureSaveNotification(
            context = applicationContext,
            pendingCount = AppCaptureSaveCoordinator.currentPendingSaveCount().coerceAtLeast(1)
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ForegroundInfo(
                CaptureSaveForegroundService.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
            )
        } else {
            ForegroundInfo(CaptureSaveForegroundService.NOTIFICATION_ID, notification)
        }
    }

    override suspend fun doWork(): Result = withContext(NonCancellable + Dispatchers.IO) {
        AppCaptureSaveCoordinator.init(applicationContext)
        when (inputData.getString(KEY_ACTION) ?: ACTION_SAVE_PHOTO) {
            ACTION_FINALIZE_VIDEO -> handleFinalizeVideo()
            else -> handleSavePhoto()
        }
    }

    private suspend fun handleSavePhoto(): Result {
        val captureId = inputData.getString(KEY_CAPTURE_ID) ?: return Result.failure()
        val jpegPath = inputData.getString(KEY_JPEG_PATH)
        val metaPath = inputData.getString(KEY_META_PATH)
        val pendingDir = getPendingSavesDir(applicationContext)
        val jpegFile = if (!jpegPath.isNullOrBlank()) File(jpegPath) else File(pendingDir, "$captureId.jpg")
        val metaFile = if (!metaPath.isNullOrBlank()) File(metaPath) else File(pendingDir, "$captureId.meta.json")

        val live = PendingSaveCallbackRegistry.remove(captureId)
        val saveToken = live?.saveToken
        val manager = MediaCaptureManager(applicationContext)

        return try {
            if (!jpegFile.exists() || jpegFile.length() <= 0L) {
                live?.onError?.invoke(
                    ImageCaptureException(
                        androidx.camera.core.ImageCapture.ERROR_FILE_IO,
                        "Pending photo recovery file missing or empty",
                        null
                    )
                )
                return Result.failure()
            }

            val meta = if (metaFile.exists()) {
                runCatching {
                    PendingPhotoMetadata.fromJsonString(metaFile.readText(Charsets.UTF_8))
                }.getOrNull()
            } else {
                null
            } ?: PendingPhotoMetadata(
                captureId = captureId,
                fileName = "StuDO_${System.currentTimeMillis()}.jpg",
                rotationDegrees = 0,
                aspectRatioName = CaptureAspectRatio.RATIO_4_3.name,
                fullScreenAspectRatio = 9f / 20f,
                filterName = CameraFilter.NATURAL.name,
                isFrontCamera = false,
                mirrorSelfie = true,
                isSaveLocation = false
            )

            val jpegBytes = jpegFile.readBytes()
            val savedResult = manager.commitPendingPhotoFromWorker(
                jpegBytes = jpegBytes,
                metadata = meta,
                liveContext = live
            )

            if (savedResult) {
                safeDelete(jpegFile)
                safeDelete(metaFile)
                Result.success()
            } else if (runAttemptCount < 2) {
                Result.retry()
            } else {
                safeDelete(jpegFile)
                safeDelete(metaFile)
                Result.failure()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "SaveMediaWorker photo commit failed for $captureId: ${t.message}", t)
            if (runAttemptCount < 2 && jpegFile.exists() && jpegFile.length() > 0L) {
                Result.retry()
            } else {
                live?.onError?.invoke(
                    ImageCaptureException(
                        androidx.camera.core.ImageCapture.ERROR_FILE_IO,
                        "Failed saving photo in background worker: ${t.message}",
                        t
                    )
                )
                safeDelete(jpegFile)
                safeDelete(metaFile)
                Result.failure()
            }
        } finally {
            AppCaptureSaveCoordinator.completeExternalSave(saveToken)
        }
    }

    private suspend fun handleFinalizeVideo(): Result {
        val uriString = inputData.getString(KEY_VIDEO_URI) ?: return Result.failure()
        val displayName = inputData.getString(KEY_DISPLAY_NAME) ?: "StuDO_VID_${System.currentTimeMillis()}.mp4"
        val message = inputData.getString(KEY_MESSAGE)
        val hasError = inputData.getBoolean(KEY_HAS_ERROR, false)
        val errorCode = inputData.getInt(KEY_ERROR_CODE, 0)
        val videoUri = runCatching { uriString.toUri() }.getOrElse { Uri.EMPTY }
        if (videoUri == Uri.EMPTY) return Result.failure()

        return try {
            val manager = MediaCaptureManager(applicationContext)
            val fileSize = try {
                applicationContext.contentResolver.openFileDescriptor(videoUri, "r")?.use { it.statSize } ?: 0L
            } catch (_: Throwable) {
                0L
            }
            val isEmptyOrCorrupt = fileSize <= 0L || (
                hasError && (
                    errorCode == androidx.camera.video.VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA ||
                        errorCode == androidx.camera.video.VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE
                    )
                )

            if (isEmptyOrCorrupt) {
                manager.deleteMedia(videoUri)
                return Result.success()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                try {
                    applicationContext.contentResolver.update(videoUri, values, null, null)
                } catch (e: Throwable) {
                    Log.w(TAG, "Unable to clear IS_PENDING on video $videoUri: ${e.message}")
                }
            }

            try {
                VideoThumbnailUtil.loadThumbnail(applicationContext, videoUri)
            } catch (_: Throwable) {}

            val (w, h, size) = manager.getMediaDimensionsAndSize(videoUri)
            AppCaptureSaveCoordinator.notifyMediaCommitted(
                uri = videoUri,
                isVideo = true,
                displayName = displayName,
                width = w,
                height = h,
                sizeBytes = if (size > 0L) size else fileSize,
                message = message
            )
            Result.success()
        } catch (t: Throwable) {
            Log.e(TAG, "SaveMediaWorker video finalize failed for $videoUri: ${t.message}", t)
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    private fun safeDelete(file: File) {
        try {
            if (file.exists()) file.delete()
        } catch (_: Throwable) {}
    }

    companion object {
        private const val TAG = "SaveMediaWorker"
        const val PENDING_SAVES_DIR_NAME = "pending_saves"
        const val TAG_PHOTO_SAVE = "studo_photo_save"
        const val TAG_VIDEO_FINALIZE = "studo_video_finalize"

        const val KEY_ACTION = "action"
        const val KEY_CAPTURE_ID = "capture_id"
        const val KEY_JPEG_PATH = "jpeg_path"
        const val KEY_META_PATH = "meta_path"
        const val KEY_VIDEO_URI = "video_uri"
        const val KEY_DISPLAY_NAME = "display_name"
        const val KEY_MESSAGE = "message"
        const val KEY_HAS_ERROR = "has_error"
        const val KEY_ERROR_CODE = "error_code"

        const val ACTION_SAVE_PHOTO = "save_photo"
        const val ACTION_FINALIZE_VIDEO = "finalize_video"

        fun getPendingSavesDir(context: Context): File {
            return File(context.cacheDir, PENDING_SAVES_DIR_NAME).apply {
                if (!exists()) mkdirs()
            }
        }

        fun enqueuePhotoSave(
            context: Context,
            captureId: String,
            jpegFile: File,
            metaFile: File
        ): Boolean {
            return try {
                val request = OneTimeWorkRequestBuilder<SaveMediaWorker>()
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .addTag(TAG_PHOTO_SAVE)
                    .setInputData(
                        workDataOf(
                            KEY_ACTION to ACTION_SAVE_PHOTO,
                            KEY_CAPTURE_ID to captureId,
                            KEY_JPEG_PATH to jpegFile.absolutePath,
                            KEY_META_PATH to metaFile.absolutePath
                        )
                    )
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(
                        "save_photo_$captureId",
                        ExistingWorkPolicy.KEEP,
                        request
                    )
                true
            } catch (t: Throwable) {
                Log.w(TAG, "WorkManager enqueuePhotoSave unavailable, falling back: ${t.message}")
                false
            }
        }

        fun enqueueVideoFinalize(
            context: Context,
            videoUri: Uri,
            displayName: String,
            message: String? = null,
            hasError: Boolean = false,
            errorCode: Int = 0
        ): Boolean {
            if (videoUri == Uri.EMPTY) return false
            return try {
                val uniqueKey = "finalize_video_${videoUri.lastPathSegment ?: videoUri.toString().hashCode()}"
                val request = OneTimeWorkRequestBuilder<SaveMediaWorker>()
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .addTag(TAG_VIDEO_FINALIZE)
                    .setInputData(
                        workDataOf(
                            KEY_ACTION to ACTION_FINALIZE_VIDEO,
                            KEY_VIDEO_URI to videoUri.toString(),
                            KEY_DISPLAY_NAME to displayName,
                            KEY_MESSAGE to message,
                            KEY_HAS_ERROR to hasError,
                            KEY_ERROR_CODE to errorCode
                        )
                    )
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(
                        uniqueKey,
                        ExistingWorkPolicy.REPLACE,
                        request
                    )
                true
            } catch (t: Throwable) {
                Log.w(TAG, "WorkManager enqueueVideoFinalize unavailable: ${t.message}")
                false
            }
        }
    }
}
