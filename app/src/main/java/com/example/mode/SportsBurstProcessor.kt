package com.example.mode

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.location.Location
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.example.model.CameraFilter
import com.example.model.CaptureAspectRatio
import com.example.model.WatermarkConfig
import com.example.util.AspectRatioCropUtil
import com.example.util.CameraLiveFilterEngine
import com.example.util.CameraMetadataUtil
import com.example.util.WatermarkPainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin Laplacian variance sharpness scorer on the grayscale Y luma plane.
 * Used during Sports burst encoding to identify the crispest action frame (★ BEST).
 */
object SportsSharpnessScorer {

    fun computeLaplacianSharpness(
        yPlane: ByteArray,
        width: Int,
        height: Int
    ): Double {
        if (width < 6 || height < 6 || yPlane.size < width * height) return 0.0

        val startX = (width * 15 / 100).coerceAtLeast(1)
        val endX = (width * 85 / 100).coerceAtMost(width - 2)
        val startY = (height * 15 / 100).coerceAtLeast(1)
        val endY = (height * 85 / 100).coerceAtMost(height - 2)
        if (endX <= startX || endY <= startY) return 0.0

        val step = max(1, min(width, height) / 240)
        var sum = 0.0
        var sumSq = 0.0
        var count = 0

        var y = startY
        while (y <= endY) {
            val rowAbove = (y - 1) * width
            val rowCurr = y * width
            val rowBelow = (y + 1) * width

            var x = startX
            while (x <= endX) {
                val c = yPlane[rowCurr + x].toInt() and 0xFF
                val top = yPlane[rowAbove + x].toInt() and 0xFF
                val bottom = yPlane[rowBelow + x].toInt() and 0xFF
                val left = yPlane[rowCurr + x - 1].toInt() and 0xFF
                val right = yPlane[rowCurr + x + 1].toInt() and 0xFF

                val lap = (c shl 2) - top - bottom - left - right
                val lapD = lap.toDouble()
                sum += lapD
                sumSq += lapD * lapD
                count++

                x += step
            }
            y += step
        }

        if (count <= 1) return 0.0
        val mean = sum / count
        return (sumSq / count) - (mean * mean)
    }
}

data class BurstFrameMeta(
    val burstGroupId: String,
    val frameIndex: Int,
    val sharpnessScore: Double,
    val isBestShot: Boolean
)

/**
 * Lightweight SharedPreferences-backed metadata store linking MediaStore URIs to Sports burst
 * groups, sharpness scores, and the winning ★ BEST frame (supports pure in-memory JVM tests).
 */
class BurstMetadataStore(context: Context? = null) {
    companion object {
        private const val PREFS_NAME = "studo_burst_metadata_v1"
        private const val KEY_MAP_JSON = "burst_frames_json"
        private const val MAX_STORED_ENTRIES = 600
    }

    private val prefs = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val cache = LinkedHashMap<String, BurstFrameMeta>()

    init {
        loadFromPrefs()
    }

    private fun loadFromPrefs() {
        val raw = prefs?.getString(KEY_MAP_JSON, null) ?: return
        try {
            val root = JSONObject(raw)
            synchronized(lock) {
                val keys = root.keys()
                while (keys.hasNext()) {
                    val uri = keys.next()
                    val obj = root.optJSONObject(uri) ?: continue
                    val groupId = obj.optString("g", "")
                    if (groupId.isBlank()) continue
                    cache[uri] = BurstFrameMeta(
                        burstGroupId = groupId,
                        frameIndex = obj.optInt("i", 0),
                        sharpnessScore = obj.optDouble("s", 0.0),
                        isBestShot = obj.optBoolean("b", false)
                    )
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun persistLocked() {
        val sp = prefs ?: return
        while (cache.size > MAX_STORED_ENTRIES) {
            val firstKey = cache.keys.firstOrNull() ?: break
            cache.remove(firstKey)
        }
        val root = JSONObject()
        for ((uri, meta) in cache) {
            val obj = JSONObject().apply {
                put("g", meta.burstGroupId)
                put("i", meta.frameIndex)
                put("s", meta.sharpnessScore)
                put("b", meta.isBestShot)
            }
            root.put(uri, obj)
        }
        sp.edit().putString(KEY_MAP_JSON, root.toString()).apply()
    }

    fun putBurstBatch(entries: Map<String, BurstFrameMeta>) {
        if (entries.isEmpty()) return
        synchronized(lock) {
            cache.putAll(entries)
            persistLocked()
        }
    }

    fun markBestShotForGroup(burstGroupId: String, bestUriString: String) {
        synchronized(lock) {
            val updated = mutableMapOf<String, BurstFrameMeta>()
            for ((uri, meta) in cache) {
                if (meta.burstGroupId == burstGroupId) {
                    val shouldBeBest = (uri == bestUriString)
                    if (meta.isBestShot != shouldBeBest) {
                        updated[uri] = meta.copy(isBestShot = shouldBeBest)
                    }
                }
            }
            if (updated.isNotEmpty()) {
                cache.putAll(updated)
                persistLocked()
            }
        }
    }

    fun getFrameMeta(uriString: String): BurstFrameMeta? {
        synchronized(lock) {
            return cache[uriString]
        }
    }

    fun getAllSnapshot(): Map<String, BurstFrameMeta> {
        synchronized(lock) {
            return cache.toMap()
        }
    }

    fun removeEntries(uriStrings: Collection<String>) {
        if (uriStrings.isEmpty()) return
        synchronized(lock) {
            var changed = false
            for (u in uriStrings) {
                if (cache.remove(u) != null) changed = true
            }
            if (changed) {
                persistLocked()
            }
        }
    }
}

data class SavedSportsFrame(
    val uri: Uri,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val sharpnessScore: Double,
    val previewBitmap: Bitmap?
)

object SportsBurstProcessor {

    suspend fun saveYuvSnapshotToMediaStore(
        context: Context,
        snapshot: YuvFrameSnapshot,
        aspectRatio: CaptureAspectRatio,
        fullScreenAspectRatio: Float,
        filter: CameraFilter,
        mirrorSelfie: Boolean,
        watermarkConfig: WatermarkConfig?,
        isSaveLocation: Boolean,
        captureLocation: Location?,
        activeFocalLengthMm: Float?,
        filenamePrefix: String = "StuDO_SPORT_"
    ): SavedSportsFrame? = withContext(Dispatchers.IO) {
        val rawW = snapshot.width
        val rawH = snapshot.height
        if (rawW <= 1 || rawH <= 1) return@withContext null

        val evenW = rawW and 1.inv()
        val evenH = rawH and 1.inv()
        if (evenW <= 1 || evenH <= 1) return@withContext null

        val sharpness = SportsSharpnessScorer.computeLaplacianSharpness(
            yPlane = snapshot.yPlane,
            width = rawW,
            height = rawH
        )

        val nv21 = packYuvToNv21(snapshot, evenW, evenH)
        val rawJpegOut = ByteArrayOutputStream(evenW * evenH / 2)
        val yuvImage = YuvImage(nv21, ImageFormat.NV21, evenW, evenH, null)
        if (!yuvImage.compressToJpeg(Rect(0, 0, evenW, evenH), 95, rawJpegOut)) {
            return@withContext null
        }
        val baseJpegBytes = rawJpegOut.toByteArray()

        val rotDeg = ((snapshot.rotationDegrees % 360) + 360) % 360
        val (orientedW, orientedH) = if (rotDeg == 90 || rotDeg == 270) {
            evenH to evenW
        } else {
            evenW to evenH
        }
        val shouldMirror = snapshot.isFrontCamera && mirrorSelfie
        val hasFilter = filter != CameraFilter.NATURAL
        val hasWatermark = watermarkConfig?.isEnabled == true
        val needsCrop = AspectRatioCropUtil.needsCrop(
            width = orientedW,
            height = orientedH,
            aspectRatio = aspectRatio,
            fullScreenAspectRatio = fullScreenAspectRatio
        )

        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val fileName = "${filenamePrefix}$timeStamp.jpg"

        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/StuDO")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val targetUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
            ?: return@withContext null

        try {
            val exifOrientation = when (rotDeg) {
                90 -> ExifInterface.ORIENTATION_ROTATE_90
                180 -> ExifInterface.ORIENTATION_ROTATE_180
                270 -> ExifInterface.ORIENTATION_ROTATE_270
                else -> ExifInterface.ORIENTATION_NORMAL
            }

            var previewBmp = decodeSmallPreview(baseJpegBytes, max(evenW, evenH), rotDeg, shouldMirror)
            val finalW: Int
            val finalH: Int
            val finalBytes: Long

            val needsBitmapProcessing = hasFilter || shouldMirror || needsCrop || hasWatermark
            if (!needsBitmapProcessing) {
                resolver.openOutputStream(targetUri)?.use { out ->
                    out.write(baseJpegBytes)
                    out.flush()
                } ?: throw IllegalStateException("Cannot open MediaStore stream")

                try {
                    resolver.openFileDescriptor(targetUri, "rw")?.use { pfd ->
                        val destExif = ExifInterface(pfd.fileDescriptor)
                        writeStandardExif(
                            exif = destExif,
                            orientation = exifOrientation,
                            activeFocalLengthMm = activeFocalLengthMm,
                            isSaveLocation = isSaveLocation,
                            captureLocation = captureLocation
                        )
                        destExif.saveAttributes()
                    }
                } catch (_: Throwable) {
                }

                finalW = orientedW
                finalH = orientedH
                finalBytes = baseJpegBytes.size.toLong()
            } else {
                val decoded = BitmapFactory.decodeByteArray(baseJpegBytes, 0, baseJpegBytes.size)
                    ?: throw IllegalStateException("Failed decoding Sports JPEG")
                var current = rotateAndMirrorBitmap(decoded, rotDeg, shouldMirror)
                if (current !== decoded && !decoded.isRecycled) {
                    decoded.recycle()
                }
                if (needsCrop) {
                    val cropped = AspectRatioCropUtil.cropBitmapIfNeeded(
                        bitmap = current,
                        aspectRatio = aspectRatio,
                        fullScreenAspectRatio = fullScreenAspectRatio
                    )
                    if (cropped !== current && !current.isRecycled) {
                        current.recycle()
                    }
                    current = cropped
                }
                if (hasFilter) {
                    val filtered = CameraLiveFilterEngine.applyFilterToBitmap(
                        source = current,
                        filter = filter,
                        recycleSource = true
                    )
                    current = filtered
                }
                if (hasWatermark && watermarkConfig != null) {
                    val meta = CameraMetadataUtil.withActiveFocalLengthIfMissing(
                        CameraMetadataUtil.fallbackMetadata(current.width, current.height),
                        activeFocalLengthMm
                    )
                    val stamped = WatermarkPainter.applyWatermark(
                        source = current,
                        config = watermarkConfig,
                        metadata = meta,
                        context = context,
                        recycleSource = true
                    )
                    current = stamped
                }

                finalW = current.width
                finalH = current.height

                val encodedOut = ByteArrayOutputStream(finalW * finalH / 2)
                current.compress(Bitmap.CompressFormat.JPEG, 95, encodedOut)
                val outBytes = encodedOut.toByteArray()
                finalBytes = outBytes.size.toLong()

                // Refresh preview thumb from final processed bitmap if cropped/filtered/watermarked
                previewBmp?.let { if (!it.isRecycled) it.recycle() }
                previewBmp = scalePreviewBitmap(current, 320)
                if (!current.isRecycled) {
                    current.recycle()
                }

                resolver.openOutputStream(targetUri)?.use { out ->
                    out.write(outBytes)
                    out.flush()
                } ?: throw IllegalStateException("Cannot open MediaStore stream")

                try {
                    resolver.openFileDescriptor(targetUri, "rw")?.use { pfd ->
                        val destExif = ExifInterface(pfd.fileDescriptor)
                        writeStandardExif(
                            exif = destExif,
                            orientation = ExifInterface.ORIENTATION_NORMAL,
                            activeFocalLengthMm = activeFocalLengthMm,
                            isSaveLocation = isSaveLocation,
                            captureLocation = captureLocation
                        )
                        destExif.saveAttributes()
                    }
                } catch (_: Throwable) {
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                    put(MediaStore.Images.Media.WIDTH, finalW)
                    put(MediaStore.Images.Media.HEIGHT, finalH)
                }
                try {
                    resolver.update(targetUri, doneValues, null, null)
                } catch (_: Throwable) {
                }
            }

            SavedSportsFrame(
                uri = targetUri,
                width = finalW,
                height = finalH,
                sizeBytes = finalBytes,
                sharpnessScore = sharpness,
                previewBitmap = previewBmp
            )
        } catch (_: Throwable) {
            try {
                resolver.delete(targetUri, null, null)
            } catch (_: Throwable) {
            }
            null
        }
    }

    internal fun packYuvToNv21(snapshot: YuvFrameSnapshot, evenW: Int, evenH: Int): ByteArray {
        val ySize = evenW * evenH
        val uvH = evenH / 2
        val uvW = evenW / 2
        val nv21 = ByteArray(ySize + uvW * uvH * 2)

        val srcW = snapshot.width
        val ySrc = snapshot.yPlane
        if (evenW == srcW) {
            System.arraycopy(ySrc, 0, nv21, 0, ySize)
        } else {
            for (r in 0 until evenH) {
                System.arraycopy(ySrc, r * srcW, nv21, r * evenW, evenW)
            }
        }

        val srcUvW = snapshot.uvWidth
        if (snapshot.hasPackedNv21Uv) {
            val packedUv = snapshot.packedNv21Uv
            val rowBytes = uvW * 2
            if (uvW == srcUvW && packedUv.size >= uvH * rowBytes) {
                System.arraycopy(packedUv, 0, nv21, ySize, uvH * rowBytes)
            } else {
                val srcStrideBytes = srcUvW * 2
                var outIdx = ySize
                for (r in 0 until uvH) {
                    val srcStart = r * srcStrideBytes
                    val avail = (packedUv.size - srcStart).coerceIn(0, rowBytes)
                    if (avail > 0) {
                        System.arraycopy(packedUv, srcStart, nv21, outIdx, avail)
                    }
                    outIdx += rowBytes
                }
            }
            return nv21
        }

        val uSrc = snapshot.uPlane
        val vSrc = snapshot.vPlane
        var outIdx = ySize
        for (r in 0 until uvH) {
            val srcRow = r * srcUvW
            for (c in 0 until uvW) {
                val idx = srcRow + c
                // NV21 order is V then U
                nv21[outIdx++] = if (idx < vSrc.size) vSrc[idx] else 0
                nv21[outIdx++] = if (idx < uSrc.size) uSrc[idx] else 0
            }
        }
        return nv21
    }

    private fun decodeSmallPreview(
        jpegBytes: ByteArray,
        maxDim: Int,
        rotDeg: Int,
        mirror: Boolean
    ): Bitmap? {
        return try {
            var sample = 1
            while (maxDim / sample > 360) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample.coerceAtLeast(1)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, opts) ?: return null
            val rotated = rotateAndMirrorBitmap(raw, rotDeg, mirror)
            if (rotated !== raw && !raw.isRecycled) raw.recycle()
            rotated
        } catch (_: Throwable) {
            null
        }
    }

    private fun rotateAndMirrorBitmap(source: Bitmap, rotDeg: Int, mirror: Boolean): Bitmap {
        if (rotDeg == 0 && !mirror) return source
        val m = Matrix()
        if (rotDeg != 0) m.postRotate(rotDeg.toFloat())
        if (mirror) m.postScale(-1f, 1f)
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
    }

    private fun scalePreviewBitmap(source: Bitmap, maxEdge: Int): Bitmap? {
        return try {
            val w = source.width
            val h = source.height
            if (w <= maxEdge && h <= maxEdge) {
                source.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                val scale = maxEdge.toFloat() / max(w, h).toFloat()
                Bitmap.createScaledBitmap(
                    source,
                    (w * scale).toInt().coerceAtLeast(1),
                    (h * scale).toInt().coerceAtLeast(1),
                    true
                )
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeStandardExif(
        exif: ExifInterface,
        orientation: Int,
        activeFocalLengthMm: Float?,
        isSaveLocation: Boolean,
        captureLocation: Location?
    ) {
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
        val nowStr = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date())
        exif.setAttribute(ExifInterface.TAG_DATETIME, nowStr)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, nowStr)
        exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
        exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
        if (activeFocalLengthMm != null && activeFocalLengthMm.isFinite() && activeFocalLengthMm > 0f) {
            val num = (activeFocalLengthMm * 100f).toInt().coerceAtLeast(1)
            exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "$num/100")
        }
        if (isSaveLocation && captureLocation != null) {
            exif.setGpsInfo(captureLocation)
        }
    }
}
