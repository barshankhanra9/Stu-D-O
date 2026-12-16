package com.example.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * High-speed synchronous screen-sized proxy renderer for 60fps real-time Photo Editor previews.
 *
 * Caches decoded ARGB pixels of the <= 1080px oriented preview bitmap once, pre-allocates reusable
 * pixel scratch arrays and ping-pong mutable Bitmap buffers, and runs pure integer fixed-point +
 * 256-entry pre-composed RGB/Luminance LUT passes directly on touch move events without coroutines,
 * debouncing delays, or per-frame bitmap heap allocations.
 */
class PhotoEditorProxyPipeline {

    private var cachedSourceRef: Bitmap? = null
    private var cachedGenId: Int = -1
    private var width: Int = 0
    private var height: Int = 0
    private var srcPixels: IntArray = IntArray(0)
    private var dstPixels: IntArray = IntArray(0)
    private var lumaBuf: IntArray = IntArray(0)

    private var bufferA: Bitmap? = null
    private var bufferB: Bitmap? = null
    private var useBufferA: Boolean = true

    private val toneIntLut = IntArray(256)
    private val ratioFpLut = IntArray(256)
    private val rgbCurveLut = IntArray(256)
    private val redCurveLut = IntArray(256)
    private val greenCurveLut = IntArray(256)
    private val blueCurveLut = IntArray(256)
    private val combinedRLut = IntArray(256)
    private val combinedGLut = IntArray(256)
    private val combinedBLut = IntArray(256)
    private val splitShadowRLut = IntArray(256)
    private val splitShadowGLut = IntArray(256)
    private val splitShadowBLut = IntArray(256)
    private val splitHighRLut = IntArray(256)
    private val splitHighGLut = IntArray(256)
    private val splitHighBLut = IntArray(256)

    @Synchronized
    fun bindSource(source: Bitmap?) {
        if (source == null || source.isRecycled || source.width <= 0 || source.height <= 0) {
            release()
            return
        }
        val genId = source.generationId
        if (cachedSourceRef === source && cachedGenId == genId &&
            width == source.width && height == source.height && srcPixels.size == width * height
        ) {
            return
        }

        val w = source.width
        val h = source.height
        val count = w * h
        if (srcPixels.size != count) {
            srcPixels = IntArray(count)
            dstPixels = IntArray(count)
            lumaBuf = IntArray(count)
        }
        try {
            source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        } catch (_: NullPointerException) {
            // Legacy Robolectric ShadowLegacyBitmap (non-native graphics mode) leaves decoded
            // BufferedImage uninitialized; fallback cleanly instead of crashing UI tests.
            srcPixels.fill(0)
        }

        if (bufferA == null || bufferA!!.isRecycled || bufferA!!.width != w || bufferA!!.height != h) {
            bufferA?.let { if (!it.isRecycled) it.recycle() }
            bufferB?.let { if (!it.isRecycled) it.recycle() }
            bufferA = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bufferB = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        }

        cachedSourceRef = source
        cachedGenId = genId
        width = w
        height = h
    }

    /**
     * Synchronously renders [source] with [adjustments], [filter], and [filterIntensity]
     * into the next ping-pong proxy Bitmap using precomputed 256-entry LUTs and integer arithmetic.
     */
    @Synchronized
    fun renderSynchronous(
        source: Bitmap?,
        adjustments: PhotoAdjustmentState,
        filter: PhotoFilterType,
        filterIntensity: Float
    ): Bitmap? {
        if (source == null || source.isRecycled || source.width <= 0 || source.height <= 0) return null
        val fi = if (filter == PhotoFilterType.ORIGINAL) 0f else filterIntensity.coerceIn(0f, 1f)
        val hasGrading = !adjustments.isDefault() || fi > 0.005f
        if (!hasGrading) return null

        bindSource(source)
        val w = width
        val h = height
        val count = w * h
        val src = srcPixels
        val dst = dstPixels
        if (src.size != count || dst.size != count) return null

        val spec = filter.spec
        val hasToneSliders = adjustments.exposure != 0f ||
            adjustments.brightness != 0f ||
            adjustments.contrast != 0f ||
            adjustments.highlights != 0f ||
            adjustments.shadows != 0f ||
            adjustments.whites != 0f ||
            adjustments.blacks != 0f ||
            adjustments.dehaze != 0f ||
            (fi > 0.005f && (spec.contrast != 0f || spec.shadowLift != 0f || spec.highlightRolloff != 0f))

        if (hasToneSliders) {
            val floatTone = PhotoProcessingEngine.createMasterToneCurveLut(adjustments, spec, fi)
            for (i in 0..255) {
                toneIntLut[i] = (floatTone[i] * 255f).roundToInt().coerceIn(0, 255)
                val lIn = i / 255f
                val lOut = floatTone[i]
                val ratio = if (lIn > 0.004f) (lOut / lIn).coerceIn(0f, 3.5f) else 1f
                ratioFpLut[i] = (ratio * 1024f).roundToInt()
            }
        }

        val effTemp = (adjustments.temperature + spec.temperature * fi).coerceIn(-1.5f, 1.5f)
        val effTint = (adjustments.tint + spec.tint * fi).coerceIn(-1.5f, 1.5f)
        val hasWb = effTemp != 0f || effTint != 0f
        val wbRFp = ((1f + effTemp * 0.22f) * (1f + effTint * 0.11f) * 1024f).roundToInt()
        val wbGFp = ((1f + effTemp * 0.04f) * (1f - effTint * 0.20f) * 1024f).roundToInt()
        val wbBFp = ((1f - effTemp * 0.24f) * (1f + effTint * 0.11f) * 1024f).roundToInt()

        val tc = adjustments.toneCurve
        val hasRgbCurve = !tc.isChannelDefault(ToneCurveChannel.RGB)
        val hasRedCurve = !tc.isChannelDefault(ToneCurveChannel.RED)
        val hasGreenCurve = !tc.isChannelDefault(ToneCurveChannel.GREEN)
        val hasBlueCurve = !tc.isChannelDefault(ToneCurveChannel.BLUE)
        val hasAnyCurve = hasRgbCurve || hasRedCurve || hasGreenCurve || hasBlueCurve

        if (hasAnyCurve) {
            if (hasRgbCurve) {
                val f = ToneCurveState.buildChannelLut256(tc.rgbPoints)
                for (i in 0..255) rgbCurveLut[i] = (f[i] * 255f).roundToInt().coerceIn(0, 255)
            } else {
                for (i in 0..255) rgbCurveLut[i] = i
            }
            if (hasRedCurve) {
                val f = ToneCurveState.buildChannelLut256(tc.redPoints)
                for (i in 0..255) redCurveLut[i] = (f[i] * 255f).roundToInt().coerceIn(0, 255)
            } else {
                for (i in 0..255) redCurveLut[i] = i
            }
            if (hasGreenCurve) {
                val f = ToneCurveState.buildChannelLut256(tc.greenPoints)
                for (i in 0..255) greenCurveLut[i] = (f[i] * 255f).roundToInt().coerceIn(0, 255)
            } else {
                for (i in 0..255) greenCurveLut[i] = i
            }
            if (hasBlueCurve) {
                val f = ToneCurveState.buildChannelLut256(tc.bluePoints)
                for (i in 0..255) blueCurveLut[i] = (f[i] * 255f).roundToInt().coerceIn(0, 255)
            } else {
                for (i in 0..255) blueCurveLut[i] = i
            }
            // Pre-compose master RGB curve + per-channel curves into 3 single 256-entry LUTs
            for (i in 0..255) {
                val m = rgbCurveLut[i]
                combinedRLut[i] = redCurveLut[m]
                combinedGLut[i] = greenCurveLut[m]
                combinedBLut[i] = blueCurveLut[m]
            }
        }

        val effVibrance = (adjustments.vibrance + spec.vibrance * fi).coerceIn(-1.5f, 1.5f)
        val effSaturation = (adjustments.saturation + spec.saturation * fi + max(0f, adjustments.dehaze) * 0.16f).coerceIn(-1.0f, 1.8f)
        val hasSatOrVib = effVibrance != 0f || effSaturation != 0f
        val effVibFp = (effVibrance * 1024f).roundToInt()
        val effSatBaseFp = ((1f + effSaturation) * 1024f).roundToInt()

        val hasMono = spec.isMonochrome && fi > 0.005f
        val monoRFp = (spec.monoRWeight * 1024f).roundToInt()
        val monoGFp = (spec.monoGWeight * 1024f).roundToInt()
        val monoBFp = (spec.monoBWeight * 1024f).roundToInt()
        val fiFp = (fi * 1024f).roundToInt()

        val hasSplit = fi > 0.005f && (
            spec.splitShadowR != 0f || spec.splitShadowG != 0f || spec.splitShadowB != 0f ||
                spec.splitHighlightR != 0f || spec.splitHighlightG != 0f || spec.splitHighlightB != 0f
            )
        if (hasSplit) {
            for (i in 0..255) {
                val luma = i / 255f
                val sW = (1f - luma) * (1f - luma) * fi * 255f
                val hW = luma * luma * fi * 255f
                splitShadowRLut[i] = (spec.splitShadowR * sW + spec.splitHighlightR * hW).roundToInt()
                splitShadowGLut[i] = (spec.splitShadowG * sW + spec.splitHighlightG * hW).roundToInt()
                splitShadowBLut[i] = (spec.splitShadowB * sW + spec.splitHighlightB * hW).roundToInt()
            }
        }

        val effGrain = (adjustments.grain + spec.grainBoost * fi).coerceIn(0f, 1f)
        val hasGrain = effGrain > 0.01f
        val effGrainScale = effGrain * 0.14f

        val needsPerPixelPass = hasToneSliders || hasWb || hasAnyCurve || hasSatOrVib || hasMono || hasSplit || hasGrain

        if (!needsPerPixelPass) {
            System.arraycopy(src, 0, dst, 0, count)
        } else {
            var idx = 0
            while (idx < count) {
                val c = src[idx]
                val a = c and -0x1000000
                var r = (c ushr 16) and 0xFF
                var g = (c ushr 8) and 0xFF
                var b = c and 0xFF

                if (hasToneSliders) {
                    val lumaIdx = ((54 * r + 183 * g + 19 * b) shr 8).coerceIn(0, 255)
                    val ratio = ratioFpLut[lumaIdx]
                    val rRatio = ((r * ratio) shr 10).coerceAtMost(255)
                    val gRatio = ((g * ratio) shr 10).coerceAtMost(255)
                    val bRatio = ((b * ratio) shr 10).coerceAtMost(255)
                    r = (toneIntLut[r] * 115 + rRatio * 141) shr 8
                    g = (toneIntLut[g] * 115 + gRatio * 141) shr 8
                    b = (toneIntLut[b] * 115 + bRatio * 141) shr 8
                }

                if (hasWb) {
                    val preLuma = 54 * r + 183 * g + 19 * b
                    var wr = (r * wbRFp) shr 10
                    var wg = (g * wbGFp) shr 10
                    var wb = (b * wbBFp) shr 10
                    val postLuma = 54 * wr + 183 * wg + 19 * wb
                    if (postLuma > 64) {
                        wr = (wr * preLuma) / postLuma
                        wg = (wg * preLuma) / postLuma
                        wb = (wb * preLuma) / postLuma
                    }
                    r = wr.coerceIn(0, 255)
                    g = wg.coerceIn(0, 255)
                    b = wb.coerceIn(0, 255)
                }

                if (hasAnyCurve) {
                    r = combinedRLut[r]
                    g = combinedGLut[g]
                    b = combinedBLut[b]
                }

                val luma255 = ((54 * r + 183 * g + 19 * b) shr 8).coerceIn(0, 255)

                if (hasSatOrVib) {
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val chroma = maxC - minC // 0..255
                    val vibFp = if (effVibFp != 0) {
                        val invChroma = 255 - chroma
                        var vib = (effVibFp * invChroma) / 255
                        if (effVibFp > 0 && r > g && g >= b && (r - b) > 8) {
                            val rel256 = ((g - b) shl 8) / (r - b)
                            if (rel256 in 36..195) {
                                vib = (vib * 328) shr 10
                            }
                        }
                        vib
                    } else 0
                    val satMulFp = (effSatBaseFp + vibFp).coerceIn(0, 2458)
                    r = (luma255 + (((r - luma255) * satMulFp) shr 10)).coerceIn(0, 255)
                    g = (luma255 + (((g - luma255) * satMulFp) shr 10)).coerceIn(0, 255)
                    b = (luma255 + (((b - luma255) * satMulFp) shr 10)).coerceIn(0, 255)
                }

                if (hasMono) {
                    val mono = ((r * monoRFp + g * monoGFp + b * monoBFp) shr 10).coerceIn(0, 255)
                    r = (r + (((mono - r) * fiFp) shr 10)).coerceIn(0, 255)
                    g = (g + (((mono - g) * fiFp) shr 10)).coerceIn(0, 255)
                    b = (b + (((mono - b) * fiFp) shr 10)).coerceIn(0, 255)
                }

                if (hasSplit) {
                    r = (r + splitShadowRLut[luma255]).coerceIn(0, 255)
                    g = (g + splitShadowGLut[luma255]).coerceIn(0, 255)
                    b = (b + splitShadowBLut[luma255]).coerceIn(0, 255)
                }

                if (hasGrain) {
                    val pxY = idx / w
                    val pxX = idx - pxY * w
                    var seed = (pxX * 374761393) xor (pxY * 668265263) xor 0x5bd1e995
                    seed = (seed xor (seed ushr 13)) * 1274126177
                    val noiseSigned = ((seed xor (seed ushr 16)) and 0xFFFF) - 32768 // -32768..32767
                    val lumaDist = abs(luma255 - 128) // 0..128
                    val midWeight256 = (256 - (lumaDist * 28 shr 4)).coerceIn(64, 256)
                    val delta = ((noiseSigned * effGrainScale * midWeight256) / 32768f).toInt()
                    r = (r + delta).coerceIn(0, 255)
                    g = (g + delta).coerceIn(0, 255)
                    b = (b + delta).coerceIn(0, 255)
                }

                dst[idx] = a or (r shl 16) or (g shl 8) or b
                idx++
            }
        }

        // Stage 2: Fast integer spatial detail (clarity / texture / sharpness) with zero row allocations
        val effClarity = (adjustments.clarity + spec.clarityBoost * fi).coerceIn(-1.2f, 1.5f)
        if ((abs(effClarity) > 0.01f || abs(adjustments.texture) > 0.01f || adjustments.sharpness > 0.01f) &&
            w >= 5 && h >= 5
        ) {
            applyFastSpatialDetail(dst, w, h, effClarity, adjustments.texture, adjustments.sharpness)
        }

        val targetBitmap = if (useBufferA) bufferA else bufferB
        useBufferA = !useBufferA
        if (targetBitmap == null || targetBitmap.isRecycled) return null

        targetBitmap.setPixels(dst, 0, w, 0, 0, w, h)

        if (adjustments.vignette > 0.01f) {
            val canvas = Canvas(targetBitmap)
            val amt = adjustments.vignette.coerceIn(0f, 1f)
            val cx = w / 2f
            val cy = h / 2f
            val radius = max(w, h) * 0.72f
            val alphaOuter = (amt * 195).roundToInt().coerceIn(0, 220)
            val gradient = RadialGradient(
                cx,
                cy,
                radius.coerceAtLeast(1f),
                intArrayOf(0x00000000, 0x00000000, android.graphics.Color.argb(alphaOuter, 0, 0, 0)),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = gradient
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_OVER)
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        }

        return targetBitmap
    }

    private fun applyFastSpatialDetail(
        pixels: IntArray,
        w: Int,
        h: Int,
        clarity: Float,
        texture: Float,
        sharpness: Float
    ) {
        val count = w * h
        val luma = lumaBuf
        for (i in 0 until count) {
            val c = pixels[i]
            luma[i] = (77 * ((c ushr 16) and 0xFF) + 150 * ((c ushr 8) and 0xFF) + 29 * (c and 0xFF)) shr 8
        }

        val textureFp = (texture * 563f).roundToInt() // *0.55 * 1024
        val sharpFp = (sharpness * 870f).roundToInt() // *0.85 * 1024
        val clarityFp = (clarity * 737f).roundToInt() // *0.72 * 1024
        val useClarity = abs(clarity) > 0.01f
        val useFine = abs(texture) > 0.01f || sharpness > 0.01f

        for (y in 2 until h - 2) {
            val rowOff = y * w
            val rowUp1 = rowOff - w
            val rowDn1 = rowOff + w
            val rowUp2 = rowOff - w - w
            val rowDn2 = rowOff + w + w
            for (x in 2 until w - 2) {
                val i = rowOff + x
                val cL = luma[i]
                var delta = 0

                if (useFine) {
                    val avgFine = (luma[rowUp1 + x] + luma[rowDn1 + x] + luma[i - 1] + luma[i + 1]) shr 2
                    val fineDiff = cL - avgFine
                    if (textureFp != 0) {
                        delta += (fineDiff * textureFp) shr 10
                    }
                    if (sharpFp > 10 && abs(fineDiff) > 4) {
                        delta += (fineDiff * sharpFp) shr 10
                    }
                }

                if (useClarity) {
                    // 5-tap diamond + 2-px cross average for responsive midtone micro-contrast without O(25) loop
                    val avgCoarse = (luma[rowUp2 + x] + luma[rowDn2 + x] + luma[i - 2] + luma[i + 2] +
                        luma[rowUp1 + x - 1] + luma[rowUp1 + x + 1] + luma[rowDn1 + x - 1] + luma[rowDn1 + x + 1]) shr 3
                    val coarseDiff = cL - avgCoarse
                    // 4 * (cL/255) * (1 - cL/255) in 0..256
                    val midWeight256 = ((cL * (255 - cL)) shr 6).coerceIn(38, 256)
                    delta += (((coarseDiff * clarityFp) shr 10) * midWeight256) shr 8
                }

                if (delta != 0) {
                    val c = pixels[i]
                    val a = c and -0x1000000
                    val r = (((c ushr 16) and 0xFF) + delta).coerceIn(0, 255)
                    val g = (((c ushr 8) and 0xFF) + delta).coerceIn(0, 255)
                    val b = ((c and 0xFF) + delta).coerceIn(0, 255)
                    pixels[i] = a or (r shl 16) or (g shl 8) or b
                }
            }
        }
    }

    @Synchronized
    fun release() {
        cachedSourceRef = null
        cachedGenId = -1
        width = 0
        height = 0
        bufferA?.let { if (!it.isRecycled) it.recycle() }
        bufferB?.let { if (!it.isRecycled) it.recycle() }
        bufferA = null
        bufferB = null
    }
}
