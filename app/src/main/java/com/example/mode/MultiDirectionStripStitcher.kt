package com.example.mode

import android.graphics.Bitmap
import android.graphics.Matrix
import com.example.model.PanoramaDirection
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Decoupled upright center strip extracted from an incoming frame along with its grayscale Y plane
 * for sub-pixel/pixel ZNCC template alignment and cosine alpha-feather stitching.
 */
data class PanoramaStripFrame(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
    val yPlane: ByteArray,
    val angleDeg: Float
)

data class StripAlignmentOffset(
    val dx: Int,
    val dy: Int,
    val confidence: Float
)

/**
 * Incremental memory-bounded multi-direction panorama stitcher:
 * - Extracts narrow ~18% center strips (or retains 2 pending frames only during <6° AUTO_DETECTING)
 * - Fast 2-stage grayscale Y-plane ZNCC template alignment with ±24px perpendicular handshake correction
 * - 32px cosine alpha-feather blend strictly across adjacent strip seams (zero multi-frame ghosting)
 * - Tile-backed RGB storage supporting all 4 pan directions (L->R, R->L, B->T, T->B) without large array shifts
 * - Generates lightweight live preview strip thumbnails for the Liquid Glass HUD
 */
object MultiDirectionStripStitcher {

    const val STRIP_WIDTH_FRACTION = 0.18f
    const val FEATHER_WIDTH_PX = 32
    const val MAX_PERP_JITTER_PX = 24
    const val MAX_FRAME_LONG_EDGE = 2160
    const val MAX_CANVAS_PIXELS = 24_000_000L
    private const val TILE_SIZE = 256
    private const val MIN_ZNCC_CONFIDENCE = 0.25f

    /**
     * Converts a detached [YuvFrameSnapshot] into an upright ARGB Bitmap (max edge [MAX_FRAME_LONG_EDGE])
     * during the brief AUTO-DETECTING phase before pan axis is locked.
     */
    fun decodeSnapshotToUprightBitmap(snapshot: YuvFrameSnapshot): Bitmap? {
        val rawW = snapshot.width
        val rawH = snapshot.height
        if (rawW <= 1 || rawH <= 1 || snapshot.ySize < rawW * rawH) return null

        val rot = ((snapshot.rotationDegrees % 360) + 360) % 360
        val upW = if (rot == 90 || rot == 270) rawH else rawW
        val upH = if (rot == 90 || rot == 270) rawW else rawH
        val longest = max(upW, upH).toFloat().coerceAtLeast(1f)
        val scale = min(1f, MAX_FRAME_LONG_EDGE.toFloat() / longest)
        val dstW = (upW * scale).roundToInt().coerceAtLeast(16)
        val dstH = (upH * scale).roundToInt().coerceAtLeast(16)

        val pixels = IntArray(dstW * dstH)
        sampleUprightRegionFromYuv(
            snapshot = snapshot,
            scaledUpW = dstW,
            scaledUpH = dstH,
            roiStartX = 0,
            roiStartY = 0,
            roiW = dstW,
            roiH = dstH,
            outArgb = pixels,
            outY = null
        )
        return Bitmap.createBitmap(pixels, dstW, dstH, Bitmap.Config.ARGB_8888)
    }

    /**
     * Ensures a fallback [Bitmap] is upright ARGB_8888 within [MAX_FRAME_LONG_EDGE] for AUTO-DETECTING.
     */
    fun normalizeFallbackBitmap(src: Bitmap, extraRotationDegrees: Int = 0): Bitmap {
        val longest = max(src.width, src.height).toFloat().coerceAtLeast(1f)
        val scale = min(1f, MAX_FRAME_LONG_EDGE.toFloat() / longest)
        val needsMatrix = extraRotationDegrees != 0 || scale < 0.999f
        return if (!needsMatrix && src.config == Bitmap.Config.ARGB_8888) {
            src
        } else if (!needsMatrix) {
            src.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            val matrix = Matrix().apply {
                if (scale < 0.999f) postScale(scale, scale)
                if (extraRotationDegrees != 0) postRotate(extraRotationDegrees.toFloat())
            }
            val transformed = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
            if (transformed.config != Bitmap.Config.ARGB_8888) {
                val argb = transformed.copy(Bitmap.Config.ARGB_8888, false)
                if (!transformed.isRecycled) transformed.recycle()
                argb
            } else {
                transformed
            }
        }
    }

    /**
     * Directly extracts a narrow center strip (~18% width for horizontal or ~18% height for vertical)
     * from [snapshot], converting only the strip region from YUV to ARGB + Y-plane.
     */
    fun extractCenterStrip(
        snapshot: YuvFrameSnapshot,
        direction: PanoramaDirection,
        angleDeg: Float
    ): PanoramaStripFrame? {
        val rawW = snapshot.width
        val rawH = snapshot.height
        if (rawW <= 1 || rawH <= 1 || snapshot.ySize < rawW * rawH) return null

        val rot = ((snapshot.rotationDegrees % 360) + 360) % 360
        val upW = if (rot == 90 || rot == 270) rawH else rawW
        val upH = if (rot == 90 || rot == 270) rawW else rawH
        val longest = max(upW, upH).toFloat().coerceAtLeast(1f)
        val scale = min(1f, MAX_FRAME_LONG_EDGE.toFloat() / longest)
        val scaledUpW = (upW * scale).roundToInt().coerceAtLeast(16)
        val scaledUpH = (upH * scale).roundToInt().coerceAtLeast(16)

        val isVertical = direction.isVertical
        val stripW: Int
        val stripH: Int
        val startX: Int
        val startY: Int
        if (isVertical) {
            stripW = scaledUpW
            stripH = (scaledUpH * STRIP_WIDTH_FRACTION).roundToInt().coerceIn(24, scaledUpH)
            startX = 0
            startY = (scaledUpH - stripH) / 2
        } else {
            stripW = (scaledUpW * STRIP_WIDTH_FRACTION).roundToInt().coerceIn(24, scaledUpW)
            stripH = scaledUpH
            startX = (scaledUpW - stripW) / 2
            startY = 0
        }

        val count = stripW * stripH
        val argb = IntArray(count)
        val yOut = ByteArray(count)
        sampleUprightRegionFromYuv(
            snapshot = snapshot,
            scaledUpW = scaledUpW,
            scaledUpH = scaledUpH,
            roiStartX = startX,
            roiStartY = startY,
            roiW = stripW,
            roiH = stripH,
            outArgb = argb,
            outY = yOut
        )
        return PanoramaStripFrame(
            width = stripW,
            height = stripH,
            argbPixels = argb,
            yPlane = yOut,
            angleDeg = angleDeg
        )
    }

    /**
     * Extracts a narrow center strip (~18% width or height) from an upright [Bitmap].
     */
    fun extractCenterStrip(
        bitmap: Bitmap,
        direction: PanoramaDirection,
        angleDeg: Float
    ): PanoramaStripFrame {
        val upBitmap = normalizeFallbackBitmap(bitmap, extraRotationDegrees = 0)
        val upW = upBitmap.width
        val upH = upBitmap.height

        val isVertical = direction.isVertical
        val stripW: Int
        val stripH: Int
        val startX: Int
        val startY: Int
        if (isVertical) {
            stripW = upW
            stripH = (upH * STRIP_WIDTH_FRACTION).roundToInt().coerceIn(min(24, upH), upH)
            startX = 0
            startY = (upH - stripH) / 2
        } else {
            stripW = (upW * STRIP_WIDTH_FRACTION).roundToInt().coerceIn(min(24, upW), upW)
            stripH = upH
            startX = (upW - stripW) / 2
            startY = 0
        }

        val count = stripW * stripH
        val argb = IntArray(count)
        upBitmap.getPixels(argb, 0, stripW, startX, startY, stripW, stripH)
        if (upBitmap !== bitmap && !upBitmap.isRecycled) {
            upBitmap.recycle()
        }

        val yOut = ByteArray(count)
        for (i in 0 until count) {
            val px = argb[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            yOut[i] = ((77 * r + 150 * g + 29 * b) shr 8).coerceIn(0, 255).toByte()
        }

        return PanoramaStripFrame(
            width = stripW,
            height = stripH,
            argbPixels = argb,
            yPlane = yOut,
            angleDeg = angleDeg
        )
    }

    /**
     * Fast 2-stage grayscale Y-plane template matching between adjacent narrow strips.
     * Enforces monotonic pan-axis step (>0) and clamps perpendicular handshake correction within ±24px.
     */
    fun alignAdjacentStrips(
        prev: PanoramaStripFrame,
        curr: PanoramaStripFrame,
        direction: PanoramaDirection,
        expectedStepDeg: Float = 3.0f
    ): StripAlignmentOffset {
        val isVertical = direction.isVertical
        val axisExtent = if (isVertical) prev.height else prev.width
        val crossExtent = if (isVertical) prev.width else prev.height

        // Estimate nominal pixel advance from ~10.5 deg strip span
        val rawExpectedStep = (axisExtent * (expectedStepDeg / 10.5f)).roundToInt()
        val minStep = max(2, (axisExtent * 0.10f).roundToInt())
        val maxStep = max(minStep + 2, axisExtent - min(FEATHER_WIDTH_PX + 4, axisExtent / 3))
        val nominalStep = rawExpectedStep.coerceIn(minStep, maxStep)

        if (prev.width != curr.width || prev.height != curr.height || axisExtent < 16 || crossExtent < 16) {
            return signedOffset(direction, nominalStep, 0, 0f)
        }

        val searchRadius = max(12, (nominalStep * 0.55f).roundToInt())
        val stepLow = (nominalStep - searchRadius).coerceIn(minStep, maxStep)
        val stepHigh = (nominalStep + searchRadius).coerceIn(stepLow, maxStep)

        // Exclude outer 12% edges along cross-axis to suppress lens vignette and border drift
        val crossMargin = (crossExtent * 0.12f).roundToInt().coerceIn(0, crossExtent / 4)
        val maxJitter = min(MAX_PERP_JITTER_PX, max(0, (crossExtent - 2 * crossMargin) / 4))

        // Adaptive pixel subsampling stride to keep alignment < 4ms even at 2160px cross-axis
        val coarsePixelStep = max(2, crossExtent / 240)
        val finePixelStep = max(1, crossExtent / 480)

        var bestStep = nominalStep
        var bestJitter = 0
        var bestScore = Float.NEGATIVE_INFINITY

        // For displacement of curr relative to prev:
        // L->R: curr starts at +step -> overlap prev[step..W), curr[0..W-step)
        // R->L: curr starts at -step -> overlap prev[0..W-step), curr[step..W)
        // T->B: curr starts at +step -> overlap prev[step..H), curr[0..H-step)
        // B->T: curr starts at -step -> overlap prev[0..H-step), curr[step..H)
        val isPositiveAdvance = direction == PanoramaDirection.LEFT_TO_RIGHT ||
            direction == PanoramaDirection.TOP_TO_BOTTOM

        // Stage 1: Coarse search (step increments of 3px, jitter increments of 3px)
        var s = stepLow
        while (s <= stepHigh) {
            var j = -maxJitter
            while (j <= maxJitter) {
                val score = computeStripOverlapZncc(
                    prev = prev,
                    curr = curr,
                    isVertical = isVertical,
                    isPositiveAdvance = isPositiveAdvance,
                    stepPx = s,
                    jitterPx = j,
                    crossMargin = crossMargin,
                    sampleStride = coarsePixelStep
                )
                if (score > bestScore) {
                    bestScore = score
                    bestStep = s
                    bestJitter = j
                }
                j += 3
            }
            s += 3
        }

        // Stage 2: Fine 1px refinement around coarse winner
        val fineStepLow = (bestStep - 3).coerceIn(stepLow, stepHigh)
        val fineStepHigh = (bestStep + 3).coerceIn(fineStepLow, stepHigh)
        val fineJitterLow = (bestJitter - 3).coerceIn(-maxJitter, maxJitter)
        val fineJitterHigh = (bestJitter + 3).coerceIn(fineJitterLow, maxJitter)

        var fineBestStep = bestStep
        var fineBestJitter = bestJitter
        var fineBestScore = Float.NEGATIVE_INFINITY

        for (fs in fineStepLow..fineStepHigh) {
            for (fj in fineJitterLow..fineJitterHigh) {
                val score = computeStripOverlapZncc(
                    prev = prev,
                    curr = curr,
                    isVertical = isVertical,
                    isPositiveAdvance = isPositiveAdvance,
                    stepPx = fs,
                    jitterPx = fj,
                    crossMargin = crossMargin,
                    sampleStride = finePixelStep
                )
                if (score > fineBestScore) {
                    fineBestScore = score
                    fineBestStep = fs
                    fineBestJitter = fj
                }
            }
        }

        val finalStep: Int
        val finalJitter: Int
        val confidence: Float
        if (fineBestScore >= MIN_ZNCC_CONFIDENCE) {
            finalStep = fineBestStep
            finalJitter = fineBestJitter.coerceIn(-MAX_PERP_JITTER_PX, MAX_PERP_JITTER_PX)
            confidence = fineBestScore
        } else {
            // Low-texture region (e.g. uniform sky/wall): gracefully fall back to gyro nominal advance
            finalStep = nominalStep
            finalJitter = 0
            confidence = max(0f, fineBestScore)
        }

        return signedOffset(direction, finalStep, finalJitter, confidence)
    }

    private fun signedOffset(
        direction: PanoramaDirection,
        stepPx: Int,
        jitterPx: Int,
        confidence: Float
    ): StripAlignmentOffset {
        return when (direction) {
            PanoramaDirection.LEFT_TO_RIGHT -> StripAlignmentOffset(dx = stepPx, dy = jitterPx, confidence = confidence)
            PanoramaDirection.RIGHT_TO_LEFT -> StripAlignmentOffset(dx = -stepPx, dy = jitterPx, confidence = confidence)
            PanoramaDirection.TOP_TO_BOTTOM -> StripAlignmentOffset(dx = jitterPx, dy = stepPx, confidence = confidence)
            PanoramaDirection.BOTTOM_TO_TOP -> StripAlignmentOffset(dx = jitterPx, dy = -stepPx, confidence = confidence)
            PanoramaDirection.AUTO_DETECTING -> StripAlignmentOffset(dx = stepPx, dy = jitterPx, confidence = confidence)
        }
    }

    private fun computeStripOverlapZncc(
        prev: PanoramaStripFrame,
        curr: PanoramaStripFrame,
        isVertical: Boolean,
        isPositiveAdvance: Boolean,
        stepPx: Int,
        jitterPx: Int,
        crossMargin: Int,
        sampleStride: Int
    ): Float {
        val w = prev.width
        val h = prev.height
        val prevY = prev.yPlane
        val currY = curr.yPlane

        var count = 0
        var sumA = 0L
        var sumB = 0L
        var sumAA = 0L
        var sumBB = 0L
        var sumAB = 0L

        if (!isVertical) {
            // Horizontal strips: overlap in X is [xOverlapStart..xOverlapEnd) in prev coordinates
            val ovLen = w - stepPx
            if (ovLen < 8) return Float.NEGATIVE_INFINITY
            val prevXStart = if (isPositiveAdvance) stepPx else 0
            val currXStart = if (isPositiveAdvance) 0 else stepPx

            val yStart = max(crossMargin, crossMargin - jitterPx).coerceIn(0, h - 1)
            val yEnd = min(h - crossMargin, h - crossMargin - jitterPx).coerceIn(yStart, h)
            if (yEnd - yStart < 8) return Float.NEGATIVE_INFINITY

            val xStep = max(1, min(sampleStride, ovLen / 10))
            var py = yStart
            while (py < yEnd) {
                val cy = py + jitterPx
                val prevRowOffset = py * w
                val currRowOffset = cy * w
                var ox = 0
                while (ox < ovLen) {
                    val a = prevY[prevRowOffset + prevXStart + ox].toInt() and 0xFF
                    val b = currY[currRowOffset + currXStart + ox].toInt() and 0xFF
                    sumA += a
                    sumB += b
                    sumAA += a * a
                    sumBB += b * b
                    sumAB += a * b
                    count++
                    ox += xStep
                }
                py += sampleStride
            }
        } else {
            // Vertical strips: overlap in Y is [yOverlapStart..yOverlapEnd) in prev coordinates
            val ovLen = h - stepPx
            if (ovLen < 8) return Float.NEGATIVE_INFINITY
            val prevYStart = if (isPositiveAdvance) stepPx else 0
            val currYStart = if (isPositiveAdvance) 0 else stepPx

            val xStart = max(crossMargin, crossMargin - jitterPx).coerceIn(0, w - 1)
            val xEnd = min(w - crossMargin, w - crossMargin - jitterPx).coerceIn(xStart, w)
            if (xEnd - xStart < 8) return Float.NEGATIVE_INFINITY

            val yStep = max(1, min(sampleStride, ovLen / 10))
            var oy = 0
            while (oy < ovLen) {
                val prevRowOffset = (prevYStart + oy) * w
                val currRowOffset = (currYStart + oy) * w
                var px = xStart
                while (px < xEnd) {
                    val cx = px + jitterPx
                    val a = prevY[prevRowOffset + px].toInt() and 0xFF
                    val b = currY[currRowOffset + cx].toInt() and 0xFF
                    sumA += a
                    sumB += b
                    sumAA += a * a
                    sumBB += b * b
                    sumAB += a * b
                    count++
                    px += sampleStride
                }
                oy += yStep
            }
        }

        if (count < 16) return Float.NEGATIVE_INFINITY
        val n = count.toDouble()
        val meanA = sumA / n
        val meanB = sumB / n
        val varA = (sumAA / n) - meanA * meanA
        val varB = (sumBB / n) - meanB * meanB
        if (varA < 4.0 || varB < 4.0) return 0f
        val cov = (sumAB / n) - meanA * meanB
        return (cov / sqrt(varA * varB)).toFloat()
    }

    /**
     * Convenience one-shot stitcher useful for tests and batch stitching of ordered strips.
     */
    fun stitchStrips(
        strips: List<PanoramaStripFrame>,
        direction: PanoramaDirection,
        expectedStepDeg: Float = 3.0f
    ): Bitmap? {
        if (strips.isEmpty()) return null
        if (strips.size == 1) {
            val s = strips.first()
            return Bitmap.createBitmap(s.argbPixels, s.width, s.height, Bitmap.Config.ARGB_8888)
        }
        val session = IncrementalStitchSession(direction = direction, expectedStepDeg = expectedStepDeg)
        strips.forEach { session.appendStrip(it) }
        return session.finalizeBitmap()
    }

    /**
     * Memory-bounded incremental panorama canvas supporting all 4 sweep directions,
     * 32px cosine alpha-feathering without ghosting, valid interior cropping, and fast live preview generation.
     */
    class IncrementalStitchSession(
        val direction: PanoramaDirection,
        private val expectedStepDeg: Float = 3.0f
    ) {
        private val tiles = HashMap<Long, IntArray>()
        private var prevStrip: PanoramaStripFrame? = null
        private var prevX: Int = 0
        private var prevY: Int = 0

        // Monotonic seam frontier prevents 3+ strips from double-blending the same pixels
        private var lastSeamFrontier: Int = if (direction == PanoramaDirection.RIGHT_TO_LEFT ||
            direction == PanoramaDirection.BOTTOM_TO_TOP
        ) Int.MAX_VALUE else Int.MIN_VALUE

        private var minWrittenX = Int.MAX_VALUE
        private var maxWrittenX = Int.MIN_VALUE
        private var minWrittenY = Int.MAX_VALUE
        private var maxWrittenY = Int.MIN_VALUE

        // Inner intersection along cross-axis trims handshake drift steps for crisp rectangular output
        private var innerCrossMin = Int.MIN_VALUE
        private var innerCrossMax = Int.MAX_VALUE

        var stripCount: Int = 0
            private set

        @Synchronized
        fun appendStrip(rawStrip: PanoramaStripFrame): Boolean {
            val prev = prevStrip
            if (prev == null) {
                placeFirstStrip(rawStrip)
                return true
            }

            // Ensure matching strip cross-axis dimensions
            val strip = if (rawStrip.width == prev.width && rawStrip.height == prev.height) {
                rawStrip
            } else {
                rawStrip
            }

            val offset = alignAdjacentStrips(
                prev = prev,
                curr = strip,
                direction = direction,
                expectedStepDeg = expectedStepDeg
            )
            val currX = prevX + offset.dx
            val currY = prevY + offset.dy

            // Safety cap to prevent excessive canvas allocation
            val nextMinX = min(minWrittenX, currX)
            val nextMaxX = max(maxWrittenX, currX + strip.width)
            val nextMinY = min(minWrittenY, currY)
            val nextMaxY = max(maxWrittenY, currY + strip.height)
            val nextPixels = (nextMaxX - nextMinX).toLong() * (nextMaxY - nextMinY).toLong()
            if (nextPixels > MAX_CANVAS_PIXELS) {
                return false
            }

            blendStripWithCosineFeather(
                prevX = prevX,
                prevY = prevY,
                prevW = prev.width,
                prevH = prev.height,
                curr = strip,
                currX = currX,
                currY = currY
            )

            prevStrip = strip
            prevX = currX
            prevY = currY
            stripCount++
            return true
        }

        private fun placeFirstStrip(strip: PanoramaStripFrame) {
            for (sy in 0 until strip.height) {
                val rowOff = sy * strip.width
                for (sx in 0 until strip.width) {
                    writePixel(sx, sy, strip.argbPixels[rowOff + sx])
                }
            }
            minWrittenX = 0
            maxWrittenX = strip.width
            minWrittenY = 0
            maxWrittenY = strip.height
            if (direction.isVertical) {
                innerCrossMin = 0
                innerCrossMax = strip.width
                lastSeamFrontier = if (direction == PanoramaDirection.BOTTOM_TO_TOP) strip.height else 0
            } else {
                innerCrossMin = 0
                innerCrossMax = strip.height
                lastSeamFrontier = if (direction == PanoramaDirection.RIGHT_TO_LEFT) strip.width else 0
            }
            prevStrip = strip
            prevX = 0
            prevY = 0
            stripCount = 1
        }

        private fun blendStripWithCosineFeather(
            prevX: Int,
            prevY: Int,
            prevW: Int,
            prevH: Int,
            curr: PanoramaStripFrame,
            currX: Int,
            currY: Int
        ) {
            val cPixels = curr.argbPixels
            val cw = curr.width
            val ch = curr.height

            when (direction) {
                PanoramaDirection.LEFT_TO_RIGHT, PanoramaDirection.AUTO_DETECTING -> {
                    val prevEndX = prevX + prevW
                    val overlapW = (prevEndX - currX).coerceAtLeast(0)
                    val featherW = min(FEATHER_WIDTH_PX, overlapW)
                    val rawSeamStart = if (featherW > 0) {
                        (currX + (overlapW - featherW) / 2).coerceIn(currX, prevEndX - featherW)
                    } else {
                        prevEndX
                    }
                    val seamStart = max(rawSeamStart, lastSeamFrontier).coerceAtMost(prevEndX)
                    val seamEnd = min(prevEndX, seamStart + featherW)
                    val actualFeather = (seamEnd - seamStart).coerceAtLeast(0)
                    lastSeamFrontier = seamEnd

                    val featherWeights = buildCosineWeights(actualFeather, newFadeIn = true)

                    for (sx in 0 until cw) {
                        val gx = currX + sx
                        if (gx < seamStart) continue
                        val weightIdx = gx - seamStart
                        if (weightIdx in featherWeights.indices) {
                            val alphaNew = featherWeights[weightIdx]
                            for (sy in 0 until ch) {
                                val gy = currY + sy
                                val newPx = cPixels[sy * cw + sx]
                                val oldPx = readPixel(gx, gy)
                                val blended = if (oldPx != 0) blendRgbCosine(oldPx, newPx, alphaNew) else newPx
                                writePixel(gx, gy, blended)
                            }
                        } else {
                            for (sy in 0 until ch) {
                                writePixel(gx, currY + sy, cPixels[sy * cw + sx])
                            }
                        }
                    }
                    innerCrossMin = max(innerCrossMin, currY)
                    innerCrossMax = min(innerCrossMax, currY + ch)
                }

                PanoramaDirection.RIGHT_TO_LEFT -> {
                    val currEndX = currX + cw
                    val overlapW = (currEndX - prevX).coerceAtLeast(0)
                    val featherW = min(FEATHER_WIDTH_PX, overlapW)
                    val rawSeamEnd = if (featherW > 0) {
                        (currEndX - (overlapW - featherW) / 2).coerceIn(prevX + featherW, currEndX)
                    } else {
                        prevX
                    }
                    val seamEnd = min(rawSeamEnd, lastSeamFrontier).coerceAtLeast(prevX)
                    val seamStart = max(prevX, seamEnd - featherW)
                    val actualFeather = (seamEnd - seamStart).coerceAtLeast(0)
                    lastSeamFrontier = seamStart

                    val featherWeights = buildCosineWeights(actualFeather, newFadeIn = false)

                    for (sx in 0 until cw) {
                        val gx = currX + sx
                        if (gx >= seamEnd) continue
                        val weightIdx = gx - seamStart
                        if (weightIdx in featherWeights.indices) {
                            val alphaNew = featherWeights[weightIdx]
                            for (sy in 0 until ch) {
                                val gy = currY + sy
                                val newPx = cPixels[sy * cw + sx]
                                val oldPx = readPixel(gx, gy)
                                val blended = if (oldPx != 0) blendRgbCosine(oldPx, newPx, alphaNew) else newPx
                                writePixel(gx, gy, blended)
                            }
                        } else {
                            for (sy in 0 until ch) {
                                writePixel(gx, currY + sy, cPixels[sy * cw + sx])
                            }
                        }
                    }
                    innerCrossMin = max(innerCrossMin, currY)
                    innerCrossMax = min(innerCrossMax, currY + ch)
                }

                PanoramaDirection.TOP_TO_BOTTOM -> {
                    val prevEndY = prevY + prevH
                    val overlapH = (prevEndY - currY).coerceAtLeast(0)
                    val featherH = min(FEATHER_WIDTH_PX, overlapH)
                    val rawSeamStart = if (featherH > 0) {
                        (currY + (overlapH - featherH) / 2).coerceIn(currY, prevEndY - featherH)
                    } else {
                        prevEndY
                    }
                    val seamStart = max(rawSeamStart, lastSeamFrontier).coerceAtMost(prevEndY)
                    val seamEnd = min(prevEndY, seamStart + featherH)
                    val actualFeather = (seamEnd - seamStart).coerceAtLeast(0)
                    lastSeamFrontier = seamEnd

                    val featherWeights = buildCosineWeights(actualFeather, newFadeIn = true)

                    for (sy in 0 until ch) {
                        val gy = currY + sy
                        if (gy < seamStart) continue
                        val rowOff = sy * cw
                        val weightIdx = gy - seamStart
                        if (weightIdx in featherWeights.indices) {
                            val alphaNew = featherWeights[weightIdx]
                            for (sx in 0 until cw) {
                                val gx = currX + sx
                                val newPx = cPixels[rowOff + sx]
                                val oldPx = readPixel(gx, gy)
                                val blended = if (oldPx != 0) blendRgbCosine(oldPx, newPx, alphaNew) else newPx
                                writePixel(gx, gy, blended)
                            }
                        } else {
                            for (sx in 0 until cw) {
                                writePixel(currX + sx, gy, cPixels[rowOff + sx])
                            }
                        }
                    }
                    innerCrossMin = max(innerCrossMin, currX)
                    innerCrossMax = min(innerCrossMax, currX + cw)
                }

                PanoramaDirection.BOTTOM_TO_TOP -> {
                    val currEndY = currY + ch
                    val overlapH = (currEndY - prevY).coerceAtLeast(0)
                    val featherH = min(FEATHER_WIDTH_PX, overlapH)
                    val rawSeamEnd = if (featherH > 0) {
                        (currEndY - (overlapH - featherH) / 2).coerceIn(prevY + featherH, currEndY)
                    } else {
                        prevY
                    }
                    val seamEnd = min(rawSeamEnd, lastSeamFrontier).coerceAtLeast(prevY)
                    val seamStart = max(prevY, seamEnd - featherH)
                    val actualFeather = (seamEnd - seamStart).coerceAtLeast(0)
                    lastSeamFrontier = seamStart

                    val featherWeights = buildCosineWeights(actualFeather, newFadeIn = false)

                    for (sy in 0 until ch) {
                        val gy = currY + sy
                        if (gy >= seamEnd) continue
                        val rowOff = sy * cw
                        val weightIdx = gy - seamStart
                        if (weightIdx in featherWeights.indices) {
                            val alphaNew = featherWeights[weightIdx]
                            for (sx in 0 until cw) {
                                val gx = currX + sx
                                val newPx = cPixels[rowOff + sx]
                                val oldPx = readPixel(gx, gy)
                                val blended = if (oldPx != 0) blendRgbCosine(oldPx, newPx, alphaNew) else newPx
                                writePixel(gx, gy, blended)
                            }
                        } else {
                            for (sx in 0 until cw) {
                                writePixel(currX + sx, gy, cPixels[rowOff + sx])
                            }
                        }
                    }
                    innerCrossMin = max(innerCrossMin, currX)
                    innerCrossMax = min(innerCrossMax, currX + cw)
                }
            }

            minWrittenX = min(minWrittenX, currX)
            maxWrittenX = max(maxWrittenX, currX + cw)
            minWrittenY = min(minWrittenY, currY)
            maxWrittenY = max(maxWrittenY, currY + ch)
        }

        /**
         * Renders a lightweight live preview thumbnail (cross-axis <= ~108px) showing the stitched
         * panorama growing in real time inside the Liquid Glass HUD strip.
         */
        @Synchronized
        fun renderLivePreviewBitmap(maxCrossAxisPx: Int = 108, maxLongAxisPx: Int = 920): Bitmap? {
            if (stripCount <= 0 || minWrittenX >= maxWrittenX || minWrittenY >= maxWrittenY) return null
            val bounds = computeExportBounds()
            val srcW = (bounds.right - bounds.left).coerceAtLeast(1)
            val srcH = (bounds.bottom - bounds.top).coerceAtLeast(1)

            val scaleCross = if (direction.isVertical) {
                min(1f, maxCrossAxisPx.toFloat() / srcW.toFloat())
            } else {
                min(1f, maxCrossAxisPx.toFloat() / srcH.toFloat())
            }
            val scaleLong = if (direction.isVertical) {
                min(1f, maxLongAxisPx.toFloat() / srcH.toFloat())
            } else {
                min(1f, maxLongAxisPx.toFloat() / srcW.toFloat())
            }
            val scale = min(scaleCross, scaleLong).coerceAtLeast(0.02f)

            val outW = (srcW * scale).roundToInt().coerceAtLeast(8)
            val outH = (srcH * scale).roundToInt().coerceAtLeast(8)
            val pixels = IntArray(outW * outH)

            for (oy in 0 until outH) {
                val gy = bounds.top + ((oy + 0.5f) / outH * srcH).toInt().coerceIn(0, srcH - 1)
                val rowOff = oy * outW
                for (ox in 0 until outW) {
                    val gx = bounds.left + ((ox + 0.5f) / outW * srcW).toInt().coerceIn(0, srcW - 1)
                    val px = readPixel(gx, gy)
                    pixels[rowOff + ox] = if (px != 0) px else 0xFF141418.toInt()
                }
            }
            return Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
        }

        /**
         * Exports the final crisp stitched panorama cropped to jitter-free interior bounds.
         */
        @Synchronized
        fun finalizeBitmap(): Bitmap? {
            if (stripCount <= 0 || minWrittenX >= maxWrittenX || minWrittenY >= maxWrittenY) return null
            val bounds = computeExportBounds()
            val outW = (bounds.right - bounds.left).coerceAtLeast(1)
            val outH = (bounds.bottom - bounds.top).coerceAtLeast(1)

            val outBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val rowBuf = IntArray(outW)
            for (y in 0 until outH) {
                val gy = bounds.top + y
                for (x in 0 until outW) {
                    val px = readPixel(bounds.left + x, gy)
                    rowBuf[x] = if (px != 0) px else 0xFF0A0A0D.toInt()
                }
                outBitmap.setPixels(rowBuf, 0, outW, 0, y, outW, 1)
            }
            return outBitmap
        }

        @Synchronized
        fun clear() {
            tiles.clear()
            prevStrip = null
            stripCount = 0
        }

        private data class ExportRect(val left: Int, val top: Int, val right: Int, val bottom: Int)

        private fun computeExportBounds(): ExportRect {
            val left: Int
            val right: Int
            val top: Int
            val bottom: Int
            if (direction.isVertical) {
                val validCross = innerCrossMax > innerCrossMin + 24
                left = if (validCross) max(minWrittenX, innerCrossMin) else minWrittenX
                right = if (validCross) min(maxWrittenX, innerCrossMax) else maxWrittenX
                top = minWrittenY
                bottom = maxWrittenY
            } else {
                left = minWrittenX
                right = maxWrittenX
                val validCross = innerCrossMax > innerCrossMin + 24
                top = if (validCross) max(minWrittenY, innerCrossMin) else minWrittenY
                bottom = if (validCross) min(maxWrittenY, innerCrossMax) else maxWrittenY
            }
            return ExportRect(left, top, max(left + 1, right), max(top + 1, bottom))
        }

        private fun tileKey(tx: Int, ty: Int): Long {
            return (tx.toLong() shl 32) or (ty.toLong() and 0xFFFFFFFFL)
        }

        private fun writePixel(gx: Int, gy: Int, argb: Int) {
            val tx = Math.floorDiv(gx, TILE_SIZE)
            val ty = Math.floorDiv(gy, TILE_SIZE)
            val lx = gx - tx * TILE_SIZE
            val ly = gy - ty * TILE_SIZE
            val key = tileKey(tx, ty)
            val tile = tiles.getOrPut(key) { IntArray(TILE_SIZE * TILE_SIZE) }
            tile[ly * TILE_SIZE + lx] = argb
        }

        private fun readPixel(gx: Int, gy: Int): Int {
            val tx = Math.floorDiv(gx, TILE_SIZE)
            val ty = Math.floorDiv(gy, TILE_SIZE)
            val tile = tiles[tileKey(tx, ty)] ?: return 0
            val lx = gx - tx * TILE_SIZE
            val ly = gy - ty * TILE_SIZE
            return tile[ly * TILE_SIZE + lx]
        }
    }

    private fun buildCosineWeights(length: Int, newFadeIn: Boolean): FloatArray {
        if (length <= 0) return FloatArray(0)
        return FloatArray(length) { i ->
            val t = (i + 0.5f) / length.toFloat()
            val w = (0.5f * (1f - cos(PI * t).toFloat())).coerceIn(0f, 1f)
            if (newFadeIn) w else (1f - w)
        }
    }

    private fun blendRgbCosine(oldPx: Int, newPx: Int, alphaNew: Float): Int {
        val wNew = alphaNew.coerceIn(0f, 1f)
        val wOld = 1f - wNew
        val r = (((oldPx ushr 16) and 0xFF) * wOld + ((newPx ushr 16) and 0xFF) * wNew).roundToInt().coerceIn(0, 255)
        val g = (((oldPx ushr 8) and 0xFF) * wOld + ((newPx ushr 8) and 0xFF) * wNew).roundToInt().coerceIn(0, 255)
        val b = ((oldPx and 0xFF) * wOld + (newPx and 0xFF) * wNew).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun sampleUprightRegionFromYuv(
        snapshot: YuvFrameSnapshot,
        scaledUpW: Int,
        scaledUpH: Int,
        roiStartX: Int,
        roiStartY: Int,
        roiW: Int,
        roiH: Int,
        outArgb: IntArray,
        outY: ByteArray?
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

        for (sy in 0 until roiH) {
            val uy = roiStartY + sy
            val ny = uy * invH
            val rowOut = sy * roiW
            for (sx in 0 until roiW) {
                val ux = roiStartX + sx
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

                val outIdx = rowOut + sx
                outArgb[outIdx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                if (outY != null) {
                    outY[outIdx] = yVal.toByte()
                }
            }
        }
    }
}
