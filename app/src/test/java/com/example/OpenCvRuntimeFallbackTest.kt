package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.mode.OpenCvPanoramaStitcher
import com.example.mode.OpenCvRuntime
import com.example.mode.YuvFrameSnapshot
import com.example.model.PanoramaDirection
import com.example.night.NightFrameStacker
import com.example.night.NightStackConfig
import com.example.util.OpenCvHdrFusionPipeline
import com.example.util.ProAssistAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OpenCvRuntimeFallbackTest {

    @Test
    fun `OpenCvRuntime and OpenCV pipelines fall back gracefully when native libraries are absent on JVM`() {
        val readyFirst = OpenCvRuntime.ensureInitialized()
        val readySecond = OpenCvRuntime.ensureInitialized()
        assertEquals(readyFirst, readySecond)
        assertEquals(readyFirst, OpenCvRuntime.isOpenCvInitialized)
        assertEquals(readyFirst, OpenCvRuntime.isInitialized)

        if (!OpenCvRuntime.isOpenCvInitialized) {
            assertNotNull(OpenCvRuntime.lastInitError)

            val f1 = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
            val f2 = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
            try {
                // HDR multi-frame OpenCV fusion returns null cleanly instead of throwing UnsatisfiedLinkError
                assertNull(OpenCvHdrFusionPipeline.fuseBitmapsWithOpenCv(listOf(f1, f2)))

                // Multi-frame Panorama OpenCV stitcher returns Error cleanly instead of crashing
                val stitchOutcome = OpenCvPanoramaStitcher.stitchKeyframes(
                    keyframes = listOf(f1, f2),
                    directionHint = PanoramaDirection.LEFT_TO_RIGHT
                )
                assertTrue(stitchOutcome is OpenCvPanoramaStitcher.StitchOutcome.Error)

                // YUV->Mat helper returns null cleanly when native libs are absent
                val snapshot = YuvFrameSnapshot(
                    width = 16,
                    height = 16,
                    rotationDegrees = 90,
                    isFrontCamera = false,
                    yCapacity = 16 * 16,
                    uvCapacity = 8 * 8
                ).apply {
                    ySize = 16 * 16
                    uvWidth = 8
                    uvHeight = 8
                    uvSize = 8 * 8
                    yPlane.fill(128.toByte())
                    uPlane.fill(128.toByte())
                    vPlane.fill(128.toByte())
                }
                assertNull(OpenCvPanoramaStitcher.decodeSnapshotToUprightMat(snapshot))

                // NightFrameStacker transparently falls back to Kotlin stacker
                val stacked = NightFrameStacker.stackBitmaps(
                    frames = listOf(f1, f2),
                    config = NightStackConfig(enableAlignment = true, enableDenoiseSharpen = true)
                )
                assertEquals(2, stacked.alignedFrameCount)
                assertFalse(stacked.bitmap.isRecycled)
                stacked.bitmap.recycle()

                // ProAssistAnalyzer falls back cleanly to Kotlin edge/zebra pass
                val yBuf = ByteBuffer.allocateDirect(64 * 64)
                val analyzer = ProAssistAnalyzer(subsampleStep = 2)
                val overlay = analyzer.analyzeFromYPlane(
                    width = 64,
                    height = 64,
                    yBuffer = yBuf,
                    yRowStride = 64,
                    yPixelStride = 1,
                    rotationDegrees = 0,
                    isFrontCamera = false,
                    enablePeaking = true,
                    peakingColorArgb = Color.YELLOW,
                    peakingThreshold = 85,
                    enableZebra = true,
                    zebraLumaThreshold = 235
                )
                assertNotNull(overlay)
                analyzer.release()
            } finally {
                f1.recycle()
                f2.recycle()
            }
        }
    }
}
