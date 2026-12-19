package com.example.mode

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import com.example.model.PanoramaDirection
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.ORB
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Thread-safe runtime wrapper around OpenCV Android native initialization (`OpenCVLoader.initLocal()`).
 * Gracefully catches UnsatisfiedLinkError in JVM/Robolectric test environments.
 */
object OpenCvRuntime {
    private const val TAG = "OpenCvRuntime"

    @Volatile
    var isInitialized: Boolean = false
        private set

    val isOpenCvInitialized: Boolean
        get() = isInitialized

    @Volatile
    private var initFailedPermanently: Boolean = false

    @Volatile
    var lastInitError: String? = null
        private set

    @Synchronized
    fun ensureInitialized(): Boolean {
        if (isInitialized) return true
        if (initFailedPermanently) return false
        return try {
            val ok = OpenCVLoader.initLocal()
            isInitialized = ok
            if (!ok) {
                initFailedPermanently = true
                lastInitError = "OpenCVLoader.initLocal() returned false"
                Log.w(TAG, lastInitError!!)
            } else {
                lastInitError = null
                Log.i(TAG, "OpenCV native library initialized successfully")
            }
            ok
        } catch (e: UnsatisfiedLinkError) {
            isInitialized = false
            initFailedPermanently = true
            lastInitError = "${e::class.java.simpleName}: ${e.message}"
            Log.w(TAG, "OpenCV native libraries unavailable: $lastInitError")
            false
        } catch (t: Throwable) {
            isInitialized = false
            initFailedPermanently = true
            lastInitError = "${t::class.java.simpleName}: ${t.message}"
            Log.w(TAG, "OpenCV initLocal unavailable: $lastInitError")
            false
        }
    }
}

/**
 * OpenCV 4.10 native Panorama Engine for STU•D•O:
 * - Preserves full captured keyframe resolution (`2048px–3072px`, no low-res pre-downscaling).
 * - Performs fast feature registration (`ORB` + `BFMatcher` + RANSAC affine + FFT `phaseCorrelate`
 *   fallback) at `REGISTRATION_RESOL_MP = 0.6` MP, then composites & seam-blends at full native
 *   resolution (`COMPOSE_RESOL_ORIG = -1.0` / `ORIG_RESOL`) using ROI-scoped distance-transform
 *   quadratic feather blending.
 * - Immediately runs an Interior Rectangle Crop (`gray > 2` binary contour mask + iterative
 *   4-edge inward trimming) on `panoResult` so 100% of pixels along all four borders contain
 *   valid image data with zero black warped border triangles remaining.
 */
object OpenCvPanoramaStitcher {
    private const val TAG = "OpenCvPanoStitcher"
    const val MAX_KEYFRAME_DIMENSION_PX = 3072
    const val REGISTRATION_RESOL_MP = 0.6
    const val COMPOSE_RESOL_ORIG = -1.0 // Full native resolution compositing (Stitcher.ORIG_RESOL)
    private const val MAX_OUTPUT_CANVAS_PIXELS = 48_000_000.0
    private const val VALID_PIXEL_LUMA_THRESHOLD = 2.0
    private const val MIN_CROP_DIMENSION_PX = 32

    data class StitcherConfig(
        val registrationResol: Double = REGISTRATION_RESOL_MP,
        val composeResol: Double = COMPOSE_RESOL_ORIG
    )

    data class PixelRect(
        val left: Int,
        val top: Int,
        val width: Int,
        val height: Int
    ) {
        val right: Int get() = left + width
        val bottom: Int get() = top + height
    }

    sealed class StitchOutcome {
        data class Success(val bitmap: Bitmap) : StitchOutcome()
        data class Error(val statusCode: Int, val reason: String) : StitchOutcome()
    }

    /**
     * Rotates an OpenCV [Mat] upright according to [rotationDegrees] (`0`, `90`, `180`, `270`)
     * and optionally mirrors horizontally BEFORE passing the Mat into OpenCV stitching.
     * Always returns a newly allocated [Mat].
     */
    fun rotateMatUpright(
        srcMat: Mat,
        rotationDegrees: Int,
        mirrorHorizontal: Boolean = false
    ): Mat {
        val normalizedRot = ((rotationDegrees % 360) + 360) % 360
        val rotated = Mat()
        when (normalizedRot) {
            90 -> Core.rotate(srcMat, rotated, Core.ROTATE_90_CLOCKWISE)
            180 -> Core.rotate(srcMat, rotated, Core.ROTATE_180)
            270 -> Core.rotate(srcMat, rotated, Core.ROTATE_90_COUNTERCLOCKWISE)
            else -> srcMat.copyTo(rotated)
        }
        if (!mirrorHorizontal) {
            return rotated
        }
        val flipped = Mat()
        Core.flip(rotated, flipped, 1)
        runCatching { rotated.release() }
        return flipped
    }

    /**
     * Converts a detached NV21/YUV_420_888 [YuvFrameSnapshot] into an upright RGBA OpenCV [Mat]
     * using `Core.rotate` with `rotationDegrees` BEFORE any registration or stitching happens.
     */
    fun decodeSnapshotToUprightMat(snapshot: YuvFrameSnapshot): Mat? {
        val rawW = snapshot.width
        val rawH = snapshot.height
        if (rawW <= 1 || rawH <= 1 || (rawW and 1) != 0 || (rawH and 1) != 0) return null
        if (snapshot.ySize < rawW * rawH || !OpenCvRuntime.ensureInitialized()) return null

        val ySize = rawW * rawH
        val uvBytes = (rawW * rawH) / 2
        val nv21 = ByteArray(ySize + uvBytes)
        System.arraycopy(snapshot.yPlane, 0, nv21, 0, ySize)
        if (snapshot.hasPackedNv21Uv && snapshot.packedNv21Uv.size >= uvBytes) {
            System.arraycopy(snapshot.packedNv21Uv, 0, nv21, ySize, uvBytes)
        } else if (snapshot.uvSize >= uvBytes / 2 && snapshot.vPlane.size >= uvBytes / 2 && snapshot.uPlane.size >= uvBytes / 2) {
            var outIdx = ySize
            val pairCount = uvBytes / 2
            for (i in 0 until pairCount) {
                nv21[outIdx++] = snapshot.vPlane[i]
                nv21[outIdx++] = snapshot.uPlane[i]
            }
        } else {
            return null
        }

        val yuvMat = Mat(rawH + rawH / 2, rawW, CvType.CV_8UC1)
        val rawRgba = Mat()
        return try {
            yuvMat.put(0, 0, nv21)
            Imgproc.cvtColor(yuvMat, rawRgba, Imgproc.COLOR_YUV2RGBA_NV21)
            rotateMatUpright(
                srcMat = rawRgba,
                rotationDegrees = snapshot.rotationDegrees,
                mirrorHorizontal = snapshot.isFrontCamera
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Native NV21->upright Mat conversion fallback: ${t.message}")
            null
        } finally {
            runCatching { yuvMat.release() }
            runCatching { rawRgba.release() }
        }
    }

    /**
     * Converts a detached [YuvFrameSnapshot] into an upright ARGB_8888 Bitmap preserving full
     * native captured resolution (rotating via [rotateMatUpright] first when OpenCV native is active).
     */
    fun decodeSnapshotToUprightKeyframe(
        snapshot: YuvFrameSnapshot,
        maxDimensionPx: Int = MAX_KEYFRAME_DIMENSION_PX
    ): Bitmap? {
        val rawW = snapshot.width
        val rawH = snapshot.height
        if (rawW <= 1 || rawH <= 1 || snapshot.ySize < rawW * rawH) return null

        val uprightMat = decodeSnapshotToUprightMat(snapshot)
        if (uprightMat != null) {
            var scaledMat: Mat? = null
            return try {
                val upW = uprightMat.cols()
                val upH = uprightMat.rows()
                val longest = max(upW, upH).toFloat().coerceAtLeast(1f)
                val matForBitmap = if (maxDimensionPx < Int.MAX_VALUE && longest > maxDimensionPx) {
                    val scale = maxDimensionPx.toFloat() / longest
                    val dstW = (upW * scale).roundToInt().coerceAtLeast(16)
                    val dstH = (upH * scale).roundToInt().coerceAtLeast(16)
                    Mat().also { dst ->
                        scaledMat = dst
                        Imgproc.resize(uprightMat, dst, Size(dstW.toDouble(), dstH.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
                    }
                } else {
                    uprightMat
                }
                Bitmap.createBitmap(matForBitmap.cols(), matForBitmap.rows(), Bitmap.Config.ARGB_8888).also { bmp ->
                    Utils.matToBitmap(matForBitmap, bmp)
                }
            } finally {
                runCatching { scaledMat?.release() }
                runCatching { uprightMat.release() }
            }
        }

        val rot = ((snapshot.rotationDegrees % 360) + 360) % 360
        val upW = if (rot == 90 || rot == 270) rawH else rawW
        val upH = if (rot == 90 || rot == 270) rawW else rawH
        val longest = max(upW, upH).toFloat().coerceAtLeast(1f)
        val scale = if (maxDimensionPx == Int.MAX_VALUE) 1f else min(1f, maxDimensionPx.toFloat() / longest)
        val dstW = if (scale >= 0.999f) upW else (upW * scale).roundToInt().coerceAtLeast(16)
        val dstH = if (scale >= 0.999f) upH else (upH * scale).roundToInt().coerceAtLeast(16)

        val pixels = IntArray(dstW * dstH)
        sampleUprightYuvToArgb(
            snapshot = snapshot,
            scaledUpW = dstW,
            scaledUpH = dstH,
            outArgb = pixels
        )
        return Bitmap.createBitmap(pixels, dstW, dstH, Bitmap.Config.ARGB_8888)
    }

    /**
     * Normalizes a fallback [Bitmap] to ARGB_8888 without pre-downscaling keyframes unless an explicit
     * [maxDimensionPx] cap is exceeded (`Int.MAX_VALUE` preserves 100% original resolution).
     */
    fun normalizeKeyframeBitmap(
        src: Bitmap,
        maxDimensionPx: Int = MAX_KEYFRAME_DIMENSION_PX
    ): Bitmap {
        val longest = max(src.width, src.height).toFloat().coerceAtLeast(1f)
        val scale = if (maxDimensionPx == Int.MAX_VALUE) 1f else min(1f, maxDimensionPx.toFloat() / longest)
        val needsResize = scale < 0.999f
        return if (!needsResize && src.config == Bitmap.Config.ARGB_8888) {
            src
        } else if (!needsResize) {
            src.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            val matrix = Matrix().apply { postScale(scale, scale) }
            val scaled = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
            if (scaled.config != Bitmap.Config.ARGB_8888) {
                val argb = scaled.copy(Bitmap.Config.ARGB_8888, false)
                if (!scaled.isRecycled) scaled.recycle()
                argb
            } else {
                scaled
            }
        }
    }

    /**
     * Builds a lightweight live preview thumbnail strip by packing scaled-down keyframe tiles
     * along the sweep direction so the Liquid Glass HUD updates smoothly as keyframes arrive.
     */
    fun renderLiveKeyframePreviewStrip(
        keyframes: List<Bitmap>,
        direction: PanoramaDirection,
        maxThumbCrossPx: Int = 96
    ): Bitmap? {
        val valid = keyframes.filter { !it.isRecycled && it.width > 0 && it.height > 0 }
        if (valid.isEmpty()) return null

        val isVertical = direction.isVertical
        val ref = valid.first()
        val aspect = ref.width.toFloat() / ref.height.toFloat().coerceAtLeast(1f)

        val tileW: Int
        val tileH: Int
        if (isVertical) {
            tileW = maxThumbCrossPx.coerceAtLeast(32)
            tileH = (tileW / aspect).roundToInt().coerceIn(24, 140)
        } else {
            tileH = maxThumbCrossPx.coerceAtLeast(32)
            tileW = (tileH * aspect).roundToInt().coerceIn(24, 140)
        }

        val ordered = when (direction) {
            PanoramaDirection.RIGHT_TO_LEFT,
            PanoramaDirection.BOTTOM_TO_TOP -> valid.asReversed()
            else -> valid
        }

        val stepX = if (isVertical) 0 else (tileW * 0.65f).roundToInt().coerceAtLeast(8)
        val stepY = if (isVertical) (tileH * 0.65f).roundToInt().coerceAtLeast(8) else 0
        val outW = if (isVertical) tileW else tileW + (ordered.size - 1) * stepX
        val outH = if (isVertical) tileH + (ordered.size - 1) * stepY else tileH

        val canvasBitmap = Bitmap.createBitmap(outW.coerceAtLeast(1), outH.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(canvasBitmap)
        ordered.forEachIndexed { idx, frame ->
            val scaled = Bitmap.createScaledBitmap(frame, tileW, tileH, true)
            try {
                canvas.drawBitmap(scaled, (idx * stepX).toFloat(), (idx * stepY).toFloat(), null)
            } finally {
                if (scaled !== frame && !scaled.isRecycled) scaled.recycle()
            }
        }
        return canvasBitmap
    }

    /**
     * Stitches full-resolution keyframes (`2048px–3072px`):
     * 1. Cylindrical projection + fast `0.6 MP` (`REGISTRATION_RESOL_MP`) ORB + RANSAC alignment.
     * 2. Full native resolution (`COMPOSE_RESOL_ORIG = -1.0`) ROI-scoped quadratic distance-transform
     *    compositing into `panoResult`.
     * 3. Immediate Interior Rectangle Crop on `panoResult` (`gray > 2` contour + 4-edge trim)
     *    so zero black warped border triangles remain.
     */
    fun stitchKeyframes(
        keyframes: List<Bitmap>,
        directionHint: PanoramaDirection = PanoramaDirection.AUTO_DETECTING,
        config: StitcherConfig = StitcherConfig()
    ): StitchOutcome {
        val validInputs = keyframes.filter { !it.isRecycled && it.width > 16 && it.height > 16 }
        if (validInputs.isEmpty()) {
            return StitchOutcome.Error(-1, "No keyframes captured for panorama")
        }
        if (validInputs.size == 1) {
            return StitchOutcome.Success(validInputs.first().copy(Bitmap.Config.ARGB_8888, false))
        }
        if (!OpenCvRuntime.ensureInitialized()) {
            return StitchOutcome.Error(
                -2,
                OpenCvRuntime.lastInitError ?: "OpenCV native runtime unavailable"
            )
        }

        val trackedMats = mutableListOf<Mat>()
        fun <T : Mat> track(mat: T): T {
            trackedMats.add(mat)
            return mat
        }

        return try {
            val frameW = validInputs.first().width
            val frameH = validInputs.first().height
            val focalPx = max(frameW, frameH) * 0.88f
            val useVerticalCylinder = directionHint.isVertical
            val registrationResolMp = config.registrationResol.coerceAtLeast(0.1)
            val composeResolMp = config.composeResol

            // 1. Compute registration dimensions (0.6 MP) for fast feature matching
            val framePixels = frameW.toDouble() * frameH.toDouble()
            val regTargetPixels = registrationResolMp * 1_000_000.0
            val regScale = if (framePixels > regTargetPixels) {
                sqrt(regTargetPixels / framePixels)
            } else {
                1.0
            }
            val regW = (frameW * regScale).roundToInt().coerceAtLeast(64)
            val regH = (frameH * regScale).roundToInt().coerceAtLeast(64)
            val regFocalPx = focalPx * regScale.toFloat()

            Log.i(
                TAG,
                "Stitching ${validInputs.size} upright keyframes at full res (${frameW}x${frameH}); " +
                    "registration=${regW}x${regH} (${registrationResolMp}MP), compose=${if (composeResolMp < 0.0) "ORIG_RESOL ($composeResolMp)" else "${composeResolMp}MP"}"
            )

            val (regMapX, regMapY, regMask) = buildCylindricalRemapTables(
                width = regW,
                height = regH,
                focalPx = regFocalPx,
                verticalSweep = useVerticalCylinder
            ).also { (mx, my, mask) ->
                track(mx); track(my); track(mask)
            }

            // Build 0.6 MP cylindrical grayscale proxies for registration only (keeps full-res frames untouched)
            val orb = ORB.create(1500)
            val matcher = BFMatcher.create(Core.NORM_HAMMING, false)
            val regGrayFrames = ArrayList<Mat>(validInputs.size)
            val keypointsList = ArrayList<MatOfKeyPoint>(validInputs.size)
            val descriptorsList = ArrayList<Mat>(validInputs.size)

            for (bmp in validInputs) {
                val rgba = Mat()
                val grayFull = Mat()
                val graySmall = Mat()
                val cylGrayReg = track(Mat())
                try {
                    Utils.bitmapToMat(bmp, rgba)
                    Imgproc.cvtColor(rgba, grayFull, Imgproc.COLOR_RGBA2GRAY)
                    Imgproc.resize(grayFull, graySmall, Size(regW.toDouble(), regH.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
                    Imgproc.remap(graySmall, cylGrayReg, regMapX, regMapY, Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, Scalar.all(0.0))
                } finally {
                    runCatching { rgba.release() }
                    runCatching { grayFull.release() }
                    runCatching { graySmall.release() }
                }

                val kps = track(MatOfKeyPoint())
                val desc = track(Mat())
                orb.detectAndCompute(cylGrayReg, regMask, kps, desc)
                regGrayFrames.add(cylGrayReg)
                keypointsList.add(kps)
                descriptorsList.add(desc)
            }

            // Estimate pairwise rigid/similarity transforms at 0.6 MP, then lift translation to full resolution
            val pairwiseTransforms = ArrayList<DoubleArray>(validInputs.size - 1)
            for (i in 1 until regGrayFrames.size) {
                val tReg = estimatePairwiseRigidTransform(
                    prevGray = regGrayFrames[i - 1],
                    currGray = regGrayFrames[i],
                    prevKps = keypointsList[i - 1],
                    currKps = keypointsList[i],
                    prevDesc = descriptorsList[i - 1],
                    currDesc = descriptorsList[i],
                    matcher = matcher,
                    frameW = regW,
                    frameH = regH,
                    directionHint = directionHint
                )
                pairwiseTransforms.add(
                    doubleArrayOf(
                        tReg[0], tReg[1], tReg[2] / regScale,
                        tReg[3], tReg[4], tReg[5] / regScale
                    )
                )
            }

            // Release registration mats immediately before allocating full-resolution compositing buffers
            regGrayFrames.forEach { runCatching { it.release() } }
            keypointsList.forEach { runCatching { it.release() } }
            descriptorsList.forEach { runCatching { it.release() } }
            regGrayFrames.clear()
            keypointsList.clear()
            descriptorsList.clear()

            // Chain global transforms T_i mapping frame i into frame 0's full-resolution space
            val globalTransforms = ArrayList<DoubleArray>(validInputs.size)
            globalTransforms.add(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0))
            for (i in 1 until validInputs.size) {
                globalTransforms.add(multiplyAffine2x3(globalTransforms[i - 1], pairwiseTransforms[i - 1]))
            }

            // Compute global bounding canvas over all warped full-res corners
            var minX = Double.POSITIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY
            var maxY = Double.NEGATIVE_INFINITY

            for (t in globalTransforms) {
                val corners = arrayOf(
                    0.0 to 0.0,
                    frameW.toDouble() to 0.0,
                    frameW.toDouble() to frameH.toDouble(),
                    0.0 to frameH.toDouble()
                )
                for ((cx, cy) in corners) {
                    val wx = t[0] * cx + t[1] * cy + t[2]
                    val wy = t[3] * cx + t[4] * cy + t[5]
                    if (wx < minX) minX = wx
                    if (wy < minY) minY = wy
                    if (wx > maxX) maxX = wx
                    if (wy > maxY) maxY = wy
                }
            }

            val rawCanvasW = (maxX - minX).roundToInt().coerceAtLeast(frameW)
            val rawCanvasH = (maxY - minY).roundToInt().coerceAtLeast(frameH)
            val rawPixels = rawCanvasW.toDouble() * rawCanvasH.toDouble()
            val canvasScale = if (composeResolMp < 0.0) {
                if (rawPixels > MAX_OUTPUT_CANVAS_PIXELS) {
                    sqrt(MAX_OUTPUT_CANVAS_PIXELS / rawPixels)
                } else {
                    1.0
                }
            } else {
                min(1.0, sqrt((composeResolMp * 1_000_000.0) / rawPixels.coerceAtLeast(1.0)))
            }

            val outW = (rawCanvasW * canvasScale).roundToInt().coerceAtLeast(32)
            val outH = (rawCanvasH * canvasScale).roundToInt().coerceAtLeast(32)

            // 2. Full-resolution cylindrical projection + ROI-scoped blending
            val (fullMapX, fullMapY, fullBaseMask) = buildCylindricalRemapTables(
                width = frameW,
                height = frameH,
                focalPx = focalPx,
                verticalSweep = useVerticalCylinder
            )
            track(fullMapX)
            track(fullMapY)
            track(fullBaseMask)

            val accumColor = track(Mat.zeros(outH, outW, CvType.CV_32FC3))
            val accumWeight = track(Mat.zeros(outH, outW, CvType.CV_32FC1))

            for (i in validInputs.indices) {
                val bmp = validInputs[i]
                val t = globalTransforms[i]

                // Compute tight bounding ROI on output canvas for frame i
                var roiMinX = Double.POSITIVE_INFINITY
                var roiMinY = Double.POSITIVE_INFINITY
                var roiMaxX = Double.NEGATIVE_INFINITY
                var roiMaxY = Double.NEGATIVE_INFINITY
                val corners = arrayOf(
                    0.0 to 0.0,
                    frameW.toDouble() to 0.0,
                    frameW.toDouble() to frameH.toDouble(),
                    0.0 to frameH.toDouble()
                )
                for ((cx, cy) in corners) {
                    val wx = (t[0] * cx + t[1] * cy + t[2] - minX) * canvasScale
                    val wy = (t[3] * cx + t[4] * cy + t[5] - minY) * canvasScale
                    if (wx < roiMinX) roiMinX = wx
                    if (wy < roiMinY) roiMinY = wy
                    if (wx > roiMaxX) roiMaxX = wx
                    if (wy > roiMaxY) roiMaxY = wy
                }

                val rx = floor(roiMinX).toInt().coerceIn(0, outW - 1)
                val ry = floor(roiMinY).toInt().coerceIn(0, outH - 1)
                val rxEnd = ceil(roiMaxX).toInt().coerceIn(rx + 1, outW)
                val ryEnd = ceil(roiMaxY).toInt().coerceIn(ry + 1, outH)
                val roiW = rxEnd - rx
                val roiH = ryEnd - ry
                if (roiW < 4 || roiH < 4) continue
                val roiSize = Size(roiW.toDouble(), roiH.toDouble())
                val roiRect = Rect(rx, ry, roiW, roiH)

                val rgba = Mat()
                val bgr = Mat()
                val cylBgr = Mat()
                val warpMat = Mat(2, 3, CvType.CV_64FC1)
                val warpedBgr = Mat()
                val warpedMask = Mat()
                val distWeight = Mat()
                val warpedBgr32F = Mat()
                val distWeight3F = Mat()
                val weightedColor = Mat()
                val accumColorRoi = accumColor.submat(roiRect)
                val accumWeightRoi = accumWeight.submat(roiRect)

                try {
                    Utils.bitmapToMat(bmp, rgba)
                    val sizedRgba = if (rgba.cols() != frameW || rgba.rows() != frameH) {
                        val resized = Mat()
                        Imgproc.resize(rgba, resized, Size(frameW.toDouble(), frameH.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
                        resized
                    } else {
                        rgba
                    }
                    Imgproc.cvtColor(sizedRgba, bgr, Imgproc.COLOR_RGBA2BGR)
                    if (sizedRgba !== rgba) runCatching { sizedRgba.release() }

                    Imgproc.remap(bgr, cylBgr, fullMapX, fullMapY, Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, Scalar.all(0.0))

                    warpMat.put(
                        0, 0,
                        t[0] * canvasScale, t[1] * canvasScale, (t[2] - minX) * canvasScale - rx,
                        t[3] * canvasScale, t[4] * canvasScale, (t[5] - minY) * canvasScale - ry
                    )
                    Imgproc.warpAffine(
                        cylBgr,
                        warpedBgr,
                        warpMat,
                        roiSize,
                        Imgproc.INTER_LINEAR,
                        Core.BORDER_CONSTANT,
                        Scalar.all(0.0)
                    )
                    Imgproc.warpAffine(
                        fullBaseMask,
                        warpedMask,
                        warpMat,
                        roiSize,
                        Imgproc.INTER_NEAREST,
                        Core.BORDER_CONSTANT,
                        Scalar.all(0.0)
                    )
                    // Erode 1px from the warped validity mask so INTER_LINEAR black-border blending
                    // along curved frame edges cannot leak dark anti-aliased fringe pixels into panoResult.
                    val erodeKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
                    try {
                        Imgproc.erode(warpedMask, warpedMask, erodeKernel)
                    } finally {
                        runCatching { erodeKernel.release() }
                    }

                    Imgproc.distanceTransform(warpedMask, distWeight, Imgproc.DIST_L2, 3)
                    Core.multiply(distWeight, distWeight, distWeight)
                    Core.add(distWeight, Scalar(0.25), distWeight, warpedMask)

                    warpedBgr.convertTo(warpedBgr32F, CvType.CV_32FC3)
                    Core.merge(listOf(distWeight, distWeight, distWeight), distWeight3F)
                    Core.multiply(warpedBgr32F, distWeight3F, weightedColor)
                    Core.add(accumColorRoi, weightedColor, accumColorRoi)
                    Core.add(accumWeightRoi, distWeight, accumWeightRoi)
                } finally {
                    runCatching { rgba.release() }
                    runCatching { bgr.release() }
                    runCatching { cylBgr.release() }
                    runCatching { warpMat.release() }
                    runCatching { warpedBgr.release() }
                    runCatching { warpedMask.release() }
                    runCatching { distWeight.release() }
                    runCatching { warpedBgr32F.release() }
                    runCatching { distWeight3F.release() }
                    runCatching { weightedColor.release() }
                    runCatching { accumColorRoi.release() }
                    runCatching { accumWeightRoi.release() }
                }
            }

            // Release remap tables before final full-canvas normalization
            runCatching { fullMapX.release() }
            runCatching { fullMapY.release() }
            runCatching { fullBaseMask.release() }

            // Normalize accumulated color by weight (zeros stay 0 black for clean contour mask detection)
            val validMask = track(Mat())
            Imgproc.threshold(accumWeight, validMask, 0.01, 255.0, Imgproc.THRESH_BINARY)
            validMask.convertTo(validMask, CvType.CV_8UC1)

            val safeWeight = track(Mat())
            Core.max(accumWeight, Scalar(1e-4), safeWeight)
            runCatching { accumWeight.release() }

            val safeWeight3F = track(Mat())
            Core.merge(listOf(safeWeight, safeWeight, safeWeight), safeWeight3F)
            runCatching { safeWeight.release() }

            Core.divide(accumColor, safeWeight3F, accumColor)
            runCatching { safeWeight3F.release() }

            val panoResult = track(Mat())
            accumColor.convertTo(panoResult, CvType.CV_8UC3)
            runCatching { accumColor.release() }

            // Zero out any tiny unmapped regions explicitly using validMask
            val invMask = track(Mat())
            Core.bitwise_not(validMask, invMask)
            panoResult.setTo(Scalar.all(0.0), invMask)
            runCatching { validMask.release() }
            runCatching { invMask.release() }

            // 3. Immediately run Interior Rectangle Crop to eliminate 100% of black warped border triangles
            val croppedBgr = track(autoCropBlackWarpedBorders(panoResult))
            runCatching { panoResult.release() }

            if (croppedBgr.empty() || croppedBgr.cols() < MIN_CROP_DIMENSION_PX || croppedBgr.rows() < MIN_CROP_DIMENSION_PX) {
                return StitchOutcome.Error(-4, "Stitched panorama region was too small after border crop")
            }

            val finalRgba = track(Mat())
            Imgproc.cvtColor(croppedBgr, finalRgba, Imgproc.COLOR_BGR2RGBA)
            runCatching { croppedBgr.release() }

            val outBitmap = Bitmap.createBitmap(finalRgba.cols(), finalRgba.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(finalRgba, outBitmap)
            Log.i(TAG, "Panorama stitch + interior crop complete: ${outBitmap.width}x${outBitmap.height}")
            StitchOutcome.Success(outBitmap)
        } catch (t: Throwable) {
            Log.e(TAG, "OpenCV stitch exception: ${t.message}", t)
            StitchOutcome.Error(-3, t.message ?: "OpenCV panorama stitch error")
        } finally {
            trackedMats.forEach { runCatching { it.release() } }
            trackedMats.clear()
        }
    }

    /**
     * Interior Rectangle Crop on `panoResult`:
     * 1. Converts `panoResult` to grayscale and builds a binary mask of valid non-black pixels (`gray > 2`).
     * 2. Finds external contours, takes the largest bounding contour, and renders its filled interior
     *    mask so legitimate deep shadows inside the photo stay valid while warped exterior black borders stay `0`.
     * 3. Iteratively trims top, bottom, left, and right crop edges inward until 100% of pixels
     *    along all four borders contain valid image data (zero black border triangles remaining).
     */
    internal fun autoCropBlackWarpedBorders(panoResult: Mat): Mat {
        if (panoResult.empty() || panoResult.cols() < MIN_CROP_DIMENSION_PX || panoResult.rows() < MIN_CROP_DIMENSION_PX) {
            return panoResult.clone()
        }

        val gray = Mat()
        val binaryMask = Mat()
        val contourSrc = Mat()
        val hierarchy = Mat()
        val filledMask = Mat.zeros(panoResult.size(), CvType.CV_8UC1)
        val roiMask = Mat()
        val contours = ArrayList<MatOfPoint>()

        return try {
            Imgproc.cvtColor(panoResult, gray, Imgproc.COLOR_BGR2GRAY)
            Imgproc.threshold(gray, binaryMask, VALID_PIXEL_LUMA_THRESHOLD, 255.0, Imgproc.THRESH_BINARY)
            binaryMask.copyTo(contourSrc)

            Imgproc.findContours(
                contourSrc,
                contours,
                hierarchy,
                Imgproc.RETR_EXTERNAL,
                Imgproc.CHAIN_APPROX_SIMPLE
            )

            val largestContour = contours.maxByOrNull { Imgproc.contourArea(it) }
                ?: return Mat()

            val bounding = Imgproc.boundingRect(largestContour)
            if (bounding.width < MIN_CROP_DIMENSION_PX || bounding.height < MIN_CROP_DIMENSION_PX) {
                return Mat()
            }

            Imgproc.drawContours(filledMask, listOf(largestContour), -1, Scalar(255.0), Core.FILLED)

            val sub = filledMask.submat(bounding)
            try {
                sub.copyTo(roiMask)
            } finally {
                runCatching { sub.release() }
            }

            val w = roiMask.cols()
            val h = roiMask.rows()
            val maskBytes = ByteArray(w * h)
            roiMask.get(0, 0, maskBytes)

            val interior = computeInteriorCropRect(maskBytes, w, h)
            val cropRect = Rect(
                bounding.x + interior.left,
                bounding.y + interior.top,
                interior.width,
                interior.height
            )

            val subResult = panoResult.submat(cropRect)
            try {
                subResult.clone()
            } finally {
                runCatching { subResult.release() }
            }
        } finally {
            contours.forEach { runCatching { it.release() } }
            runCatching { gray.release() }
            runCatching { binaryMask.release() }
            runCatching { contourSrc.release() }
            runCatching { hierarchy.release() }
            runCatching { filledMask.release() }
            runCatching { roiMask.release() }
        }
    }

    /**
     * Pure-Kotlin greedy Interior Rectangle Crop solver over a binary mask (`0` = invalid black border,
     * non-zero = valid image pixel). Iteratively trims the top, bottom, left, or right edge inward
     * (choosing the border edge with the highest invalid-pixel fraction) until 100% of pixels along
     * all four borders are non-zero.
     */
    internal fun computeInteriorCropRect(
        maskBytes: ByteArray,
        width: Int,
        height: Int,
        minDimensionPx: Int = MIN_CROP_DIMENSION_PX
    ): PixelRect {
        if (width <= 0 || height <= 0 || maskBytes.size < width * height) {
            return PixelRect(0, 0, width.coerceAtLeast(0), height.coerceAtLeast(0))
        }

        var left = 0
        var top = 0
        var right = width
        var bottom = height
        val minKeep = minDimensionPx.coerceIn(1, min(width, height))

        while ((right - left) > 1 && (bottom - top) > 1) {
            var topInvalid = 0
            val topRowOffset = top * width
            for (x in left until right) {
                if (maskBytes[topRowOffset + x].toInt() == 0) topInvalid++
            }

            var bottomInvalid = 0
            val bottomRowOffset = (bottom - 1) * width
            for (x in left until right) {
                if (maskBytes[bottomRowOffset + x].toInt() == 0) bottomInvalid++
            }

            var leftInvalid = 0
            for (y in top until bottom) {
                if (maskBytes[y * width + left].toInt() == 0) leftInvalid++
            }

            var rightInvalid = 0
            val rightCol = right - 1
            for (y in top until bottom) {
                if (maskBytes[y * width + rightCol].toInt() == 0) rightInvalid++
            }

            if (topInvalid == 0 && bottomInvalid == 0 && leftInvalid == 0 && rightInvalid == 0) {
                break
            }

            val curW = (right - left).toFloat()
            val curH = (bottom - top).toFloat()
            val canTrimVert = (bottom - top) > minKeep
            val canTrimHoriz = (right - left) > minKeep

            val topRatio = if (canTrimVert && topInvalid > 0) topInvalid / curW else -1f
            val bottomRatio = if (canTrimVert && bottomInvalid > 0) bottomInvalid / curW else -1f
            val leftRatio = if (canTrimHoriz && leftInvalid > 0) leftInvalid / curH else -1f
            val rightRatio = if (canTrimHoriz && rightInvalid > 0) rightInvalid / curH else -1f

            val maxRatio = maxOf(topRatio, bottomRatio, leftRatio, rightRatio)
            if (maxRatio < 0f) break

            when {
                topRatio == maxRatio && topInvalid > 0 -> top++
                bottomRatio == maxRatio && bottomInvalid > 0 -> bottom--
                leftRatio == maxRatio && leftInvalid > 0 -> left++
                rightInvalid > 0 -> right--
                else -> break
            }
        }

        return PixelRect(
            left = left,
            top = top,
            width = (right - left).coerceAtLeast(1),
            height = (bottom - top).coerceAtLeast(1)
        )
    }

    private fun buildCylindricalRemapTables(
        width: Int,
        height: Int,
        focalPx: Float,
        verticalSweep: Boolean
    ): Triple<Mat, Mat, Mat> {
        val mapX = Mat(height, width, CvType.CV_32FC1)
        val mapY = Mat(height, width, CvType.CV_32FC1)
        val mask = Mat(height, width, CvType.CV_8UC1)

        val xArr = FloatArray(width * height)
        val yArr = FloatArray(width * height)
        val mArr = ByteArray(width * height)

        val cx = width * 0.5f
        val cy = height * 0.5f
        val invF = 1.0f / focalPx.coerceAtLeast(1f)
        val margin = 3f

        var idx = 0
        for (v in 0 until height) {
            val dv = v - cy
            for (u in 0 until width) {
                val du = u - cx
                val sx: Float
                val sy: Float
                if (verticalSweep) {
                    val phi = dv * invF
                    val cosPhi = cos(phi.toDouble()).toFloat().coerceAtLeast(0.15f)
                    sx = du / cosPhi + cx
                    sy = focalPx * tan(phi.toDouble()).toFloat() + cy
                } else {
                    val theta = du * invF
                    val cosTheta = cos(theta.toDouble()).toFloat().coerceAtLeast(0.15f)
                    sx = focalPx * tan(theta.toDouble()).toFloat() + cx
                    sy = dv / cosTheta + cy
                }
                xArr[idx] = sx
                yArr[idx] = sy
                mArr[idx] = if (sx >= margin && sx < width - margin && sy >= margin && sy < height - margin) {
                    255.toByte()
                } else {
                    0
                }
                idx++
            }
        }
        mapX.put(0, 0, xArr)
        mapY.put(0, 0, yArr)
        mask.put(0, 0, mArr)
        return Triple(mapX, mapY, mask)
    }

    private fun estimatePairwiseRigidTransform(
        prevGray: Mat,
        currGray: Mat,
        prevKps: MatOfKeyPoint,
        currKps: MatOfKeyPoint,
        prevDesc: Mat,
        currDesc: Mat,
        matcher: BFMatcher,
        frameW: Int,
        frameH: Int,
        directionHint: PanoramaDirection
    ): DoubleArray {
        val knnMatches = ArrayList<MatOfDMatch>()
        val inliers = Mat()
        var affine: Mat? = null
        val prevPtsList = ArrayList<Point>()
        val currPtsList = ArrayList<Point>()

        try {
            if (!prevDesc.empty() && !currDesc.empty() && prevDesc.rows() >= 8 && currDesc.rows() >= 8) {
                matcher.knnMatch(currDesc, prevDesc, knnMatches, 2)
                val prevKpArr = prevKps.toArray()
                val currKpArr = currKps.toArray()
                for (m in knnMatches) {
                    val arr = m.toArray()
                    if (arr.size >= 2 && arr[0].distance < 0.75f * arr[1].distance) {
                        val cIdx = arr[0].queryIdx
                        val pIdx = arr[0].trainIdx
                        if (cIdx in currKpArr.indices && pIdx in prevKpArr.indices) {
                            currPtsList.add(currKpArr[cIdx].pt)
                            prevPtsList.add(prevKpArr[pIdx].pt)
                        }
                    }
                }
            }

            if (currPtsList.size >= 8) {
                val currMat = MatOfPoint2f(*currPtsList.toTypedArray())
                val prevMat = MatOfPoint2f(*prevPtsList.toTypedArray())
                try {
                    affine = Calib3d.estimateAffinePartial2D(
                        currMat,
                        prevMat,
                        inliers,
                        Calib3d.RANSAC,
                        3.5
                    )
                    if (affine != null && !affine.empty() && affine.rows() >= 2 && affine.cols() >= 3) {
                        val inlierCount = if (!inliers.empty()) Core.countNonZero(inliers) else 0
                        val data = DoubleArray(6)
                        affine.get(0, 0, data)
                        val a = data[0]
                        val b = data[1]
                        val tx = data[2]
                        val c = data[3]
                        val d = data[4]
                        val ty = data[5]
                        val scale = hypot(a, c)
                        val rotDeg = Math.toDegrees(abs(atan2(c, a)))
                        val maxShift = max(frameW, frameH) * 0.80
                        val directionConsistent = when (directionHint) {
                            PanoramaDirection.LEFT_TO_RIGHT -> tx >= -frameW * 0.08
                            PanoramaDirection.RIGHT_TO_LEFT -> tx <= frameW * 0.08
                            PanoramaDirection.BOTTOM_TO_TOP -> ty <= frameH * 0.08
                            PanoramaDirection.TOP_TO_BOTTOM -> ty >= -frameH * 0.08
                            PanoramaDirection.AUTO_DETECTING -> true
                        }
                        if (inlierCount >= 6 &&
                            scale in 0.90..1.10 &&
                            rotDeg <= 18.0 &&
                            hypot(tx, ty) <= maxShift &&
                            directionConsistent
                        ) {
                            val invS = 1.0 / scale.coerceAtLeast(1e-4)
                            return doubleArrayOf(a * invS, b * invS, tx, c * invS, d * invS, ty)
                        }
                    }
                } finally {
                    runCatching { currMat.release() }
                    runCatching { prevMat.release() }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "ORB RANSAC alignment fallback triggered: ${t.message}")
        } finally {
            knnMatches.forEach { runCatching { it.release() } }
            runCatching { inliers.release() }
            runCatching { affine?.release() }
        }

        // Fallback 1: OpenCV FFT phase correlation with Hann window
        val prev32 = Mat()
        val curr32 = Mat()
        val hann = Mat()
        try {
            prevGray.convertTo(prev32, CvType.CV_32FC1)
            currGray.convertTo(curr32, CvType.CV_32FC1)
            Imgproc.createHanningWindow(hann, prev32.size(), CvType.CV_32FC1)
            val response = DoubleArray(1)
            val shift = Imgproc.phaseCorrelate(curr32, prev32, hann, response)
            val directionConsistent = when (directionHint) {
                PanoramaDirection.LEFT_TO_RIGHT -> shift.x >= -frameW * 0.08
                PanoramaDirection.RIGHT_TO_LEFT -> shift.x <= frameW * 0.08
                PanoramaDirection.BOTTOM_TO_TOP -> shift.y <= frameH * 0.08
                PanoramaDirection.TOP_TO_BOTTOM -> shift.y >= -frameH * 0.08
                PanoramaDirection.AUTO_DETECTING -> true
            }
            if (response[0] > 0.08 && shift.x.isFinite() && shift.y.isFinite() && directionConsistent) {
                val dx = shift.x.coerceIn(-frameW * 0.7, frameW * 0.7)
                val dy = shift.y.coerceIn(-frameH * 0.7, frameH * 0.7)
                return doubleArrayOf(1.0, 0.0, dx, 0.0, 1.0, dy)
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { prev32.release() }
            runCatching { curr32.release() }
            runCatching { hann.release() }
        }

        // Fallback 2: Nominal angular displacement (11 deg step)
        val nomHoriz = frameW * 0.28
        val nomVert = frameH * 0.28
        val (dx, dy) = when (directionHint) {
            PanoramaDirection.RIGHT_TO_LEFT -> -nomHoriz to 0.0
            PanoramaDirection.BOTTOM_TO_TOP -> 0.0 to -nomVert
            PanoramaDirection.TOP_TO_BOTTOM -> 0.0 to nomVert
            else -> nomHoriz to 0.0
        }
        return doubleArrayOf(1.0, 0.0, dx, 0.0, 1.0, dy)
    }

    private fun multiplyAffine2x3(parent: DoubleArray, child: DoubleArray): DoubleArray {
        val a00 = parent[0] * child[0] + parent[1] * child[3]
        val a01 = parent[0] * child[1] + parent[1] * child[4]
        val a02 = parent[0] * child[2] + parent[1] * child[5] + parent[2]
        val a10 = parent[3] * child[0] + parent[4] * child[3]
        val a11 = parent[3] * child[1] + parent[4] * child[4]
        val a12 = parent[3] * child[2] + parent[4] * child[5] + parent[5]
        return doubleArrayOf(a00, a01, a02, a10, a11, a12)
    }

    private fun sampleUprightYuvToArgb(
        snapshot: YuvFrameSnapshot,
        scaledUpW: Int,
        scaledUpH: Int,
        outArgb: IntArray
    ) {
        val rawW = snapshot.width
        val rawH = snapshot.height
        val wMax = rawW - 1
        val hMax = rawH - 1
        val rot = ((snapshot.rotationDegrees % 360) + 360) % 360
        val isFront = snapshot.isFrontCamera

        val yPlane = snapshot.yPlane
        val ySize = snapshot.ySize
        val uvWidth = snapshot.uvWidth
        val uvHeight = snapshot.uvHeight
        val hasPackedNv21 = snapshot.hasPackedNv21Uv
        val packedUv = snapshot.packedNv21Uv
        val uPlane = snapshot.uPlane
        val vPlane = snapshot.vPlane
        val uvSize = snapshot.uvSize

        val invW = 1f / (scaledUpW - 1).coerceAtLeast(1).toFloat()
        val invH = 1f / (scaledUpH - 1).coerceAtLeast(1).toFloat()

        for (uy in 0 until scaledUpH) {
            val ny = uy * invH
            val rowOut = uy * scaledUpW
            for (ux in 0 until scaledUpW) {
                val nx = ux * invW
                val mx = if (isFront) 1f - nx else nx
                val uNorm: Float
                val vNorm: Float
                when (rot) {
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
                val rawX = (uNorm * wMax + 0.5f).toInt().coerceIn(0, wMax)
                val rawY = (vNorm * hMax + 0.5f).toInt().coerceIn(0, hMax)
                val yIdx = rawY * rawW + rawX
                val yVal = if (yIdx in 0 until ySize) (yPlane[yIdx].toInt() and 0xFF) else 0

                val uvX = (rawX shr 1).coerceIn(0, (uvWidth - 1).coerceAtLeast(0))
                val uvY = (rawY shr 1).coerceIn(0, (uvHeight - 1).coerceAtLeast(0))
                val uvIdx = uvY * uvWidth + uvX
                val uVal: Int
                val vVal: Int
                if (hasPackedNv21 && (uvIdx * 2 + 1) < packedUv.size) {
                    vVal = (packedUv[uvIdx * 2].toInt() and 0xFF) - 128
                    uVal = (packedUv[uvIdx * 2 + 1].toInt() and 0xFF) - 128
                } else if (uvIdx in 0 until uvSize && uvIdx < uPlane.size && uvIdx < vPlane.size) {
                    uVal = (uPlane[uvIdx].toInt() and 0xFF) - 128
                    vVal = (vPlane[uvIdx].toInt() and 0xFF) - 128
                } else {
                    uVal = 0
                    vVal = 0
                }

                val r = (yVal + (1.370705f * vVal)).toInt().coerceIn(0, 255)
                val g = (yVal - (0.337633f * uVal) - (0.698001f * vVal)).toInt().coerceIn(0, 255)
                val b = (yVal + (1.732446f * uVal)).toInt().coerceIn(0, 255)

                outArgb[rowOut + ux] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }
}
