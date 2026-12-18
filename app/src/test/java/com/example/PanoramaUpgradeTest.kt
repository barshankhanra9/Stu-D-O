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
    fun `quaternion tracker detects all 4 directions without gimbal lock even held upright at 90 deg portrait`() {
        // Hold phone nearly vertical upright in portrait (pitched +88 deg around X axis: near Euler gimbal lock)
        val uprightStart = axisAngleQuat(1f, 0f, 0f, 88f)

        // 1. Sweep right (yaw clockwise around phone's local screen-Y axis = negative yaw in camera frame)
        // Rotating around local screen-Y by -12 deg turns forward look-vector (0, 0, -1) toward +X (screen right)
        val rightTracker = PanoramaSweepTracker()
        rightTracker.onQuaternionSample(uprightStart, Surface.ROTATION_0)
        val qRight = uprightStart * axisAngleQuat(0f, 1f, 0f, -12f)
        val rightRes = rightTracker.onQuaternionSample(qRight, Surface.ROTATION_0)
        assertEquals(PanoramaDirection.LEFT_TO_RIGHT, rightRes.direction)
        assertTrue(rightRes.deltaHorizontalDegrees > 10f)
        assertTrue(rightRes.shouldCaptureKeyframe)

        // 2. Sweep left
        val leftTracker = PanoramaSweepTracker()
        leftTracker.onQuaternionSample(uprightStart, Surface.ROTATION_0)
        val qLeft = uprightStart * axisAngleQuat(0f, 1f, 0f, 12f)
        val leftRes = leftTracker.onQuaternionSample(qLeft, Surface.ROTATION_0)
        assertEquals(PanoramaDirection.RIGHT_TO_LEFT, leftRes.direction)
        assertTrue(leftRes.deltaHorizontalDegrees < -10f)

        // 3. Sweep up (pitch nose upward: +X rotation moves forward look (0,0,-1) toward +Y screen up)
        val upTracker = PanoramaSweepTracker()
        upTracker.onQuaternionSample(uprightStart, Surface.ROTATION_0)
        val qUp = uprightStart * axisAngleQuat(1f, 0f, 0f, 12f)
        val upRes = upTracker.onQuaternionSample(qUp, Surface.ROTATION_0)
        assertEquals(PanoramaDirection.BOTTOM_TO_TOP, upRes.direction)
        assertTrue(upRes.deltaVerticalDegrees > 10f)

        // 4. Sweep down (pitch nose downward: -X rotation moves forward look (0,0,-1) toward -Y screen down)
        val downTracker = PanoramaSweepTracker()
        downTracker.onQuaternionSample(uprightStart, Surface.ROTATION_0)
        val qDown = uprightStart * axisAngleQuat(1f, 0f, 0f, -12f)
        val downRes = downTracker.onQuaternionSample(qDown, Surface.ROTATION_0)
        assertEquals(PanoramaDirection.TOP_TO_BOTTOM, downRes.direction)
        assertTrue(downRes.deltaVerticalDegrees < -10f)
    }

    @Test
    fun `sweep tracker locks 4 ways at 6 deg captures keyframes every 11 deg up to 10 max and finishes at 120 deg`() {
        val tracker = PanoramaSweepTracker()
        tracker.markInitialAnchorCaptured()
        assertEquals(1, tracker.capturedKeyframesCount)
        assertEquals(PanoramaDirection.AUTO_DETECTING, tracker.direction)

        // Small 4 deg pan stays AUTO_DETECTING and does not trigger 11-deg keyframe yet
        val r1 = tracker.onAngularDelta(4.0f, 0.2f)
        assertEquals(PanoramaDirection.AUTO_DETECTING, r1.direction)
        assertFalse(r1.shouldCaptureKeyframe)
        assertFalse(r1.keepLevelWarning)

        // Crossing 6 deg locks LEFT_TO_RIGHT (still below 11 deg keyframe interval)
        val r2 = tracker.onAngularDelta(2.5f, 0.3f)
        assertEquals(PanoramaDirection.LEFT_TO_RIGHT, r2.direction)
        assertTrue(r2.justLockedDirection)
        assertFalse(r2.shouldCaptureKeyframe)

        // Reaching 11.2 deg captures Keyframe #2
        val r3 = tracker.onAngularDelta(4.7f, 0f)
        assertTrue(r3.shouldCaptureKeyframe)
        assertEquals(2, tracker.capturedKeyframesCount)

        // Pause (0 deg delta) -> no keyframe trigger
        val pause = tracker.onAngularDelta(0f, 0f)
        assertFalse(pause.shouldCaptureKeyframe)

        // Backward sweep & partial recovery -> ignored
        val back1 = tracker.onAngularDelta(-6.0f, 0f)
        assertFalse(back1.shouldCaptureKeyframe)
        val back2 = tracker.onAngularDelta(4.0f, 0f)
        assertFalse(back2.shouldCaptureKeyframe)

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

        // Verify remaining 3 directions
        val rtl = PanoramaSweepTracker()
        assertEquals(PanoramaDirection.RIGHT_TO_LEFT, rtl.onAngularDelta(-6.5f, 0f).direction)

        val btt = PanoramaSweepTracker()
        assertEquals(PanoramaDirection.BOTTOM_TO_TOP, btt.onAngularDelta(0.5f, 6.5f).direction)

        val ttb = PanoramaSweepTracker()
        assertEquals(PanoramaDirection.TOP_TO_BOTTOM, ttb.onAngularDelta(-0.4f, -6.5f).direction)
    }

    @Test
    fun `opencv panorama stitcher downscales keyframes to 1600px and renders directional live preview strip`() {
        val oversized = Bitmap.createBitmap(3200, 2400, Bitmap.Config.ARGB_8888)
        oversized.eraseColor(Color.DKGRAY)
        val normalized = OpenCvPanoramaStitcher.normalizeKeyframeBitmap(
            src = oversized,
            maxDimensionPx = OpenCvPanoramaStitcher.MAX_KEYFRAME_DIMENSION_PX
        )
        assertEquals(1600, normalized.width)
        assertEquals(1200, normalized.height)
        oversized.recycle()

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

        // Single-keyframe safety
        val singleOutcome = OpenCvPanoramaStitcher.stitchKeyframes(listOf(normalized))
        assertTrue(singleOutcome is OpenCvPanoramaStitcher.StitchOutcome.Success)

        normalized.recycle()
        f1.recycle()
        f2.recycle()
        f3.recycle()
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
