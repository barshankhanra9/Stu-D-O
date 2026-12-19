package com.example.util

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CaptureRequest
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraInfo
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import com.example.data.AppCaptureSaveCoordinator
import com.example.data.CacheEvictionResult
import com.example.data.PrivateOriginalStorageManager
import com.example.mode.OpenCvRuntime
import com.example.model.CameraFilter
import com.example.model.CaptureAspectRatio
import com.example.model.WatermarkConfig
import com.example.night.NightFrameStacker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Computed exposure-compensation indices for a 3-frame HDR bracket (`-1.5 EV`, `0.0 EV`, `+1.5 EV`).
 */
data class HdrBracketIndices(
    val underEvIndex: Int,
    val normalEvIndex: Int,
    val overEvIndex: Int,
    val evStep: Float
) {
    /** Acquisition order: reference `0.0 EV` first for crisp EXIF & alignment anchor, then under/over. */
    val orderedIndices: List<Int>
        get() = listOf(normalEvIndex, underEvIndex, overEvIndex)
}

data class HdrFusionSaveResult(
    val uri: Uri,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val displayName: String,
    val usedMultiFrameFusion: Boolean,
    val bracketFrameCount: Int
)

/**
 * OpenCV Multi-Frame Exposure Fusion HDR Fallback Pipeline.
 *
 * Activated strictly when HDR is enabled in Photo mode and CameraX hardware `ExtensionMode.HDR`
 * is unavailable or cannot bind on the current lens.
 *
 * Pipeline:
 * 1. Captures 3 rapid bracketed exposures (`-1.5 EV`, `0.0 EV`, `+1.5 EV`) in memory.
 * 2. Aligns handheld shake offsets in C++ via `Photo.createAlignMTB()`.
 * 3. Fuses exposures with `Photo.createMergeMertens()` (keeping shadow detail and sky headroom).
 * 4. Soft-clamps & converts the 32-bit float fusion output cleanly back to an 8-bit sRGB `Bitmap`.
 * 5. Gracefully falls back to single-frame [HdrToneMapper.applyHdrToneMapping] whenever EV
 *    bracketing is unsupported on a lens or multi-frame acquisition/fusion fails.
 */
object OpenCvHdrFusionPipeline {

    private const val TAG = "OpenCvHdrFusion"
    const val BRACKET_EV_OFFSET = 1.5f
    private const val EV_SETTLE_DELAY_MS = 95L

    private val hdrCaptureExecutor = Executors.newSingleThreadExecutor()

    /**
     * Resolves clamped `-1.5 EV`, `0.0 EV`, `+1.5 EV` exposure compensation indices for [cameraInfo].
     * Returns `null` if the active lens does not expose a usable EV bracketing range.
     */
    fun resolveBracketIndices(cameraInfo: CameraInfo?): HdrBracketIndices? {
        val state = try {
            cameraInfo?.exposureState
        } catch (_: Throwable) {
            null
        } ?: return null

        if (!state.isExposureCompensationSupported) return null
        val range = state.exposureCompensationRange
        val stepRational = state.exposureCompensationStep
        val step = try {
            stepRational.toFloat()
        } catch (_: Throwable) {
            0f
        }
        if (step <= 0.0001f || !step.isFinite()) return null

        val baseIdx = state.exposureCompensationIndex.coerceIn(range.lower, range.upper)
        val deltaSteps = (BRACKET_EV_OFFSET / step).roundToInt().coerceAtLeast(1)
        val underIdx = (baseIdx - deltaSteps).coerceIn(range.lower, range.upper)
        val overIdx = (baseIdx + deltaSteps).coerceIn(range.lower, range.upper)

        // Require distinct under- and over-exposed steps around reference for true HDR bracketing
        if (underIdx >= baseIdx || overIdx <= baseIdx) return null
        return HdrBracketIndices(
            underEvIndex = underIdx,
            normalEvIndex = baseIdx,
            overEvIndex = overIdx,
            evStep = step
        )
    }

    /**
     * Aligns and fuses a list of upright same-sized [Bitmap] exposures using OpenCV C++
     * `Photo.createAlignMTB()` + `Photo.createMergeMertens()`.
     *
     * Does NOT recycle caller-owned input bitmaps. Returns `null` if OpenCV native runtime
     * is unavailable or fewer than 2 valid frames are supplied.
     */
    fun fuseBitmapsWithOpenCv(bitmaps: List<Bitmap>): Bitmap? {
        if (bitmaps.size < 2 || !OpenCvRuntime.ensureInitialized()) return null

        val refW = bitmaps[0].width
        val refH = bitmaps[0].height
        if (refW < 16 || refH < 16) return null

        val srcBgrMats = ArrayList<Mat>(bitmaps.size)
        val alignedBgrMats = ArrayList<Mat>(bitmaps.size)
        val fusion32F = Mat()
        val outBgr8U = Mat()
        val outRgba = Mat()

        return try {
            for (bmp in bitmaps) {
                if (bmp.isRecycled || bmp.width != refW || bmp.height != refH) continue
                val rgba = Mat()
                val bgr = Mat()
                try {
                    Utils.bitmapToMat(bmp, rgba)
                    Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
                    srcBgrMats.add(bgr)
                } catch (t: Throwable) {
                    runCatching { bgr.release() }
                    throw t
                } finally {
                    runCatching { rgba.release() }
                }
            }

            if (srcBgrMats.size < 2) return null

            // Align hand-shake shifts in C++ using Median Threshold Bitmaps (exposure-invariant)
            val alignMtb = Photo.createAlignMTB()
            alignMtb.process(srcBgrMats, alignedBgrMats)

            // Release unaligned source mats immediately before Mertens Laplacian pyramid allocation
            srcBgrMats.forEach { runCatching { it.release() } }
            srcBgrMats.clear()

            if (alignedBgrMats.size < 2) return null

            // Merge aligned bracketed frames using Mertens exposure fusion (returns CV_32FC3)
            val mergeMertens = Photo.createMergeMertens(1.0f, 1.0f, 0.0f)
            mergeMertens.process(alignedBgrMats, fusion32F)

            // Release aligned source mats immediately once float fusion output is built
            alignedBgrMats.forEach { runCatching { it.release() } }
            alignedBgrMats.clear()

            if (fusion32F.empty()) return null

            // Cleanly map float fusion output back to 8-bit sRGB without blown skies or shadow noise
            convertMertensFloatTo8BitBgr(fusion32F, outBgr8U)
            Imgproc.cvtColor(outBgr8U, outRgba, Imgproc.COLOR_BGR2RGBA)

            Bitmap.createBitmap(outRgba.cols(), outRgba.rows(), Bitmap.Config.ARGB_8888).also { out ->
                Utils.matToBitmap(outRgba, out)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "OpenCV HDR AlignMTB+MergeMertens failed, will fall back: ${t.message}")
            null
        } finally {
            srcBgrMats.forEach { runCatching { it.release() } }
            alignedBgrMats.forEach { runCatching { it.release() } }
            runCatching { fusion32F.release() }
            runCatching { outBgr8U.release() }
            runCatching { outRgba.release() }
        }
    }

    /**
     * Converts Mertens `CV_32FC3` output into clean 8-bit `CV_8UC3` sRGB BGR:
     * - Patches any NaN/Inf values.
     * - Prevents harsh sky clipping when Laplacian pyramid reconstruction overshoots `1.0`.
     * - Gently clamps shadows to `0.0` before scaling to `[0, 255]`.
     */
    private fun convertMertensFloatTo8BitBgr(fusion32F: Mat, dstBgr8U: Mat) {
        Core.patchNaNs(fusion32F, 0.0)
        Core.max(fusion32F, Scalar.all(0.0), fusion32F)

        val flatView = fusion32F.reshape(1)
        val minMax = try {
            Core.minMaxLoc(flatView)
        } finally {
            runCatching { flatView.release() }
        }

        // Apply gentle global headroom scaling only when pyramid reconstruction overshoots 1.0
        val peak = minMax.maxVal
        if (peak.isFinite() && peak > 1.04) {
            val dampedPeak = 1.0 + min(peak - 1.0, 0.45) * 0.65
            val scale = 1.0 / dampedPeak
            Core.multiply(fusion32F, Scalar.all(scale), fusion32F)
        }
        Core.min(fusion32F, Scalar.all(1.0), fusion32F)
        fusion32F.convertTo(dstBgr8U, CvType.CV_8UC3, 255.0)
    }

    /**
     * Decodes a bracket of compressed JPEG exposures sequentially (capped to device-safe dimensions),
     * aligns/fuses via [fuseBitmapsWithOpenCv], and releases all temporary decoded bitmaps.
     */
    fun fuseJpegBracket(
        jpegFrames: List<ByteArray>,
        maxLongestEdgePx: Int,
        mirrorHorizontal: Boolean = false
    ): Bitmap? {
        if (jpegFrames.size < 2 || !OpenCvRuntime.ensureInitialized()) return null
        val decoded = ArrayList<Bitmap>(jpegFrames.size)
        return try {
            val ref = NightFrameStacker.decodeUprightCappedBitmap(
                jpegBytes = jpegFrames[0],
                maxLongestEdgePx = maxLongestEdgePx,
                mirrorHorizontal = mirrorHorizontal
            ) ?: return null
            decoded.add(ref)
            val targetW = ref.width
            val targetH = ref.height

            for (i in 1 until jpegFrames.size) {
                val frame = NightFrameStacker.decodeUprightCappedBitmap(
                    jpegBytes = jpegFrames[i],
                    maxLongestEdgePx = maxLongestEdgePx,
                    mirrorHorizontal = mirrorHorizontal,
                    exactTargetWidth = targetW,
                    exactTargetHeight = targetH
                )
                if (frame != null) {
                    decoded.add(frame)
                }
            }
            if (decoded.size < 2) return null
            fuseBitmapsWithOpenCv(decoded)
        } finally {
            decoded.forEach { if (!it.isRecycled) runCatching { it.recycle() } }
        }
    }

    /**
     * Executes the complete bracketed software HDR capture flow:
     * 1. Acquires 3 rapid bracketed exposures (`0.0 EV`, `-1.5 EV`, `+1.5 EV`) in memory.
     * 2. Restores original preview EV/AWB state immediately.
     * 3. Fuses via OpenCV `AlignMTB` + `MergeMertens` on [Dispatchers.Default].
     * 4. Falls back gracefully to single-frame [HdrToneMapper.applyHdrToneMapping] on the `0.0 EV`
     *    frame if fewer than 2 bracket frames succeed or OpenCV fusion returns `null`.
     * 5. Applies crop/filter/private-original/watermark and commits `*_HDR.jpg` to MediaStore.
     */
    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    suspend fun captureAndSaveBracketedHdr(
        appContext: Context,
        imageCapture: ImageCapture,
        cameraControl: CameraControl,
        cameraInfo: CameraInfo,
        bracket: HdrBracketIndices,
        aspectRatio: CaptureAspectRatio,
        fullScreenAspectRatio: Float,
        filter: CameraFilter,
        isFrontCamera: Boolean,
        mirrorSelfie: Boolean,
        watermarkConfig: WatermarkConfig?,
        isSaveLocation: Boolean,
        activeFocalLengthMm: Float?,
        privateOriginalStorage: PrivateOriginalStorageManager?,
        retainCleanOriginal: Boolean,
        watermarkCacheLimitBytes: Long,
        onEvictionNotice: ((CacheEvictionResult) -> Unit)? = null,
        onCaptureStarted: () -> Unit = {},
        onShutterReady: () -> Unit = {},
        onBracketProgress: (capturedCount: Int, totalCount: Int, isProcessingStage: Boolean) -> Unit = { _, _, _ -> }
    ): HdrFusionSaveResult {
        val originalExposureIndex = bracket.normalEvIndex
        val c2Control = try {
            Camera2CameraControl.from(cameraControl)
        } catch (_: Throwable) {
            null
        }

        val totalBracketFrames = bracket.orderedIndices.size
        val bracketJpegs = ArrayList<ByteArray>(totalBracketFrames)
        var refExifTags: Map<String, String> = emptyMap()
        var refMetadata: RealCameraMetadata? = null
        val saveToken = AppCaptureSaveCoordinator.beginExternalSave()

        try {
            try {
                onBracketProgress(0, totalBracketFrames, false)
                // Lock AWB so all 3 exposures share identical white balance without color shifts
                try {
                    c2Control?.setCaptureRequestOptions(
                        CaptureRequestOptions.Builder()
                            .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, true)
                            .build()
                    )
                } catch (_: Throwable) {}

                var firedStart = false
                for ((stepIdx, evIndex) in bracket.orderedIndices.withIndex()) {
                    try {
                        cameraControl.setExposureCompensationIndex(evIndex)
                        if (stepIdx > 0) {
                            delay(EV_SETTLE_DELAY_MS)
                        }
                    } catch (t: Throwable) {
                        Log.d(TAG, "HDR bracket EV step $evIndex failed: ${t.message}")
                        if (stepIdx > 0) break
                    }

                    val frameBytes = try {
                        captureSingleInMemoryJpeg(
                            imageCapture = imageCapture,
                            onFirstCaptureStarted = if (!firedStart) {
                                firedStart = true
                                onCaptureStarted
                            } else null
                        )
                    } catch (t: Throwable) {
                        if (stepIdx == 0) throw t
                        Log.w(TAG, "HDR bracket frame $stepIdx skipped: ${t.message}")
                        break
                    }

                    bracketJpegs.add(frameBytes)
                    if (stepIdx == 0) {
                        refExifTags = extractExifTags(frameBytes, isSaveLocation)
                        refMetadata = CameraMetadataUtil.fromByteArray(frameBytes)
                    }
                    onBracketProgress(bracketJpegs.size, totalBracketFrames, false)
                }
            } finally {
                try {
                    c2Control?.clearCaptureRequestOptions()
                } catch (_: Throwable) {}
                try {
                    cameraControl.setExposureCompensationIndex(originalExposureIndex)
                } catch (_: Throwable) {}
                onBracketProgress(bracketJpegs.size, totalBracketFrames, true)
                onShutterReady()
            }

            if (bracketJpegs.isEmpty()) {
                throw IllegalStateException("No frames captured for HDR exposure bracket")
            }

            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val isLowRam = try { am?.isLowRamDevice == true } catch (_: Throwable) { false }
            val maxEdgePx = NightFrameStacker.recommendedMaxEdgePx(isLowRam)

            val shouldMirror = isFrontCamera && mirrorSelfie
            var workingBitmap: Bitmap? = null

            return withContext(NonCancellable) {
                var usedMultiFrame = false
                val capturedCount = bracketJpegs.size

                val fused = withContext(Dispatchers.Default) {
                    if (bracketJpegs.size >= 2) {
                        fuseJpegBracket(
                            jpegFrames = bracketJpegs,
                            maxLongestEdgePx = maxEdgePx,
                            mirrorHorizontal = shouldMirror
                        )
                    } else {
                        null
                    }
                }

                workingBitmap = if (fused != null) {
                    usedMultiFrame = true
                    fused
                } else {
                    Log.i(TAG, "Falling back to single-frame HdrToneMapper for HDR shot")
                    withContext(Dispatchers.Default) {
                        val single = NightFrameStacker.decodeUprightCappedBitmap(
                            jpegBytes = bracketJpegs[0],
                            maxLongestEdgePx = maxEdgePx,
                            mirrorHorizontal = shouldMirror
                        ) ?: throw IllegalStateException("Failed to decode HDR reference frame")
                        HdrToneMapper.applyHdrToneMapping(single, recycleSource = true)
                    }
                }
                bracketJpegs.clear()

                val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
                val displayName = HdrToneMapper.buildHdrPhotoDisplayName(
                    prefix = "StuDO_",
                    timeStamp = timeStamp,
                    isHdrActive = true
                )

                val result = withContext(Dispatchers.IO) {
                    var currentBmp = workingBitmap!!
                    val cropped = AspectRatioCropUtil.cropBitmapIfNeeded(
                        bitmap = currentBmp,
                        aspectRatio = aspectRatio,
                        fullScreenAspectRatio = fullScreenAspectRatio
                    )
                    if (cropped !== currentBmp) {
                        currentBmp.recycle()
                        currentBmp = cropped
                        workingBitmap = currentBmp
                    }

                    if (filter != CameraFilter.NATURAL) {
                        currentBmp = CameraLiveFilterEngine.applyFilterToBitmap(
                            source = currentBmp,
                            filter = filter,
                            recycleSource = true
                        )
                        workingBitmap = currentBmp
                    }

                    val hasWatermark = watermarkConfig?.isEnabled == true
                    var retainedEntryId: String? = null
                    if (hasWatermark && retainCleanOriginal && privateOriginalStorage != null) {
                        val meta = CameraMetadataUtil.withActiveFocalLengthIfMissing(
                            refMetadata ?: CameraMetadataUtil.fallbackMetadata(currentBmp.width, currentBmp.height),
                            activeFocalLengthMm
                        )
                        val entry = privateOriginalStorage.saveOriginalFromBitmap(
                            bitmap = currentBmp,
                            exifAttributes = refExifTags,
                            metadata = meta,
                            isSaveLocation = isSaveLocation,
                            protectUntilUnmarked = true
                        )
                        retainedEntryId = entry?.originalId
                    }

                    if (hasWatermark && watermarkConfig != null) {
                        val meta = CameraMetadataUtil.withActiveFocalLengthIfMissing(
                            refMetadata ?: CameraMetadataUtil.fallbackMetadata(currentBmp.width, currentBmp.height),
                            activeFocalLengthMm
                        )
                        val stamped = WatermarkPainter.applyWatermark(currentBmp, watermarkConfig, meta, appContext)
                        if (stamped !== currentBmp) {
                            currentBmp.recycle()
                            currentBmp = stamped
                            workingBitmap = currentBmp
                        }
                    }

                    val (savedUri, fileBytes) = writeBitmapToMediaStore(
                        appContext = appContext,
                        bitmap = currentBmp,
                        displayName = displayName,
                        exifAttributes = refExifTags,
                        isSaveLocation = isSaveLocation
                    )

                    if (retainedEntryId != null && privateOriginalStorage != null && watermarkConfig != null) {
                        privateOriginalStorage.linkGalleryOutput(savedUri, retainedEntryId, watermarkConfig)
                        val eviction = privateOriginalStorage.enforceCacheLimitBytes(
                            limitBytes = watermarkCacheLimitBytes,
                            protectedOriginalId = retainedEntryId
                        )
                        privateOriginalStorage.unmarkOriginalActive(retainedEntryId)
                        if (eviction.evictedCount > 0) {
                            withContext(Dispatchers.Main) {
                                onEvictionNotice?.invoke(eviction)
                            }
                        }
                    }

                    AppCaptureSaveCoordinator.notifyMediaCommitted(
                        uri = savedUri,
                        isVideo = false,
                        displayName = displayName,
                        width = currentBmp.width,
                        height = currentBmp.height,
                        sizeBytes = fileBytes
                    )

                    HdrFusionSaveResult(
                        uri = savedUri,
                        width = currentBmp.width,
                        height = currentBmp.height,
                        sizeBytes = fileBytes,
                        displayName = displayName,
                        usedMultiFrameFusion = usedMultiFrame,
                        bracketFrameCount = capturedCount
                    )
                }
                result
            }
        } finally {
            bracketJpegs.clear()
            AppCaptureSaveCoordinator.completeExternalSave(saveToken)
        }
    }

    private suspend fun captureSingleInMemoryJpeg(
        imageCapture: ImageCapture,
        onFirstCaptureStarted: (() -> Unit)?
    ): ByteArray {
        return suspendCancellableCoroutine { cont ->
            imageCapture.takePicture(
                hdrCaptureExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureStarted() {
                        onFirstCaptureStarted?.invoke()
                    }

                    override fun onCaptureSuccess(image: ImageProxy) {
                        try {
                            val bytes = imageProxyToJpegBytes(image)
                            if (cont.isActive) cont.resume(bytes)
                        } catch (t: Throwable) {
                            if (cont.isActive) cont.resumeWithException(t)
                        } finally {
                            try { image.close() } catch (_: Throwable) {}
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resumeWithException(exception)
                    }
                }
            )
        }
    }

    private fun imageProxyToJpegBytes(image: ImageProxy): ByteArray {
        return when (image.format) {
            ImageFormat.JPEG -> {
                val buf = image.planes[0].buffer
                buf.rewind()
                ByteArray(buf.remaining()).also { buf.get(it) }
            }
            ImageFormat.YUV_420_888 -> {
                val bmp = image.toBitmap()
                try {
                    ByteArrayOutputStream().use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 96, out)
                        out.toByteArray()
                    }
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
            else -> {
                val bmp = image.toBitmap()
                try {
                    ByteArrayOutputStream().use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 96, out)
                        out.toByteArray()
                    }
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
        }
    }

    private fun extractExifTags(jpegBytes: ByteArray, isSaveLocation: Boolean): Map<String, String> {
        val map = mutableMapOf<String, String>()
        try {
            ByteArrayInputStream(jpegBytes).use { stream ->
                val exif = ExifInterface(stream)
                val baseTags = listOf(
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
                for (t in baseTags) {
                    exif.getAttribute(t)?.let { map[t] = it }
                }
                if (isSaveLocation) {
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
                        exif.getAttribute(t)?.let { map[t] = it }
                    }
                }
            }
        } catch (_: Throwable) {}
        return map
    }

    private fun writeBitmapToMediaStore(
        appContext: Context,
        bitmap: Bitmap,
        displayName: String,
        exifAttributes: Map<String, String>,
        isSaveLocation: Boolean
    ): Pair<Uri, Long> {
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/StuDO")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = appContext.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
            ?: throw IllegalStateException("Failed to create MediaStore entry for HDR photo")

        var tempFile: java.io.File? = null
        try {
            tempFile = java.io.File.createTempFile("studo_hdr_", ".jpg", appContext.cacheDir)
            java.io.RandomAccessFile(tempFile, "rw").use { raf ->
                java.io.BufferedOutputStream(java.io.FileOutputStream(raf.fd), 256 * 1024).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 96, out)
                    out.flush()
                }
                val size = raf.channel.size()
                if (size > 0L) {
                    resolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                        java.io.FileOutputStream(pfd.fileDescriptor).channel.use { dst ->
                            try {
                                dst.truncate(0)
                                dst.position(0)
                            } catch (_: Throwable) {}
                            raf.channel.position(0)
                            raf.channel.transferTo(0, size, dst)
                        }
                    }
                }
            }

            try {
                resolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                    val destExif = ExifInterface(pfd.fileDescriptor)
                    for ((k, v) in exifAttributes) {
                        destExif.setAttribute(k, v)
                    }
                    if (!isSaveLocation) {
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
                        for (t in gpsTags) destExif.setAttribute(t, null)
                    }
                    destExif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                    destExif.saveAttributes()
                }
            } catch (_: Throwable) {}

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val clearPending = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                try {
                    resolver.update(uri, clearPending, null, null)
                } catch (_: Throwable) {}
            }

            val savedSize = try {
                resolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L
            } catch (_: Throwable) {
                0L
            }
            if (savedSize <= 0L) {
                try { resolver.delete(uri, null, null) } catch (_: Throwable) {}
                throw IllegalStateException("Saved HDR JPEG is 0 bytes")
            }
            return uri to savedSize
        } catch (t: Throwable) {
            try { resolver.delete(uri, null, null) } catch (_: Throwable) {}
            throw t
        } finally {
            try { tempFile?.delete() } catch (_: Throwable) {}
        }
    }
}
