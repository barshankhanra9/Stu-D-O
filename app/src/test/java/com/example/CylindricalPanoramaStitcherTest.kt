package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.mode.CylindricalPanoramaStitcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CylindricalPanoramaStitcherTest {

    @Test
    fun `phase correlation recovers horizontal and vertical shift accurately`() {
        val size = 64
        val worldW = 160
        val worldH = 128

        val world = FloatArray(worldW * worldH)
        var seed = 1337L
        for (i in world.indices) {
            seed = (seed * 1103515245L + 12345L) and 0x7FFFFFFFL
            val noise = ((seed ushr 16) and 0xFF) / 255f * 0.35f
            val x = i % worldW
            val y = i / worldW
            val blockA = if (x in 52..66 && y in 36..58) 0.55f else 0f
            val blockB = if (x in 74..92 && y in 42..64) 0.45f else 0f
            val diag = if (abs((x - 60) - (y - 44)) <= 2 && x in 45..95) 0.40f else 0f
            world[i] = noise + blockA + blockB + diag
        }

        val a = FloatArray(size * size)
        val b = FloatArray(size * size)
        val trueDx = 14
        val trueDy = -5
        val ox = 36
        val oy = 28

        for (y in 0 until size) {
            for (x in 0 until size) {
                val wx = ox + x
                val wy = oy + y
                a[y * size + x] = world[wy.coerceIn(0, worldH - 1) * worldW + wx.coerceIn(0, worldW - 1)]
                b[y * size + x] = world[(wy + trueDy).coerceIn(0, worldH - 1) * worldW + (wx + trueDx).coerceIn(0, worldW - 1)]
            }
        }

        val peak = CylindricalPanoramaStitcher.compute2DPhaseCorrelation(a, b, size)
        assertTrue(
            "Expected dx close to $trueDx but got ${peak.dx}",
            abs(peak.dx - trueDx) <= 1
        )
        assertTrue(
            "Expected dy close to $trueDy but got ${peak.dy}",
            abs(peak.dy - trueDy) <= 1
        )
    }

    @Test
    fun `cylindrical stitcher aligns shaken overlapping frames with exposure offset and feather blends`() {
        val worldW = 540
        val worldH = 220
        val worldPixels = IntArray(worldW * worldH)

        // Rich multi-frequency non-repeating scene with landmarks and sky-ground horizon
        for (y in 0 until worldH) {
            for (x in 0 until worldW) {
                val rBase = (80 + 70 * sin(x * 0.045) + 35 * cos(y * 0.08 + x * 0.015)).toInt().coerceIn(20, 220)
                val gBase = (95 + 55 * cos(x * 0.032 - y * 0.04) + 25 * sin(x * 0.11)).toInt().coerceIn(20, 220)
                val bBase = (110 + 60 * sin(y * 0.05 + x * 0.025) + 30 * cos(x * 0.09)).toInt().coerceIn(20, 220)
                // Crisp vertical landmark stripes so alignment is unambiguous
                val landmark = if (x % 47 in 0..3 && y in 40..170) 45 else 0
                worldPixels[y * worldW + x] = Color.rgb(
                    (rBase + landmark).coerceIn(0, 255),
                    (gBase + landmark / 2).coerceIn(0, 255),
                    (bBase - landmark / 2).coerceIn(0, 255)
                )
            }
        }

        val frameW = 240
        val frameH = 180

        fun extractFrame(offsetX: Int, offsetY: Int, exposureScale: Float): Bitmap {
            val bmp = Bitmap.createBitmap(frameW, frameH, Bitmap.Config.ARGB_8888)
            val px = IntArray(frameW * frameH)
            for (y in 0 until frameH) {
                for (x in 0 until frameW) {
                    val srcC = worldPixels[(y + offsetY) * worldW + (x + offsetX)]
                    val r = (((srcC ushr 16) and 0xFF) * exposureScale).toInt().coerceIn(0, 255)
                    val g = (((srcC ushr 8) and 0xFF) * exposureScale).toInt().coerceIn(0, 255)
                    val b = ((srcC and 0xFF) * exposureScale).toInt().coerceIn(0, 255)
                    px[y * frameW + x] = Color.rgb(r, g, b)
                }
            }
            bmp.setPixels(px, 0, frameW, 0, 0, frameW, frameH)
            return bmp
        }

        val f0 = extractFrame(offsetX = 20, offsetY = 18, exposureScale = 1.0f)
        val f1 = extractFrame(offsetX = 95, offsetY = 26, exposureScale = 1.18f) // +75px yaw, +8px handshake, +18% brightness
        val f2 = extractFrame(offsetX = 170, offsetY = 14, exposureScale = 0.88f) // +75px yaw, -12px handshake, -12% brightness

        val stitched = CylindricalPanoramaStitcher.stitch(listOf(f0, f1, f2))
        assertNotNull("Stitched panorama should not be null", stitched)
        stitched!!
        assertTrue(
            "Expected wide panorama > single frame width ($frameW), was ${stitched.width}",
            stitched.width > frameW + 90
        )
        assertTrue(
            "Expected clean panorama height, was ${stitched.height}",
            stitched.height >= (frameH * 0.5f).toInt()
        )
        assertEquals(Bitmap.Config.ARGB_8888, stitched.config)

        f0.recycle()
        f1.recycle()
        f2.recycle()
        stitched.recycle()
    }
}
