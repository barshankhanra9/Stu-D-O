package com.example

import android.graphics.Bitmap
import android.graphics.Color
import android.view.Surface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.example.editor.PhotoEditSnapshot
import com.example.editor.PhotoEditorDraft
import com.example.mode.OpenCvPanoramaStitcher
import com.example.mode.PanoramaModeController
import com.example.mode.PanoramaSweepTracker
import com.example.mode.UnitQuaternion
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.PanoramaDirection
import com.example.ui.FloatingResumeEditOverlay
import com.example.ui.components.PanoramaHudOverlay
import com.example.ui.theme.StuDOTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h892dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PanoramaUpgradeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun axisAngleQuat(ax: Float, ay: Float, az: Float, deg: Float): UnitQuaternion {
        val rad = Math.toRadians(deg.toDouble())
        val half = rad * 0.5
        val s = sin(half).toFloat()
        val c = cos(half).toFloat()
        return UnitQuaternion(ax * s, ay * s, az * s, c).normalized()
    }

    @Test
    fun `gyroscope axis integration detects Up Down reliably even with wrist roll and screen rotation`() {
        // 1. Portrait (ROTATION_0): Upward pitch (+wx) with simultaneous Z-axis wrist roll (wz)
        val upTracker = PanoramaSweepTracker()
        val dt = 0.05f // 20 Hz steps
        val pitchUpRateRad = Math.toRadians(24.0).toFloat() // 1.2 deg per step
        val rollRateRad = Math.toRadians(40.0).toFloat()    // strong wrist roll around Z must NOT trigger Left/Right
        val tinyYawDriftRad = Math.toRadians(2.0).toFloat()

        repeat(10) { // 12.0 deg vertical, ~1.0 deg horizontal
            upTracker.onGyroSample(
                wxRadPerSec = pitchUpRateRad,
                wyRadPerSec = tinyYawDriftRad,
                wzRadPerSec = rollRateRad,
                dtSec = dt,
                startRotation = Surface.ROTATION_0
            )
        }
        assertEquals(PanoramaDirection.BOTTOM_TO_TOP, upTracker.direction)
        assertTrue(upTracker.deltaVerticalDegrees > 10.0f)

        // 2. Portrait (ROTATION_0): Downward pitch (-wx)
        val downTracker = PanoramaSweepTracker()
        repeat(10) {
            downTracker.onGyroSample(
                wxRadPerSec = -pitchUpRateRad,
                wyRadPerSec = 0f,
                wzRadPerSec = rollRateRad,
                dtSec = dt,
                startRotation = Surface.ROTATION_0
            )
        }
        assertEquals(PanoramaDirection.TOP_TO_BOTTOM, downTracker.direction)
        assertTrue(downTracker.deltaVerticalDegrees < -10.0f)

        // 3. Landscape ROTATION_90: Upward screen pitch corresponds to -wy in device sensor frame
        val landscapeUpTracker = PanoramaSweepTracker()
        repeat(10) {
            landscapeUpTracker.onGyroSample(
                wxRadPerSec = 0f,
                wyRadPerSec = -pitchUpRateRad,
                wzRadPerSec = rollRateRad,
                dtSec = dt,
                startRotation = Surface.ROTATION_90
            )
        }
        assertEquals(PanoramaDirection.BOTTOM_TO_TOP, landscapeUpTracker.direction)

        // 4. Portrait (ROTATION_0): Rightward pan (-wy) locks LEFT_TO_RIGHT
        val rightTracker = PanoramaSweepTracker()
        repeat(10) {
            rightTracker.onGyroSample(
                wxRadPerSec = 0f,
                wyRadPerSec = -pitchUpRateRad,
                wzRadPerSec = rollRateRad,
                dtSec = dt,
                startRotation = Surface.ROTATION_0
            )
        }
        assertEquals(PanoramaDirection.LEFT_TO_RIGHT, rightTracker.direction)

        // 5. Stationary gyro bias (< 0.006 rad/s) must NOT accumulate horizontal drift before vertical sweep
        val steadyTracker = PanoramaSweepTracker()
        repeat(60) {
            steadyTracker.onGyroSample(
                wxRadPerSec = 0.001f,
                wyRadPerSec = 0.005f,
                wzRadPerSec = 0.01f,
                dtSec = 0.05f,
                startRotation = Surface.ROTATION_0
            )
        }
        assertEquals(PanoramaDirection.AUTO_DETECTING, steadyTracker.direction)
        assertEquals(0f, steadyTracker.deltaHorizontalDegrees, 0.001f)
        assertEquals(0f, steadyTracker.deltaVerticalDegrees, 0.001f)
    }

    @Test
    fun `sweep tracker requires 10 deg and 1_5x dominance before locking and captures every 11 deg up to 10 frames`() {
        val tracker = PanoramaSweepTracker()
        tracker.markInitialAnchorCaptured()
        assertEquals(1, tracker.capturedKeyframesCount)
        assertEquals(PanoramaDirection.AUTO_DETECTING, tracker.direction)

        // Reaching 10.2 deg vertical with 7.5 deg horizontal (ratio 1.36 < 1.5x) must NOT falsely lock yet
        val rAmbiguous = tracker.onAngularDelta(7.5f, 10.2f)
        assertEquals(PanoramaDirection.AUTO_DETECTING, rAmbiguous.direction)
        assertFalse(rAmbiguous.justLockedDirection)

        // Reset and test clean horizontal lock at >= 10.0 deg and >= 1.5x vertical
        tracker.reset()
        tracker.markInitialAnchorCaptured()
        val r1 = tracker.onAngularDelta(6.5f, 1.0f)
        assertEquals(PanoramaDirection.AUTO_DETECTING, r1.direction)
        assertFalse(r1.shouldCaptureKeyframe)

        // Crossing 10.0 deg with 1.0 deg perpendicular locks LEFT_TO_RIGHT cleanly
        val r2 = tracker.onAngularDelta(4.0f, 0f) // total 10.5 deg vs 1.0 deg
        assertEquals(PanoramaDirection.LEFT_TO_RIGHT, r2.direction)
        assertTrue(r2.justLockedDirection)
        assertFalse(r2.shouldCaptureKeyframe)

        // Reaching 11.2 deg captures Keyframe #2
        val r3 = tracker.onAngularDelta(0.7f, 0f)
        assertTrue(r3.shouldCaptureKeyframe)
        assertEquals(2, tracker.capturedKeyframesCount)

        // Pause & backward sweep ignored
        assertFalse(tracker.onAngularDelta(0f, 0f).shouldCaptureKeyframe)
        assertFalse(tracker.onAngularDelta(-6.0f, 0f).shouldCaptureKeyframe)
        assertFalse(tracker.onAngularDelta(4.0f, 0f).shouldCaptureKeyframe)

        // Tilt > 4 deg triggers KEEP LEVEL warning
        val tilted = tracker.onAngularDelta(2.0f, 4.3f)
        assertTrue(tilted.keepLevelWarning)

        // Sweep to 120 deg -> caps at 10 keyframes max and triggers auto finish at 120°
        var finished = false
        var steps = 0
        while (!finished && steps < 60) {
            val res = tracker.onAngularDelta(3.0f, if (steps == 0) -4.3f else 0f)
            if (res.shouldAutoFinish) finished = true
            steps++
        }
        assertTrue("Expected auto-finish when reaching 120°", finished)
        assertEquals(PanoramaModeController.MAX_PANORAMA_FRAMES, tracker.capturedKeyframesCount)

        // Verify remaining 3 directions with 10 deg + 1.5x dominance
        val rtl = PanoramaSweepTracker()
        assertEquals(PanoramaDirection.RIGHT_TO_LEFT, rtl.onAngularDelta(-10.5f, 2.0f).direction)

        val btt = PanoramaSweepTracker()
        assertEquals(PanoramaDirection.BOTTOM_TO_TOP, btt.onAngularDelta(2.0f, 10.5f).direction)

        val ttb = PanoramaSweepTracker()
        assertEquals(PanoramaDirection.TOP_TO_BOTTOM, ttb.onAngularDelta(-2.0f, -10.5f).direction)
    }

    @Test
    fun `opencv panorama stitcher preserves 2048-3072px full resolution and configures ORIG_RESOL`() {
        assertEquals(3072, OpenCvPanoramaStitcher.MAX_KEYFRAME_DIMENSION_PX)
        assertEquals(0.6, OpenCvPanoramaStitcher.REGISTRATION_RESOL_MP, 0.001)
        assertEquals(-1.0, OpenCvPanoramaStitcher.COMPOSE_RESOL_ORIG, 0.001)

        // 2560x1920 keyframe must NOT be downscaled
        val fullRes = Bitmap.createBitmap(2560, 1920, Bitmap.Config.ARGB_8888)
        fullRes.eraseColor(Color.DKGRAY)
        val preserved = OpenCvPanoramaStitcher.normalizeKeyframeBitmap(
            src = fullRes,
            maxDimensionPx = OpenCvPanoramaStitcher.MAX_KEYFRAME_DIMENSION_PX
        )
        assertEquals(2560, preserved.width)
        assertEquals(1920, preserved.height)
        if (preserved !== fullRes && !preserved.isRecycled) preserved.recycle()
        fullRes.recycle()

        // 3072x2304 keyframe must NOT be downscaled
        val highRes = Bitmap.createBitmap(3072, 2304, Bitmap.Config.ARGB_8888)
        highRes.eraseColor(Color.GRAY)
        val preservedHigh = OpenCvPanoramaStitcher.normalizeKeyframeBitmap(
            src = highRes,
            maxDimensionPx = OpenCvPanoramaStitcher.MAX_KEYFRAME_DIMENSION_PX
        )
        assertEquals(3072, preservedHigh.width)
        assertEquals(2304, preservedHigh.height)

        val f1 = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val f2 = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        val f3 = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }

        val hStrip = OpenCvPanoramaStitcher.renderLiveKeyframePreviewStrip(
            keyframes = listOf(f1, f2, f3),
            direction = PanoramaDirection.LEFT_TO_RIGHT
        )
        assertNotNull(hStrip)
        assertTrue("Expected horizontal strip wider than tall", hStrip!!.width > hStrip.height)
        hStrip.recycle()

        val vStrip = OpenCvPanoramaStitcher.renderLiveKeyframePreviewStrip(
            keyframes = listOf(f1, f2, f3),
            direction = PanoramaDirection.BOTTOM_TO_TOP
        )
        assertNotNull(vStrip)
        assertTrue("Expected vertical strip taller than wide", vStrip!!.height > vStrip.width)
        vStrip.recycle()

        val singleOutcome = OpenCvPanoramaStitcher.stitchKeyframes(listOf(preservedHigh))
        assertTrue(singleOutcome is OpenCvPanoramaStitcher.StitchOutcome.Success)

        if (preservedHigh !== highRes && !preservedHigh.isRecycled) preservedHigh.recycle()
        highRes.recycle()
        f1.recycle()
        f2.recycle()
        f3.recycle()
    }

    @Test
    fun `interior rectangle crop trims all black warped border triangles so 100 percent of perimeter is valid`() {
        val w = 240
        val h = 120
        val mask = ByteArray(w * h) { 255.toByte() }

        // Carve curved/triangular black warped borders along all 4 sides
        for (y in 0 until h) {
            for (x in 0 until w) {
                val topCurve = if (x < 40) (40 - x) / 2 else if (x > w - 40) (x - (w - 40)) / 2 else 2
                val bottomCurve = if (x < 50) (50 - x) / 3 else if (x > w - 50) (x - (w - 50)) / 3 else 3
                val leftBow = if (y in 20 until 100) 12 else 0
                val rightBow = if (y in 15 until 105) 10 else 0
                if (y < topCurve || y >= h - bottomCurve || x < leftBow || x >= w - rightBow) {
                    mask[y * w + x] = 0
                }
            }
        }

        val rect = OpenCvPanoramaStitcher.computeInteriorCropRect(mask, w, h, minDimensionPx = 32)
        assertTrue("Cropped width must be substantial", rect.width >= 150)
        assertTrue("Cropped height must be substantial", rect.height >= 70)

        // Verify 100% of all four borders contain valid non-zero mask pixels
        for (x in rect.left until rect.right) {
            assertTrue("Top border black pixel at x=$x", mask[rect.top * w + x].toInt() != 0)
            assertTrue("Bottom border black pixel at x=$x", mask[(rect.bottom - 1) * w + x].toInt() != 0)
        }
        for (y in rect.top until rect.bottom) {
            assertTrue("Left border black pixel at y=$y", mask[y * w + rect.left].toInt() != 0)
            assertTrue("Right border black pixel at y=$y", mask[y * w + (rect.right - 1)].toInt() != 0)
        }

        // Independent axis trimming: height already equals minDimensionPx (32) while left/right still have black borders
        val slimW = 100
        val slimH = 32
        val slimMask = ByteArray(slimW * slimH) { 255.toByte() }
        for (y in 0 until slimH) {
            for (x in 0 until 8) slimMask[y * slimW + x] = 0
            for (x in (slimW - 6) until slimW) slimMask[y * slimW + x] = 0
        }
        val slimRect = OpenCvPanoramaStitcher.computeInteriorCropRect(slimMask, slimW, slimH, minDimensionPx = 32)
        assertEquals(8, slimRect.left)
        assertEquals(slimW - 6, slimRect.right)
        assertEquals(32, slimRect.height)
    }

    @Test
    fun `highlight protection EV bias applies -1 step or -0_3 EV before AE lock`() {
        // 1/3 EV step -> -1 step
        assertEquals(
            -1,
            PanoramaModeController.computeHighlightProtectedEvIndex(
                currentIndex = 0,
                stepEv = 1f / 3f,
                minIndex = -12,
                maxIndex = 12
            )
        )
        // 1/6 EV step -> -2 steps (~ -0.33 EV)
        assertEquals(
            -2,
            PanoramaModeController.computeHighlightProtectedEvIndex(
                currentIndex = 0,
                stepEv = 1f / 6f,
                minIndex = -12,
                maxIndex = 12
            )
        )
        // Clamped to minIndex
        assertEquals(
            -6,
            PanoramaModeController.computeHighlightProtectedEvIndex(
                currentIndex = -6,
                stepEv = 0.5f,
                minIndex = -6,
                maxIndex = 6
            )
        )
    }

    @Test
    fun `liquid glass panorama HUD adapts horizontally and vertically and shows KEEP LEVEL over 4 deg`() {
        val previewBmp = Bitmap.createBitmap(160, 40, Bitmap.Config.ARGB_8888)
        val uiStateHolder = androidx.compose.runtime.mutableStateOf(
            CameraUiState(
                cameraMode = CameraMode.PANORAMA,
                isPanoramaCapturing = false,
                panoramaDirection = PanoramaDirection.AUTO_DETECTING
            )
        )
        val previewHolder = androidx.compose.runtime.mutableStateOf<Bitmap?>(null)

        composeRule.setContent {
            StuDOTheme {
                PanoramaHudOverlay(
                    uiState = uiStateHolder.value,
                    livePreviewBitmap = previewHolder.value
                )
            }
        }
        composeRule.onNodeWithTag("panorama_direction_badge").assertIsDisplayed()
        composeRule.onNodeWithText("AUTO-DETECTING").assertIsDisplayed()
        composeRule.onNodeWithTag("panorama_auto_arrows").assertIsDisplayed()

        // Horizontal locked state with > 4° tilt triggers KEEP LEVEL + live preview image + FRAMES pill
        composeRule.runOnUiThread {
            previewHolder.value = previewBmp
            uiStateHolder.value = CameraUiState(
                cameraMode = CameraMode.PANORAMA,
                isPanoramaCapturing = true,
                panoramaDirection = PanoramaDirection.LEFT_TO_RIGHT,
                panoramaSweepAngleDegrees = 45f,
                panoramaFramesCaptured = 4,
                panoramaMaxFrames = 10,
                panoramaTiltDegrees = 5.4f,
                panoramaKeepLevelWarning = true
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("panorama_keep_level_warning").assertIsDisplayed()
        composeRule.onNodeWithTag("panorama_live_preview_image").assertIsDisplayed()
        composeRule.onNodeWithTag("panorama_directional_chevron").assertIsDisplayed()
        composeRule.onNodeWithText("4/10 FRAMES").assertIsDisplayed()
        val horizBounds = composeRule.onNodeWithTag("panorama_guide_strip").getUnclippedBoundsInRoot()
        assertTrue(
            "Horizontal guide strip should be wider than tall (${horizBounds.right - horizBounds.left} vs ${horizBounds.bottom - horizBounds.top})",
            (horizBounds.right - horizBounds.left) > (horizBounds.bottom - horizBounds.top)
        )

        // Vertical locked state orients guide strip vertically
        composeRule.runOnUiThread {
            uiStateHolder.value = CameraUiState(
                cameraMode = CameraMode.PANORAMA,
                isPanoramaCapturing = true,
                isPanoramaStitching = false,
                panoramaDirection = PanoramaDirection.BOTTOM_TO_TOP,
                panoramaSweepAngleDegrees = 66f,
                panoramaFramesCaptured = 7,
                panoramaMaxFrames = 10
            )
        }
        composeRule.waitForIdle()
        val vertBounds = composeRule.onNodeWithTag("panorama_guide_strip").getUnclippedBoundsInRoot()
        assertTrue(
            "Vertical guide strip should be taller than wide",
            (vertBounds.bottom - vertBounds.top) > (vertBounds.right - vertBounds.left)
        )

        // Stitching state replaces guide strip with Liquid Glass stitching pill
        composeRule.runOnUiThread {
            uiStateHolder.value = uiStateHolder.value.copy(isPanoramaStitching = true)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("panorama_stitching_pill").assertIsDisplayed()
        composeRule.onNodeWithText("Stitching Panorama…").assertIsDisplayed()
        previewBmp.recycle()
    }

    @Test
    fun `resume edit pill defaults beside top-left brand capsule and drags smoothly within viewfinder`() {
        val draft = PhotoEditorDraft(
            imageUriString = "content://media/external/images/media/42",
            thumbnailPath = null,
            snapshot = PhotoEditSnapshot(),
            updatedAtMillis = 123456L
        )
        val mockBrandBounds = Rect(left = 20f, top = 24f, right = 180f, bottom = 92f)
        val mockRightBounds = Rect(left = 560f, top = 24f, right = 800f, bottom = 92f)
        var resumed = false

        composeRule.setContent {
            StuDOTheme {
                Box(modifier = Modifier_fillMaxSize_helper()) {
                    FloatingResumeEditOverlay(
                        draft = draft,
                        visible = true,
                        brandCapsuleBoundsInRoot = mockBrandBounds,
                        rightCapsuleBoundsInRoot = mockRightBounds,
                        hudOriginInRoot = Offset.Zero,
                        hapticsEnabled = false,
                        onResume = { resumed = true }
                    )
                }
            }
        }

        val pillNode = composeRule.onNodeWithTag("camera_resume_edit_pill")
        pillNode.assertIsDisplayed()
        val initialBounds = pillNode.getUnclippedBoundsInRoot()

        assertTrue(
            "Expected pill to start beside brand capsule right edge, initial left=${initialBounds.left}",
            initialBounds.left.value > 30f
        )
        assertTrue(
            "Expected pill to sit in the top bar region, initial top=${initialBounds.top}",
            initialBounds.top.value < 60f
        )

        pillNode.performTouchInput {
            swipe(
                start = center,
                end = Offset(center.x + 80f, center.y + 220f),
                durationMillis = 250L
            )
        }
        composeRule.waitForIdle()
        val draggedBounds = pillNode.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected dragged Y (${draggedBounds.top}) > initial Y (${initialBounds.top})",
            draggedBounds.top > initialBounds.top
        )

        pillNode.performClick()
        assertTrue("Expected clicking dragged Resume Edit pill to trigger onResume", resumed)
    }

    private fun Modifier_fillMaxSize_helper(): androidx.compose.ui.Modifier {
        return androidx.compose.ui.Modifier.fillMaxSize()
    }
}
