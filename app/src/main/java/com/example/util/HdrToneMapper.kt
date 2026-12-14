package com.example.util

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Software HDR Tone-Mapping & Filename Tagging Utility.
 *
 * Used as the universal fallback HDR pipeline whenever CameraX hardware `ExtensionMode.HDR`
 * is unavailable or cannot bind on the current lens/device. Combines a smooth local illumination
 * envelope with shadow-recovery boost, filmic highlight-shoulder compression, and local
 * micro-contrast preservation using strip-based row processing to keep memory footprint flat.
 */
object HdrToneMapper {

    private const val ILLUM_MAX_DIM = 96
    private const val STRIP_HEIGHT = 128

    /**
     * Generates a standardized StuDO capture filename, embedding `_HDR` whenever HDR is active.
     * Example: `StuDO_20260405_143022_123_HDR.jpg`
     */
    fun buildHdrPhotoDisplayName(
        prefix: String,
        timeStamp: String,
        isHdrActive: Boolean,
        extension: String = "jpg"
    ): String {
        val hdrSuffix = if (isHdrActive) "_HDR" else ""
        return "${prefix}${timeStamp}${hdrSuffix}.${extension}"
    }

    /**
     * Applies a tone-mapped shadow-recovery & highlight-compression HDR pass to [source].
     * Returns an ARGB_8888 bitmap with balanced dynamic range (either mutating [source] in place
     * when mutable ARGB_8888, or returning a newly allocated ARGB_8888 copy).
     */
    fun applyHdrToneMapping(
        source: Bitmap,
        recycleSource: Boolean = false
    ): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return source

        val working: Bitmap = if (source.config == Bitmap.Config.ARGB_8888 && source.isMutable) {
            source
        } else {
            val copy = source.copy(Bitmap.Config.ARGB_8888, true)
            if (recycleSource && copy !== source) {
                try { source.recycle() } catch (_: Throwable) {}
            }
            copy
        }

        // 1. Build smooth local illumination map on a small downsampled proxy
        val scale = max(1f, max(w, h).toFloat() / ILLUM_MAX_DIM.toFloat())
        val gridW = max(2, (w / scale).toInt())
        val gridH = max(2, (h / scale).toInt())
        val smallBmp = Bitmap.createScaledBitmap(working, gridW, gridH, true)
        val smallPixels = IntArray(gridW * gridH)
        smallBmp.getPixels(smallPixels, 0, gridW, 0, 0, gridW, gridH)
        if (smallBmp !== working) {
            try { smallBmp.recycle() } catch (_: Throwable) {}
        }

        val lumaGridA = FloatArray(gridW * gridH)
        val lumaGridB = FloatArray(gridW * gridH)
        for (i in smallPixels.indices) {
            val c = smallPixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            lumaGridA[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        }

        // Two passes of separable 3x3 box blur for halo-free local exposure envelope
        boxBlur3x3(lumaGridA, lumaGridB, gridW, gridH)
        boxBlur3x3(lumaGridB, lumaGridA, gridW, gridH)

        // 2. Process full-resolution pixels in memory-bounded horizontal strips
        val stripRows = min(STRIP_HEIGHT, h)
        val stripPixels = IntArray(w * stripRows)
        val inv255 = 1f / 255f
        val xToGrid = (gridW - 1).toFloat() / max(1, w - 1).toFloat()
        val yToGrid = (gridH - 1).toFloat() / max(1, h - 1).toFloat()

        var yStart = 0
        while (yStart < h) {
            val rowsThisStrip = min(stripRows, h - yStart)
            working.getPixels(stripPixels, 0, w, 0, yStart, w, rowsThisStrip)

            for (row in 0 until rowsThisStrip) {
                val py = yStart + row
                val gyFloat = py * yToGrid
                val gy0 = gyFloat.toInt().coerceIn(0, gridH - 1)
                val gy1 = (gy0 + 1).coerceIn(0, gridH - 1)
                val fy = gyFloat - gy0
                val gy0Offset = gy0 * gridW
                val gy1Offset = gy1 * gridW
                val rowOffset = row * w

                for (px in 0 until w) {
                    val idx = rowOffset + px
                    val argb = stripPixels[idx]
                    val a = argb and 0xFF000000.toInt()
                    val rIn = ((argb ushr 16) and 0xFF) * inv255
                    val gIn = ((argb ushr 8) and 0xFF) * inv255
                    val bIn = (argb and 0xFF) * inv255

                    val luma = 0.299f * rIn + 0.587f * gIn + 0.114f * bIn
                    if (luma <= 0.0005f) continue

                    val gxFloat = px * xToGrid
                    val gx0 = gxFloat.toInt().coerceIn(0, gridW - 1)
                    val gx1 = (gx0 + 1).coerceIn(0, gridW - 1)
                    val fx = gxFloat - gx0

                    val l00 = lumaGridA[gy0Offset + gx0]
                    val l10 = lumaGridA[gy0Offset + gx1]
                    val l01 = lumaGridA[gy1Offset + gx0]
                    val l11 = lumaGridA[gy1Offset + gx1]
                    val localLuma = ((l00 * (1f - fx) + l10 * fx) * (1f - fy) +
                        (l01 * (1f - fx) + l11 * fx) * fy).coerceIn(0.01f, 0.99f)

                    val mappedLuma = toneMapPixelLuminance(luma, localLuma)
                    val ratio = (mappedLuma / luma).coerceIn(0.35f, 3.2f)

                    // Apply luminance ratio while attenuating over-saturation in heavily lifted shadows
                    val chromaBlend = if (ratio > 1f) {
                        val liftAmount = (ratio - 1f).coerceIn(0f, 1.8f)
                        (1f - liftAmount * 0.14f).coerceIn(0.72f, 1f)
                    } else {
                        1f
                    }

                    val rOut = mappedLuma + (rIn * ratio - mappedLuma) * chromaBlend
                    val gOut = mappedLuma + (gIn * ratio - mappedLuma) * chromaBlend
                    val bOut = mappedLuma + (bIn * ratio - mappedLuma) * chromaBlend

                    val rByte = (rOut * 255f + 0.5f).toInt().coerceIn(0, 255)
                    val gByte = (gOut * 255f + 0.5f).toInt().coerceIn(0, 255)
                    val bByte = (bOut * 255f + 0.5f).toInt().coerceIn(0, 255)
                    stripPixels[idx] = a or (rByte shl 16) or (gByte shl 8) or bByte
                }
            }

            working.setPixels(stripPixels, 0, w, 0, yStart, w, rowsThisStrip)
            yStart += rowsThisStrip
        }

        return working
    }

    /**
     * Pure tone-mapping transfer function combining shadow recovery, highlight shoulder compression,
     * and local micro-contrast enhancement. Exposed internally for deterministic verification tests.
     */
    internal fun toneMapPixelLuminance(luma: Float, localLuma: Float): Float {
        val clampedLuma = luma.coerceIn(0f, 1f)
        val clampedLocal = localLuma.coerceIn(0.01f, 0.99f)

        // Shadow lift weighted smoothly by darkness (peaks in true shadow regions, fades before midtones)
        val shadowWeight = (1f - clampedLocal).coerceIn(0f, 1f).pow(1.45f)
        val shadowLift = if (clampedLuma < 0.52f) {
            val normalizedShadow = (1f - clampedLuma / 0.52f).coerceIn(0f, 1f)
            val curve = clampedLuma.pow(0.76f) - clampedLuma
            curve * (0.65f + 0.75f * shadowWeight) * (0.45f + 0.55f * normalizedShadow)
        } else {
            0f
        }

        // Highlight soft-knee compression (protects bright skies/speculars without graying highlights)
        val highlightCompressed = if (clampedLuma > 0.62f) {
            val excess = clampedLuma - 0.62f
            val kneeBoost = 0.75f + 0.45f * clampedLocal
            0.62f + (excess / (1f + kneeBoost * excess)) * 0.92f
        } else {
            clampedLuma
        }

        // Preserve crisp local contrast despite dynamic range compression
        val localDetail = (clampedLuma - clampedLocal) * 0.16f
        return (highlightCompressed + shadowLift + localDetail).coerceIn(0f, 1f)
    }

    private fun boxBlur3x3(src: FloatArray, dst: FloatArray, w: Int, h: Int) {
        for (y in 0 until h) {
            val yPrev = max(0, y - 1)
            val yNext = min(h - 1, y + 1)
            val rowOffset = y * w
            val rowPrev = yPrev * w
            val rowNext = yNext * w
            for (x in 0 until w) {
                val xPrev = max(0, x - 1)
                val xNext = min(w - 1, x + 1)
                val sum = src[rowPrev + xPrev] + src[rowPrev + x] + src[rowPrev + xNext] +
                    src[rowOffset + xPrev] + src[rowOffset + x] + src[rowOffset + xNext] +
                    src[rowNext + xPrev] + src[rowNext + x] + src[rowNext + xNext]
                dst[rowOffset + x] = sum / 9f
            }
        }
    }
}
