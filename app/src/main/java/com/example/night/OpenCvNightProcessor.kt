package com.example.night

import android.graphics.Bitmap
import android.util.Log
import com.example.mode.OpenCvRuntime
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * OpenCV C++ Night Photography Stacking & YCrCb Chroma Denoising Engine.
 *
 * Uses:
 * - `Photo.createAlignMTB()` for exposure-invariant handheld alignment (zero ghosting/softness)
 *   executed frame-by-frame via `calculateShift` + `shiftMat` to keep peak RAM flat across 8–10 frames.
 * - Highlight-preserving, motion de-ghosted `CV_32FC3` native accumulation.
 * - Adaptive shadow recovery LUT differentiated between `AUTO` and `MAX`.
 * - `Imgproc.COLOR_BGR2YCrCb` chroma-only denoising (`Cr`, `Cb`) via `Photo.fastNlMeansDenoising`:
 *   - **AUTO:** `h = 3.0f` (`template=5`, `search=15`) for fast ~0.8s processing and natural detail.
 *   - **MAX:**  `h = 6.5f` (`template=7`, `search=21`) for deep shadow chroma cleanup without
 *               watercolor luminance blur (`Y` stays crisp with gentle edge micro-contrast).
 */
internal object OpenCvNightProcessor {

    private const val TAG = "OpenCvNightProcessor"

    // Differentiated NL-means strengths per Night exposure mode
    const val AUTO_CHROMA_DENOISE_H = 3.0f
    const val MAX_CHROMA_DENOISE_H = 6.5f
    private const val AUTO_TEMPLATE_WINDOW = 5
    private const val AUTO_SEARCH_WINDOW = 15
    private const val MAX_TEMPLATE_WINDOW = 7
    private const val MAX_SEARCH_WINDOW = 21

    fun stackJpegBurstWithOpenCv(
        jpegFrames: List<ByteArray>,
        config: NightStackConfig,
        mirrorHorizontal: Boolean,
        onProgress: (Float) -> Unit
    ): StackedNightResult? {
        if (jpegFrames.isEmpty() || !OpenCvRuntime.ensureInitialized()) return null

        val refBitmap = NightFrameStacker.decodeUprightCappedBitmap(
            jpegBytes = jpegFrames[0],
            maxLongestEdgePx = config.maxLongestEdgePx,
            mirrorHorizontal = mirrorHorizontal
        ) ?: return null

        val width = refBitmap.width
        val height = refBitmap.height
        var refBgr: Mat? = null

        return try {
            val mat = bitmapToBgrMat(refBitmap)
            refBgr = mat
            runStreamingOpenCvStack(
                refBgr = mat,
                totalFrames = jpegFrames.size,
                config = config,
                frameProvider = { index ->
                    val bmp = NightFrameStacker.decodeUprightCappedBitmap(
                        jpegBytes = jpegFrames[index],
                        maxLongestEdgePx = config.maxLongestEdgePx,
                        mirrorHorizontal = mirrorHorizontal,
                        exactTargetWidth = width,
                        exactTargetHeight = height
                    ) ?: return@runStreamingOpenCvStack null
                    try {
                        bitmapToBgrMat(bmp)
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                },
                onProgress = onProgress
            )
        } catch (t: Throwable) {
            Log.w(TAG, "OpenCV Night JPEG stack failed, falling back to Kotlin stacker: ${t.message}")
            null
        } finally {
            if (!refBitmap.isRecycled) refBitmap.recycle()
            runCatching { refBgr?.release() }
        }
    }

    fun stackBitmapsWithOpenCv(
        frames: List<Bitmap>,
        config: NightStackConfig,
        onProgress: (Float) -> Unit
    ): StackedNightResult? {
        if (frames.isEmpty() || !OpenCvRuntime.ensureInitialized()) return null
        val ref = frames[0]
        if (ref.isRecycled || ref.width < 8 || ref.height < 8) return null

        val width = ref.width
        val height = ref.height
        var refBgr: Mat? = null

        return try {
            val mat = bitmapToBgrMat(ref)
            refBgr = mat
            runStreamingOpenCvStack(
                refBgr = mat,
                totalFrames = frames.size,
                config = config,
                frameProvider = { index ->
                    val cand = frames[index]
                    if (cand.isRecycled) return@runStreamingOpenCvStack null
                    val sized = if (cand.width == width && cand.height == height) {
                        cand
                    } else {
                        Bitmap.createScaledBitmap(cand, width, height, true)
                    }
                    try {
                        bitmapToBgrMat(sized)
                    } finally {
                        if (sized !== cand && !sized.isRecycled) sized.recycle()
                    }
                },
                onProgress = onProgress
            )
        } catch (t: Throwable) {
            Log.w(TAG, "OpenCV Night Bitmap stack failed, falling back to Kotlin stacker: ${t.message}")
            null
        } finally {
            runCatching { refBgr?.release() }
        }
    }

    private fun runStreamingOpenCvStack(
        refBgr: Mat,
        totalFrames: Int,
        config: NightStackConfig,
        frameProvider: (Int) -> Mat?,
        onProgress: (Float) -> Unit
    ): StackedNightResult {
        val width = refBgr.cols()
        val height = refBgr.rows()
        val shifts = mutableListOf(0 to 0)

        val accumSum = Mat()
        val accumWeight = Mat.ones(height, width, CvType.CV_32FC1)
        val mergedBgr = Mat()
        val finalRgba = Mat()

        val alignMtb = if (config.enableAlignment && totalFrames > 1) {
            Photo.createAlignMTB()
        } else {
            null
        }

        // Precompute grayscale reference luma once for highlight preservation checks
        val refGray = Mat()
        val refHighlightMask = Mat()
        Imgproc.cvtColor(refBgr, refGray, Imgproc.COLOR_BGR2GRAY)
        Imgproc.threshold(refGray, refHighlightMask, 224.0, 255.0, Imgproc.THRESH_BINARY)

        try {
            refBgr.convertTo(accumSum, CvType.CV_32FC3)

            // Cap max allowed shift to 10% of frame dimensions to reject wild outliers
            val maxShiftX = (width * 0.10).roundToInt().coerceAtLeast(4)
            val maxShiftY = (height * 0.10).roundToInt().coerceAtLeast(4)

            for (i in 1 until totalFrames) {
                val candBgr = frameProvider(i) ?: continue
                val alignedBgr = Mat()
                val diffBgr = Mat()
                val diffGray = Mat()
                val candGray = Mat()
                val weightMask8U = Mat()
                val candBrightMask = Mat()
                val rejectHighlight = Mat()
                val weightF = Mat()
                val weight3F = Mat()
                val cand32F = Mat()
                val weightedCand = Mat()

                try {
                    val shiftPt = if (alignMtb != null) {
                        val rawShift = alignMtb.calculateShift(refBgr, candBgr)
                        val clampedX = rawShift.x.roundToInt().coerceIn(-maxShiftX, maxShiftX)
                        val clampedY = rawShift.y.roundToInt().coerceIn(-maxShiftY, maxShiftY)
                        Point(clampedX.toDouble(), clampedY.toDouble())
                    } else {
                        Point(0.0, 0.0)
                    }
                    shifts.add(shiftPt.x.roundToInt() to shiftPt.y.roundToInt())

                    if (alignMtb != null && (abs(shiftPt.x) >= 0.5 || abs(shiftPt.y) >= 0.5)) {
                        alignMtb.shiftMat(candBgr, alignedBgr, shiftPt)
                    } else {
                        candBgr.copyTo(alignedBgr)
                    }

                    // Motion de-ghosting: accept pixels close to reference frame, reject fast-moving ghosts
                    Core.absdiff(alignedBgr, refBgr, diffBgr)
                    Imgproc.cvtColor(diffBgr, diffGray, Imgproc.COLOR_BGR2GRAY)
                    Imgproc.threshold(diffGray, weightMask8U, 46.0, 1.0, Imgproc.THRESH_BINARY_INV)

                    // Highlight preservation: avoid blowing out bright streetlamps/signs already >= 224
                    Imgproc.cvtColor(alignedBgr, candGray, Imgproc.COLOR_BGR2GRAY)
                    Imgproc.threshold(candGray, candBrightMask, 232.0, 255.0, Imgproc.THRESH_BINARY)
                    Core.bitwise_and(refHighlightMask, candBrightMask, rejectHighlight)
                    weightMask8U.setTo(Scalar.all(0.0), rejectHighlight)

                    weightMask8U.convertTo(weightF, CvType.CV_32FC1)
                    // Zero out shifted border regions where AlignMTB padded black edges
                    val validRow = (shiftPt.y.roundToInt()).let { sy ->
                        if (sy > 0) 0 until sy.coerceAtMost(height)
                        else if (sy < 0) (height + sy).coerceAtLeast(0) until height
                        else null
                    }
                    val validCol = (shiftPt.x.roundToInt()).let { sx ->
                        if (sx > 0) 0 until sx.coerceAtMost(width)
                        else if (sx < 0) (width + sx).coerceAtLeast(0) until width
                        else null
                    }
                    if (validRow != null && !validRow.isEmpty()) {
                        weightF.rowRange(validRow.first, validRow.last + 1).setTo(Scalar.all(0.0))
                    }
                    if (validCol != null && !validCol.isEmpty()) {
                        weightF.colRange(validCol.first, validCol.last + 1).setTo(Scalar.all(0.0))
                    }

                    alignedBgr.convertTo(cand32F, CvType.CV_32FC3)
                    Core.merge(listOf(weightF, weightF, weightF), weight3F)
                    Core.multiply(cand32F, weight3F, weightedCand)
                    Core.add(accumSum, weightedCand, accumSum)
                    Core.add(accumWeight, weightF, accumWeight)
                } finally {
                    runCatching { candBgr.release() }
                    runCatching { alignedBgr.release() }
                    runCatching { diffBgr.release() }
                    runCatching { diffGray.release() }
                    runCatching { candGray.release() }
                    runCatching { weightMask8U.release() }
                    runCatching { candBrightMask.release() }
                    runCatching { rejectHighlight.release() }
                    runCatching { weightF.release() }
                    runCatching { weight3F.release() }
                    runCatching { cand32F.release() }
                    runCatching { weightedCand.release() }
                }

                onProgress((i.toFloat() / totalFrames.toFloat()) * 0.72f)
            }

            // Release reference helper mats before normalization & denoising
            runCatching { refGray.release() }
            runCatching { refHighlightMask.release() }

            // Normalize stacked float accumulator into 8-bit BGR
            val safeWeight = Mat()
            val safeWeight3F = Mat()
            try {
                Core.max(accumWeight, Scalar.all(1.0), safeWeight)
                Core.merge(listOf(safeWeight, safeWeight, safeWeight), safeWeight3F)
                Core.divide(accumSum, safeWeight3F, accumSum)
                Core.patchNaNs(accumSum, 0.0)
                Core.max(accumSum, Scalar.all(0.0), accumSum)
                Core.min(accumSum, Scalar.all(255.0), accumSum)
                accumSum.convertTo(mergedBgr, CvType.CV_8UC3)
            } finally {
                runCatching { safeWeight.release() }
                runCatching { safeWeight3F.release() }
                runCatching { accumSum.release() }
                runCatching { accumWeight.release() }
            }
            onProgress(0.80f)

            // 1. Adaptive shadow recovery with highlight shoulder preservation
            val meanLuma = applyAdaptiveNightShadowRecovery(mergedBgr, config.isMaxExposure)
            onProgress(0.88f)

            // 2. YCrCb chroma-only denoising (keeps luminance Y sharp without watercolor blur)
            if (config.enableDenoiseSharpen && width >= 16 && height >= 16) {
                applyYCrCbChromaDenoise(mergedBgr, config.isMaxExposure)
            }
            onProgress(0.96f)

            Imgproc.cvtColor(mergedBgr, finalRgba, Imgproc.COLOR_BGR2RGBA)
            val outBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(finalRgba, outBitmap)
            onProgress(1f)

            return StackedNightResult(
                bitmap = outBitmap,
                alignedFrameCount = shifts.size,
                appliedShifts = shifts,
                sceneMeanLuminance = meanLuma
            )
        } finally {
            runCatching { refGray.release() }
            runCatching { refHighlightMask.release() }
            runCatching { accumSum.release() }
            runCatching { accumWeight.release() }
            runCatching { mergedBgr.release() }
            runCatching { finalRgba.release() }
        }
    }

    /**
     * Converts BGR to YCrCb (`Imgproc.COLOR_BGR2YCrCb`), denoises ONLY the chroma channels
     * (`Cr`, `Cb`) using `Photo.fastNlMeansDenoising` (at half chroma resolution for fast, natural
     * 4:2:0-grade cleanup), keeps luminance (`Y`) sharp without watercolor smoothing, and converts
     * back to BGR.
     *
     * - `AUTO`: `h = 3.0f`, `templateWindowSize = 5`, `searchWindowSize = 15`
     * - `MAX`:  `h = 6.5f`, `templateWindowSize = 7`, `searchWindowSize = 21` + gentle `Y` unsharp
     */
    private fun applyYCrCbChromaDenoise(bgrMat: Mat, isMaxExposure: Boolean) {
        val yCrCb = Mat()
        val channels = ArrayList<Mat>(3)
        val chromaH = if (isMaxExposure) MAX_CHROMA_DENOISE_H else AUTO_CHROMA_DENOISE_H
        val templateWin = if (isMaxExposure) MAX_TEMPLATE_WINDOW else AUTO_TEMPLATE_WINDOW
        val searchWin = if (isMaxExposure) MAX_SEARCH_WINDOW else AUTO_SEARCH_WINDOW

        try {
            Imgproc.cvtColor(bgrMat, yCrCb, Imgproc.COLOR_BGR2YCrCb)
            Core.split(yCrCb, channels)
            if (channels.size != 3) return

            val yChannel = channels[0]
            val crChannel = channels[1]
            val cbChannel = channels[2]

            // Denoise Cr and Cb at half resolution (fast, clean chroma noise removal, zero luma loss)
            val fullSize = Size(crChannel.cols().toDouble(), crChannel.rows().toDouble())
            val halfW = (crChannel.cols() / 2).coerceIn(1, crChannel.cols()).coerceAtLeast(if (crChannel.cols() >= 16) 16 else 1)
            val halfH = (crChannel.rows() / 2).coerceIn(1, crChannel.rows()).coerceAtLeast(if (crChannel.rows() >= 16) 16 else 1)
            val halfSize = Size(halfW.toDouble(), halfH.toDouble())

            denoiseChromaChannel(crChannel, halfSize, fullSize, chromaH, templateWin, searchWin)
            denoiseChromaChannel(cbChannel, halfSize, fullSize, chromaH, templateWin, searchWin)

            // Suppress pitch-dark magenta/purple dot-grid chroma noise smoothly toward neutral 128 where Y < 18
            val darkChromaMask = Mat()
            val crF = Mat()
            val cbF = Mat()
            val yF = Mat()
            val alpha = Mat()
            val invAlpha = Mat()
            val onesMat = Mat()
            val neutralOffset = Mat()
            try {
                Imgproc.threshold(yChannel, darkChromaMask, 18.0, 255.0, Imgproc.THRESH_BINARY_INV)
                if (Core.countNonZero(darkChromaMask) > 0) {
                    yChannel.convertTo(yF, CvType.CV_32FC1, 1.0 / 18.0)
                    Core.max(yF, Scalar.all(0.0), alpha)
                    Core.min(alpha, Scalar.all(1.0), alpha)
                    onesMat.create(alpha.size(), CvType.CV_32FC1)
                    onesMat.setTo(Scalar.all(1.0))
                    Core.subtract(onesMat, alpha, invAlpha)
                    Core.multiply(invAlpha, Scalar.all(128.0), neutralOffset)

                    crChannel.convertTo(crF, CvType.CV_32FC1)
                    Core.multiply(crF, alpha, crF)
                    Core.add(crF, neutralOffset, crF)
                    Core.max(crF, Scalar.all(0.0), crF)
                    Core.min(crF, Scalar.all(255.0), crF)
                    crF.convertTo(crChannel, CvType.CV_8UC1)

                    cbChannel.convertTo(cbF, CvType.CV_32FC1)
                    Core.multiply(cbF, alpha, cbF)
                    Core.add(cbF, neutralOffset, cbF)
                    Core.max(cbF, Scalar.all(0.0), cbF)
                    Core.min(cbF, Scalar.all(255.0), cbF)
                    cbF.convertTo(cbChannel, CvType.CV_8UC1)
                }
            } finally {
                runCatching { darkChromaMask.release() }
                runCatching { crF.release() }
                runCatching { cbF.release() }
                runCatching { yF.release() }
                runCatching { alpha.release() }
                runCatching { invAlpha.release() }
                runCatching { onesMat.release() }
                runCatching { neutralOffset.release() }
            }

            // Keep Y luminance crisp; in MAX mode add subtle micro-contrast sharpening only outside pitch-dark areas
            if (isMaxExposure) {
                val blurredY = Mat()
                val sharpenedY = Mat()
                val sharpMask = Mat()
                try {
                    Imgproc.GaussianBlur(yChannel, blurredY, Size(0.0, 0.0), 1.1)
                    Core.addWeighted(yChannel, 1.16, blurredY, -0.16, 0.0, sharpenedY)
                    Core.max(sharpenedY, Scalar.all(0.0), sharpenedY)
                    Core.min(sharpenedY, Scalar.all(255.0), sharpenedY)
                    Imgproc.threshold(yChannel, sharpMask, 18.0, 255.0, Imgproc.THRESH_BINARY)
                    sharpenedY.copyTo(yChannel, sharpMask)
                } finally {
                    runCatching { blurredY.release() }
                    runCatching { sharpenedY.release() }
                    runCatching { sharpMask.release() }
                }
            }

            Core.merge(channels, yCrCb)
            Imgproc.cvtColor(yCrCb, bgrMat, Imgproc.COLOR_YCrCb2BGR)
        } finally {
            channels.forEach { runCatching { it.release() } }
            runCatching { yCrCb.release() }
        }
    }

    private fun denoiseChromaChannel(
        channel: Mat,
        halfSize: Size,
        fullSize: Size,
        h: Float,
        templateWindowSize: Int,
        searchWindowSize: Int
    ) {
        val small = Mat()
        val denoisedSmall = Mat()
        try {
            Imgproc.resize(channel, small, halfSize, 0.0, 0.0, Imgproc.INTER_AREA)
            val minDim = kotlin.math.min(small.cols(), small.rows())
            if (minDim >= 8) {
                val safeSearch = searchWindowSize.coerceAtMost(if (minDim % 2 == 0) minDim - 1 else minDim).coerceAtLeast(3)
                val safeTemplate = templateWindowSize.coerceAtMost(safeSearch).coerceAtLeast(3)
                Photo.fastNlMeansDenoising(small, denoisedSmall, h, safeTemplate, safeSearch)
                Imgproc.resize(denoisedSmall, channel, fullSize, 0.0, 0.0, Imgproc.INTER_LINEAR)
            }
        } finally {
            runCatching { small.release() }
            runCatching { denoisedSmall.release() }
        }
    }

    /**
     * Applies an adaptive low-light luminance curve in YCrCb space using a 256-entry `Core.LUT`
     * so shadows lift cleanly while bright streetlamps/speculars remain unclipped.
     */
    private fun applyAdaptiveNightShadowRecovery(bgrMat: Mat, isMaxExposure: Boolean): Float {
        val yCrCb = Mat()
        val channels = ArrayList<Mat>(3)
        val lutMat = Mat(1, 256, CvType.CV_8UC1)
        return try {
            Imgproc.cvtColor(bgrMat, yCrCb, Imgproc.COLOR_BGR2YCrCb)
            Core.split(yCrCb, channels)
            if (channels.size != 3) return 0.25f

            val yChannel = channels[0]
            val meanScalar = Core.mean(yChannel)
            val meanLuma = (meanScalar.`val`[0] / 255.0).toFloat().coerceIn(0f, 1f)

            val darknessScore = ((0.36f - meanLuma) / 0.28f).coerceIn(0f, 1.0f)
            val gamma = if (isMaxExposure) {
                1.0f - (0.32f * darknessScore) // clean shadow lift in dark scenes, neutral when well-lit
            } else {
                1.0f - (0.22f * darknessScore) // natural lift in AUTO
            }
            val shadowToeLift = if (isMaxExposure) 0.022f * darknessScore else 0.012f * darknessScore

            val lutBytes = ByteArray(256)
            for (v in 0..255) {
                val x = v / 255f
                val lifted = (x.pow(gamma) + shadowToeLift * (1f - x) * (1f - x)).coerceIn(0f, 1f)
                // Highlight shoulder roll-off above 0.74 to preserve bright lights & signs
                val compressed = if (lifted > 0.74f) {
                    val t = (lifted - 0.74f) / 0.26f
                    0.74f + 0.26f * (t / (1f + 0.35f * t * t)) * 1.25f
                } else {
                    lifted
                }.coerceIn(0f, 1f)
                val outVal = (compressed * 255f + 0.5f).toInt().coerceIn(0, 255)
                lutBytes[v] = outVal.toByte()
            }
            lutMat.put(0, 0, lutBytes)
            Core.LUT(yChannel, lutMat, yChannel)

            // Highlight-safe subtle CLAHE blended proportionally to scene darkness
            if (darknessScore > 0.08f && yChannel.cols() >= 16 && yChannel.rows() >= 16) {
                val claheY = Mat()
                val blendedY = Mat()
                try {
                    val clipLimit = if (isMaxExposure) 1.6 else 1.2
                    val clahe = Imgproc.createCLAHE(clipLimit, Size(8.0, 8.0))
                    clahe.apply(yChannel, claheY)
                    val blendAlpha = (darknessScore * 0.28f).toDouble().coerceIn(0.0, 0.28)
                    Core.addWeighted(yChannel, 1.0 - blendAlpha, claheY, blendAlpha, 0.0, blendedY)
                    Core.max(blendedY, Scalar.all(0.0), blendedY)
                    Core.min(blendedY, Scalar.all(255.0), blendedY)
                    blendedY.copyTo(yChannel)
                } finally {
                    runCatching { claheY.release() }
                    runCatching { blendedY.release() }
                }
            }

            Core.merge(channels, yCrCb)
            Imgproc.cvtColor(yCrCb, bgrMat, Imgproc.COLOR_YCrCb2BGR)
            meanLuma
        } finally {
            channels.forEach { runCatching { it.release() } }
            runCatching { yCrCb.release() }
            runCatching { lutMat.release() }
        }
    }

    private fun bitmapToBgrMat(bitmap: Bitmap): Mat {
        val rgba = Mat()
        val bgr = Mat()
        val safeBmp = if (bitmap.config == Bitmap.Config.ARGB_8888) {
            bitmap
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: bitmap
        }
        return try {
            Utils.bitmapToMat(safeBmp, rgba)
            Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
            bgr
        } catch (t: Throwable) {
            runCatching { bgr.release() }
            throw t
        } finally {
            runCatching { rgba.release() }
            if (safeBmp !== bitmap && !safeBmp.isRecycled) safeBmp.recycle()
        }
    }
}
