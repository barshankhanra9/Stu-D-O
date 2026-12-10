package com.example.mode

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure-Kotlin Cylindrical Panorama Stitcher (zero C++ / NDK / native library dependencies).
 *
 * Pipeline (executed on Dispatchers.Default):
 * 1. Cylindrical Projection Warping with bilinear interpolation so camera yaw becomes pure translation.
 * 2. 2D Radix-2 FFT Phase-Correlation + multi-block ZNCC refinement to align horizontal sweep & vertical hand shake.
 * 3. Per-channel Exposure & White-Balance Equalization across overlapping regions, centered to anchor exposure.
 * 4. Raised-Cosine Feather Seam Blending and clean rectilinear inner-horizon cropping.
 */
object CylindricalPanoramaStitcher {

    internal data class AlignmentResult(
        val dx: Int,
        val dy: Int,
        val confidence: Float
    )

    private class WarpedFrame(
        val width: Int,
        val height: Int,
        val pixels: IntArray, // ARGB_8888; alpha == 0 outside valid curved source
        val validTop: IntArray,
        val validBottom: IntArray,
        val validLeft: IntArray,
        val validRight: IntArray
    )

    private class PlacedFrame(
        val warped: WarpedFrame,
        val x: Int,
        val y: Int,
        var gainR: Float = 1f,
        var gainG: Float = 1f,
        var gainB: Float = 1f
    )

    fun stitch(
        frames: List<Bitmap>,
        expectedYawStepDegrees: Float = PanoramaModeController.STEP_DEGREES
    ): Bitmap? {
        val validInputs = frames.filter { !it.isRecycled && it.width > 8 && it.height > 8 }
        if (validInputs.isEmpty()) return null
        if (validInputs.size == 1) {
            val first = validInputs.first()
            return first.copy(Bitmap.Config.ARGB_8888, false)
        }

        // Normalize all input frames to a uniform base size before cylindrical projection
        val baseH = validInputs.minOf { it.height }.coerceAtLeast(16)
        val baseW = validInputs.minOf { it.width }.coerceAtLeast(16)
        val normalizedBitmaps = validInputs.map { src ->
            if (src.width == baseW && src.height == baseH && src.config == Bitmap.Config.ARGB_8888) {
                src
            } else {
                Bitmap.createScaledBitmap(src, baseW, baseH, true)
            }
        }

        try {
            val hFovDeg = if (baseW > baseH) 62f else 48f
            val focalPx = computeFocalLengthPx(baseW, hFovDeg)
            val fallbackStepPx = ((expectedYawStepDegrees / hFovDeg) * baseW)
                .roundToInt()
                .coerceIn((baseW * 0.12f).roundToInt(), (baseW * 0.55f).roundToInt())

            // 1. Cylindrical projection warping
            val warpedFrames = normalizedBitmaps.map { bmp ->
                warpToCylinder(bmp, focalPx)
            }

            // 2. Sequential visual alignment via 2D FFT Phase Correlation + local ZNCC refinement
            val placedFrames = mutableListOf(PlacedFrame(warpedFrames.first(), x = 0, y = 0))
            for (i in 1 until warpedFrames.size) {
                val prevPlaced = placedFrames[i - 1]
                val curr = warpedFrames[i]
                val align = estimateAlignment(
                    prev = prevPlaced.warped,
                    curr = curr,
                    fallbackStepPx = fallbackStepPx
                )
                placedFrames += PlacedFrame(
                    warped = curr,
                    x = prevPlaced.x + align.dx,
                    y = prevPlaced.y + align.dy
                )
            }

            // 3. Chain-based exposure equalization normalized across all frames
            equalizeExposures(placedFrames)

            // 4. Cosine / feather seam blending + clean inner-bounds cropping
            return blendAndCrop(placedFrames, fallbackStepPx = fallbackStepPx)
        } finally {
            normalizedBitmaps.forEachIndexed { idx, bmp ->
                if (bmp !== validInputs[idx] && !bmp.isRecycled) {
                    bmp.recycle()
                }
            }
        }
    }

    internal fun computeFocalLengthPx(width: Int, horizontalFovDeg: Float): Float {
        val halfFovRad = Math.toRadians((horizontalFovDeg * 0.5f).toDouble())
        val denom = tan(halfFovRad).coerceAtLeast(0.15)
        return (width * 0.5 / denom).toFloat()
    }

    private fun warpToCylinder(src: Bitmap, focalPx: Float): WarpedFrame {
        val w = src.width
        val h = src.height
        val srcPixels = IntArray(w * h)
        src.getPixels(srcPixels, 0, w, 0, 0, w, h)

        val outPixels = IntArray(w * h)
        val validTop = IntArray(w) { h }
        val validBottom = IntArray(w) { -1 }
        val validLeft = IntArray(h) { w }
        val validRight = IntArray(h) { -1 }

        val cx = (w - 1) * 0.5f
        val cy = (h - 1) * 0.5f
        val invF = 1f / focalPx.coerceAtLeast(1f)

        // Precompute column trig values since theta depends only on xc
        val tanTheta = FloatArray(w)
        val secTheta = FloatArray(w)
        for (xc in 0 until w) {
            val theta = (xc - cx) * invF
            val c = cos(theta).coerceAtLeast(0.05f)
            tanTheta[xc] = tan(theta)
            secTheta[xc] = 1f / c
        }

        for (yc in 0 until h) {
            val hNorm = (yc - cy) * invF
            val rowOffset = yc * w
            for (xc in 0 until w) {
                val xSrc = focalPx * tanTheta[xc] + cx
                val ySrc = focalPx * (hNorm * secTheta[xc]) + cy

                val x0 = xSrc.toInt()
                val y0 = ySrc.toInt()
                if (xSrc >= 0f && ySrc >= 0f && x0 >= 0 && x0 < w - 1 && y0 >= 0 && y0 < h - 1) {
                    val fx = xSrc - x0
                    val fy = ySrc - y0
                    val idx00 = y0 * w + x0
                    val c00 = srcPixels[idx00]
                    val c10 = srcPixels[idx00 + 1]
                    val c01 = srcPixels[idx00 + w]
                    val c11 = srcPixels[idx00 + w + 1]

                    val w00 = (1f - fx) * (1f - fy)
                    val w10 = fx * (1f - fy)
                    val w01 = (1f - fx) * fy
                    val w11 = fx * fy

                    val r = ((c00 ushr 16 and 0xFF) * w00 +
                        (c10 ushr 16 and 0xFF) * w10 +
                        (c01 ushr 16 and 0xFF) * w01 +
                        (c11 ushr 16 and 0xFF) * w11).roundToInt().coerceIn(0, 255)
                    val g = ((c00 ushr 8 and 0xFF) * w00 +
                        (c10 ushr 8 and 0xFF) * w10 +
                        (c01 ushr 8 and 0xFF) * w01 +
                        (c11 ushr 8 and 0xFF) * w11).roundToInt().coerceIn(0, 255)
                    val b = ((c00 and 0xFF) * w00 +
                        (c10 and 0xFF) * w10 +
                        (c01 and 0xFF) * w01 +
                        (c11 and 0xFF) * w11).roundToInt().coerceIn(0, 255)

                    outPixels[rowOffset + xc] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    if (yc < validTop[xc]) validTop[xc] = yc
                    if (yc > validBottom[xc]) validBottom[xc] = yc
                    if (xc < validLeft[yc]) validLeft[yc] = xc
                    if (xc > validRight[yc]) validRight[yc] = xc
                }
            }
        }

        return WarpedFrame(
            width = w,
            height = h,
            pixels = outPixels,
            validTop = validTop,
            validBottom = validBottom,
            validLeft = validLeft,
            validRight = validRight
        )
    }

    /**
     * Estimates `(dx, dy)` between consecutive warped frames using:
     * 1) Global 2D FFT Phase Correlation on Hanning-windowed luminance/gradient maps (handles wide shifts & hand shake).
     * 2) Local high-res Zero-Mean Normalized Cross-Correlation (ZNCC) refinement over textured strips.
     */
    private fun estimateAlignment(
        prev: WarpedFrame,
        curr: WarpedFrame,
        fallbackStepPx: Int
    ): AlignmentResult {
        val w = prev.width
        val h = prev.height

        // Step A: 2D FFT Phase Correlation on 128x128 downsampled gradient-enhanced luma maps
        val fftSize = 128
        val prevSignal = buildGradientLuma(prev, fftSize)
        val currSignal = buildGradientLuma(curr, fftSize)

        val prevEnergy = prevSignal.sumOf { (it * it).toDouble() }
        val currEnergy = currSignal.sumOf { (it * it).toDouble() }
        if (prevEnergy < 1e-3 || currEnergy < 1e-3) {
            return AlignmentResult(dx = fallbackStepPx, dy = 0, confidence = 0f)
        }

        val (phaseDx, phaseDy, phasePeakRatio) = compute2DPhaseCorrelation(
            aRealInit = prevSignal,
            bRealInit = currSignal,
            size = fftSize
        )

        val scaleX = w.toFloat() / fftSize.toFloat()
        val scaleY = h.toFloat() / fftSize.toFloat()
        val coarseDx = (phaseDx * scaleX).roundToInt()
        val coarseDy = (phaseDy * scaleY).roundToInt()

        // Clamp coarse candidate to physically plausible sweep step & handshake window
        val minStepX = (w * 0.04f).roundToInt().coerceAtLeast(4)
        val maxStepX = (w * 0.72f).roundToInt().coerceAtLeast(minStepX + 8)
        val maxShakeY = (h * 0.16f).roundToInt().coerceAtLeast(8)

        val candidateCenters = mutableListOf<Pair<Int, Int>>()
        if (abs(coarseDx) in minStepX..maxStepX && abs(coarseDy) <= maxShakeY && phasePeakRatio >= 1.5f) {
            candidateCenters += coarseDx to coarseDy
        }
        // Also evaluate geometric nominal sweep center as a guardrail against repetitive patterns
        candidateCenters += fallbackStepPx to 0
        if (coarseDx < 0 && abs(coarseDx) in minStepX..maxStepX) {
            candidateCenters += -fallbackStepPx to 0
        }

        // Step B: Half-resolution ZNCC block refinement around candidate centers
        val dsScale = max(1, min(w, h) / 240)
        val dw = (w / dsScale).coerceAtLeast(24)
        val dh = (h / dsScale).coerceAtLeast(24)
        val prevDs = downsampleLuma(prev, dw, dh)
        val currDs = downsampleLuma(curr, dw, dh)

        val searchRadiusX = (14 / dsScale).coerceIn(6, 18)
        val searchRadiusY = (12 / dsScale).coerceIn(6, 16)

        var bestDxDs = fallbackStepPx / dsScale
        var bestDyDs = 0
        var bestZncc = -1f

        val distinctCenters = candidateCenters.distinct()
        for ((cxFull, cyFull) in distinctCenters) {
            val centerDxDs = (cxFull.toFloat() / dsScale).roundToInt()
            val centerDyDs = (cyFull.toFloat() / dsScale).roundToInt()
            val minDxDs = (w * 0.03f / dsScale).roundToInt().coerceAtLeast(2)
            val maxDxDs = (w * 0.75f / dsScale).roundToInt()
            val maxDyDs = (h * 0.18f / dsScale).roundToInt()

            for (dy in (centerDyDs - searchRadiusY)..(centerDyDs + searchRadiusY)) {
                if (abs(dy) > maxDyDs) continue
                for (dx in (centerDxDs - searchRadiusX)..(centerDxDs + searchRadiusX)) {
                    if (abs(dx) !in minDxDs..maxDxDs) continue
                    val score = computeOverlapZncc(prevDs, currDs, dw, dh, dx, dy)
                    if (score > bestZncc) {
                        bestZncc = score
                        bestDxDs = dx
                        bestDyDs = dy
                    }
                }
            }
        }

        if (bestZncc < 0.28f) {
            // Low-texture or unmatched scene: use phase correlation if confident, else geometric yaw step
            return if (abs(coarseDx) in minStepX..maxStepX && abs(coarseDy) <= maxShakeY && phasePeakRatio >= 2.4f) {
                AlignmentResult(dx = coarseDx, dy = coarseDy, confidence = 0.5f)
            } else {
                AlignmentResult(dx = fallbackStepPx, dy = 0, confidence = 0.2f)
            }
        }

        // Step C: Fine full-resolution refinement (±dsScale+2 px)
        val baseFullDx = bestDxDs * dsScale
        val baseFullDy = bestDyDs * dsScale
        val fineRange = (dsScale + 2).coerceIn(2, 5)
        var bestFullDx = baseFullDx
        var bestFullDy = baseFullDy
        var bestFullScore = -1f

        for (dy in (baseFullDy - fineRange)..(baseFullDy + fineRange)) {
            for (dx in (baseFullDx - fineRange)..(baseFullDx + fineRange)) {
                val score = computeFullResBlockZncc(prev, curr, dx, dy)
                if (score > bestFullScore) {
                    bestFullScore = score
                    bestFullDx = dx
                    bestFullDy = dy
                }
            }
        }

        return AlignmentResult(
            dx = bestFullDx,
            dy = bestFullDy,
            confidence = max(bestZncc, bestFullScore)
        )
    }

    private fun buildGradientLuma(frame: WarpedFrame, size: Int): FloatArray {
        val luma = downsampleLuma(frame, size, size)
        val out = FloatArray(size * size)
        for (y in 1 until size - 1) {
            val row = y * size
            for (x in 1 until size - 1) {
                val idx = row + x
                val gx = abs(luma[idx + 1] - luma[idx - 1])
                val gy = abs(luma[idx + size] - luma[idx - size])
                // Blend edge gradient + luma for robust phase correlation
                out[idx] = 0.65f * (gx + gy) + 0.35f * luma[idx]
            }
        }
        return out
    }

    private fun downsampleLuma(frame: WarpedFrame, targetW: Int, targetH: Int): FloatArray {
        val out = FloatArray(targetW * targetH)
        val srcW = frame.width
        val srcH = frame.height
        val px = frame.pixels
        for (y in 0 until targetH) {
            val sy = ((y + 0.5f) * srcH / targetH).toInt().coerceIn(0, srcH - 1)
            val srcRow = sy * srcW
            val outRow = y * targetW
            for (x in 0 until targetW) {
                val sx = ((x + 0.5f) * srcW / targetW).toInt().coerceIn(0, srcW - 1)
                val c = px[srcRow + sx]
                if ((c ushr 24) > 0) {
                    val r = (c ushr 16) and 0xFF
                    val g = (c ushr 8) and 0xFF
                    val b = c and 0xFF
                    out[outRow + x] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                }
            }
        }
        return out
    }

    internal data class PhaseCorrelationPeak(
        val dx: Int,
        val dy: Int,
        val peakToMeanRatio: Float
    )

    internal fun compute2DPhaseCorrelation(
        aRealInit: FloatArray,
        bRealInit: FloatArray,
        size: Int
    ): PhaseCorrelationPeak {
        val n = size * size
        val meanA = aRealInit.average().toFloat()
        val meanB = bRealInit.average().toFloat()
        val window1D = FloatArray(size) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (size - 1).coerceAtLeast(1)))).toFloat()
        }

        val aRe = FloatArray(n)
        val bRe = FloatArray(n)
        for (y in 0 until size) {
            val wy = window1D[y]
            val row = y * size
            for (x in 0 until size) {
                val wxy = wy * window1D[x]
                val idx = row + x
                aRe[idx] = (aRealInit[idx] - meanA) * wxy
                bRe[idx] = (bRealInit[idx] - meanB) * wxy
            }
        }
        val aIm = FloatArray(n)
        val bIm = FloatArray(n)

        fft2D(aRe, aIm, size, inverse = false)
        fft2D(bRe, bIm, size, inverse = false)

        val cRe = FloatArray(n)
        val cIm = FloatArray(n)
        val mags = FloatArray(n)
        var maxMag = 0f
        for (i in 0 until n) {
            // Cross-power spectrum numerator: FA * conj(FB)
            val ar = aRe[i]
            val ai = aIm[i]
            val br = bRe[i]
            val bi = -bIm[i]
            val cr = ar * br - ai * bi
            val ci = ar * bi + ai * br
            val mag = hypot(cr.toDouble(), ci.toDouble()).toFloat()
            cRe[i] = cr
            cIm[i] = ci
            mags[i] = mag
            if (mag > maxMag) maxMag = mag
        }

        // Spectral floor suppresses zero-energy/noise frequencies while whitening real scene texture
        val magFloor = (maxMag * 0.008f).coerceAtLeast(1e-6f)
        val rRe = FloatArray(n)
        val rIm = FloatArray(n)
        for (i in 0 until n) {
            val denom = mags[i] + magFloor
            rRe[i] = cRe[i] / denom
            rIm[i] = cIm[i] / denom
        }

        fft2D(rRe, rIm, size, inverse = true)

        var maxVal = Float.NEGATIVE_INFINITY
        var maxIdx = 0
        var sumAbs = 0.0
        for (i in 0 until n) {
            val v = rRe[i]
            sumAbs += abs(v)
            if (v > maxVal) {
                maxVal = v
                maxIdx = i
            }
        }
        val meanAbs = (sumAbs / n).toFloat().coerceAtLeast(1e-6f)
        val peakXRaw = maxIdx % size
        val peakYRaw = maxIdx / size

        // Sign convention: R = FA * conj(FB) peaks at (+dx, +dy) when B(x, y) ≈ A(x + dx, y + dy),
        // meaning frame B sits at (+dx, +dy) relative to frame A on the panorama canvas.
        val dx = if (peakXRaw > size / 2) peakXRaw - size else peakXRaw
        val dy = if (peakYRaw > size / 2) peakYRaw - size else peakYRaw
        return PhaseCorrelationPeak(dx = dx, dy = dy, peakToMeanRatio = maxVal / meanAbs)
    }

    private fun fft2D(re: FloatArray, im: FloatArray, size: Int, inverse: Boolean) {
        val rowRe = FloatArray(size)
        val rowIm = FloatArray(size)
        // Rows
        for (y in 0 until size) {
            val off = y * size
            System.arraycopy(re, off, rowRe, 0, size)
            System.arraycopy(im, off, rowIm, 0, size)
            fft1D(rowRe, rowIm, size, inverse)
            System.arraycopy(rowRe, 0, re, off, size)
            System.arraycopy(rowIm, 0, im, off, size)
        }
        // Columns
        for (x in 0 until size) {
            for (y in 0 until size) {
                val idx = y * size + x
                rowRe[y] = re[idx]
                rowIm[y] = im[idx]
            }
            fft1D(rowRe, rowIm, size, inverse)
            for (y in 0 until size) {
                val idx = y * size + x
                re[idx] = rowRe[y]
                im[idx] = rowIm[y]
            }
        }
    }

    private fun fft1D(re: FloatArray, im: FloatArray, n: Int, inverse: Boolean) {
        var j = 0
        for (i in 1 until n) {
            var bit = n ushr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit ushr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }

        val sign = if (inverse) 1.0 else -1.0
        var len = 2
        while (len <= n) {
            val ang = sign * 2.0 * PI / len
            val wLenRe = cos(ang).toFloat()
            val wLenIm = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var wRe = 1f
                var wIm = 0f
                val half = len ushr 1
                for (k in 0 until half) {
                    val idx1 = i + k
                    val idx2 = idx1 + half
                    val uRe = re[idx1]
                    val uIm = im[idx1]
                    val vRe = re[idx2] * wRe - im[idx2] * wIm
                    val vIm = re[idx2] * wIm + im[idx2] * wRe
                    re[idx1] = uRe + vRe
                    im[idx1] = uIm + vIm
                    re[idx2] = uRe - vRe
                    im[idx2] = uIm - vIm

                    val nextWRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }

        if (inverse) {
            val invN = 1f / n
            for (i in 0 until n) {
                re[i] *= invN
                im[i] *= invN
            }
        }
    }

    private fun computeOverlapZncc(
        a: FloatArray,
        b: FloatArray,
        w: Int,
        h: Int,
        dx: Int,
        dy: Int
    ): Float {
        val xStart = max(0, dx)
        val xEnd = min(w, w + dx)
        val yStart = max(0, dy)
        val yEnd = min(h, h + dy)
        val ovW = xEnd - xStart
        val ovH = yEnd - yStart
        if (ovW < (w * 0.18f) || ovH < (h * 0.55f)) return -1f

        val step = 2
        var count = 0
        var sumA = 0.0
        var sumB = 0.0
        var y = yStart + 2
        while (y < yEnd - 2) {
            val ayRow = y * w
            val byRow = (y - dy) * w
            var x = xStart + 2
            while (x < xEnd - 2) {
                val va = a[ayRow + x]
                val vb = b[byRow + (x - dx)]
                sumA += va
                sumB += vb
                count++
                x += step
            }
            y += step
        }
        if (count < 24) return -1f
        val meanA = (sumA / count).toFloat()
        val meanB = (sumB / count).toFloat()

        var num = 0.0
        var denA = 0.0
        var denB = 0.0
        y = yStart + 2
        while (y < yEnd - 2) {
            val ayRow = y * w
            val byRow = (y - dy) * w
            var x = xStart + 2
            while (x < xEnd - 2) {
                val da = a[ayRow + x] - meanA
                val db = b[byRow + (x - dx)] - meanB
                num += da * db
                denA += da * da
                denB += db * db
                x += step
            }
            y += step
        }
        val denom = sqrt(denA * denB)
        return if (denom < 1e-5) -1f else (num / denom).toFloat()
    }

    private fun computeFullResBlockZncc(
        prev: WarpedFrame,
        curr: WarpedFrame,
        dx: Int,
        dy: Int
    ): Float {
        val w = prev.width
        val h = prev.height
        val xStart = max(4, dx + 4)
        val xEnd = min(w - 4, w + dx - 4)
        val yStart = max(8, dy + 8)
        val yEnd = min(h - 8, h + dy - 8)
        if (xEnd - xStart < 24 || yEnd - yStart < 24) return -1f

        val stepX = max(4, (xEnd - xStart) / 28)
        val stepY = max(4, (yEnd - yStart) / 28)

        var count = 0
        var sumA = 0.0
        var sumB = 0.0
        val prevPx = prev.pixels
        val currPx = curr.pixels

        var y = yStart
        while (y < yEnd) {
            val ayRow = y * w
            val byRow = (y - dy) * w
            var x = xStart
            while (x < xEnd) {
                val ca = prevPx[ayRow + x]
                val cb = currPx[byRow + (x - dx)]
                if ((ca ushr 24) > 0 && (cb ushr 24) > 0) {
                    val la = 0.299f * ((ca ushr 16) and 0xFF) + 0.587f * ((ca ushr 8) and 0xFF) + 0.114f * (ca and 0xFF)
                    val lb = 0.299f * ((cb ushr 16) and 0xFF) + 0.587f * ((cb ushr 8) and 0xFF) + 0.114f * (cb and 0xFF)
                    sumA += la
                    sumB += lb
                    count++
                }
                x += stepX
            }
            y += stepY
        }
        if (count < 32) return -1f
        val meanA = sumA / count
        val meanB = sumB / count

        var num = 0.0
        var denA = 0.0
        var denB = 0.0
        y = yStart
        while (y < yEnd) {
            val ayRow = y * w
            val byRow = (y - dy) * w
            var x = xStart
            while (x < xEnd) {
                val ca = prevPx[ayRow + x]
                val cb = currPx[byRow + (x - dx)]
                if ((ca ushr 24) > 0 && (cb ushr 24) > 0) {
                    val la = 0.299 * ((ca ushr 16) and 0xFF) + 0.587 * ((ca ushr 8) and 0xFF) + 0.114 * (ca and 0xFF) - meanA
                    val lb = 0.299 * ((cb ushr 16) and 0xFF) + 0.587 * ((cb ushr 8) and 0xFF) + 0.114 * (cb and 0xFF) - meanB
                    num += la * lb
                    denA += la * la
                    denB += lb * lb
                }
                x += stepX
            }
            y += stepY
        }
        val denom = sqrt(denA * denB)
        return if (denom < 1e-4) -1f else (num / denom).toFloat()
    }

    /**
     * Computes pairwise overlap color ratios `(R, G, B)` and centers log-gains so
     * brightness & white balance match smoothly across all frames without drifting.
     */
    private fun equalizeExposures(placed: List<PlacedFrame>) {
        if (placed.size < 2) return
        val logGainsR = DoubleArray(placed.size)
        val logGainsG = DoubleArray(placed.size)
        val logGainsB = DoubleArray(placed.size)

        for (i in 1 until placed.size) {
            val a = placed[i - 1]
            val b = placed[i]
            val ovLeft = max(a.x, b.x)
            val ovRight = min(a.x + a.warped.width, b.x + b.warped.width)
            val ovTop = max(a.y, b.y)
            val ovBottom = min(a.y + a.warped.height, b.y + b.warped.height)

            if (ovRight - ovLeft < 8 || ovBottom - ovTop < 8) {
                logGainsR[i] = logGainsR[i - 1]
                logGainsG[i] = logGainsG[i - 1]
                logGainsB[i] = logGainsB[i - 1]
                continue
            }

            var sumAr = 0.0; var sumAg = 0.0; var sumAb = 0.0
            var sumBr = 0.0; var sumBg = 0.0; var sumBb = 0.0
            var count = 0
            val step = 3

            var gy = ovTop
            while (gy < ovBottom) {
                val ay = gy - a.y
                val by = gy - b.y
                val aRow = ay * a.warped.width
                val bRow = by * b.warped.width
                var gx = ovLeft
                while (gx < ovRight) {
                    val ca = a.warped.pixels[aRow + (gx - a.x)]
                    val cb = b.warped.pixels[bRow + (gx - b.x)]
                    if ((ca ushr 24) > 0 && (cb ushr 24) > 0) {
                        sumAr += (ca ushr 16) and 0xFF
                        sumAg += (ca ushr 8) and 0xFF
                        sumAb += ca and 0xFF
                        sumBr += (cb ushr 16) and 0xFF
                        sumBg += (cb ushr 8) and 0xFF
                        sumBb += cb and 0xFF
                        count++
                    }
                    gx += step
                }
                gy += step
            }

            if (count >= 32 && sumBr > 1.0 && sumBg > 1.0 && sumBb > 1.0) {
                val rRatio = (sumAr / sumBr).coerceIn(0.75, 1.33)
                val gRatio = (sumAg / sumBg).coerceIn(0.75, 1.33)
                val bRatio = (sumAb / sumBb).coerceIn(0.75, 1.33)
                logGainsR[i] = (logGainsR[i - 1] + ln(rRatio)).coerceIn(-0.45, 0.45)
                logGainsG[i] = (logGainsG[i - 1] + ln(gRatio)).coerceIn(-0.45, 0.45)
                logGainsB[i] = (logGainsB[i - 1] + ln(bRatio)).coerceIn(-0.45, 0.45)
            } else {
                logGainsR[i] = logGainsR[i - 1]
                logGainsG[i] = logGainsG[i - 1]
                logGainsB[i] = logGainsB[i - 1]
            }
        }

        // Center log-gains around 0 so median exposure matches the scene
        val meanLogR = logGainsR.average()
        val meanLogG = logGainsG.average()
        val meanLogB = logGainsB.average()
        for (i in placed.indices) {
            placed[i].gainR = kotlin.math.exp(logGainsR[i] - meanLogR).toFloat().coerceIn(0.72f, 1.38f)
            placed[i].gainG = kotlin.math.exp(logGainsG[i] - meanLogG).toFloat().coerceIn(0.72f, 1.38f)
            placed[i].gainB = kotlin.math.exp(logGainsB[i] - meanLogB).toFloat().coerceIn(0.72f, 1.38f)
        }
    }

    private fun blendAndCrop(
        placed: List<PlacedFrame>,
        fallbackStepPx: Int
    ): Bitmap? {
        val minX = placed.minOf { it.x }
        val maxX = placed.maxOf { it.x + it.warped.width }
        val minY = placed.minOf { it.y }
        val maxY = placed.maxOf { it.y + it.warped.height }

        val rawCanvasW = (maxX - minX).coerceAtLeast(1)
        val rawCanvasH = (maxY - minY).coerceAtLeast(1)
        // Guard memory against runaway width/height
        val downscale = if (rawCanvasW > 6144) 6144f / rawCanvasW.toFloat() else 1f
        val canvasW = if (rawCanvasW > 6144) 6144 else rawCanvasW
        val canvasH = (rawCanvasH * downscale).roundToInt().coerceAtLeast(1)

        val totalPixels = canvasW * canvasH
        val accR = FloatArray(totalPixels)
        val accG = FloatArray(totalPixels)
        val accB = FloatArray(totalPixels)
        val accW = FloatArray(totalPixels)

        placed.forEach { p ->
            val wf = p.warped
            val fw = wf.width
            val fh = wf.height
            val px = wf.pixels
            val gainR = p.gainR
            val gainG = p.gainG
            val gainB = p.gainB

            // Feather distance across horizontal overlap (~42% of frame width) + vertical curved edge (12px)
            val featherX = (fw * 0.42f).coerceAtLeast(fallbackStepPx * 0.8f).coerceAtLeast(24f)
            val featherY = 12f
            val hasNeighborLeft = placed.any { other ->
                other !== p && other.x < p.x && (other.x + other.warped.width) > p.x
            }
            val hasNeighborRight = placed.any { other ->
                other !== p && (other.x + other.warped.width) > (p.x + fw) && other.x < (p.x + fw)
            }

            for (ly in 0 until fh) {
                val gx = p.x - minX
                val gy = p.y - minY
                val outY = ((gy + ly) * downscale).roundToInt()
                if (outY !in 0 until canvasH) continue

                val rowOff = ly * fw
                val outRowOff = outY * canvasW
                val leftEdge = wf.validLeft[ly]
                val rightEdge = wf.validRight[ly]
                if (leftEdge > rightEdge) continue

                for (lx in leftEdge..rightEdge) {
                    val c = px[rowOff + lx]
                    if ((c ushr 24) == 0) continue

                    val outX = ((gx + lx) * downscale).roundToInt()
                    if (outX !in 0 until canvasW) continue

                    val topEdge = wf.validTop[lx]
                    val bottomEdge = wf.validBottom[lx]

                    // Distance to horizontal edges (outermost ends stay full weight regardless of sweep direction)
                    val distLeft = if (!hasNeighborLeft) featherX else (lx - leftEdge).toFloat()
                    val distRight = if (!hasNeighborRight) featherX else (rightEdge - lx).toFloat()
                    val distX = min(distLeft, distRight)
                    val tx = (distX / featherX).coerceIn(0.02f, 1f)

                    val distY = min(ly - topEdge, bottomEdge - ly).toFloat()
                    val ty = (distY / featherY).coerceIn(0.05f, 1f)

                    // Raised cosine weight (C1 smooth transition at seam boundaries)
                    val wx = 0.5f * (1f - cos((PI * tx).toFloat()))
                    val wy = 0.5f * (1f - cos((PI * ty).toFloat()))
                    val w = (wx * wy).coerceAtLeast(1e-4f)

                    val r = (((c ushr 16) and 0xFF) * gainR).coerceIn(0f, 255f)
                    val g = (((c ushr 8) and 0xFF) * gainG).coerceIn(0f, 255f)
                    val b = ((c and 0xFF) * gainB).coerceIn(0f, 255f)

                    val outIdx = outRowOff + outX
                    accR[outIdx] += r * w
                    accG[outIdx] += g * w
                    accB[outIdx] += b * w
                    accW[outIdx] += w
                }
            }
        }

        // Determine clean crop rectangle where coverage is high to trim curved black triangles & vertical drift
        var cropLeft = 0
        while (cropLeft < canvasW - 1 && columnCoverageRatio(accW, canvasW, canvasH, cropLeft) < 0.35f) {
            cropLeft++
        }
        var cropRight = canvasW - 1
        while (cropRight > cropLeft && columnCoverageRatio(accW, canvasW, canvasH, cropRight) < 0.35f) {
            cropRight--
        }

        val spanW = (cropRight - cropLeft + 1).coerceAtLeast(1)
        var cropTop = 0
        while (cropTop < canvasH / 2 && rowCoverageRatio(accW, canvasW, cropLeft, cropRight, cropTop) < 0.90f) {
            cropTop++
        }
        var cropBottom = canvasH - 1
        while (cropBottom > cropTop + 16 && rowCoverageRatio(accW, canvasW, cropLeft, cropRight, cropBottom) < 0.90f) {
            cropBottom--
        }

        if (cropBottom - cropTop < canvasH * 0.45f) {
            cropTop = 0
            cropBottom = canvasH - 1
        }

        val outW = spanW.coerceAtLeast(1)
        val outH = (cropBottom - cropTop + 1).coerceAtLeast(1)
        val finalPixels = IntArray(outW * outH)

        for (y in 0 until outH) {
            val srcRow = (y + cropTop) * canvasW
            val dstRow = y * outW
            for (x in 0 until outW) {
                val srcIdx = srcRow + cropLeft + x
                val wSum = accW[srcIdx]
                if (wSum > 1e-5f) {
                    val r = (accR[srcIdx] / wSum).roundToInt().coerceIn(0, 255)
                    val g = (accG[srcIdx] / wSum).roundToInt().coerceIn(0, 255)
                    val b = (accB[srcIdx] / wSum).roundToInt().coerceIn(0, 255)
                    finalPixels[dstRow + x] = Color.rgb(r, g, b)
                } else {
                    finalPixels[dstRow + x] = Color.BLACK
                }
            }
        }

        return Bitmap.createBitmap(finalPixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    private fun columnCoverageRatio(accW: FloatArray, width: Int, height: Int, col: Int): Float {
        var covered = 0
        var total = 0
        var y = 0
        while (y < height) {
            if (accW[y * width + col] > 1e-5f) covered++
            total++
            y += 2
        }
        return if (total == 0) 0f else covered.toFloat() / total.toFloat()
    }

    private fun rowCoverageRatio(
        accW: FloatArray,
        width: Int,
        left: Int,
        right: Int,
        row: Int
    ): Float {
        var covered = 0
        var total = 0
        val rowOff = row * width
        var x = left
        while (x <= right) {
            if (accW[rowOff + x] > 1e-5f) covered++
            total++
            x += 4
        }
        return if (total == 0) 0f else covered.toFloat() / total.toFloat()
    }
}
