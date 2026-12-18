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
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.ORB
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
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

    @Volatile
    var lastInitError: String? = null
        private set

    @Synchronized
    fun ensureInitialized(): Boolean {
        if (isInitialized) return true
        return try {
            val ok = OpenCVLoader.initLocal()
            isInitialized = ok
            if (!ok) {
                lastInitError = "OpenCVLoader.initLocal() returned false"
                Log.w(TAG, lastInitError!!)
            } else {
                lastInitError = null
                Log.i(TAG, "OpenCV native library initialized successfully")
            }
            ok
        } catch (t: Throwable) {
            isInitialized = false
            lastInitError = "${t::class.java.simpleName}: ${t.message}"
            Log.w(TAG, "OpenCV initLocal unavailable: $lastInitError")
            false
        }
    }
}

/**
 * OpenCV 4.10 native Panorama Engine for STU•D•O:
 * - Decodes detached YUV snapshots or fallback Bitmaps to upright ARGB_8888 keyframes (max 1600px).
 * - Projects keyframes onto a cylindrical surface along the locked sweep axis on `Dispatchers.Default`.
 * - Aligns consecutive keyframes via native OpenCV `ORB` + `BFMatcher` (Lowe ratio) + `Calib3d.estimateAffinePartial2D`
 *   RANSAC (with `Imgproc.phaseCorrelate` FFT fallback for low-texture regions).
 * - Blends registered frames seamlessly using OpenCV `Imgproc.distanceTransform` quadratic seam weights,
 *   eliminating ghosting and hard seam boundaries, while releasing every `Mat` strictly in `finally`.
 */
object OpenCvPanoramaStitcher {
    private const val TAG = "OpenCvPanoStitcher"
    const val MAX_KEYFRAME_DIMENSION_PX = 1600
    private const val MAX_OUTPUT_CANVAS_PX = 5400

    sealed class StitchOutcome {
        data class Success(val bitmap: Bitmap) : StitchOutcome()
        data class Error(val statusCode: Int, val reason: String) : StitchOutcome()
    }

    /**
     * Converts a detached [YuvFrameSnapshot] into an upright ARGB_8888 Bitmap with its longest edge
     * capped at [maxDimensionPx] (default 1600px for ~1.5s stitching with high final resolution).
     */
    fun decodeSnapshotToUprightKeyframe(
        snapshot: YuvFrameSnapshot,
        maxDimensionPx: Int = MAX_KEYFRAME_DIMENSION_PX
    ): Bitmap? {
        val rawW = snapshot.width
        val rawH = snapshot.height
        if (rawW <= 1 || rawH <= 1 || snapshot.ySize < rawW * rawH) return null

        val rot = ((snapshot.rotationDegrees % 360) + 360) % 360
        val upW = if (rot == 90 || rot == 270) rawH else rawW
        val upH = if (rot == 90 || rot == 270) rawW else rawH
        val longest = max(upW, upH).toFloat().coerceAtLeast(1f)
        val scale = min(1f, maxDimensionPx.toFloat() / longest)
        val dstW = (upW * scale).roundToInt().coerceAtLeast(16)
        val dstH = (upH * scale).roundToInt().coerceAtLeast(16)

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
     * Normalizes a fallback preview [Bitmap] to ARGB_8888 capped at [maxDimensionPx].
     */
    fun normalizeKeyframeBitmap(
        src: Bitmap,
        maxDimensionPx: Int = MAX_KEYFRAME_DIMENSION_PX
    ): Bitmap {
        val longest = max(src.width, src.height).toFloat().coerceAtLeast(1f)
        val scale = min(1f, maxDimensionPx.toFloat() / longest)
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
     * Stitches ordered full-FOV keyframes on `Dispatchers.Default` using OpenCV 4.10 native `Mat`s:
     * Cylindrical projection -> ORB + BFMatcher + RANSAC affine alignment (with FFT phase-correlation
     * fallback) -> quadratic Distance-Transform feather blending. Releases every `Mat` in `finally`.
     */
    fun stitchKeyframes(
        keyframes: List<Bitmap>,
        directionHint: PanoramaDirection = PanoramaDirection.AUTO_DETECTING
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

            val (mapX, mapY, baseMask) = buildCylindricalRemapTables(
                width = frameW,
                height = frameH,
                focalPx = focalPx,
                verticalSweep = useVerticalCylinder
            )
            track(mapX)
            track(mapY)
            track(baseMask)

            val cylBgrFrames = mutableListOf<Mat>()
            val cylGrayFrames = mutableListOf<Mat>()

            for (bmp in validInputs) {
                val normalized = normalizeKeyframeBitmap(bmp, MAX_KEYFRAME_DIMENSION_PX)
                val rgba = Mat()
                val bgr = Mat()
                try {
                    Utils.bitmapToMat(normalized, rgba)
                    val sizedRgba = if (rgba.cols() != frameW || rgba.rows() != frameH) {
                        val resized = Mat()
                        Imgproc.resize(rgba, resized, Size(frameW.toDouble(), frameH.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
                        resized
                    } else {
                        rgba
                    }
                    Imgproc.cvtColor(sizedRgba, bgr, Imgproc.COLOR_RGBA2BGR)
                    if (sizedRgba !== rgba) runCatching { sizedRgba.release() }

                    val cylBgr = track(Mat())
                    Imgproc.remap(bgr, cylBgr, mapX, mapY, Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, Scalar.all(0.0))
                    val cylGray = track(Mat())
                    Imgproc.cvtColor(cylBgr, cylGray, Imgproc.COLOR_BGR2GRAY)

                    cylBgrFrames.add(cylBgr)
                    cylGrayFrames.add(cylGray)
                } finally {
                    runCatching { rgba.release() }
                    runCatching { bgr.release() }
                    if (normalized !== bmp && !normalized.isRecycled) {
                        normalized.recycle()
                    }
                }
            }

            val orb = ORB.create(1200)
            val matcher = BFMatcher.create(Core.NORM_HAMMING, false)
            val keypointsList = ArrayList<MatOfKeyPoint>(cylGrayFrames.size)
            val descriptorsList = ArrayList<Mat>(cylGrayFrames.size)

            for (gray in cylGrayFrames) {
                val kps = track(MatOfKeyPoint())
                val desc = track(Mat())
                orb.detectAndCompute(gray, baseMask, kps, desc)
                keypointsList.add(kps)
                descriptorsList.add(desc)
            }

            // Estimate pairwise rigid/similarity transforms from frame i -> frame (i - 1)
            val pairwiseTransforms = mutableListOf<DoubleArray>() // 2x3 row-major [a, b, tx, c, d, ty]
            for (i in 1 until cylGrayFrames.size) {
                val tPair = estimatePairwiseRigidTransform(
                    prevGray = cylGrayFrames[i - 1],
                    currGray = cylGrayFrames[i],
                    prevKps = keypointsList[i - 1],
                    currKps = keypointsList[i],
                    prevDesc = descriptorsList[i - 1],
                    currDesc = descriptorsList[i],
                    matcher = matcher,
                    frameW = frameW,
                    frameH = frameH,
                    directionHint = directionHint
                )
                pairwiseTransforms.add(tPair)
            }

            // Chain global transforms T_i mapping frame i into frame 0's coordinate space
            val globalTransforms = ArrayList<DoubleArray>(cylBgrFrames.size)
            globalTransforms.add(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0))
            for (i in 1 until cylBgrFrames.size) {
                globalTransforms.add(multiplyAffine2x3(globalTransforms[i - 1], pairwiseTransforms[i - 1]))
            }

            // Compute global bounding canvas over all warped frame corners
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
            val longestCanvas = max(rawCanvasW, rawCanvasH).toDouble()
            val canvasScale = if (longestCanvas > MAX_OUTPUT_CANVAS_PX) {
                MAX_OUTPUT_CANVAS_PX.toDouble() / longestCanvas
            } else {
                1.0
            }

            val outW = (rawCanvasW * canvasScale).roundToInt().coerceIn(32, MAX_OUTPUT_CANVAS_PX)
            val outH = (rawCanvasH * canvasScale).roundToInt().coerceIn(32, MAX_OUTPUT_CANVAS_PX)
            val outSize = Size(outW.toDouble(), outH.toDouble())

            val accumColor = track(Mat.zeros(outH, outW, CvType.CV_32FC3))
            val accumWeight = track(Mat.zeros(outH, outW, CvType.CV_32FC1))

            val warpedBgr = track(Mat())
            val warpedBgr32F = track(Mat())
            val warpedMask = track(Mat())
            val distWeight = track(Mat())
            val distWeight3F = track(Mat())
            val weightedColor = track(Mat())

            for (i in cylBgrFrames.indices) {
                val t = globalTransforms[i]
                val warpMat = Mat(2, 3, CvType.CV_64FC1)
                try {
                    warpMat.put(
                        0, 0,
                        t[0] * canvasScale, t[1] * canvasScale, (t[2] - minX) * canvasScale,
                        t[3] * canvasScale, t[4] * canvasScale, (t[5] - minY) * canvasScale
                    )
                    Imgproc.warpAffine(
                        cylBgrFrames[i],
                        warpedBgr,
                        warpMat,
                        outSize,
                        Imgproc.INTER_LINEAR,
                        Core.BORDER_CONSTANT,
                        Scalar.all(0.0)
                    )
                    Imgproc.warpAffine(
                        baseMask,
                        warpedMask,
                        warpMat,
                        outSize,
                        Imgproc.INTER_NEAREST,
                        Core.BORDER_CONSTANT,
                        Scalar.all(0.0)
                    )
                } finally {
                    runCatching { warpMat.release() }
                }

                // Distance-transform weight fades smoothly to 0 at each warped frame boundary
                Imgproc.distanceTransform(warpedMask, distWeight, Imgproc.DIST_L2, 3)
                Core.multiply(distWeight, distWeight, distWeight)
                Core.add(distWeight, Scalar(0.25), distWeight, warpedMask)

                warpedBgr.convertTo(warpedBgr32F, CvType.CV_32FC3)
                Core.merge(listOf(distWeight, distWeight, distWeight), distWeight3F)
                Core.multiply(warpedBgr32F, distWeight3F, weightedColor)
                Core.add(accumColor, weightedColor, accumColor)
                Core.add(accumWeight, distWeight, accumWeight)
            }

            // Normalize accumulated color by weight and crop empty borders
            val validCanvasMask = track(Mat())
            Imgproc.threshold(accumWeight, validCanvasMask, 0.01, 255.0, Imgproc.THRESH_BINARY)
            validCanvasMask.convertTo(validCanvasMask, CvType.CV_8UC1)
            val cropRect = Imgproc.boundingRect(validCanvasMask)

            val safeWeight = track(Mat())
            Core.max(accumWeight, Scalar(1e-4), safeWeight)
            val safeWeight3F = track(Mat())
            Core.merge(listOf(safeWeight, safeWeight, safeWeight), safeWeight3F)

            val normalizedFloat = track(Mat())
            Core.divide(accumColor, safeWeight3F, normalizedFloat)

            val finalBgr = track(Mat())
            normalizedFloat.convertTo(finalBgr, CvType.CV_8UC3)

            val croppedBgr = if (cropRect.width > 16 && cropRect.height > 16) {
                track(Mat(finalBgr, cropRect))
            } else {
                finalBgr
            }

            val finalRgba = track(Mat())
            Imgproc.cvtColor(croppedBgr, finalRgba, Imgproc.COLOR_BGR2RGBA)

            val outBitmap = Bitmap.createBitmap(finalRgba.cols(), finalRgba.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(finalRgba, outBitmap)
            StitchOutcome.Success(outBitmap)
        } catch (t: Throwable) {
            Log.e(TAG, "OpenCV stitch exception: ${t.message}", t)
            StitchOutcome.Error(-3, t.message ?: "OpenCV panorama stitch error")
        } finally {
            trackedMats.forEach { runCatching { it.release() } }
            trackedMats.clear()
        }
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
        val margin = 2f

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
                    if (arr.size >= 2 && arr[0].distance < 0.74f * arr[1].distance) {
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
                        if (scale in 0.90..1.10 && rotDeg <= 18.0 && hypot(tx, ty) <= maxShift) {
                            // Remove scale drift while preserving rotation + translation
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

        // Fallback 1: OpenCV FFT phase correlation
        val prev32 = Mat()
        val curr32 = Mat()
        try {
            val scale = 0.5
            val sw = (frameW * scale).roundToInt().coerceAtLeast(32)
            val sh = (frameH * scale).roundToInt().coerceAtLeast(32)
            Imgproc.resize(prevGray, prev32, Size(sw.toDouble(), sh.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
            Imgproc.resize(currGray, curr32, Size(sw.toDouble(), sh.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
            prev32.convertTo(prev32, CvType.CV_32FC1)
            curr32.convertTo(curr32, CvType.CV_32FC1)
            val response = DoubleArray(1)
            val shift = Imgproc.phaseCorrelate(curr32, prev32, Mat(), response)
            if (response[0] > 0.08 && shift.x.isFinite() && shift.y.isFinite()) {
                val dx = (shift.x / scale).coerceIn(-frameW * 0.7, frameW * 0.7)
                val dy = (shift.y / scale).coerceIn(-frameH * 0.7, frameH * 0.7)
                return doubleArrayOf(1.0, 0.0, dx, 0.0, 1.0, dy)
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { prev32.release() }
            runCatching { curr32.release() }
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
